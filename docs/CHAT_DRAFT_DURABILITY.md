# Local draft durability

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
