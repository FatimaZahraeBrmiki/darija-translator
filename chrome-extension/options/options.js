/* global chrome */

const DEFAULTS = Object.freeze({
  baseUrl: "http://localhost:8080",
  username: "darija",
  password: "darija123",
  autoTranslate: true,
  autoCopy: true
});

const el = {
  baseUrl: document.getElementById("baseUrl"),
  username: document.getElementById("username"),
  password: document.getElementById("password"),
  autoTranslate: document.getElementById("autoTranslate"),
  autoCopy: document.getElementById("autoCopy"),
  settingsForm: document.getElementById("settingsForm"),
  behaviourForm: document.getElementById("behaviourForm"),
  testBtn: document.getElementById("testBtn"),
  saveBtn: document.getElementById("saveBtn"),
  status: document.getElementById("status"),
  behaviourStatus: document.getElementById("behaviourStatus")
};

function endpoint(baseUrl, path) {
  return String(baseUrl || "").replace(/\/+$/, "") + path;
}

function encodeBasic(username, password) {
  const bytes = new TextEncoder().encode(`${username}:${password}`);
  let binary = "";
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }
  return "Basic " + btoa(binary);
}

function normalizeBaseUrl(value) {
  const url = new URL(value.trim());
  if (url.protocol !== "http:" && url.protocol !== "https:") {
    throw new Error("The URL must start with http:// or https://");
  }
  return `${url.protocol}//${url.host}`;
}

function originPattern(baseUrl) {
  const url = new URL(baseUrl);
  // Chrome match patterns do not support ports; a host permission covers every port on that host.
  return `${url.protocol}//${url.hostname}/*`;
}

function showStatus(node, message, kind) {
  node.textContent = message;
  node.className = "status" + (kind ? ` ${kind}` : "");
  node.hidden = false;
}

function requestHostPermission(baseUrl) {
  // Plain-HTTP localhost is covered by the required host_permissions, so no extra prompt is needed.
  if (/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(baseUrl)) {
    return Promise.resolve(true);
  }
  // Call chrome.permissions.request synchronously from the submit handler: Chrome requires a user gesture and
  // awaiting anything before the call can lose it.
  return chrome.permissions.request({ origins: [originPattern(baseUrl)] });
}

async function load() {
  const stored = await chrome.storage.local.get(DEFAULTS);
  el.baseUrl.value = stored.baseUrl;
  el.username.value = stored.username;
  el.password.value = stored.password;
  el.autoTranslate.checked = stored.autoTranslate !== false;
  el.autoCopy.checked = stored.autoCopy !== false;
}

async function testConnection() {
  let baseUrl;
  try {
    baseUrl = normalizeBaseUrl(el.baseUrl.value);
  } catch (error) {
    showStatus(el.status, error.message, "error");
    return;
  }

  el.testBtn.disabled = true;
  showStatus(el.status, "Contacting the service…", "");
  try {
    const health = await fetch(endpoint(baseUrl, "/health"), {
      headers: { Accept: "application/json" },
      signal: AbortSignal.timeout(8000)
    });
    if (!health.ok) {
      throw new Error(`/health returned HTTP ${health.status}`);
    }
    const healthData = await health.json();

    const info = await fetch(endpoint(baseUrl, "/api/translator/info"), {
      headers: {
        Accept: "application/json",
        Authorization: encodeBasic(el.username.value, el.password.value)
      },
      signal: AbortSignal.timeout(8000)
    });
    const infoData = await info.json().catch(() => ({}));
    if (!info.ok) {
      throw new Error(infoData.message || `Authentication failed with HTTP ${info.status}`);
    }

    showStatus(
      el.status,
      `Connected.\nProvider: ${healthData.translation?.provider || infoData.provider} / ` +
      `${healthData.translation?.model || infoData.model}\n` +
      `Authenticated as: ${infoData.authenticatedAs}`,
      "ok"
    );
  } catch (error) {
    showStatus(el.status, `Connection failed: ${error.message || error}`, "error");
  } finally {
    el.testBtn.disabled = false;
  }
}

function saveSettings(event) {
  event.preventDefault();
  let baseUrl;
  try {
    baseUrl = normalizeBaseUrl(el.baseUrl.value);
  } catch (error) {
    showStatus(el.status, error.message, "error");
    return;
  }
  if (!el.username.value.trim() || !el.password.value) {
    showStatus(el.status, "Username and password are required.", "error");
    return;
  }

  // Start the permission request before any await so Chrome keeps the user gesture.
  requestHostPermission(baseUrl)
    .then(async (granted) => {
      if (!granted) {
        showStatus(el.status, "Permission for this host was denied. The settings were not saved.", "error");
        return;
      }
      await chrome.storage.local.set({
        baseUrl,
        username: el.username.value.trim(),
        password: el.password.value
      });
      el.baseUrl.value = baseUrl;
      showStatus(el.status, "Settings saved. The side panel will use them immediately.", "ok");
    })
    .catch((error) => {
      showStatus(el.status, `Unable to save settings: ${error.message || error}`, "error");
    });
}

async function saveBehaviour(event) {
  event.preventDefault();
  await chrome.storage.local.set({
    autoTranslate: el.autoTranslate.checked,
    autoCopy: el.autoCopy.checked
  });
  showStatus(el.behaviourStatus, "Behaviour saved.", "ok");
}

el.testBtn.addEventListener("click", testConnection);
el.settingsForm.addEventListener("submit", saveSettings);
el.behaviourForm.addEventListener("submit", saveBehaviour);

load();
