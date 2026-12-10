# Darija Translator — React Native / Expo mobile app

A cross-platform mobile client (Android, iOS, web) for the secured Darija Translator REST API. Built with Expo
SDK 58 and React Native 0.88.

## Features

- Translate English (or another source language) into Moroccan Darija through the REST service.
- HTTP Basic authentication; the provider API key stays on the Java server.
- Arabic-script result with RTL layout, provider/model/latency badges and offline-fallback notice.
- Copy the result (`expo-clipboard`) and read it aloud (`expo-speech`, `ar-MA`).
- Settings modal (URL, username, password, connection test) persisted with AsyncStorage.
- Auto-detects the development machine's LAN IP from Expo (`Constants.expoConfig.hostUri`) so a physical phone can
  reach port 8080; tap the gear icon to override it.
- Clear errors for network failures, invalid credentials, validation and rate limiting.

## Run

```bash
cd clients/react-native
npm install
npx expo start
```

Then scan the QR code with Expo Go, or press `a` for an Android emulator / `i` for an iOS simulator.

Start the Java backend first, listening on all interfaces (the default):

```bash
cd backend
mvn package
java -jar target/darija-translator-service-1.0.0-all.jar
```

### Reaching the API from a device

| Environment | URL to use |
| --- | --- |
| Expo Go on a phone (same Wi-Fi) | `http://<computer-LAN-IP>:8080` (auto-detected from Metro) |
| Android emulator | `http://10.0.2.2:8080` |
| iOS simulator | `http://localhost:8080` |
| Web (`npx expo start --web`) | `http://localhost:8080` (CORS is enabled by the server) |

If the phone cannot connect, allow Java through the firewall and make sure the phone and computer are on the same
network. The server binds to `0.0.0.0` by default.

> Expo Go permits local HTTP during development. A standalone Android build should use HTTPS, or add an explicit
> network security configuration with `expo-build-properties` before pointing it at a plain-HTTP server.

## Configuration

The gear icon opens the settings modal. The demo account is `darija` / `darija123`. Settings are stored in
AsyncStorage on the device; use the **Test connection** button to validate the URL and credentials.

## Files

| File | Description |
| --- | --- |
| `App.js` | Screens, translation flow, result card, settings modal. |
| `src/api.js` | Fetch wrapper, UTF-8 Basic auth (no native Base64 dependency), errors. |
| `src/config.js` | LAN-aware default URL, languages and examples. |
| `src/storage.js` | AsyncStorage persistence. |
| `src/theme.js` | Shared design tokens. |
| `app.json` | Expo configuration (dark theme, bundle/package identifiers). |
