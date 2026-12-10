#!/usr/bin/env bash
# Sourced by build_iroh_android.sh and build_iroh_desktop.sh: makes $SRC a clean checkout of iroh-ffi $TAG.
iroh_checkout() {
  if [ ! -d "$SRC/.git" ]; then
    mkdir -p "$(dirname "$SRC")"
    git clone --depth 1 --branch "$TAG" https://github.com/n0-computer/iroh-ffi.git "$SRC"
  elif [ "$(git -C "$SRC" describe --tags --exact-match 2>/dev/null)" != "$TAG" ]; then
    git -C "$SRC" fetch --depth 1 origin tag "$TAG"
    rm -f "$SRC/.cargo/config.toml" # written by this script below; a newer tag may track its own
    git -C "$SRC" checkout "$TAG"
  fi
  git -C "$SRC" checkout -q -- Cargo.toml Cargo.lock
}
