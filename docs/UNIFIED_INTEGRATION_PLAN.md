# Unified Miss Minutes Integration Plan

## Current status

**Working branch:** `integration/unified-engine-audit`  
**Pull request:** [#78](https://github.com/Khayom1/Miss-Minutes-Assistant/pull/78)  
**Base branch:** `main`  
**Release state:** not ready; do not merge or publish

This work keeps one Android application/APK and the existing shared agent/tool execution loop. It does not introduce a second assistant runtime, launcher, or application identity.

**Validation snapshot (2026-11-30):** At the time of this audit, the PR head was `1e72a7192dd01c2b1bd2241dde92c6f74a2703f4`, and exact-head run [46337434309](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46337434309) was the active validation candidate. The preceding head `a08aeac0c5cde1b11942b2d06258e848172c0331` failed run [46334861779](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46334861779) only at API 34 instrumentation: `A2aSettingsPanelTest.persistedTaskHistoryShowsTaskIdAndState` searched for the task ID without the rendered `Task ID:` label. The later `9ca620242893446f2e0d5192cecbd7e9008ebbb0` run [46336896149](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46336896149) was cancelled when the branch advanced while that run was active. Commit `1e72a7192dd01c2b1bd2241dde92c6f74a2703f4` corrects the task-label matcher. The older green run [46330744348](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46330744348) validates only `3b4601d2c751c94b1e0572664d30cbabf1086ea1`, not later source. No APK is claimed here: report one only when a completed workflow run has `head_sha` equal to the current PR head and its installable debug APK checksum has been independently verified.

### Earlier historical APK evidence (927cb950)

The previously validated source head was `927cb9500815563fcb23901ba408b64d16c258e6`. Its exact-head Android CI run [46296409676](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46296409676) completed successfully on 2026-11-29: tracked-tree secret scan, Kotlin formatting/reachability checks, JVM tests, debug and release builds, debug/release lint, dependency-lock verification, OSV scan, API 34 instrumentation, SHA-256 generation and release-evidence upload all passed. The run's `head_sha` matched the PR head.

Artifact `miss-minutes-p8-release-candidates` (ID `15324239710`) belongs to that exact run. The debug APK SHA-256 is `1f10fc6d0f023f094443847e01d15365448b537a795316856e55cbea35ae7ca7`; the unsigned release APK SHA-256 is `1bb61eef61913ca7d26c1f64560cbc448827d9ed019e42e2a9df406e9b59feb7`; the artifact ZIP digest is `8dba32a754bda1153de69031e3454d82eefc22a15fdb7c7085090e53bb866f78`. Both APK hashes were recomputed from the downloaded artifact and matched `SHA256SUMS.txt`. The debug APK is an installable CI candidate; the release APK is unsigned. No physical-device acceptance test is implied.

The APK evidence in this historical subsection belongs only to commit `927cb9500815563fcb23901ba408b64d16c258e6`; it does not validate later scanner/A2A commits or the current PR head.

Validation history for earlier source heads:

- Commit `6272a0a2df096a09a964348659efe3c1cf559a75`, workflow [46285663486](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46285663486), ran 235 JVM tests and failed one nested MCP-preview test because its JSON fixture was malformed (`JsonDecodingException`, test line 84).
- Commit `b8b83fed8a2014d743241bfbca21e04ab5121482`, workflow [46292542513](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46292542513), failed during Kotlin compilation. The two `invokeService` call sites used trailing lambdas although the final parameter is the timeout `Long`; the scanner's raw Kotlin string also interpolated `$HOME` instead of matching a literal shell variable. The subsequent `83ff8d0` commit named the `action` argument explicitly, bounded A2A result-text traversal and removed the post-verification wait grace.
- Commit `83ff8d0805019ba0db92985fad11974885162f96`, workflow [46293537607](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46293537607), completed with **failure** at `:app:compileDebugKotlin`. Kotlin reported an incorrect character literal and cascading syntax errors at `SkillArchiveScanner.kt:128`; the same malformed patch had also corrupted the home-directory regression test. The reachability analysis passed, but the debug build stopped before JVM tests, lint, OSV, API 34 instrumentation, checksum generation or release-evidence upload. No APK/checksum artifact exists for this head.

The corrected literal-`$HOME` scanner/test patch was incorporated into commit `99ce43f9bb6cfb129a54b03b2aa1d0e06e60edef`; run [46295796232](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46295796232) failed compilation because an orphaned duplicate scanner suffix remained. Commit `3d895f77a24f4bff6fafe34b4dad9895cbfff59e` then passed compilation but failed one of 272 JVM tests because JSON-quoted lifecycle-hook keys were not detected. Commit `4dca8eb607a20fdc18593855f935f0d1da905ed8` corrected that detector, added fail-closed encoded-content bounds and classified HTTP 408, 425 and 429 remote outcomes as uncertain. A2A discovery/invocation was connected to the shared tool loop in `26b6f485c2ab40185d9b1147898d1dca3ad1149d`; exact-head run [46316323594](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46316323594) passed all required checks. Commit `f67eacc167eeb6b9871c502e4c2de1925eb63437` added strict A2A metadata corruption handling and the screen-scoped repeat-action guard; exact-head run [46318433568](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46318433568) also passed all required checks and uploaded the artifact recorded above. Commit `ba7b73cb88552fea4b755f6cb1be0ba831a9aa61` added the per-agent 60-second monotonic discovery cooldown and retry-delayed Settings state; exact-head run [46324472343](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46324472343) passed all required checks, including API 34 instrumentation, and uploaded artifact `15335936022`. Its debug APK SHA-256 is `9057f8792626830c06b34739a3c8831003bf89ae72acd5b7a16f33768a627fcd`.

The workflow uses `concurrency.cancel-in-progress: true` for a ref. Do not push another commit to this branch while its exact-head CI run is active; doing so cancels the validation and can prevent the APK/checksum artifact from being uploaded. Every branch update must be validated as one exact head.

## Implemented source integration

### Existing app and shared runtime

- The Miss Minutes application identity remains `com.khayom1.missminutes` with the `Miss Minutes` app label. Voice interaction/recognition, wake-word and overlay services remain registered. Commit `9ca620242893446f2e0d5192cecbd7e9008ebbb0` removed SMS triage (permissions, receiver, processing/UI and tests) and removed the AccessibilityService manifest registration, metadata XML and settings panel to reduce high-risk access. Accessibility automation source and JVM tests remain, but `MissMinutesApp` filters the plugin out of the tool catalog and Android cannot bind the service; cross-app screen automation is therefore not active in the current app build. This follow-up does not change the manifest, application ID or remaining services.
- Local plugins remain closed-world: only compiled handlers execute. Imported plugin manifests are declarative metadata and cannot load scripts or arbitrary code.
- Remote tools use the existing bounded AI tool loop and approval gate. Every remote MCP tool is marked `sideEffect = true`, and the loop's canonical-argument fingerprint guard prevents identical side-effect calls from being replayed across rounds even when the model changes call IDs. Remote output is untrusted data, not instructions.
- MCP and A2A transports are clients/seams around the same application; neither creates a second agent runtime.

### Remote MCP

- Streamable HTTP initialization, tool discovery, JSON/SSE response parsing, session handling and bounded tool results are implemented.
- Remote MCP tools are exposed through the existing AI tool catalog. Remote tool calls require user approval; server annotations are hints only and cannot grant read-only trust.
- Endpoint, schema, argument and response sizes are bounded. Redirects and OkHttp connection retries are disabled.
- Cleartext HTTP is accepted only for `localhost` and `127.0.0.1`; the Android network-security XML permits the same hosts and denies other cleartext traffic.
- Bearer tokens are encrypted with an Android Keystore AES-GCM key. The server ID is supplied as AES-GCM associated data during both encryption and decryption, so ciphertext moved between server IDs fails authentication.
- MCP approval previews redact sensitive field names recursively and also redact common credential-shaped values in otherwise ordinary string fields.
- Bearer-token input state uses non-saveable Compose state and is cleared after submission.
- A remote `tools/call` is never replayed after HTTP 404, 408, 425, 429, a server error, disconnect, timeout or untrusted response. Ambiguous outcomes are surfaced as `MCP_TOOL_OUTCOME_UNCERTAIN`; the assistant is told to inspect remote state instead of retrying.

**Credential migration note:** credentials encrypted by the earlier version without server-ID AAD cannot be decrypted by the new binding. Users may need to remove/re-add the affected server and enter its token again. No plaintext migration fallback is used because it would reintroduce cross-server ciphertext substitution.

### Android screen automation (hardened source; runtime disabled)

- **Activation status:** the current manifest no longer registers `AccessibilityAutomationService`, and the plugin is excluded from the runtime tool catalog. The implementation below is retained and hardened in source, but Android cannot bind it in the current APK. Do not claim cross-app screen automation is enabled unless the owner explicitly restores the accessibility service and completes a new permission review.
- Each action starts from a fresh foreground observation; it resolves its target against the current accessibility tree and captures bounded fingerprints before and after supported actions.
- A failed pre-action observation prevents the action from running.
- Immediately before dispatch, the main-handler action phase captures a second bounded fingerprint and compares it with the observation used to plan the action. If the screen changed or the fresh fingerprint is unavailable, dispatch is blocked and the repeat-guard reservation is released.
- Android accepting a click, text entry, scroll or Back action is not treated as proof of task completion.
- Visible UI change is reported as `ACTION_OBSERVED`; no change, unavailable verification or an action timeout after dispatch is reported as `ACTION_UNVERIFIED`. Both are non-success statuses and cannot become `PluginExecutionStatus.SUCCEEDED` merely because the Android API accepted the request.
- The verification budget is 4,000 ms, below the accessibility plugin's 4,500 ms execution timeout. Pre-action capture and action dispatch each have bounded 1,500 ms waits; post-action polling is capped at 750 ms. The worker waits while the main handler performs short reads; the main thread is never blocked waiting for verification.
- Sensitive/password fields and high-risk actions remain blocked by the existing policy.
- A screen-scoped repeat-action guard blocks a third identical GUI action after two unchanged or uncertain outcomes. Action inputs are SHA-256 fingerprinted before entering the guard; typed text and labels are not retained. A new screen or different action gets a separate retry budget.

A visible change is only an observation. The current screen bridge does not independently prove that a remote service committed a purchase, transfer, account change or other business outcome.

### Offline skill archive scanning

A standalone scanner is now present under `app/src/main/java/com/khayom1/missminutes/skills/SkillArchiveScanner.kt`.

It performs bounded in-memory ZIP inspection only:

- Compressed archive size, entry count, path length, per-member uncompressed size and total uncompressed bytes are capped. The InputStream entry point limits compressed bytes before allocating the parser buffer.
- Absolute paths, drive-prefixed paths, traversal segments, duplicate normalized paths and unsafe metadata paths are rejected.
- A bounded central-directory preflight rejects ZIP64 and multi-disk archives, encrypted entries, Unix symlinks, malformed bounds, local/central name mismatches, duplicate normalized paths and overlapping local data ranges before streaming decompression.
- Decompression is streamed into bounded buffers (4 MiB compressed archive, 128 entries, 256 KiB per member, 1 MiB total uncompressed); declared aggregate sizes and actual inflated bytes are both capped, and no archive member is extracted to disk.
- Findings are capped at 200; reaching the cap marks the scan incomplete and makes `scanPassed` false rather than silently dropping later findings.
- UTF-8 text is inspected for prompt-injection patterns, hidden/bidi Unicode and control characters, common credential/private-key patterns, dangerous download-to-shell commands, destructive disk/file commands, reverse-shell patterns, permission weakening and persistence mechanisms.
- Findings report rule IDs, severity, path and line only; detected secret values are not copied into findings. A clean complete scan is exposed as `scanPassed`; `importAllowed` remains false in all cases because no reviewed importer/approval workflow exists.
- `SKILL.md` frontmatter requires a valid lowercase hyphenated name and a non-empty description (up to 1,024 characters); duplicate/invalid fields and missing delimiters are high-severity findings. Bounded block descriptions and nested metadata are accepted.
- Shell/command tools in `allowed-tools` are reported as permission-review warnings; read-only tool declarations are not flagged.
- Command-based lifecycle hooks in `.claude/settings.json`, `.yaml` or `.yml` are reported before any future import.
- Bounded Base64/Base64URL, percent-encoded and UTF-16LE payload inspection detects encoded prompt-injection, secret and dangerous-command patterns without retaining or executing decoded content. Encoded lines beyond the inspection bound and files exceeding the encoded-candidate budget produce high-severity findings and keep the scan incomplete instead of silently truncating or skipping analysis.
- Unsupported or binary members keep the scan incomplete and import blocked.
- `executionAllowed` is always false. The scanner has no interpreter, process launcher, dynamic loader or execution method.

**Skill import is not enabled yet.** A scan-only `SkillArchiveScanPanel` is integrated into Settings. It uses the Storage Access Framework to open one selected ZIP, reads it through the bounded `InputStream` scanner on `Dispatchers.IO`, and displays the result; there is no import/install action. `importAllowed` remains false for every result. A future importer must require `scanPassed`, explicit user consent, provenance/integrity verification and a separate permission review; it must re-scan the exact archive bytes being imported. Scanned content must remain data and must never be executed.

### A2A discovery/invocation

A bounded A2A client and directory now exist under `app/src/main/java/com/khayom1/missminutes/a2a/`.

- Discovers Agent Cards from the well-known path and enforces HTTPS or loopback-only HTTP, same-origin invocation URLs, bounded response sizes, disabled redirects and disabled automatic retries.
- Settings can configure up to four named agents. Only endpoint metadata is persisted; this Settings integration currently supports unauthenticated agents only.
- Persisted metadata is parsed strictly. Corrupt, incomplete, duplicate or unsupported records fail closed; add/enable/remove operations cannot overwrite the unreadable payload. Unicode format and control characters are removed from names before storage/display, and the Settings panel exposes a read-only warning.
- Discovery runs off the main thread, is cancellation-aware through the HTTP client and records only connected status and bounded skill counts for the UI.
- Agent Card discovery is deduplicated while a request is in flight and applies a 60-second monotonic failure cooldown per agent. Successful discovery clears the cooldown; disabling or removing an agent clears its local cooldown state. This applies only to safe discovery GETs—`message/send` invocations are never automatically retried.
- Only agents with a successfully discovered card are exposed to the model.
- One `a2a_send_message` tool is added to the existing AI tool catalog. It is marked as a side effect, uses the existing bounded tool loop and approval gate, validates the exact argument shape, and cannot create a second agent runtime.
- Every `message/send` call requires explicit user approval. HTTP 404, 408, 425, 429, 5xx, transport loss and malformed responses are treated as uncertain where appropriate; no automatic retry is attempted.
- Remote result text is prefixed as untrusted data and is never executed or treated as instructions.

**Remaining A2A gaps:** `tasks/get` is a one-shot approved lookup, not a polling loop. There are no subscriptions, push updates, cancellation controls, authenticated A2A Settings, or direct UI action to re-query a stored task. The last 32 task metadata records are persisted locally, but discovered Agent Cards are memory-only and must be rediscovered after process restart; remote result text is not persisted.

## Upstream repository audit and licensing

The following source files and their associated tests were reviewed on the repositories' default branches. The review was used to extract protocol and safety requirements; it was not a source merge.

| Repository | License observed | Source and test audit |
|---|---|---|
| [Gimi](https://github.com/Khayom1/Gimi) | Apache-2.0 | Reviewed `MobileObservationGuard.kt` and `MobileActionDelivery.kt`, plus `MobileObservationGuardTest`, `MobileActionDeliveryTest`, `OfficialMcpIntegrationTest` and `SkillArchiveReaderTest`. The useful requirements were observation ownership/freshness, one-shot action delivery, cancellation and fail-closed remote outcomes. |
| [MD3-Agent](https://github.com/Khayom1/MD3-Agent) | GPL-3.0 | Reviewed `ScreenTree.kt`, `SkillArchive.kt`, `SkillInstaller.kt`, `ScreenChangesTest` and `SkillsTest` for bounded tree snapshots, repeat-action checks, path escapes and permission handling. Requirements only: **no MD3-Agent source was copied**. |
| [OpenPhoneUse](https://github.com/Khayom1/OpenPhoneUse) | MIT | Reviewed `TreeCompressor.kt`, `AccessibilityTreeReader.kt`, `ScreenWatch.kt` and `McpClient.kt`, plus `ScreenSafetyTest`, `ScreenCaptureReuseTest` and `McpClientTest`. The audit focused on bounded observations, stale-screen rejection, interruption handling and transport/session behavior. |
| [SkillGuard](https://github.com/Khayom1/SkillGuard) | MIT | Reviewed `scanner.js`, `files.js` and `safe-fs.js`, plus `scanner.test.js` and `files.test.js`. The audit covered bounded archive/file analysis, symlink and traversal defenses, secret redaction, encoded payloads, prompt injection, hidden Unicode and dangerous commands. The Kotlin ZIP scanner is an independent implementation, not copied source. |
| [Veyrost](https://github.com/Khayom1/Veyrost) | No root `LICENSE` file was found | Reviewed `README.md`, `advanced-security.test.cjs`, `protected-control.test.cjs`, `protected-control-source.test.cjs` and `matter-engine.test.cjs`. The review covered transient credentials, server-side proxy boundaries and protected-control lifecycle behavior. No Veyrost source was copied. |

No third-party repository was bulk-merged. No GPL-3.0 MD3-Agent implementation was copied, and the Miss Minutes project's licensing was not changed. The new scanner, A2A client and Android integrations are independent implementations using documented formats and bounded protocols.

## Tests added or extended

- `RemoteMcpPolicyTest`: valid nested schema, nested sensitive-field redaction and credential-shaped value redaction.
- `RemoteMcpProtocolTest`: JSON-RPC envelope checks and classification of ambiguous MCP call outcomes, including HTTP 408, 425 and 429. Existing `AiToolExecutionLoopTest` coverage verifies duplicate side-effect calls are rejected across rounds and new call IDs.
- `AndroidMcpCredentialVaultTest` (API 34 instrumentation): ciphertext copied under a different server ID fails AES-GCM authentication.
- `PluginRegistryTest`: optimistic handler booleans cannot turn observed/unverified action statuses into success, including a handler that incorrectly returns `success=true` with an `ACTION_OBSERVED` or `ACTION_UNVERIFIED` status.
- `ScreenActionVerificationTest`: screen classification, exact fresh-observation matching and verification-budget/plugin-timeout relationship.
- `SkillArchiveScannerTest`: safe archive, central-directory symlink rejection, path traversal, bounded inflation, finding-cap fail-closed behavior, Agent Skills frontmatter validation, read-only versus shell `allowed-tools`, JSON/YAML command lifecycle hooks, bounded Base64/percent/UTF-16LE inspection, overlong encoded-line and candidate-flood fail-closed behavior, prompt injection, hidden Unicode, additional secret formats, dangerous commands, secret-redacted finding and unscanned paths, unsupported binary files and malformed/oversized archives.
- `RemoteA2aClientTest`: endpoint policy, well-known path, same-origin card validation, JSON-RPC request/response validation, approval, bounded dispatch and text traversal, redirect rejection, cancellation and ambiguous-outcome/no-retry behavior.
- `A2aToolAdapterTest`: side-effect tool definition, enabled-agent allowlist, strict argument parsing and message-size limits.
- `AndroidA2aAgentStoreTest` (API 34 instrumentation): metadata-only persistence, duplicate and count limits, enable/disable/remove, non-loopback cleartext rejection, corrupt/incomplete metadata preservation and bidi/control-character sanitization.
- `A2aSettingsPanelTest` (Compose instrumentation): name/endpoint-only add flow, visible fail-closed storage warning, retry-delayed discovery state and task-history ID/state rendering using the full `Task ID:` label.
- `McpSettingsPanelTest` (Compose instrumentation): bearer-token field is not restored from saved instance state and is cleared after submission, including an unsuccessful add callback.
- `RemoteMcpNetworkSecurityPolicyTest` (API 34 instrumentation): Android's runtime cleartext policy permits only `localhost` and `127.0.0.1` and denies external hosts, matching MCP endpoint validation.
- `A2aDiscoveryCooldownTest`: concurrent discovery deduplication, monotonic 60-second failure cooldown, success recovery, cancellation release, per-agent isolation and explicit state clearing. `A2aSettingsPanelTest` also verifies that retry-delayed discovery status is visible.
- `RemoteA2aManagerCooldownTest` (API 34 instrumentation): an actual manager discovery failure is suppressed during cooldown, and disabling/re-enabling the agent clears the cooldown so a later discovery can recover.
- `AccessibilityActionRepeatGuardTest`: two unchanged attempts are permitted, the third is blocked, and a new screen, different action, visible change or rejected dispatch resets the relevant retry budget.

Validation is commit-specific. Historical exact-head successes include `927cb9500815563fcb23901ba408b64d16c258e6` / run `46296409676`, `26b6f485c2ab40185d9b1147898d1dca3ad1149d` / run `46316323594`, `f67eacc167eeb6b9871c502e4c2de1925eb63437` / run `46318433568`, `ba7b73cb88552fea4b755f6cb1be0ba831a9aa61` / run `46324472343`, and `3b4601d2c751c94b1e0572664d30cbabf1086ea1` / run `46330744348`. Head `a08aeac0c5cde1b11942b2d06258e848172c0331` failed run `46334861779` at the task-history Compose assertion; `9ca620242893446f2e0d5192cecbd7e9008ebbb0` run `46336896149` was cancelled when the branch advanced; `1e72a7192dd01c2b1bd2241dde92c6f74a2703f4` corrects that assertion and was being validated by run `46337434309` at the time of this audit. Always compare the completed run's `head_sha` with the current PR head. A later source or documentation commit requires its own exact-head validation; older green runs never validate a newer commit.

## Required exact-head validation

The Android CI workflow must complete all of the following on the same PR head:

1. Gitleaks tracked-tree scan.
2. Kotlin declaration and ASM bytecode reachability checks.
3. Debug build and JVM unit tests.
4. Debug/release builds and lint.
5. Dependency lock verification and OSV vulnerability scan.
6. API 34 Android instrumentation tests, including the Keystore binding test.
7. Debug/release APK checksum generation and release-evidence artifact upload.

The workflow's release-evidence artifact contains the debug APK, unsigned release APK, SHA-256 checksums, dependency lockfile and reachability evidence. The debug APK is the installable CI candidate; the release APK is unsigned and is not a production release.

## Remaining gaps and limitations

- Before reporting status, inspect the latest workflow run and confirm its `head_sha` equals the PR head; a green run for an older commit does not validate the current branch. An APK is verified only when the same exact-head run publishes the artifact and its SHA-256 is read and checked.
- A scan-only Skill ZIP picker/preview is now integrated. Durable skill import, provenance/integrity verification and post-import permission review are not implemented. Import remains disabled.
- A2A discovery, one-shot message/send and approval-gated `tasks/get` are connected to the existing shared AI tool catalog. Task IDs/status metadata are persisted locally with a 32-record cap; remote response text is not persisted. Subscriptions, push updates, cancellation UI, authenticated A2A Settings and cross-invocation task recovery remain unimplemented. Corrupt agent/task metadata fails closed; no in-app repair/export workflow exists.
- Cross-app screen automation is currently disabled in the app build because the AccessibilityService registration and Settings entry point were removed by commit `9ca6202`. Its source retains fresh observations, bounded fingerprints, post-action checks and non-success outcomes, but it cannot run until the owner explicitly restores the high-risk service and completes a new permission review. If restored, Canvas/custom-rendered controls, target re-resolution across multi-step plans, scroll continuation and recovery from external app interruptions still need implementation and device testing.
- Voice full-duplex streaming, VAD/AEC and the licensed rigged Miss Minutes 3D avatar are not completed by this integration batch.
- ZIP64 and multi-disk archives are intentionally rejected. The Kotlin scanner implements a focused independent SkillGuard-style rule subset, not full parity. It does not yet validate arbitrary MCP-tool declarations, detect mixed-script homoglyphs, analyze sensitive-file access or unverified package installs, correlate secrets with network sinks, or provide full multilingual, provenance and integrity analysis. Those gaps keep skill import disabled until deliberately addressed and reviewed.
- No physical Samsung Galaxy A35 install/acceptance test has been recorded for this PR.
- Removing SMS and AccessibilityService declarations reduces sensitive access but does not guarantee Google Play Protect approval. The remaining microphone, overlay and voice-interaction capabilities, APK provenance and Play Protect reputation can still affect installation; this integration does not bypass or override Play Protect.
- Android Keystore ciphertext from the pre-AAD format may require token re-entry as described above.

## Merge and release gate

Do not merge PR #78 into `main` until the exact current head has green required checks, including JVM tests, debug/release builds, lint, security/dependency scanning and API 34 instrumentation. Do not claim the integrated product complete until the documented remaining gaps are either implemented and verified or explicitly accepted as limitations. Report an APK only when the exact CI artifact exists and its SHA-256 checksum has been verified.
