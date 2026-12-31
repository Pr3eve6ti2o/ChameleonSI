#!/usr/bin/env python3
"""Refuse to proceed if this machine appears to be online (A-TL2).

Seed generation is meant to happen on an offline machine, but nothing
enforced that. Run this before tools/make_wallet.py, or set
CHAMELEONKIT_REQUIRE_OFFLINE=1 and call require_offline() from a wrapper.

The check is a best-effort probe, not a proof: it tries to open TCP
connections to a few well-known anycast addresses. If any connects,
the machine has a route to the internet and the check fails. A
machine behind a firewall that drops these probes could still be
online by other paths, so this raises the bar; it does not replace
physically disconnecting the machine.
"""

import os
import socket
import sys

PROBES = [("1.1.1.1", 443), ("8.8.8.8", 443), ("9.9.9.9", 443)]


def is_online(timeout=2.0):
    for host, port in PROBES:
        try:
            with socket.create_connection((host, port), timeout=timeout):
                return True
        except OSError:
            continue
    return False


def require_offline():
    if os.environ.get("CHAMELEONKIT_REQUIRE_OFFLINE", os.environ.get("BAWA_REQUIRE_OFFLINE")) == "1" and is_online():
        raise SystemExit(
            "CHAMELEONKIT_REQUIRE_OFFLINE=1 but this machine can reach the "
            "internet; disconnect it before generating seed material"
        )


if __name__ == "__main__":
    if is_online():
        print("online: do not generate seed material on this machine")
        sys.exit(1)
    print("no internet route detected by probe (best-effort, not a proof)")
