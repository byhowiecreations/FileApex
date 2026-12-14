const ext = globalThis.browser || globalThis.chrome;
const L = FileApexLogic;

async function readSettings() {
  try {
    const data = await ext.storage.local.get(["serverPort", "clickMode", "defaultDeviceId", "setupDone"]);
    return {
      port: L.sanitizePort(data.serverPort),
      mode: L.normalizeMode(data.clickMode),
      defaultDeviceId: data.defaultDeviceId || "",
      setupDone: data.setupDone === true
    };
  } catch (error) {
    console.error("FileApex extension settings:", error);
    return { port: L.DEFAULT_PORT, mode: "ask", defaultDeviceId: "", setupDone: false };
  }
}

let verifiedBase = null;

async function answers(port) {
  try {
    const response = await fetch(`http://127.0.0.1:${port}/api/v1/web/devices`, { signal: AbortSignal.timeout(1500) });
    return response.ok;
  } catch (_) {
    return false;
  }
}

const NATIVE_HOST = "com.fileapex.host";

/** The running app's port from the FileApex helper; null when the helper is not installed or the app is not running. */
async function portFromHost() {
  try {
    return L.hostPort(await ext.runtime.sendNativeMessage(NATIVE_HOST, { type: "port" }));
  } catch (_) {
    return null;
  }
}

/** The helper's port, else the saved one, else the old default; whichever answers is remembered, so the app moving its port is followed. */
async function getServerBaseUrl() {
  if (verifiedBase && await answers(verifiedBase.port)) return verifiedBase.url;
  verifiedBase = null;
  const { port } = await readSettings();
  const tried = L.candidatePorts(port, await portFromHost());
  for (const candidate of tried) {
    if (await answers(candidate)) {
      verifiedBase = { port: candidate, url: `http://127.0.0.1:${candidate}` };
      if (candidate !== port) await ext.storage.local.set({ serverPort: candidate });
      return verifiedBase.url;
    }
  }
  throw new Error(L.unreachableMessage(tried));
}

async function applyMode() {
  const { mode } = await readSettings();
  await ext.action.setPopup({ popup: L.popupFor(mode) });
}

const MENU_ROOT = "fileapex-root";
const MENU_OPEN_PARENT = "fileapex-open-parent";
const MENU_COPY_PARENT = "fileapex-copy-parent";
const MENU_POST_BULLETIN = "fileapex-post-bulletin";
const MENU_PASTE = "fileapex-paste";
const OPEN_PREFIX = "fileapex-open:";
const COPY_PREFIX = "fileapex-copy:";

async function notify(title, message) {
  try {
    await ext.notifications.create({
      type: "basic",
      iconUrl: "icons/icon-128.png",
      title,
      message
    });
  } catch (error) {
    console.error("FileApex extension notification:", error);
  }
}

async function flashBadge(ok) {
  try {
    await ext.action.setBadgeBackgroundColor({ color: ok ? "#0f766e" : "#b91c1c" });
    await ext.action.setBadgeText({ text: ok ? "OK" : "!" });
    setTimeout(() => {
      ext.action.setBadgeText({ text: "" });
    }, ok ? 2200 : 3200);
  } catch (_) {}
}

async function fetchDevices() {
  const baseUrl = await getServerBaseUrl();
  const response = await fetch(`${baseUrl}/api/v1/web/devices`);
  if (!response.ok) {
    throw new Error(`HTTP ${response.status}`);
  }
  const list = await response.json();
  return L.sendTargets(list);
}

async function postJson(path, body) {
  const baseUrl = await getServerBaseUrl();
  const response = await fetch(`${baseUrl}${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  });
  if (!response.ok) {
    const text = await response.text();
    throw new Error(text || `HTTP ${response.status}`);
  }
  return response.json().catch(() => ({}));
}

async function sendToDevice(targetDeviceId, text) {
  if (!targetDeviceId || !text) {
    throw new Error("Target device and text are required.");
  }
  return postJson("/api/v1/web/send-clipboard", { targetDeviceId, text });
}

async function postToBulletinBoard({ url = "", title = "", text = "" }) {
  if (!url && !title && !text) {
    throw new Error("Nothing selected to post.");
  }
  return postJson("/api/v1/web/post-bulletin", { url, title, text });
}

async function pasteClipboardIntoTab(tabId) {
  await ext.scripting.executeScript({
    target: { tabId },
    func: async () => {
      const text = await navigator.clipboard.readText();
      if (!text) return;
      const el = document.activeElement;
      if (!el) return;
      if ("value" in el && typeof el.selectionStart === "number") {
        const start = el.selectionStart;
        const end = el.selectionEnd || start;
        el.setRangeText(text, start, end, "end");
        el.dispatchEvent(new Event("input", { bubbles: true }));
      } else if (el.isContentEditable) {
        document.execCommand("insertText", false, text);
      }
    }
  });
}

let menuSignature = null;

async function rebuildContextMenus(known) {
  try {
    const devices = known || await fetchDevices().catch(() => []);
    const signature = L.menuSignature(devices);
    if (known && signature === menuSignature) return;
    menuSignature = signature;
    await ext.contextMenus.removeAll();
    ext.contextMenus.create({
      id: MENU_ROOT,
      title: "FileApex",
      contexts: ["page", "link", "selection", "editable"]
    });
    ext.contextMenus.create({
      id: MENU_OPEN_PARENT,
      parentId: MENU_ROOT,
      title: "Open on...",
      contexts: ["page", "link"]
    });
    ext.contextMenus.create({
      id: MENU_COPY_PARENT,
      parentId: MENU_ROOT,
      title: "Copy to clipboard on...",
      contexts: ["page", "link", "selection"]
    });
    ext.contextMenus.create({
      id: MENU_POST_BULLETIN,
      parentId: MENU_ROOT,
      title: "Post to Bulletin Board",
      contexts: ["page", "link", "selection"]
    });
    ext.contextMenus.create({
      id: MENU_PASTE,
      parentId: MENU_ROOT,
      title: "Paste",
      contexts: ["editable"]
    });

    if (devices.length === 0) {
      ext.contextMenus.create({
        id: "fileapex-no-devices-open",
        parentId: MENU_OPEN_PARENT,
        title: "Open FileApex to list devices",
        enabled: false,
        contexts: ["page", "link"]
      });
      ext.contextMenus.create({
        id: "fileapex-no-devices-copy",
        parentId: MENU_COPY_PARENT,
        title: "Open FileApex to list devices",
        enabled: false,
        contexts: ["page", "link", "selection"]
      });
      return;
    }
    for (const dev of devices) {
      const label = L.deviceLabel(dev);
      ext.contextMenus.create({
        id: `${OPEN_PREFIX}${dev.deviceId}`,
        parentId: MENU_OPEN_PARENT,
        title: label,
        contexts: ["page", "link"]
      });
      ext.contextMenus.create({
        id: `${COPY_PREFIX}${dev.deviceId}`,
        parentId: MENU_COPY_PARENT,
        title: label,
        contexts: ["page", "link", "selection"]
      });
    }
  } catch (error) {
    console.error("FileApex context menu build:", error);
  }
}

ext.runtime.onInstalled.addListener(async (details) => {
  rebuildContextMenus();
  await applyMode();
  const { setupDone } = await readSettings();
  if (L.shouldShowSetup({ reason: details.reason, previousVersion: details.previousVersion, setupDone })) {
    await ext.runtime.openOptionsPage();
  }
});
ext.runtime.onStartup.addListener(() => {
  rebuildContextMenus();
  applyMode();
});
ext.storage.onChanged.addListener(() => { applyMode(); });
applyMode();

ext.action.onClicked.addListener(async (tab) => {
  try {
    const settings = await readSettings();
    const plan = L.planClick(settings);
    if (plan.kind === "setup") {
      await ext.runtime.openOptionsPage();
      await notify("FileApex", "Choose a device in the FileApex settings first.");
      return;
    }
    if (!tab || !L.canSendUrl(tab.url)) {
      throw new Error("FileApex can only send regular web pages (http/https).");
    }
    if (plan.kind === "bulletin") {
      await postToBulletinBoard({ url: tab.url, title: tab.title || "" });
      await flashBadge(true);
      await notify("FileApex", "Posted to Bulletin Board.");
    } else if (plan.kind === "device") {
      await sendToDevice(plan.deviceId, tab.url);
      await flashBadge(true);
      await notify("FileApex", "Sent link to device.");
    }
  } catch (error) {
    await flashBadge(false);
    const msg = String(error && error.message ? error.message : error);
    await notify("FileApex", msg.includes("Failed to fetch") ? "Open the FileApex app first." : msg);
  }
});

ext.contextMenus.onClicked.addListener(async (info, tab) => {
  try {
    const id = String(info.menuItemId || "");
    if (id.startsWith(OPEN_PREFIX)) {
      const deviceId = id.slice(OPEN_PREFIX.length);
      const targetUrl = info.linkUrl || info.pageUrl || (tab && tab.url) || "";
      if (!L.canSendUrl(targetUrl)) throw new Error("Only http/https URLs can be opened.");
      await sendToDevice(deviceId, targetUrl);
      await flashBadge(true);
      await notify("FileApex", "Sent link to device.");
    } else if (id.startsWith(COPY_PREFIX)) {
      const deviceId = id.slice(COPY_PREFIX.length);
      const text = info.selectionText || info.linkUrl || info.pageUrl || (tab && tab.url) || "";
      await sendToDevice(deviceId, text);
      await flashBadge(true);
      await notify("FileApex", "Copied to device clipboard.");
    } else if (id === MENU_POST_BULLETIN) {
      await postToBulletinBoard({
        url: info.linkUrl || (tab && tab.url) || "",
        title: (tab && tab.title) || "",
        text: info.selectionText || ""
      });
      await flashBadge(true);
      await notify("FileApex", "Posted to Bulletin Board.");
    } else if (id === MENU_PASTE && tab && tab.id != null) {
      await pasteClipboardIntoTab(tab.id);
    }
  } catch (error) {
    await flashBadge(false);
    const msg = String(error && error.message ? error.message : error);
    await notify("FileApex", msg.includes("Failed to fetch") ? "Open the FileApex app first." : msg);
  }
});

ext.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  (async () => {
    try {
      if (message && message.type === "getDevices") {
        const devices = await fetchDevices();
        rebuildContextMenus(devices);
        sendResponse({ ok: true, devices });
      } else if (message && message.type === "sendToDevice") {
        const result = await sendToDevice(message.deviceId, message.text);
        await flashBadge(true);
        await notify("FileApex", L.noticeFor("device", null));
        sendResponse({ ok: true, result });
      } else if (message && message.type === "postBulletin") {
        await postToBulletinBoard(message.payload || {});
        await flashBadge(true);
        await notify("FileApex", L.noticeFor("bulletin", null));
        sendResponse({ ok: true });
      } else {
        sendResponse({ ok: false, error: "unknown_action" });
      }
    } catch (error) {
      await flashBadge(false);
      const msg = String(error && error.message ? error.message : error);
      if (message && (message.type === "sendToDevice" || message.type === "postBulletin")) {
        await notify("FileApex", L.noticeFor(message.type === "postBulletin" ? "bulletin" : "device", msg));
      }
      sendResponse({ ok: false, error: msg });
    }
  })();
  return true;
});
