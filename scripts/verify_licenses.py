#!/usr/bin/env python3
"""Проверяет сгенерированный реестр лицензий сторонних зависимостей."""

from __future__ import annotations

import argparse
import json
import sys
import zipfile
from pathlib import Path

ASSETS_PATH = Path("app/src/main/assets/licenses/third_party_licenses.json")
FORBIDDEN_TEST_COORDS = ("junit:junit", "kotlinx-coroutines-test")
REQUIRED_NOTICE_FILES: dict[str, list[str]] = {
    "org.maplibre.gl:android-sdk:11.13.5": [
        "maplibre-native-11.13.5.txt",
        "maplibre-android-11.13.5.txt",
        "maplibre-core-11.13.5.txt",
    ],
    "org.maplibre.gl:maplibre-android-gestures:0.0.4": [
        "maplibre-gestures-0.0.4.txt",
    ],
}


def _fail(message: str) -> int:
    print(f"ERROR: {message}", file=sys.stderr)
    return 1


def main() -> int:
    parser = argparse.ArgumentParser(description="Проверка реестра лицензий PyrTransit")
    parser.add_argument("--apk", type=Path, help="Дополнительно сверить файл внутри APK")
    args = parser.parse_args()

    if not ASSETS_PATH.is_file():
        return _fail(
            f"Missing {ASSETS_PATH}. Run './gradlew :app:generateThirdPartyLicenses' first."
        )

    try:
        entries = json.loads(ASSETS_PATH.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return _fail(f"Invalid JSON in {ASSETS_PATH}: {exc}")

    if not isinstance(entries, list) or not entries:
        return _fail(f"{ASSETS_PATH} must be a non-empty JSON array.")

    coords = [str(item.get("coordinate", "")) for item in entries if isinstance(item, dict)]
    for forbidden in FORBIDDEN_TEST_COORDS:
        if any(forbidden in coord for coord in coords):
            return _fail(f"Test-only dependency '{forbidden}' found in production license inventory.")

    if len(coords) != len(entries) or len(set(coords)) != len(coords) or not all(coords):
        return _fail("Invalid or duplicate dependency coordinates.")

    for item in entries:
        if not item.get("licenses"):
            return _fail(f"Missing license for {item['coordinate']}.")

    by_coord = {item["coordinate"]: item for item in entries}
    for coord, names in REQUIRED_NOTICE_FILES.items():
        notices = by_coord.get(coord, {}).get("notices", [])
        for name in names:
            notice_path = Path("licenses") / name
            expected = notice_path.read_text(encoding="utf-8").strip()
            has_match = any(
                notice.get("path") == notice_path.as_posix()
                and notice.get("text", "").replace("\r\n", "\n") == expected
                for notice in notices
            )
            if not expected or not has_match:
                return _fail(f"Missing or outdated {name} for {coord}.")

    if args.apk:
        with zipfile.ZipFile(args.apk) as apk:
            packaged = json.loads(apk.read("assets/licenses/third_party_licenses.json"))
            if packaged != entries:
                return _fail("Packaged inventory differs from the verified source inventory.")

    print(f"OK: Verified {len(entries)} production dependency license entries in {ASSETS_PATH}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
