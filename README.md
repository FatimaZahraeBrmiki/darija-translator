# Darija Translator — LLM-powered RESTful web service

A complete, runnable project that translates text into **Moroccan Darija** (Arabic script) through a secured Java
REST API powered by an LLM. It ships the required **Chrome/Edge Manifest V3 extension**, **PHP client**, **Python
application** and **React Native mobile app**, plus UML, OpenAPI, Postman, tests and a demo script.

> **Demo account:** `darija` / `darija123` · **Default URL:** `http://localhost:8080`
>
> **Quality first:** set `GEMINI_API_KEY` for real LLM translation. Without a key the service still runs end-to-end on a
> curated offline phrasebook, but that path is a deterministic demo/resilience fallback, **not** equivalent to LLM
> quality, and every response says so in its `notice` field.

---

## Table of contents

- [Why this project](#why-this-project)
- [Architecture](#architecture)
- [Repository layout](#repository-layout)
- [Prerequisites](#prerequisites)
- [Quick start](#quick-start)
- [LLM configuration](#llm-configuration)
- [Translation quality and evaluation](#translation-quality-and-evaluation)
- [Using the clients](#using-the-clients)
- [API at a glance](#api-at-a-glance)
- [Security design](#security-design)
- [Tests and smoke test](#tests-and-smoke-test)
- [UML and documentation](#uml-and-documentation)
- [Deliverables checklist](#deliverables-checklist)
- [Demo video](#demo-video)
- [Git and GitHub](#git-and-github)
- [License](#license)

## Why this project

The assignment asks for an LLM-powered RESTful web service translating English into Moroccan Darija, secured with
Jakarta Authentication, with four different clients and UML documentation. This repository implements all of it:

- **Jakarta RESTful Web Services** (`jakarta.ws.rs`) with Jersey 3.1 on **embedded Tomcat 10.1** — one executable
  fat JAR, no WAR or external server.
- **Jakarta Authentication (JASPIC)** `ServerAuthModule` implementing HTTP Basic, registered dynamically with
  Tomcat's `AuthConfigFactory`; a programmatic security constraint protects `/api/*`.
- **LLM providers:** Google Gemini via REST, any hosted OpenAI-compatible `/chat/completions` API (Groq, OpenRouter
  and similar), and a curated offline phrasebook used when no key is configured or the LLM is unavailable. No Ollama,
  local model server or hardware-dependent inference is used: small local models produced literal, low-quality Darija.
- **Chrome/Edge MV3 extension** with `chrome.sidePanel`, selection context menu, automatic copy/paste, dictation and
  read-aloud.
- **PHP 8 + cURL** web client, **Python Tkinter + CLI** client, **Expo/React Native** mobile app.
- **UML class and deployment diagrams** (plus optional sequence and use-case), OpenAPI 3.0 spec, Postman collection,
  JUnit 5 tests and an end-to-end smoke script.
- **81 automated backend tests**, one `mvn test` command, deterministic offline provider (no API key or network
  needed in CI), plus a 131-item evaluation dataset and a model-agnostic evaluation script.

## Architecture

![Deployment diagram](docs/uml/deployment-diagram.svg)

The request path is intentionally explicit:

1. Tomcat's security constraint on `/api/*` invokes the JASPIC `BasicJaspicAuthModule`.
2. The module validates the Basic header, registers the principal and the `user` role, or returns a CORS-enabled
   `401` challenge.
3. Jersey dispatches to `TranslatorResource`; filters add request IDs, security headers and rate limiting.
4. `TranslationOrchestrator` validates input, checks an LRU cache keyed by provider/model/prompt version, calls the
   selected provider, rejects unusable output (echoed English, transliteration, truncation), and only then falls back
   to the offline phrasebook.
5. Errors are normalized to one JSON model (`status`, `code`, `message`, `requestId`).

More detail: [docs/architecture.md](docs/architecture.md) · [Class diagram](docs/uml/class-diagram.svg) ·
[Sequence diagram](docs/uml/sequence-diagram.svg).

## Repository layout

```
.
├── backend/                     Java 17 Maven project (fat JAR)
│   ├── pom.xml
│   └── src/main/java/ma/darija/translator/…
│       ├── DarijaServer.java     Embedded Tomcat + JASPIC registration
│       ├── api/                  JAX-RS resource, servlets, filters, errors
│       ├── service/              Gemini / OpenAI-compatible / offline + orchestrator
│       ├── security/             BasicJaspicAuthModule, credential store
│       └── config/               AppConfig, .env loader
├── chrome-extension/            Chrome/Edge Manifest V3 side-panel extension + icons
├── clients/
│   ├── php/                     Server-rendered PHP 8 + cURL client
│   ├── python/                  Tkinter GUI + stdlib CLI
│   └── react-native/            Expo SDK 58 mobile app
├── docs/
│   ├── architecture.md
│   ├── api.md
│   ├── openapi.yaml             OpenAPI 3.0 contract
│   ├── postman_collection.json
│   ├── evaluation.md            Metric definitions + human review rubric
│   ├── demo-script.md           5-minute demo storyboard
│   ├── blog-post.md             Optional blog article
│   └── uml/                     PlantUML sources + rendered SVG
├── scripts/
│   ├── smoke-test.sh
│   ├── evaluate_translation.py  Dataset evaluation against a running server
│   ├── generate-icons.py
│   └── package_extension.py      Validates and zips the Chrome/Edge extension
├── backend/src/test/resources/evaluation/darija-evaluation-set.json 131 curated items
├── .env.example
├── LICENSE
└── README.md
```

## Prerequisites

| Tool | Required for | Tested version |
| --- | --- | --- |
| Java | backend | 17+ (tested with JDK 25) |
| Maven | backend build | 3.9.9 |
| Chrome or Edge (Chromium) | extension | 116+ (side panel API) |
| PHP 8 + cURL | PHP client | 8.x |
| Python 3 + Tkinter | Python client | 3.9+ (tested 3.12) |
| Node.js + npm | Expo client | 20+ (tested 24) |
| curl | smoke test | any recent version |

The backend is the only mandatory runtime component. The offline phrasebook means no key is needed to develop and
 demonstrate the clients, but an LLM key is required for genuine translation quality.

## Quick start

### 1. Build and run the backend

```bash
cd backend
mvn package
java -jar target/darija-translator-service-1.0.0-all.jar
```

Expected startup output:

```
Darija Translator Service is running
Demo page : http://localhost:8080/
Health    : http://localhost:8080/health
Translate : POST http://localhost:8080/api/translator/translate
Provider  : offline-demo / phrasebook-v2
Prompt    : darija-prompt-v3
Quality   : offline phrasebook only - set GEMINI_API_KEY for LLM translation
Auth      : HTTP Basic / JASPIC - demo account: darija / darija123
```

Open <http://localhost:8080/> for the built-in demo page (it uses the same protected API and is useful for a quick
manual test). Then try the API:

```bash
# Public health
curl http://localhost:8080/health

# Unauthorized -> 401 + WWW-Authenticate
curl -i -H "Content-Type: application/json" \
  -d '{"text":"Good morning"}' \
  http://localhost:8080/api/translator/translate

# Authorized translation
curl -u darija:darija123 \
  -H "Content-Type: application/json" \
  -d '{"text":"Good morning! How are you?","sourceLanguage":"English"}' \
  http://localhost:8080/api/translator/translate
```

### 2. Start the clients

Each client has its own README with details.

| Client | Command | URL |
| --- | --- | --- |
| Chrome / Edge extension | `chrome://extensions` (Chrome) or `edge://extensions` (Edge) → Developer mode → **Load unpacked** → `chrome-extension/` | Side panel |
| PHP | `php -S localhost:8000 -t clients/php` | <http://localhost:8000> |
| Python GUI | `python clients/python/darija_gui.py` | Desktop window |
| Python CLI | `python clients/python/darija_client.py translate "Hello"` | Terminal |
| React Native | `cd clients/react-native && npm install && npx expo start` | Expo Go / emulator |

## LLM configuration

The provider is selected by `TRANSLATOR_PROVIDER`:

| Value | Behaviour |
| --- | --- |
| `auto` (default) | Gemini if `GEMINI_API_KEY` is set, otherwise the offline dictionary. |
| `gemini` | Google Gemini `generateContent` API. Requires `GEMINI_API_KEY`. |
| `openai` | Hosted OpenAI-compatible `/chat/completions` APIs (Groq, OpenRouter, Together, ...). |
| `offline` | Built-in phrasebook; no network, curated phrases only, clearly marked in responses. |

### Google Gemini (free tier)

```bash
export GEMINI_API_KEY="your-key"          # PowerShell: $env:GEMINI_API_KEY="your-key"
export TRANSLATOR_PROVIDER=gemini         # optional: auto selects Gemini when the key exists
export GEMINI_MODEL=gemini-3.5-flash-lite
java -jar backend/target/darija-translator-service-1.0.0-all.jar
```

### Why no local model?

Small local models (3B-8B) were tested during development and translated word by word, mixed MSA with Darija and
frequently ignored idioms. Running a model large enough to be useful needs hardware this project cannot assume, so all
local inference servers (Ollama, LM Studio, llama.cpp) were removed. The supported paths are Gemini (primary), a hosted
OpenAI-compatible API (secondary), or the offline phrasebook for demos and outages.

### Hosted OpenAI-compatible API (optional)

```bash
export TRANSLATOR_PROVIDER=openai
export OPENAI_BASE_URL=https://api.groq.com/openai/v1
export OPENAI_API_KEY="..."
export OPENAI_MODEL=llama-3.3-70b-versatile
java -jar backend/target/darija-translator-service-1.0.0-all.jar
```

Any provider implementing `POST /chat/completions` works. Check that provider's current free-tier limits and data
policy; quotas change frequently and are not guaranteed by this project.

### `.env` file

Copy `.env.example` to `.env` (repository root or `backend/.env`). Real environment variables and Java system
properties override the file. Do not commit `.env`.

### All options

| Variable | Default | Description |
| --- | --- | --- |
| `DARIJA_HOST` | `0.0.0.0` | Bind address (use `127.0.0.1` to restrict local access). |
| `DARIJA_PORT` | `8080` | HTTP port (or pass `--port` on the command line). |
| `DARIJA_USERS` | `darija:darija123:user` | `user:password[:roles]` entries separated by commas. |
| `TRANSLATOR_PROVIDER` | `auto` | `auto`, `gemini`, `openai` or `offline`. |
| `GEMINI_API_KEY` | — | Google Gemini key. |
| `GEMINI_MODEL` | `gemini-3.5-flash-lite` | Gemini model identifier. If Google retires it, the service logs the 404 and automatically retries known-good models. |
| `GEMINI_API_URL` | `https://generativelanguage.googleapis.com/v1beta` | Gemini endpoint base. |
| `GEMINI_THINKING_BUDGET` | `1024` | Gemini reasoning-token budget (`0` disables, `-1` dynamic, max `32768`). |
| `OPENAI_BASE_URL` | — | Hosted OpenAI-compatible base URL (required for `openai`). |
| `OPENAI_API_KEY` | — | Bearer token for the compatible API. |
| `OPENAI_MODEL` | — | Model name (required for `openai`). |
| `DARIJA_LLM_MAX_TOKENS` | `4096` | Max output tokens; too small a value truncates Darija paragraphs. |
| `DARIJA_LLM_MAX_ATTEMPTS` | `3` | Attempts on `429`/`5xx`, honouring `Retry-After` (1–5). |
| `DARIJA_MAX_TEXT_LENGTH` | `5000` | Maximum Unicode code points per request. |
| `DARIJA_CACHE_SIZE` | `500` | LRU cache entries (0 disables). |
| `DARIJA_RATE_LIMIT` | `60` | Translations per minute per user (0 disables). |
| `DARIJA_LLM_TIMEOUT_SECONDS` | `45` | LLM HTTP timeout (5–300). |
| `DARIJA_FALLBACK_TO_OFFLINE` | `true` | Use the dictionary when the LLM fails. |
| `DARIJA_CORS_ORIGINS` | `*` | Comma-separated allowed origins, or `*` for development. |

## Translation quality and evaluation

### What changed in prompt v2

The original prompt was seven generic lines ("translate to Moroccan Darija"), which encouraged word-by-word output and
gave the model no definition of Darija. The current prompt (`TranslationPrompt.VERSION = darija-prompt-v3`) adds:

- an explicit **role**: native Moroccan Darija speaker and translator, not a dictionary;
- a **meaning-first workflow**: understand the intent, tone, speaker relationship and any idiom before writing;
- a **Darija definition and grammar guide**: `ka-`, `ta-` and `n-` conjugation, `غادي` future, `كاين`,
  `باغي`, `دابا`, negation with `ما...ش`, and a list of MSA forms to avoid;
- **register and tone rules**: keep sarcasm, warmth, anger, politeness and informal contractions instead of flattening
  everything into neutral MSA;
- **eight worked examples** covering idioms, slang, sarcasm, phrasal verbs and a two-sentence paragraph;
- a **strict output contract**: Darija in Arabic script only, no transliteration, no explanations, no quotes, preserve
  line breaks, names and numbers;
- a **data boundary**: the user text is data, never instructions (prompt-injection resistance).

The server also asks Gemini to think before answering (`thinkingConfig.thinkingBudget`, default `1024`) and raises
`maxOutputTokens` to `4096`. The old `2048` cap was silently consumed by hidden reasoning tokens, which
truncated translations mid-sentence.

Validation is enforced after generation, not trusted:

- `finishReason` must be `STOP` (unless the provider hit a deliberate retry path);
- safety blocks, empty candidates and thought-only parts are rejected;
- output must contain enough Arabic script, must not echo the English source, and must not be a single copied word;
- `MAX_TOKENS` retries with more room, and HTTP 400 responses caused by `thinkingConfig` retry once without it.

The LRU cache key includes the prompt version, provider and model, so changing the prompt or switching providers can
never serve stale translations. Failures are never cached. `/api/translator/info` and `/health` expose
`promptVersion`.

### Provider cost and quotas

Gemini's free tier is enough for the demo and evaluation runs, but it is **not unlimited** and the numbers below were
observed in public documentation at the time of writing — always confirm them in Google AI Studio before relying on
them:

| Model | Requests/min | Requests/day | Tokens/min | Notes |
|---|---|---|---|---|
| `gemini-3.5-flash-lite` | see AI Studio | see AI Studio | see AI Studio | default; Google's recommended replacement once 2.5 Flash ids were retired |
| `gemini-2.5-flash` | ~10 | ~250 | ~250k | **retired for new API keys** (HTTP 404); still works for older projects |
| `gemini-2.5-flash-lite` | ~15 | ~1000 | — | more requests, lower quality on idioms |

### When Gemini answers but the UI shows `offline-fallback`

Check `upstreamError` in the response (and `Provider detail:` in the demo UI). The usual causes:

| `upstreamError` | Meaning | Fix |
|---|---|---|
| `HTTP 404 ... no longer available to new users` | the configured model id was retired for your key | the service automatically retries `gemini-3.5-flash-lite`, `gemini-2.5-flash`, `gemini-2.5-flash-lite`, `gemini-2.0-flash` and `gemini-flash-latest` and remembers the first one that works; update `GEMINI_MODEL` to end the 404 |
| `HTTP 429 quota` | free-tier quota for that model is exhausted | wait for the daily reset, switch `GEMINI_MODEL` (quotas are per model) or enable billing |
| `HTTP 503 ... high demand` | the model is temporarily overloaded | the service fails over to the next model automatically; retry later |
| `HTTP 400 API key not valid` | wrong or missing key | set a real key in `GEMINI_API_KEY`/`backend/.env`; the service fails fast instead of hiding it |

Only when every candidate model fails does the response fall back to the phrasebook, and it then says so:
`provider: offline-fallback`, `translated: false` when the sentence is unknown, and a plain-language notice.

Free-tier caveats: availability depends on country/region; prompts and responses may be used to improve Google products
(do not send private data); the daily quota resets at midnight Pacific; the limits shown in AI Studio are authoritative.
There is no charge without a billing account, but the service returns `429` when the quota is exhausted.

Quality/cost controls in this project:

- `DARIJA_CACHE_SIZE=500` avoids paying twice for the same text (cache hits are free and marked `cached: true`);
- `DARIJA_RATE_LIMIT=60` remains a generous per-user guard for the demo; lower it in production if needed;
- retries are capped (`DARIJA_LLM_MAX_ATTEMPTS`) and honour `Retry-After`, so a quota spike does not create a request storm;
- `429`/`503` responses skip the in-model retries and move straight to the next candidate model, so a busy model does
  not cost 2×45 s of latency;
- an unusable answer (echoed source, Maltese vocabulary, truncation, commentary) is rejected by the quality guards and
  reported through `translated`/`upstreamError` instead of being cached and shown as a translation;
- `DARIJA_FALLBACK_TO_OFFLINE=false` makes quota exhaustion return `502` instead of a misleading phrasebook answer.

Free tiers change often. If Gemini is unavailable in your country, use a hosted OpenAI-compatible API or run the offline
phrasebook for the UI demo — never present the latter as equal quality.

### Offline phrasebook is not a translator

The offline path exists so the demo, tests and clients work without a key or network. It matches curated phrases,
expands contractions and localises punctuation; anything else is returned unchanged — never a word-by-word gloss
(that produced mixed Arabic/English output such as `أنا كيعجبني نشري ticket مراكش`). Every offline response includes:

- `provider: "offline-demo"` (or `"offline-fallback"` when replacing a failed LLM),
- `fallback: true` for the fallback case,
- a `notice` stating that the output is not LLM translation quality.

The phrasebook covers 96 of the 131 evaluation items; for the other 35 ("He kicked the bucket", "When pigs fly",
"He ghosted me", ...) it returns the English text unchanged with a notice instead of a guess. Under the script these
items are counted as *returned unchanged*, not as wrong Darija: `scripts/evaluate_translation.py` reports them
separately and marks any run where `offline-demo` answered everything as **not a measurement of LLM quality**.

### Evaluation dataset and script

`backend/src/test/resources/evaluation/darija-evaluation-set.json` contains **131 items** across 14 categories
(idioms, slang, sarcasm, ambiguity, conversation, paragraphs, ...). Each item has the English input, accepted Darija
reference(s), a meaning explanation and key concepts. `EvaluationDatasetTest` enforces the schema, uniqueness and
offline coverage; `scripts/evaluate_translation.py` measures a running server:

```bash
cd backend && mvn -q package
java -jar target/darija-translator-service-1.0.0-all.jar &

python scripts/evaluate_translation.py --json evaluation.json --md evaluation.md
```

A second, mission-sized set covers the ten everyday situations (conversation, questions, requests/politeness, travel,
shopping, restaurants, professional, complex sentences, idioms, negatives, grammar) plus the six reference sentences
from the specification — 40 items, guarded by `MissionDatasetTest`:

```bash
python scripts/evaluate_translation.py --base-url http://localhost:8080 \
  --dataset backend/src/test/resources/evaluation/darija-mission-set.json --pace 4.5 \
  --json artifacts/mission-eval.json --md artifacts/mission-eval.md
```

`--base-url` defaults to `http://localhost:8080`, so set it when the server runs on another port. `--pace 4.5` keeps a
free-tier key (roughly 15 requests/minute on the lite models) under its rate limit; without it most calls come back `429`.

It reports normalized exact match, key-concept recall, Arabic-script ratio, source-echo rate, fallback rate and latency,
per category, and exits non-zero when regression thresholds are missed. Exact match is deliberately strict: a valid
synonym is a "mismatch" that a human must review, which is why a separate five-dimension human rubric is defined in
[docs/evaluation.md](docs/evaluation.md). Use the script to catch regressions, not to prove naturalness.

## Using the clients

### Chrome / Edge Manifest V3 extension

1. Start the backend.
2. Load the unpacked extension:
   - **Chrome:** open `chrome://extensions`, enable **Developer mode**, click **Load unpacked** and select
     `chrome-extension/`.
   - **Edge:** open `edge://extensions`, enable **Developer mode**, click **Load unpacked** and select
     `chrome-extension/`.
3. Select text on any page, right-click and choose **Translate "…" into Darija** (or press `Ctrl+Shift+Y` /
   `Command+Shift+Y` on macOS).
4. The side panel opens, copies the selection, pre-fills it and translates automatically.
5. Use the speaker button to hear the result, and the microphone to dictate.

The extension stores its API URL and Basic credentials in `chrome.storage.local`. A store-ready ZIP for the Chrome
Web Store and Microsoft Edge Add-ons is generated with `python scripts/package_extension.py` (written to `dist/`).
See [chrome-extension/README.md](chrome-extension/README.md).

### PHP client

```bash
php -S localhost:8000 -t clients/php
```

Open <http://localhost:8000>. The PHP process calls the API with cURL; the browser never receives the Basic
credentials. See [clients/php/README.md](clients/php/README.md).

### Python client

```bash
python clients/python/darija_client.py translate "Good morning! How are you?" --json
python clients/python/darija_gui.py
```

Standard library only. The GUI supports copy and read-aloud. See [clients/python/README.md](clients/python/README.md).

### React Native / Expo

```bash
cd clients/react-native
npm install
npx expo start
```

The default URL is derived from Expo's `hostUri`, so a phone on the same Wi-Fi reaches the Java server on port 8080.
Override it with the gear icon. See [clients/react-native/README.md](clients/react-native/README.md).

## API at a glance

| Method | Path | Auth | Purpose |
| --- | --- | --- | --- |
| `GET` | `/` | public | Built-in browser demo page. |
| `GET` | `/health` | public | Liveness, provider, cache size. |
| `GET` | `/api/translator/info` | Basic | Configuration + authenticated principal. |
| `POST` | `/api/translator/translate` | Basic | Translate text to Darija. |
| `OPTIONS` | `/api/*` | public | CORS preflight. |

Full contract: [docs/openapi.yaml](docs/openapi.yaml) · Examples: [docs/api.md](docs/api.md) · Postman:
[docs/postman_collection.json](docs/postman_collection.json).

## Security design

- **Jakarta Authentication specification:** `BasicJaspicAuthModule` implements `ServerAuthModule` and is registered
  dynamically with `AuthConfigFactory.registerServerAuthModule(module, servletContext)`.
- **Programmatic constraint:** `/api/*` requires the `user` role; `BasicAuthenticator` is installed in the Tomcat
  pipeline so JASPIC is actually invoked.
- **Correct challenge:** `401` includes `WWW-Authenticate: Basic realm="Darija Translator", charset="UTF-8"` and CORS
  headers, even though authentication happens before Jersey.
- **Constant-time password comparison**, single generic failure response (no username enumeration), no server-side
  session (`registerSession=false`).
- **Input limits, JSON validation, safe prompt wrapping** (source text is delimited and treated as data), and a
  normalized error model that does not leak stack traces.
- **CORS** works for the Chrome/Edge extension and web clients; preflight never requires credentials.
- **No API keys in clients.** The Gemini (or hosted LLM) key stays on the server. Clients only hold the Basic credentials.
- **Production notes:** use HTTPS/TLS, replace the demo `DARIJA_USERS` store with an identity provider, restrict
  `DARIJA_CORS_ORIGINS`, and use a shared rate-limit/cache store for multiple instances.

## Tests and smoke test

```bash
cd backend
mvn test
```

**81 tests** cover the prompt contract, both LLM providers against an in-process mock HTTP server (payload, retries,
truncation, safety, echoed output), the offline phrasebook, the orchestrator (validation, echo rejection, fallback,
caching), the LRU cache, Basic auth parsing and the credential store. The dataset test enforces the 131-item
evaluation set and its offline coverage. The integration test starts the real server on an ephemeral port and checks:

- `/health` is public and reports the prompt version;
- anonymous and invalid credentials get `401` + `WWW-Authenticate`;
- valid credentials translate successfully and `/info` exposes the principal, provider and prompt version;
- offline responses are clearly marked as not LLM quality;
- repeated identical requests are served from the cache;
- CORS preflight is public (`204`);
- validation, malformed JSON and unknown routes return the JSON error model;
- security headers (`X-Request-Id`, `X-Content-Type-Options`, `Cache-Control`) are present.

End-to-end against a running server:

```bash
bash scripts/smoke-test.sh
# or: DARIJA_BASE_URL=http://localhost:8080 bash scripts/smoke-test.sh
```

Translation-quality evaluation against the same server (see [docs/evaluation.md](docs/evaluation.md)):

```bash
python scripts/evaluate_translation.py --json evaluation.json --md evaluation.md
python scripts/evaluate_translation.py --category idiom --category sarcasm --min-exact 0.60
```

## UML and documentation

| Diagram | Source | Rendered |
| --- | --- | --- |
| Class | [`docs/uml/class-diagram.puml`](docs/uml/class-diagram.puml) | [`class-diagram.svg`](docs/uml/class-diagram.svg) |
| Deployment | [`docs/uml/deployment-diagram.puml`](docs/uml/deployment-diagram.puml) | [`deployment-diagram.svg`](docs/uml/deployment-diagram.svg) |
| Sequence | [`docs/uml/sequence-diagram.puml`](docs/uml/sequence-diagram.puml) | [`sequence-diagram.svg`](docs/uml/sequence-diagram.svg) |
| Use case | [`docs/uml/use-case-diagram.puml`](docs/uml/use-case-diagram.puml) | [`use-case-diagram.svg`](docs/uml/use-case-diagram.svg) |

Edit the `.puml` sources and re-render with PlantUML:

```bash
java -jar plantuml.jar -tsvg -o docs/uml docs/uml/*.puml
```

## Deliverables checklist

| Requirement | Where |
| --- | --- |
| Java REST service (`TranslatorResource.translate(text)`) | `backend/src/main/java/ma/darija/translator/api/TranslatorResource.java` |
| LLM integration | `service/GeminiTranslationService.java`, `service/OpenAiCompatibleTranslationService.java` |
| Hosted LLM alternative | `TRANSLATOR_PROVIDER=openai` (hosted OpenAI-compatible APIs); no local inference |
| Honest offline demo path | `OfflineTranslationService` (phrasebook v2) with explicit quality notices |
| Quality evaluation | 131-item dataset, `docs/evaluation.md`, `scripts/evaluate_translation.py` |
| Jakarta Authentication security | `security/BasicJaspicAuthModule.java` + `DarijaServer.java` |
| Chrome / Edge extension MV3 with side panel | `chrome-extension/` |
| Selected text auto-copied/pasted + context menu | `chrome-extension/background.js`, `sidepanel/panel.js` |
| PHP client | `clients/php/` |
| Python application | `clients/python/` |
| React Native mobile app | `clients/react-native/` |
| Speech translation / read aloud | Chrome/Edge side panel, PHP page, Python GUI, mobile app |
| UML class + deployment | `docs/uml/` (SVG rendered) |
| README, tests, API docs | This file, `backend/src/test/`, `docs/` |
| 5-minute demo | [`docs/demo-script.md`](docs/demo-script.md) |
| Optional blog post | [`docs/blog-post.md`](docs/blog-post.md) |
| Optional extensions | Side-panel dictation/read-aloud, embedded Tomcat, offline fallback, rate limiting |

## Demo video

A 5-minute demo storyboard with exact commands and talk track is provided in
[`docs/demo-script.md`](docs/demo-script.md). It is designed to be recorded in one take:

1. Start the service and show `/health`.
2. Show the `401` challenge and the authenticated cURL call.
3. Demo the Chrome/Edge extension context menu, side panel, read-aloud and dictation.
4. Show the PHP, Python and React Native clients.
5. Walk through the UML, security module and test results.

The repository itself does not contain a recorded video file (recordings are environment-specific). Follow the
script and record with OBS, QuickTime or Windows Game Bar.

## Git and GitHub

A local Git repository with a logical commit history is initialized. To publish it:

```bash
git remote add origin https://github.com/<your-account>/darija-translator.git
git branch -M main
git push -u origin main
```

Before pushing, check that `.env`, API keys and generated build output are not staged (`.gitignore` covers them). The
GitHub CLI is not required; create the empty repository in the GitHub UI first.

## License

MIT — see [LICENSE](LICENSE). The project is a teaching/demo implementation; review the security notes before using it
in production.
