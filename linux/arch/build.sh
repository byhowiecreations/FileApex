#!/usr/bin/env bash
# Repackage a built FileApex .deb as an Arch package, with the makepkg of an Arch machine.
# Usage: linux/arch/build.sh <FileApex-v<version>-amd64.deb> <output folder> [folder for the AUR files]
# FILEAPEX_ARCH_HOST names the machine to reach over SSH (FILEAPEX_ARCH_KEY its key file); without it makepkg runs here.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
deb="${1:?the .deb is missing}"
out="${2:?the output folder is missing}"
aur="${3:-}"
host="${FILEAPEX_ARCH_HOST:-}"
ssh_options=(-o BatchMode=yes -o ConnectTimeout=15)
[[ -z "${FILEAPEX_ARCH_KEY:-}" ]] || ssh_options+=(-i "$FILEAPEX_ARCH_KEY")
name="$(basename "$deb")"
[[ -f "$deb" && "$name" =~ ^FileApex-v([0-9][0-9A-Za-z.]*)-amd64\.deb$ ]] || { echo "Not a released .deb: $deb" >&2; exit 1; }
version="${BASH_REMATCH[1]}"
hash_of() { (sha256sum "$1" 2>/dev/null || shasum -a 256 "$1") | cut -d' ' -f1; }

work="$(mktemp -d "${TMPDIR:-/tmp}/fileapex-arch.XXXXXX")"
remote=""
clean() {
    rm -rf "$work"
    [[ -z "$remote" ]] || ssh -n "${ssh_options[@]}" "$host" "rm -rf '$remote'" || true
}
trap clean EXIT
sed -e "s/@VERSION@/$version/" -e "s/@SHA256@/$(hash_of "$deb")/" "$here/PKGBUILD" > "$work/PKGBUILD"

# makepkg takes the .deb lying beside the recipe instead of downloading it. The folders are set because the user's own
# makepkg.conf may send the result elsewhere. --nodeps: the dependencies are needed to run the app, not to pack it.
make_package='export PKGDEST="$PWD" SRCDEST="$PWD" BUILDDIR="$PWD" PKGEXT=.pkg.tar.zst
makepkg --nodeps --noconfirm && makepkg --printsrcinfo > SRCINFO && mv fileapex-bin-*.pkg.tar.zst built.pkg.tar.zst'

if [[ -n "$host" ]]; then
    made="$(ssh -n "${ssh_options[@]}" "$host" 'mktemp -d /tmp/fileapex-arch.XXXXXX')"
    [[ "$made" =~ ^/tmp/fileapex-arch\.[A-Za-z0-9]+$ ]] || { echo "Unexpected answer from $host" >&2; exit 1; }
    remote="$made"
    scp -q "${ssh_options[@]}" "$work/PKGBUILD" "$deb" "$host:$remote/"
    ssh -n "${ssh_options[@]}" "$host" "cd '$remote' && $make_package && sha256sum built.pkg.tar.zst > built.sha256"
    scp -q "${ssh_options[@]}" "$host:$remote/built.pkg.tar.zst" "$host:$remote/built.sha256" "$host:$remote/SRCINFO" "$work/"
    [[ "$(cut -d' ' -f1 "$work/built.sha256")" == "$(hash_of "$work/built.pkg.tar.zst")" ]] || { echo "The package from $host arrived damaged" >&2; exit 1; }
else
    cp "$deb" "$work/$name"
    (cd "$work" && eval "$make_package")
fi

mkdir -p "$out"
mv "$work/built.pkg.tar.zst" "$out/FileApex-v$version-x86_64.pkg.tar.zst"
if [[ -n "$aur" ]]; then
    mkdir -p "$aur"
    cp "$work/PKGBUILD" "$aur/PKGBUILD"
    cp "$work/SRCINFO" "$aur/.SRCINFO"
fi
echo "Built $out/FileApex-v$version-x86_64.pkg.tar.zst"
