# Read Aloud: bounded wait for an utterance to start

Development proposal, not a device result. Each accepted chunk has one
startup wait owned by its exact playback and utterance identity. If the engine
provides neither the start event nor a terminal event before the 10-second
main-dispatcher timeout, stop the current request and return the existing
read-aloud failure result. Do not retry or continue with a later chunk.
A start or terminal event cancels the pending wait; stop, close and replacement
invalidate it. A late event or old timeout cannot advance or cancel a newer
chunk. The candidate partitions a single explicitly requested reply into bounded sequential chunks rather than silently truncating the text at 8,000 UTF-16 units. It preserves exact valid Unicode text within the 64,000-unit/256-chunk bound, checks the selected offline voice for each chunk, and does not use a network-required voice. No new permission or network fallback is added. An unsupported or failed request returns the existing error rather than retrying.

Android's `UtteranceProgressListener.onStart` is an engine progress signal before
expected audible playback, not proof that the listener heard it. The wait is
not a playback duration limit or hard real-time deadline; a blocked main thread
can delay it. An engine that signals start and later stalls still requires
separate completion/error handling. Engine stop itself is not certified to
release the audio sink instantly.

## Acceptance

Use fake utterance identities and no actual audio in the disposable test:
missing start/terminal, start just before timeout, terminal before queued timer,
stop/replacement/close, old start/error/timeout interleaving with next chunk,
failed scheduler, and legitimate long speech after start. Verify one typed
failure and no automatic retry. Preserve existing ownership and language
controls. Local Java fixtures passed 121 partition groups and 100 deterministic startup identity groups; the prepared
JUnit and static adapter checks do not run Android speech synthesis. Native
Android Kotlin compilation, engine callback/stop timing and real device
acceptance remain pending.

### Proposed fake transport integration

A narrow internal factory/engine/dispatcher boundary preserves the real public
Context constructor, Android's on-device voice metadata, the native maximum
input length and QUEUE_FLUSH. Only the production adapter creates
TextToSpeech; the fake acceptance uses the actual AndroidTtsProvider
orchestrator with an in-memory voice list, synthetic callback listener and
deterministic dispatcher. It neither instantiates an Android TTS engine nor
plays audio. Seven proposed API 34 tests cover synchronous init ordering,
offline selection, exact sequential Unicode chunks, a missing startup callback,
late/duplicate callback isolation through replacement/stop/close, voice or
limit drift, scheduler and speak rejection, failed listener setup/network-only
voices and failed stop. Each native test is intended to assert precise request
counts and terminal behavior, with no automatic retry. The pure Java planner
and startup identity tests and source checks are local evidence only. Kotlin
compilation, native fake-transport execution, actual engine/voice/audio and
physical-device acceptance remain separate gates. The existing green PR
continues to use the previous exact transport until the new candidate is
verified.

### Requested language is authoritative (next candidate)

If the configured requested language has no installed offline voice, the
provider reports unavailable instead of silently choosing a voice for a
different device-default language. Existing same-language quality selection and
per-chunk offline voice identity validation remain unchanged. The added fake
transport fixture supplies only a voice for the current device default and
requests a different language; it expects no native request or voice config.
No global locale, real TTS engine, permission, capture or audio is used by
the fixture. It is prepared but not executed on Android here. MainActivity
currently constructs the default provider from the device locale; passing
the explicit app-language choice per utterance requires coordinated UI/API
work and is not claimed here.

The owned draft adds a public-repository, same-repository API 34 diagnostic
restricted to the M2 branch. It runs exactly the seven fake speech-recognition
and eight fake TTS-transport cases, records checkout identity, and checks the
15 actual XML testcase identities and results, rejecting missing, duplicate,
failed or skipped cases. No permission grant, live microphone or audio output
is part of this diagnostic. This does not replace the full Android CI or
evidence on an actual device.
