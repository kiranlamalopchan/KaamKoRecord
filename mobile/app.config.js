// What differs between a build that talks to a laptop and one for the
// stores, on top of app.json. EAS names the profile in EAS_BUILD_PROFILE;
// a local `expo run:ios` / `expo start` has none and counts as development.
const profile = process.env.EAS_BUILD_PROFILE || "development";
// production, production-apk and production-wear (the Wear OS bundle).
const forStore = profile.startsWith("production");

// The phone builds share a number. Wear OS can ship fixes independently.
// Raise the relevant number before uploading a new store build.
const BUILD_NUMBER = 28;
const WEAR_BUILD_NUMBER = 30;

module.exports = ({ config }) => ({
  ...config,
  ios: {
    ...config.ios,
    buildNumber: String(BUILD_NUMBER),
    infoPlist: {
      ...config.ios.infoPlist,
      // Plain http to a laptop on the Wi-Fi, and its media — never in a store build.
      ...(forStore ? {} : { NSAppTransportSecurity: { NSAllowsLocalNetworking: true, NSAllowsArbitraryLoadsInMedia: true } }),
    },
  },
  android: {
    ...config.android,
    versionCode: profile === "production-wear" ? Math.max(BUILD_NUMBER, WEAR_BUILD_NUMBER) : BUILD_NUMBER,
    // The Firebase file comes from an EAS file secret on a build server; the
    // checked-out copy is for a laptop only and is not in git.
    googleServicesFile: process.env.GOOGLE_SERVICES_JSON || config.android.googleServicesFile,
    // The template asks for the debug overlay's permission; a store build has no overlay.
    blockedPermissions: forStore ? ["android.permission.SYSTEM_ALERT_WINDOW"] : config.android.blockedPermissions,
  },
  plugins: config.plugins.map((plugin) =>
    Array.isArray(plugin) && plugin[0] === "expo-build-properties"
      ? [plugin[0], { ...plugin[1], android: { ...(plugin[1].android || {}), usesCleartextTraffic: !forStore } }]
      : plugin,
  ),
  extra: {
    ...config.extra,
    // The "Server" line under Sign in: for pointing a build at a laptop.
    devServerPicker: !forStore,
  },
});
