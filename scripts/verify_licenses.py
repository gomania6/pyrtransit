#!/usr/bin/env python3
"""
Verifies the generated third-party license inventory at
`app/src/main/assets/licenses/third_party_licenses.json`.

Usage:
    ./gradlew :app:generateThirdPartyLicenses
    python3 scripts/verify_licenses.py
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ASSETS_PATH = Path("app/src/main/assets/licenses/third_party_licenses.json")
FORBIDDEN_TEST_COORDS = ("junit:junit", "kotlinx-coroutines-test")


def main() -> int:
    if not ASSETS_PATH.is_file():
        print(
            f"ERROR: Missing {ASSETS_PATH}. Run './gradlew :app:generateThirdPartyLicenses' on a build machine with JDK 17/21 and Android SDK.",
            file=sys.stderr,
        )
        return 1

    try:
        data = json.loads(ASSETS_PATH.read_text(encoding="utf-8"))
    except Exception as exc:
        print(f"ERROR: Invalid JSON in {ASSETS_PATH}: {exc}", file=sys.stderr)
        return 1

    if not isinstance(data, list) or not data:
        print(f"ERROR: {ASSETS_PATH} must be a non-empty JSON array.", file=sys.stderr)
        return 1

    coords = [str(item.get("coordinate", "")) for item in data if isinstance(item, dict)]
    for forbidden in FORBIDDEN_TEST_COORDS:
        if any(forbidden in c for c in coords):
            print(f"ERROR: Test-only dependency '{forbidden}' found in production license inventory.", file=sys.stderr)
            return 1

    has_maplibre = any("org.maplibre.gl:android-sdk" in c for c in coords)
    if not has_maplibre:
        print("WARNING: org.maplibre.gl:android-sdk not found in inventory.", file=sys.stderr)

    print(f"OK: Verified {len(data)} production dependency license entries in {ASSETS_PATH}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
