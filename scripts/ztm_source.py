"""Поиск каталога и загрузка архивов только с официального сайта ZTM."""

import re
import shutil
import time
import urllib.error
import urllib.request
import zipfile
from html.parser import HTMLParser
from http.client import HTTPException
from pathlib import Path
from urllib.parse import unquote, urldefrag, urljoin, urlsplit


ROOT = "https://www.ztm.poznan.pl/"
CATALOG = ROOT + "otwarte-dane/gtfsfiles/"
DIRECT = ROOT + "pl/dla-deweloperow/getGTFSFile?file="


def trusted(url: str) -> bool:
    parts = urlsplit(url)
    return parts.scheme == "https" and parts.netloc.lower() in {"www.ztm.poznan.pl", "ztm.poznan.pl"}


class ZtmRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not trusted(newurl):
            raise ValueError("Redirect outside ZTM")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(url: str, dest: Path | None = None) -> tuple[str, str]:
    if not trusted(url):
        raise ValueError("Unexpected ZTM host")
    opener = urllib.request.build_opener(ZtmRedirect())
    req = urllib.request.Request(url, headers={"User-Agent": "PyrTransit-Builder/2.0"})
    for attempt in range(3):
        try:
            with opener.open(req, timeout=90 if dest else 15) as response:
                if dest is None:
                    return response.url, response.read(4 << 20).decode("utf-8", "replace")
                with dest.open("wb") as out:
                    shutil.copyfileobj(response, out, length=128 * 1024)
                return response.url, ""
        except (OSError, HTTPException) as exc:
            if isinstance(exc, urllib.error.HTTPError) and exc.code < 500 and exc.code not in (408, 429):
                raise
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)


class Links(HTMLParser):
    def __init__(self, base: str, html: str):
        super().__init__()
        self.base = base
        self.links = {}
        self.current = None
        self.feed(html)

    def handle_starttag(self, tag, attrs):
        if tag == "a":
            href = dict(attrs).get("href") or ""
            url = urldefrag(urljoin(self.base, href)).url
            self.current = url if href and trusted(url) else None
            if self.current:
                self.links.setdefault(url, "")
        elif tag == "loc":
            self.current = "loc"

    def handle_data(self, data):
        if self.current == "loc":
            if trusted(data.strip()):
                self.links[data.strip()] = ""
        elif self.current:
            self.links[self.current] += data

    def handle_endtag(self, tag):
        if tag in ("a", "loc"):
            self.current = None


def catalog_pages():
    # Ограничиваем поиск меню сайта, разделом открытых данных и картой статических страниц.
    queue = [CATALOG, ROOT, ROOT + "otwarte-dane/", ROOT + "sitemap.xml", ROOT + "page-sitemap.xml"]
    seen = set()
    while queue and len(seen) < 14:
        url = queue.pop(0)
        if url in seen:
            continue
        seen.add(url)
        try:
            base, html = fetch(url)
            links = Links(base, html).links
        except (OSError, HTTPException, ValueError) as exc:
            print(f"ZTM: {url} unavailable ({exc})")
            continue
        yield base, html, links
        candidates = []
        for link, label in links.items():
            hint = (link + " " + label).lower()
            if ".zip" in hint or re.search(r"gtfs[-_ ]?rt|realtime", hint):
                continue
            if any(key in hint for key in ("gtfs", "otwarte dane", "dla-deweloperow", "page-sitemap")):
                if link not in seen:
                    candidates.append(link)
        queue[:0] = sorted(candidates, key=lambda x: "gtfs" not in x.lower())[:5]


def download_archive(path: Path, links: dict[str, str]):
    urls = [url for url, label in links.items() if path.name in unquote(url) or path.name in label]
    urls.append(DIRECT + path.name)
    for url in dict.fromkeys(urls):
        try:
            fetch(url, path)
            with zipfile.ZipFile(path) as archive:
                files = {Path(name).name.lower() for name in archive.namelist()}
                required = {"routes.txt", "stops.txt", "trips.txt", "stop_times.txt"}
                if not required <= files or not files.intersection({"calendar.txt", "calendar_dates.txt"}):
                    raise ValueError("Missing GTFS tables")
            return
        except (OSError, HTTPException, ValueError, zipfile.BadZipFile) as exc:
            print(f"ZTM: {url} failed ({exc})")
    raise ValueError(f"No valid ZTM download for {path.name}")
