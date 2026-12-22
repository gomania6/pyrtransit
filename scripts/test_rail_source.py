"""Офлайн регрессионные тесты метаданных и fallback-источника ж/д расписания."""

from __future__ import annotations

import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import build_gtfs_db as gtfs


class RailSourceTests(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.archive = Path(tmp.name) / "rail.zip"

    def test_local_archive_does_not_invent_dates(self) -> None:
        with zipfile.ZipFile(self.archive, "w") as archive:
            archive.writestr("stops.txt", "")
        self.assertEqual(
            gtfs.rail_source_metadata(self.archive, None, None),
            {"url": None, "retrieved_at": None, "publisher": None, "feed_version": None},
        )

    def test_nested_info_keeps_opaque_version(self) -> None:
        with zipfile.ZipFile(self.archive, "w") as archive:
            archive.writestr("gtfs/feed_info.txt", "feed_version,feed_publisher_name\nV123,Example")
        info = gtfs.rail_source_metadata(self.archive, gtfs.POLISH_TRAINS_GTFS_URL, "2026-01-03T10:00:00Z")
        self.assertEqual(info["feed_version"], "V123")
        self.assertEqual(info["publisher"], "Example")
        self.assertEqual(info["retrieved_at"], "2026-01-03T10:00:00Z")

    def test_fallback_records_actual_provider(self) -> None:
        with patch.object(gtfs, "download_gtfs_zip", side_effect=[OSError(), (None, None)]):
            path, url, acquired = gtfs.download_rail_gtfs_with_fallback(self.archive)
        self.assertEqual(path, self.archive)
        self.assertEqual(url, gtfs.KW_FALLBACK_GTFS_URL)
        self.assertTrue(acquired.endswith("+00:00"))


if __name__ == "__main__":
    unittest.main()
