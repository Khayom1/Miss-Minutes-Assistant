# Miss Minutes Assistant

A native Android assistant project built around a single application and a shared agent runtime. The project combines voice-assistant integration, a user-controlled floating overlay, AI/tool orchestration, and carefully bounded integrations for external agent protocols.

> **Project status:** Active development. The repository contains implementation and security controls for several integrations, but not every capability described in the integration plan is enabled for end users. Check the current source, CI results, and release artifacts before treating a build as production-ready.

## What works today

| Capability | Current scope |
|---|---|
| Typed assistant chat | API-backed replies using a configured DeepSeek API key and a network connection |
| Interface languages | English, Russian and Tajik |
| Speech input | Requests the selected Android recognition locale: `en-US`, `ru-RU` or `tg-TJ`; availability and accuracy depend on the device recognizer |
| Android entry points | App launcher, user-selected assistant role, user-started floating shortcut and optional wake-word listening |
| Local data | Guest conversations are stored locally; local storage is not offline AI inference |
| Local model inference | Not bundled or enabled in this revision |
| Cross-app automation | Not enabled in this revision |

When you deliberately request an AI reply, the selected conversation context and any selected memory context, when enabled, are sent to the configured API. Check permission and memory settings before use. Tajik recognition quality and performance on a physical Galaxy A35 have not been verified.

## Moving to another phone

Use **Settings → Backup and restore** on a build that provides this panel. Choose
what to export, set a backup password (at least 10 characters), and save the
encrypted file to a location you can access on the destination. Keep the password
separately. On the destination, choose the file, inspect the preview and conflict
policy, then deliberately confirm Restore. Keep the old app and its data until
an actual test restore is confirmed. Exports are bounded; verify the expected
records on the destination before removing the old installation.

This is a backup of selected stored data, not a copy of the entire current screen.
Unsent composer text and detached recovery drafts are not included. If needed,
preserve them separately by deliberate copying to a location you control; do not
send them to an AI provider just to save them. API keys, Android permissions and
plugin consent are excluded. Check restored app settings and destination consent
before using the assistant. See [draft and backup boundaries](docs/CHAT_DRAFT_DURABILITY.md#manual-backup-and-phone-transfer).
Do not rely on the phone migration tool to transfer app-private data. The manual
path is present in source; cross-phone, Smart Switch and physical Galaxy A35
round-trip results, and parity with any installed APK, are not established here.

The local conversation store also requires a standalone restore transaction; a
nested transaction on the same database and thread is rejected before mutation.
This check does not guarantee cross-device migration or whole-application
rollback.

## Overview

Miss Minutes is designed as an Android-native personal assistant with a modular architecture:

- **Android voice integration** — voice interaction, speech recognition, microphone-based wake-word service, and launcher entry point.
- **Floating assistant overlay** — a foreground service for a user-started floating assistant shortcut.
- **AI and agent runtime** — a shared execution path for assistant actions and tool integrations rather than separate competing runtimes.
- **MCP integration** — bounded Streamable HTTP communication, schema validation, approval-gated remote tool calls, and Android Keystore-backed credential protection.
- **A2A integration** — bounded Agent Card discovery and approval-gated agent messaging.
- **Offline skill inspection** — static ZIP scanning with resource limits; scanned content is not extracted or executed.
- **Android-first implementation** — Kotlin, Jetpack Compose, coroutines, and Android platform services.

The application package identity is `com.khayom1.missminutes`.

## Current technical baseline

Values below are taken from the current Gradle configuration on the `main` branch.

| Component | Configuration |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose + Material 3 |
| Android Gradle Plugin | 8.13.2 |
| Kotlin plugins | 2.4.21 |
| Java/JVM target | 17 |
| Compile SDK | 36 |
| Target SDK | 36 |
| Minimum SDK | 34 (Android 14) |
| Application ID | `com.khayom1.missminutes` |
| Version code | 4 |
| Version name | 0.4.0 |
| Build system | Gradle Kotlin DSL |

Dependency versions and locks are maintained in the Gradle build files. Consult those files rather than assuming versions from this overview are permanent.

## Response and speech reliability

- The shared AI loop reserves result capacity before executing tool calls and rejects blank or oversized final replies. Oversized tool results are shortened without splitting UTF-16 surrogate pairs. These checks do not grant additional tool permissions or retry a failed action.
- **Assistant-role status:** The assistant-role panel refreshes when returning from Android settings. The internal speech-capability query adapter remains query-only; it does not start capture, download a speech model or enable cloud fallback.
- **Bounded Android assistant-role recognition:** Before forwarding recognition results, the role adapter validates the complete transcript-alternatives field: one to 32 alternatives, each no longer than 16,384 UTF-16 code units, with well-formed UTF-16. Invalid partial observations are ignored; invalid final observations report no match. A synchronous stop failure retires only the observed recognition session, without retiring its replacement. These checks validate callback data; they do not cap platform Bundle or IPC allocation, add permissions, or establish speech-recognition accuracy.
- [AI response reliability](docs/AI_RESPONSE_RELIABILITY.md) and [speech capability validation](docs/SPEECH_CAPABILITY.md) explain the bounded fixtures and remaining device-validation limits.
- **Chat draft and accessibility:** Localized Cancel and polite pending status, draft retention across configuration-style recreation, explicit recovery of a detached draft, and scoped dictation admission. [Chat draft durability](docs/CHAT_DRAFT_DURABILITY.md) explains the limits. The [December 26 Android CI](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/51883612137) passed 139/139 API 34 emulator cases, with separate typed-chat and role diagnostics. This is not proof of process-death recovery, physical-phone operation or live-provider behavior.
- **December 28 validation:** On merged main commit `a788acd`, [Android CI](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/52281822557) passed all 159 API 34 emulator instrumentation cases, together with unit tests, builds, lint and dependency checks. Emulator results do not establish physical Galaxy A35 performance, Tajik speech-recognition accuracy, actual microphone/provider operation or screen-reader behavior.
- **Calendar outcome reliability:** reminder insertion failures now remain failures in device and plugin results and outcome audit entries; incomplete cleanup is reported explicitly. No additional permission, action or retry is introduced. [Calendar outcome validation](docs/CALENDAR_OUTCOME.md) records the synthetic Android 14 emulator evidence and its limits.

## Architecture

The Android application is kept as one app with one package identity and a shared agent/tool execution loop. Protocol adapters and platform services integrate with that runtime.

Important source areas include:

- `app/src/main/java/com/khayom1/missminutes/ai/` — AI-related implementation.
- `app/src/main/java/com/khayom1/missminutes/agent/` — agent orchestration.
- `app/src/main/java/com/khayom1/missminutes/a2a/` — Agent-to-Agent protocol integration.
- `app/src/main/java/com/khayom1/missminutes/assistant/` — Android voice-interaction and recognition services.
- `app/src/main/java/com/khayom1/missminutes/accessibility/` — accessibility-related source; availability is deliberately restricted and must not be assumed enabled.
- `app/src/main/java/com/khayom1/missminutes/overlay/` — floating overlay service.
- `app/src/main/java/com/khayom1/missminutes/voice/` — wake-word and voice service code.
- `app/src/main/java/com/khayom1/missminutes/update/` — in-app update components.
- `docs/` — integration plans, operational notes, and technical documentation.

Directory names are an orientation guide; the actual implementation and manifest declarations define what is active in a given revision.

## Security and safety model

The project uses explicit boundaries for operations that can affect a device or contact remote systems:

- Remote MCP tool calls require explicit approval.
- Ambiguous remote outcomes are not automatically replayed.
- MCP credentials are protected with Android Keystore-backed AES-GCM and bound to the server identity.
- Remote endpoints are restricted to HTTPS or permitted loopback HTTP.
- Redirects and automatic retries are disabled for sensitive remote operations.
- Accessibility observations and actions use bounded traversal, short-lived one-shot leases, and post-action verification.
- The AccessibilityService is intentionally not registered in the current manifest; cross-app automation must therefore not be considered enabled.
- Offline skill inspection is static only: archives are bounded, not extracted to disk, and never executed. Import and execution remain disabled unless a future reviewed implementation explicitly changes that policy.
- Network and microphone capabilities are declared in the manifest and require appropriate Android permission/user controls.

Review the implementation and current integration plan before changing these boundaries.

## Build

### Requirements

- Android Studio or another Gradle-capable build environment.
- JDK 17.
- Android SDK platform 36 and the corresponding build tools.
- Network access for resolving Gradle dependencies on the first build.

### Debug APK

From the repository root:

```bash
./gradlew :app:assembleDebug
```

Expected output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Tests and quality checks

Run the checks supported by the current Gradle project:

```bash
./gradlew --no-daemon testDebugUnitTest assembleDebug lintDebug assembleRelease lintRelease
```

Android instrumentation tests require an authorized device or emulator: `./gradlew --no-daemon connectedDebugAndroidTest`. Emulator results are not physical-device or screen-reader validation. Ordinary main-branch validation builds a debug APK and an unsigned release APK; signed release publication is a separately configured tag workflow.

Release signing is configured through environment variables. Provide all four values to enable the release signing configuration:

- `MM_RELEASE_KEYSTORE_PATH`
- `MM_RELEASE_KEYSTORE_PASSWORD`
- `MM_RELEASE_KEY_ALIAS`
- `MM_RELEASE_KEY_PASSWORD`

Do not commit keystores, passwords, API keys, signing credentials, or local secret files. A release build without signing variables is not proof of a distributable signed release.

## Documentation

- [Unified integration plan](docs/UNIFIED_INTEGRATION_PLAN.md) — architecture, implemented integration boundaries, validation evidence, and known gaps.
- [In-app updates](docs/IN_APP_UPDATES.md) — update flow and related implementation notes.
- [Monitoring documentation](docs/monitoring/) — project monitoring and operational records.

The integration plan is the authoritative place to check which protocol and automation capabilities are implemented, dormant, incomplete, or awaiting validation.

## Development guidelines

1. Preserve the single application ID and shared runtime architecture.
2. Keep Android permissions minimal and user-controlled.
3. Bound network responses, archive processing, traversal, timeouts, and persistent state.
4. Never retry an action when its remote outcome is uncertain unless the protocol operation is proven safe to replay.
5. Treat accessibility state as time-sensitive; verify actions instead of trusting dispatch return values.
6. Add regression tests for security boundaries and failure paths with each relevant change.
7. Update the documentation when implementation status or user-visible behavior changes.
8. Never describe planned functionality as shipped functionality.

## Project attribution

Miss Minutes Assistant is developed by **VEYROST**. Official company reference: [veyrost.com](https://veyrost.com).

This attribution identifies the product developer. It does not change the repository's licensing status, grant additional reuse rights, or claim ownership of third-party components. Third-party dependencies and assets remain subject to their respective licenses and notices.

## License

This revision does not declare an explicit repository-wide license. See dependency notices and the applicable licenses of third-party components. A public repository does not by itself grant permission to reuse or redistribute the source code.
