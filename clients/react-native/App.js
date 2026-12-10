import React, { useCallback, useEffect, useMemo, useState } from "react";
import {
  ActivityIndicator,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  SafeAreaView,
  ScrollView,
  StatusBar,
  StyleSheet,
  Text,
  TextInput,
  View
} from "react-native";
import * as Clipboard from "expo-clipboard";
import * as Speech from "expo-speech";

import { LANGUAGES, EXAMPLES } from "./src/config";
import { health, normalizeBaseUrl, translate, testConnection } from "./src/api";
import { defaults, loadSettings, saveSettings } from "./src/storage";
import { colors, radius } from "./src/theme";

const STATUS = { unknown: "unknown", online: "online", offline: "offline" };

function Badge({ children, good }) {
  return (
    <View style={[styles.badge, good && styles.badgeGood]}>
      <Text style={[styles.badgeText, good && styles.badgeTextGood]}>{children}</Text>
    </View>
  );
}

function SettingsModal({ visible, initial, onClose, onSaved }) {
  const [draft, setDraft] = useState(initial);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  useEffect(() => {
    if (visible) {
      setDraft(initial);
      setMessage(null);
    }
  }, [visible, initial]);

  const set = (key) => (value) => setDraft((current) => ({ ...current, [key]: value }));

  const handleTest = async () => {
    setBusy(true);
    setMessage(null);
    try {
      const baseUrl = normalizeBaseUrl(draft.baseUrl);
      const result = await testConnection({ ...draft, baseUrl });
      setMessage({
        kind: "ok",
        text: `Connected.\nProvider: ${result.health.translation?.provider || result.info.provider} / ` +
          `${result.health.translation?.model || result.info.model}\nAuthenticated as ${result.info.authenticatedAs}`
      });
    } catch (error) {
      setMessage({ kind: "error", text: error.message || String(error) });
    } finally {
      setBusy(false);
    }
  };

  const handleSave = async () => {
    try {
      const baseUrl = normalizeBaseUrl(draft.baseUrl);
      if (!draft.username.trim() || !draft.password) {
        throw new Error("Username and password are required.");
      }
      const next = { ...draft, baseUrl, username: draft.username.trim() };
      await saveSettings(next);
      onSaved(next);
      onClose();
    } catch (error) {
      setMessage({ kind: "error", text: error.message || String(error) });
    }
  };

  return (
    <Modal visible={visible} animationType="slide" transparent onRequestClose={onClose}>
      <View style={styles.modalBackdrop}>
        <View style={styles.modalCard}>
          <View style={styles.modalHeader}>
            <Text style={styles.modalTitle}>Settings</Text>
            <Pressable onPress={onClose} hitSlop={12} accessibilityLabel="Close settings">
              <Text style={styles.closeText}>✕</Text>
            </Pressable>
          </View>
          <ScrollView keyboardShouldPersistTaps="handled">
            <Text style={styles.label}>Service base URL</Text>
            <TextInput
              style={styles.input}
              value={draft.baseUrl}
              onChangeText={set("baseUrl")}
              placeholder="http://192.168.1.20:8080"
              placeholderTextColor={colors.muted}
              autoCapitalize="none"
              autoCorrect={false}
              keyboardType="url"
            />
            <Text style={styles.help}>
              Expo Go on a phone uses the computer's LAN address. The backend must listen on 0.0.0.0 (the default).
            </Text>

            <Text style={styles.label}>Username</Text>
            <TextInput
              style={styles.input}
              value={draft.username}
              onChangeText={set("username")}
              autoCapitalize="none"
              autoCorrect={false}
              placeholder="darija"
              placeholderTextColor={colors.muted}
            />

            <Text style={styles.label}>Password</Text>
            <TextInput
              style={styles.input}
              value={draft.password}
              onChangeText={set("password")}
              secureTextEntry
              placeholder="darija123"
              placeholderTextColor={colors.muted}
            />

            {message ? (
              <View style={[styles.message, message.kind === "ok" ? styles.messageOk : styles.messageError]}>
                <Text style={[styles.messageText, message.kind === "ok" && styles.messageTextOk]}>{message.text}</Text>
              </View>
            ) : null}

            <View style={styles.modalActions}>
              <Pressable style={[styles.button, styles.secondaryButton]} onPress={handleTest} disabled={busy}>
                <Text style={styles.secondaryButtonText}>{busy ? "Testing…" : "Test connection"}</Text>
              </Pressable>
              <Pressable style={[styles.button, styles.primaryButton]} onPress={handleSave}>
                <Text style={styles.primaryButtonText}>Save</Text>
              </Pressable>
            </View>
            <Text style={[styles.help, { marginTop: 14 }]}>
              Credentials are stored on this device (AsyncStorage). Use HTTPS for a remote server: HTTP Basic is
              encoded, not encrypted.
            </Text>
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}

export default function App() {
  const [settings, setSettings] = useState(defaults);
  const [settingsVisible, setSettingsVisible] = useState(false);
  const [text, setText] = useState("");
  const [language, setLanguage] = useState("auto");
  const [result, setResult] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const [status, setStatus] = useState(STATUS.unknown);
  const [copied, setCopied] = useState(false);
  const [speaking, setSpeaking] = useState(false);
  const [providerLabel, setProviderLabel] = useState("");

  useEffect(() => {
    let active = true;
    loadSettings().then((stored) => {
      if (!active) {
        return;
      }
      setSettings(stored);
      setLanguage(stored.language || "auto");
    });
    return () => {
      active = false;
    };
  }, []);

  const refreshHealth = useCallback(async (candidate = settings) => {
    try {
      const data = await health(candidate);
      setStatus(STATUS.online);
      setProviderLabel(data.translation?.provider ? `${data.translation.provider} / ${data.translation.model}` : "");
    } catch (err) {
      setStatus(STATUS.offline);
    }
  }, [settings]);

  useEffect(() => {
    refreshHealth(settings);
  }, [refreshHealth, settings]);

  const onSaved = (next) => {
    setSettings(next);
    setStatus(STATUS.unknown);
    setProviderLabel("");
    refreshHealth(next);
  };

  const handleTranslate = async () => {
    const source = text.trim();
    if (!source) {
      setError("Enter or paste some text first.");
      return;
    }
    setError(null);
    setResult(null);
    setCopied(false);
    setLoading(true);
    try {
      const data = await translate(settings, source, language);
      setResult(data);
      setStatus(STATUS.online);
      if (data.notice) {
        // The notice is displayed inside the result card; no alert needed.
      }
    } catch (err) {
      setError(err.message || String(err));
      if (err.code === "NETWORK_ERROR" || err.code === "TIMEOUT") {
        setStatus(STATUS.offline);
      }
    } finally {
      setLoading(false);
    }
  };

  const handleCopy = async () => {
    if (!result?.translation) {
      return;
    }
    await Clipboard.setStringAsync(result.translation);
    setCopied(true);
    setTimeout(() => setCopied(false), 1500);
  };

  const handleSpeak = async () => {
    if (!result?.translation) {
      return;
    }
    const speakingNow = await Speech.isSpeakingAsync();
    if (speakingNow) {
      await Speech.stop();
      setSpeaking(false);
      return;
    }
    setSpeaking(true);
    Speech.speak(result.translation, {
      language: "ar-MA",
      rate: 0.92,
      onDone: () => setSpeaking(false),
      onStopped: () => setSpeaking(false),
      onError: () => setSpeaking(false)
    });
  };

  const handleLanguage = (value) => {
    setLanguage(value);
    const next = { ...settings, language: value };
    setSettings(next);
    saveSettings(next).catch(() => {});
  };

  const statusLabel = useMemo(() => {
    if (status === STATUS.online) {
      return providerLabel ? `API online · ${providerLabel}` : "API online";
    }
    if (status === STATUS.offline) {
      return "API offline";
    }
    return "Checking API…";
  }, [status, providerLabel]);

  return (
    <SafeAreaView style={styles.safe}>
      <StatusBar barStyle="light-content" />
      <KeyboardAvoidingView
        style={styles.flex}
        behavior={Platform.OS === "ios" ? "padding" : undefined}
        keyboardVerticalOffset={24}
      >
        <ScrollView
          style={styles.flex}
          contentContainerStyle={styles.container}
          keyboardShouldPersistTaps="handled"
        >
          <View style={styles.header}>
            <View style={styles.brand}>
              <View style={styles.logo}>
                <Text style={styles.logoText}>د</Text>
              </View>
              <View>
                <Text style={styles.title}>Darija Translator</Text>
                <Text style={styles.subtitle}>English → Moroccan Arabic · LLM REST API</Text>
              </View>
            </View>
            <Pressable
              onPress={() => setSettingsVisible(true)}
              style={styles.settingsButton}
              accessibilityLabel="Open settings"
            >
              <Text style={styles.settingsIcon}>⚙</Text>
            </Pressable>
          </View>

          <View style={styles.statusRow}>
            <View style={[styles.statusDot, status === STATUS.online && styles.statusDotOnline]} />
            <Text style={styles.statusText}>{statusLabel}</Text>
            <Pressable onPress={() => refreshHealth(settings)} hitSlop={8}>
              <Text style={styles.refresh}>refresh</Text>
            </Pressable>
          </View>

          <View style={styles.card}>
            <Text style={styles.label}>Text to translate</Text>
            <TextInput
              style={styles.textArea}
              multiline
              value={text}
              onChangeText={(value) => {
                setText(value);
                if (error) {
                  setError(null);
                }
              }}
              placeholder="Type something or pick an example…"
              placeholderTextColor={colors.muted}
              textAlignVertical="top"
            />
            <Text style={styles.counter}>
              {[...text].length} character{[...text].length === 1 ? "" : "s"}
            </Text>

            <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.examplesRow}>
              {EXAMPLES.map((example) => (
                <Pressable
                  key={example}
                  style={styles.example}
                  onPress={() => {
                    setText(example);
                    setError(null);
                  }}
                >
                  <Text style={styles.exampleText}>{example}</Text>
                </Pressable>
              ))}
            </ScrollView>

            <Text style={styles.label}>Source language</Text>
            <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.languageRow}>
              {LANGUAGES.map((item) => {
                const active = language === item.value;
                return (
                  <Pressable
                    key={item.value}
                    style={[styles.languageChip, active && styles.languageChipActive]}
                    onPress={() => handleLanguage(item.value)}
                  >
                    <Text style={[styles.languageText, active && styles.languageTextActive]}>{item.label}</Text>
                  </Pressable>
                );
              })}
            </ScrollView>

            {error ? (
              <View style={styles.errorBox}>
                <Text style={styles.errorText}>{error}</Text>
                <Pressable onPress={() => setSettingsVisible(true)} hitSlop={6}>
                  <Text style={styles.errorLink}>Open settings</Text>
                </Pressable>
              </View>
            ) : null}

            <Pressable
              style={[styles.button, styles.primaryButton, loading && styles.buttonDisabled]}
              onPress={handleTranslate}
              disabled={loading}
              accessibilityLabel="Translate to Darija"
            >
              {loading ? (
                <View style={styles.loadingRow}>
                  <ActivityIndicator color="#fff" size="small" />
                  <Text style={[styles.primaryButtonText, { marginLeft: 10 }]}>Translating…</Text>
                </View>
              ) : (
                <Text style={styles.primaryButtonText}>Translate to Darija</Text>
              )}
            </Pressable>
          </View>

          <View style={[styles.card, styles.resultCard]}>
            <View style={styles.resultHeader}>
              <Text style={styles.resultLabel}>DARIJA</Text>
              <View style={styles.resultActions}>
                <Pressable
                  onPress={handleCopy}
                  disabled={!result?.translation}
                  style={[styles.smallButton, !result?.translation && styles.buttonDisabled]}
                >
                  <Text style={styles.smallButtonText}>{copied ? "Copied" : "Copy"}</Text>
                </Pressable>
                <Pressable
                  onPress={handleSpeak}
                  disabled={!result?.translation}
                  style={[styles.smallButton, !result?.translation && styles.buttonDisabled]}
                >
                  <Text style={styles.smallButtonText}>{speaking ? "Stop" : "Read aloud"}</Text>
                </Pressable>
              </View>
            </View>

            {result ? (
              <>
                <Text style={styles.translation}>{result.translation}</Text>
                <View style={styles.badges}>
                  <Badge good={!result.fallback}>{result.provider}</Badge>
                  <Badge>{result.model}</Badge>
                  <Badge good>{result.cached ? "cached" : `${result.latencyMs} ms`}</Badge>
                </View>
                {result.notice ? <Text style={styles.notice}>{result.notice}</Text> : null}
              </>
            ) : (
              <Text style={styles.placeholder}>
                The Darija translation will appear here. Select an example or type text, then press Translate.
              </Text>
            )}
          </View>

          <Text style={styles.footnote}>
            The mobile app authenticates with HTTP Basic. The provider API key never leaves the Java server.
            Use HTTPS outside your local network.
          </Text>
        </ScrollView>
      </KeyboardAvoidingView>

      <SettingsModal
        visible={settingsVisible}
        initial={settings}
        onClose={() => setSettingsVisible(false)}
        onSaved={onSaved}
      />
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: {
    flex: 1,
    backgroundColor: colors.bg
  },
  flex: {
    flex: 1
  },
  container: {
    paddingHorizontal: 18,
    paddingTop: Platform.OS === "android" ? (StatusBar.currentHeight || 0) + 14 : 14,
    paddingBottom: 40
  },
  header: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    marginBottom: 10
  },
  brand: {
    flexDirection: "row",
    alignItems: "center",
    flexShrink: 1
  },
  logo: {
    width: 46,
    height: 46,
    borderRadius: 14,
    marginRight: 12,
    alignItems: "center",
    justifyContent: "center",
    backgroundColor: colors.accent
  },
  logoText: {
    color: "#fff",
    fontSize: 27,
    fontWeight: "700"
  },
  title: {
    color: colors.text,
    fontSize: 20,
    fontWeight: "700",
    letterSpacing: -0.3
  },
  subtitle: {
    color: colors.muted,
    fontSize: 11,
    marginTop: 2
  },
  settingsButton: {
    width: 40,
    height: 40,
    borderRadius: 12,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: "rgba(255,255,255,0.05)",
    alignItems: "center",
    justifyContent: "center"
  },
  settingsIcon: {
    color: colors.muted,
    fontSize: 19
  },
  statusRow: {
    flexDirection: "row",
    alignItems: "center",
    marginBottom: 14,
    paddingHorizontal: 4
  },
  statusDot: {
    width: 8,
    height: 8,
    borderRadius: 4,
    backgroundColor: colors.danger,
    marginRight: 8
  },
  statusDotOnline: {
    backgroundColor: colors.accent2
  },
  statusText: {
    color: colors.muted,
    fontSize: 11,
    flex: 1
  },
  refresh: {
    color: colors.muted,
    fontSize: 11,
    textDecorationLine: "underline"
  },
  card: {
    backgroundColor: colors.panel,
    borderRadius: radius.card,
    borderWidth: 1,
    borderColor: colors.border,
    padding: 16,
    marginBottom: 14
  },
  label: {
    color: colors.muted,
    fontSize: 11,
    textTransform: "uppercase",
    letterSpacing: 0.8,
    marginBottom: 6,
    marginTop: 6
  },
  textArea: {
    minHeight: 120,
    maxHeight: 220,
    borderRadius: radius.input,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.input,
    color: colors.text,
    fontSize: 15,
    lineHeight: 22,
    paddingHorizontal: 12,
    paddingVertical: 12
  },
  counter: {
    color: colors.muted,
    fontSize: 10,
    textAlign: "right",
    marginTop: 5
  },
  examplesRow: {
    marginTop: 4,
    marginBottom: 8
  },
  example: {
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: "rgba(255,255,255,0.04)",
    borderRadius: radius.pill,
    paddingHorizontal: 11,
    paddingVertical: 7,
    marginRight: 8,
    maxWidth: 260
  },
  exampleText: {
    color: colors.muted,
    fontSize: 11
  },
  languageRow: {
    marginBottom: 8
  },
  languageChip: {
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: "rgba(255,255,255,0.04)",
    borderRadius: radius.pill,
    paddingHorizontal: 13,
    paddingVertical: 8,
    marginRight: 8
  },
  languageChipActive: {
    borderColor: colors.accent,
    backgroundColor: "rgba(124,108,255,0.18)"
  },
  languageText: {
    color: colors.muted,
    fontSize: 12
  },
  languageTextActive: {
    color: colors.text,
    fontWeight: "600"
  },
  errorBox: {
    borderWidth: 1,
    borderColor: "rgba(255,107,122,0.4)",
    backgroundColor: "rgba(255,107,122,0.08)",
    borderRadius: 12,
    padding: 12,
    marginTop: 10
  },
  errorText: {
    color: "#ffc2ca",
    fontSize: 12,
    lineHeight: 18
  },
  errorLink: {
    color: colors.danger,
    fontSize: 11,
    marginTop: 7,
    textDecorationLine: "underline"
  },
  button: {
    borderRadius: 14,
    paddingVertical: 14,
    alignItems: "center",
    justifyContent: "center",
    marginTop: 14
  },
  primaryButton: {
    backgroundColor: colors.accent
  },
  primaryButtonText: {
    color: "#fff",
    fontSize: 15,
    fontWeight: "700"
  },
  secondaryButton: {
    backgroundColor: "rgba(255,255,255,0.07)",
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 16
  },
  secondaryButtonText: {
    color: colors.muted,
    fontSize: 13,
    fontWeight: "600"
  },
  buttonDisabled: {
    opacity: 0.45
  },
  loadingRow: {
    flexDirection: "row",
    alignItems: "center"
  },
  resultCard: {
    minHeight: 190
  },
  resultHeader: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    marginBottom: 10
  },
  resultLabel: {
    color: colors.muted,
    fontSize: 10,
    letterSpacing: 1.4
  },
  resultActions: {
    flexDirection: "row"
  },
  smallButton: {
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: "rgba(255,255,255,0.05)",
    borderRadius: 999,
    paddingHorizontal: 11,
    paddingVertical: 6,
    marginLeft: 6
  },
  smallButtonText: {
    color: colors.muted,
    fontSize: 11
  },
  translation: {
    color: colors.text,
    fontSize: 26,
    lineHeight: 45,
    textAlign: "right",
    writingDirection: "rtl",
    minHeight: 92
  },
  placeholder: {
    color: colors.muted,
    fontSize: 13,
    lineHeight: 20,
    minHeight: 92
  },
  badges: {
    flexDirection: "row",
    flexWrap: "wrap",
    marginTop: 8
  },
  badge: {
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: "rgba(255,255,255,0.05)",
    borderRadius: 999,
    paddingHorizontal: 9,
    paddingVertical: 4,
    marginRight: 6,
    marginBottom: 4
  },
  badgeGood: {
    borderColor: "rgba(34,195,166,0.32)",
    backgroundColor: "rgba(34,195,166,0.07)"
  },
  badgeText: {
    color: colors.muted,
    fontSize: 10
  },
  badgeTextGood: {
    color: colors.accent2
  },
  notice: {
    color: colors.warning,
    fontSize: 11,
    lineHeight: 17,
    marginTop: 10,
    borderTopWidth: StyleSheet.hairlineWidth,
    borderTopColor: colors.border,
    paddingTop: 9
  },
  footnote: {
    color: colors.muted,
    fontSize: 10,
    lineHeight: 15,
    paddingHorizontal: 4
  },
  modalBackdrop: {
    flex: 1,
    backgroundColor: "rgba(0,0,0,0.6)",
    justifyContent: "flex-end"
  },
  modalCard: {
    backgroundColor: colors.panel,
    borderTopLeftRadius: 24,
    borderTopRightRadius: 24,
    padding: 20,
    maxHeight: "88%"
  },
  modalHeader: {
    flexDirection: "row",
    alignItems: "center",
    justifyContent: "space-between",
    marginBottom: 8
  },
  modalTitle: {
    color: colors.text,
    fontSize: 19,
    fontWeight: "700"
  },
  closeText: {
    color: colors.muted,
    fontSize: 18
  },
  modalActions: {
    flexDirection: "row",
    justifyContent: "flex-end",
    marginTop: 18
  },
  input: {
    borderRadius: radius.input,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.input,
    color: colors.text,
    fontSize: 14,
    paddingHorizontal: 12,
    paddingVertical: 11,
    marginBottom: 6
  },
  help: {
    color: colors.muted,
    fontSize: 10,
    lineHeight: 15,
    marginTop: 4
  },
  message: {
    borderRadius: 12,
    borderWidth: 1,
    padding: 10,
    marginTop: 12
  },
  messageOk: {
    borderColor: "rgba(34,195,166,0.35)",
    backgroundColor: "rgba(34,195,166,0.07)"
  },
  messageError: {
    borderColor: "rgba(255,107,122,0.4)",
    backgroundColor: "rgba(255,107,122,0.08)"
  },
  messageText: {
    color: "#ffc2ca",
    fontSize: 11,
    lineHeight: 16
  },
  messageTextOk: {
    color: colors.accent2
  }
});
