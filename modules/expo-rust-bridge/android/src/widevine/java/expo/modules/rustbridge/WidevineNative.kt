package expo.modules.rustbridge

/**
 * JNI functions of the Widevine feature (`native/rust-core/src/jni_bridge/widevine.rs`).
 * Compiled only with the `widevine` feature; see docs/widevine-builds.md.
 */
internal object WidevineNative {
    /** Exchange the CDM's licence challenge for the title's licence (base64). */
    @JvmStatic external fun nativeDrmLicense(paramsJson: String): String

    /** Read the CENC sample table and write the decrypt plan the engine follows. */
    @JvmStatic external fun nativePlan(paramsJson: String): String

    /** Rebuild the clear MP4 from the encrypted file and its decrypted samples. */
    @JvmStatic external fun nativeRemux(paramsJson: String): String
}
