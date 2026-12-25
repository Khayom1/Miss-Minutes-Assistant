# On-device model performance report

A small, local, dependency-free reporting tool for an honest comparison of Miss Minutes with comparable local inference applications, such as Google AI Edge Gallery. It does not run a model, access the microphone, load prompts, use API keys, or send network requests.

**Current boundary:** local model inference is not available in the baseline main build. The separate LiteRT-LM candidate receives asynchronous chunks but buffers them before returning a completion (draft #95). Engine first-token latency and the user's first-visible-content latency therefore need separate measurements. Actual Galaxy A35 measurements have not been performed.

## Reproduce the scorer

```bash
python -m unittest discover -s tools/model_qa -v
python tools/model_qa/report.py /path/to/local-run.json
python tools/model_qa/report.py /path/to/assistant-run.json --compare /path/to/other-run.json
```

Use a JSON object of this shape. The values below are **synthetic examples only** and do not represent a device or real measurement.

```json
{
  "schema_version": 1,
  "build": "synthetic-example-only",
  "conditions": {
    "device_model": "example device",
    "android_build": "example OS build",
    "protocol_id": "offline-model-v1",
    "model_sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
    "prompt_set_sha256": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
    "generation_config_sha256": "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
    "resolved_backend": "CPU",
    "network_mode": "offline",
    "context_tokens": 512,
    "max_output_tokens": 128
  },
  "trials": [
    {"id":"warm-01","status":"ok","ttft_ms":100,
     "first_visible_ms":500,"last_token_ms":900,"completed_ms":1000,
     "generated_tokens":9,"peak_pss_mib":250}
  ]
}
```

Record actual SHA-256 values for an authorized model, a fixed synthetic prompt set, and a canonical generation configuration (tokenizer, sampling, thread settings and comparable runtime controls). Do not include model paths, prompt text, personal data or device serial numbers in the report. Use the actual resolved backend (CPU/GPU/NPU). If it cannot be observed, use `unknown`; configured AUTO alone cannot prove comparability.

## Controlled acceptance, not yet executed

- Use identical authorized model bytes and tokenizer, prompt set, context length, output limit, generation settings, resolved accelerator and actual physical device/OS for both systems.
- Keep the same protocol ID only when test conditions match: device power state, thermal starting range, offline network setting, prompt order, warm-up and cooldown, and cold/warm definitions.
- Record ten cold trials (`cold-01`–`cold-10`) with model/runtime initialization included and ten warm trials (`warm-01`–`warm-10`) with the model already loaded; reset conversation independently. Use isolated synthetic input, not real chat history. 
- Record each trial once. Supported status values: `ok`, `timeout`, `oom`, `anr`, `cancelled`, `error`. Missing trials remain missing; failed trials are not scored as fast.
- On a successful trial, `completed_ms` is elapsed time from deliberate request to valid final completion. Optional `ttft_ms` is the first generated model token; `first_visible_ms` is the first actual generated content rendered, not a pending placeholder. `last_token_ms` and the actual `generated_tokens` enable a decode throughput estimate of (tokens minus one) divided by first-to-last-token time. Unavailable telemetry stays absent; do not estimate tokens from character or word counts.
- Optional `peak_pss_mib` is measured process PSS over the trial; provide paired `temperature_start_c` / `temperature_end_c` and `battery_start_pct` / `battery_end_pct` only when measured under the same conditions.

The report shows coverage, OOM/ANR/timeout/failure counts, sample denominators, median and nearest-rank p95, and declines comparative deltas for different or incomplete conditions. Each metric requires complete measurement on both runs for a reported delta. No synthetic measurements are real results, and lower latency alone does not prove better answer quality.

Future targets for a controlled physical Galaxy A35 test: zero OOM/ANR in 20 completed trials, then establish a baseline before judging the proposed warm first-visible p95 of 2 seconds and decode rate of 10 tokens/second. Measure startup, energy, thermal and user-visible responsiveness separately. A genuine offline test requires an explicitly authorized isolated device test and no provider call, external tool, background model download or new permission. The Python unit suite validates reporting logic only.
