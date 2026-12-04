# Ultron — Personal AI Voice & Chat Assistant (Android)

Ultron is a modern, dark-mode native Android personal AI assistant built with Kotlin, Jetpack Compose, and Material Design 3. It opens directly into a futuristic animated crimson circular core with **no sign-in required**, combining natural bilingual **Hindi & English (plus Hinglish)** conversations powered by **Google Gemini** via Firebase AI Logic, **push-to-talk, tap-to-talk, and tap-the-core voice input**, **ElevenLabs multilingual voice synthesis**, and **on-device chat history** persisted locally with Room.

---

## Implemented Features (Phase 1)

- **Instant Voice-First Launch (No Sign-In)**
  - Opens straight into the Ultron reactor core and live chat screen with zero login wall.
  - Tap the glowing circular core directly (or use the microphone button) to start speaking right away.
- **Futuristic Dark UI & Animated Core**
  - Void obsidian (`#08080A`) and deep charcoal (`#111114`) surfaces with laser crimson (`#FF1E2D`) accents.
  - Multi-layered `Canvas` glowing circular reactor core with 5 animated states: **Standby**, **Listening** (reactive to live microphone loudness), **Thinking**, **Streaming**, and **Speaking** (rhythmic concentric pulse waves synced to audio playback).
  - Adaptive responsive layout: modal history drawer on phones and persistent side-pane history on tablets / unfolded foldables.
- **Gemini AI Brain (Keyless Firebase AI Logic)**
  - Uses `gemini-4-hydrogen` (`ThinkingLevel.LOW`) with real-time token streaming (`sendMessageStream`) and automatic split-timeout failover (`25s` primary → `35s` fallback) to `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`).
  - Bilingual Hindi, English, and Hinglish system instruction matching the user's preferred language naturally.
- **Voice Input (Microphone & Push-to-Talk)**
  - In-app microphone permission rationale dialog followed by Android runtime `RECORD_AUDIO` request.
  - **Hold-to-Talk (Push-to-Talk)**: hold the crimson microphone button to speak with live partial transcript; release to send, or slide up/away to cancel.
  - **Quick-Tap / Core Tap**: tap the mic button or glowing core for hands-free listening until pause.
  - Quick `EN` / `हि` locale toggle (`en-IN` / `hi-IN`) in the top bar.
- **Voice Output (ElevenLabs TTS + Device Fallback)**
  - Calls `POST https://api.elevenlabs.io/v1/text-to-speech/{voice_id}?output_format=mp3_44100_128` using the **`eleven_multilingual_v2`** model for high-fidelity Hindi & English speech.
  - Works out of the box with just `ELEVENLABS_API_KEY` by defaulting to ElevenLabs' official multilingual voice **George (`JBFqnCBsd6RMkjVDRZzb`)**, with optional custom `ELEVENLABS_VOICE_ID` override and automatic `GET /v1/voices` fallback lookup if a voice ID returns HTTP 404.
  - Caches generated MP3 clips temporarily in app cache for instant replay without burning extra API credits.
  - Automatically falls back to Android's built-in `TextToSpeech` (with Devanagari script detection for `hi-IN` vs `en-IN`) when ElevenLabs credentials are not yet configured or unavailable, showing the active engine status and any HTTP status reason clearly.
  - Auto-Speak toggle, per-message replay/stop buttons, copy action, and an instant **Stop Speaking** pill.
- **On-Device Chat History (Room)**
  - Persists conversations, messages, and executed device action badges locally on-device using Android Room + KSP (`v2` with non-destructive `MIGRATION_1_2`).
- **Unlocked Hands-Free Assistant Mode (`"Hello Ultron"`)**
  - Opt-in microphone foreground service (`foregroundServiceType="microphone"`) with a visible persistent notification (`Speak Now` / `Stop` controls).
  - Automatically **pauses** when the screen turns off/locks (`ACTION_SCREEN_OFF`) and **resumes** when unlocked (`ACTION_USER_PRESENT`).
  - Supports bilingual wake phrases (`"Hello Ultron"`, `"Hey Ultron"`, `"हेलो अल्ट्रॉन"`, `"अल्ट्रॉन"`) with one-shot commands (e.g., *"Hey Ultron, flashlight on karo"*) from the Home screen or inside the app, plus an optional **Hands-Free Follow-Up** conversation loop.
  - Supports Android **`ACTION_ASSIST` / `VOICE_COMMAND`** (Default Digital Assistant settings shortcut) and an **Android Quick Settings Tile**.
- **Voice Device Commands (Play-Compliant, Zero Restricted Permissions)**
  - Gemini (`Schema.obj` structured JSON routing) understands natural Hindi, English, and Hinglish commands to control: **Flashlight** (Camera2 torch), **Media/Ring/Alarm Volume & Mute**, **Live Battery Status**, **Live Time & Date**, **Alarms & Timers**, **Open Popular Apps** (explicit `<queries>`, no `QUERY_ALL_PACKAGES`), **Camera (Photo/Video)**, **Google Maps Navigation**, **Web Search**, **Validated HTTPS URLs**, **YouTube/Media Search**, **System Settings Panels** (Wi-Fi/Internet, Bluetooth, Display, Sound, Battery, Location, Airplane, Apps), **Phone Dialer** (pre-filled confirmation), **SMS / WhatsApp / Email Drafts** (pre-filled confirmation), and **Android Share Sheet**.

---

## Deferred Future Roadmap (Not Yet Implemented)

Per Phase 1 scope, the following integrations are intentionally excluded from the app for now:
1. YouTube channel statistics and comment management.
2. Google Calendar event viewing and meeting creation.
3. Consent-based long-term user memory across sessions.

---

## Secrets & Security Setup

### 1. Google Gemini (No API Key Required)
Gemini requests run through **Firebase AI Logic** authenticated via **Firebase App Check** attestation—no `GEMINI_API_KEY` is required or embedded in the APK.

### 2. ElevenLabs Voice Credentials
Configure your key in the **Secrets panel in Google AI Studio** (see `.env.example`):

```properties
ELEVENLABS_API_KEY=YOUR_ELEVENLABS_API_KEY
ELEVENLABS_VOICE_ID=JBFqnCBsd6RMkjVDRZzb
```

`ELEVENLABS_VOICE_ID` is optional; leave it at the default to use George (`JBFqnCBsd6RMkjVDRZzb`), or enter any custom ElevenLabs voice ID. The Secrets Gradle Plugin injects `.env` values into `BuildConfig` at build time (`.env` is listed in `.gitignore` and never committed).

> **Security Warning for Production Releases**: For this Android prototype, third-party ElevenLabs credentials injected via `BuildConfig` are packaged inside the compiled APK. Android APKs can be decompiled, so **do not share the generated APK file publicly or with unauthorized individuals** when live keys are configured. Before releasing publicly on Google Play, proxy ElevenLabs requests through a secure backend endpoint (such as Firebase Cloud Functions) verified by App Check.

---

## Running Local Tests

- **Android Unit & Robolectric Tests**:
  ```bash
  gradle :app:testDebugUnitTest
  ```
- **Build Debug APK**:
  ```bash
  gradle :app:assembleDebug
  ```
