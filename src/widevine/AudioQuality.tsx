import React, { useEffect, useState } from 'react';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { ExpoRustBridge, getAllAccounts } from '../../modules/expo-rust-bridge';
import { useStyles } from '../hooks/useStyles';
import type { Theme } from '../hooks/useStyles';
import { formatAudibleAccountName, needsAndroidRegistration } from '../services/providers/audible';
import { getDatabasePath } from '../utils/appPaths';
import { getAudibleQuality, getWidevineCapabilities, setAudibleQuality } from './native';
import type { AudioQualityProps, AudibleQuality } from './types';

/**
 * Settings → Audible Audio Quality. xHE-AAC and Spatial are the renditions the Audible
 * app plays, kept exactly as Audible encoded them (Spatial keeps every channel); Audible
 * serves them under Widevine, which the download engine decrypts on this phone.
 */
export default function AudioQuality({ onOpenAccounts }: AudioQualityProps) {
  const styles = useStyles(createStyles);
  const [quality, setQuality] = useState<AudibleQuality>(getAudibleQuality);
  // Whether this device can decrypt the higher renditions; null until known.
  const [capable, setCapable] = useState<boolean | null>(null);
  const [reason, setReason] = useState<string | null>(null);
  const [format, setFormat] = useState<'m4b' | 'mp3'>('m4b');

  useEffect(() => {
    setQuality(getAudibleQuality());
    const caps = getWidevineCapabilities();
    if (caps) {
      setCapable(caps.usable);
      setReason(caps.unavailable_reason);
    }
    // The format only decides the picker's hints.
    const formatResult = ExpoRustBridge.getDownloadFormat();
    if (formatResult.success && formatResult.data) {
      setFormat(formatResult.data.format === 'mp3' ? 'mp3' : 'm4b');
    }
  }, []);

  const label = (value: AudibleQuality): string => {
    switch (value) {
      case 'standard': return 'Standard (AAC-LC)';
      case 'xhe': return 'xHE-AAC (original)';
      case 'spatial': return 'Spatial (Dolby)';
    }
  };

  const handlePress = () => {
    const note = capable === false
      ? ` This device can't decrypt the higher renditions: ${reason ?? 'no Widevine L1'}`
      : '';
    Alert.alert(
      'Audible Audio Quality',
      'Which rendition of an Audible book to download. xHE-AAC and Spatial are the versions the Audible app plays, kept exactly as Audible encoded them (Spatial keeps every channel); they are decrypted on this phone through its Widevine DRM and need the Single file format. Standard is the AAC-LC file, as before.' + note,
      [
        {
          text: label('xhe') + (format === 'mp3' ? ' (needs Single file)' : ''),
          onPress: () => handleChange('xhe'),
        },
        {
          text: label('spatial') + (format === 'mp3' ? ' (needs Single file)' : ''),
          onPress: () => handleChange('spatial'),
        },
        { text: label('standard'), onPress: () => handleChange('standard') },
        { text: 'Cancel', style: 'cancel' },
      ],
    );
  };

  const handleChange = async (value: AudibleQuality) => {
    const previous = quality;
    setQuality(value);
    try {
      setAudibleQuality(value);
    } catch (error: any) {
      // The engine still has the old setting; show that, not the choice that failed.
      setQuality(previous);
      console.error('[AudioQuality] Failed to save Audible audio quality:', error);
      Alert.alert('Error', error?.message || 'Failed to update Audible audio quality');
      return;
    }
    if (value !== 'standard' && capable !== false) await offerAndroidSignIn(value);
  };

  /**
   * Audible serves xHE-AAC and Spatial to Android registrations only. An iPhone account
   * has to sign in again, as Android, before its books come in the chosen quality.
   */
  const offerAndroidSignIn = async (value: AudibleQuality) => {
    try {
      const accounts = (await getAllAccounts(getDatabasePath(), 'audible'))
        .filter(needsAndroidRegistration);
      if (accounts.length === 0) return;
      const names = accounts.map(formatAudibleAccountName).join(', ');
      // The picker's labels carry a parenthetical that does not read in a sentence.
      const rendition = value === 'xhe' ? 'xHE-AAC' : 'Spatial audio';
      Alert.alert(
        'Sign In Again as Android',
        `Audible offers ${rendition} only to accounts registered as an `
          + `Android phone, and this is registered as an iPhone: ${names}.\n\n`
          + 'In Accounts, select it and tap Sign In Again with the same Amazon login. It is '
          + 'then registered as Android, and your library and downloads are kept. Until then '
          + 'its books download in Standard quality.',
        [
          { text: 'Not Now', style: 'cancel' },
          { text: 'Open Accounts', onPress: onOpenAccounts },
        ],
      );
    } catch (error) {
      console.warn('[AudioQuality] Could not check the Audible registrations:', error);
    }
  };

  return (
    <View style={styles.settingItem}>
      <View style={styles.settingInfo}>
        <Text style={styles.settingLabel}>Audible Audio Quality</Text>
        <Text style={styles.settingDescription}>
          Which rendition of an Audible book to save. xHE-AAC and Spatial are the
          Audible app's own versions, decrypted on this phone and kept exactly as
          encoded. Standard is the AAC-LC file.
          {capable === false ? ' This device cannot decrypt the higher renditions.' : ''}
        </Text>
      </View>
      <TouchableOpacity style={styles.button} onPress={handlePress}>
        <Text style={styles.buttonText}>{label(quality)}</Text>
      </TouchableOpacity>
    </View>
  );
}

const createStyles = (theme: Theme) => ({
  settingItem: {
    flexDirection: 'row' as const,
    justifyContent: 'space-between' as const,
    alignItems: 'center' as const,
    backgroundColor: theme.colors.backgroundSecondary,
    padding: theme.spacing.md,
    borderRadius: 8,
    marginBottom: theme.spacing.sm,
    borderWidth: 1,
    borderColor: theme.colors.border,
  },
  settingInfo: {
    flex: 1,
    marginRight: theme.spacing.md,
  },
  settingLabel: {
    ...theme.typography.body,
    fontWeight: '600' as const,
    marginBottom: theme.spacing.xs,
  },
  settingDescription: {
    ...theme.typography.caption,
  },
  button: {
    backgroundColor: theme.colors.backgroundTertiary,
    paddingHorizontal: theme.spacing.md,
    paddingVertical: theme.spacing.sm,
    borderRadius: 6,
    borderWidth: 1,
    borderColor: theme.colors.border,
  },
  buttonText: {
    ...theme.typography.body,
    fontSize: 14,
  },
});
