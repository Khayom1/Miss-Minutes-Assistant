# AI tool-round admission (development candidate)

The shared tool loop validates the original request and all tool arguments in a reply before any tool in that round can execute. Malformed scalar text, invalid JSON, duplicate decoded object members, oversized or over-depth arguments and non-object arguments are rejected. No guess, replay, automatic retry or extra tool permissions are introduced. If an already-executed action returns invalid or oversized text, processing stops without a later action or provider retry. An invalid result is not proof that the preceding action did not occur.

The draft changes the shared tool loop only; it does not replace the existing API transport, DeepSeek response envelope or another provider's implementation. The independently reviewed strict object and Unicode Java fixtures passed 462 and 224 groups on the JVM. Fake-provider/executor Kotlin and Java JUnit tests are prepared; Android compilation and exact hosted acceptance remain pending. No microphone, calendar, model, network provider or actual user action was invoked. This is not a physical-device result or a released build.

## Current-base diagnostics

The prior exact draft compiled and the established fake-provider loop suite
passed 16 named cases. Full API 34 instrumentation stopped at 5 of 130
tests after an Activity-destruction Compose SlotWriter crash in the backup
settings test. A documentation-only draft showed the same teardown failure;
that does not establish its cause or authorize skipping the test.

The next diagnostic explicitly requires the eight new fake-provider Unicode
boundary cases and two strict-JSON cases by name, with no skipped or failed
cases. A separate disposable API 34 job overlays only the pinned test-harness
file from draft #122 (exact original and replacement blobs verified, current
tool-loop source unchanged), then requires all 130 instrumentation cases,
including backup and local plugin settings. The normal full CI remains
unchanged and must still pass; the overlay is comparative evidence only, not a
merge of #122 or proof of a production fix. No user microphone, live provider,
permission change, or actual tool action is requested by this diagnostic.
