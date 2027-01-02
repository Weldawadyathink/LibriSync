const path = require('path');
const { getDefaultConfig } = require('expo/metro-config');
const { widevineEnabled } = require('./scripts/widevine');

const config = getDefaultConfig(__dirname);

// A build without Widevine gets src/widevine/off.ts instead of the folder's index, so
// nothing else in there reaches the bundle. See docs/widevine-builds.md.
if (!widevineEnabled()) {
  const folder = path.join(__dirname, 'src', 'widevine') + path.sep;
  const off = `${folder}off.ts`;

  config.resolver.resolveRequest = (context, moduleName, platform) => {
    const resolved = context.resolveRequest(context, moduleName, platform);
    if (!resolved.filePath?.startsWith(folder) || resolved.filePath === off) return resolved;
    if (resolved.filePath === `${folder}index.tsx`) return { type: 'sourceFile', filePath: off };
    throw new Error(
      `${context.originModulePath} imports ${moduleName}. This build has no Widevine: `
        + 'import src/widevine itself, not a file in it.',
    );
  };
}

module.exports = config;
