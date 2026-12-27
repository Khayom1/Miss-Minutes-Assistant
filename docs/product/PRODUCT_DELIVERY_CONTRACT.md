# Miss Minutes — User-Value Delivery Contract

**Publisher:** Developed by VEYROST · https://veyrost.com  
**Product:** Miss Minutes Assistant for Android  
**Status:** Product acceptance contract; implementation status must be verified against source and CI for each release.

This document defines what counts as a useful, deliverable product improvement. It does not grant permission to claim unsupported Android capabilities or change the repository's software license.

## Product promise

Miss Minutes should reduce the steps, uncertainty, and repeated work involved in everyday tasks. A feature is not complete because a screen, setting, prompt, or architecture class exists. A user must be able to complete a real task, understand what happened, recover from failure, and remain in control of their data and device.

## First user journeys to make dependable

### 1. Start a conversation with a chosen AI provider

**User outcome:** A new user can configure a supported provider and receive a useful answer without guessing which fields are required.

Acceptance:
- The first-run path explains cloud/API and on-device modes in plain language.
- Provider presets show the actual protocol/auth requirements; custom endpoints expose only settings the implementation supports.
- API keys are stored through the encrypted credential store and never echoed in logs, UI diagnostics, exports, or crash messages.
- A connection test distinguishes DNS/network, authentication, unsupported model/endpoint, rate limit, malformed response, and provider failure where the response permits.
- Save, switch, edit, and remove a provider profile without losing unrelated profiles.
- Empty, invalid, revoked, and unreachable credentials have actionable recovery states.
- Tajik, Russian, and English cover all new user-visible strings.

Verification: unit tests for request construction, response parsing, key isolation and failure mapping; Compose tests for setup, validation, and recovery; exact-head CI green.

### 2. Use a local model honestly and safely

**User outcome:** A user can import a model, see whether the app can attempt to run it, and understand limitations before committing device resources.

Acceptance:
- Supported containers and engines are explicit: GGUF and LiteRT-LM only where the corresponding runtime is present.
- Import validates file type, size, readable metadata and storage availability without claiming that container validity proves model architecture/tokenizer compatibility.
- Compatibility is confirmed by the runtime load result, not filename or extension alone.
- Recommendations are advisory; users can inspect estimated RAM/storage impact and cancel before loading.
- Switching engines releases the inactive engine; load failure returns the app to a recoverable state and does not leave the UI stuck.
- Local-only mode clearly states that remote tools/device actions are unavailable unless separately implemented and authorized.
- No model is uploaded to a server without an explicit, separate user action.

Verification: tests for malformed/oversized files, unsupported model, insufficient storage, load failure, cancellation, engine switch and cleanup; physical-device performance evidence before performance claims.

### 3. Preserve and recover the user's work

**User outcome:** Conversations and settings remain understandable and recoverable when the app is updated, restarted, or moved to another device.

Acceptance:
- Users can identify what is stored locally and what is sent to a selected provider.
- Export is user-initiated, clearly named, and does not silently include API credentials or private key material.
- Import validates archive structure, version, size, paths and payload before applying anything.
- Import offers a clear conflict policy and does not partially overwrite user data on failure.
- Users can delete local conversation data and understand the scope of deletion.
- Sensitive local conversation storage remains protected by the current encryption boundary.

Verification: round-trip tests, corrupt archive/path traversal tests, interrupted import tests, export secret-exclusion tests and deletion tests.

## Prioritized delivery gates

| Priority | Deliverable | Exit evidence |
|---|---|---|
| P0 | Stabilize the current main branch and consolidate provider/local-model work without bulk-merging stale stacked branches | One coherent PR sequence, exact-head green CI, resolved conflicts, no duplicate competing implementations |
| P1 | Reliable provider onboarding and recovery | End-to-end Compose coverage for setup, connection test, switch, invalid key and network failure |
| P1 | Local model import/load/release lifecycle | Runtime-backed compatibility result, cleanup tests, physical-device evidence |
| P1 | Safe conversation/settings backup and restore | Export/import round trip and hostile archive regression tests |
| P2 | Task-oriented assistant workflows | User can complete supported calendar/reminder/device tasks with explicit consent, result verification, cancellation and recovery |
| P2 | Accessibility, localization and usability | TalkBack semantics, scalable text, empty/error/loading states, all three supported languages |
| P3 | Release confidence | Security review, dependency/license notices, signed artifact provenance and physical-device acceptance |

## Definition of done for every feature

A feature may be marked complete only when all applicable points are satisfied:

1. A specific user problem and acceptance criteria are recorded in a GitHub issue.
2. Production implementation exists; a mock, placeholder, prompt-only behavior or disabled control does not count.
3. Loading, success, empty, error, cancellation and recovery states are handled.
4. Permissions and consequential actions follow least privilege and explicit user consent.
5. Sensitive data is not leaked through logs, analytics, screenshots, exports or error text.
6. Automated regression tests cover the normal path and important negative/lifecycle paths.
7. Exact-head CI passes; skipped checks are disclosed, never represented as passing.
8. User-visible strings are localized in Tajik, Russian and English.
9. Documentation and capability claims match the code actually shipped.
10. The PR states remaining limitations and the next owner.

Physical-device evidence is mandatory for claims involving model performance, OEM background behavior, wake-word reliability, battery/thermal behavior, overlays, and cross-app interaction. Emulator CI alone cannot prove those claims.

## Current coordination and immediate ownership

- **[MM-01] Product:** maintain the priority order, acceptance criteria and user-value review; prevent parallel work on the same feature.
- **[MM-02] Engineering:** own provider setup, local-model lifecycle and user-facing implementation. Add Compose regression coverage to the VEYROST About attribution change in PR #98, following the QA review.
- **[MM-03] QA/Security:** independently validate PR #98 and provider/local-model changes; report exact-head CI, test scope, security findings and physical-device gaps. Fix defects through focused PRs rather than report-only handoffs.

GitHub issues, PR descriptions and comments are the shared coordination record. Every handoff must include the exact commit SHA, files or feature area, test commands and outcomes, known limitations, and the next named owner.

## Scope and legal attribution

This product is developed by VEYROST. Use the official company reference https://veyrost.com in appropriate product attribution surfaces. Preserve the existing repository license state and all third-party notices. Do not invent a license, alter license terms, or imply that VEYROST owns third-party libraries or user-imported models.

This delivery contract applies only to the Miss Minutes Assistant repository. It does not authorize changes to any other VEYROST project.
