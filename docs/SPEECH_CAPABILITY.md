# Local speech capability

Miss Minutes uses Android's on-device recognizer for deliberate one-shot speech input. Device-level recognizer availability alone does not prove that Tajik (tg-TJ), Russian (ru-RU) or English (en-US) speech is installed.

The query-only capability adapter uses Android API 33's `checkRecognitionSupport` with the same requested intent as speech capture. Its result distinguishes an installed language, pending download, supported but not installed, online-only advertisement, exact locale not advertised, unavailable service, unsupported/unavailable language, denied, unknown, failed and timed-out queries. A generic language tag or another region does not establish support for the chosen exact locale. An installed advertisement is not measured recognition accuracy.

The adapter is not wired to the existing screen yet. A subsequent explicit UI integration must display these distinct outcomes and preserve access to typing, cancel or replace checks on screen/locale changes, never automatically download a model or switch to a remote recognizer. A support check does not start listening, request microphone permission or trigger a download. Queries use a fresh disposable on-device recognizer, main-thread callbacks, a five-second timeout and exactly-once release; stale callbacks cannot change the current selection. Existing capture behavior is unchanged.

Tests use a pure fake support backend; a device query, actual Tajik recognition quality, Android/OEM compatibility and physical Galaxy A35 testing remain separate. See [the speech QA protocol](../tools/speech_qa/README.md) for measuring real transcriptions only when an authorized test device is available.

References: [RecognitionSupport](https://developer.android.com/reference/android/speech/RecognitionSupport), [RecognitionSupportCallback](https://developer.android.com/reference/android/speech/RecognitionSupportCallback), and [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer).
