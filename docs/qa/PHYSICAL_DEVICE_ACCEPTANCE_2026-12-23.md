# Physical-device acceptance checklist — 2026-12-23

This checklist separates emulator/CI evidence from acceptance on a physical Android device. Passing GitHub Actions does not satisfy the physical-device items below.

## Scope

Use this checklist when validating the current chat and Android assistant changes represented by:

- PR #112 — pending status, localized Cancel semantics, and conversation drafts.
- PR #113 — rejection of blank final provider replies.
- PR #114 — refresh of the read-only Android assistant-role state on Settings return.

Record the exact app commit, device model, Android version, build variant, locale, and tester/date with every run. Do not enter API keys, personal messages, or other secrets in evidence.

## Chat pending, cancellation, and accessibility

- [ ] Start a request with a deterministic fake provider that remains pending.
- [ ] Confirm exactly one pending-status live region is exposed; no duplicate status appears in the message list.
- [ ] Confirm the pending action exposes the localized Cancel name, not only an unlabeled stop glyph.
- [ ] Cancel the request; confirm it does not complete later into the active conversation.
- [ ] Complete a fresh request after cancellation and confirm normal sending still works.
- [ ] Repeat in Tajik, Russian, and English using the app's existing language/appearance preference.
- [ ] With TalkBack enabled, verify the pending status is announced politely once, the Cancel action has a meaningful name, and focus order remains usable.
- [ ] Repeat with a narrow 320dp layout and the software keyboard visible; verify the composer and Cancel action remain reachable.

## Conversation draft lifecycle

- [ ] Enter unsent text in conversation A, switch to conversation B, and verify B does not display or send A's draft.
- [ ] Return to A and verify its active draft is restored.
- [ ] Delete a conversation with a draft and verify the draft is cleared.
- [ ] Recreate the Activity and verify only the documented active-draft restoration behavior occurs; do not infer persistence for inactive conversations.

## Provider response validation

- [ ] With a deterministic fake provider, return an empty final completion and verify it is rejected as InvalidResponse.
- [ ] Return a whitespace-only final completion and verify it is rejected.
- [ ] Verify the rejected response is not stored as an assistant message.
- [ ] Verify the request is not automatically replayed.
- [ ] Return a blank intermediate response that contains a permitted tool call and verify the existing tool-call path remains valid.

## Android assistant-role refresh

- [ ] Open the app's assistant-role settings/status screen.
- [ ] Change the default assistant role externally in Android Settings, then return to the app.
- [ ] Verify the displayed read-only state refreshes on resume.
- [ ] Verify returning to the screen never launches a role request or permission prompt.
- [ ] Repeat for granted, revoked, and unavailable role states where the OS/device supports them.

## Evidence and exit criteria

For each item, record Pass / Fail / Not run and a short observation. Attach screenshots or screen recordings only when they contain no personal or secret data.

A physical-device acceptance result requires a real handset run. API 34 emulator instrumentation, JVM tests, compilation, and lint are useful automated evidence but must not be reported as TalkBack or Galaxy A35 validation.

Release/merge acceptance remains subject to the repository's normal review and exact-head CI requirements. This document does not authorize permissions, role changes, microphone access, or production release.
