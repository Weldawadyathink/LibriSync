package expo.modules.rustbridge

import android.content.Context
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.modules.ModuleDefinitionBuilder
import org.json.JSONObject

/**
 * Code that only some builds may contain. `buildExtension` is the one way from the shared
 * code into it: null in a standard build (`src/standard`), and the extension in a build
 * that has it (`src/widevine`). build.gradle compiles one of the two folders, never both.
 *
 * Shared code calls what it needs through this interface. Its names end up in every build,
 * so they describe the job and don't name the feature. See docs/widevine-builds.md.
 */
internal interface BuildExtension {
    /** Adds the extension's functions to the `ExpoRustBridge` module. */
    fun define(module: ModuleDefinitionBuilder, appContext: AppContext)

    /** Reads a plan part of a kind the shared model doesn't know; null when unknown. */
    fun readPart(kind: String, json: JSONObject, headers: Map<String, String>): DownloadPart.ExtensionPart?

    /** Reads a download licence of a kind the shared licence flow doesn't know; null when it isn't one. */
    fun readLicensePart(
        license: Map<*, *>,
        url: String,
        headers: Map<String, String>,
        filename: String,
    ): DownloadPart.ExtensionPart?

    /** What a retry needs to finish [part] again, kept in the task's key slot; null when none. */
    fun encodePart(part: DownloadPart.ExtensionPart): String?

    /** The facts an [encodePart] slot holds, or null when it isn't this extension's. */
    fun decodePart(slot: String?): Map<String, Any?>?

    /** Adds this build's fields to a licence request (`nativeGetDownloadLicense`). */
    fun applyLicenseRequest(context: Context, params: JSONObject)

    /** The audio quality in effect for the registration advice (`standard` when none). */
    fun audibleQualityInEffect(context: Context?): String

    /** Finishes a download of [part] that has landed in [encryptedPath]. */
    suspend fun finishDownload(
        orchestrator: DownloadOrchestrator,
        asin: String,
        title: String,
        encryptedPath: String,
        decryptedCachePath: String,
        outputDirectory: String,
        facts: Map<String, Any?>,
        taskId: String?,
    )
}
