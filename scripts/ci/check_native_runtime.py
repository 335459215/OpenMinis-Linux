#!/usr/bin/env python3
"""Verify that the shipped channel runtime matches its pinned, reproducible source patch."""
from pathlib import Path
import hashlib
import json
import struct
import sys

ROOT = Path(__file__).resolve().parents[2]
NATIVE = ROOT / "native/agent2api"
ANDROID_ABI = ROOT / "src/android/app/src/main/jniLibs/arm64-v8a"


def artifact_checks(label: str, lock: dict, patch_file: str, binary_file: str) -> dict[str, bool]:
    patch = (NATIVE / "patches" / patch_file).read_bytes()
    binary = (ANDROID_ABI / binary_file).read_bytes()
    revision = lock["revision"]
    return {
        f"{label}: source revision pinned": len(revision) == 40 and all(c in "0123456789abcdef" for c in revision),
        f"{label}: complete patch hash": hashlib.sha256(patch).hexdigest() == lock["patch_sha256"],
        f"{label}: binary hash": hashlib.sha256(binary).hexdigest() == lock["binary_sha256"],
        f"{label}: binary length": len(binary) == lock["binary_bytes"],
        f"{label}: Android ARM64 ELF": len(binary) >= 20 and binary[:6] == b"\x7fELF\x02\x01"
        and struct.unpack_from("<H", binary, 18)[0] == 183,
        f"{label}: Android interpreter": b"/system/bin/linker64\x00" in binary,
    }


def main() -> int:
    lock = json.loads((NATIVE / "upstream.lock.json").read_text(encoding="utf-8"))
    checks = {
        **artifact_checks("server", lock, "0001-minis-native-routing.patch", "liba2a_server.so"),
        **artifact_checks(
            "web providers", lock["web_providers"], "0002-web-providers-chatglm-refresh.patch", "liba2a_web_providers.so",
        ),
        "native routing marker": b"nativeRoutingVersion" in (ANDROID_ABI / "liba2a_server.so").read_bytes(),
        "web panel retired": not (ROOT / "src/android/app/src/main/assets/a2a/a2a-ui.zip").exists(),
        "global unauthenticated V1 disabled":
            'put("AGENT2API_ALLOW_NO_KEY", "1")' not in (
                ROOT / "src/android/app/src/main/java/com/openminis/app/a2a/A2aGateway.kt"
            ).read_text(encoding="utf-8"),
    }
    for name, valid in checks.items():
        print(f"{'OK' if valid else 'FAIL'}: {name}")
    return 0 if all(checks.values()) else 1


if __name__ == "__main__":
    sys.exit(main())
