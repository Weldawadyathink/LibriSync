/**
 * The app's Widevine UI. Only builds with Widevine contain this folder; the others get
 * off.ts (metro.config.js). Import the folder's default export and nothing else from it:
 * it is null without Widevine. See docs/widevine-builds.md.
 */
import { requireOptionalNativeModule } from 'expo-modules-core';
import AudioQuality from './AudioQuality';
import SignInOption from './SignInOption';
import type { WidevineUi } from './types';

// WidevineExtension.kt. Missing when Metro serves this bundle to an app built without it.
const native = requireOptionalNativeModule<{ hasWidevine?: () => boolean }>('ExpoRustBridge');

const ui: WidevineUi | null = typeof native?.hasWidevine === 'function'
  ? {
      SignInOption,
      AudioQuality,
      androidAccountNote: 'Widevine support on',
      needsAndroidNote: 'xHE-AAC and Spatial need this account registered as an Android phone. '
        + 'Until you sign in again, its books download in Standard quality.',
    }
  : null;

export default ui;
