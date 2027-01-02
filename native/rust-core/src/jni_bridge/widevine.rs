//! JNI functions of the Widevine feature, for `WidevineExtension.kt`.
//!
//! Compiled only with the `widevine` cargo feature; see docs/widevine-builds.md. As a
//! child of `jni_bridge` it can use that module's private helpers.

/// Says that this library was built with Widevine. The Android build looks for the name in
/// `librust_core.so` and stops when the library and the app were built differently.
#[no_mangle]
pub static LIBRISYNC_WIDEVINE: u8 = 1;
