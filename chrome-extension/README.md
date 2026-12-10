# Darija Translator — Chrome & Edge extension (Manifest V3)

A side-panel extension that translates the text selected on any web page into Moroccan Darija using the
LLM-powered REST service. It runs unchanged in Chromium browsers that support Manifest V3 and the Side Panel API,
including **Google Chrome 116+** and **Microsoft Edge 116+**. It demonstrates the required Chrome features:

- **Manifest V3** service worker.
- **`chrome.sidePanel`** with the side panel opened from the toolbar, keyboard shortcut, or context menu.
- **Selection context menu**: right-click selected text → *Translate "…" into Darija*.
- **Automatic copy & paste**: the selection is copied in the page and pre-filled in the panel, which translates it
  automatically.
- **Speech**: read the Darija result aloud (`speechSynthesis`) and dictate input (`webkitSpeechRecognition`) when
  the browser supports it.
- **Options page** persisted with `chrome.storage.local`, including a live connection test.
- **HTTP Basic authentication** against the secured REST API (credentials stored locally in the browser profile).

## Install (unpacked)

1. Start the backend:

   ```bash
   cd backend
   mvn package
   java -jar target/darija-translator-service-1.0.0-all.jar
   ```

2. Load the `chrome-extension/` folder in the browser:
   - **Chrome:** open `chrome://extensions`, enable **Developer mode**, click **Load unpacked** and select this
     `chrome-extension/` folder.
   - **Edge:** open `edge://extensions`, enable **Developer mode**, click **Load unpacked** and select this
     `chrome-extension/` folder.
3. Click the extension icon (or press `Ctrl+Shift+Y` / `Command+Shift+Y`) to open the side panel.
4. Open the options page (gear icon → *Open settings*) to check the URL and credentials:
   `http://localhost:8080`, `darija` / `darija123` by default.

> Edge may hide new extensions behind the **Extensions** puzzle-piece menu; use **Show in toolbar** to pin the
> Darija Translator icon.

## Package for the stores

The same ZIP works for the Chrome Web Store and the Microsoft Edge Add-ons portal:

```bash
python scripts/package_extension.py
```

The script validates the manifest, every referenced icon/page/script, and writes
`dist/darija-translator-extension-<version>.zip` with `manifest.json` at the archive root. Upload that file to
either store; no source changes are needed. Use `--source` and `--output` to package a different folder or
destination.

## Browser compatibility

| Browser | Support |
| --- | --- |
| Chrome 116+ | Full support (`sidePanel`, context menu, speech). |
| Edge 116+ | Full support; the side panel is Edge's sidebar. |
| Other Chromium browsers | Works when they expose the `chrome.sidePanel` API (Brave, Opera, Vivaldi, ...). |
| Firefox | Not supported: Firefox has no `chrome.sidePanel` API and uses a different MV3 background model. |

## Usage

- Select text on a page, right-click, and choose **Translate "…" into Darija**.
- Or press `Ctrl+Shift+Y` / `Command+Shift+Y` with a selection.
- The side panel opens, copies the selection, fills the textarea and translates it.
- Press **Ctrl+Enter** inside the panel to translate typed text.
- Use the copy button for the Darija result, the speaker button to read it aloud, and the microphone button to
  dictate.

## Configuration

The default API URL is `http://localhost:8080`. If you deploy the backend elsewhere:

1. Open the extension options.
2. Enter the base URL (for example `https://darija.example.com`), username and password.
3. Click **Save settings**. Chrome or Edge asks for permission for the new host the first time.

> HTTP Basic only encodes credentials. Use HTTPS whenever the backend is not on `localhost`.

## Files

| File | Purpose |
| --- | --- |
| `manifest.json` | MV3 permissions, side panel, options page, context menu worker. |
| `background.js` | Context menu, selection extraction/copy, panel opening, keyboard command. |
| `sidepanel/` | The translation UI (HTML/CSS/JS), speech, clipboard, settings. |
| `options/` | Connection and behaviour settings with a health/auth test. |
| `icons/` | Extension icons (16/48/128 px). |

## Development note

The extension calls the same public REST API as the other clients. It never calls the LLM directly and never
contains an API key; all provider secrets stay on the Java server. The optional host permission is requested only
when a non-localhost URL is saved, which keeps the install prompt small.
