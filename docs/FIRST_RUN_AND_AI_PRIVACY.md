# First run: connect AI and understand what stays offline

This guide describes the current `main` implementation. It does not describe draft pull requests or planned features as available.

## 1. What you need

- Miss Minutes Assistant installed on Android 14 or later.
- An internet connection for AI-generated replies.
- Your own DeepSeek API key.

The current `main` build uses the DeepSeek Chat Completions endpoint directly. It does not yet provide the multi-provider setup or on-device language-model inference described by some open development proposals.

## 2. Add your DeepSeek API key

1. Open Miss Minutes Assistant.
2. Open **Settings**.
3. Find the **AI & voice** section.
4. In **DeepSeek API key**, paste your personal key.
5. Select **Save API key**.
6. Return to Chat and send a short test message while connected to the internet.

The current input accepts keys beginning with `sk-` and containing 20–512 characters. The app validates this format locally; saving a key does not prove that DeepSeek has accepted it. If the provider rejects the key, check it with DeepSeek and replace it in Settings.

The key is encrypted with AES-256-GCM using an Android Keystore key. The encrypted value is stored in the app's private preferences on this device. The app sends the key as a bearer credential directly to `https://api.deepseek.com/chat/completions` over HTTPS; it does not route the request through a VEYROST proxy.

To remove the saved key from this device, use **Remove key** in the same Settings section. Removing it from the app does not revoke the credential at DeepSeek; revoke or rotate a compromised key with the provider separately.

## 3. Understand local storage versus offline AI

These are different capabilities:

| Capability | Current `main` behavior |
|---|---|
| Guest account | No mandatory sign-in; local guest workspace |
| Conversation history | Stored locally on the device |
| Saved memory | Stored locally; memory context is optional |
| AI-generated replies | Requires the saved DeepSeek key and internet access |
| On-device language-model inference | Not available; no inference engine is installed |
| Text-to-speech | Uses the Android device's TTS service; voice availability depends on the device |
| Speech input | Uses the Android recognition service; locale availability and quality depend on the device |

“Local conversations” does not mean that an AI model runs locally. When you request an AI reply, the current conversation context is sent to DeepSeek. If memory context is enabled, the selected saved-memory context may also be included. Review the message and memory settings before sending information you do not want transmitted to the provider.

Speech input and Read Aloud are separate from language-model inference. Their on-device availability does not make chat replies work offline.

## 4. If a reply does not arrive

- **API key required:** add the key in Settings.
- **Key rejected:** check the key with DeepSeek, then replace it in Settings.
- **Rate limit reached:** wait and try again later; do not repeatedly resend consequential instructions.
- **Connection or timeout error:** check internet access and provider availability.
- **Invalid response:** the provider returned a response the app could not safely use; retry only after checking whether the original request caused an external action.

Miss Minutes does not automatically replay an uncertain device or remote action. A failed or interrupted response is not proof that an external action did not occur.

## 5. Current feature boundary

The current default branch has one configured cloud provider path: DeepSeek. Multi-provider profiles, custom endpoints, imported local models, LiteRT-LM and GGUF inference must not be treated as shipped until their implementation is merged into `main`, passes exact-head validation, and is documented as available.

For technical status and validation limits, see the [AI response reliability notes](AI_RESPONSE_RELIABILITY.md) and [unified integration plan](UNIFIED_INTEGRATION_PLAN.md).
