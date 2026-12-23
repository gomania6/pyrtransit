import datetime as dt
import unittest

from build_gtfs_db import parse_ztm_archive_catalog_html, select_ztm_archives_for_today


class ZtmArchiveTest(unittest.TestCase):
    def test_middle_archive_survives_new_publication(self):
        catalog = parse_ztm_archive_catalog_html(
            "20261225_20261225.zip 20261223_20261224.zip 20261221_20261222.zip "
            "20261215_20261223.zip 20261223_20261224.zip"
        )
        self.assertEqual(select_ztm_archives_for_today(catalog, dt.date(2026, 12, 21)), {
            "20261221_20261222.zip": 0b00011,
            "20261223_20261224.zip": 0b01100,
            "20261225_20261225.zip": 0b10000,
        })
        self.assertEqual(select_ztm_archives_for_today(catalog, dt.date(2026, 12, 23)), {
            "20261223_20261224.zip": 3,
            "20261225_20261225.zip": 4,
        })

    def test_short_override_preserves_remaining_days(self):
        catalog = parse_ztm_archive_catalog_html("20261221_20261225.zip 20261223_20261223.zip")
        self.assertEqual(select_ztm_archives_for_today(catalog, dt.date(2026, 12, 21)), {
            "20261221_20261225.zip": 0b11011,
            "20261223_20261223.zip": 0b00100,
        })

    def test_missing_today_or_middle_blocks_publication(self):
        for html in ("", "20261225_20261225.zip", "20261221_20261222.zip 20261225_20261225.zip"):
            with self.subTest(html=html), self.assertRaises(ValueError):
                select_ztm_archives_for_today(parse_ztm_archive_catalog_html(html), dt.date(2026, 12, 21))
