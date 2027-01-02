//! JNI functions of the Widevine feature, for `WidevineNative.kt` and the licence data
//! `ExpoRustBridgeModule.nativeGetDownloadLicense` returns.
//!
//! Compiled only with the `widevine` cargo feature; see docs/widevine-builds.md. As a
//! child of `jni_bridge` it can use that module's private helpers.

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde::Deserialize;

use super::{
    catch_panic, error_response_coded, jstring_to_string, licence_client, success_response,
    RUNTIME,
};

/// Says that this library was built with Widevine. The Android build looks for the name in
/// `librust_core.so` and stops when the library and the app were built differently.
#[no_mangle]
pub static LIBRISYNC_WIDEVINE: u8 = 1;

/// The stored credentials of the Audible account that owns `asin` (`BookAccounts`), for a
/// request made long after the download was enqueued, when only the book is known. The
/// first account found owning it; `None` when none does.
async fn account_for_book(db: &crate::storage::Database, asin: &str) -> crate::Result<Option<String>> {
    let account_id: Option<String> = sqlx::query_scalar(
        "SELECT ba.account FROM BookAccounts ba
         JOIN Books b ON b.book_id = ba.book_id
         WHERE b.audible_product_id = ? AND ba.is_deleted = 0
         LIMIT 1",
    )
    .bind(asin)
    .fetch_optional(db.pool())
    .await?;
    match account_id {
        Some(id) => crate::storage::accounts::get_account(db.pool(), &id).await,
        None => Ok(None),
    }
}

/// The licence data for a Widevine delivery: what the Android engine needs to download
/// the encrypted media and licence it on the device. The same keys as `LicenseInfo`
/// (so one reader handles both), with `file_type` `widevine`, plus:
///
/// - `pssh`: the manifest's Widevine `pssh` box, base64 — the CDM session's init data
/// - `codec`, `channels`, `sample_rate`, `duration_s`: the manifest's description
///
/// `aaxc_key`, `aaxc_iv` and `activation_bytes` are empty: there is no key to give out.
/// The media size comes from the licence, else from a HEAD request (a DASH URL answers
/// it with `Content-Range`'s total rather than `Content-Length`).
pub(super) async fn widevine_license_info(
    widevine: crate::api::widevine::WidevineDownload,
) -> crate::Result<serde_json::Value> {
    let manifest = &widevine.manifest;
    let headers = crate::api::widevine::player_headers();
    let user_agent = headers.get("User-Agent").cloned().unwrap_or_default();

    // The size, for the download's progress; 0 when the server does not say.
    let announced = match reqwest::Client::new()
        .head(&manifest.media_url)
        .header("User-Agent", &user_agent)
        .send()
        .await
    {
        Ok(response) if response.status().is_success() => response
            .headers()
            .get(reqwest::header::CONTENT_RANGE)
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.rsplit('/').next())
            .and_then(|t| t.trim().parse::<u64>().ok())
            .or_else(|| {
                response
                    .headers()
                    .get(reqwest::header::CONTENT_LENGTH)
                    .and_then(|v| v.to_str().ok())
                    .and_then(|s| s.parse::<u64>().ok())
            })
            .unwrap_or(0),
        _ => 0,
    };
    // The licence's own figure is the better one when it has one.
    let total_bytes = widevine
        .license
        .content_metadata
        .content_reference
        .as_ref()
        .and_then(|r| r.content_size_in_bytes)
        .and_then(|size| u64::try_from(size).ok())
        .filter(|&size| size > 0)
        .unwrap_or(announced);

    Ok(serde_json::json!({
        "download_url": manifest.media_url,
        "total_bytes": total_bytes,
        "drm_type": "Widevine",
        "file_type": "widevine",
        "file_extension": "mp4",
        "aaxc_key": "",
        "aaxc_iv": "",
        "activation_bytes": "",
        "request_headers": headers,
        "throttled_fallback": false,
        "pssh": manifest.pssh_base64()?,
        "codec": manifest.codec,
        "channels": manifest.channels,
        "sample_rate": manifest.sample_rate,
        "duration_s": manifest.duration_s,
    }))
}

/// Exchange the device CDM's Widevine licence challenge for the title's licence.
///
/// Params: `{ "db_path": .., "asin": .., "challenge": <base64>, "account_json"?: .. }`.
/// Returns `{ "license": <base64> }`: the bytes for `MediaDrm.provideKeyResponse`.
/// One request, never retried: Audible counts it like a licence request. The account is
/// the one given, or the one in the library that owns the book; its token is refreshed
/// first, as for the licence itself.
#[no_mangle]
pub extern "C" fn Java_expo_modules_rustbridge_WidevineNative_nativeDrmLicense(
    mut env: JNIEnv,
    _class: JClass,
    params_json: JString,
) -> jstring {
    let params_str_result = jstring_to_string(&mut env, params_json);

    let response = catch_panic(move || {
        #[derive(Deserialize)]
        struct Params {
            /// The owning account, when the caller has it. Without it the account is
            /// looked up by the book (`account_for_book`), which needs `db_path`.
            #[serde(rename = "accountJson", alias = "account_json", default)]
            account_json: Option<String>,
            asin: String,
            /// The CDM's challenge, base64 (`MediaDrm.KeyRequest.getData()`).
            challenge: String,
            #[serde(rename = "dbPath", alias = "db_path", default)]
            db_path: Option<String>,
        }

        match (move || -> crate::Result<String> {
            use base64::{engine::general_purpose, Engine as _};
            let params_str = params_str_result?;
            let params: Params = serde_json::from_str(&params_str)
                .map_err(|e| crate::LibationError::InvalidInput(format!("Invalid JSON: {}", e)))?;
            let challenge = general_purpose::STANDARD
                .decode(params.challenge.as_bytes())
                .map_err(|e| crate::LibationError::InvalidInput(format!("The licence challenge is not base64: {e}")))?;

            let license = RUNTIME.block_on(async {
                let account_json = match params.account_json {
                    Some(json) => json,
                    None => {
                        let db_path = params.db_path.as_deref().ok_or_else(|| {
                            crate::LibationError::InvalidInput(
                                "A licence challenge needs the account, or the database to find it by".to_string(),
                            )
                        })?;
                        let db = crate::storage::Database::new(db_path).await?;
                        account_for_book(&db, &params.asin).await?.ok_or_else(|| {
                            crate::LibationError::InvalidState(
                                format!("No Audible account in the library owns {asin}", asin = params.asin),
                            )
                        })?
                    }
                };
                let client =
                    licence_client(&account_json, params.db_path.as_deref(), &params.asin).await?;
                client.widevine_drm_license(&params.asin, &challenge).await
            })?;

            Ok(success_response(serde_json::json!({
                "license": general_purpose::STANDARD.encode(license)
            })))
        })() {
            Ok(result) => result,
            Err(e) => error_response_coded(&e),
        }
    });

    env.new_string(response)
        .expect("Failed to create Java string")
        .into_raw()
}

/// Read the sample table of a downloaded CENC file and write the decrypt plan the
/// Android engine follows (`crypto::widevine::DecryptPlan`).
///
/// Params: `{ "path": <encrypted file>, "plan_path": <where to write the plan> }`.
/// Returns `{ key_id, iv_size, format, samples, bytes, runs }`. The plan file is
/// rewritten only on success. A file that is not whole-sample CENC is an error.
#[no_mangle]
pub extern "C" fn Java_expo_modules_rustbridge_WidevineNative_nativePlan(
    mut env: JNIEnv,
    _class: JClass,
    params_json: JString,
) -> jstring {
    let params_str_result = jstring_to_string(&mut env, params_json);

    let response = catch_panic(move || {
        #[derive(Deserialize)]
        struct Params {
            path: String,
            plan_path: String,
        }

        match (move || -> crate::Result<String> {
            let params_str = params_str_result?;
            let params: Params = serde_json::from_str(&params_str)
                .map_err(|e| crate::LibationError::InvalidInput(format!("Invalid JSON: {}", e)))?;

            use std::io::Write;
            let mut file = std::fs::File::open(&params.path)
                .map_err(|e| crate::LibationError::FileIoError(format!("Cannot open {}: {e}", params.path)))?;
            let table = crate::crypto::widevine::CencMp4::parse(&mut file)?;
            let plan = crate::crypto::widevine::DecryptPlan::of(&table);

            // Written beside its target and renamed into place, so a plan is never
            // half-written where the engine looks for it.
            let partial = format!("{}.part", params.plan_path);
            let written = (|| -> std::io::Result<()> {
                let mut out = std::io::BufWriter::new(std::fs::File::create(&partial)?);
                plan.write_to(&mut out)?;
                out.flush()?;
                std::fs::rename(&partial, &params.plan_path)
            })();
            if let Err(e) = written {
                let _ = std::fs::remove_file(&partial);
                return Err(crate::LibationError::FileIoError(format!(
                    "Cannot write the decrypt plan {}: {e}",
                    params.plan_path
                )));
            }

            Ok(success_response(serde_json::json!({
                "key_id": hex::encode(plan.key_id),
                "iv_size": plan.iv_size,
                "format": String::from_utf8_lossy(&plan.format).trim().to_string(),
                "samples": plan.samples,
                "bytes": plan.bytes,
                "runs": plan.runs.len(),
            })))
        })() {
            Ok(result) => result,
            Err(e) => error_response_coded(&e),
        }
    });

    env.new_string(response)
        .expect("Failed to create Java string")
        .into_raw()
}

/// Rebuild the clear MP4 from the encrypted file and its decrypted samples.
///
/// Params: `{ "encrypted": .., "plaintext": .., "output": .. }`, where `plaintext`
/// holds the samples decrypted in order (`crypto::widevine::rebuild_clear`). Returns
/// the `Rebuilt` summary: sizes, the format, and for E-AC-3 the frames that failed
/// the syncword check, which must be 0.
#[no_mangle]
pub extern "C" fn Java_expo_modules_rustbridge_WidevineNative_nativeRemux(
    mut env: JNIEnv,
    _class: JClass,
    params_json: JString,
) -> jstring {
    let params_str_result = jstring_to_string(&mut env, params_json);

    let response = catch_panic(move || {
        #[derive(Deserialize)]
        struct Params {
            encrypted: String,
            plaintext: String,
            output: String,
        }

        match (move || -> crate::Result<String> {
            use crate::crypto::widevine::rebuild_clear;
            use std::io::Write;
            let params_str = params_str_result?;
            let params: Params = serde_json::from_str(&params_str)
                .map_err(|e| crate::LibationError::InvalidInput(format!("Invalid JSON: {}", e)))?;
            let open = |path: &str| {
                std::fs::File::open(path)
                    .map_err(|e| crate::LibationError::FileIoError(format!("Cannot open {path}: {e}")))
            };

            let mut input = open(&params.encrypted)?;
            let table = crate::crypto::widevine::CencMp4::parse(&mut input)?;
            let mut plaintext = open(&params.plaintext)?;
            let partial = format!("{}.part", params.output);
            let written = (|| -> crate::Result<crate::crypto::widevine::Rebuilt> {
                let mut output = std::io::BufWriter::new(std::fs::File::create(&partial).map_err(
                    |e| crate::LibationError::FileIoError(format!("Cannot create {}: {e}", params.output)),
                )?);
                let rebuilt = rebuild_clear(&mut input, &table, &mut plaintext, &mut output)?;
                output
                    .flush()
                    .map_err(|e| crate::LibationError::FileIoError(format!("Cannot write the clear file: {e}")))?;
                std::fs::rename(&partial, &params.output).map_err(|e| {
                    crate::LibationError::FileIoError(format!("Cannot place {}: {e}", params.output))
                })?;
                Ok(rebuilt)
            })();
            if written.is_err() {
                let _ = std::fs::remove_file(&partial);
            }
            let rebuilt = written?;

            Ok(success_response(rebuilt))
        })() {
            Ok(result) => result,
            Err(e) => error_response_coded(&e),
        }
    });

    env.new_string(response)
        .expect("Failed to create Java string")
        .into_raw()
}
