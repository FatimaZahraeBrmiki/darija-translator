# Darija Translator — PHP web client

A small server-rendered PHP client that calls the secured Darija Translator REST API with cURL. The browser never
sees the Basic credentials: the PHP process authenticates to the service.

## Requirements

- PHP 8.0 or newer with the `curl` and `json` extensions (both are enabled by default in most distributions).
- The Java backend running on `http://localhost:8080` (see the root README).

Check the installation:

```bash
php -v
php -m | grep -i curl
```

## Run

```bash
# From the repository root
php -S localhost:8000 -t clients/php
```

Then open <http://localhost:8000>.

## Configuration

The defaults are in `config.php` and can be overridden with environment variables:

```bash
DARIJA_BASE_URL=http://localhost:8080 \
DARIJA_USERNAME=darija \
DARIJA_PASSWORD=darija123 \
DARIJA_TIMEOUT=45 \
php -S localhost:8000 -t clients/php
```

## What it demonstrates

- `DarijaClient` with `curl_init`, timeout handling, JSON decoding and structured error handling.
- Basic authentication using an `Authorization` header (`base64_encode(user:password)`).
- Public `/health` check plus the secured `/api/translator/info` and `/api/translator/translate` calls.
- Server-side secret handling: credentials stay in PHP, not in the rendered HTML.
- Output escaping (`htmlspecialchars`), RTL result display, clipboard copy and speech synthesis in the browser.

## Files

| File | Description |
| --- | --- |
| `index.php` | Page, form handling and result rendering. |
| `lib/DarijaClient.php` | cURL client and `DarijaApiException`. |
| `config.php` | Environment-based configuration with demo defaults. |
