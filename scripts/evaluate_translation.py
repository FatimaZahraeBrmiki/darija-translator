#!/usr/bin/env python3
"""Deterministic translation-quality evaluation for the Darija Translator service.

This script does not call an LLM directly: it sends the English inputs from the curated evaluation set to the
running REST service, exactly like a real client, and reports automatically checkable signals:

  * normalized exact match against the accepted Darija references;
  * Arabic-script ratio (catches transliteration and untranslated output);
  * key-concept recall (catches translations that miss the central meaning);
  * source echo (the source returned unchanged: either an echoed prompt or an honest "no translation available");
  * provider / fallback flags, so offline answers are never silently counted as LLM quality.

Semantic accuracy and naturalness still require a human or an LLM judge: see docs/evaluation.md for the rubric.

Usage (server running, dependencies: Python 3.9+, standard library only):

  python scripts/evaluate_translation.py
  python scripts/evaluate_translation.py --base-url http://localhost:8080 --user darija --password darija123
  python scripts/evaluate_translation.py --category idiom --category slang --json results.json
  python scripts/evaluate_translation.py --min-exact 0.60 --min-concepts 0.80

Reference mismatches and unchanged outputs are reported separately, because "I do not know this phrase" is not the
same failure as inventing broken Darija. The Arabic-script and echo gates apply to LLM providers only; a run answered
entirely by offline-demo is labelled as not measuring LLM quality. Semantic accuracy and naturalness still need the
human rubric in docs/evaluation.md.

Exit codes: 0 = thresholds met, 2 = thresholds missed, 1 = configuration/connection error.
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

DEFAULT_DATASET = (Path(__file__).resolve().parent.parent
                   / "backend" / "src" / "test" / "resources" / "evaluation" / "darija-evaluation-set.json")
ARABIC_RANGE = re.compile(r"[\u0600-\u06FF]")
ARABIC_MARKS = re.compile(r"[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]")


def strip_marks(text: str) -> str:
    decomposed = unicodedata.normalize("NFKD", text)
    return "".join(ch for ch in decomposed if not unicodedata.combining(ch))


def normalize_arabic(text: str) -> str:
    text = strip_marks(text or "")
    text = ARABIC_MARKS.sub("", text)
    for source, target in (("أ", "ا"), ("إ", "ا"), ("آ", "ا"), ("ى", "ي"), ("ة", "ه"), ("ؤ", "و"), ("ئ", "ي")):
        text = text.replace(source, target)
    return "".join(ch for ch in text.lower() if ch.isalnum())


def normalize_english(text: str) -> str:
    return "".join(ch for ch in strip_marks(text or "").lower() if ch.isalnum())


def arabic_ratio(text: str) -> float:
    letters = [ch for ch in text or "" if ch.isalpha()]
    if not letters:
        return 0.0
    return sum(1 for ch in letters if ARABIC_RANGE.match(ch)) / len(letters)


def concept_recall(translation: str, concepts: list[str]) -> float:
    if not concepts:
        return 1.0
    haystack = normalize_arabic(translation)
    hits = sum(1 for concept in concepts if normalize_arabic(concept) in haystack)
    return hits / len(concepts)


def vocab_recall(translation: str, groups: list[list[str]]) -> float:
    """Accept vocabulary variants: each group is satisfied when any of its synonyms appears."""
    if not groups:
        return 1.0
    haystack = normalize_arabic(translation)
    hits = sum(1 for group in groups if any(normalize_arabic(word) in haystack for word in group))
    return hits / len(groups)


def is_echo(english: str, translation: str) -> bool:
    source = normalize_english(english)
    output = normalize_english(translation)
    if not source or not output:
        return False
    return source == output or (len(source) >= 12 and source in output)


@dataclass
class Result:
    entry_id: str
    category: str
    english: str
    translation: str
    provider: str
    model: str
    fallback: bool
    cached: bool
    latency_ms: float
    status: int = 200
    error: str = ""
    exact: bool = False
    concept_recall: float = 0.0
    key_concept_recall: float = 0.0
    vocab_recall: float = 0.0
    arabic_ratio: float = 0.0
    echo: bool = False
    notice: str = ""


@dataclass
class Totals:
    results: list[Result] = field(default_factory=list)

    def summary(self) -> dict[str, Any]:
        usable = [item for item in self.results if item.status == 200 and not item.error]
        count = len(usable)
        if count == 0:
            return {"count": 0, "errors": len(self.results)}
        return {
            "count": count,
            "exact_match_rate": round(sum(item.exact for item in usable) / count, 4),
            "average_concept_recall": round(sum(item.concept_recall for item in usable) / count, 4),
            "average_arabic_ratio": round(sum(item.arabic_ratio for item in usable) / count, 4),
            "echo_rate": round(sum(item.echo for item in usable) / count, 4),
            "fallback_rate": round(sum(item.fallback for item in usable) / count, 4),
            "cached_rate": round(sum(item.cached for item in usable) / count, 4),
            "average_latency_ms": round(sum(item.latency_ms for item in usable) / count, 1),
            "providers": sorted({item.provider for item in usable if item.provider}),
            "errors": len(self.results) - count,
        }

    def by_category(self) -> dict[str, dict[str, Any]]:
        categories: dict[str, Totals] = {}
        for item in self.results:
            categories.setdefault(item.category, Totals()).results.append(item)
        return {name: totals.summary() for name, totals in sorted(categories.items())}


def post_translation(base_url: str, user: str, password: str, text: str, timeout: float) -> tuple[int, dict[str, Any], float]:
    payload = json.dumps({"text": text, "sourceLanguage": "English"}).encode("utf-8")
    request = urllib.request.Request(
        base_url.rstrip("/") + "/api/translator/translate",
        data=payload,
        headers={
            "Content-Type": "application/json; charset=utf-8",
            "Accept": "application/json",
            "Authorization": "Basic " + base64.b64encode(f"{user}:{password}".encode("utf-8")).decode("ascii"),
        },
        method="POST",
    )
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            body = response.read().decode("utf-8")
            elapsed = (time.perf_counter() - started) * 1000
            return response.status, json.loads(body or "{}"), elapsed
    except urllib.error.HTTPError as error:
        elapsed = (time.perf_counter() - started) * 1000
        body = error.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(body or "{}")
        except json.JSONDecodeError:
            parsed = {"raw": body}
        return error.code, parsed, elapsed


def evaluate(args: argparse.Namespace) -> Totals:
    dataset = json.loads(Path(args.dataset).read_text(encoding="utf-8"))
    entries = dataset.get("entries", [])
    selected = [
        entry for entry in entries
        if (not args.category or entry.get("category") in args.category)
        and (not args.id or entry.get("id") in args.id)
    ]
    if args.limit:
        selected = selected[: args.limit]
    if not selected:
        raise SystemExit("No entries selected; check --category/--id/--limit.")

    totals = Totals()
    for index, entry in enumerate(selected, start=1):
        if args.pace and index > 1:
            time.sleep(args.pace)
        status, reply, latency = post_translation(args.base_url, args.user, args.password,
                                                  entry["english"], args.timeout)
        translation = str(reply.get("translation", ""))
        result = Result(
            entry_id=str(entry.get("id", "")),
            category=str(entry.get("category", "")),
            english=entry["english"],
            translation=translation,
            provider=str(reply.get("provider", "")),
            model=str(reply.get("model", "")),
            fallback=bool(reply.get("fallback", False)),
            cached=bool(reply.get("cached", False)),
            latency_ms=round(float(reply.get("latencyMs", latency)), 1),
            status=status,
            notice=str(reply.get("notice") or ""),
        )
        if status != 200:
            result.error = str(reply.get("message") or reply.get("error") or reply)[:200]
        else:
            references = [normalize_arabic(value) for value in entry.get("darija", [])]
            result.exact = normalize_arabic(translation) in references
            result.key_concept_recall = concept_recall(translation, entry.get("keyConcepts", []))
            result.vocab_recall = vocab_recall(translation, entry.get("vocab", []))
            result.concept_recall = max(result.vocab_recall, result.key_concept_recall)
            result.arabic_ratio = arabic_ratio(translation)
            result.echo = is_echo(entry["english"], translation)
        totals.results.append(result)
        marker = "OK " if result.exact else ("OK~" if result.concept_recall >= 0.99 else ".. ")
        print(f"[{index:3d}/{len(selected)}] {marker}{result.entry_id:<22} exact={result.exact!s:<5} "
              f"concepts={result.concept_recall:.2f} arabic={result.arabic_ratio:.2f} "
              f"provider={result.provider or '-'}", flush=True)

    return totals


def print_report(totals: Totals) -> None:
    summary = totals.summary()
    print("\n=== Overall ===")
    for key, value in summary.items():
        print(f"{key:24} {value}")
    print("\n=== By category ===")
    for category, values in totals.by_category().items():
        print(f"{category:16} exact={values.get('exact_match_rate', 0):.2f} "
              f"concepts={values.get('average_concept_recall', 0):.2f} "
              f"arabic={values.get('average_arabic_ratio', 0):.2f} n={values.get('count', 0)}")
    with_output = [item for item in totals.results if item.status == 200 and item.translation.strip()]
    untranslated = [item for item in with_output if item.echo]
    failures = [item for item in with_output if not item.exact and not item.echo]
    if failures:
        print("\n=== Reference mismatches (review these; the reference may also be one valid variant) ===")
        for item in failures[:15]:
            print(f"- {item.entry_id} [{item.category}]\n  EN: {item.english}\n  got: {item.translation}")
    if untranslated:
        print(f"\n=== Returned unchanged, no reliable translation ({len(untranslated)}) ===")
        for item in untranslated[:15]:
            print(f"- {item.entry_id} [{item.category}]: {item.english}")


def write_outputs(totals: Totals, json_path: str, md_path: str) -> None:
    if json_path:
        payload = {
            "summary": totals.summary(),
            "byCategory": totals.by_category(),
            "results": [item.__dict__ for item in totals.results],
        }
        Path(json_path).write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"\nJSON report written to {json_path}")
    if md_path:
        summary = totals.summary()
        lines = ["# Translation evaluation report", "",
                 f"- Items: {summary.get('count', 0)}",
                 f"- Exact match: {summary.get('exact_match_rate', 0):.2%}",
                 f"- Key-concept recall: {summary.get('average_concept_recall', 0):.2%}",
                 f"- Arabic-script ratio: {summary.get('average_arabic_ratio', 0):.2%}",
                 f"- Echo rate: {summary.get('echo_rate', 0):.2%}",
                 f"- Fallback rate: {summary.get('fallback_rate', 0):.2%}", "",
                 "## Per category", "", "| Category | Items | Exact | Concepts | Arabic |", "|---|---|---|---|---|"]
        for category, values in totals.by_category().items():
            lines.append(f"| {category} | {values.get('count', 0)} | {values.get('exact_match_rate', 0):.2%} | "
                         f"{values.get('average_concept_recall', 0):.2%} | {values.get('average_arabic_ratio', 0):.2%} |")
        lines += ["", "Semantic accuracy and naturalness require human review; see docs/evaluation.md.", ""]
        Path(md_path).write_text("\n".join(lines), encoding="utf-8")
        print(f"Markdown report written to {md_path}")


def configure_stdout() -> None:
    """Darija is Arabic script; do not crash on consoles whose code page cannot encode it."""
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    except (AttributeError, ValueError):
        pass


def main() -> int:
    configure_stdout()
    parser = argparse.ArgumentParser(description="Evaluate a running Darija Translator service.")
    parser.add_argument("--base-url", default=os.environ.get("DARIJA_BASE_URL", "http://localhost:8080"))
    parser.add_argument("--user", default=os.environ.get("DARIJA_USERNAME", "darija"))
    parser.add_argument("--password", default=os.environ.get("DARIJA_PASSWORD", "darija123"))
    parser.add_argument("--dataset", default=str(DEFAULT_DATASET))
    parser.add_argument("--category", action="append", help="only these categories (repeatable)")
    parser.add_argument("--id", action="append", help="only these ids (repeatable)")
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--timeout", type=float, default=60.0)
    parser.add_argument("--pace", type=float, default=0.0,
                        help="seconds between requests; use ~0.5 to stay under the default 60/min rate limit")
    parser.add_argument("--min-exact", type=float, default=0.55)
    parser.add_argument("--min-concepts", type=float, default=0.75)
    parser.add_argument("--min-arabic", type=float, default=0.90)
    parser.add_argument("--max-echo", type=float, default=0.02)
    parser.add_argument("--json", default="", help="write the full report as JSON")
    parser.add_argument("--md", default="", help="write a short Markdown report")
    args = parser.parse_args()

    print(f"Evaluating {args.base_url} as {args.user} (dataset: {args.dataset})")
    totals = evaluate(args)
    print_report(totals)
    write_outputs(totals, args.json, args.md)

    summary = totals.summary()
    checks = {
        "exact match": summary.get("exact_match_rate", 0) >= args.min_exact,
        "key concepts": summary.get("average_concept_recall", 0) >= args.min_concepts,
    }
    # A provider that honestly reports "no translation" (offline phrasebook, echo) is not the same failure as a
    # provider that invents or transliterates Darija, so only LLM output is held to the script and echo gates.
    only_offline = summary.get("providers") == ["offline-demo"]
    if not only_offline:
        checks["Arabic script"] = summary.get("average_arabic_ratio", 0) >= args.min_arabic
        checks["echo rate"] = summary.get("echo_rate", 0) <= args.max_echo
    else:
        print("\nNote: offline-demo answered every request; the script and echo gates only apply to LLM providers, "
              "and these results are NOT a measurement of LLM translation quality.")
    print("\n=== Gate ===")
    for name, passed in checks.items():
        print(f"{name:24} {'PASS' if passed else 'FAIL'}")
    if summary.get("errors", 0):
        print(f"{'errors':24} FAIL ({summary['errors']} requests failed)")
        return 2
    return 0 if all(checks.values()) else 2


if __name__ == "__main__":
    sys.exit(main())
