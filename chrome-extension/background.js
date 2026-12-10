/**
 * Darija Translator - MV3 service worker.
 *
 * Responsibilities:
 *  - Create the "Translate selection into Darija" context menu item.
 *  - Open the side panel and hand the selected text to it (the panel auto-translates).
 *  - Support the Ctrl+Shift+Y / Command+Shift+Y keyboard shortcut.
 */

const MENU_ID = "darija-translate-selection";
const PENDING_KEY = "pendingSelection";

async function configureSidePanel() {
  try {
    await chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true });
  } catch (error) {
    console.warn("Unable to configure side panel behavior", error);
  }
}

function createContextMenu() {
  chrome.contextMenus.removeAll(() => {
    chrome.contextMenus.create({
      id: MENU_ID,
      title: 'Translate "%s" into Darija',
      contexts: ["selection"]
    });
  });
}

chrome.runtime.onInstalled.addListener(() => {
  configureSidePanel();
  createContextMenu();
});

chrome.runtime.onStartup.addListener(() => {
  configureSidePanel();
});

// Also run at worker startup, in case the extension was re-enabled without an install event.
configureSidePanel();

/**
 * Read the exact selection from the page and copy it to the clipboard in the page context.
 * The context menu's info.selectionText is used as a fallback (it is not available in iframes).
 */
async function readAndCopySelection(tabId) {
  if (!tabId) {
    return "";
  }
  try {
    const [result] = await chrome.scripting.executeScript({
      target: { tabId },
      func: () => {
        const text = String(window.getSelection() || "").trim();
        if (text && navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(text).catch(() => {
            // The page may not be focused or may refuse clipboard access; the panel still receives the text.
          });
        }
        return text;
      }
    });
    return String(result?.result || "").trim();
  } catch (error) {
    console.warn("Unable to read the page selection", error);
    return "";
  }
}

async function openPanelForWindow(windowId) {
  if (typeof windowId !== "number") {
    return;
  }
  try {
    await chrome.sidePanel.open({ windowId });
  } catch (error) {
    console.warn("Unable to open the side panel", error);
  }
}

async function deliverSelection(text) {
  const clean = String(text || "").trim();
  if (!clean) {
    return;
  }
  const payload = { text: clean, createdAt: Date.now() };
  try {
    await chrome.storage.session.set({ [PENDING_KEY]: payload });
  } catch (error) {
    console.warn("Unable to persist the pending selection", error);
  }
  // If the panel is already open, this message updates it instantly. A panel that is still loading picks the
  // selection up from storage.session (initial read or storage.onChanged), so the order does not matter.
  chrome.runtime.sendMessage({ type: "DARIJA_SELECTION", ...payload }).catch(() => {
    // No receiver is fine: the panel reads the pending selection from storage.
  });
}

chrome.contextMenus.onClicked.addListener((info, tab) => {
  if (info.menuItemId !== MENU_ID) {
    return;
  }
  // Open the panel before awaiting anything: Chrome requires a user gesture, and awaiting an extension API can
  // consume it. The selection is delivered through storage.session and a runtime message afterwards.
  openPanelForWindow(tab?.windowId);
  readAndCopySelection(tab?.id)
    .then((pageSelection) => deliverSelection(pageSelection || info.selectionText))
    .catch((error) => console.warn("Unable to deliver the selection", error));
});

chrome.commands.onCommand.addListener((command) => {
  if (command !== "open-panel") {
    return;
  }
  chrome.tabs.query({ active: true, lastFocusedWindow: true })
    .then(([tab]) => {
      if (!tab?.windowId) {
        return;
      }
      openPanelForWindow(tab.windowId);
      return readAndCopySelection(tab.id).then((selection) => deliverSelection(selection));
    })
    .catch((error) => console.warn("Unable to open the side panel", error));
});
