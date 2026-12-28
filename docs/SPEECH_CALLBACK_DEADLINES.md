# On-device recognition callback deadlines (candidate)

The deliberate, on-device recognizer has a bounded wait for the first readiness
or beginning callback (15 seconds), and after a reported endpoint (10 seconds)
for a terminal result or error. These are main-Handler scheduling windows, not
hard real-time or end-to-end speech latency guarantees. After readiness, the
platform endpointer owns active listening; there is no fixed recording duration
cap. The user can still stop. No recognition session starts automatically.

An opaque deadline ticket is specific to the recognizer session and phase.
Replacing, completing, cancelling or closing a session invalidates its ticket.
A duplicate endpoint cannot extend the final wait; late prior callbacks cannot
release or error a newer recognizer. Schedule failure and expiration report the
existing generic failure and release the matching recognizer; no retry,
new permission, network fallback, or automatic message submission is added.

Android's official [RecognitionListener](https://developer.android.com/reference/android/speech/RecognitionListener)
callbacks execute on the application main thread and [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)
requires main-thread active operations. Start rejects an invalid caller before
permission or capture. Existing production start/stop/close call sites operate
on the UI thread; active off-main stop/close dispatch is not established by this
candidate. Closed-provider native fixture calls start on the main thread; it
does not start recognition or grant permission.

Independent synthetic tests must verify ordering (readiness, beginning, endpoint
without beginning, duplicate endpoint, stale session, cancellation, scheduler
failure and terminal result). The JVM state machine is verified locally; native
Kotlin build and a fake recognizer/scheduler integration are required before
promotion. Do not use an actual microphone or infer recognition accuracy,
language support or callback latency on a physical device from these tests.

The provider now has internal recognizer and callback-scheduler seams, while
the public Context constructor still checks the actual microphone permission
and on-device availability before making the real on-device recognizer. The
production scheduler is the main Handler. Native fake tests deliberately inject
a fake recognizer and queued scheduler into the same provider, execute the
actual callback wiring on main, and invoke removed callbacks to check stale
session fences. They assert both startup and endpoint windows, exact-once
release, rejected/throwing schedules, capability denial, replacement, explicit
retry and cancellation without calling a real recognition engine or granting
permission. These tests do not establish real callback latency or active
off-main stop/close behavior. Native execution is required before promotion.
