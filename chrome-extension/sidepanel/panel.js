/* global chrome */

const DEFAULTS = Object.freeze({
  baseUrl: "http://localhost:8080",
  username: "darija",
  password: "darija123",
  sourceLanguage: "auto",
  autoTranslate: true,
  autoCopy: true
});

const PENDING_KEY = "pendingSelection";
const MAX_PENDING_AGE_MS = 2 * 60 * 1000;

const el = {
  sourceText: document.getElementById("sourceText"),
  charCount: document.getElementById("charCount"),
  sourceLanguage: document.getElementById("sourceLanguage"),
  translateBtn: document.getElementById("translateBtn"),
  pasteBtn: document.getElementById("pasteBtn"),
  copyBtn: document.getElementById("copyBtn"),
  speakBtn: document.getElementById("speakBtn"),
  micBtn: document.getElementById("micBtn"),
  settingsBtn: document.getElementById("settingsBtn"),
  refreshHealthBtn: document.getElementById("refreshHealthBtn"),
  statusChip: document.getElementById("statusChip"),
  statusText: document.getElementById("statusText"),
  translation: document.getElementById("translation"),
  meta: document.getElementById("meta"),
  notice: document.getElementById("notice"),
  errorCard: document.getElementById("errorCard"),
  errorText: document.getElementById("errorText"),
  openSettingsFromError: document.getElementById("openSettingsFromError")
};

let settings = { ...DEFAULTS };
let currentTranslation = "";
let busy = false;
let lastIncoming = { text: "", at: 0 };
const recognition = createRecognition();

function endpoint(path) {
  return String(settings.baseUrl || "").replace(/\/+$/, "") + path;
}

function encodeBasic(username, password) {
  const bytes = new TextEncoder().encode(`${username}:${password}`);
  let binary = "";
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }
  return "Basic " + btoa(binary);
}

async function loadSettings() {
  const stored = await chrome.storage.local.get(DEFAULTS);
  settings = { ...DEFAULTS, ...stored };
  el.sourceLanguage.value = settings.sourceLanguage || "auto";
}

function updateCharCount() {
  const length = [...el.sourceText.value].length;
  el.charCount.textContent = `${length} character${length === 1 ? "" : "s"}`;
}

function setBusy(value) {
  busy = value;
  el.translateBtn.disabled = value;
  el.translateBtn.classList.toggle("loading", value);
  el.micBtn.disabled = value;
}

function showError(message) {
  el.errorText.textContent = message;
  el.errorCard.hidden = false;
}

function clearError() {
  el.errorCard.hidden = true;
  el.errorText.textContent = "";
}

function setTranslation(text) {
  currentTranslation = text || "";
  el.translation.textContent = currentTranslation || "Select text or type something, then press Translate.";
  el.translation.classList.toggle("placeholder", !currentTranslation);
  el.copyBtn.disabled = !currentTranslation;
  el.speakBtn.disabled = !currentTranslation;
}

function setMeta(data) {
  el.meta.replaceChildren();
  if (!data) {
    return;
  }
  const badges = [
    { text: data.provider || "unknown", good: !data.fallback },
    { text: data.cached ? "cached" : `${data.latencyMs ?? 0} ms`, good: true },
    { text: data.model || "", good: false }
  ].filter((badge) => badge.text);

  const template = document.getElementById("badgeTemplate");
  for (const badge of badges) {
    const node = template.content.firstElementChild.cloneNode(true);
    node.textContent = badge.text;
    node.classList.toggle("good", badge.good);
    el.meta.appendChild(node);
  }
}

function setNotice(text) {
  el.notice.textContent = text || "";
  el.notice.hidden = !text;
}

async function translate({ silent = false } = {}) {
  const text = el.sourceText.value.trim();
  if (!text) {
    showError("Enter or select some text first.");
    el.sourceText.focus();
    return;
  }
  if (busy) {
    return;
  }

  clearError();
  setBusy(true);
  if (!silent) {
    setTranslation("");
    setMeta(null);
    setNotice("");
  }

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 45000);
  try {
    const response = await fetch(endpoint("/api/translator/translate"), {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
        Authorization: encodeBasic(settings.username, settings.password)
      },
      body: JSON.stringify({ text, sourceLanguage: el.sourceLanguage.value }),
      signal: controller.signal
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
      throw new Error(data.message || data.error || `The service returned HTTP ${response.status}.`);
    }
    setTranslation(data.translation || "");
    setMeta(data);
    setNotice(data.notice || "");
    if (settings.autoCopy && data.translation) {
      await copyText(data.translation, { quiet: true });
    }
    markOnline();
  } catch (error) {
    if (error.name === "AbortError") {
      showError("The request timed out. Is the Darija Translator service running?");
    } else if (error instanceof TypeError) {
      showError(
        `Cannot reach ${settings.baseUrl}. Check that the Java service is running and that the extension has ` +
        `permission for this URL (Settings → save the URL again).`
      );
    } else {
      showError(error.message || String(error));
    }
    markOffline();
  } finally {
    clearTimeout(timeout);
    setBusy(false);
  }
}

async function copyText(text, { quiet = false } = {}) {
  try {
    await navigator.clipboard.writeText(text);
    if (!quiet) {
      el.copyBtn.title = "Copied!";
      setTimeout(() => {
        el.copyBtn.title = "Copy translation";
      }, 1400);
    }
    return true;
  } catch (error) {
    if (!quiet) {
      showError("The browser refused clipboard access.");
    }
    return false;
  }
}

function speak() {
  if (!currentTranslation) {
    return;
  }
  if (!("speechSynthesis" in window)) {
    showError("Speech synthesis is not available in this browser.");
    return;
  }
  window.speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance(currentTranslation);
  utterance.lang = "ar-MA";
  utterance.rate = 0.92;
  const arabicVoice = window.speechSynthesis.getVoices().find((voice) => /^ar([-_]|$)/i.test(voice.lang));
  if (arabicVoice) {
    utterance.voice = arabicVoice;
  }
  window.speechSynthesis.speak(utterance);
}

function markOnline() {
  el.statusChip.classList.add("up");
  el.statusText.textContent = "API online";
}

function markOffline() {
  el.statusChip.classList.remove("up");
  el.statusText.textContent = "API offline";
}

async function checkHealth() {
  el.statusText.textContent = "Checking API…";
  el.statusChip.classList.remove("up");
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 6000);
  try {
    const response = await fetch(endpoint("/health"), {
      headers: { Accept: "application/json" },
      signal: controller.signal
    });
    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`);
    }
    markOnline();
  } catch (error) {
    markOffline();
  } finally {
    clearTimeout(timeout);
  }
}

function createRecognition() {
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Recognition) {
    return null;
  }
  const instance = new Recognition();
  instance.interimResults = false;
  instance.continuous = false;
  instance.lang = "en-US";
  instance.addEventListener("result", (event) => {
    const transcript = Array.from(event.results)
      .map((result) => result[0]?.transcript || "")
      .join(" ")
      .trim();
    if (transcript) {
      el.sourceText.value = transcript;
      updateCharCount();
      translate();
    }
  });
  instance.addEventListener("end", () => {
    el.micBtn.classList.remove("recording");
  });
  instance.addEventListener("error", (event) => {
    el.micBtn.classList.remove("recording");
    if (event.error !== "no-speech" && event.error !== "aborted") {
      showError(`Dictation error: ${event.error}`);
    }
  });
  return instance;
}

function startDictation() {
  if (!recognition) {
    return;
  }
  if (el.micBtn.classList.contains("recording")) {
    recognition.stop();
    el.micBtn.classList.remove("recording");
    return;
  }
  try {
    recognition.start();
    el.micBtn.classList.add("recording");
    clearError();
  } catch (error) {
    showError("Unable to start dictation.");
  }
}

async function handleIncomingText(text) {
  const clean = String(text || "").trim();
  if (!clean) {
    return;
  }
  // The service worker publishes the selection both as a message and through storage.session. If the panel is
  // already open, both paths fire; ignore the duplicate so the same selection is not translated twice.
  const now = Date.now();
  if (clean === lastIncoming.text && now - lastIncoming.at < 1200) {
    return;
  }
  lastIncoming = { text: clean, at: now };
  el.sourceText.value = clean;
  updateCharCount();
  setTranslation("");
  setMeta(null);
  setNotice("");
  clearError();
  if (settings.autoCopy) {
    await copyText(clean, { quiet: true });
  }
  if (settings.autoTranslate) {
    await translate({ silent: true });
  }
}

async function consumePendingSelection() {
  try {
    const stored = await chrome.storage.session.get(PENDING_KEY);
    const pending = stored?.[PENDING_KEY];
    if (!pending || !pending.text) {
      return;
    }
    await chrome.storage.session.remove(PENDING_KEY);
    if (Date.now() - (pending.createdAt || 0) > MAX_PENDING_AGE_MS) {
      return;
    }
    await handleIncomingText(pending.text);
  } catch (error) {
    console.warn("Unable to read the pending selection", error);
  }
}

function wireEvents() {
  el.sourceText.addEventListener("input", updateCharCount);
  el.sourceText.addEventListener("keydown", (event) => {
    if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
      event.preventDefault();
      translate();
    }
  });
  el.sourceLanguage.addEventListener("change", () => {
    settings.sourceLanguage = el.sourceLanguage.value;
    chrome.storage.local.set({ sourceLanguage: settings.sourceLanguage }).catch(() => {});
  });
  el.translateBtn.addEventListener("click", () => translate());
  el.copyBtn.addEventListener("click", () => {
    if (currentTranslation) {
      copyText(currentTranslation);
    }
  });
  el.speakBtn.addEventListener("click", speak);
  el.settingsBtn.addEventListener("click", () => chrome.runtime.openOptionsPage());
  el.openSettingsFromError.addEventListener("click", () => chrome.runtime.openOptionsPage());
  el.refreshHealthBtn.addEventListener("click", checkHealth);
  el.micBtn.addEventListener("click", startDictation);
  el.pasteBtn.addEventListener("click", async () => {
    try {
      const text = await navigator.clipboard.readText();
      el.sourceText.value = text;
      updateCharCount();
      clearError();
      el.sourceText.focus();
    } catch (error) {
      showError("The browser refused clipboard access.");
    }
  });

  chrome.runtime.onMessage.addListener((message) => {
    if (message?.type === "DARIJA_SELECTION" && message.text) {
      handleIncomingText(message.text);
    }
  });

  chrome.storage.onChanged.addListener((changes, area) => {
    if (area === "local") {
      const relevant = ["baseUrl", "username", "password", "autoTranslate", "autoCopy", "sourceLanguage"];
      if (relevant.some((key) => key in changes)) {
        loadSettings().then(() => {
          if ("baseUrl" in changes || "username" in changes || "password" in changes) {
            checkHealth();
          }
        });
      }
    }
    if (area === "session" && changes[PENDING_KEY]?.newValue) {
      const pending = changes[PENDING_KEY].newValue;
      if (pending?.text && Date.now() - (pending.createdAt || 0) < MAX_PENDING_AGE_MS) {
        chrome.storage.session.remove(PENDING_KEY).catch(() => {});
        handleIncomingText(pending.text);
      }
    }
  });
}

async function init() {
  await loadSettings();
  if (recognition) {
    el.micBtn.hidden = false;
  }
  el.translation.textContent = "Select text or type something, then press Translate.";
  wireEvents();
  updateCharCount();
  checkHealth();
  await consumePendingSelection();
}

init();
