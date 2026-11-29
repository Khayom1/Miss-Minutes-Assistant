# Miss Minutes — Unified Integration Plan

Status: staged implementation in PR #78; not merged or release-ready  
Target: Khayom1/Miss-Minutes-Assistant  
Working branch: integration/unified-engine-audit  
Base: main at adf16cb10f0e65c7f203bbd2d7b27b342da4188d

## Objective

Build one native Android APK named Miss Minutes by integrating the useful capabilities of Miss Minutes, Gimi, MD3-Agent and OpenPhoneUse. This is a feature-level integration into one host app, not four separately installed apps and not a blind copy of four source trees.

## Repository audit

| Repository | License | Build baseline | Useful capabilities | Integration issue |
|---|---|---|---|---|
| Miss Minutes | No LICENSE file found | minSdk 34, compileSdk 36, targetSdk 36, Java 17 | Wake Word, VoiceInteractionService, Accessibility, Overlay, agent orchestration, local TTS/STT, device tools, plugin registry, Tajik/Russian/English resources | Plugin dispatcher is closed-world: only compiled handlers execute. Current AI provider includes a direct DeepSeek implementation. No MCP client, GitHub connector or 3D runtime confirmed in main. |
| Gimi | Apache-2.0 | Multi-module Android project; custom Gradle convention plugins; Kotlin 2.4.0 and AGP 9.5.2 in version catalog | MCP, A2A, Skills, plugin API/APKs, agent contributions, voice streaming, memory and local environment | Repository metadata is about 113 MB. Custom build logic and bundled environment-runtime APK make importing the whole app high-risk. Port selected capabilities behind interfaces. |
| MD3-Agent | GPL-3.0 | minSdk 29, compileSdk 37, targetSdk 36, Java 17; Chaquopy Python 3.13 | 29 phone tools, MCP, tool authorization modes, Python/Shell, memory, model settings, Shizuku and animated 2D avatar | GPL-3.0 affects redistribution of a combined derivative if its code is copied/combined. Decide project license before source-level porting. |
| OpenPhoneUse | MIT | minSdk 30, compileSdk 37, targetSdk 36, Java 17 | Accessibility-tree + screenshot screen reading, GUI actions, action verification, multi-step plans, risk/confirmation gates, MCP and routines | Separate agent/UI architecture. Port the screen-automation engine selectively; do not add a second launcher/app. |

## Verified Miss Minutes facts

- Main was audited at adf16cb10f0e65c7f203bbd2d7b27b342da4188d.
- app/build.gradle.kts sets minSdk 34 / compileSdk 36 / targetSdk 36 / Java 17.
- The main manifest declares Wake Word, VoiceInteraction, Accessibility and Overlay services.
- Local Android speech input and Android TTS providers exist.
- PluginRegistry explicitly says only compiled handlers execute; importing a manifest does not load third-party executable code.
- No LICENSE, README or published APK release was found in the audited main tree.
- feature/sketchfab-miss-minutes-rigged-animations is 290 commits behind main with no commits ahead in the GitHub compare result; it is not a usable current 3D implementation.
- Other feature branches are divergent/stale relative to main. Review and port selectively; do not merge them wholesale.

## Target architecture: one APK

Keep the existing application identity and product:
- applicationId: com.khayom1.missminutes
- one launcher, one Compose UI, one settings system, one permission flow and one agent orchestrator
- preserve Miss Minutes Wake Word, VoiceInteraction, Accessibility and Overlay foundations

Proposed module boundaries (split Gradle modules only when stable):

    app/
    core/
      ai/                 provider abstraction, streaming and tool-call loop
      voice/              wake phrase, STT, TTS and barge-in/full-duplex
      memory/             local persistent memory and conversation context
      security/           permission policy, approvals, audit and secret storage
      agent/              one orchestrator and task planner
    device/
      tools/              native Android tools and unified tool catalog
      screen/             screen reader and GUI automation
    integrations/
      mcp/                MCP client, server registry, auth and discovery
      a2a/                remote-agent discovery/invocation
      plugins/            signed/consented APK plugin boundary and Skills
      github/             GitHub MCP/API connector
    avatar/
      scene/              3D character scene and animation controller
      assets/             licensed model, textures and animation metadata

## Capability allocation

| Capability | Source/approach | Miss Minutes integration |
|---|---|---|
| Identity, UI, Wake Word, Android assistant role | Miss Minutes | Retain and improve |
| Voice streaming, barge-in and full-duplex | Gimi architecture + existing Miss voice | Provider-based audio session; retain local Android TTS/STT fallback |
| MCP client and server registry | Gimi / MD3 / OpenPhoneUse patterns | One MCP registry; no duplicate agent runtimes |
| Skills and plugin APKs | Gimi | Isolated plugin boundary, manifest validation, signing/consent and revocation |
| Device tool catalog and authorization | MD3 concepts + Miss tool engine | Unified catalog; preserve Ask/Auto/Off and side-effect approvals |
| Screen understanding and GUI control | OpenPhoneUse | Accessibility + screenshot context; verify live screen before every action |
| Routines and multi-step plans | OpenPhoneUse + Miss orchestrator | One task planner and persisted routine store |
| Memory | Gimi / MD3 patterns + Miss storage | One local-first memory service with user controls |
| GitHub automation | MCP GitHub server / GitHub API | Repo-scoped token; confirm writes |
| 3D Miss Minutes | New SceneView/3D runtime integration | Rigged, licensed character asset; idle/listening/thinking/speaking animations |
| Tajik/Russian/English | Miss Minutes | Keep Tajik first-class; verify speech model availability separately |

## Licensing gate before copying MD3 source

Two routes are possible:

1. Source-port route: if MD3-Agent code is copied into the distributed app, treat the combined distribution as GPL-3.0-compatible and publish corresponding source/notices as required. This requires the owner to approve changing Miss Minutes' license to GPL-3.0, after checking all dependencies and assets.
2. Protocol/clean implementation route: do not copy MD3 source; independently implement the required tool contracts and use MCP/API boundaries. Gimi Apache-2.0 and OpenPhoneUse MIT code can be selectively ported with required notices and attribution, subject to per-file and dependency terms.

Do not add a LICENSE or copy GPL source until this choice is made.

## Build and device constraints

- Keep one Android app module as the first integration target; split modules only when stable.
- Align on one Gradle/AGP/Kotlin/Compose toolchain. Do not copy Gimi's custom build logic wholesale.
- Evaluate compileSdk 37 to align with MD3 and OpenPhoneUse. Preserve an appropriate minSdk. Current Miss Minutes minSdk 34 supports the owner's current Android 17 device but excludes older Android versions.
- Avoid bundling multiple Python/Debian runtimes unless a measured feature requires them. Prefer Android/Kotlin tools and optional Termux/MCP services.
- Never bundle API keys. Store user credentials with Android Keystore-backed storage.
- Keep offline operation for wake phrase, local TTS/STT where installed, local memory and local tools. Cloud models and ElevenLabs remain optional.
- Payment, sending messages, deleting data, changing security settings, repository writes and PR merges must pass explicit confirmation policy.

## Implementation sequence

### Phase 0 — audit and license gate
- [x] Inspect four repositories and current Miss Minutes main.
- [x] Verify build constraints, licenses and architecture differences.
- [x] Create isolated integration branch.
- [ ] Choose GPL-3.0 source-port route or clean protocol implementation route.
- [ ] Inventory third-party model, animation and audio asset licenses.

### Phase 1 — unified foundation
- Create provider-neutral AI tool-call loop.
- Add MCP client and remote-server registry.
- Connect existing Miss tool catalog to MCP discovery.
- Add GitHub integration with repository-scoped permissions.
- Preserve UI, identity, Wake Word and Android services.
- Test authorization, cancellation, timeouts, duplicate side effects and secret handling.

### Phase 2 — phone automation
- Add screen tree + screenshot context.
- Add GUI executor with fresh-screen verification.
- Add task plans, progress and recoverable failure handling.
- Unify native tools and GUI tools behind one registry.

### Phase 3 — voice and memory
- Add streaming voice sessions, barge-in and provider selection.
- Add optional ElevenLabs adapters; retain local Android providers.
- Add durable local memory, user controls and backup/restore.

### Phase 4 — plugins and avatar
- Add isolated plugin APK installation, signature and consent checks.
- Add Skills import, validation and tool exposure.
- Add rigged 3D Miss Minutes model, animation state machine and performance mode.

### Phase 5 — release validation
- Run unit tests, instrumentation tests, lint and dependency/license checks.
- Build one ARM64 APK.
- Test on Samsung Galaxy A35: install, permissions, Wake Word, voice, Accessibility, Overlay, MCP, GitHub read/write confirmation, background lifecycle, memory, RAM and thermal behavior.
- Publish only after checks pass.

## Acceptance criteria for the first genuinely integrated APK

- One installable APK and one icon named Miss Minutes.
- No separate Gimi, MD3-Agent or OpenPhoneUse app required.
- One AI orchestrator and one shared tool registry.
- MCP server can be added and its tools discovered.
- GitHub repository can be read; writes require confirmation and repo-scoped permissions.
- GUI actions re-check the live screen before acting.
- Wake Word, voice conversation, local fallback and background lifecycle work on target device.
- Plugin permissions can be granted, inspected, revoked and audited.
- Build and tests pass; a UI placeholder does not count as a completed feature.
- 3D character uses a model with verified redistribution license and fits the device performance budget.

## Current status

This branch contains the audit and implementation plan only. No third-party source code has been copied, no license has been changed, and main has not been modified. Next implementation step is gated by the licensing route above.

## Integration progress (2026-11-29)

- PR #78 adds a bounded Streamable HTTP MCP client, server management, encrypted bearer-token storage, closed-catalog tool dispatch, approval gating and schema-aware redacted previews. Work remains isolated on `integration/unified-engine-audit`.
- The accessibility bridge now captures bounded, on-demand, redacted screen fingerprints around click, text-entry, scroll and Back actions. It compares SHA-256 digests of transient snapshots, polls the live accessibility tree for up to 750 ms, and distinguishes an observed UI change, no visible change, and unavailable verification. Raw screen text is not returned or persisted.
- A changed accessibility tree is evidence of a UI response only; it is not proof that a payment, message, setting or other requested business outcome succeeded. No-change and unavailable results explicitly remain unverified, so the agent must inspect before retrying.
- MCP server annotations are treated as untrusted hints: every remote tool call requires user approval, and secret-like fields are redacted recursively in bounded approval previews. JSON-RPC responses must match the request ID and protocol version.
- The screen-verification classifier has JVM tests. The full Android service path still requires API 34 instrumentation and physical-device validation.

## Remaining capability gates

- A2A agent-card discovery and task invocation are not integrated.
- Skills import, validation, storage and a restricted runtime are not integrated.
- Screen verification is currently a bounded accessibility-tree comparison; screenshot-assisted semantic verification, stable-node matching, repeat-action recovery and end-state assertions remain future work.
- Gimi-style full-duplex audio, VAD/AEC and barge-in are not integrated.
- A licensed, rigged 3D Miss Minutes avatar and animation runtime are not integrated.
- No installable APK is reported as verified until the exact-head CI artifact is downloaded, checksum-checked and its package/signature metadata is inspected.
