# Unified Miss Minutes Integration Plan

## Current status

**Working branch:** `integration/unified-engine-audit`  
**Pull request:** [#78](https://github.com/Khayom1/Miss-Minutes-Assistant/pull/78)  
**Base branch:** `main`  
**Release state:** not ready; do not merge or publish

This work keeps one Android application/APK, the existing package identity and the shared agent/tool execution loop. MCP, A2A and scan-only skill analysis are adapters around that runtime; they do not create a second assistant runtime or application identity.

**Last completed exact-head PR validation:** `cf4e6cbc73405e980e11d579637175b49117de8b`. Exact-head Android CI run [46454024261](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46454024261) (run #861, 2026-11-30) completed successfully with a matching `head_sha`. Secret scan, Kotlin formatting/reachability, JVM tests, Debug/Release builds, lint, dependency-lock verification, OSV, API 34 instrumentation, checksum generation and release-evidence upload all passed. Artifact [miss-minutes-p8-release-candidates](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46454024261/artifacts/15397735277) (ID `15397735277`) belongs only to this exact head. Debug APK SHA-256: `e4c788a1d900c22baded4f665183cb663ba1ce372894bcb1955b74279f9fa159`; unsigned Release APK SHA-256: `fc6c126982384176b538db10cc76b09ddff42fb33f8a85fafe4a11f66637c7f5`; artifact ZIP SHA-256: `479d818503726afa51233c6eb11fd43db832a278f6c7e62db480574e9f5240df`. All three hashes were recomputed from the downloaded artifact; the APK hashes match `SHA256SUMS.txt`. The debug APK is an installable CI candidate; the release APK is unsigned. This evidence validates `cf4e6cb` only; the lease-eligibility, late-sample and service-lifecycle fixes in this commit require their own exact-head run.

**Earlier historical exact-head validation (superseded):** `1122f9c8e868e8b511724ab424d15751a9963073`. Run [46400044530](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46400044530) (run #854) passed the same core build, lint, security and API 34 instrumentation gates. Its artifact belongs only to that older head and is superseded by run #858 for `cad933a`.

**Chat and Voice UI follow-up (committed and validated on `cad933a`):** the chat surface uses the existing single shared conversation/runtime, a bundled local SVG Miss Minutes character, a dedicated voice console, explicit one-shot on-device dictation, offline device TTS for assistant replies, microphone/voice status, privacy/connection disclosure and UI regression coverage. Dictation fills the draft and does not auto-send. The corrected history-reopen assertion passed in API 34 instrumentation on exact-head run #858. This is not full-duplex voice, wake-word conversation or a 3D mesh renderer; the character remains a 2D SVG pseudo-3D treatment.


**Manifest limitation:** the branch intentionally does not declare the cross-app `AccessibilityAutomationService` or the SMS receiver and does not request SMS permissions. The accessibility bridge and plugin handlers remain in source with fresh bounded observations and post-action verification, but cross-app automation is dormant in this APK until a separately reviewed product decision registers the service. SMS triage source is likewise not exposed. Voice interaction, recognition, wake-word and launcher-only overlay services remain declared.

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

- The existing Miss Minutes Android app identity, package name, voice interaction/recognition services, wake-word service, launcher-only overlay, local plugin registry, task orchestrator and conversation storage remain the application foundation. The current branch deliberately omits the AccessibilityService manifest entry, SMS receiver and SMS permissions; those source implementations are not active APK capabilities.
- Local plugins remain closed-world: only compiled handlers execute. Imported plugin manifests are declarative metadata and cannot load scripts or arbitrary code.
- Remote tools use the existing bounded AI tool loop and approval gate. Every remote MCP tool is marked `sideEffect = true`, and the loop's canonical-argument fingerprint guard prevents identical side-effect calls from being replayed across rounds even when the model changes call IDs. Remote output is untrusted data, not instructions.
- MCP and A2A transports are clients/seams around the same application; neither creates a second agent runtime.

### Remote MCP

- Streamable HTTP initialization, tool discovery, JSON/SSE response parsing, session handling and bounded tool results are implemented.
- Remote MCP tools are exposed through the existing AI tool catalog. Remote tool calls require user approval; server annotations are hints only and cannot grant read-only trust.
- Endpoint, schema, argument and response sizes are bounded. Redirects and OkHttp connection retries are disabled even when a caller injects a preconfigured client; a regression test verifies the transport policy cannot be weakened by injection.
- Cleartext HTTP is accepted only for `localhost` and `127.0.0.1`; the Android network-security XML permits the same hosts and denies other cleartext traffic.
- Bearer tokens are encrypted with an Android Keystore AES-GCM key. The server ID is supplied as AES-GCM associated data during both encryption and decryption, so ciphertext moved between server IDs fails authentication.
- MCP approval previews redact sensitive field names recursively and also redact common credential-shaped values in otherwise ordinary string fields.
- Bearer-token input state uses non-saveable Compose state and is cleared after submission.
- A remote `tools/call` is never replayed after HTTP 404, 408, 425, 429, a server error, disconnect, timeout or untrusted response. Ambiguous outcomes are surfaced as `MCP_TOOL_OUTCOME_UNCERTAIN`; the assistant is told to inspect remote state instead of retrying.

**Credential migration note:** credentials encrypted by the earlier version without server-ID AAD cannot be decrypted by the new binding. Users may need to remove/re-add the affected server and enter its token again. No plaintext migration fallback is used because it would reintroduce cross-server ciphertext substitution.

### Android screen automation

- The source bridge starts each action from a fresh foreground observation and resolves its target against the current accessibility tree. Every tree read is capped at 160 total visited nodes, depth 18 and a 250 ms uptime deadline checked between Android binder calls. An incomplete snapshot is explicitly marked; the output formatter reserves space for that marker inside its character cap, and the screen fingerprint fails closed instead of hashing a partial prefix when its own character budget would be exceeded. Action dispatch and verification fail closed rather than acting on a partial tree. The current manifest does not register this service, so these source-level safeguards are tested but cross-app automation is not active in the current APK.
- A failed pre-action observation prevents the action from running.
- `inspect_screen` records a one-shot, 15-second observation lease only when the rendered screen snapshot is complete and has not been truncated by the tree, output-node or character budget. A truncated observation clears the lease and cannot authorize a GUI action. Every GUI action consumes a valid lease before dispatch; missing, expired, already-consumed or fingerprint-mismatched observations fail closed. The lease stores only the SHA-256 screen fingerprint and monotonic observation time, never labels or typed content.
- A separate in-memory `ScreenObservationJournal` keeps at most 12 SHA-256 fingerprints for at most 30 seconds. It records explicit model inspections and post-action changes only; it stores no labels, text, coordinates, node IDs or action arguments. On service destruction, the shared lease and journal are cleared only if the destroyed instance still owns the connected-service slot; a stale instance cannot erase state belonging to a replacement service. Revisited screens and screens differing from the last model observation receive a short bounded note so earlier target assumptions are discarded.
- `ScreenChangeWatch` performs post-action verification only: at most 750 ms, six samples and 150 ms polling. The worker waits on a bounded latch while the main handler performs short on-demand captures. A missing/truncated snapshot, exhausted sample budget, any sample arriving after the deadline (even if unchanged), or timeout remains unverified; only an unchanged sample observed exactly at the deadline can conclude `NO_CHANGE`. There is no passive event scraping or background watch while the model is thinking.
- Immediately before dispatch, the main-handler action phase captures a second bounded fingerprint and compares it with the lease-backed observation. If the screen changed or the fresh fingerprint is unavailable, dispatch is blocked. A new `inspect_screen` call is required for every next action.
- Android accepting a click, text entry, scroll or Back action is not treated as proof of task completion.
- Visible UI change is reported as `ACTION_OBSERVED`; no change, unavailable verification or an action timeout after dispatch is reported as `ACTION_UNVERIFIED`. Both are non-success statuses and cannot become `PluginExecutionStatus.SUCCEEDED` merely because the Android API accepted the request.
- The verification budget is 4,000 ms, below the accessibility plugin's 4,500 ms execution timeout. Pre-action capture and action dispatch each have bounded 1,500 ms waits; post-action polling is capped at 750 ms. Each tree capture is additionally bounded to 250 ms between binder calls. The worker waits while the main handler performs short reads; the main thread is never blocked waiting for verification. A binder call already blocked inside Android cannot be preempted by the traversal deadline.
- Sensitive/password fields and high-risk actions remain blocked by the existing policy.
- A screen-scoped repeat-action guard blocks a third identical GUI action after two unchanged or uncertain outcomes. Action inputs are SHA-256 fingerprinted before entering the guard; typed text and labels are not retained. A new screen or different action gets a separate retry budget.
- `ACTION_OBSERVED` and `ACTION_UNVERIFIED` both map to `AgentTaskStatus.RECOVERY_REQUIRED`, even if an executor incorrectly reports `success=true`. Dependent task nodes remain pending and no automatic replay is allowed until the external effect is independently reviewed.

A visible change is only an observation. The current screen bridge does not independently prove that a remote service committed a purchase, transfer, account change or other business outcome.

### Offline skill archive scanning

A standalone scanner is now present under `app/src/main/java/com/khayom1/missminutes/skills/SkillArchiveScanner.kt`.

It performs bounded in-memory ZIP inspection only:

- Compressed archive size, entry count, path length, per-member uncompressed size and total uncompressed bytes are capped. The InputStream entry point limits compressed bytes before allocating the parser buffer and consumes a single byte if a non-conforming bulk read returns zero, preventing a no-progress loop.
- Absolute paths, drive-prefixed paths, traversal segments, duplicate normalized paths and unsafe metadata paths are rejected.
- A bounded central-directory preflight rejects ZIP64 and multi-disk archives, ZIP64 extra fields even when legacy size fields fit, unsupported general-purpose flags (including strong-encryption and masked-header flags), encrypted entries, Unix symlinks, malformed extra-field bounds, malformed record bounds, local/central name mismatches, duplicate normalized paths, CRC/size disagreement between central and local headers, invalid optional data descriptors and overlapping local record ranges (including descriptor bytes) before streaming decompression.
- The limits object enforces hard ceilings that callers cannot raise: 4 MiB compressed archive, 128 entries, 256 KiB per member, 1 MiB total uncompressed and 240 path characters. Decompression is streamed into bounded buffers; declared aggregate sizes and actual inflated bytes are both capped, and no archive member is extracted to disk.
- Findings are capped at 200; reaching the cap marks the scan incomplete and makes `scanPassed` false rather than silently dropping later findings.
- UTF-8 text is inspected for English/Russian/Tajik prompt-injection patterns, hidden/bidi Unicode and control characters, mixed-script homoglyph tokens, common credentials and sensitive file paths, dangerous download-to-shell and multi-stage download/execute chains, destructive disk/file commands, reverse shells, unsafe dynamic execution, secret-exfiltration patterns, broad privilege requests, persistence hooks, high-impact MCP/agent tool declarations and unpinned remote package installs.
- Findings report rule IDs, severity, path and line only; detected secret values are not copied into findings. Every bounded scan result also carries a SHA-256 integrity receipt with exact archive byte length and scanner rule-set version. `matchesArchive` recomputes the digest and compares it in constant time, so changed or substituted archive bytes do not match the scan receipt. `scanPassed` requires a current receipt; `importAllowed` remains false in all cases because no reviewed importer/approval workflow exists.
- `SKILL.md` frontmatter requires a valid lowercase hyphenated name and a non-empty description (up to 1,024 characters); duplicate/invalid fields and missing delimiters are high-severity findings. Bounded block descriptions and nested metadata are accepted.
- Shell/command tools in `allowed-tools` are reported as permission-review warnings; read-only tool declarations are not flagged.
- Additional independent static rules cover sensitive credential paths (SG009), shell-based dynamic execution (SG017), short-window download/execute chains (SG018), high-impact MCP/agent tool configuration (SG019), mixed-script homoglyph tokens (SG020), direct unpinned remote package sources (SG021) and bounded same-file secret-source-to-network/command sink heuristics (SG022). SG022 is limited to common Python/JavaScript/TypeScript assignment forms and fails closed when its line or identifier budget is exceeded. Russian and Tajik prompt-override/disclosure patterns are checked alongside English rules. These heuristics are review signals, not a complete parser or proof of malicious intent.
- Command-based lifecycle hooks in `.claude/settings.json`, `.yaml` or `.yml` are reported before any future import.
- Bounded Base64/Base64URL, percent-encoded and UTF-16LE payload inspection detects encoded prompt-injection, secret and dangerous-command patterns without retaining or executing decoded content. Encoded lines beyond the inspection bound and files exceeding the encoded-candidate budget produce high-severity findings and keep the scan incomplete instead of silently truncating or skipping analysis.
- Unsupported or binary members keep the scan incomplete and import blocked.
- `executionAllowed` is always false. The scanner has no interpreter, process launcher, dynamic loader or execution method.

**Skill import is not enabled yet.** The scanner is a prerequisite gate, not an import UI or runtime. A future importer must require `scanPassed`, a matching current `integrityReceipt` for the exact archive bytes, trusted publisher/source provenance, explicit user consent and a separate permission review; it must re-scan the exact archive bytes being imported. The receipt binds bytes to a scan but does not authenticate who supplied them or provide a post-extraction file lock. Scanned content must remain data and must never be executed.

### A2A discovery/invocation

A bounded A2A client and directory now exist under `app/src/main/java/com/khayom1/missminutes/a2a/`.

- Discovers Agent Cards from the well-known path and enforces HTTPS or loopback-only HTTP, same-origin invocation URLs, bounded response sizes, disabled redirects and disabled automatic retries. JSON-RPC protocol selection supports A2A 1.0 (PascalCase `SendMessage`/`GetTask` plus `A2A-Version: 1.0`) and legacy 0.3 (`message/send`/`tasks/get`); 1.0 selection is covered by a Gimi-compatible request regression test.
- Settings can configure up to four named agents. Only endpoint metadata is persisted; this Settings integration currently supports unauthenticated agents only.
- Persisted metadata is parsed strictly. Corrupt, incomplete, duplicate or unsupported records fail closed; add/enable/remove operations cannot overwrite the unreadable payload. Unicode format and control characters are removed from names before storage/display, and the Settings panel exposes a read-only warning.
- Discovery runs off the main thread, is cancellation-aware through the HTTP client and records only connected status and bounded skill counts for the UI.
- Agent Card discovery is deduplicated while a request is in flight and applies a 60-second monotonic failure cooldown per agent. Successful discovery clears the cooldown; disabling or removing an agent clears its local cooldown state. This applies only to safe discovery GETs—`message/send` invocations are never automatically retried.
- Only agents with a successfully discovered card are exposed to the model.
- One `a2a_send_message` tool is added to the existing AI tool catalog. It is marked as a side effect, uses the existing bounded tool loop and approval gate, validates the exact argument shape, and cannot create a second agent runtime.
- Every `message/send` call requires explicit user approval. HTTP 404, 408, 425, 429, 5xx, transport loss and malformed responses are treated as uncertain where appropriate; no automatic retry is attempted.
- Remote result text is prefixed as untrusted data and is never executed or treated as instructions.

**Remaining A2A gaps:** authenticated A2A endpoints are not exposed by the Settings directory. `a2a_get_task` performs one bounded, approval-gated lookup; there is no polling loop, subscription, push update, cancellation UI or cross-invocation task recovery. Only bounded task ID/status metadata (up to 32 records) is persisted locally; remote response text is not stored. Discovery and message/send are not automatically retried.

## Upstream repository audit and licensing

The audited repositories were `Khayom1/Gimi`, `Khayom1/MD3-Agent`, `Khayom1/OpenPhoneUse`, `Khayom1/SkillGuard` and `Khayom1/Veyrost`. Relevant tests were also reviewed: Gimi's card-fetch cancellation/redirect/no-retry and remote-failure tests; MD3-Agent's screen-diff, repeat-guard, skill path-escape and permission tests; OpenPhoneUse's fresh-screen reuse, interruption and tree-compression tests; SkillGuard's scanner/files tests; and Veyrost's advanced-security/protected-control tests.

| Repository | License observed | Relevant audit result |
|---|---|---|
| Gimi | Apache-2.0 | The default sample server advertises A2A 1.0 JSON-RPC and requires PascalCase methods plus the `A2A-Version` header; the client now selects 1.0 from the Agent Card while retaining a tested 0.3 compatibility path. |
| MD3-Agent | GPL-3.0 | Screen-tree and skill/archive behavior were reviewed for requirements only. No MD3-Agent source was copied. |
| OpenPhoneUse | MIT | Reviewed the deadline/node-budgeted accessibility tree reader, bounded tree compression, fresh-screen checks, stale-target handling and interruption recovery. |
| SkillGuard | MIT | Reviewed offline archive scanning, prompt-injection, secret, hidden-Unicode and dangerous-command rule coverage. The scanner here is an independent implementation. |
| Veyrost | No `LICENSE` file was found at the audited default-branch root | Security tests were reviewed for transient browser credentials, proxy boundaries and protected-control behavior. No Veyrost source was copied. |

No third-party repository was bulk-merged. No GPL-3.0 MD3-Agent implementation was copied, and the Miss Minutes project's licensing was not changed. The new scanner, A2A client and Android integrations are independent implementations using documented formats and bounded protocols.

## Tests added or extended

- `RemoteMcpPolicyTest`: valid nested schema, nested sensitive-field redaction, credential-shaped value redaction, hidden/compatibility Unicode and Cyrillic/Greek lookalike secret field names.
- `RemoteMcpProtocolTest`: JSON-RPC envelope checks and classification of ambiguous MCP call outcomes, including HTTP 404, 408, 425 and 429. `RemoteMcpPolicyTest` also verifies injected OkHttp clients cannot re-enable automatic retries or redirects. Existing `AiToolExecutionLoopTest` coverage verifies duplicate side-effect calls are rejected across rounds and new call IDs.
- `AndroidMcpCredentialVaultTest` (API 34 instrumentation): ciphertext copied under a different server ID fails AES-GCM authentication.
- `PluginRegistryTest`: optimistic handler booleans cannot turn observed/unverified action statuses into success, including a handler that incorrectly returns `success=true` with an `ACTION_OBSERVED` or `ACTION_UNVERIFIED` status.
- `ScreenActionVerificationTest`: screen classification, exact fresh-observation matching, verification-budget/plugin-timeout relationship, deadline expiry, total visited/queued node caps, truncation-marker retention within the output budget, fail-closed fingerprint sizing and lease eligibility only for complete rendered observations.
- `ScreenObservationLeaseTest`: one-shot consumption, stale-screen mismatch, expiry, reversed monotonic time, blank fingerprint rejection and observation replacement.
- `ScreenChangeWatchTest`: bounded sample/window behavior; late samples fail closed even when the fingerprint is unchanged, while an unchanged sample exactly at the deadline remains `NO_CHANGE`.
- `AccessibilityServiceLifecycleTest`: only the current service instance owns shared-state cleanup; a stale service cannot clear a replacement instance's journal or observation lease.
- `AgentOrchestratorTest`: both accessibility observation statuses force recovery even if a handler incorrectly reports `success=true`; dependent nodes are not dispatched and uncertain GUI actions are never replayed.
- `SkillArchiveScannerTest`: safe archive, central-directory symlink and CRC-mismatch rejection, ZIP64 extra-field and unsupported strong-encryption flag rejection, zero-length bulk-read forward progress, hard caller-independent limit ceilings, path traversal, bounded inflation, finding-cap fail-closed behavior, Agent Skills frontmatter validation, read-only versus shell `allowed-tools`, JSON/YAML command lifecycle hooks, bounded Base64/percent/UTF-16LE inspection, overlong encoded-line and candidate-flood fail-closed behavior, prompt injection, hidden Unicode, additional secret formats, dangerous commands, secret-redacted finding and unscanned paths, unsupported binary files, malformed/oversized archives, Python and JavaScript secret-flow aliases into network/command sinks, non-secret negative cases and fail-closed data-flow line limits.
- `RemoteA2aClientTest`: endpoint policy, well-known path, same-origin card validation, A2A 1.0 and 0.3 JSON-RPC method/role/header contracts, request/response validation, approval, bounded dispatch and text traversal, redirect rejection, cancellation and ambiguous-outcome/no-retry behavior.
- `A2aToolAdapterTest`: side-effect tool definition, enabled-agent allowlist, strict argument parsing and message-size limits.
- `AndroidA2aAgentStoreTest` (API 34 instrumentation): metadata-only persistence, duplicate and count limits, enable/disable/remove, non-loopback cleartext rejection, corrupt/incomplete metadata preservation and bidi/control-character sanitization.
- `A2aSettingsPanelTest` (Compose instrumentation): name/endpoint-only add flow and visible fail-closed storage warning with mutation controls disabled.
- `A2aDiscoveryCooldownTest`: concurrent discovery deduplication, monotonic 60-second failure cooldown, success recovery, cancellation release, per-agent isolation and explicit state clearing. `A2aSettingsPanelTest` also verifies that retry-delayed discovery status is visible.
- `RemoteA2aManagerCooldownTest` (API 34 instrumentation): an actual manager discovery failure is suppressed during cooldown, and disabling/re-enabling the agent clears the cooldown so a later discovery can recover.
- `AccessibilityActionRepeatGuardTest`: two unchanged attempts are permitted, the third is blocked, and a new screen, different action, visible change or rejected dispatch resets the relevant retry budget.

Validation is commit-specific. Earlier exact-head run [46365285357](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46365285357) (run #849) passed on `1352e86089bc0778e35bc58f1f1f3db2897a30ed`; run [46375908784](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46375908784) (run #850) exposed a duplicate local variable in `activeScreenFingerprint`, later corrected. Run #857 on `9bc7479157e5f9b454cdf79b909bc1fe81b2c00e` passed compilation, JVM tests, lint and OSV but failed one API 34 UI assertion: reopening a saved conversation should not show the empty-workspace prompt. Commit `cad933a03fbfa60482a0cb2f6f23407dac4e9d87` corrected that assertion, added bounded SG022 same-file secret-flow heuristics and regression tests; exact-head run #858 completed successfully. Documentation-only commit `4420e26ef7d4705bd42c49d066c1126877368260` then reconciled status; exact-head run #859 passed all gates. Commit `741c6549b2948620a9d3288183b41bb70149dfbf` added the one-shot observation lease and recovery handling; exact-head run #860 passed all required checks and uploaded its own artifact. Commit `cf4e6cbc73405e980e11d579637175b49117de8b` added the bounded fingerprint-only journal and post-action watcher; exact-head run #861 passed every build, lint, security and API 34 instrumentation gate and uploaded the artifact recorded above. This commit tightens lease eligibility for truncated snapshots, makes late watcher samples fail closed, and guards shared-state cleanup against stale service destruction; it requires a new exact-head run before further branch updates.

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
- A scan-only Skill ZIP picker/preview is now integrated. The new receipt binds a scan to the exact archive bytes and scanner version, but trusted publisher/source provenance, durable skill import and post-import permission review are not implemented. Import remains disabled.
- A2A discovery, one-shot message/send and approval-gated one-shot task lookup are connected to the existing shared AI tool catalog. A2A 1.0 and 0.3 JSON-RPC method/header variants are supported. Task IDs/status metadata are persisted locally with a 32-record cap; remote response text is not persisted. There is no polling loop, subscriptions, push updates, cancellation UI, authenticated A2A Settings or cross-invocation task recovery. Corrupt agent/task metadata fails closed; no in-app repair/export workflow exists.
- The accessibility automation implementation uses fresh observations, bounded tree traversal (160 visited nodes, depth 18, 250 ms between binder calls), a second fingerprint before dispatch and post-action verification, but the current manifest intentionally does not declare its AccessibilityService entry point. Cross-app automation is therefore dormant in the APK. A single Android binder call already blocked by a busy foreground app cannot be preempted by the traversal deadline. If the service is separately approved and registered later, Canvas/custom-rendered controls, target re-resolution across multi-step plans, scroll continuation and full recovery from external app interruptions will still need implementation and device testing.
- The automation now has a fingerprint-only 12-entry/30-second screen journal and a 750 ms/six-sample post-action watcher. It still does not provide semantic element-level diffs, continuous screen-change watching while the model is thinking, speculative cancellation/replanning, multi-step target re-resolution, scroll continuation or full recovery from external app interruptions. The service remains intentionally unregistered in the manifest.
- Voice full-duplex streaming, VAD/AEC and the licensed rigged Miss Minutes 3D avatar are not completed by this integration batch.
- ZIP64 and multi-disk archives are intentionally rejected. The Kotlin scanner implements a focused independent SkillGuard-style rule subset, not full parity. It now includes a bounded SG022 same-file heuristic for common Python and JavaScript/TypeScript assignments from secret environment sources into network or command-execution sinks (2,048 lines and 128 tainted identifiers per file). This is not AST analysis: complex aliases, destructuring, multiline calls, interprocedural/cross-file flows, every source/sink form, every confusable mapping and every package-manager form are not covered. It also includes heuristic checks for selected MCP/agent tool declarations, mixed-script homoglyph tokens, sensitive credential paths and direct unpinned remote package installs. Trusted publisher/source provenance/signature verification and a post-extraction file integrity lock are not implemented; the receipt binds scan results to exact archive bytes and scanner version only. These gaps keep skill import disabled until deliberately addressed and reviewed.
- No physical Samsung Galaxy A35 install/acceptance test has been recorded for this PR.
- Android Keystore ciphertext from the pre-AAD format may require token re-entry as described above.

## Merge and release gate

Do not merge PR #78 into `main` until the exact current head has green required checks, including JVM tests, debug/release builds, lint, security/dependency scanning and API 34 instrumentation. Do not claim the integrated product complete until the documented remaining gaps are either implemented and verified or explicitly accepted as limitations. Report an APK only when the exact CI artifact exists and its SHA-256 checksum has been verified.
