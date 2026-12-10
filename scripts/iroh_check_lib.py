#!/usr/bin/env python3
"""Fail unless each given libiroh_ffi library was built with aws-lc-rs and contains no ring.

usage: iroh_check_lib.py <library> [<library> ...]
Looks for the crate source paths Rust leaves in panic messages (registry/src/<index>/<crate>-<version>).
"""
import re
import sys

failed = False
for path in sys.argv[1:]:
    data = open(path, "rb").read()
    crates = sorted({m.decode() for m in re.findall(rb"registry[/\\]src[/\\][^/\\\x00]+[/\\]((?:ring|aws-lc-rs|rustls)-[0-9.]+)", data)})
    ok = any(c.startswith("aws-lc-rs-") for c in crates) and not any(c.startswith("ring-") for c in crates)
    print(("ok   " if ok else "FAIL ") + path + "  " + " ".join(crates))
    failed |= not ok
sys.exit(1 if failed else 0)
