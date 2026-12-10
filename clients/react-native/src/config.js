import Constants from "expo-constants";
import { Platform } from "react-native";

/**
 * In Expo Go the backend usually runs on the same computer as the Metro bundler.
 * hostUri looks like "192.168.1.20:8081", so the Java API is normally on port 8080 of that same host.
 * Android emulators can also use 10.0.2.2, and iOS simulators use localhost.
 */
export function defaultBaseUrl() {
  const hostUri =
    Constants.expoConfig?.hostUri ||
    Constants.manifest2?.extra?.expoGo?.debuggerHost ||
    Constants.manifest?.debuggerHost ||
    "";
  const host = String(hostUri).split(":")[0];
  if (host && host !== "localhost" && host !== "127.0.0.1") {
    return `http://${host}:8080`;
  }
  if (Platform.OS === "android") {
    return "http://10.0.2.2:8080";
  }
  return "http://localhost:8080";
}

export const LANGUAGES = [
  { label: "Auto", value: "auto" },
  { label: "English", value: "English" },
  { label: "French", value: "French" },
  { label: "Spanish", value: "Spanish" },
  { label: "Arabic", value: "Arabic" },
  { label: "German", value: "German" }
];

export const EXAMPLES = [
  "Good morning! How are you?",
  "I want to buy a ticket to Marrakech.",
  "Where is the train station?",
  "Thank you very much, my friend.",
  "I love Morocco."
];
