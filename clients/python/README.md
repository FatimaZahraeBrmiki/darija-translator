# Darija Translator — Python clients

Two clients sharing the same standard-library API wrapper:

- `darija_client.py` — command-line client (`translate`, `info`, `health`).
- `darija_gui.py` — Tkinter desktop application with copy and read-aloud.

No `pip install` is required: only Python 3.9+ (Tkinter ships with the official Windows and macOS installers;
on Debian/Ubuntu install `python3-tk`).

## Run

Start the Java service first, then:

```bash
cd clients/python

# CLI
python darija_client.py translate "Good morning! How are you?"
python darija_client.py translate "Where is the train station?" --language English --json
echo "I love Morocco" | python darija_client.py translate
python darija_client.py info
python darija_client.py health

# GUI
python darija_gui.py
```

Configuration via flags or environment:

```bash
DARIJA_BASE_URL=http://localhost:8080 \
DARIJA_USERNAME=darija \
DARIJA_PASSWORD=darija123 \
python darija_client.py translate "Hello"
```

The GUI stores its settings in `~/.darija_translator.json`. The password field is pre-filled with the demo password;
if you clear it, the file keeps an empty password and the running app still uses the value you type. Use HTTPS for a
remote server.

## Features

- Basic authentication with UTF-8 credentials (`base64(user:password)`).
- Clear errors for network failures, invalid credentials, rate limiting and validation errors.
- CLI `--json` output, stdin piping and exit codes suitable for scripts.
- GUI: background threads keep the window responsive, Arabic RTL result, clipboard copy, and read-aloud:
  - Windows: `System.Speech` through PowerShell;
  - macOS: `say`;
  - Linux: `espeak`/`espeak-ng`/`spd-say` when installed.
- The GUI has a health indicator and editable connection settings.

## Files

| File | Description |
| --- | --- |
| `darija_client.py` | REST client, data model and CLI. |
| `darija_gui.py` | Tkinter desktop application. |
| `README.md` | This file. |
