#!/usr/bin/env python3
"""
Verifies the generated third-party license inventory at
`app/src/main/assets/licenses/third_party_licenses.json`.

Usage:
    ./gradlew :app:generateThirdPartyLicenses
    python3 scripts/verify_licenses.py
"""

from __future__ import annotations

import argparse
import json
import zipfile
import sys
from pathlib import Path

ASSETS_PATH = Path("app/src/main/assets/licenses/third_party_licenses.json")
FORBIDDEN_TEST_COORDS = ("junit:junit", "kotlinx-coroutines-test")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", type=Path, help="Also compare the packaged inventory")
    args = parser.parse_args()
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

    if len(coords) != len(data) or len(set(coords)) != len(coords) or not all(coords):
        sys.exit("Invalid or duplicate dependency coordinates")
    for item in data:
        if not item.get("licenses"):
            sys.exit(f"Missing license for {item['coordinate']}")
    required = {
        "org.maplibre.gl:android-sdk:11.13.5": [
            "maplibre-native-11.13.5.txt", "maplibre-android-11.13.5.txt", "maplibre-core-11.13.5.txt"
        ],
        "org.maplibre.gl:maplibre-android-gestures:0.0.4": ["maplibre-gestures-0.0.4.txt"],
    }
    by_coord = {item["coordinate"]: item for item in data}
    for coord, names in required.items():
        notices = by_coord.get(coord, {}).get("notices", [])
        for name in names:
            path = Path("licenses") / name
            expected = path.read_text(encoding="utf-8").strip()
            if not expected or not any(
                n.get("path") == path.as_posix() and n.get("text", "").replace("\r\n", "\n") == expected
                for n in notices
            ):
                sys.exit(f"Missing or outdated {name} for {coord}")
    if args.apk:
        with zipfile.ZipFile(args.apk) as apk:
            if json.loads(apk.read("assets/licenses/third_party_licenses.json")) != data:
                sys.exit("Packaged inventory differs from the verified source inventory")

    print(f"OK: Verified {len(data)} production dependency license entries in {ASSETS_PATH}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
