# Unified Miss Minutes Integration Plan

This work keeps one Android application/APK, the existing Miss Minutes package identity and one shared agent/tool execution loop. MCP, A2A, offline skill scanning and accessibility automation are adapters around that runtime; they do not create a second assistant runtime or application identity.

## Current status

**Current PR update (validation pending):** this source commit binds every one-shot screen observation to an accessibility-event generation as well as its fingerprint and monotonic capture time. Any non-null AccessibilityEvent invalidates the prior observation without reading or retaining event content. The action path checks the generation after its pre-action capture and again immediately before dispatch. Regression tests cover event invalidation even when the screen fingerprint is unchanged, matching-generation consumption and one-shot behavior. The AccessibilityService remains unregistered in the manifest; this strengthens the dormant source bridge but does not enable cross-app automation.

**Last completed exact-head validation:** 2c605b402d590d207cf19bd874d93d28b3a2ae6c. Exact-head Android CI run [#867](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46525448030) completed successfully with a matching head_sha. Tracked-tree secret scan, Kotlin formatting, declaration and bytecode reachability, JVM tests, Debug/Release builds, lint, dependency-lock verification, OSV and API 34 instrumentation all passed. Checksum generation and release-evidence upload passed. Artifact [miss-minutes-p8-release-candidates](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/46525448030/artifacts/15428444537) (ID 15428444537) belongs only to this head. Artifact ZIP SHA-256: b6c44c6a7a194cd83cdd766f0591db9cf4988f65fb37b303c942a7ec5c962d5d. Debug APK SHA-256: fb254cce2711b86d9fa887fc672da43f797c1b13df6b85bbcb990384c8aec468. Unsigned Release APK SHA-256: 3f8d41b5e366b53928da24b6b58a6e5547628d23b628c8ceb4d8086090479931. The ZIP passed integrity testing; both APK hashes were recomputed from the downloaded artifact and match SHA256SUMS.txt. The Debug APK is an installable CI candidate; the Release APK is unsigned. This evidence validates 2c605b4 only. The current source commit requires its own exact-head run and artifact.

## Implemented integration

### MCP security

- Bounded Streamable HTTP JSON/SSE parsing, schema validation and explicit approval for every remote tool call.
- Remote tool calls are never replayed after HTTP 404, timeout, disconnect, malformed response or another uncertain outcome. Injected OkHttp clients are hardened to disable connection retries and redirects.
- Android Keystore AES-GCM credentials bind ciphertext to the MCP server ID with AAD. The bearer-token form uses transient Compose state and clears the field after submission.
- Approval previews recursively redact sensitive field names and credential-shaped values, including hidden/compatibility Unicode and common Cyrillic/Greek lookalikes.
- Endpoints allow HTTPS or loopback-only HTTP, aligned with network_security_config.xml.

### Accessibility source

- A GUI action is not considered successful merely because Android accepted a click. Visible changes are ACTION_OBSERVED; missing/late verification is ACTION_UNVERIFIED; both force recovery and prevent automatic replay.
- Verification runs on a worker and stays inside the plugin timeout; the main handler performs only bounded on-demand reads.
- Tree capture is bounded to 160 visited nodes, depth 18 and a 250 ms uptime budget checked between binder calls. Incomplete snapshots are marked and cannot issue an action lease.
- A one-shot 15-second lease binds the model-visible snapshot to a fingerprint. This commit additionally binds it to a monotonic AccessibilityEvent generation. Event contents are not read or retained; any event invalidates the lease even if the fingerprint later appears unchanged.
- The action path captures the generation with its pre-action fingerprint, consumes the lease, then checks both generation and fingerprint immediately before dispatch.
- A fingerprint-only in-memory journal retains at most 12 entries for 30 seconds. Post-action verification is limited to 750 ms and six samples. Sensitive-field sibling inspection is limited to 32 siblings and 100 ms; incomplete classification is redacted and non-actionable.
- The AccessibilityService is intentionally absent from the manifest. The bridge is dormant in the APK; no cross-app control is enabled by this commit.

### Offline SkillGuard-style scanner

- Static in-memory ZIP inspection only; no extraction to disk and no execution.
- Hard limits: 4 MiB archive, 128 entries, 256 KiB per member, 1 MiB total inflated bytes and 240 path characters.
- Rejects traversal, symlink, ZIP64/multi-disk and unsupported encryption cases; validates central/local metadata, CRC and bounded actual inflation.
- Detects prompt injection, hidden/bidi Unicode, secrets, sensitive paths, dangerous command and package-install patterns, selected MCP/agent configurations, mixed-script tokens and bounded SG022 same-file secret-to-network/command heuristics.
- Findings omit secret values. Receipts bind exact archive bytes and scanner version; scan results use defensive unmodifiable collection snapshots.
- importAllowed and executionAllowed remain false. Trusted publisher provenance, post-import integrity lock and permission review are not complete.

### A2A seam

- Bounded Agent Card discovery and same-origin invocation, HTTPS/loopback endpoint policy, response limits, redirect rejection and no automatic retry for message/send.
- Supports A2A 1.0 PascalCase SendMessage/GetTask, ROLE_USER and A2A-Version: 1.0, plus the legacy 0.3 method names.
- A single approval-gated send tool uses the existing shared tool loop. Only bounded task ID/status metadata is persisted.
- Authenticated Settings, polling/subscriptions, push updates, cancellation UI and cross-invocation recovery remain absent.

### Identity and services

The existing Miss Minutes package identity, voice interaction/recognition, wake-word and launcher-only overlay declarations are retained. SMS receiver/permissions and AccessibilityService are not declared by this integration branch.

## Regression test coverage

- MCP policy/protocol: nested secret redaction, hidden Unicode and confusables, schema validation, HTTPS/loopback policy, no retry/redirect hardening and ambiguous 404 classification.
- API 34 MCP instrumentation: server-ID AES-GCM AAD mismatch rejection and exactly one remote tools/call after an ambiguous 404.
- Plugin/orchestrator: optimistic handler booleans cannot turn observed/unverified actions into success; uncertain actions force recovery and dependent nodes are not dispatched.
- Accessibility: verification deadline/plugin-timeout relationship, bounded tree traversal, truncation/lease eligibility, one-shot lease expiry and screen mismatch, repeat guard, bounded journal, late post-action sample handling, lifecycle ownership and sensitive-field fail-closed policy.
- New in this commit: ScreenObservationLeaseTest.accessibilityEventInvalidatesLeaseEvenWhenFingerprintIsUnchanged and unchangedEventGenerationAllowsOneShotConsumption.
- Skill scanner: malformed/oversized ZIPs, traversal, symlink/CRC/ZIP64/encryption handling, inflation and finding caps, frontmatter, prompt injection, hidden Unicode, secrets, dangerous commands, encoded payloads, SG022 bounds, immutable receipt and defensive unmodifiable scan-result collections.
- A2A: endpoint/card validation, 1.0/0.3 request contracts, approval, response limits, redirect/cancellation/no-retry, discovery cooldown, metadata store and settings UI.

## Upstream source audit and licensing

The audited repositories were Khayom1/Gimi, Khayom1/MD3-Agent, Khayom1/OpenPhoneUse, Khayom1/SkillGuard and Khayom1/Veyrost.

| Repository | License observed | Findings used as protocol/design input |
|---|---|---|
| Gimi | Apache-2.0 | Cancellable Agent Card fetch, 10 MiB response cap, disabled redirects/retries and tests preventing bearer forwarding on redirect. Its reusable AES-GCM string cipher does not bind ciphertext to a record ID; Miss Minutes MCP vault binds ciphertext to server ID. |
| MD3-Agent | GPL-3.0 | Screen-tree/diff, repeat guard and skill archive requirements were reviewed only. Its archive limits are broader (25 MiB archive, 1 MiB members, up to 300 files) and do not provide the same central/local ZIP metadata, CRC, descriptor and overlap preflight. No source was copied. |
| OpenPhoneUse | MIT | Deadline/node-budgeted tree reader, 120 ms ScreenWatch with at most two model restarts, and an unbounded ScreenJournal. Miss Minutes uses a separate 12-entry/30-second fingerprint-only journal and bounded post-action watcher. |
| SkillGuard | MIT | Per-file SHA-256 integrity locks include normalized path, size and permission mode; provenance tests cover local Git revision/content hashes. Miss Minutes currently has an archive-byte/scanner-version receipt only. |
| Veyrost | No root LICENSE file found on the audited default branch | Proxy body cap is checked after full req.text(); an empty configured origin list falls back to wildcard. Protected-control tests cover mounted/resisting/detached/repairing states. No source was copied. |

No third-party repository was bulk-merged. No GPL-3.0 MD3-Agent code was copied, and project licensing was not changed. All Miss Minutes adapters are independent implementations using documented protocols and bounded parsing.

## Remaining gaps and limitations

- This current source commit has not yet passed its own exact-head CI. Do not use the previous run as validation for this commit.
- AccessibilityService remains unregistered; cross-app automation is dormant. The event-generation guard is source-level hardening, not an enabled service. A single Android binder call already blocked by a busy app cannot be preempted by the traversal deadline. Physical Samsung Galaxy A35 validation is required before enabling the service.
- No semantic element-level diff history or continuous screen-change watch that cancels/replans a model step while the model is thinking. Canvas/custom-rendered controls, multi-step target re-resolution, scroll continuation and interruption recovery need future work.
- Skill import, trusted publisher/source provenance/signature verification, durable post-import file integrity lock and permission review remain disabled. The scanner is a focused heuristic subset, not full SkillGuard parity; SG022 is not AST/interprocedural analysis and not every Unicode confusable or package-manager form is covered.
- A2A authenticated Settings, polling loops, subscriptions, push updates, cancellation UI and cross-invocation task recovery are not implemented.
- Full-duplex voice/VAD/AEC and the licensed rigged Miss Minutes 3D avatar are not completed by this integration batch.
- No physical Samsung Galaxy A35 acceptance test has been recorded for this PR.

## Exact-head merge gate

Do not merge PR #78 into main until the current exact head has green required checks: tracked-tree secret scan, Kotlin declaration/bytecode reachability, JVM tests, Debug/Release builds, lint, dependency-lock verification, OSV and API 34 instrumentation. Report an APK only when the same exact-head run uploads its release-evidence artifact and the Debug APK SHA-256 is recomputed and matches SHA256SUMS.txt.
