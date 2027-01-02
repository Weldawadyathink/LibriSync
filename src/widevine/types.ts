import type { ComponentType } from 'react';
import type { AudibleFamily, AudibleRegistrationOptions } from '../../modules/expo-rust-bridge';

export interface SignInOptionProps {
  options: AudibleRegistrationOptions | null;
  /** The device this sign-in will register as. */
  family?: AudibleFamily;
  onChange: (family: AudibleFamily) => void;
  disabled: boolean;
}

export interface AudioQualityProps {
  /** Opens the Accounts tab, where an account can sign in again. */
  onOpenAccounts: () => void;
}

/** The Audible audio quality setting (`setAudibleQuality`). */
export type AudibleQuality = 'standard' | 'xhe' | 'spatial';

/** What this device offers for Audible's Widevine-protected renditions. */
export interface WidevineCapabilities {
  /** `MediaDrm` accepts the Widevine scheme. */
  supported: boolean;
  /** The CDM's security level as the device reports it: `L1` is hardware-backed, `L3` software. */
  security_level: string;
  /** The passthrough component that hands back decrypted, undecoded frames exists. */
  passthrough_decoder: boolean;
  /** The Widevine renditions can be downloaded here. */
  usable: boolean;
  /** Why they cannot, when `usable` is false. */
  unavailable_reason: string | null;
}

/**
 * What the app shows only in a build with Widevine. Shared code sees these names in every
 * build, so none of them mentions it.
 */
export interface WidevineUi {
  /** Under the region list on the Audible sign-in screen. */
  SignInOption: ComponentType<SignInOptionProps>;
  /** In Settings, under the download format. */
  AudioQuality: ComponentType<AudioQualityProps>;
  /** On the account page of an account registered as Android. */
  androidAccountNote: string;
  /** On the account page of an account that should sign in again as Android. */
  needsAndroidNote: string;
}
