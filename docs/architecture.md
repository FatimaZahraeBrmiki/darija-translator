# Architecture

## Goals

The project delivers an LLM-powered RESTful web service that translates text into Moroccan Darija, a secured API,
and four clients (Chrome/Edge MV3 extension, PHP web app, Python desktop/CLI, React Native mobile app). The
backend must
demonstrate Jakarta RESTful Web Services and the Jakarta Authentication specification without requiring a WAR
deployment or an external application server.

## High-level view

```
 Chrome/Edge MV3 side panel ???
 PHP web client ????????????????????? HTTP(S) + HTTP Basic ????? Embedded Tomcat 10.1
 Python Tkinter/CLI ?????????                              ???? JASPIC BasicJaspicAuthModule
 React Native (Expo) ????????                              ???? SecurityConstraint on /api/*
                                                       ???? Jersey 3.1 (JAX-RS)
                                                       ??    ???? TranslationOrchestrator
                                                       ??         ???? TranslationCache (LRU)
                                                       ??         ???? TranslationService
                                                       ??              ???? Gemini (primary)
                                                       ??              ???? OpenAI-compatible hosted API
                                                       ??              ???? Offline phrasebook (demo/fallback)
                                                       ???? Servlets: demo page / and /health
```

See the rendered UML:

- [Deployment diagram](uml/deployment-diagram.svg)
- [Class diagram](uml/class-diagram.svg)
- [Sequence diagram](uml/sequence-diagram.svg)
- [Use case diagram](uml/use-case-diagram.svg)

## Backend packages

| Package | Responsibility |
| --- | --- |
| `ma.darija.translator` | `DarijaServer` (embedded Tomcat lifecycle) and `AppServices` (composition root). |
| `config` | `AppConfig` record, `.env`/environment/system-property loader, validation. |
| `api` | JAX-RS resource, application configuration, servlets, DTO records. |
| `api.filter` | CORS, request ID/logging, rate limiting. |
| `api.error` | Exception mappers producing a single JSON error model. |
| `security` | JASPIC `ServerAuthModule`, Basic header parser, in-memory credential store. |
| `service` | Provider abstraction, Gemini/OpenAI/offline implementations, prompt, cache, orchestrator. |
| `http` | Shared CORS policy and fixed-window rate limiter. |

## Request lifecycle

1. **Tomcat** receives the request. A `SecurityConstraint` on `/api/*` requires the `user` role.
2. A `BasicAuthenticator` valve is installed explicitly (programmatic `LoginConfig` alone is not enough in embedded
   Tomcat). `AuthenticatorBase` detects the JASPIC provider registered at startup.
3. **`BasicJaspicAuthModule.validateRequest`** parses `Authorization: Basic ...`, compares credentials in constant
   time, and calls the container `CallbackHandler` with `CallerPrincipalCallback` and `GroupPrincipalCallback`
   (`user` role). Missing/invalid credentials trigger a `401` with `WWW-Authenticate` and CORS headers.
4. On success, **Jersey** routes to `TranslatorResource`. `RequestLoggingFilter` adds `X-Request-Id`, security
   headers and logs the request; `RateLimitFilter` enforces the per-user quota.
5. **`TranslationOrchestrator`** validates the text, checks the LRU cache, calls the configured provider, and falls
   back to the offline phrasebook when the LLM fails (if enabled).
6. Exception mappers transform errors into `ErrorResponse` JSON. CORS headers are also added by the response filter.

## Authentication design

The project intentionally uses the **Jakarta Authentication API** (`jakarta.security.auth.message`) rather than
Spring Security or a Servlet container's built-in Basic authenticator alone:

- `BasicJaspicAuthModule implements ServerAuthModule`.
- On startup, `DarijaServer` registers it with `AuthConfigFactory.registerServerAuthModule(module, servletContext)`.
  Tomcat's patched factory is bundled in `tomcat-embed-core`, so no `jaspic-providers.xml` is needed.
- `DarijaServer` sets a programmatic `SecurityConstraint` (`/api/*`, role `user`), a `LoginConfig("BASIC", ...)`, and
  installs `BasicAuthenticator` in the context pipeline.
- The module leaves `OPTIONS` unauthenticated and checks the `jakarta.security.auth.message.MessagePolicy.isMandatory`
  message-info flag, so public assets/health requests pass through.
- Credentials are stored in memory from `DARIJA_USERS`. The demo store is deliberately simple; production deployments
  should use a real identity provider or hashed credential database behind TLS.

The `401` challenge is emitted by the module before Jersey runs, which is why the module itself adds CORS headers.

## Providers

| Provider | When selected | Network |
| --- | --- | --- |
| `gemini` | `TRANSLATOR_PROVIDER=gemini` or `auto` with `GEMINI_API_KEY`. | Google Generative Language API. |
| `openai` | `TRANSLATOR_PROVIDER=openai`. | Any hosted OpenAI-compatible chat completions endpoint. |
| `offline` | `TRANSLATOR_PROVIDER=offline`, or `auto` without a Gemini key. | None. |

Both LLM paths use the JDK `HttpClient` (no SDK dependency), a system prompt that pins Darija/Arabic script and
treats the input as data (prompt-injection mitigation), a short retry for 429/5xx honouring `Retry-After`, and a
configurable timeout. Gemini additionally receives a `systemInstruction`, temperature 0.3, top-p 0.95, a thinking
budget and up to 4096 output tokens.

### Quality pipeline

1. `TranslationPrompt` builds the system/user prompt (`darija-prompt-v3`).
2. The provider call rejects empty candidates, safety blocks and truncated (`MAX_TOKENS`) answers.
3. `TranslationPrompt.qualityProblem()` rejects echoed English, mostly-Latin output, and one-word copies.
4. `TranslationOrchestrator` caches only validated LLM output; the cache key is
   `promptVersion + provider + model + sourceLanguage + text`.
5. On provider failure it either returns the offline phrasebook with `fallback: true` + a notice, or `502` when
   fallback is disabled. A degraded answer is never presented as full LLM quality.

### Offline phrasebook

`OfflineTranslationService` is a curated phrasebook (idioms, slang, everyday sentences) with contraction expansion,
longest-match lookup and punctuation localisation. Input that is not in the phrasebook is returned unchanged (no
word-by-word composition, which produced mixed-script, ungrammatical Darija). Every response says it is not LLM translation via `notice`, and
the provider name is `offline-demo` (or `offline-fallback` when replacing a failed LLM).

Quality is evaluated with a 131-item dataset and `scripts/evaluate_translation.py`; the deterministic metrics are
documented in [evaluation.md](evaluation.md).

## Configuration and secrets

`AppConfig.load()` reads, in order of precedence:

1. Java system properties (e.g. `-Ddarija.port=9090`);
2. environment variables;
3. an optional `.env` file at the repository root or `backend/.env`;
4. built-in defaults.

Provider API keys stay on the server. The Chrome/Edge extension, PHP app, Python clients and mobile app only hold the
Basic credentials for the REST API.

## Reliability and operations

- LRU cache (`DARIJA_CACHE_SIZE`, default 500) avoids duplicate LLM calls.
- In-memory fixed-window rate limiter (`DARIJA_RATE_LIMIT`, default 60/min/user).
- `X-Request-Id` on API responses, structured server logs with user, status and latency.
- Graceful shutdown through a JVM shutdown hook; the temporary Tomcat directory is removed.
- `/health` exposes provider availability, fallback status and cache size without secrets.
- The fat JAR (`darija-translator-service-1.0.0-all.jar`) is self-contained (Java 17+).

## Limitations and extensions

- The demo credential store and in-memory rate limiter are single-node. A production version would use an identity
  provider (OIDC/SAML) and Redis.
- The offline phrasebook is intentionally limited; it exists to keep the demo and tests usable without API keys and is
  always marked as not LLM quality.
- The extension's speech recognition uses `webkitSpeechRecognition` (Chrome-only). Read-aloud uses the browser voice.
- Optional extensions suggested by the assignment (speech translation, embedded container) are covered by the
  side-panel dictation/read-aloud and the embedded Tomcat deployment.
