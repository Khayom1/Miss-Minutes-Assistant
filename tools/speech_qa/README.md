# Offline speech QA — fixed regression corpus v1

Miss Minutes requests Android recognition for `tg-TJ`, `ru-RU`, and `en-US`. Availability of a language tag and device-level on-device recognition does not establish accuracy for that language. This small local QA tool creates a repeatable baseline for later physical-device tests, including the Galaxy A35, without running speech recognition itself.

The corpus contains **90 synthetic text prompts**: 30 per locale, with six groups covering conversational prompts, daily questions, spoken numbers, language-specific sounds, assistant-related phrases, and longer sentences. It is an initial fixed regression corpus, not a hidden held-out set, an audio dataset, or a multilingual intent-accuracy benchmark. Maintain a separate held-out set for future comparisons; do not tune a model on this corpus and represent the resulting score as independent validation.

## Scoring with locally recorded results

The scorer uses Python's standard library and requires no network, provider API, device permissions, audio upload or third-party dependency.

```bash
python -m unittest discover -s tools/speech_qa -v
python tools/speech_qa/score.py /path/to/local-results.json
```

Example synthetic results file (partial, not actual measurements):

```json
[
  {"id":"tg-TJ-01","status":"ok","transcript":"Салом, имрӯз чӣ хабар?","start_to_final_ms":1200},
  {"id":"ru-RU-01","status":"unsupported"},
  {"id":"en-US-01","status":"no_match"}
]
```

Use unique corpus IDs. Record `ok` only for a nonempty accepted final transcript. Other statuses: `unsupported`, `denied`, `no_match`, `unavailable`, `cancelled`, `error`. Missing rows are explicitly counted as missing. If the current UI only exposes a generic error, record `error` rather than guessing its cause. Invalid, duplicate or unknown rows are rejected.

Report per locale and group:

- **Coverage**: successful final transcripts divided by all expected trials.
- **Exact match across all expected trials**: raw and normalized strings; absent, failed and unsupported trials are never correct.
- **WER/CER**: Levenshtein edit distance divided by successful reference words/code points only. The denominator is printed and no-success metrics are null, not zero. Rates can exceed 1 if many insertions occur.
- **Latency (optional)**: user-start to accepted final callback in milliseconds, including the spoken utterance and endpoint detection. Use comparable utterance duration and protocol when comparing systems; do not label this model inference latency.

Normalization applies NFC, case-folding, punctuation-to-space and whitespace collapsing. It retains different letters and numbers (for example, Tajik `ӣ` is not replaced with `и`; spoken numbers are not translated to digits). CER includes spaces. Output is aggregate-only; it contains no raw transcript text. Keep the results file local, and submit only these synthetic or intentionally consented prompts with no personal information.

## Future device acceptance — not yet executed

Use a supported, authorized device, an explicit isolated test session, consented speech, and the same defined protocol for each system. Record the exact app/build, Android version, recognition service/version, selected locale, offline connectivity state, speaker count and room/noise conditions separately. Use a fresh empty composer, capture the accepted final transcript only, and clear the draft after each trial. Do not press Send, invoke wake-word commands, or call an AI provider. Current composer recognition appends to the draft; voice wake is a separate flow and is outside this test. No permission or role changes are implied by preparing this corpus. Where the device cannot supply a locale, record unsupported and preserve the coverage denominator. A genuine requirement for a device permission must be handled by the device owner explicitly.

Use the same language recordings or consistent human test protocol on each eligible system before comparing transcription. WER/CER cannot establish intent execution accuracy or global superiority. The next milestone is a larger independent held-out multilingual test and a deterministic fake callback/locale availability harness. Do not claim Galaxy A35, on-device Tajik recognition or actual offline accuracy from this scoring utility's unit tests.
