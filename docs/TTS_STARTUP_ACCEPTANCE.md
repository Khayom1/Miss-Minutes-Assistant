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
