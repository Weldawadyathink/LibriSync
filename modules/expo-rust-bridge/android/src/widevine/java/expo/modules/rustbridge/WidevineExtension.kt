package expo.modules.rustbridge

import expo.modules.kotlin.modules.ModuleDefinitionBuilder

internal val buildExtension: BuildExtension? = WidevineExtension

/** Widevine, in the builds that may contain it. See docs/widevine-builds.md. */
internal object WidevineExtension : BuildExtension {
    override fun define(module: ModuleDefinitionBuilder) = with(module) {
        // Tells src/widevine/index.tsx that the app it runs in has Widevine too.
        Function("hasWidevine") { true }
        Unit
    }
}
