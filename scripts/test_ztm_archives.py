import datetime as dt
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

from build_gtfs_db import download_ztm_archives, parse_ztm_archive_catalog_html, select_ztm_archives_for_today
import ztm_source as source


class ZtmArchiveTest(unittest.TestCase):
    def test_move_catalog_and_download_to_new_paths(self):
        name = "20261223_20261224.zip"
        pages = {
            source.CATALOG: "<html>Page moved</html>",
            source.ROOT: '<a href="/nowe/">Rozkłady GTFS</a>',
            source.ROOT + "nowe/": f'<a href="../pobierz/{name}">Pobierz</a>',
        }

        def fetch(url, dest=None):
            if dest is None:
                return url, pages[url]
            self.assertEqual(source.ROOT + "pobierz/" + name, url)
            with zipfile.ZipFile(dest, "w") as archive:
                for table in ("trips", "routes", "calendar_dates", "stop_times", "stops"):
                    archive.writestr(table + ".txt", "")
            return url, ""

        with tempfile.TemporaryDirectory() as tmp, patch.object(source, "fetch", fetch):
            result = download_ztm_archives(Path(tmp), dt.date(2026, 12, 23), "")
            self.assertEqual({Path(tmp) / name: 3}, result)

    def test_sitemap_after_stale_catalog(self):
        pages = {
            source.CATALOG: "20261223_20261223.zip",
            source.ROOT + "sitemap.xml": f"<loc>{source.ROOT}pages/page-sitemap.xml</loc>",
            source.ROOT + "pages/page-sitemap.xml": f"<loc>{source.ROOT}new-gtfs/</loc>",
            source.ROOT + "new-gtfs/": "20261223_20261225.zip",
        }
        with patch.object(source, "fetch", lambda url: (url, pages.get(url, ""))), \
                patch.object(source, "download_archive") as download:
            result = download_ztm_archives(Path("."), dt.date(2026, 12, 23), "20261223_20261225.zip")
            self.assertEqual({Path("20261223_20261225.zip"): 7}, result)
            download.assert_called_once()

    def test_html_instead_of_archive_blocks_publication(self):
        def fetch(url, dest=None):
            if dest is not None:
                dest.write_text("<html>Temporarily unavailable</html>")
            return url, "20261223_20261225.zip" if url == source.CATALOG else ""

        with tempfile.TemporaryDirectory() as tmp, patch.object(source, "fetch", fetch):
            with self.assertRaises(RuntimeError):
                download_ztm_archives(Path(tmp), dt.date(2026, 12, 23), "")

    def test_external_links_and_redirects_are_rejected(self):
        external = "https://www.ztm.poznan.pl.example.org/gtfs/"
        self.assertFalse(source.Links(source.ROOT, f'<a href="{external}">GTFS</a>').links)
        with self.assertRaises(ValueError):
            source.ZtmRedirect().redirect_request(None, None, 302, "", {}, external)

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
