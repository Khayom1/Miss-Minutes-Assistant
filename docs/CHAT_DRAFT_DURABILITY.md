# Local draft durability

**Source status:** PR [#112](https://github.com/Khayom1/Miss-Minutes-Assistant/pull/112) merged on December 26 after [139 API 34 instrumentation cases](https://github.com/Khayom1/Miss-Minutes-Assistant/actions/runs/51883612137), six focused typed-chat cases and two isolated role-lifecycle cases passed. The historical candidate descriptions below document implementation boundaries; physical-device, actual microphone and process-death acceptance remain open.

Typed chat keeps the exact raw draft until the local user-message transaction
has returned successfully. A failed or unconfirmed save leaves the draft intact
and does not invoke the provider. Because an unexpected storage error is not
proof of rollback, the recovery message advises checking history before a
deliberate retry. It does not automatically resend. Once a local save is
confirmed, a later provider error cannot restore the already-committed draft.

The composer tracks its owner, conversation and revision. Newer input and
drafts from other conversations are not cleared by an older save completion;
a voice command does not consume a separate typed draft. Cancellation prevents
a subsequent provider request, but an already-started local transaction must
finish and its result be observed. The composer does not permit a second send
while the original local save is unresolved. A confirmed user row may remain in
local history after cancelling a send. The active draft remains the only draft
saved across activity recreation; persistence under process termination and
message-limit handling require further acceptance.

The isolated API 34 fixture uses a disposable encrypted store, an injected
single transaction rejection or controlled write barrier, and a fake provider.
No microphone, live service, actual device permission or real user data is
used. Native emulator tests are not physical Galaxy A35 or TalkBack proof.

The proposed composer distinguishes the local transaction from waiting for a
provider response. While cancellation is finishing an already-started local
save, it announces that no AI request will be sent, disables repeat cancel,
send and dictation actions, and leaves the draft editable. The same status
and controls are localized in English, Russian and Tajik. The isolated native
fixture asserts the real write barrier status, polite live-region semantics,
disabled controls, newer draft preservation and zero fake provider calls.
This presentation change does not establish durability across process death,
transaction receipts or navigation/restore ownership.

### Proposed detached-draft recovery

When an authoritative local snapshot confirms that the active draft's parent
conversation has disappeared (deletion or retention), the active draft becomes
unbound instead of being stashed under an invalid ID and then pruned. The
saveable detached state and exact active text/revision are retained. The
composer does not send, dictate or replace the recovery text with suggestion
chips while detached. Its live region and explicit New Chat action describe
the recovery in English, Russian and Tajik. Opening another existing chat
cannot attach or silently discard a nonempty detached draft; the user can erase
it intentionally or choose New Chat, which binds it only to the exact newly
created conversation after a successful local snapshot. No provider is invoked
by recovery. Explicit Delete All still clears the local drafts. Other inactive
drafts and cross-process durable transaction receipts are not covered by this
change.

The proposed native fixture commits a deletion and injects one failure during
the subsequent history load. It checks exact active unsent text before and after
recovery, including whitespace and emoji, a blocked existing-chat selection,
a new empty local conversation, and no fake provider operation. The pure policy
and source fixtures run locally; Kotlin/Android compilation and native API 34
execution for this candidate remain pending.

The app-level composer additionally invalidates its opaque speech-capture
identity before selection, mutation, route change, explicit cancel, background
capture stop and disposal. A single outstanding permission-only ticket is
kept until its callback; a stale grant cannot start capture in another chat.
Terminal speech callbacks must match the current capture, owner, conversation,
generation and chat route, with no pending or detached recovery. The
permission dialog can resume the same explicitly requested scope. These are
local source guards only; Android permission lifecycle, provider dispatch and
fake stale-callback integration still require native acceptance. No actual
microphone or permission operation was performed.

### Proposed all-or-nothing dictation admission

An accepted terminal transcript is appended to the current typed draft only
if the complete result fits the existing 8,000 UTF-16-unit composer limit and
both values contain well-formed surrogate pairs. Blank, invalid or oversized
dictation cannot replace, truncate or partially append the typed draft.
Whitespace and valid supplementary characters are preserved exactly. A
localized error is announced separately from Read Aloud errors; the current
capture button clearly says Cancel dictation. Typed Send and IME Send do not
submit while capture is active. A typed send also invalidates any still-pending
permission callback so a late grant cannot start a new capture.

Local pure JVM boundary tests and source review only. Android Compose,
actual recognizer/IME, permission dialog and physical-device acceptance are
not yet verified. No mic, audio, permission grant or provider call was made
for this candidate. This does not replace the separate transactional
draft-receipt and cross-conversation recreation work.

The existing pending wake-command consumer does not acknowledge or clear a
command while dictation or a local save is active; no new wake trigger or retry
was added. A successful transcript also clears its own prior dictation error.

### Inactive drafts during configuration-style recreation (next candidate)

The active draft continues to use the existing saveable editor state. Other
conversation drafts are retained in memory through an Activity-owned ViewModel
using the already locked lifecycle-viewmodel dependency, not written into the
Bundle, SavedStateHandle, backup, provider request, or a new disk store.
An explicit composition lease activates only after successful composition;
disposal or recreation revokes the previous lease, so stale callbacks cannot
overwrite, remove or clear the new composition's retained map. A confirmed
owner switch clears the map; delete, retention pruning and exact submitted
draft acknowledgement use the exact owner/chat/revision. A newer retained
revision cannot be overwritten by an older restored active snapshot. Explicit
Delete All and ViewModel clearing remove the retained drafts.

This fixes a memory-only configuration lifecycle gap, not process-death,
device reboot, encrypted durable drafts, or ambiguous save-commit recovery.
Those require the separate transactional receipt/draft storage design.
The existing active draft saveable-state privacy boundary is unchanged; no
additional raw inactive text is written to saved state. The pure JVM fixture
checks 100 owner, recreation, abandoned lease, revision and clear groups.
A new prepared Compose StateRestorationTester test preserves two exact unsent
drafts across synthetic restoration and deliberately switches between them
without any provider call. It is not physical rotation/process-death evidence.
The merged #112 source is covered by the focused configuration-style restoration test; it is not process-death recovery.

The active saveable-state snapshot can predate a later acknowledged send or
clear; inactive entries are not durable tombstones. This configuration-only
retainer does not reconcile that preexisting active-snapshot/receipt gap.
Lease activation is one-shot and monotonically ordered across compositions;
a released or older unactivated lease can never reclaim the map.

## Manual backup and phone transfer

The encrypted Export in Settings → Backup and restore is separate from activity
recreation and same-app updates. The Chats and memory category exports the
stored conversation titles/messages and memory items for the current local owner.
It does not include the active unsent composer, inactive in-memory drafts or
unbound recovery text from a detached conversation. Deliberately preserve any
needed unsent text separately, without using Send or an AI provider. The optional
App settings category includes allowlisted options (language, appearance,
retention days and memory-context setting); the optional Plugins category contains
manifests, not executable code or plugin consent. API credentials and Android
permissions are not exported. Imported plugins require destination approval;
check the restored memory-context and retention settings before requesting an AI
reply, because selecting App settings can restore those values.

The system document picker lets the user choose the encrypted backup location;
it may offer local or cloud-backed storage. Choose a location you control and
can access on the destination. This application does not imply automatic cloud
transfer. Retain the password separately, and keep the old installation and
its data until the destination has actually opened the file, shown the expected
preview, and completed the intentional restore with the desired conflict policy.
Exports are bounded. Verify the expected stored conversations, messages and
memory items on the destination before removing the old installation.
A saved-file banner or preview alone is not evidence of a complete round trip.

The current manifest sets `allowBackup=false`. Android's
[Auto Backup guidance](https://developer.android.com/identity/data/autobackup)
notes manufacturer-dependent device-to-device behavior, and Samsung's
[Smart Switch guidance](https://www.samsung.com/us/support/answer/ANS10001412/)
excludes app-private storage from backups. Do not rely on either migration path
for Miss Minutes. Android's [document picker guidance](https://developer.android.com/training/data-storage/shared/documents-files)
explains the user-selected storage boundary. There is no actual phone-to-phone,
Smart Switch or physical Galaxy A35 acceptance here, and a repository feature
is not proof of parity with an installed APK.

