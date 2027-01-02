const { withAndroidManifest } = require('expo/config-plugins');

const documentsProvider = 'android.content.action.DOCUMENTS_PROVIDER';

// On Android 11 an update can hide a provider even while its folder grant
// survives. Match the same providers as the system document picker.
module.exports = function withProviderQueries(config) {
  return withAndroidManifest(config, (config) => {
    const manifest = config.modResults.manifest;
    const queries = (manifest.queries = manifest.queries || []);
    const declared = queries.some((query) =>
      query.intent?.some((intent) =>
        !intent.data && !intent.category &&
        intent.action?.some((action) => action.$['android:name'] === documentsProvider)
      )
    );
    if (!declared) {
      queries.push({ intent: [{ action: [{ $: { 'android:name': documentsProvider } }] }] });
    }
    return config;
  });
};
