package expo.modules.rustbridge

import expo.modules.kotlin.modules.ModuleDefinitionBuilder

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
    fun define(module: ModuleDefinitionBuilder)
}
