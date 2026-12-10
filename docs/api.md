# API reference

Base URL for local development: `http://localhost:8080`.

The full machine-readable contract is in [`openapi.yaml`](openapi.yaml). A ready-to-import Postman collection is
available at [`postman_collection.json`](postman_collection.json).

## Authentication

All `/api/**` resources are protected by HTTP Basic authentication implemented with a Jakarta Authentication
(JASPIC) `ServerAuthModule`.

```http
Authorization: Basic ZGFyaWphOmRhcmlqYTEyMw==
```

Default demo account: `darija` / `darija123`. Change it with `DARIJA_USERS`. A failed or missing credential returns:

```http
HTTP/1.1 401 Unauthorized
WWW-Authenticate: Basic realm="Darija Translator", charset="UTF-8"
Content-Type: application/json;charset=UTF-8

{
  "timestamp": "2026-12-01T19:30:00Z",
  "status": 401,
  "error": "Unauthorized",
  "code": "UNAUTHORIZED",
  "message": "Valid HTTP Basic credentials are required."
}
```

`GET /health` is public. `OPTIONS` CORS preflight requests are public and return `204 No Content` with CORS
headers.

> HTTP Basic is only Base64-encoded. Always use HTTPS outside localhost.

## `POST /api/translator/translate`

Translates text into Moroccan Darija (Arabic script). Requires authentication.

### Request body

```json
{
  "text": "Good morning! How are you?",
  "sourceLanguage": "English"
}
```

| Field | Type | Required | Description |
| --- | --- | --- | --- |
| `text` | string | yes | 1–5000 Unicode code points (configurable with `DARIJA_MAX_TEXT_LENGTH`). |
| `sourceLanguage` | string | no | Language name or code, or `auto` (default). |

### Response `200 OK`

```json
{
  "id": "e0e16f4f-65c0-4f19-a02f-6f8a9f1e9d7d",
  "sourceText": "Good morning! How are you?",
  "translation": "صباح الخير! كيداير؟",
  "sourceLanguage": "English",
  "targetLanguage": "ary",
  "targetLanguageName": "Moroccan Darija",
  "provider": "gemini",
  "model": "gemini-3.5-flash-lite",
  "cached": false,
  "fallback": false,
  "latencyMs": 842,
  "timestamp": "2026-12-01T19:30:00Z"
}
```

`notice` is always present when the offline phrasebook is active or when a fallback was used; it states that the output
is **not LLM translation quality**. `cached: true` means the result came from the in-memory LRU cache (the cache key
includes the prompt version, provider and model). `fallback: true` means the LLM failed and the offline phrasebook
answered.

Response headers include `X-Request-Id`, `X-RateLimit-Limit` and `X-RateLimit-Remaining`.

### Errors

| Status | Code | Meaning |
| --- | --- | --- |
| 400 | `EMPTY_TEXT` | `text` is missing or blank. |
| 400 | `TEXT_TOO_LONG` | More than 5000 code points (default). |
| 400 | `INVALID_JSON` | The body is not valid JSON. |
| 400 | `INVALID_SOURCE_LANGUAGE` | The source language contains unsupported characters. |
| 401 | `UNAUTHORIZED` | Missing or invalid Basic credentials. |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Use `Content-Type: application/json`. |
| 429 | `RATE_LIMITED` | More than 60 translations/minute for this user (`Retry-After` header). |
| 502 | `TRANSLATION_FAILED` | The LLM provider failed and fallback is disabled. |
| 500 | `INTERNAL_ERROR` | Unexpected server error (details only in the server log). |

## `GET /api/translator/info`

Requires authentication. Returns the provider configuration and the authenticated principal.

```bash
curl -u darija:darija123 http://localhost:8080/api/translator/info
```

```json
{
  "name": "Darija Translator Service",
  "version": "1.0.0",
  "provider": "gemini",
  "model": "gemini-3.5-flash-lite",
  "promptVersion": "darija-prompt-v3",
  "fallbackAvailable": true,
  "maxTextLength": 5000,
  "rateLimitPerMinute": 60,
  "targetLanguage": "ary",
  "authenticatedAs": "darija",
  "timestamp": "2026-12-01T19:30:00Z"
}
```

## `GET /health`

Public. Useful for monitoring and client status indicators.

```json
{
  "status": "UP",
  "service": "darija-translator-service",
  "version": "1.0.0",
  "timestamp": "2026-12-01T19:30:00Z",
  "authentication": "HTTP Basic (JASPIC)",
  "translation": {
    "provider": "gemini",
    "model": "gemini-3.5-flash-lite",
    "promptVersion": "darija-prompt-v3",
    "available": true,
    "offlineFallback": true
  },
  "cacheEntries": 12
}
```

## cURL examples

```bash
# Health (public)
curl http://localhost:8080/health

# Translation
curl -u darija:darija123 \
  -H "Content-Type: application/json" \
  -d '{"text":"Good morning! How are you?","sourceLanguage":"English"}' \
  http://localhost:8080/api/translator/translate

# French input, auto-detected
curl -u darija:darija123 \
  -H "Content-Type: application/json" \
  -d '{"text":"Je voudrais acheter un billet pour Marrakech.","sourceLanguage":"auto"}' \
  http://localhost:8080/api/translator/translate

# Secured info
curl -u darija:darija123 http://localhost:8080/api/translator/info

# CORS preflight (no credentials)
curl -i -X OPTIONS \
  -H "Origin: chrome-extension://example" \
  -H "Access-Control-Request-Method: POST" \
  -H "Access-Control-Request-Headers: authorization,content-type" \
  http://localhost:8080/api/translator/translate
```

## Rate limiting

A fixed-window limit of **60 translations per minute per authenticated user** (`DARIJA_RATE_LIMIT`). When the limit
is reached, the service returns `429` with a `Retry-After` header. The counter is in memory and resets when the
server restarts; for a multi-node deployment, replace it with a shared store (Redis).

## CORS

Development defaults to `*` (`DARIJA_CORS_ORIGINS`). The JASPIC challenge and the Jersey filters both add CORS
headers, so browser clients can read 401 responses too. Set explicit origins for production:

```bash
DARIJA_CORS_ORIGINS=https://darija.example.com,chrome-extension://<your-extension-id>
```
