package expo.modules.rustbridge

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private const val TAG = "WidevineDownload"

/** What a Widevine download needs once it has landed, all known from its licence. */
internal data class WidevineDelivery(
    /** The manifest's Widevine `pssh` box, base64: the CDM session's init data. */
    val pssh: String,
    /** The manifest's `codecs` name, e.g. `mp4a.40.42` (xHE-AAC), `mp4a.40.2` (AAC-LC), `ec-3`. */
    val codec: String,
    /** The manifest's media presentation duration, in seconds (0 when unknown). */
    val durationSec: Double,
) {
    /** AAC in a flavour the bundled FFmpeg (6.x) has no decoder for: USAC, xHE-AAC. */
    val undecodableHere: Boolean get() = codec.contains("40.42") || codec.contains("40.29")

    /** The facts as a plan part or a task key slot carries them. */
    fun toFacts(): Map<String, Any?> =
        mapOf("pssh" to pssh, "codec" to codec, "duration_s" to durationSec)

    companion object {
        fun of(facts: Map<String, Any?>): WidevineDelivery = WidevineDelivery(
            pssh = facts["pssh"] as? String ?: "",
            codec = facts["codec"] as? String ?: "",
            durationSec = (facts["duration_s"] as? Number)?.toDouble() ?: 0.0,
        )
    }
}

/**
 * Licence and decrypt a Widevine download on this device, then finish it like any
 * Audible book.
 *
 * The content key never leaves the device's CDM ([WidevineL1]). The cached file is
 * licensed on its PSSH, its samples are decrypted undecoded, and Rust rebuilds them
 * into a clear MP4, which [triggerConversion] then muxes without re-encoding: the M4B
 * holds the very frames Audible served (xHE-AAC, or E-AC-3 with every channel). The
 * decrypted samples are deleted before that, so the cache holds at most three copies
 * of the book at once.
 */
internal suspend fun DownloadOrchestrator.finishWidevineDownload(
asin: String,
title: String,
encryptedPath: String,
decryptedCachePath: String,
outputDirectory: String,
facts: Map<String, Any?>,
taskId: String? = null,
) = withContext(Dispatchers.IO) {
val delivery = WidevineDelivery.of(facts)
    val resolvedTaskId = taskId ?: findTaskIdForAsin(asin)
    val cacheDir = File(context.cacheDir, "audiobooks")
    val plaintextPath = File(cacheDir, "$asin.wv-plain").absolutePath
    val planPath = File(cacheDir, "$asin.wv-plan").absolutePath
    val clearPath = File(cacheDir, "$asin.clear.mp4").absolutePath
    val clearMarkerPath = File(cacheDir, "$asin.clear.ok").absolutePath
    var lastReportedPct = -1

    // Fresh conversion: clear any stale cancel flag from a previous attempt.
    cancelledConversions.remove(asin)

    try {
        Log.d(TAG, "Widevine conversion of $asin...")
        val encFile = File(encryptedPath)
        if (!encFile.exists() || encFile.length() < DownloadOrchestrator.MIN_DOWNLOAD_BYTES) {
            val len = if (encFile.exists()) encFile.length() else -1L
            Log.e(TAG, "Widevine source missing/too small for $asin ($len bytes); resetting for re-download")
            resolvedTaskId?.let { updateTaskStatusInDb(it, "cancelled") }
            errorCallback?.invoke(asin, title, "Download incomplete — please download again")
            return@withContext
        }

        // A previous attempt can leave the rebuilt clear file behind when the process
        // dies during muxing or validation (for example, an FFmpegKit JNI failure). The
        // expensive part — the CDM decrypt — is already complete, so convert that file
        // instead of licensing and decrypting the whole book again. The marker proves
        // the clear file is whole and belongs to this exact licence, so changing the
        // audio quality or the title's edition cannot reuse the wrong rendition.
        val clearFile = File(clearPath)
        val clearMarker = File(clearMarkerPath)
        val reusable = runCatching {
            val marker = JSONObject(clearMarker.readText())
            clearFile.length() > DownloadOrchestrator.MIN_DOWNLOAD_BYTES &&
                marker.optString("pssh") == delivery.pssh &&
                marker.optString("codec") == delivery.codec &&
                kotlin.math.abs(marker.optDouble("duration_s", 0.0) - delivery.durationSec) < 1.0 &&
                marker.optLong("bytes") == clearFile.length()
        }.getOrDefault(false)
        if (reusable) {
            Log.d(TAG, "Reusing rebuilt Widevine file for $asin (${clearFile.length()} bytes)")
            requireFreeSpace(clearFile.parentFile ?: context.cacheDir, clearFile.length())
            triggerConversion(
                asin, title, clearPath, decryptedCachePath, outputDirectory, "", "", resolvedTaskId,
                clearInput = true,
                forceMp4Muxer = delivery.codec.equals("ec-3", ignoreCase = true),
                decodeValidation = !delivery.undecodableHere,
                expectedDurationSec = delivery.durationSec.takeIf { it > 0 },
            )
            File(encryptedPath).delete()
            clearFile.delete()
            clearMarker.delete()
            return@withContext
        }
        clearFile.delete()
        clearMarker.delete()

        // The decrypted samples and the clear file are written beside the encrypted one.
        // Before the remux the encrypted file, its decrypted samples and the clear file
        // all exist at once, so this needs three copies, not two.
        requireFreeSpace(encFile.parentFile ?: context.cacheDir, encFile.length() * 3)
        File(plaintextPath).delete()
        File(clearPath).delete()
        clearMarker.delete()

        resolvedTaskId?.let { updateTaskStatusInDb(it, "decrypting") }
        progressCallback?.invoke(asin, "decrypting", 0.0, 0, 0, 0L)

        // The sample table, as the plan this device follows.
        val planResult = JSONObject(WidevineNative.nativePlan(
            JSONObject().apply {
                put("path", encryptedPath)
                put("plan_path", planPath)
            }.toString()
        ))
        if (!planResult.optBoolean("success")) {
            throw Exception(
                "This download is not in the Widevine layout LibriSync can read: ${planResult.optString("error")}"
            )
        }
        val planData = planResult.getJSONObject("data")
        val format = planData.optString("format")
        Log.d(TAG, "Widevine $asin: ${format}, ${planData.optLong("samples")} samples, " +
            "${planData.optLong("runs")} runs, ${planData.optLong("bytes")} bytes")

        WidevineL1.Plan(File(planPath)).use { plan ->
            WidevineL1.Session().use { session ->
                // The licence: the CDM's challenge goes up through Rust, the licence comes back down.
                val challenge = session.challenge(delivery.pssh)
                val licenseResult = JSONObject(WidevineNative.nativeDrmLicense(
                    JSONObject().apply {
                        put("db_path", dbPath)
                        put("asin", asin)
                        put("challenge", challenge)
                    }.toString()
                ))
                if (!licenseResult.optBoolean("success")) {
                    throw Exception("Audible refused the Widevine licence: ${licenseResult.optString("error")}")
                }
                session.provide(licenseResult.getJSONObject("data").getString("license"))

                // The decryption, chunk by chunk through the CDM.
                session.decrypt(
                    plan,
                    encFile,
                    File(plaintextPath),
                    onProgress = { done, total ->
                        val pct = if (total > 0) ((done * 100) / total).toInt() else 0
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            progressCallback?.invoke(asin, "decrypting", pct.toDouble(), 0, 0, 0L)
                        }
                    },
                    isCancelled = { asin in cancelledConversions },
                )
            }
        }

        if (asin in cancelledConversions) {
            throw kotlinx.coroutines.CancellationException("Decrypt cancelled by user")
        }

        // The clear container: the decrypted samples where the file's index says.
        val remuxResult = JSONObject(WidevineNative.nativeRemux(
            JSONObject().apply {
                put("encrypted", encryptedPath)
                put("plaintext", plaintextPath)
                put("output", clearPath)
            }.toString()
        ))
        if (!remuxResult.optBoolean("success")) {
            throw Exception("Could not rebuild the decrypted audio: ${remuxResult.optString("error")}")
        }
        val rebuilt = remuxResult.getJSONObject("data")
        val badFrames = rebuilt.optLong("bad_sync_frames", 0)
        if (badFrames > 0) {
            // E-AC-3 frames have a syncword; one that is missing means the CDM did not
            // decrypt what it was asked to (or not with this licence).
            throw Exception("$badFrames of ${rebuilt.optLong("samples")} audio frames did not decrypt correctly")
        }
        Log.d(TAG, "Widevine $asin decrypted and rebuilt (${rebuilt.optLong("bytes")} bytes)")
        runCatching {
            clearMarker.writeText(
                JSONObject().put("pssh", delivery.pssh).put("codec", delivery.codec)
                    .put("duration_s", delivery.durationSec).put("bytes", clearFile.length())
                    .toString()
            )
        }.onFailure { Log.w(TAG, "Could not record the rebuilt Widevine file for $asin", it) }

        // From here on the decrypted samples are not needed.
        File(plaintextPath).delete()
        File(planPath).delete()

        // The clear file is muxed, tagged, validated and copied as any book's.
        // E-AC-3 needs the mp4 muxer; xHE-AAC cannot be decoded by this FFmpeg, so its
        // file is checked against the licence's length and parsed packet by packet.
        triggerConversion(
            asin, title, clearPath, decryptedCachePath, outputDirectory, "", "", resolvedTaskId,
            clearInput = true,
            forceMp4Muxer = format.equals("ec-3", ignoreCase = true),
            decodeValidation = !delivery.undecodableHere,
            expectedDurationSec = delivery.durationSec.takeIf { it > 0 },
        )
        // The book is finished: the encrypted delivery has nothing more to give.
        // (A cancelled or failed conversion keeps it, for a retry from the cache.)
        File(encryptedPath).delete()
        File(clearPath).delete()
        File(clearMarkerPath).delete()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException || asin in cancelledConversions) {
            Log.d(TAG, "Widevine conversion cancelled for $asin")
            resolvedTaskId?.let { updateTaskStatusInDb(it, "cancelled") }
            throw kotlinx.coroutines.CancellationException("Conversion cancelled")
        }
        Log.e(TAG, "Widevine conversion failed for $asin", e)
        // A clear file that could not be converted or validated may be a partial
        // leftover; drop it so the next attempt decrypts a whole one.
        runCatching { File(clearPath).delete() }
        runCatching { File(clearMarkerPath).delete() }
        // Every step here writes to the cache; the copy to the download folder is
        // `triggerConversion`'s, and reports its own volume.
        val message = explainFailure(e, "Conversion failed", DownloadOrchestrator.Volume.CACHE, outputDirectory)
        resolvedTaskId?.let { updateTaskStatusWithError(it, "failed", message) }
        reportFailure(asin, title, message, e)
    } finally {
        cancelledConversions.remove(asin)
        File(plaintextPath).delete()
        File(planPath).delete()
    }
}
