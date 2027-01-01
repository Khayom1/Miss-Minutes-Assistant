# Distribution channel and Android update policy

**Status: decision required before a public release.** This document records the current product constraint; it does not select a distribution channel or change Android behavior.

## Current repository behavior

The current application includes an in-app updater that downloads a signed APK from GitHub Releases and asks Android's PackageInstaller to install an update of the same application. The implementation and operational steps are documented in [In-app Android updates](IN_APP_UPDATES.md).

The app manifest and updater must be assessed together. A documentation-only statement does not make a Play-distributed build compliant.

**Verified current build layout (2027-01-01):** `app/build.gradle.kts` declares one `defaultConfig` and the standard `debug`/`release` build types; it does not currently define `productFlavors` or channel-specific variants. The main manifest `app/src/main/AndroidManifest.xml` declares `android.permission.REQUEST_INSTALL_PACKAGES`, and `UpdateManager.kt` contains the GitHub Releases feed and `PackageInstaller` path. Therefore, the matrix above describes required future separation, not an existing dual-channel implementation. No channel-specific artifact can currently be treated as isolated.

## Channel decision matrix

| Distribution channel | Update mechanism | Required product decision |
|---|---|---|
| Google Play | Google Play's own update mechanism | The Play build must not use the GitHub self-update flow. Remove the self-update permission and path from the Play-distributed variant unless a separately reviewed, policy-permitted core use genuinely applies. |
| Direct GitHub APK | User downloads and installs a signed APK through Android's system installer | Keep installation user-initiated. Explain the trust model, signing identity, update source and risks clearly. Do not silently install or bypass Android confirmation. |
| Both | Separate distribution-specific build variants and update behavior | Ensure the Play artifact has no prohibited self-update path, while the direct APK artifact retains only the explicitly reviewed user-initiated flow. Verify each merged manifest and artifact independently. |

## Google Play policy constraint

Google Play's current policy says REQUEST_INSTALL_PACKAGES is restricted to apps whose core functionality includes sending or receiving app packages and enabling user-initiated installation. The policy explicitly disallows using this permission for app self-updates, except for the stated enterprise device-management case. Apps distributed through Google Play must use Google Play's update mechanism rather than modify, replace or update themselves through another mechanism.

Official references (rechecked 2027-01-01):

- [Use of the REQUEST_INSTALL_PACKAGES permission](https://support.google.com/googleplay/android-developer/answer/12085295)
- [Developer Program Policy — Request Install Packages and Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/18977446)

This is a conditional blocker for a Google Play release while the current self-update path is included. It is not a blanket prohibition on direct APK distribution.

## Release acceptance criteria

Before claiming a distribution channel is ready:

1. The product owner records the intended channel(s): Google Play, direct APK, or both.
2. For Google Play, the Play artifact does not contain a prohibited GitHub self-update path or REQUEST_INSTALL_PACKAGES declaration without a documented, policy-permitted core use.
3. For direct APK, installation remains explicit and user-initiated through Android's system UI; package identity and signing-certificate checks remain enforced.
4. If both channels are supported, build variants are isolated and each merged manifest is inspected.
5. CI verifies the expected permission set for each artifact; release QA records artifact hashes and exact build variants.
6. Store listing, prominent disclosures and permission declarations match the actual shipped functionality.

## Ownership and handoff

- **[MM-01] Product:** obtain and record the owner's channel decision; do not infer it from the existence of an updater.
- **[MM-02] Implementation:** after the decision, implement the channel-specific update behavior without weakening signing or user-consent checks.
- **[MM-03] QA/release:** inspect merged manifests and final artifacts for every channel, then attach exact CI and artifact evidence.

Until the channel decision and artifact-level checks are complete, do not claim Google Play readiness or publish a release.
