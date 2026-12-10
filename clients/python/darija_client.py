#!/usr/bin/env python3
"""CLI client for the Darija Translator REST API.

Standard library only (urllib), so it runs with a stock Python 3.9+ installation.

Examples:
    python darija_client.py translate "Good morning"
    python darija_client.py translate "Where is the train station?" --language English --json
    python darija_client.py info
    python darija_client.py health

Configuration can also come from environment variables:
    DARIJA_BASE_URL, DARIJA_USERNAME, DARIJA_PASSWORD
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import sys
import urllib.error
import urllib.request
from dataclasses import dataclass
from typing import Any

DEFAULT_URL = os.environ.get("DARIJA_BASE_URL", "http://localhost:8080")
DEFAULT_USER = os.environ.get("DARIJA_USERNAME", "darija")
DEFAULT_PASSWORD = os.environ.get("DARIJA_PASSWORD", "darija123")
DEFAULT_TIMEOUT = float(os.environ.get("DARIJA_TIMEOUT", "45"))


class DarijaError(Exception):
    """An API or network error with an optional HTTP status and error code."""

    def __init__(self, message: str, status: int = 0, code: str = "CLIENT_ERROR") -> None:
        super().__init__(message)
        self.status = status
        self.code = code


@dataclass
class Translation:
    translation: str
    provider: str
    model: str
    cached: bool
    fallback: bool
    latency_ms: int
    notice: str | None

    @classmethod
    def from_json(cls, data: dict[str, Any]) -> "Translation":
        return cls(
            translation=str(data.get("translation", "")),
            provider=str(data.get("provider", "")),
            model=str(data.get("model", "")),
            cached=bool(data.get("cached", False)),
            fallback=bool(data.get("fallback", False)),
            latency_ms=int(data.get("latencyMs", 0) or 0),
            notice=data.get("notice"),
        )


class DarijaClient:
    """Minimal REST client using only the Python standard library."""

    def __init__(
        self,
        base_url: str = DEFAULT_URL,
        username: str = DEFAULT_USER,
        password: str = DEFAULT_PASSWORD,
        timeout: float = DEFAULT_TIMEOUT,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.username = username
        self.password = password
        self.timeout = timeout

    def _request(self, method: str, path: str, payload: dict[str, Any] | None = None) -> dict[str, Any]:
        url = f"{self.base_url}{path}"
        body = None
        headers = {
            "Accept": "application/json",
            "User-Agent": "DarijaTranslatorPython/1.0",
            "Authorization": "Basic "
            + base64.b64encode(f"{self.username}:{self.password}".encode("utf-8")).decode("ascii"),
        }
        if payload is not None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"

        request = urllib.request.Request(url, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                raw = response.read().decode("utf-8", errors="replace")
                status = response.status
        except urllib.error.HTTPError as error:
            raw = error.read().decode("utf-8", errors="replace")
            status = error.code
        except urllib.error.URLError as error:
            raise DarijaError(f"Cannot reach {url}: {error.reason}", 0, "NETWORK_ERROR") from error
        except TimeoutError as error:
            raise DarijaError(f"The request to {url} timed out.", 0, "TIMEOUT") from error

        try:
            data = json.loads(raw)
        except json.JSONDecodeError as error:
            raise DarijaError(
                f"The service returned a non-JSON response (HTTP {status}).",
                status,
                "INVALID_RESPONSE",
            ) from error

        if status < 200 or status >= 300:
            message = data.get("message") if isinstance(data, dict) else None
            code = data.get("code") if isinstance(data, dict) else None
            raise DarijaError(str(message or f"HTTP {status}"), status, str(code or "HTTP_ERROR"))

        if not isinstance(data, dict):
            raise DarijaError("The service returned an unexpected JSON value.", status, "INVALID_RESPONSE")
        return data

    def health(self) -> dict[str, Any]:
        return self._request("GET", "/health")

    def info(self) -> dict[str, Any]:
        return self._request("GET", "/api/translator/info")

    def translate(self, text: str, source_language: str = "auto") -> Translation:
        data = self._request(
            "POST",
            "/api/translator/translate",
            {"text": text, "sourceLanguage": source_language},
        )
        return Translation.from_json(data)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Translate text into Moroccan Darija through the secured REST API.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="Environment: DARIJA_BASE_URL, DARIJA_USERNAME, DARIJA_PASSWORD, DARIJA_TIMEOUT",
    )
    parser.add_argument("--url", default=DEFAULT_URL, help=f"service base URL (default: {DEFAULT_URL})")
    parser.add_argument("--user", default=DEFAULT_USER, help=f"Basic auth username (default: {DEFAULT_USER})")
    parser.add_argument(
        "--password",
        default=DEFAULT_PASSWORD,
        help="Basic auth password (or set DARIJA_PASSWORD; default: demo password)",
    )
    parser.add_argument("--timeout", type=float, default=DEFAULT_TIMEOUT, help="request timeout in seconds")

    subparsers = parser.add_subparsers(dest="command", required=True)

    translate = subparsers.add_parser("translate", help="translate text into Darija")
    translate.add_argument("text", nargs="?", help="text to translate (reads stdin when omitted)")
    translate.add_argument(
        "--language",
        default="auto",
        help="source language name or code, e.g. English, fr, auto (default: auto)",
    )
    translate.add_argument("--json", action="store_true", help="print the full JSON response")

    subparsers.add_parser("info", help="print secured service information")
    subparsers.add_parser("health", help="print the public health endpoint")

    return parser


def configure_console_encoding() -> None:
    """Windows consoles often default to a legacy code page that cannot encode Arabic.

    Reconfigure stdout/stderr to UTF-8 when supported (Python 3.7+) so Darija output never raises
    UnicodeEncodeError. When a stream does not support reconfiguration, keep the default.
    """
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure is None:
            continue
        try:
            reconfigure(encoding="utf-8", errors="replace")
        except (OSError, ValueError):
            pass


def main(argv: list[str] | None = None) -> int:
    configure_console_encoding()
    parser = build_parser()
    args = parser.parse_args(argv)
    client = DarijaClient(args.url, args.user, args.password, args.timeout)

    try:
        if args.command == "health":
            print(json.dumps(client.health(), ensure_ascii=False, indent=2))
            return 0

        if args.command == "info":
            print(json.dumps(client.info(), ensure_ascii=False, indent=2))
            return 0

        if args.command == "translate":
            text = args.text
            if text is None:
                if sys.stdin.isatty():
                    parser.error("provide text as an argument or pipe it on stdin")
                text = sys.stdin.read()
            text = text.strip()
            if not text:
                parser.error("the text to translate must not be empty")

            result = client.translate(text, args.language)
            if args.json:
                print(
                    json.dumps(
                        {
                            "translation": result.translation,
                            "provider": result.provider,
                            "model": result.model,
                            "cached": result.cached,
                            "fallback": result.fallback,
                            "latencyMs": result.latency_ms,
                            "notice": result.notice,
                        },
                        ensure_ascii=False,
                        indent=2,
                    )
                )
            else:
                print(result.translation)
                details = [result.provider, "cached" if result.cached else f"{result.latency_ms} ms"]
                print("— " + " · ".join(details), file=sys.stderr)
                if result.notice:
                    print(f"Notice: {result.notice}", file=sys.stderr)
            return 0

        parser.print_help()
        return 2
    except DarijaError as error:
        print(f"Error ({error.code}): {error}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("Cancelled.", file=sys.stderr)
        return 130


if __name__ == "__main__":
    raise SystemExit(main())
