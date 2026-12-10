import AsyncStorage from "@react-native-async-storage/async-storage";

import { defaultBaseUrl } from "./config";

const KEY = "darija.settings.v1";

export function defaults() {
  return {
    baseUrl: defaultBaseUrl(),
    username: "darija",
    password: "darija123",
    language: "auto"
  };
}

export async function loadSettings() {
  try {
    const raw = await AsyncStorage.getItem(KEY);
    if (!raw) {
      return defaults();
    }
    const stored = JSON.parse(raw);
    return { ...defaults(), ...(stored && typeof stored === "object" ? stored : {}) };
  } catch (error) {
    return defaults();
  }
}

export async function saveSettings(settings) {
  await AsyncStorage.setItem(KEY, JSON.stringify(settings));
}
