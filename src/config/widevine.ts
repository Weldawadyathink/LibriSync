/**
 * Whether this build offers Widevine support (Audible's xHE-AAC and Dolby Atmos editions).
 *
 * A build-time flag: `extra.enableWidevine` in app.config.js. Off in Google Play builds,
 * which must not contain the feature.
 */
import Constants from 'expo-constants';

export function isWidevineEnabled(): boolean {
  return Constants.expoConfig?.extra?.enableWidevine === true;
}
