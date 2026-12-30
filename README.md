# Haedar AI

Starter project: Android voice client + standalone Go AI API gateway.

## Architecture
- Android: local speech recognition (`SpeechRecognizer`) and text-to-speech (`TextToSpeech`).
- Go server: exposes `/v1/chat` and forwards requests to a configurable OpenAI-compatible custom API.
- The custom AI provider API key is kept on the server, never inside the APK.

## Run the server
Requires Go 1.22+.

```bash
cd server
cp .env.example .env
# Set AI_BASE_URL, AI_API_KEY, AI_MODEL in your environment (or edit .env and export values).
export AI_BASE_URL="https://your-provider.example/v1"
export AI_API_KEY="your-secret-key"
export AI_MODEL="your-model"
go run .
```

The server listens on `:8080` by default. Test:
```bash
curl http://localhost:8080/health
```

`POST /v1/chat` body:
```json
{"message":"سلام","history":[]}
```

## Android
Open `android/` in Android Studio. Set `BASE_URL` in `app/build.gradle.kts` to your server URL, for example `https://api.example.com/`.
The starter uses Android's on-device/system speech services where available. Speech recognition may use a device speech service and may require network depending on the installed engine.

## Important
- Use HTTPS in production.
- Do not expose port 8080 publicly without a reverse proxy, TLS, and authentication/rate limiting.
- This is a starter implementation, not a production-hardened service.
