import type { ComponentType } from 'react';
import type { AudibleFamily, AudibleRegistrationOptions } from '../../modules/expo-rust-bridge';

export interface SignInOptionProps {
  options: AudibleRegistrationOptions | null;
  /** The device this sign-in will register as. */
  family?: AudibleFamily;
  onChange: (family: AudibleFamily) => void;
  disabled: boolean;
}

/**
 * What the app shows only in a build with Widevine. Shared code sees these names in every
 * build, so none of them mentions it.
 */
export interface WidevineUi {
  /** Under the region list on the Audible sign-in screen. */
  SignInOption: ComponentType<SignInOptionProps>;
  /** On the account page of an account registered as Android. */
  androidAccountNote: string;
}
