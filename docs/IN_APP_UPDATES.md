# In-app Android updates

Miss Minutes checks the stable GitHub Release asset at:

`https://github.com/Khayom1/Miss-Minutes-Assistant/releases/latest/download/latest.json`

The feed is intentionally absent until the first signed release is published. A missing feed is shown as “No official release has been published yet”; it is not treated as a broken app.

## What the update button does

1. Checks the official update manifest over HTTPS.
2. Downloads the APK to the app-private cache.
3. Enforces a download-size limit and verifies the SHA-256 digest.
4. Verifies the APK package name, version code and signing certificate against the installed app.
5. Creates a full-install PackageInstaller session. Android displays its normal confirmation UI; the app cannot silently replace itself.

The updater requests a full-install PackageInstaller session and does not uninstall the current app first. Android decides whether the package is compatible and shows its normal confirmation UI. A mismatched signature or package identity is rejected before installation. Data preservation has not yet been validated with a release signed by the permanent key installed as the baseline, so do not promise that an in-place update preserves app data until that end-to-end upgrade test passes.

Background checks run at app startup and every 12 hours when a network connection is available. When Android notification permission is granted, a new available version also creates a system notification. The update remains visible in Settings even when notifications are disabled.

## Publishing a release

The release workflow is tag-driven. Before it can publish the first update-enabled APK, configure these repository Actions secrets:

- `MM_RELEASE_KEYSTORE_BASE64`: base64-encoded Android release keystore.
- `MM_RELEASE_KEYSTORE_PASSWORD`: keystore password.
- `MM_RELEASE_KEY_ALIAS`: signing key alias.
- `MM_RELEASE_KEY_PASSWORD`: signing key password.

Use one long-lived private signing key for every Miss Minutes update. Never commit the keystore or passwords. Losing or changing this key prevents in-place updates from being installed over builds signed with the old key.

After secrets are configured:

1. Increment `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Commit the version change to the release branch.
3. Create and push a matching tag, for example `v0.4.0` when `versionName = "0.4.0"`.
4. The workflow builds a signed APK, calculates SHA-256 and uploads `Miss-Minutes.apk` plus `latest.json` to the GitHub Release.

The release manifest contains `schemaVersion`, `packageName`, `versionCode`, `versionName`, `apkUrl`, `sha256` and release notes. The app ignores releases that are not newer than its installed version.

## First signed installation

The first release signed with the permanent release key is the required update baseline. If an already-installed debug or locally signed APK uses a different certificate, Android cannot replace it while preserving app data; the updater deliberately blocks that mismatch. Install the first permanent-key baseline once. Afterward, verify an actual signed release over that baseline before describing data-preserving updates as working.
