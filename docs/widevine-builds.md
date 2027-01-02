# Builds with and without Widevine

Google Play builds must not contain Widevine: no code, no texts, no UI. GitHub releases have
it, and F-Droid or development builds may. So it is compiled in or left out. Nothing checks
for it while the app runs.

## The switch

| Build | Set | Widevine |
|---|---|---|
| Google Play, and any build that sets nothing | | no |
| GitHub release | `GITHUB_RELEASE=true` | yes |
| F-Droid, development | `ENABLE_WIDEVINE=true` | yes |

`scripts/widevine.js` decides, and every layer asks it. It stops the build when the
variables contradict each other, or when an AAB (always for Google Play) would get Widevine.
Set them in the shell or in Docker, not in `.env`: only Expo reads that file.

## Where the code goes

Put it in these places, and a build without Widevine doesn't compile it:

| Layer | Place | Left out by |
|---|---|---|
| UI and texts | `src/widevine/` | `metro.config.js`, which uses `off.ts` in place of the folder |
| Kotlin | `modules/expo-rust-bridge/android/src/widevine/java/` | `build.gradle`, which compiles `src/standard/java/` instead |
| Kotlin tests | `modules/expo-rust-bridge/android/src/testWidevine/java/` | `build.gradle` |
| Rust | `api/widevine.rs`, `crypto/widevine.rs`, `jni_bridge/widevine.rs` in `native/rust-core/src/` | the cargo feature `widevine` |

Shared code reaches it in one place per layer:

- **UI:** `import widevine from '../widevine'` is `null` without Widevine. To show something
  new, add a component or text to `WidevineUi` in `types.ts`, and render it with
  `{widevine && <widevine.Something />}`.
- **Kotlin:** `buildExtension` is `null` without Widevine. To call something new, add a
  function to the `BuildExtension` interface and implement it in `WidevineExtension`.
  Functions for JavaScript go in `WidevineExtension.define`.
- **Rust:** put `#[cfg(feature = "widevine")]` on the `mod` line, or on the few lines in
  shared code that call it. Make a crate that only Widevine needs `optional`, and list it in
  the feature: `widevine = ["dep:the-crate"]`. Never add `widevine` to `default`:
  LibriSync Server uses this crate too.

Names and texts in shared code end up in every build, Rust function names included (an AAB
carries them as debug symbols). Call an interface function `finishDownload`, not
`finishWidevine`. Comments are fine. An `if` around the code, or relying
on R8 to remove it, is not enough.

Registering an Audible account as Android isn't Widevine. It is in every build, as the
fallback if Audible stops accepting iPhone registrations.

## Build and check both

Use the same variables for the Rust library and for Gradle. If the two don't match, Gradle
stops and says so.

```bash
export ANDROID_NDK_HOME=$HOME/Library/Android/sdk/ndk/29.0.14206865
npm ci
npm run prebuild:android      # once; the result is the same for both builds

# Without Widevine
npm run build:rust:android
(cd android && ./gradlew assembleRelease)
npm run check:widevine -- --expect off android/app/build/outputs/apk/release/app-release.apk

# With Widevine
export ENABLE_WIDEVINE=true
npm run build:rust:android
(cd android && ./gradlew assembleRelease)
npm run check:widevine -- --expect on android/app/build/outputs/apk/release/app-release.apk
```

When working on the UI, start Metro with the variable as well: `ENABLE_WIDEVINE=true npm start`.

Tests, each with and without Widevine:

```bash
(cd native/rust-core && cargo test --locked)                       # and --features widevine
(cd android && ./gradlew :expo-rust-bridge:testDebugUnitTest)      # and ENABLE_WIDEVINE=true
npx tsc --noEmit                                                   # covers both
```

`scripts/check-widevine.py` looks inside the finished file: the JavaScript bundle, the
Kotlin code, every native library, the manifest and the assets. The Docker build runs it on
every release build, so a Play bundle with a trace of Widevine fails. If your code adds a
name it should look for, add it to `TEXT_TRACES`.

## Changelog

Start the entry with `GitHub version only:`. `scripts/release-notes.sh 0.0.40 --play` prints
the notes for Google Play without those entries, and fails if the rest mentions Widevine.
