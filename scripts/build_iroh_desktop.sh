#!/usr/bin/env bash
# Rebuild the desktop natives of computer.iroh:iroh 1.2.0 on aws-lc-rs (hybrid X25519MLKEM768, X25519 fallback).
# Same iroh-ffi source as the published jar (tag v1.2.0); only the TLS provider changes, so the Kotlin side stays as is.
#
# usage: build_iroh_desktop.sh mac | linux-x64 | windows | jar | sync
#   mac      built natively on this Mac (Apple Silicon); every freshly built program may raise a Gatekeeper prompt
#   linux-x64  built in a Debian 12 container (glibc 2.36, so the library loads on older distributions too)
#   windows  patched source is copied to the Windows PC and built there with MSVC (machines.env WIN_HOST)
# Output: $FILEAPEX_IROH_NATIVES/<jar folder>/<library>, default ~/.fileapex/desktop-natives
#   jar   puts those libraries into a copy of the published jar (Linux arm64 stays n0's; no Linux arm64 release; macOS Intel has no library) as computer.iroh:iroh:1.2.0-pq in
#         ~/.fileapex/maven, which settings.gradle.kts picks up
#   sync  copies that folder to the Windows PC and the Ubuntu VM, which package without building Rust
# Each library is checked with iroh_check_lib.py (aws-lc-rs present, ring absent) before it is kept.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/iroh_source.sh"
[ -f "$HOME/.config/fileapex/machines.env" ] && . "$HOME/.config/fileapex/machines.env"

TAG=v1.2.0
SRC="${FILEAPEX_IROH_SRC:-$HOME/iroh-ffi-build/iroh-ffi}"
WORK="$(dirname "$SRC")/work"
OUT="${FILEAPEX_IROH_NATIVES:-$HOME/.fileapex/desktop-natives}"
WIN_KEY="${LIN_KEY:-$HOME/.ssh/id_ed25519_winbuild}"
WIN_REMOTE="${WIN_REMOTE_WORK:-C:/Users/cliff/iroh-ffi-build/work/windows}"
MAVEN="${FILEAPEX_MAVEN:-$HOME/.fileapex/maven}"

copy_source() { # $1 = work folder name
  iroh_checkout
  rm -rf "$WORK/$1" && mkdir -p "$WORK/$1"
  rsync -a --exclude .git --exclude target --exclude android-jniLibs --exclude patches "$SRC/" "$WORK/$1/"
}

build_linux() { # $1 = amd64|arm64, $2 = rust triple, $3 = jar folder
  copy_source "linux-$1"
  mkdir -p "$OUT/$3"
  docker run --rm --platform "linux/$1" \
    -v "$WORK/linux-$1:/src" -v "$HERE/iroh_aws_lc_patch.py:/patch.py:ro" -v "$OUT/$3:/out" -v "iroh-desktop-cache-$1:/cache" \
    -e CARGO_HOME=/cache/cargo-home -e CARGO_TARGET_DIR=/cache/target -w /src rust:1.99-bookworm bash -euo pipefail -c "
      apt-get update -qq && apt-get install -y -qq cmake clang >/dev/null
      python3 /patch.py /src $2
      cargo build --release --lib -p iroh-ffi --locked
      cp /cache/target/release/libiroh_ffi.so /out/libiroh_ffi.so
      echo \"newest glibc symbol: \$(objdump -T /out/libiroh_ffi.so | grep -o 'GLIBC_[0-9.]*' | sort -uV | tail -1)\""
  python3 -I "$HERE/iroh_check_lib.py" "$OUT/$3/libiroh_ffi.so"
}

build_mac() {
  copy_source mac
  python3 "$HERE/iroh_aws_lc_patch.py" "$WORK/mac" aarch64-apple-darwin
  (cd "$WORK/mac" && CARGO_TARGET_DIR="$(dirname "$SRC")/target-mac" cargo build --release --lib -p iroh-ffi --locked)
  mkdir -p "$OUT/darwin-aarch64"
  cp "$(dirname "$SRC")/target-mac/release/libiroh_ffi.dylib" "$OUT/darwin-aarch64/libiroh_ffi.dylib"
  python3 -I "$HERE/iroh_check_lib.py" "$OUT/darwin-aarch64/libiroh_ffi.dylib"
}

build_windows() {
  copy_source windows
  docker run --rm --platform linux/arm64 \
    -v "$WORK/windows:/src" -v "$HERE/iroh_aws_lc_patch.py:/patch.py:ro" -v iroh-desktop-cache-arm64:/cache \
    -e CARGO_HOME=/cache/cargo-home -w /src rust:1.99-bookworm python3 /patch.py /src x86_64-pc-windows-msvc
  local ps="$WORK/build-windows.ps1"
  cat > "$ps" <<PS
\$ErrorActionPreference = 'Stop'
Set-Location '$WIN_REMOTE'
cargo build --release --lib -p iroh-ffi --locked
if (\$LASTEXITCODE -ne 0) { exit \$LASTEXITCODE }
PS
  ssh -i "$WIN_KEY" "$WIN_HOST" "if (Test-Path '$WIN_REMOTE') { Remove-Item -Recurse -Force '$WIN_REMOTE' }; New-Item -ItemType Directory -Force '$WIN_REMOTE' | Out-Null"
  tar -C "$WORK/windows" -cf - . | ssh -i "$WIN_KEY" "$WIN_HOST" "tar -xf - -C '$WIN_REMOTE'"
  scp -i "$WIN_KEY" -q "$ps" "$WIN_HOST:iroh-build-windows.ps1"
  ssh -i "$WIN_KEY" "$WIN_HOST" "powershell -NoProfile -ExecutionPolicy Bypass -File iroh-build-windows.ps1; Remove-Item iroh-build-windows.ps1"
  mkdir -p "$OUT/win32-x86-64"
  scp -i "$WIN_KEY" -q "$WIN_HOST:$WIN_REMOTE/target/release/iroh_ffi.dll" "$OUT/win32-x86-64/iroh_ffi.dll"
  python3 -I "$HERE/iroh_check_lib.py" "$OUT/win32-x86-64/iroh_ffi.dll"
}

build_jar() {
  local dest="$MAVEN/computer/iroh/iroh/1.2.0-pq" central="https://repo1.maven.org/maven2/computer/iroh/iroh/1.2.0" work
  work="$(mktemp -d)"; trap 'rm -rf "$work"' RETURN
  curl -sSfL -o "$work/orig.jar" "$central/iroh-1.2.0.jar"
  curl -sSfL -o "$work/orig.pom" "$central/iroh-1.2.0.pom"
  mkdir -p "$dest"
  python3 -I - "$work/orig.jar" "$dest/iroh-1.2.0-pq.jar" "$OUT" <<'PY'
import os, sys, zipfile
src, dst, natives = sys.argv[1:4]
names = {"darwin-aarch64": "libiroh_ffi.dylib", "linux-x86-64": "libiroh_ffi.so", "win32-x86-64": "iroh_ffi.dll"}
swapped = {}
for folder, lib in names.items():
    path = os.path.join(natives, folder, lib)
    assert os.path.isfile(path), "missing " + path + ", build it first"
    swapped[folder + "/" + lib] = open(path, "rb").read()
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = swapped.pop(item.filename, None)
        zout.writestr(item, zin.read(item.filename) if data is None else data)
assert not swapped, "not in the published jar: %s" % sorted(swapped)
PY
  python3 -I - "$work/orig.pom" "$dest/iroh-1.2.0-pq.pom" <<'PY'
import sys
s = open(sys.argv[1]).read().replace("<version>1.2.0</version>", "<version>1.2.0-pq</version>", 1)
open(sys.argv[2], "w").write(s.replace("<!-- do_not_remove: published-with-gradle-metadata -->", ""))
PY
  echo "Published $dest"
}

sync_hosts() {
  local rel=".fileapex/maven/computer/iroh/iroh/1.2.0-pq"
  ssh -i "$WIN_KEY" "$WIN_HOST" "New-Item -ItemType Directory -Force '$rel' | Out-Null"
  scp -i "$WIN_KEY" -q "$MAVEN/computer/iroh/iroh/1.2.0-pq/"* "$WIN_HOST:$rel/"
  ssh -i "$WIN_KEY" "$LIN_HOST" "mkdir -p ~/$rel"
  scp -i "$WIN_KEY" -q "$MAVEN/computer/iroh/iroh/1.2.0-pq/"* "$LIN_HOST:$rel/"
  echo "Synced to $WIN_HOST and $LIN_HOST"
}

case "${1:-}" in
  mac) build_mac ;;
  linux-x64) build_linux amd64 x86_64-unknown-linux-gnu linux-x86-64 ;;
  windows) build_windows ;;
  jar) build_jar ;;
  sync) sync_hosts ;;
  *) echo "usage: $0 mac | linux-x64 | windows | jar | sync"; exit 2 ;;
esac
