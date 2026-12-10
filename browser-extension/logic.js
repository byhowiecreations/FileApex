const FileApexLogic = (() => {
  const DEFAULT_PORT = 8080;
  const SETUP_VERSION = "1.0.11";
  const MODES = ["bulletin", "device", "ask"];

  function compareVersions(a, b) {
    const left = String(a || "").split(".").map((part) => Number.parseInt(part, 10) || 0);
    const right = String(b || "").split(".").map((part) => Number.parseInt(part, 10) || 0);
    for (let i = 0; i < Math.max(left.length, right.length); i++) {
      const diff = (left[i] || 0) - (right[i] || 0);
      if (diff !== 0) return diff < 0 ? -1 : 1;
    }
    return 0;
  }

  function shouldShowSetup({ reason, previousVersion, setupDone }) {
    if (setupDone) return false;
    if (reason === "install") return true;
    if (reason === "update") return compareVersions(previousVersion, SETUP_VERSION) < 0;
    return false;
  }

  function normalizeMode(raw) {
    return MODES.includes(raw) ? raw : "ask";
  }

  function popupFor(mode) {
    return normalizeMode(mode) === "ask" ? "popup.html" : "";
  }

  function planClick({ mode, defaultDeviceId }) {
    switch (normalizeMode(mode)) {
      case "bulletin":
        return { kind: "bulletin" };
      case "device":
        return defaultDeviceId ? { kind: "device", deviceId: defaultDeviceId } : { kind: "setup" };
      default:
        return { kind: "popup" };
    }
  }

  function pickInitialDevice(devices, defaultDeviceId, lastDeviceId) {
    const ids = devices.map((device) => device.deviceId);
    if (ids.includes(lastDeviceId)) return lastDeviceId;
    if (ids.includes(defaultDeviceId)) return defaultDeviceId;
    return ids[0] || "";
  }

  function canSendUrl(url) {
    return typeof url === "string" && (url.startsWith("http://") || url.startsWith("https://"));
  }

  function sanitizePort(raw) {
    const num = Number.parseInt(String(raw == null ? "" : raw).trim(), 10);
    return Number.isInteger(num) && num >= 1 && num <= 65535 ? num : DEFAULT_PORT;
  }

  function deviceLabel(device) {
    const name = device.deviceName || device.deviceId;
    return device.online === false ? `${name} (offline)` : name;
  }

  function sendTargets(devices) {
    return Array.isArray(devices) ? devices.filter((device) => device.docker !== true) : [];
  }

  function menuSignature(devices) {
    return JSON.stringify(devices.map((device) => [device.deviceId, device.deviceName || "", device.online !== false]));
  }

  function noticeFor(kind, error) {
    if (error === "") return kind === "bulletin" ? "Post failed." : "Send failed.";
    if (!error) return kind === "bulletin" ? "Posted to Bulletin Board." : "Sent link to device.";
    if (error.includes("Failed to fetch") || error.includes("NetworkError")) return "Open the FileApex app first.";
    return error;
  }

  return {
    DEFAULT_PORT,
    SETUP_VERSION,
    compareVersions,
    shouldShowSetup,
    normalizeMode,
    popupFor,
    planClick,
    pickInitialDevice,
    canSendUrl,
    sanitizePort,
    deviceLabel,
    sendTargets,
    menuSignature,
    noticeFor,
  };
})();

if (typeof module !== "undefined") module.exports = FileApexLogic;
