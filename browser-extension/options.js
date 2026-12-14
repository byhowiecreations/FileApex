const ext = globalThis.browser || globalThis.chrome;
const L = FileApexLogic;

const deviceSelect = document.getElementById("device");
const portInput = document.getElementById("port");
const statusEl = document.getElementById("status");
const radios = Array.from(document.querySelectorAll('input[name="mode"]'));

function setStatus(text, isError = false) {
  statusEl.textContent = text;
  statusEl.style.color = isError ? "#fca5a5" : "#5eead4";
}

function selectedMode() {
  const checked = radios.find((radio) => radio.checked);
  return checked ? checked.value : "ask";
}

function syncDeviceField() {
  deviceSelect.disabled = selectedMode() !== "device" || deviceSelect.options.length === 0 || !deviceSelect.options[0].value;
}

async function loadDevices(savedId) {
  deviceSelect.innerHTML = "";
  try {
    const resp = await ext.runtime.sendMessage({ type: "getDevices" });
    if (!resp || !resp.ok) throw new Error((resp && resp.error) || "offline");
    for (const device of resp.devices || []) {
      const option = document.createElement("option");
      option.value = device.deviceId;
      option.textContent = L.deviceLabel(device);
      deviceSelect.appendChild(option);
    }
    if (savedId && !Array.from(deviceSelect.options).some((option) => option.value === savedId)) {
      const option = document.createElement("option");
      option.value = savedId;
      option.textContent = `${savedId} (not available now)`;
      deviceSelect.appendChild(option);
    }
    if (deviceSelect.options.length === 0) throw new Error("none");
    deviceSelect.value = L.pickInitialDevice(Array.from(deviceSelect.options).map((o) => ({ deviceId: o.value })), savedId, "");
  } catch (_) {
    deviceSelect.innerHTML = "";
    const option = document.createElement("option");
    option.value = "";
    option.textContent = "Open the FileApex desktop app to list devices";
    deviceSelect.appendChild(option);
  }
  syncDeviceField();
}

async function init() {
  const stored = await ext.storage.local.get(["clickMode", "defaultDeviceId", "serverPort"]);
  portInput.value = stored.serverPort ? String(stored.serverPort) : "";
  const mode = L.normalizeMode(stored.clickMode);
  radios.forEach((radio) => { radio.checked = radio.value === mode; radio.addEventListener("change", syncDeviceField); });
  await loadDevices(stored.defaultDeviceId || "");
}

document.getElementById("save").addEventListener("click", async () => {
  const mode = selectedMode();
  const deviceId = deviceSelect.value;
  if (mode === "device" && !deviceId) {
    setStatus("Choose a device first. Open the FileApex desktop app so it can be listed.", true);
    return;
  }
  const parsed = L.parsePortInput(portInput.value);
  if (!parsed.ok) {
    setStatus("Enter the port number shown in FileApex under Settings, Share port, or leave it empty.", true);
    return;
  }
  if (parsed.port === null) await ext.storage.local.remove("serverPort");
  const values = { clickMode: mode, setupDone: true };
  if (parsed.port !== null) values.serverPort = parsed.port;
  if (deviceId) values.defaultDeviceId = deviceId;
  await ext.storage.local.set(values);
  setStatus("Saved.");
});

init();
