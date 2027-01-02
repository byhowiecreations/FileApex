#!/usr/bin/env bash
# Update macos/homebrew/fileapex.rb from notarized Silicon and Intel DMGs.
# Usage: update_homebrew_cask.sh <version> <silicon.dmg> <intel.dmg> [output.rb]
set -euo pipefail

if [[ "${FILEAPEX_MAC_SIGN_MODE:-developer-id}" == "self-signed" ]]; then
  echo "Homebrew Cask requires notarized Developer ID builds (FILEAPEX_MAC_SIGN_MODE=self-signed is not allowed)." >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
VERSION="${1:-}"
SILICON_DMG="${2:-}"
INTEL_DMG="${3:-}"
CASK="$ROOT/macos/homebrew/fileapex.rb"
OUTPUT="${4:-$CASK}"

if [[ -z "$VERSION" || ! -f "$SILICON_DMG" || ! -f "$INTEL_DMG" ]]; then
  echo "Usage: $0 <version> <silicon.dmg> <intel.dmg> [output.rb]" >&2
  exit 1
fi

if [[ "${FILEAPEX_CASK_SKIP_SPCTL:-0}" != "1" ]]; then
  spctl --assess --type open --context context:primary-signature -v "$SILICON_DMG"
  spctl --assess --type open --context context:primary-signature -v "$INTEL_DMG"
fi

ARM_SHA="$(shasum -a 256 "$SILICON_DMG" | awk '{print $1}')"
INTEL_SHA="$(shasum -a 256 "$INTEL_DMG" | awk '{print $1}')"

mkdir -p "$(dirname "$OUTPUT")"
TMP="${OUTPUT}.tmp"
sed -E \
  -e "s/^(  version )\".*\"/\\1\"$VERSION\"/" \
  -e "s/^(  sha256 arm:   )\".*\"/\\1\"$ARM_SHA\"/" \
  -e "s/^(         intel: )\".*\"/\\1\"$INTEL_SHA\"/" \
  "$CASK" >"$TMP"
for value in "version \"$VERSION\"" "arm:   \"$ARM_SHA\"" "intel: \"$INTEL_SHA\""; do
  if ! grep -qF "$value" "$TMP"; then
    rm -f "$TMP"
    echo "Could not fill in $value; check $CASK" >&2
    exit 1
  fi
done
mv "$TMP" "$OUTPUT"
echo "Updated Homebrew Cask $OUTPUT (v$VERSION)"
