package expo.modules.rustbridge

import android.content.Context
import android.util.Log
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.modules.ModuleDefinitionBuilder
import org.json.JSONObject

internal val buildExtension: BuildExtension? = WidevineExtension

/** Widevine, in the builds that may contain it. See docs/widevine-builds.md. */
internal object WidevineExtension : BuildExtension {
    private const val TAG = "WidevineExtension"

    /** The setting the quality picker stores, and the engine reads for every download. */
    private const val QUALITY_KEY = "audible_quality"
    private const val QUALITY_STANDARD = "standard"

    /** How a delivery's licence facts ride in a task's key slot, for a retry. */
    private const val KEY_SLOT_PREFIX = "widevine:"

    override fun define(module: ModuleDefinitionBuilder, appContext: AppContext) = with(module) {
        // Tells src/widevine/index.tsx that the app it runs in has Widevine too.
        Function("hasWidevine") { true }

        // Audible audio quality: "standard" (the ADRM licence, AAC-LC), "xhe" (xHE-AAC) or
        // "spatial" (E-AC-3 JOC). The last two are decrypted on the device; the engine
        // reads the same preference for every download, including auto-download's, so it
        // lives in the shared settings rather than in JS state.
        Function("setAudibleQuality") { quality: String? ->
            try {
                val context = appContext.reactContext ?: throw Exception("Context not available")
                val stored = if (quality == "xhe" || quality == "spatial") quality!! else QUALITY_STANDARD
                context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                    .edit().putString(QUALITY_KEY, stored).apply()
                mapOf("success" to true, "data" to mapOf("quality" to stored))
            } catch (e: Exception) {
                mapOf("success" to false, "error" to e.message)
            }
        }

        Function("getAudibleQuality") {
            try {
                mapOf("success" to true, "data" to mapOf("quality" to storedQuality(appContext.reactContext)))
            } catch (e: Exception) {
                mapOf("success" to false, "error" to e.message)
            }
        }

        /** Whether this device can decrypt Widevine undecoded (L1 CDM and the passthrough component), and why not. */
        Function("getWidevineCapabilities") {
            try {
                mapOf("success" to true, "data" to WidevineL1.capabilities().toJson())
            } catch (e: Exception) {
                mapOf("success" to false, "error" to e.message)
            }
        }
        Unit
    }

    override fun readPart(
        kind: String,
        json: JSONObject,
        headers: Map<String, String>,
    ): DownloadPart.ExtensionPart? {
        if (kind != "widevine") return null
        val delivery = WidevineDelivery(
            pssh = json.getString("pssh"),
            codec = json.optString("codec"),
            durationSec = json.optDouble("duration_s", 0.0),
        )
        return DownloadPart.ExtensionPart(
            json.getString("url"), headers, json.getString("filename"), delivery.toFacts(),
        )
    }

    override fun readLicensePart(
        license: Map<*, *>,
        url: String,
        headers: Map<String, String>,
        filename: String,
    ): DownloadPart.ExtensionPart? {
        if (license["file_type"] != "widevine") return null
        val pssh = (license["pssh"] as? String).orEmpty()
        if (pssh.isEmpty()) throw Exception("The Widevine licence names no PSSH")
        val delivery = WidevineDelivery(
            pssh = pssh,
            codec = (license["codec"] as? String).orEmpty(),
            durationSec = (license["duration_s"] as? Number)?.toDouble() ?: 0.0,
        )
        return DownloadPart.ExtensionPart(url, headers, filename, delivery.toFacts())
    }

    override fun encodePart(part: DownloadPart.ExtensionPart): String =
        KEY_SLOT_PREFIX + JSONObject(part.facts).toString()

    override fun decodePart(slot: String?): Map<String, Any?>? {
        val text = slot?.takeIf { it.startsWith(KEY_SLOT_PREFIX) }?.removePrefix(KEY_SLOT_PREFIX)
            ?: return null
        return try {
            val json = JSONObject(text)
            val facts = HashMap<String, Any?>()
            for (key in json.keys()) facts[key] = json.get(key)
            facts
        } catch (e: Exception) {
            null
        }
    }

    override fun applyLicenseRequest(context: Context, params: JSONObject) {
        val quality = storedQuality(context)
        val rendition = renditionFor(quality, DownloadOrchestrator.singleFileOutput(context))
        if (rendition == null && quality != QUALITY_STANDARD) {
            // Why, in the decision's own order.
            val reason = when {
                !DownloadOrchestrator.singleFileOutput(context) -> "it needs single-file output"
                else -> WidevineL1.capabilities().unavailableReason ?: "this phone cannot decrypt it"
            }
            Log.i(TAG, "Audible quality $quality is not available here: $reason; using the standard licence")
        }
        rendition?.let { params.put("widevine", it) }
    }

    override fun audibleQualityInEffect(context: Context?): String {
        if (context == null) return QUALITY_STANDARD
        return renditionFor(storedQuality(context), DownloadOrchestrator.singleFileOutput(context))
            ?: QUALITY_STANDARD
    }

    override suspend fun finishDownload(
        orchestrator: DownloadOrchestrator,
        asin: String,
        title: String,
        encryptedPath: String,
        decryptedCachePath: String,
        outputDirectory: String,
        facts: Map<String, Any?>,
        taskId: String?,
    ) {
        orchestrator.finishWidevineDownload(
            asin, title, encryptedPath, decryptedCachePath, outputDirectory, facts, taskId,
        )
    }

    /** The Audible audio quality the user chose (`audible_quality` in the app settings). */
    private fun storedQuality(context: Context?): String {
        if (context == null) return QUALITY_STANDARD
        val stored = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .getString(QUALITY_KEY, null)
        return if (stored == "xhe" || stored == "spatial") stored else QUALITY_STANDARD
    }

    /**
     * The rendition a download of `quality` asks for, or null for the standard licence:
     * only `xhe` or `spatial`, written as a single file, on a phone whose CDM can decrypt
     * it undecoded. This is the download engine's decision, and the registration advice
     * follows the same one: no account is asked to sign in as Android for a rendition
     * that would not be downloaded.
     */
    private fun renditionFor(quality: String, singleFile: Boolean): String? {
        if (quality != "xhe" && quality != "spatial") return null
        if (!singleFile) return null
        if (!WidevineL1.capabilities().usable) return null
        return quality
    }
}
