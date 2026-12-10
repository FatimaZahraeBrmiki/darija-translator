# Darija Translator — Java backend

Embedded Tomcat 10.1 + Jersey 3.1 + Jakarta Authentication (JASPIC) service translating text into Moroccan Darija
with an LLM.

## Build and run

```bash
mvn package
java -jar target/darija-translator-service-1.0.0-all.jar
```

Requirements: JDK 17+ (the project compiles with `--release 17`; JDK 25 is used for development). Maven 3.9+.

Options:

```bash
java -jar target/darija-translator-service-1.0.0-all.jar --port 9090
java -jar target/darija-translator-service-1.0.0-all.jar --help
```

The shaded JAR has the `-all` classifier. The plain `darija-translator-service.jar` is the thin JAR without
dependencies.

## What gets started

- Embedded **Tomcat 10.1** on `0.0.0.0:8080` (configurable).
- A programmatic **security constraint** on `/api/*` requiring the `user` role.
- A **JASPIC `ServerAuthModule`** registered with Tomcat's `AuthConfigFactory` after startup.
- **Jersey** at `/api/*` with the `TranslatorResource`.
- Public servlets: `/` (demo page), `/index.html`, `/health`.
- CORS filters, request IDs/logging and a per-user fixed-window rate limiter.
- Graceful shutdown via a JVM hook; the temporary Tomcat base directory is deleted.

## Provider configuration

The default is the offline phrasebook when no key is present. All providers are selected by environment variables or
system properties; a `.env` file at the repository root or `backend/.env` is also supported. Local inference servers
(Ollama, LM Studio, llama.cpp) are intentionally not supported: small local models produced literal, low-quality Darija
and the project cannot assume the hardware for a larger one.

```bash
# Gemini
GEMINI_API_KEY=... TRANSLATOR_PROVIDER=gemini \
  java -jar target/darija-translator-service-1.0.0-all.jar

# Hosted OpenAI-compatible API (Groq, OpenRouter, Together, ...)
TRANSLATOR_PROVIDER=openai \
OPENAI_BASE_URL=https://api.groq.com/openai/v1 \
OPENAI_API_KEY=... \
OPENAI_MODEL=llama-3.3-70b-versatile \
  java -jar target/darija-translator-service-1.0.0-all.jar

# Offline phrasebook: deterministic demo/resilience path, clearly marked as not LLM quality
TRANSLATOR_PROVIDER=offline \
  java -jar target/darija-translator-service-1.0.0-all.jar
```

See the root [README](../README.md#all-options) for the complete variable table.

## Security flow

1. `DarijaServer.configureSecurity` adds a `SecurityConstraint` for `/api/*` with `auth-constraint` role `user`,
   sets a BASIC `LoginConfig`, and installs a `BasicAuthenticator` valve.
2. After Tomcat starts, the server registers `BasicJaspicAuthModule` with
   `AuthConfigFactory.getFactory().registerServerAuthModule(module, servletContext)`.
3. On a constrained request, `AuthenticatorBase` detects JASPIC, calls `validateRequest`, and the module:
   - answers CORS preflight (`OPTIONS`) without authentication;
   - accepts public non-mandatory requests;
   - parses and validates `Authorization: Basic ...` in constant time;
   - invokes `CallerPrincipalCallback` and `GroupPrincipalCallback` to create the Tomcat `GenericPrincipal`;
   - sets `authType=BASIC` and `registerSession=false`;
   - otherwise writes a CORS-enabled `401` with `WWW-Authenticate`.
4. Jersey then enforces the per-user rate limit and handles translation.

The credential store is in memory, configured with `DARIJA_USERS=user:password:role1+role2,...`. This is intentionally
simple for the assignment. Use HTTPS and a real identity provider in production.

## API

See [docs/api.md](../docs/api.md) and [docs/openapi.yaml](../docs/openapi.yaml).

## Tests

```bash
mvn test
```

81 tests: the prompt contract, Gemini and OpenAI-compatible providers against an in-process mock HTTP server
(payload, retries, truncation, safety, echoed output), the phrasebook, orchestrator, cache, auth parser/store and the
131-item evaluation dataset, plus a full integration test that boots Tomcat on an ephemeral port and exercises
authentication, CORS, validation, cache hits, offline notices, JSON errors and security headers.

Run a packaged server and the external smoke test:

```bash
bash ../scripts/smoke-test.sh
```

## Package layout

| Package | Contents |
| --- | --- |
| `ma.darija.translator` | `DarijaServer`, `AppServices`. |
| `config` | `AppConfig`, `Env` (.env loader). |
| `api` | `TranslatorResource`, `TranslatorApplication`, servlets, DTOs. |
| `api.filter` | CORS, request logging/IDs, rate limiting. |
| `api.error` | Exception mappers and `ApiException`. |
| `security` | JASPIC module, `CredentialStore`, `AuthUser`, `BasicAuthParser`. |
| `service` | `TranslationService` implementations, prompt, cache, orchestrator. |
| `http` | `CorsPolicy`, `RateLimiter`. |

## Notes

- Arabic output is UTF-8 everywhere; the JDBC-free design has no encoding pitfalls.
- The LLM prompt wraps user text in `<source_text>` tags and explicitly treats it as data to reduce prompt
  injection.
- Provider calls use the JDK `HttpClient`, retry up to `DARIJA_LLM_MAX_ATTEMPTS` on 429/5xx honouring `Retry-After`,
  and propagate a sanitized error.
- Gemini uses `darija-prompt-v3`, a system instruction, temperature 0.3, top-p 0.95, a 1024-token thinking budget and
  up to 4096 output tokens; output is rejected if truncated, blocked, Latin-only or an echo of the source.
- Responses are cached by `(promptVersion, provider, model, sourceLanguage, text)`; only validated LLM output is cached
  and `cached: true` is visible to clients.
- `DARIJA_FALLBACK_TO_OFFLINE=true` (default) keeps the demo usable if an API quota is exhausted, but the response is
  marked `fallback: true` with a `notice`. Set it to `false` to return `502` instead.
