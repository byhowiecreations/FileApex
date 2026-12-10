#!/usr/bin/env python3
"""Switch an iroh-ffi v1.2.0 checkout from ring to aws-lc-rs, so the built library offers X25519MLKEM768 first and
keeps X25519 as the fallback. Shared by build_iroh_android.sh and build_iroh_desktop.sh.

usage: iroh_aws_lc_patch.py <iroh-ffi dir> <rust target triple>

Run it on a clean checkout (git checkout -- Cargo.toml Cargo.lock first). It edits Cargo.toml, copies irpc-iroh into
<dir>/patches, and stops with exit 1 if iroh would still build with tls-ring (iroh prefers ring when both are on).
"""
import glob
import os
import shutil
import subprocess
import sys

src, target = sys.argv[1], sys.argv[2]
cargo_home = os.environ.get("CARGO_HOME") or os.path.expanduser("~/.cargo")


def cargo(*args, capture=False):
    result = subprocess.run(["cargo", *args], cwd=src, check=True, text=True, capture_output=capture)
    return result.stdout if capture else ""


manifest = os.path.join(src, "Cargo.toml")
text = open(manifest).read()
old = 'iroh = { version = "1.0.0" }'
assert old in text, "iroh dependency line changed upstream"
text = text.replace(old, 'iroh = { version = "1.0.0", default-features = false, features = ["metrics", "portmapper", "tls-aws-lc-rs"] }')
open(manifest, "w").write(text)

cargo("update", "-p", "rustls")
cargo("fetch", "--target", target)

# irpc-iroh (pulled in by iroh-services) asks for iroh with its default features, which switches tls-ring back on.
patched = os.path.join(src, "patches", "irpc-iroh")
shutil.rmtree(os.path.join(src, "patches"), ignore_errors=True)
os.makedirs(os.path.join(src, "patches"))
copies = sorted(glob.glob(os.path.join(cargo_home, "registry", "src", "*", "irpc-iroh-*")))
assert copies, "irpc-iroh is not in the cargo registry"
shutil.copytree(copies[-1], patched)
irpc_manifest = os.path.join(patched, "Cargo.toml")
irpc = open(irpc_manifest).read()
block = '[dependencies.iroh]\nversion = "1"\n'
assert block in irpc, "irpc-iroh dependency block changed upstream"
open(irpc_manifest, "w").write(irpc.replace(block, block + "default-features = false\n"))
open(manifest, "a").write('\n[patch.crates-io]\nirpc-iroh = { path = "patches/irpc-iroh" }\n')
cargo("update", "-p", "irpc-iroh")

tree = cargo("tree", "--target", target, "-e", "features", "-i", "iroh", capture=True)
if 'feature "tls-ring"' in tree:
    sys.exit("iroh still has tls-ring enabled, so it would pick ring over aws-lc-rs")
print("iroh builds with aws-lc-rs only for", target)
