#!/usr/bin/env python3
"""Tkinter desktop client for the Darija Translator service.

Standard library only. Run:

    python darija_gui.py

Settings are stored in ``~/.darija_translator.json`` (base URL, username, language; the password can be remembered
too, but it is stored in clear text in your home directory - leave the field empty to keep it out of the file).
"""

from __future__ import annotations

import json
import os
import platform
import queue
import shutil
import subprocess
import threading
import tkinter as tk
from pathlib import Path
from tkinter import messagebox, ttk
from tkinter.scrolledtext import ScrolledText

from darija_client import DEFAULT_PASSWORD, DEFAULT_URL, DEFAULT_USER, DarijaClient, DarijaError

SETTINGS_PATH = Path.home() / ".darija_translator.json"
BG = "#0e1220"
PANEL = "#161b2e"
PANEL_2 = "#1d243c"
TEXT = "#eef1ff"
MUTED = "#9aa4c7"
ACCENT = "#7c6cff"
ACCENT_2 = "#22c3a6"
DANGER = "#ff6b7a"
WARNING = "#ffcf7a"
BORDER = "#2a3352"

LANGUAGES = {
    "Auto-detect": "auto",
    "English": "English",
    "French": "French",
    "Spanish": "Spanish",
    "Arabic": "Arabic",
    "German": "German",
}


def load_settings() -> dict:
    defaults = {
        "base_url": DEFAULT_URL,
        "username": DEFAULT_USER,
        "password": DEFAULT_PASSWORD,
        "language": "Auto-detect",
    }
    try:
        if SETTINGS_PATH.is_file():
            stored = json.loads(SETTINGS_PATH.read_text(encoding="utf-8"))
            if isinstance(stored, dict):
                defaults.update({key: value for key, value in stored.items() if key in defaults})
    except (OSError, json.JSONDecodeError):
        pass
    return defaults


def save_settings(values: dict) -> None:
    try:
        SETTINGS_PATH.write_text(json.dumps(values, ensure_ascii=False, indent=2), encoding="utf-8")
    except OSError:
        pass


def speak_text(text: str) -> None:
    """Speak text with the platform TTS command, if available. Never blocks the UI."""
    if not text.strip():
        return
    system = platform.system()
    process = None
    try:
        if system == "Windows":
            script = (
                "[Console]::InputEncoding = [System.Text.Encoding]::UTF8; "
                "Add-Type -AssemblyName System.Speech; "
                "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                "$s.Speak([Console]::In.ReadToEnd())"
            )
            process = subprocess.Popen(
                ["powershell", "-NoProfile", "-Command", script],
                stdin=subprocess.PIPE,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                text=True,
                encoding="utf-8",
            )
            process.communicate(text, timeout=120)
        elif system == "Darwin" and shutil.which("say"):
            subprocess.run(["say", text], check=False, timeout=120)
        else:
            command = shutil.which("espeak-ng") or shutil.which("espeak") or shutil.which("spd-say")
            if command:
                subprocess.run([command, text], check=False, timeout=120)
    except (OSError, subprocess.SubprocessError):
        pass


class DarijaApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.settings = load_settings()
        self.events: queue.Queue[tuple[str, object]] = queue.Queue()
        self.last_translation = ""

        root.title("Darija Translator")
        root.geometry("1000x680")
        root.minsize(820, 560)
        root.configure(bg=BG)

        self._configure_styles()
        self._build_header()
        self._build_body()
        self._build_status_bar()
        self._load_fields()
        self.root.after(100, self._poll_events)
        self.check_health()

    # ------------------------------------------------------------------ UI

    def _configure_styles(self) -> None:
        style = ttk.Style(self.root)
        try:
            style.theme_use("clam")
        except tk.TclError:
            pass
        style.configure("TCombobox", fieldbackground=PANEL_2, background=PANEL_2, foreground=TEXT,
                        arrowcolor=MUTED, bordercolor=BORDER, lightcolor=BORDER, darkcolor=BORDER,
                        selectbackground=PANEL_2, selectforeground=TEXT)
        style.map("TCombobox", fieldbackground=[("readonly", PANEL_2)],
                  foreground=[("readonly", TEXT)], background=[("readonly", PANEL_2)])
        style.configure("Accent.TButton", background=ACCENT, foreground="white", borderwidth=0,
                        focusthickness=0, padding=(16, 10), font=("Segoe UI", 10, "bold"))
        style.map("Accent.TButton", background=[("active", "#8d7fff"), ("disabled", "#3c3a63")])
        style.configure("Secondary.TButton", background=PANEL_2, foreground=MUTED, borderwidth=1,
                        bordercolor=BORDER, padding=(13, 9), font=("Segoe UI", 9))
        style.map("Secondary.TButton", background=[("active", "#27304d")])

    def _build_header(self) -> None:
        header = tk.Frame(self.root, bg=BG)
        header.pack(fill="x", padx=24, pady=(20, 12))

        logo = tk.Label(header, text="د", bg=ACCENT, fg="white", font=("Segoe UI", 22, "bold"),
                        width=2, height=1)
        logo.pack(side="left", padx=(0, 12))

        titles = tk.Frame(header, bg=BG)
        titles.pack(side="left")
        tk.Label(titles, text="Darija Translator", bg=BG, fg=TEXT,
                 font=("Segoe UI", 18, "bold")).pack(anchor="w")
        tk.Label(titles, text="English → Moroccan Darija · secured REST API",
                 bg=BG, fg=MUTED, font=("Segoe UI", 9)).pack(anchor="w")

        self.status_label = tk.Label(header, text="  Checking API…  ", bg=PANEL_2, fg=MUTED,
                                     font=("Segoe UI", 9), padx=10, pady=5)
        self.status_label.pack(side="right")

    def _card(self, parent: tk.Widget) -> tk.Frame:
        frame = tk.Frame(parent, bg=PANEL, highlightbackground=BORDER, highlightthickness=1, bd=0)
        return frame

    def _label(self, parent: tk.Widget, text: str, muted: bool = False) -> tk.Label:
        return tk.Label(parent, text=text, bg=PANEL, fg=MUTED if muted else TEXT,
                        font=("Segoe UI", 9), anchor="w")

    def _entry(self, parent: tk.Widget, show: str | None = None) -> tk.Entry:
        return tk.Entry(parent, bg="#0b0f1c", fg=TEXT, insertbackground=TEXT, relief="flat",
                        highlightthickness=1, highlightbackground=BORDER, highlightcolor=ACCENT,
                        font=("Segoe UI", 10), show=show)

    def _build_body(self) -> None:
        body = tk.Frame(self.root, bg=BG)
        body.pack(fill="both", expand=True, padx=24, pady=(0, 8))
        body.grid_columnconfigure(0, weight=3)
        body.grid_columnconfigure(1, weight=2)
        body.grid_rowconfigure(0, weight=1)

        left = self._card(body)
        left.grid(row=0, column=0, sticky="nsew", padx=(0, 12))
        right = self._card(body)
        right.grid(row=0, column=1, sticky="nsew")

        # Input side
        inner = tk.Frame(left, bg=PANEL)
        inner.pack(fill="both", expand=True, padx=18, pady=16)

        self._label(inner, "TEXT TO TRANSLATE").pack(fill="x")
        self.source_text = ScrolledText(
            inner, height=8, wrap="word", bg="#0b0f1c", fg=TEXT, insertbackground=TEXT,
            relief="flat", highlightthickness=1, highlightbackground=BORDER, highlightcolor=ACCENT,
            font=("Segoe UI", 11), padx=10, pady=10,
        )
        self.source_text.pack(fill="both", expand=True, pady=(6, 10))
        self.source_text.insert("1.0", "Good morning! How are you?")

        row = tk.Frame(inner, bg=PANEL)
        row.pack(fill="x", pady=(0, 10))
        self._label(row, "Source language").pack(side="left", padx=(0, 10))
        self.language = ttk.Combobox(row, values=list(LANGUAGES), state="readonly", width=18)
        self.language.pack(side="left")

        buttons = tk.Frame(inner, bg=PANEL)
        buttons.pack(fill="x")
        self.translate_button = ttk.Button(buttons, text="Translate", style="Accent.TButton",
                                           command=self.translate)
        self.translate_button.pack(side="left")
        ttk.Button(buttons, text="Paste", style="Secondary.TButton",
                   command=self.paste_clipboard).pack(side="left", padx=8)
        ttk.Button(buttons, text="Clear", style="Secondary.TButton",
                   command=self.clear).pack(side="left")

        self.error_label = tk.Label(inner, text="", bg=PANEL, fg=DANGER, font=("Segoe UI", 9),
                                    wraplength=500, justify="left", anchor="w")
        self.error_label.pack(fill="x", pady=(10, 0))

        # Result side
        inner_right = tk.Frame(right, bg=PANEL)
        inner_right.pack(fill="both", expand=True, padx=18, pady=16)

        head = tk.Frame(inner_right, bg=PANEL)
        head.pack(fill="x")
        self._label(head, "DARIJA").pack(side="left")
        ttk.Button(head, text="Copy", style="Secondary.TButton",
                   command=self.copy_result).pack(side="right")
        ttk.Button(head, text="Read aloud", style="Secondary.TButton",
                   command=self.read_aloud).pack(side="right", padx=(0, 6))

        self.translation_text = tk.Text(
            inner_right, height=9, wrap="word", bg="#0b0f1c", fg=TEXT, relief="flat",
            highlightthickness=1, highlightbackground=BORDER, font=("Segoe UI", 17),
            padx=12, pady=12, cursor="arrow",
        )
        self.translation_text.pack(fill="both", expand=True, pady=(8, 8))
        self.translation_text.tag_configure("rtl", justify="right")
        self.translation_text.insert("1.0", "The translation will appear here.", ("placeholder",))
        self.translation_text.configure(state="disabled")

        self.meta_label = tk.Label(inner_right, text="", bg=PANEL, fg=MUTED, font=("Segoe UI", 9),
                                   anchor="w", justify="left", wraplength=330)
        self.meta_label.pack(fill="x")

        self.notice_label = tk.Label(inner_right, text="", bg=PANEL, fg=WARNING, font=("Segoe UI", 8),
                                     anchor="w", justify="left", wraplength=330)
        self.notice_label.pack(fill="x", pady=(6, 0))

        # Connection settings
        settings_box = tk.Frame(inner_right, bg=PANEL)
        settings_box.pack(fill="x", pady=(14, 0))
        tk.Frame(settings_box, bg=BORDER, height=1).pack(fill="x", pady=(0, 12))
        self._label(settings_box, "API CONNECTION", muted=True).pack(fill="x", pady=(0, 6))

        self.url_entry = self._entry(settings_box)
        self.url_entry.pack(fill="x", pady=(0, 6))
        user_row = tk.Frame(settings_box, bg=PANEL)
        user_row.pack(fill="x", pady=(0, 6))
        self.user_entry = self._entry(user_row)
        self.user_entry.pack(side="left", fill="x", expand=True, padx=(0, 6))
        self.password_entry = self._entry(user_row, show="•")
        self.password_entry.pack(side="left", fill="x", expand=True)

        connection_buttons = tk.Frame(settings_box, bg=PANEL)
        connection_buttons.pack(fill="x", pady=(4, 0))
        ttk.Button(connection_buttons, text="Save settings", style="Secondary.TButton",
                   command=self.save_connection).pack(side="left")
        ttk.Button(connection_buttons, text="Test", style="Secondary.TButton",
                   command=self.check_health).pack(side="left", padx=8)

    def _build_status_bar(self) -> None:
        bar = tk.Frame(self.root, bg=BG)
        bar.pack(fill="x", padx=24, pady=(0, 14))
        self.hint_label = tk.Label(
            bar,
            text="Ctrl+Enter translates · HTTP Basic credentials stay in this desktop app · "
                 "settings saved in ~/.darija_translator.json",
            bg=BG, fg=MUTED, font=("Segoe UI", 8), anchor="w",
        )
        self.hint_label.pack(fill="x")
        self.root.bind("<Control-Return>", lambda _event: self.translate())

    def _load_fields(self) -> None:
        self.url_entry.delete(0, "end")
        self.url_entry.insert(0, str(self.settings.get("base_url", DEFAULT_URL)))
        self.user_entry.delete(0, "end")
        self.user_entry.insert(0, str(self.settings.get("username", DEFAULT_USER)))
        self.password_entry.delete(0, "end")
        self.password_entry.insert(0, str(self.settings.get("password", "")))
        language = str(self.settings.get("language", "Auto-detect"))
        self.language.set(language if language in LANGUAGES else "Auto-detect")
        self.url_entry.bind("<Control-Return>", lambda _event: self.check_health())
        self.password_entry.bind("<Control-Return>", lambda _event: self.check_health())

    # ------------------------------------------------------------- helpers

    def _client(self) -> DarijaClient:
        return DarijaClient(
            base_url=self.url_entry.get().strip() or DEFAULT_URL,
            username=self.user_entry.get().strip() or DEFAULT_USER,
            password=self.password_entry.get(),
        )

    def _set_busy(self, busy: bool) -> None:
        self.translate_button.configure(state="disabled" if busy else "normal")
        self.status_label.configure(text="  Translating…  " if busy else self.status_label.cget("text"))

    def _set_translation(self, text: str) -> None:
        self.last_translation = text
        self.translation_text.configure(state="normal")
        self.translation_text.delete("1.0", "end")
        if text:
            self.translation_text.insert("1.0", text, ("rtl",))
            self.translation_text.tag_configure("rtl", justify="right")
        else:
            self.translation_text.insert("1.0", "The translation will appear here.", ("placeholder",))
            self.translation_text.tag_configure("placeholder", foreground=MUTED, justify="left")
        self.translation_text.configure(state="disabled")

    def _poll_events(self) -> None:
        try:
            while True:
                kind, payload = self.events.get_nowait()
                if kind == "health_ok":
                    self.status_label.configure(text="  API online  ", fg=ACCENT_2)
                elif kind == "health_error":
                    self.status_label.configure(text="  API offline  ", fg=DANGER)
                    if payload:
                        self.error_label.configure(text=f"Cannot reach the API: {payload}")
                elif kind == "translate_ok":
                    self._set_busy(False)
                    self.status_label.configure(text="  API online  ", fg=ACCENT_2)
                    data = payload
                    self._set_translation(data.translation)
                    details = f"{data.provider} · {data.model} · " + (
                        "cached" if data.cached else f"{data.latency_ms} ms"
                    )
                    self.meta_label.configure(text=details)
                    self.notice_label.configure(text=data.notice or "")
                    self.error_label.configure(text="")
                elif kind == "translate_error":
                    self._set_busy(False)
                    self.error_label.configure(text=str(payload))
        except queue.Empty:
            pass
        self.root.after(100, self._poll_events)

    # ------------------------------------------------------------- actions

    def _settings_values(self) -> dict:
        return {
            "base_url": self.url_entry.get().strip(),
            "username": self.user_entry.get().strip(),
            "password": self.password_entry.get(),
            "language": self.language.get(),
        }

    def save_connection(self) -> None:
        self.settings = self._settings_values()
        save_settings(self.settings)
        messagebox.showinfo(
            "Darija Translator",
            f"Settings saved to {SETTINGS_PATH}.\n"
            "The password is stored in clear text; lock down the file or leave the field empty.",
        )

    def check_health(self) -> None:
        client = self._client()

        def worker() -> None:
            try:
                client.health()
                self.events.put(("health_ok", None))
            except DarijaError as error:
                self.events.put(("health_error", str(error)))

        threading.Thread(target=worker, daemon=True).start()

    def translate(self) -> None:
        text = self.source_text.get("1.0", "end").strip()
        if not text:
            self.error_label.configure(text="Enter some text first.")
            return
        self.error_label.configure(text="")
        self._set_busy(True)
        client = self._client()
        language = LANGUAGES.get(self.language.get(), "auto")

        def worker() -> None:
            try:
                self.events.put(("translate_ok", client.translate(text, language)))
            except DarijaError as error:
                self.events.put(("translate_error", str(error)))
            except Exception as error:  # defensive: keep the UI alive
                self.events.put(("translate_error", f"Unexpected error: {error}"))

        threading.Thread(target=worker, daemon=True).start()

    def paste_clipboard(self) -> None:
        try:
            text = self.root.clipboard_get()
        except tk.TclError:
            self.error_label.configure(text="The clipboard is empty or unavailable.")
            return
        self.source_text.delete("1.0", "end")
        self.source_text.insert("1.0", text)

    def clear(self) -> None:
        self.source_text.delete("1.0", "end")
        self._set_translation("")
        self.meta_label.configure(text="")
        self.notice_label.configure(text="")
        self.error_label.configure(text="")
        self.source_text.focus_set()

    def copy_result(self) -> None:
        if not self.last_translation:
            return
        self.root.clipboard_clear()
        self.root.clipboard_append(self.last_translation)
        self.root.update_idletasks()
        self.status_label.configure(text="  Copied  ", fg=ACCENT_2)

    def read_aloud(self) -> None:
        if not self.last_translation:
            return
        threading.Thread(target=speak_text, args=(self.last_translation,), daemon=True).start()


def main() -> None:
    root = tk.Tk()
    DarijaApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
