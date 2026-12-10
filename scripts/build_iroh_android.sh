#!/usr/bin/env bash
# Rebuild computer.iroh:iroh-android 1.2.0 with 16 KB aligned native libraries (Google Play needs it) and publish the
# result as 1.2.0-16k into a local Maven folder that settings.gradle.kts picks up.
#
# Same iroh-ffi source as the published 1.2.0 (tag v1.2.0), plus the linker flag upstream added in #283 and the TLS
# provider switched from ring to aws-lc-rs (hybrid X25519MLKEM768 to the relay and between peers, X25519 fallback).
# Only the four libiroh_ffi.so files differ from the Maven Central AAR, so the Kotlin side stays as it is.
# The Rust and NDK part runs in a linux/amd64 Docker container (nothing native is built on the Mac).
# Needs: Docker, git, curl, unzip, zip, python3 and the Mac's NDK only for llvm-readelf.
# Output: ~/.fileapex/maven/computer/iroh/iroh-android/1.2.0-16k/
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
. "$HERE/iroh_source.sh"

TAG=v1.2.0
VERSION=1.2.0
OUT_VERSION=1.2.0-16k
SRC="${FILEAPEX_IROH_SRC:-$HOME/iroh-ffi-build/iroh-ffi}"
NDK="${ANDROID_NDK_HOME:-$HOME/Library/Android/sdk/ndk/28.2.13676358}"
NDK_LINUX_URL="https://dl.google.com/android/repository/android-ndk-r28c-linux.zip"
MAVEN="${FILEAPEX_MAVEN:-$HOME/.fileapex/maven}"
DEST="$MAVEN/computer/iroh/iroh-android/$OUT_VERSION"
CENTRAL="https://repo1.maven.org/maven2/computer/iroh/iroh-android/$VERSION"
READELF="$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-readelf | head -1)"

iroh_checkout
mkdir -p "$SRC/.cargo"
{
  echo "# 16 KB LOAD alignment for Android 15+ (upstream iroh-ffi #283)"
  for t in aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android; do
    printf '[target.%s]\nrustflags = ["-C", "link-arg=-Wl,-z,max-page-size=16384"]\n\n' "$t"
  done
} > "$SRC/.cargo/config.toml"

docker run --rm --platform linux/amd64 \
  -v "$SRC:/src" -v "$HERE/iroh_aws_lc_patch.py:/patch.py:ro" -v iroh-android-cache:/cache -v iroh-android-target:/target \
  -e CARGO_TARGET_DIR=/target -e CARGO_INSTALL_ROOT=/cache/cargo-ndk-root -e CARGO_HOME=/cache/cargo-home \
  -e NDK_URL="$NDK_LINUX_URL" -w /src rust:1.99-bookworm bash -euo pipefail -c '
    apt-get update -qq && apt-get install -y -qq cmake ninja-build clang unzip curl >/dev/null
    export ANDROID_NDK_HOME=/cache/ndk
    if [ ! -d "$ANDROID_NDK_HOME" ]; then
      curl -sSfL -o /cache/ndk.zip "$NDK_URL"
      unzip -q /cache/ndk.zip -d /cache && mv /cache/android-ndk-r28c "$ANDROID_NDK_HOME" && rm /cache/ndk.zip
    fi
    export PATH="/cache/cargo-ndk-root/bin:$PATH"
    command -v cargo-ndk >/dev/null || cargo install --version 3.5.4 cargo-ndk --locked
    rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
    python3 /patch.py /src aarch64-linux-android
    cargo ndk -o /src/android-jniLibs -t arm64-v8a -t armeabi-v7a -t x86 -t x86_64 build --release --lib -p iroh-ffi'

for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  lib="$SRC/android-jniLibs/$abi/libiroh_ffi.so"
  bad=$("$READELF" -lW "$lib" | awk '$1=="LOAD" && $NF != "0x4000" {print $NF}' | head -1)
  [ -z "$bad" ] || { echo "$abi is not 16 KB aligned ($bad)"; exit 1; }
done

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
curl -sSfL -o "$work/orig.aar" "$CENTRAL/iroh-android-$VERSION.aar"
curl -sSfL -o "$work/orig.pom" "$CENTRAL/iroh-android-$VERSION.pom"
mkdir "$work/aar"
(cd "$work/aar" && unzip -q ../orig.aar)
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  cp "$SRC/android-jniLibs/$abi/libiroh_ffi.so" "$work/aar/jni/$abi/libiroh_ffi.so"
done
mkdir -p "$DEST"
(cd "$work/aar" && zip -q -r -X "$DEST/iroh-android-$OUT_VERSION.aar" .)
# Only the first <version> (the artifact itself) changes; the iroh dependency stays on $VERSION.
# JNA moves to $JNA_VERSION: 5.15.0 ships a libjnidispatch.so whose RELRO segment crashes 16 KB devices.
JNA_VERSION="${JNA_VERSION:-5.18.1}"
python3 - "$work/orig.pom" "$DEST/iroh-android-$OUT_VERSION.pom" "$VERSION" "$OUT_VERSION" "$JNA_VERSION" <<'PY'
import re
import sys
src, dst, old, new, jna = sys.argv[1:6]
s = open(src).read()
s = s.replace("<version>%s</version>" % old, "<version>%s</version>" % new, 1)
s = re.sub(r"(<artifactId>jna</artifactId>\s*<version>)[^<]+(</version>)", r"\g<1>%s\g<2>" % jna, s)
s = s.replace("<!-- do_not_remove: published-with-gradle-metadata -->", "")
open(dst, "w").write(s)
PY
echo "Published $DEST"
