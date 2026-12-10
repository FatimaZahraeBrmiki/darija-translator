const BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

function utf8Bytes(value) {
  const encoded = encodeURIComponent(value);
  const bytes = [];
  for (let index = 0; index < encoded.length; index += 1) {
    const char = encoded.charAt(index);
    if (char === "%") {
      bytes.push(parseInt(encoded.substr(index + 1, 2), 16));
      index += 2;
    } else {
      bytes.push(encoded.charCodeAt(index));
    }
  }
  return bytes;
}

function base64(value) {
  const bytes = utf8Bytes(value);
  let output = "";
  for (let index = 0; index < bytes.length; index += 3) {
    const first = bytes[index];
    const second = index + 1 < bytes.length ? bytes[index + 1] : 0;
    const third = index + 2 < bytes.length ? bytes[index + 2] : 0;
    const triplet = (first << 16) | (second << 8) | third;
    output += BASE64_ALPHABET[(triplet >> 18) & 63];
    output += BASE64_ALPHABET[(triplet >> 12) & 63];
    output += index + 1 < bytes.length ? BASE64_ALPHABET[(triplet >> 6) & 63] : "=";
    output += index + 2 < bytes.length ? BASE64_ALPHABET[triplet & 63] : "=";
  }
  return output;
}

export class ApiError extends Error {
  constructor(message, status = 0, code = "CLIENT_ERROR") {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

export function normalizeBaseUrl(value) {
  const trimmed = String(value || "").trim().replace(/\/+$/, "");
  // Do not rely on the URL constructor: React Native's built-in URL implementation differs between platforms.
  const match = /^(https?):\/\/([^/?#\s]+)$/i.exec(trimmed);
  if (!match) {
    throw new Error("Enter a valid URL such as http://192.168.1.20:8080");
  }
  return `${match[1].toLowerCase()}://${match[2]}`;
}

function endpoint(settings, path) {
  return String(settings.baseUrl || "").replace(/\/+$/, "") + path;
}

function authorization(settings) {
  return "Basic " + base64(`${settings.username}:${settings.password}`);
}

async function request(settings, path, { method = "GET", body, authenticated = true } = {}) {
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 45000);
  const headers = { Accept: "application/json" };
  if (authenticated) {
    headers.Authorization = authorization(settings);
  }
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
  }

  let response;
  try {
    response = await fetch(endpoint(settings, path), {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: controller.signal
    });
  } catch (error) {
    if (error.name === "AbortError") {
      throw new ApiError("The request timed out. Is the Java service running?", 0, "TIMEOUT");
    }
    throw new ApiError(
      `Cannot reach ${settings.baseUrl}. Check the URL, the Wi-Fi network and that the service is running.`,
      0,
      "NETWORK_ERROR"
    );
  } finally {
    clearTimeout(timeout);
  }

  const raw = await response.text();
  let data = {};
  try {
    data = raw ? JSON.parse(raw) : {};
  } catch (error) {
    throw new ApiError(`The service returned a non-JSON response (HTTP ${response.status}).`, response.status,
      "INVALID_RESPONSE");
  }

  if (!response.ok) {
    throw new ApiError(
      data.message || data.error || `The service returned HTTP ${response.status}.`,
      response.status,
      data.code || "HTTP_ERROR"
    );
  }
  return data;
}

export function health(settings) {
  return request(settings, "/health", { authenticated: false });
}

export function info(settings) {
  return request(settings, "/api/translator/info");
}

export function translate(settings, text, sourceLanguage = "auto") {
  return request(settings, "/api/translator/translate", {
    method: "POST",
    body: { text, sourceLanguage }
  });
}

export async function testConnection(settings) {
  const healthData = await health(settings);
  const infoData = await info(settings);
  return { health: healthData, info: infoData };
}
