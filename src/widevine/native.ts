import { requireOptionalNativeModule } from 'expo-modules-core';
import type { RustResponse } from '../../modules/expo-rust-bridge';
import type { AudibleQuality, WidevineCapabilities } from './types';

/** The functions `WidevineExtension.define` registers on the `ExpoRustBridge` module. */
interface WidevineNative {
  hasWidevine?: () => boolean;
  getWidevineCapabilities?: () => RustResponse<WidevineCapabilities>;
  getAudibleQuality?: () => RustResponse<{ quality: AudibleQuality }>;
  setAudibleQuality?: (quality: AudibleQuality) => RustResponse<{ quality: AudibleQuality }>;
}

// Missing when Metro serves this bundle to an app built without Widevine.
export const native = requireOptionalNativeModule<WidevineNative>('ExpoRustBridge');

/** The Audible audio quality setting (`standard` unless the user chose otherwise). */
export function getAudibleQuality(): AudibleQuality {
  const response = native?.getAudibleQuality?.();
  const quality = response?.success && response.data ? response.data.quality : 'standard';
  return quality === 'xhe' || quality === 'spatial' ? quality : 'standard';
}

/** Set the Audible audio quality; the native download engine reads it for every download. */
export function setAudibleQuality(quality: AudibleQuality): void {
  if (typeof native?.setAudibleQuality !== 'function') {
    throw new Error('This build cannot store the Audible audio quality');
  }
  const response = native.setAudibleQuality(quality);
  if (!response.success) {
    throw new Error(response.error || 'Failed to save the Audible audio quality');
  }
}

/** Whether this device can decrypt Audible's Widevine renditions, and why not. */
export function getWidevineCapabilities(): WidevineCapabilities | null {
  const response = native?.getWidevineCapabilities?.();
  return response?.success && response.data ? response.data : null;
}
