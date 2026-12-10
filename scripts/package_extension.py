#!/usr/bin/env python3
"""Validate and package the Darija Translator extension for Chrome and Edge.

The generated ZIP has ``manifest.json`` at its root, which is what the Chrome
Web Store and the Microsoft Edge Add-ons portal expect. The same archive can
be uploaded to both stores.

Usage:
    python scripts/package_extension.py
    python scripts/package_extension.py --source chrome-extension --output dist
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

EXCLUDED_NAMES = {".DS_Store", "Thumbs.db", "desktop.ini"}
EXCLUDED_DIRS = {"__MACOSX", "__pycache__", ".git"}
MANIFEST_REFERENCES = ("background", "side_panel", "options_ui", "action", "icons")
LOCAL_REF = re.compile(r"""(?:src|href)\s*=\s*["']([^"'#?]+)["']""", re.IGNORECASE)


def fail(message: str) -> None:
    raise SystemExit(f"ERROR: {message}")


def check_referenced_file(source: Path, base: Path, reference: str, label: str) -> None:
    if not reference or reference.startswith(("http://", "https://", "data:", "chrome-extension://")):
        return
    path = (base / reference).resolve()
    try:
        path.relative_to(source)
    except ValueError:
        fail(f"{label} references a file outside the extension folder: {reference}")
    if not path.is_file():
        fail(f"{label} references a missing file: {reference}")


def collect_manifest_references(manifest: dict) -> list[tuple[str, str]]:
    references: list[tuple[str, str]] = []

    background = manifest.get("background", {})
    if isinstance(background, dict):
        for key in ("service_worker", "page"):
            if background.get(key):
                references.append((background[key], f"background.{key}"))

    side_panel = manifest.get("side_panel", {})
    if isinstance(side_panel, dict) and side_panel.get("default_path"):
        references.append((side_panel["default_path"], "side_panel.default_path"))

    options_ui = manifest.get("options_ui", {})
    if isinstance(options_ui, dict) and options_ui.get("page"):
        references.append((options_ui["page"], "options_ui.page"))

    action = manifest.get("action", {})
    if isinstance(action, dict):
        if action.get("default_popup"):
            references.append((action["default_popup"], "action.default_popup"))
        default_icon = action.get("default_icon", {})
        if isinstance(default_icon, str):
            references.append((default_icon, "action.default_icon"))
        elif isinstance(default_icon, dict):
            for size, icon_path in default_icon.items():
                references.append((icon_path, f"action.default_icon[{size}]"))

    icons = manifest.get("icons", {})
    if isinstance(icons, str):
        references.append((icons, "icons"))
    elif isinstance(icons, dict):
        for size, icon_path in icons.items():
            references.append((icon_path, f"icons[{size}]"))

    return references


def validate(source: Path) -> dict:
    manifest_path = source / "manifest.json"
    if not manifest_path.is_file():
        fail(f"manifest.json not found in {source}")

    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        fail(f"manifest.json is not valid JSON: {error}")

    if manifest.get("manifest_version") != 3:
        fail("manifest_version must be 3")
    for key in ("name", "version", "description"):
        if not manifest.get(key):
            fail(f"manifest.json is missing the required key: {key}")

    for reference, label in collect_manifest_references(manifest):
        check_referenced_file(source, source, reference, label)

    # Verify local scripts, styles and images referenced by the extension pages.
    for html_file in source.rglob("*.html"):
        text = html_file.read_text(encoding="utf-8")
        for reference in LOCAL_REF.findall(text):
            if reference.startswith(("//", "mailto:")):
                continue
            check_referenced_file(
                source, html_file.parent, reference, str(html_file.relative_to(source))
            )

    for javascript in source.rglob("*.js"):
        if not javascript.read_text(encoding="utf-8").strip():
            fail(f"JavaScript file is empty: {javascript.relative_to(source)}")

    return manifest


def iter_extension_files(source: Path):
    for path in sorted(source.rglob("*")):
        if not path.is_file():
            continue
        relative = path.relative_to(source)
        if any(part in EXCLUDED_DIRS for part in relative.parts):
            continue
        if path.name in EXCLUDED_NAMES:
            continue
        yield path, relative


def package(source: Path, output: Path, manifest: dict) -> Path:
    output.mkdir(parents=True, exist_ok=True)
    version = str(manifest["version"]).replace(" ", "-")
    archive = output / f"darija-translator-extension-{version}.zip"

    files = list(iter_extension_files(source))
    if not files:
        fail("the extension folder is empty")

    with zipfile.ZipFile(archive, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as bundle:
        for path, relative in files:
            bundle.write(path, relative.as_posix())

    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    print(f"Extension : {manifest['name']} {manifest['version']}")
    print(f"Source    : {source}")
    print(f"Archive   : {archive}")
    print(f"Files     : {len(files)}")
    print(f"Size      : {archive.stat().st_size:,} bytes")
    print(f"SHA-256   : {digest}")
    return archive


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate and package the Chrome/Edge extension.")
    parser.add_argument("--source", default="chrome-extension", help="extension source folder")
    parser.add_argument("--output", default="dist", help="folder that receives the ZIP archive")
    args = parser.parse_args()

    source = Path(args.source).resolve()
    if not source.is_dir():
        fail(f"extension folder not found: {source}")

    manifest = validate(source)
    package(source, Path(args.output).resolve(), manifest)
    return 0


if __name__ == "__main__":
    sys.exit(main())
