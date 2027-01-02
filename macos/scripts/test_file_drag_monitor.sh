#!/usr/bin/env bash
# Compiles FileDragMonitor.swift with its checks and runs them. Needs swiftc (macOS only).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
swiftc -parse-as-library -o "$OUT/file-drag-monitor-test" "$ROOT/macos/Tray/FileDragMonitor.swift" "$ROOT/macos/scripts/FileDragMonitorTests.swift"
"$OUT/file-drag-monitor-test"
