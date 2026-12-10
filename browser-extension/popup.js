const ext = globalThis.browser || globalThis.chrome;
const L = FileApexLogic;

const deviceSelect = document.getElementById("device");
const statusEl = document.getElementById("status");
const btnBulletin = document.getElementById("postBulletin");
const btnSend = document.getElementById("sendToDevice");

function setStatus(text, isError = false) {
  statusEl.textContent = text;
  statusEl.style.color = isError ? "#fca5a5" : "#5eead4";
}

function setEnabled(bulletin, device) {
  btnBulletin.disabled = !bulletin;
  btnSend.disabled = !device;
  deviceSelect.disabled = !device;
}

async function activeTab() {
  const tabs = await ext.tabs.query({ active: true, currentWindow: true });
  return tabs[0] || null;
}

async function init() {
  setEnabled(false, false);
  try {
    const resp = await ext.runtime.sendMessage({ type: "getDevices" });
    if (!resp || !resp.ok) throw new Error((resp && resp.error) || "offline");
    const stored = await ext.storage.local.get(["defaultDeviceId", "lastDeviceId"]);
    const devices = resp.devices || [];
    deviceSelect.innerHTML = "";
    for (const device of devices) {
      const option = document.createElement("option");
      option.value = device.deviceId;
      option.textContent = L.deviceLabel(device);
      deviceSelect.appendChild(option);
    }
    if (devices.length === 0) {
      const option = document.createElement("option");
      option.textContent = "No online or paired devices";
      deviceSelect.appendChild(option);
    } else {
      deviceSelect.value = L.pickInitialDevice(devices, stored.defaultDeviceId, stored.lastDeviceId);
    }
    setEnabled(true, devices.length > 0);
    setStatus("");
  } catch (_) {
    setEnabled(false, false);
    setStatus("Open the FileApex desktop app first.", true);
  }
}

deviceSelect.addEventListener("change", () => {
  if (deviceSelect.value) ext.storage.local.set({ lastDeviceId: deviceSelect.value });
});

btnBulletin.addEventListener("click", async () => {
  const tab = await activeTab();
  if (!tab || !L.canSendUrl(tab.url)) {
    setStatus("Only http/https pages can be sent.", true);
    return;
  }
  ext.runtime.sendMessage({ type: "postBulletin", payload: { url: tab.url, title: tab.title || "" } }).catch(() => {});
  window.close();
});

btnSend.addEventListener("click", async () => {
  const tab = await activeTab();
  const deviceId = deviceSelect.value;
  if (!deviceId) {
    setStatus("Select a device.", true);
    return;
  }
  if (!tab || !L.canSendUrl(tab.url)) {
    setStatus("Only http/https pages can be sent.", true);
    return;
  }
  await ext.storage.local.set({ lastDeviceId: deviceId });
  ext.runtime.sendMessage({ type: "sendToDevice", deviceId, text: tab.url }).catch(() => {});
  window.close();
});

document.getElementById("openSettings").addEventListener("click", () => {
  ext.runtime.openOptionsPage();
  window.close();
});

init();
