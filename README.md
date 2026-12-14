<p align="center">
  <img src="docs/mascot/jarvis.svg" width="168" alt="Jarvis bugdroid assistant icon" />
</p>
<p align="center">
  <sub>Mascot inspired by the Android robot, created by Google and used under <a href="https://creativecommons.org/licenses/by/3.0/">CC BY 3.0</a>; adapted for Jarvis.</sub>
</p>

<h1 align="center">Jarvis</h1>

<p align="center">
  <b>A personal, hands-free voice assistant for Android.</b><br/>
  Say <i>“Jarvis”</i> — it opens apps, plays music, sends messages and drives any screen,<br/>
  always asking before doing anything you can’t undo.
</p>

<p align="center">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Android" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4">
  <img alt="Wake word" src="https://img.shields.io/badge/wake%20word-offline-1E2A5A">
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue"></a>
</p>

---

## Why

Built because the stock assistant didn’t work on my phone. Jarvis is small, hackable and private by default: the wake word runs fully on-device, the “brain” is any LLM you choose, and every sensitive action goes through a confirmation gate enforced in code.

> The assistant speaks **Brazilian Portuguese** out of the box (and understands English song/app names mixed in). Prompts and phrases are easy to localize.

## Features

| | |
|---|---|
| 🎙️ **Offline wake word** | “Jarvis” / “Ok Jarvis” detected on-device (Vosk) with echo cancellation, so it works with music playing. No audio leaves the phone while idle. |
| 🧠 **Pluggable brain** | Gemini, Claude, or any OpenAI-compatible endpoint (Hermes Agent, OpenRouter, Ollama). |
| 🛠️ **35 tools** | Apps, music with real autoplay, media/volume, calls, SMS, WhatsApp, alarms, timers, calendar, navigation, web search, flashlight, and generic screen control (read / tap / type / scroll). |
| 👁️ **Acessibilidade para telas difíceis** | Lê rótulos, dicas e posições aproximadas dos elementos; também permite tocar pelo texto, além dos ids. |
| 🔔 **Notifications** | “Read my notifications” gives a short summary grouped by app; reply to a message straight from its notification or clear them — both behind the confirmation gate. Nothing is stored. |
| 🔊 **Avisos offline** | Opcionalmente fala alertas de bateria, carregador, Wi-Fi e novas notificações usando uma voz pt-BR offline instalada no sistema. |
| 📝 **Quick notes** | Salva e lista anotações em arquivo privado local, pela tela ou por comando de voz; não exige rede. |
| ✅ **Confirmation gate** | Messages, calls and taps on “send / buy / pay / delete”-like buttons require a spoken or tapped **yes**. Enforced in code, not in the prompt. |
| 🌅 **Routines** | “Create a *bom dia* routine: weather, today’s agenda, lo-fi on YouTube Music” — then just say “bom dia”. Weather from Open-Meteo (no key), agenda from the phone’s calendar. |
| 😴 **Sleep / awake** | One tap (app, Quick Settings tile or notification) — or “vai dormir” — stops listening and frees the mic. Wake it from the app, the tile or the power button. |
| 💾 **Long-term memory** | Remembers aliases (“mom” → a contact), preferences and routines. Learns from usage patterns and **asks before saving** anything. Fully viewable and deletable in the app. |
| 🌎 **Bilingual speech** | Optional Gemini transcription for mixed Portuguese + English (“play *Humble* by Kendrick Lamar”). |
| 🤖 **Conversation screen** | Full-screen animated Jarvis mascot (listening / thinking / speaking) and a floating card when another app is in front. |
| 🗝️ **Chave Mestra** | The home-screen voice guide checks overlay, accessibility, notifications, microphone and battery access, then opens the relevant Android settings one step at a time. |
| 🎯 **Tactical dashboard** | Dark, chamfered amber panels and an adjustable targeting reticle; the compact binary overlay supports four colors, quick collapse and touch-through areas. |
| 📱 **System assistant** | Can be set as the default digital assistant — hold the power button to summon it. |

### Example

```
You:   Jarvis
Jarvis: Pode falar, tô aqui.            (I'm listening)
You:   toca Humble do Kendrick Lamar   (play Humble by Kendrick Lamar)
Jarvis: Em qual player? YouTube Music ou Spotify?
You:   YouTube Music
Jarvis: Tocando Humble.                 ▶ actually playing — verified via audio state
…later…
Jarvis: Notei que você sempre usa o YouTube Music. Quer que eu lembre disso?
You:   sim
```

### Offline and voice-model status

The wake-word detector, notes, alerts and device tools work locally. Chat currently requires the configured LLM endpoint; this repository does not yet include an on-device LLM runtime/model or Sherpa-ONNX/Piper. When no configured cloud endpoint is reachable, the app reports the offline state rather than claiming that a local LLM answered. Speech output falls back to Android's installed Portuguese voice.

## Architecture

```mermaid
flowchart LR
    W["Wake word<br/>(Vosk, on-device)"] --> S["Session controller"]
    P["Power button<br/>(system assistant)"] --> S
    S --> STT["Speech-to-text<br/>(Gemini or Android)"]
    STT --> A["Agent loop<br/>(tool calling)"]
    A <--> L["LLM<br/>Gemini · Claude · Hermes · OpenRouter · Ollama"]
    A --> G{"Confirmation<br/>gate"}
    G --> T["Tools<br/>intents + accessibility"]
    A <--> M[("Memory<br/>+ usage log")]
    M -.-> LR["Learner<br/>(suggests, asks first)"]
    A --> TTS["Text-to-speech"]
```

More detail in **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

| Package | Responsibility |
|---|---|
| `llm/` | OpenAI-compatible client (incl. Gemini thought signatures) and native Anthropic client, with retries |
| `agent/` | Agent loop and system prompt, session controller, memory learner |
| `tools/` | All tools, the schema DSL, app/contact fuzzy resolvers |
| `voice/` | Wake word engine, Gemini transcriber, Android recognizer wrapper, TTS |
| `service/` | Wake-word foreground service, accessibility service, system assistant integration |
| `data/` | Settings and the memory store |
| `ui/` | Setup screen, conversation screen, floating overlay |

## Getting started

### Download

Download the latest debug APK artifact from the [Android Actions workflow](.github/workflows/android-build.yml) and install it on your phone (allow “install unknown apps” for your browser). Then follow the checklist below.

### Build from source

**Requirements:** JDK 17, Android SDK (platform 35), a phone on Android 8+ and an LLM API key (Gemini has a free tier at [aistudio.google.com/apikey](https://aistudio.google.com/apikey)).

```bash
git clone REPOSITORY_URL jarvis
cd jarvis
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Replace `REPOSITORY_URL` with the clone URL shown by your Git hosting page.

Then open the app and walk through the checklist:

1. Grant permissions (microphone, contacts, phone, SMS, calendar, approximate location, notifications)
2. Allow **display over other apps**
3. Enable the **accessibility service** “Jarvis – controle do celular”
4. Allow **notification access** (optional — for reading and replying to notifications)
5. Set Jarvis as the **default digital assistant** (*Settings › Apps › Default apps › Digital assistant*)
6. Disable **battery optimization**
7. Download the **offline wake-word/recognition model** (~32 MB)
8. Pick a **brain**, paste your key, tap *Salvar*
9. Turn on **“Ativar dizendo jarvis”**

<details>
<summary><b>Xiaomi / POCO / Redmi (HyperOS / MIUI) notes</b></summary>

- Developer options → enable **Install via USB** and **USB debugging (Security settings)**.
- App info → enable **Autostart** and set battery saver to **No restrictions**.
- HyperOS disables accessibility services when an app is updated. Grant once so Jarvis re-enables its own service:
  ```bash
  adb shell pm grant com.nero.assist android.permission.WRITE_SECURE_SETTINGS
  ```
- If accessibility or notification access shows “Restricted setting”: App info → ⋮ → **Allow restricted settings**.
</details>

## LLM providers

| Provider | Base URL | Suggested model |
|---|---|---|
| Google Gemini *(default)* | `https://generativelanguage.googleapis.com/v1beta/openai/` | `gemini-flash-lite-latest` — fastest for voice |
| Anthropic Claude | `https://api.anthropic.com/` | `claude-haiku-5-5` |
| Hermes Agent | `http://<your-server>:8642/v1/` | `hermes-agent` |
| OpenRouter | `https://openrouter.ai/api/v1/` | any model with tool calling |
| Ollama | `http://<your-server>:11434/v1/` | e.g. `qwen2.5` |

<sub>Hermes Agent: set `API_SERVER_ENABLED=true` and a strong `API_SERVER_KEY` in `~/.hermes/.env`, run `hermes gateway`, and expose it only on your LAN or VPN.</sub>

## Troubleshooting

| Symptom | Fix |
|---|---|
| Doesn’t wake up | Voice model not downloaded, listening switched off, or the Jarvis app is in the foreground (listening pauses there — use the mic button). |
| Wakes up on its own | Raise `WAKE_CONFIDENCE` in `VoskEngine.kt`. |
| Opens the player but doesn’t play | Accessibility service is off (autoplay needs it). |
| Model 404 | Providers retire models; use `gemini-flash-lite-latest`. |
| Dictation in other apps stopped | Becoming the assistant can switch the default voice input; set it back to Google. |

## Roadmap

- [x] Read and reply to notifications
- [ ] Streaming responses + Sherpa-ONNX/Piper neural TTS
- [ ] Screenshot-based vision fallback for complex screens
- [ ] Trainable wake word (openWakeWord) and in-app sensitivity slider
- [x] Routines (“good morning” → weather + agenda + music)
- [ ] Scheduled routines (run “bom dia” automatically at 7:00)
- [ ] API key encrypted with Android Keystore

## Security & privacy

No secrets in the repo, keys stay on the device, wake word is 100% offline, sensitive actions are gated in code and memory never stores message contents. See **[SECURITY.md](SECURITY.md)**.

## License

Released under the [MIT License](LICENSE). The Vosk speech model downloaded at runtime is licensed separately by its authors (Apache 2.0).

---

<p align="center"><sub>Made with stubbornness by the Jarvis community — and a tiny robot butler.</sub></p>
