# ToonForge Tagalog

On-device 1080x1920 30fps Tagalog animated storytelling studio built with Kotlin, Jetpack Compose, OkHttp (+ Cloudflare/Google DoH DNS fallback), Jetpack DataStore, Media3 ExoPlayer, and EGL14 + MediaCodec + MediaMuxer hardware MP4 export.

## Script & TTS Pipeline Modes

1. **Direct Script (Zero-Timeout):** Paste or import `.json` storyboards or plain Tagalog paragraphs/sentences (auto-splits into balanced scenes with varied camera motions, poses, alternating shot framing, and style-matched visual prompts) straight to ElevenLabs TTS.
2. **Custom LLM API:** Supports Groq, Gemini OpenAI-compatible endpoints, DeepSeek, OpenRouter, and custom OpenAI-compatible proxies with SSE streaming + automatic non-streaming fallback.
3. **AI Horde (`https://aihorde.net`):** Async community text & art generation queue with Cloudflare/Google DNS-over-HTTPS fallback.

## Building Locally (Android Studio / CLI)

1. Ensure `debug.keystore` exists once after cloning (restores from `debug.keystore.base64` if present, or generates a standard Android debug keystore):
   ```bash
   if [ -f debug.keystore.base64 ]; then
     base64 -d debug.keystore.base64 > debug.keystore
   else
     keytool -genkeypair -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
   fi
   ```
2. Open in Android Studio (Gradle 9.3.1 / JDK 17+) or run unit tests and build the debug APK via Gradle CLI:
   ```bash
   gradle :app:testDebugUnitTest :app:assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions CI

Pushing to `main` or `master` automatically runs `.github/workflows/android-build.yml`, provisions `debug.keystore`, executes `:app:testDebugUnitTest`, builds `app-debug.apk`, and attaches it as a downloadable workflow artifact (`toonforge-tagalog-debug-apk`).
