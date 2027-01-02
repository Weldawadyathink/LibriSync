import React, { useState } from 'react';
import { View, Text, TouchableOpacity } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useStyles } from '../hooks/useStyles';
import type { Theme } from '../hooks/useStyles';
import { useTheme } from '../styles/theme';
import type { SignInOptionProps } from './types';

/**
 * Advanced → Enable Widevine Support. Audible gives its Widevine editions to Android
 * registrations only, so enabling support means signing in as one.
 */
export default function SignInOption({ options, family, onChange, disabled }: SignInOptionProps) {
  const styles = useStyles(createStyles);
  const { colors } = useTheme();
  const enabled = family === 'android';
  // Open from the start when it is already on, so it isn't kept unseen.
  const [open, setOpen] = useState(enabled);

  // Nothing to offer when Android isn't available. The quality setting can make Android
  // the default; the box then shows ticked, so the choice stays visible and reversible.
  if (!options?.available.includes('android')) return null;

  return (
    <View style={styles.advanced}>
      <TouchableOpacity
        style={styles.toggle}
        onPress={() => setOpen(!open)}
        accessibilityRole="button"
        accessibilityState={{ expanded: open }}
        disabled={disabled}
      >
        <Text style={styles.caption}>Advanced</Text>
        <Ionicons name={open ? 'chevron-up' : 'chevron-down'} color={colors.textSecondary} size={16} />
      </TouchableOpacity>
      {open && (
        <TouchableOpacity
          style={styles.checkboxRow}
          onPress={() => onChange(enabled ? 'iphone' : 'android')}
          accessibilityRole="checkbox"
          accessibilityState={{ checked: enabled }}
          disabled={disabled}
        >
          <Ionicons
            name={enabled ? 'checkbox' : 'square-outline'}
            color={enabled ? colors.accent : colors.textSecondary}
            size={24}
          />
          <View style={styles.checkboxText}>
            <Text style={styles.checkboxLabel}>Enable Widevine Support (Experimental)</Text>
            <Text style={styles.caption}>
              Signs this account in as Android, which Audible gives its xHE-AAC and
              Dolby Atmos downloads to. Choose them in Settings → Audible Audio Quality.
            </Text>
          </View>
        </TouchableOpacity>
      )}
    </View>
  );
}

const createStyles = (theme: Theme) => ({
  advanced: {
    marginTop: theme.spacing.lg,
    gap: theme.spacing.sm,
  },
  toggle: {
    flexDirection: 'row' as const,
    alignItems: 'center' as const,
    justifyContent: 'center' as const,
    gap: theme.spacing.xs,
    padding: theme.spacing.sm,
  },
  caption: {
    ...theme.typography.caption,
    color: theme.colors.textSecondary,
  },
  checkboxRow: {
    flexDirection: 'row' as const,
    alignItems: 'flex-start' as const,
    gap: theme.spacing.md,
    padding: theme.spacing.md,
  },
  checkboxLabel: {
    ...theme.typography.body,
    fontWeight: '600' as const,
  },
  checkboxText: {
    flex: 1,
    gap: theme.spacing.xs,
  },
});
