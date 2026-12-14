const test = require("node:test");
const assert = require("node:assert/strict");
const logic = require("../logic.js");

test("compareVersions orders numeric parts, not text", () => {
  assert.equal(logic.compareVersions("1.0.9", "1.0.10"), -1);
  assert.equal(logic.compareVersions("1.0.10", "1.0.9"), 1);
  assert.equal(logic.compareVersions("1.0.10", "1.0.10"), 0);
  assert.equal(logic.compareVersions("1.1", "1.0.10"), 1);
  assert.equal(logic.compareVersions("1.0", "1.0.0"), 0);
});

test("setup page opens on a fresh install", () => {
  assert.equal(logic.shouldShowSetup({ reason: "install", previousVersion: "", setupDone: false }), true);
});

test("setup page opens once when updating from before 1.0.11", () => {
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.0.10", setupDone: false }), true);
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.0.9", setupDone: false }), true);
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.0.7", setupDone: false }), true);
});

test("setup page never opens on later updates", () => {
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.0.11", setupDone: false }), false);
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.0.12", setupDone: false }), false);
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.1.0", setupDone: false }), false);
});

test("setup page does not repeat once it was completed", () => {
  assert.equal(logic.shouldShowSetup({ reason: "install", previousVersion: "", setupDone: true }), false);
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "1.0.9", setupDone: true }), false);
});

test("setup page ignores other install reasons", () => {
  assert.equal(logic.shouldShowSetup({ reason: "browser_update", previousVersion: "", setupDone: false }), false);
  assert.equal(logic.shouldShowSetup({ reason: "update", previousVersion: "", setupDone: false }), true);
});

test("normalizeMode keeps the three modes and falls back to ask", () => {
  assert.equal(logic.normalizeMode("bulletin"), "bulletin");
  assert.equal(logic.normalizeMode("device"), "device");
  assert.equal(logic.normalizeMode("ask"), "ask");
  assert.equal(logic.normalizeMode(undefined), "ask");
  assert.equal(logic.normalizeMode("nonsense"), "ask");
});

test("popupFor shows the popup only in ask mode", () => {
  assert.equal(logic.popupFor("ask"), "popup.html");
  assert.equal(logic.popupFor("bulletin"), "");
  assert.equal(logic.popupFor("device"), "");
  assert.equal(logic.popupFor("junk"), "popup.html");
});

test("planClick posts to the board in bulletin mode", () => {
  assert.deepEqual(logic.planClick({ mode: "bulletin", defaultDeviceId: "d1" }), { kind: "bulletin" });
});

test("planClick sends to the saved device in device mode", () => {
  assert.deepEqual(logic.planClick({ mode: "device", defaultDeviceId: "d1" }), { kind: "device", deviceId: "d1" });
});

test("planClick asks for setup when device mode has no device", () => {
  assert.deepEqual(logic.planClick({ mode: "device", defaultDeviceId: "" }), { kind: "setup" });
  assert.deepEqual(logic.planClick({ mode: "device" }), { kind: "setup" });
});

test("planClick leaves ask mode to the popup", () => {
  assert.deepEqual(logic.planClick({ mode: "ask", defaultDeviceId: "d1" }), { kind: "popup" });
});

test("pickInitialDevice prefers the last used device, then the saved one, then the first", () => {
  const devices = [{ deviceId: "a" }, { deviceId: "b" }, { deviceId: "c" }];
  assert.equal(logic.pickInitialDevice(devices, "b", "c"), "c");
  assert.equal(logic.pickInitialDevice(devices, "b", "x"), "b");
  assert.equal(logic.pickInitialDevice(devices, "x", "c"), "c");
  assert.equal(logic.pickInitialDevice(devices, "", ""), "a");
  assert.equal(logic.pickInitialDevice([], "b", "c"), "");
});

test("canSendUrl accepts only http and https", () => {
  assert.equal(logic.canSendUrl("https://example.com/a"), true);
  assert.equal(logic.canSendUrl("http://example.com"), true);
  assert.equal(logic.canSendUrl("about:blank"), false);
  assert.equal(logic.canSendUrl("file:///etc/passwd"), false);
  assert.equal(logic.canSendUrl(undefined), false);
});

test("sanitizePort keeps a valid port and falls back to 8080", () => {
  assert.equal(logic.sanitizePort("9090"), 9090);
  assert.equal(logic.sanitizePort(0), 8080);
  assert.equal(logic.sanitizePort(70000), 8080);
  assert.equal(logic.sanitizePort("abc"), 8080);
  assert.equal(logic.sanitizePort(undefined), 8080);
});

test("deviceLabel falls back to the id", () => {
  assert.equal(logic.deviceLabel({ deviceId: "x", deviceName: "Phone" }), "Phone");
  assert.equal(logic.deviceLabel({ deviceId: "x", deviceName: "" }), "x");
});

test("noticeFor words the result of a send or a post", () => {
  assert.equal(logic.noticeFor("device", null), "Sent link to device.");
  assert.equal(logic.noticeFor("bulletin", null), "Posted to Bulletin Board.");
  assert.equal(logic.noticeFor("device", "Failed to fetch"), "Open the FileApex app first.");
  assert.equal(logic.noticeFor("bulletin", "NetworkError when attempting to fetch resource."), "Open the FileApex app first.");
  assert.equal(logic.noticeFor("device", "Device not found"), "Device not found");
  assert.equal(logic.noticeFor("device", ""), "Send failed.");
  assert.equal(logic.noticeFor("bulletin", ""), "Post failed.");
});

test("sendTargets drops Docker nodes and keeps everything else", () => {
  const list = [{ deviceId: "a", docker: false }, { deviceId: "b", docker: true }, { deviceId: "c" }];
  assert.deepEqual(logic.sendTargets(list).map((d) => d.deviceId), ["a", "c"]);
  assert.deepEqual(logic.sendTargets(null), []);
});

test("deviceLabel marks only devices the app reports offline", () => {
  assert.equal(logic.deviceLabel({ deviceId: "x", deviceName: "Fold", online: false }), "Fold (offline)");
  assert.equal(logic.deviceLabel({ deviceId: "x", deviceName: "Fold", online: true }), "Fold");
  assert.equal(logic.deviceLabel({ deviceId: "x", deviceName: "Fold" }), "Fold");
});

test("menuSignature changes only when ids, names or status change", () => {
  const a = [{ deviceId: "1", deviceName: "A", online: true }];
  assert.equal(logic.menuSignature(a), logic.menuSignature([{ deviceId: "1", deviceName: "A", online: true }]));
  assert.notEqual(logic.menuSignature(a), logic.menuSignature([{ deviceId: "1", deviceName: "A", online: false }]));
  assert.notEqual(logic.menuSignature(a), logic.menuSignature([]));
});

test("candidatePorts tries the saved port first, then the old default once", () => {
  assert.deepEqual(logic.candidatePorts(9090), [9090, 8080]);
  assert.deepEqual(logic.candidatePorts("24680"), [24680, 8080]);
  assert.deepEqual(logic.candidatePorts(8080), [8080]);
  assert.deepEqual(logic.candidatePorts(undefined), [8080]);
  assert.deepEqual(logic.candidatePorts("abc"), [8080]);
});

test("parsePortInput treats blank as automatic and rejects anything that is not a port", () => {
  assert.deepEqual(logic.parsePortInput(""), { ok: true, port: null });
  assert.deepEqual(logic.parsePortInput("   "), { ok: true, port: null });
  assert.deepEqual(logic.parsePortInput(" 24680 "), { ok: true, port: 24680 });
  assert.deepEqual(logic.parsePortInput("1024"), { ok: true, port: 1024 });
  assert.equal(logic.parsePortInput("80").ok, false);
  assert.equal(logic.parsePortInput("70000").ok, false);
  assert.equal(logic.parsePortInput("12ab").ok, false);
  assert.equal(logic.parsePortInput("12.5").ok, false);
});

test("unreachableMessage names the port that was tried and where to find the right one", () => {
  const message = logic.unreachableMessage([24680, 8080]);
  assert.match(message, /24680/);
  assert.match(message, /Share port/);
  assert.doesNotMatch(message, /undefined/);
});

test("hostPort accepts only a well formed port reply from the native host", () => {
  assert.equal(logic.hostPort({ port: 24680 }), 24680);
  assert.equal(logic.hostPort({ port: "24680" }), null);
  assert.equal(logic.hostPort({ port: 80 }), null);
  assert.equal(logic.hostPort({ port: 70000 }), null);
  assert.equal(logic.hostPort({ port: 24680.5 }), null);
  assert.equal(logic.hostPort({ error: "no app" }), null);
  assert.equal(logic.hostPort(null), null);
  assert.equal(logic.hostPort(undefined), null);
  assert.equal(logic.hostPort("24680"), null);
});

test("candidatePorts puts the port the host reported first, then the saved one, then 8080, each once", () => {
  assert.deepEqual(logic.candidatePorts(9090, 24680), [24680, 9090, 8080]);
  assert.deepEqual(logic.candidatePorts(24680, 24680), [24680, 8080]);
  assert.deepEqual(logic.candidatePorts(8080, 24680), [24680, 8080]);
  assert.deepEqual(logic.candidatePorts(9090, null), [9090, 8080]);
  assert.deepEqual(logic.candidatePorts(undefined, 8080), [8080]);
});

test("the unreachable message points at the app, not at typing a port, when the host is installed", () => {
  assert.match(logic.unreachableMessage([8080]), /FileApex did not answer on port 8080/);
});
