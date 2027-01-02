#!/usr/bin/env node
/**
 * Whether this build includes Widevine: the one decision, for every layer.
 *
 * Google Play builds must not contain Widevine, so it is off unless a build asks for it:
 *   GITHUB_RELEASE=true    a GitHub release always has it
 *   ENABLE_WIDEVINE=true   any other build (F-Droid, development)
 *
 * metro.config.js imports this; Gradle, the Rust build scripts and the Dockerfile run it
 * and read `true` or `false`. See docs/widevine-builds.md.
 */
function flag(env, name) {
  const value = env[name] || '';
  if (!['', 'true', 'false'].includes(value)) {
    throw new Error(`${name} must be true or false, not "${value}"`);
  }
  return value;
}

function widevineEnabled(env = process.env) {
  const github = flag(env, 'GITHUB_RELEASE') === 'true';
  const requested = flag(env, 'ENABLE_WIDEVINE');

  if (github && requested === 'false') {
    throw new Error('GITHUB_RELEASE=true includes Widevine, but ENABLE_WIDEVINE=false leaves it out. Set only one.');
  }
  const enabled = github || requested === 'true';
  if (enabled && env.BUNDLE_TYPE === 'aab') {
    throw new Error('An AAB is for Google Play and must not contain Widevine. Unset GITHUB_RELEASE and ENABLE_WIDEVINE.');
  }
  return enabled;
}

module.exports = { widevineEnabled };

if (require.main === module) {
  try {
    console.log(widevineEnabled());
  } catch (error) {
    console.error(`Widevine: ${error.message}`);
    process.exit(1);
  }
}
