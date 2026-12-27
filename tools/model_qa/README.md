# On-device model performance report

A small, local, dependency-free reporting tool for an honest comparison of Miss Minutes with comparable local inference applications, such as Google AI Edge Gallery. It does not run a model, access the microphone, load prompts, use API keys, or send network requests.

**Current boundary:** local model inference is not available in the baseline main build. The separate LiteRT-LM candidate receives asynchronous chunks but buffers them before returning a completion (draft #95). Engine first-token latency and the user's first-visible-content latency therefore need separate measurements. Actual Galaxy A35 measurements have not been performed.

## Model format and runtime compatibility

This matrix describes the repository's current `main` branch and the open proposals inspected on 2026-12-27. A proposed format is not an installed capability: neither import acceptance nor a filename extension proves that a model can be loaded or run.

| Model/container | Current `main` | Open implementation proposal | Compatibility rule |
|---|---|---|---|
| `.litertlm` | Not available; no on-device inference engine is installed | PR #94 proposes LiteRT-LM 0.18.0; PR #95 proposes LiteRT-LM 0.19.1 | Requires the exact LiteRT-LM runtime and a model artifact converted for a supported LiteRT-LM architecture/operator set. The two proposals use different runtime versions and must not be treated as one validated configuration. |
| `.gguf` | Not available | PR #95 proposes a bundled llama.cpp JNI backend | Requires a GGUF model architecture and quantization supported by the pinned llama.cpp build and target ABI. A valid GGUF container alone is insufficient. |
| `.onnx` | Not available | No ONNX Runtime adapter identified in the inspected proposals | Not interchangeable with LiteRT-LM or GGUF; requires a separate ONNX runtime and Android integration. |
| `.safetensors`, raw checkpoints, tokenizer/config folders | Not available | No direct loader identified in the inspected proposals | These are not drop-in LiteRT-LM or GGUF runtime inputs. A separately reviewed conversion/import pipeline would be required. |
| Unknown extension or arbitrary binary | Not available | No generic loader | Reject or leave unsupported; never infer compatibility from a filename or file picker success. |

### What the open proposals actually claim

- [PR #94](https://github.com/Khayom1/Miss-Minutes-Assistant/pull/94) proposes an AI Model Center and LiteRT-LM local inference for `.litertlm` files. Its description specifies LiteRT-LM 0.18.0.
- [PR #95](https://github.com/Khayom1/Miss-Minutes-Assistant/pull/95) proposes LiteRT-LM plus a separate llama.cpp JNI engine for `.gguf` files, with ARM64 and x86_64 builds. Its description specifies LiteRT-LM 0.19.1.
- Both remain open and are not part of `main` as of 2026-12-27. Their implementation, dependency lockfiles, native build, licenses/notices, and exact-head CI must be reviewed together before any support claim is promoted.

### Import and load acceptance gates

A future model import flow should report separate states rather than a single misleading “supported” flag:

1. **File accepted:** extension/container recognized and file copied to app-private storage safely.
2. **Integrity checked:** size and SHA-256 recorded; truncated or changed content rejected.
3. **Runtime matched:** an installed backend explicitly claims the format, model architecture, tokenizer and quantization.
4. **Load verified:** backend initialization succeeds on this device; unsupported operators, ABI mismatch, missing tokenizer assets and insufficient memory are surfaced as actionable errors.
5. **Inference verified:** a bounded synthetic prompt completes without network access, OOM or ANR; the result is not confused with a cloud-provider response.

A failed load must not delete the user's source file or silently switch to a cloud provider. Do not automatically download missing weights or send model contents to a server. Any optional fallback must be disclosed and explicitly selected by the user.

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
