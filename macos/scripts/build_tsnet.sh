#!/usr/bin/env bash
# Build FileApexTsnet, the userspace Tailscale node (tsnet) as a helper process of the desktop app.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SRC="$ROOT/native/tsnet/cmd/tsnetd"
OUT="$ROOT/macos/build/Tsnet"
GO="${FILEAPEX_GO:-$HOME/Library/FileApex-build/go/bin/go}"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "Skipping tsnet helper (not Darwin)."
  exit 0
fi

if [[ ! -x "$GO" ]]; then
  if command -v go >/dev/null 2>&1; then
    GO="$(command -v go)"
  else
    echo "go not found, tsnet helper was not built."
    exit 1
  fi
fi

export PATH="$(dirname "$GO"):$PATH"
export GOFLAGS="${GOFLAGS:-}"
export GOSUMDB="${GOSUMDB:-sum.golang.org}"
export GOTOOLCHAIN="${GOTOOLCHAIN:-go1.27.4}"
export GOCACHE="${GOCACHE:-$HOME/Library/FileApex-build/gocache}"
export GOMODCACHE="${GOMODCACHE:-$HOME/Library/FileApex-build/gomodcache}"

mkdir -p "$OUT"
cd "$ROOT/native/tsnet"

SDK="$(xcrun --show-sdk-path)"
LDFLAGS="$("$ROOT/native/tsnet/prepare_tsnet.py" "$GO")"
# prepare_tsnet.py patched a copy of Tailscale under build/tsnet-patched; build against it.
export GOFLAGS="${GOFLAGS:-} -modfile=$ROOT/native/tsnet/build/tsnet-patched/tsnet.mod"

compile_arch() {
  local arch="$1"
  local goarch="$2"
  local output="$3"
  echo "Building tsnet $arch"
  CGO_ENABLED=1 GOOS=darwin GOARCH="$goarch" \
    CC="clang -arch $arch -isysroot $SDK" \
    "$GO" build -trimpath -ldflags "$LDFLAGS" -o "$output" "$SRC"
}

compile_arch arm64 arm64 "$OUT/FileApexTsnet_arm64"
if compile_arch x86_64 amd64 "$OUT/FileApexTsnet_x86_64"; then
  lipo -create -output "$OUT/FileApexTsnet" \
    "$OUT/FileApexTsnet_arm64" \
    "$OUT/FileApexTsnet_x86_64"
else
  echo "x86_64 tsnet build failed; shipping the arm64 library only."
  cp "$OUT/FileApexTsnet_arm64" "$OUT/FileApexTsnet"
fi
rm -f "$OUT/FileApexTsnet_arm64" "$OUT/FileApexTsnet_x86_64" "$OUT/libFileApexTsnet.dylib"
codesign --force --sign - "$OUT/FileApexTsnet"
echo "Built $OUT/FileApexTsnet"
