# Local AI model support

Miss Minutes supports two on-device model formats:

- LiteRT-LM files (.litertlm) run through Google's LiteRT-LM runtime.
- GGUF files (.gguf) run through the Android JNI backend from the pinned upstream llama.cpp submodule.

The model picker estimates required RAM from the file size, adds a reserved amount for Android and the inference context, and sorts models that fit the current device first. A model that does not pass the memory estimate remains visible below suitable models but cannot be selected. Before the first engine load, the app separately checks currently available RAM. The estimate is conservative, not a benchmark guarantee.

GGUF models run on CPU through the upstream Android backend in this integration. The CPU/GPU/Auto option applies only to LiteRT-LM models. A selected GGUF model does not silently switch to another model if it cannot load.

## Add your own model

From AI Settings, import a model already stored on the phone, or paste a direct HTTPS download URL. The filename can be supplied explicitly when the URL does not end in a supported extension. An optional SHA-256 checksum is verified before the file is added. Downloads are bounded by the app's size and available-storage limits, redirects must remain HTTPS, and downloaded GGUF files are checked for the GGUF header before they appear in the model list.

Only direct `.gguf` and `.litertlm` files are accepted. A repository page or a ZIP archive is not a model file; use the direct download link for the actual model weights.

## Third-party notices and model licenses

The APK includes the full MIT license for the pinned llama.cpp native engine and the full Apache License 2.0 for the Qwen3-0.6B starter model under `app/src/main/assets/licenses/`, together with a third-party notices file. The application does not bundle user-imported or user-downloaded model files inside the APK. Users must check the license and redistribution rights of every additional model they add.

## Build requirements

The repository contains a pinned third_party/llama.cpp Git submodule. Clone or update the repository recursively:

```bash
git clone --recurse-submodules https://github.com/Khayom1/Miss-Minutes-Assistant.git
git submodule update --init --recursive
```

Android builds use NDK 29.0.13113456 and CMake 3.31.6. The Android CI workflow installs both versions before compiling the APK.

## Limits

The application validates the GGUF header before import, but the final architecture, tokenizer and tensor compatibility check occurs when llama.cpp loads the model. A valid GGUF file can still use an architecture unsupported by the pinned llama.cpp revision or exceed the phone's memory budget. Third-party model licenses and usage terms remain the user's responsibility.
