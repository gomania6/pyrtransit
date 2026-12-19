#!/usr/bin/env python3
"""
Сборщик гибридной базы расписаний PyrTransit:
  1. `raptor_engine.bin` (+ `.gz`) — плоский бинарный граф RAPTOR в формате CSR (Little-Endian,
     выравнивание секций по 8 байт) для zero-copy загрузки через `mmap` (< 5 мс).
  2. `ui_meta.db` (+ `.gz`) — лёгкая SQLite-база только для UI: `stops_ui` + `stops_fts` (FTS5),
     `routes_ui` и `shapes_ui` (упрощение Дугласа–Пекера 4 м + Google Polyline).

Объединяет ZTM Poznań, Swarzędz SKA (400–499 с дедупликацией) и региональные поезда KW / Polregio
(в радиусе ~40 км от Познани) в календарном окне [today .. today + 60 дней].
"""

from __future__ import annotations

import argparse
import csv
import datetime as dt
import gzip
import hashlib
import heapq
import io
import json
import math
import os
import re
import shutil
import sqlite3
import struct
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile
import zlib
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

try:
    from zoneinfo import ZoneInfo
except ImportError:  # pragma: no cover
    ZoneInfo = None  # type: ignore

ZTM_GTFS_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGTFSFile"
ZTM_GTFS_CATALOG_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/gtfsFiles"
ZTM_ARCHIVE_FILENAME_RE = re.compile(r"(\d{8})_(\d{8})\.zip")
POLISH_TRAINS_GTFS_URL = "https://mkuran.pl/gtfs/polish_trains.zip"
KW_FALLBACK_GTFS_URL = "http://ws.kolejewlkp.pl:83/gtfs_kw.zip"
# Все 18 линий Swarzędzka Komunikacja Autobusowa (SPK, 400–499, agency_id=11)
# официально входят в основной GTFS ZTM Poznań; внешние URL (mkuran.pl / otwartedane) более не существуют.
# Внешний SKA ZIP по-прежнему можно передать вручную через --ska-zip / --ska-url / SKA_GTFS_URL.
SKA_GTFS_URLS: tuple[str, ...] = ()
SPK_SWARZEDZ_AGENCY_ID = "11"
RAIL_AGENCIES = {"KW", "PR"}
RAIL_ID_PREFIX = "rail_"
SKA_ID_PREFIX = "ska_"

# Границы Познаньской агломерации (Зоны A–D + ближайшие пригороды PKM, радиус ~40 км)
POZNAN_MIN_LAT = 52.05
POZNAN_MAX_LAT = 52.78
POZNAN_MIN_LON = 16.30
POZNAN_MAX_LON = 17.55
POZNAN_CENTER_LAT = 52.4082
POZNAN_CENTER_LON = 16.9125
RAIL_RADIUS_METERS = 40_000.0

CALENDAR_WINDOW_DAYS = 60
SHAPE_SIMPLIFY_METERS = 4.0

PYRT_MAGIC = b"PYRT"
PYRT_VERSION = 1
HYBRID_FORMAT_VERSION = 2

FOOTPATH_MAX_METERS = 350.0
RAIL_FOOTPATH_MAX_METERS = 700.0
WALKING_SPEED_MPS = 1.35
EARTH_RADIUS_METERS = 6_371_000.0
CELL_LAT_DEG = 0.0045
CELL_LON_DEG = 0.0075

POLISH_FOLD_TRANS = str.maketrans({
    "ą": "a", "ć": "c", "ę": "e", "ł": "l", "ń": "n", "ó": "o", "ś": "s", "ź": "z", "ż": "z",
    "Ą": "A", "Ć": "C", "Ę": "E", "Ł": "L", "Ń": "N", "Ó": "O", "Ś": "S", "Ź": "Z", "Ż": "Z",
})


def parse_gtfs_time_sec(raw: str | None) -> int | None:
    if not raw:
        return None
    parts = raw.strip().split(":")
    if len(parts) != 3:
        return None
    try:
        h, m, s = int(parts[0]), int(parts[1]), int(parts[2])
        return h * 3600 + m * 60 + s
    except ValueError:
        return None


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    d_lat = math.radians(lat2 - lat1)
    d_lon = math.radians(lon2 - lon1)
    r_lat1 = math.radians(lat1)
    r_lat2 = math.radians(lat2)
    a = min(
        1.0,
        max(
            0.0,
            math.sin(d_lat / 2.0) ** 2
            + math.cos(r_lat1) * math.cos(r_lat2) * math.sin(d_lon / 2.0) ** 2,
        ),
    )
    return EARTH_RADIUS_METERS * 2.0 * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))


def simplify_shape_dp(
    points: list[tuple[int, float, float]],
    epsilon_m: float = SHAPE_SIMPLIFY_METERS,
) -> list[tuple[int, float, float]]:
    """Упрощает полилинию shapes.txt методом Дугласа–Пекера (допуск 4 м)."""
    n = len(points)
    if n <= 2:
        return points

    cos_lat = math.cos(math.radians(POZNAN_CENTER_LAT))
    m_per_deg_lat = 111_320.0
    m_per_deg_lon = 111_320.0 * cos_lat
    eps_sq = epsilon_m * epsilon_m

    xs = [p[2] * m_per_deg_lon for p in points]
    ys = [p[1] * m_per_deg_lat for p in points]

    keep = bytearray(n)
    keep[0] = 1
    keep[n - 1] = 1
    stack = [(0, n - 1)]

    while stack:
        start, end = stack.pop()
        if end - start <= 1:
            continue
        x1, y1 = xs[start], ys[start]
        x2, y2 = xs[end], ys[end]
        dx = x2 - x1
        dy = y2 - y1
        seg_len_sq = dx * dx + dy * dy

        max_dist_sq = -1.0
        max_idx = -1
        for i in range(start + 1, end):
            px, py = xs[i], ys[i]
            if seg_len_sq == 0.0:
                d_sq = (px - x1) ** 2 + (py - y1) ** 2
            else:
                t = ((px - x1) * dx + (py - y1) * dy) / seg_len_sq
                if t < 0.0:
                    proj_x, proj_y = x1, y1
                elif t > 1.0:
                    proj_x, proj_y = x2, y2
                else:
                    proj_x = x1 + t * dx
                    proj_y = y1 + t * dy
                d_sq = (px - proj_x) ** 2 + (py - proj_y) ** 2
            if d_sq > max_dist_sq:
                max_dist_sq = d_sq
                max_idx = i

        if max_dist_sq > eps_sq and max_idx != -1:
            keep[max_idx] = 1
            stack.append((start, max_idx))
            stack.append((max_idx, end))

    return [points[i] for i in range(n) if keep[i]]


def encode_google_polyline(points: list[tuple[int, float, float]]) -> str:
    """Кодирует список (seq, lat, lon) в стандартный формат Google Encoded Polyline (1e-5)."""
    out: list[str] = []
    prev_lat = 0
    prev_lon = 0

    def _encode_val(v: int) -> None:
        v = ~(v << 1) if v < 0 else (v << 1)
        while v >= 0x20:
            out.append(chr((0x20 | (v & 0x1F)) + 63))
            v >>= 5
        out.append(chr(v + 63))

    for _, lat, lon in points:
        lat_e5 = round(lat * 1e5)
        lon_e5 = round(lon * 1e5)
        _encode_val(lat_e5 - prev_lat)
        _encode_val(lon_e5 - prev_lon)
        prev_lat = lat_e5
        prev_lon = lon_e5
    return "".join(out)


def fnv1a_64_signed(text: str) -> int:
    """FNV-1a 64-bit hash UTF-8 строки, возвращаемый как знаковый int64 для бинарного поиска."""
    h = 0xCBF29CE484222325
    prime = 0x100000001B3
    mask = 0xFFFFFFFFFFFFFFFF
    for b in text.encode("utf-8"):
        h ^= b
        h = (h * prime) & mask
    return h - (1 << 64) if h >= (1 << 63) else h


def fold_stop_name(name: str) -> str:
    return " ".join(name.strip().translate(POLISH_FOLD_TRANS).lower().split())


def read_zip_csv(zf: zipfile.ZipFile, target_name: str):
    matched = next((n for n in zf.namelist() if n.lower().endswith(target_name.lower())), None)
    if not matched:
        return
    with zf.open(matched) as raw:
        text_stream = io.TextIOWrapper(raw, encoding="utf-8-sig", newline="")
        reader = csv.DictReader(text_stream)
        for row in reader:
            yield {k.strip(): (v.strip() if v is not None else "") for k, v in row.items() if k is not None}


def download_gtfs_zip(url: str, dest: Path) -> tuple[str | None, str | None]:
    req = urllib.request.Request(url, headers={"User-Agent": "PyrTransit-Builder/2.0"})
    with urllib.request.urlopen(req, timeout=180) as resp, dest.open("wb") as out:
        shutil.copyfileobj(resp, out, length=128 * 1024)
        return resp.headers.get("ETag"), resp.headers.get("Last-Modified")


def fetch_remote_headers(url: str) -> tuple[str | None, str | None]:
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": "PyrTransit-Builder/2.0"})
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            return resp.headers.get("ETag"), resp.headers.get("Last-Modified")
    except Exception:
        return None, None


def fetch_ztm_archive_catalog(catalog_url: str = ZTM_GTFS_CATALOG_URL) -> list[tuple[dt.date, dt.date, str]]:
    """
    Загружает страницу каталога ZTM Poznań и извлекает список доступных GTFS-архивов
    вида `YYYYMMDD_YYYYMMDD.zip` -> `(start_date, end_date, filename)`, отсортированный по дате начала.
    """
    req = urllib.request.Request(catalog_url, headers={"User-Agent": "PyrTransit-Builder/2.0"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            html = resp.read().decode("utf-8", errors="ignore")
    except Exception as exc:
        print(f"WARNING: Could not fetch ZTM catalog ({catalog_url}): {exc}")
        return []
    return parse_ztm_archive_catalog_html(html)


def parse_ztm_archive_catalog_html(html: str) -> list[tuple[dt.date, dt.date, str]]:
    seen: dict[str, tuple[dt.date, dt.date, str]] = {}
    for m in ZTM_ARCHIVE_FILENAME_RE.finditer(html):
        s_raw, e_raw = m.group(1), m.group(2)
        fname = f"{s_raw}_{e_raw}.zip"
        if fname in seen:
            continue
        try:
            sd = dt.date(int(s_raw[:4]), int(s_raw[4:6]), int(s_raw[6:8]))
            ed = dt.date(int(e_raw[:4]), int(e_raw[4:6]), int(e_raw[6:8]))
            if ed >= sd:
                seen[fname] = (sd, ed, fname)
        except ValueError:
            continue
    return sorted(seen.values(), key=lambda x: (x[0], x[1]))


def select_ztm_archives_for_today(
    catalog: list[tuple[dt.date, dt.date, str]],
    today: dt.date,
) -> tuple[str | None, str | None, dt.date | None]:
    """
    Определяет, нужен ли один или два ZTM-архива на дату сборки [today]:
    - Если `start_date` самого свежего архива позже `today` (переходные дни: новый архив
      выложен за 1–3 дня до вступления в силу), возвращает `(current_zip, next_zip, next_start_date)`
      для бесшовной склейки в полночь.
    - Иначе возвращает `(latest_zip, None, None)`.
    """
    if not catalog:
        return None, None, None
    ordered = sorted(catalog, key=lambda x: (x[0], x[1]))
    latest_start, _latest_end, latest_name = ordered[-1]
    if latest_start <= today:
        return latest_name, None, None

    # Ищем действующий архив, покрывающий сегодняшний день (start <= today <= end)
    covering = [item for item in ordered if item[0] <= today <= item[1]]
    if covering:
        cur_name = covering[-1][2]
        return cur_name, latest_name, latest_start

    # Fallback: последний архив, начавшийся не позже today
    earlier = [item for item in ordered if item[0] <= today]
    if earlier:
        cur_name = earlier[-1][2]
        return cur_name, latest_name, latest_start

    return latest_name, None, None


def download_gtfs_zip_conditional(
    url: str,
    dest: Path,
    existing_etag: str | None = None,
    existing_last_modified: str | None = None,
) -> tuple[bool, str | None, str | None]:
    headers = {"User-Agent": "PyrTransit-Builder/2.0"}
    if existing_etag:
        headers["If-None-Match"] = existing_etag
    if existing_last_modified:
        headers["If-Modified-Since"] = existing_last_modified

    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=180) as resp, dest.open("wb") as out:
            shutil.copyfileobj(resp, out, length=128 * 1024)
            return False, resp.headers.get("ETag"), resp.headers.get("Last-Modified")
    except urllib.error.HTTPError as err:
        if err.code == 304:
            return True, existing_etag, existing_last_modified
        raise


class PtwgPedestrianGraph:
    """Читалка компактного бинарного графа тротуаров PTWG v1 (OSM) для предрасчёта пеших пересадок."""

    MAGIC = b"PTWG"

    def __init__(self, path: Path):
        if path.suffix == ".gz":
            with gzip.open(path, "rb") as f:
                raw = f.read()
        else:
            raw = path.read_bytes()

        if len(raw) < 40:
            raise ValueError("Invalid PTWG file: too small")
        magic = raw[0:4]
        version, node_count, edge_count, _reserved, min_lat_e6, min_lon_e6, cell_size_e6, grid_rows, grid_cols = struct.unpack_from(
            "<IIIIiiiII", raw, 4
        )
        if magic != self.MAGIC or version != 1:
            raise ValueError(f"Unsupported PTWG header: magic={magic!r}, version={version}")

        self.node_count = node_count
        self.edge_count = edge_count
        self.min_lat = min_lat_e6 / 1_000_000.0
        self.min_lon = min_lon_e6 / 1_000_000.0
        self.cell_lat = cell_size_e6 / 1_000_000.0
        self.cell_lon = cell_size_e6 / 1_000_000.0
        self.grid_rows = grid_rows
        self.grid_cols = grid_cols
        self.max_lat = self.min_lat + self.cell_lat * grid_rows
        self.max_lon = self.min_lon + self.cell_lon * grid_cols

        off = 40
        lat_e6 = struct.unpack_from(f"<{node_count}i", raw, off)
        off += node_count * 4
        lon_e6 = struct.unpack_from(f"<{node_count}i", raw, off)
        off += node_count * 4
        self.node_lats = tuple(v / 1_000_000.0 for v in lat_e6)
        self.node_lons = tuple(v / 1_000_000.0 for v in lon_e6)
        self.edge_offsets = struct.unpack_from(f"<{node_count + 1}I", raw, off)
        off += (node_count + 1) * 4
        self.edge_targets = struct.unpack_from(f"<{edge_count}I", raw, off)
        off += edge_count * 4
        self.edge_weights = struct.unpack_from(f"<{edge_count}H", raw, off)
        off += edge_count * 2
        grid_cells = grid_rows * grid_cols
        self.cell_offsets = struct.unpack_from(f"<{grid_cells + 1}I", raw, off)
        off += (grid_cells + 1) * 4
        self.cell_nodes = struct.unpack_from(f"<{node_count}I", raw, off)

    def find_nearest_node(self, lat: float, lon: float, max_snap_m: float = 90.0) -> tuple[int, float] | None:
        if lat < self.min_lat or lat > self.max_lat or lon < self.min_lon or lon > self.max_lon:
            return None
        r = min(self.grid_rows - 1, max(0, int((lat - self.min_lat) / self.cell_lat)))
        c = min(self.grid_cols - 1, max(0, int((lon - self.min_lon) / self.cell_lon)))
        best_idx = -1
        best_dist = max_snap_m
        for dr in (-1, 0, 1):
            rr = r + dr
            if rr < 0 or rr >= self.grid_rows:
                continue
            for dc in (-1, 0, 1):
                cc = c + dc
                if cc < 0 or cc >= self.grid_cols:
                    continue
                cell = rr * self.grid_cols + cc
                for idx in range(self.cell_offsets[cell], self.cell_offsets[cell + 1]):
                    n_idx = self.cell_nodes[idx]
                    d = haversine_meters(lat, lon, self.node_lats[n_idx], self.node_lons[n_idx])
                    if d < best_dist:
                        best_dist = d
                        best_idx = n_idx
        if best_idx < 0:
            return None
        return best_idx, best_dist

    def shortest_walk_meters(
        self,
        start_snap: tuple[int, float],
        end_snap: tuple[int, float],
        straight_m: float,
    ) -> int | None:
        start_node, start_snap_m = start_snap
        end_node, end_snap_m = end_snap
        if start_node == end_node:
            return round(start_snap_m + end_snap_m)

        end_lat = self.node_lats[end_node]
        end_lon = self.node_lons[end_node]
        max_budget = max(straight_m * 2.2 + 80.0, 450.0)

        dist: dict[int, float] = {start_node: 0.0}
        pq: list[tuple[float, float, int]] = [(haversine_meters(self.node_lats[start_node], self.node_lons[start_node], end_lat, end_lon), 0.0, start_node)]
        expansions = 0
        while pq and expansions < 4_000:
            f, g, u = heapq.heappop(pq)
            if g > dist.get(u, float("inf")):
                continue
            if u == end_node:
                return round(g + start_snap_m + end_snap_m)
            if f > max_budget:
                break
            expansions += 1
            for e in range(self.edge_offsets[u], self.edge_offsets[u + 1]):
                v = self.edge_targets[e]
                ng = g + float(self.edge_weights[e])
                if ng < dist.get(v, float("inf")) and ng <= max_budget:
                    dist[v] = ng
                    h = haversine_meters(self.node_lats[v], self.node_lons[v], end_lat, end_lon)
                    heapq.heappush(pq, (ng + h, ng, v))
        return None


RAIL_STATION_NAMES_FOLDED = {
    "poznan glowny", "poznan gorczyn", "poznan garbary", "poznan wschod",
    "poznan staroleka", "poznan junikowo", "poznan debiec", "poznan debina",
    "poznan antoninek", "poznan strzeszyn", "poznan podolany", "poznan wola",
    "poznan franowo", "poznan karolin", "poznan krzesiny", "swarzedz",
    "lubon k. poznania", "lubon k poznania", "lubon", "goleczewo",
}
KAPONIERA_ADJACENT_SURFACES = {"roosevelta", "zwierzyniecka", "sw. marcin", "sw marcin", "swiety marcin"}
GLOWNY_CLUSTER_STOPS = {"poznan glowny", "dworzec glowny", "dworzec zachodni", "most dworcowy", "matyi", "poznan glowny pkm"}


def is_rail_station_stop(stop_id: str, stop_name: str) -> bool:
    if stop_id.startswith(RAIL_ID_PREFIX):
        return True
    return fold_stop_name(stop_name) in RAIL_STATION_NAMES_FOLDED


def poznan_hub_min_transfer_sec(
    from_id: str,
    from_name: str,
    to_id: str,
    to_name: str,
    dist_m: int,
) -> int | None:
    fn = fold_stop_name(from_name)
    tn = fold_stop_name(to_name)
    f_rail = is_rail_station_stop(from_id, from_name)
    t_rail = is_rail_station_stop(to_id, to_name)

    if fn == "rondo kaponiera" and tn == "rondo kaponiera":
        if from_id == to_id:
            return None
        return 300 if dist_m >= 110 else 240
    if (fn == "rondo kaponiera" and tn in KAPONIERA_ADJACENT_SURFACES) or (tn == "rondo kaponiera" and fn in KAPONIERA_ADJACENT_SURFACES):
        return 300

    if fn in GLOWNY_CLUSTER_STOPS and tn in GLOWNY_CLUSTER_STOPS:
        if from_id == to_id:
            return None
        return 360 if ((f_rail != t_rail and dist_m >= 180) or dist_m >= 220) else 300
    if (fn in ("poznan glowny", "dworzec zachodni") and (f_rail != t_rail or tn in GLOWNY_CLUSTER_STOPS)) or (
        tn in ("poznan glowny", "dworzec zachodni") and (f_rail != t_rail or fn in GLOWNY_CLUSTER_STOPS)
    ):
        return 360 if dist_m >= 200 else 300

    if fn == "rondo rataje" and tn == "rondo rataje":
        return None if from_id == to_id else 240
    if (fn == "rondo rataje" and tn.startswith("rondo rataje")) or (tn == "rondo rataje" and fn.startswith("rondo rataje")):
        return 240

    gorczyn_set = {"gorczyn pkm", "gorczyn tramwaj", "poznan gorczyn", "gorczyn"}
    if fn in gorczyn_set and tn in gorczyn_set:
        if from_id == to_id:
            return None
        if not f_rail and not t_rail and dist_m <= 90:
            return 60 if dist_m <= 50 else 75
        return 240 if (f_rail != t_rail or dist_m >= 120) else 180

    med_hubs = {"rondo srodka", "glogowska/hetmanska", "glogowska / hetmanska", "hetmanska/glogowska", "most teatralny", "ogrody"}
    if (fn in med_hubs and tn == fn) or ("glogowska" in fn and "hetmanska" in fn and "glogowska" in tn and "hetmanska" in tn):
        return None if from_id == to_id else (240 if dist_m >= 120 else 180)

    if f_rail != t_rail:
        return 240 if dist_m >= 180 else 180
    return None


def infer_rail_zone(stop_name: str, lat: float, lon: float) -> str:
    lower = stop_name.strip().lower()
    if lower.startswith("poznań") or lower.startswith("poznan") or lower == "kiekrz":
        return "A"
    dist_km = haversine_meters(POZNAN_CENTER_LAT, POZNAN_CENTER_LON, lat, lon) / 1000.0
    if dist_km <= 16.0:
        return "B"
    if dist_km <= 28.0:
        return "C"
    return "D"


def _is_ska_bus_line(short_name: str, route_type: int) -> bool:
    if route_type not in (3, 700):
        return False
    clean = short_name.strip().upper()
    if not clean:
        return False
    digits = "".join(ch for ch in clean if ch.isdigit())
    if digits and len(digits) == 3:
        num = int(digits)
        return 400 <= num <= 499
    return False


def _infer_ska_zone(stop_name: str, lat: float, lon: float) -> str:
    lower = fold_stop_name(stop_name)
    if lower.startswith("poznan "):
        return "A"
    dist_km = haversine_meters(POZNAN_CENTER_LAT, POZNAN_CENTER_LON, lat, lon) / 1000.0
    return "B" if dist_km <= 20.0 else "C"


def get_warsaw_today() -> dt.date:
    if ZoneInfo is not None:
        try:
            return dt.datetime.now(ZoneInfo("Europe/Warsaw")).date()
        except Exception:
            pass
    return (dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=1)).date()


def stop_time_flags(r):
    pickup_type = int(r.get("pickup_type") or 0)
    drop_off_type = int(r.get("drop_off_type") or 0)
    flags = (
        (1 if (pickup_type == 3 or drop_off_type == 3) else 0)
        | (2 if pickup_type == 1 else 0)
        | (4 if drop_off_type == 1 else 0)
    )
    return flags


def build_service_masks_64(
    zf: zipfile.ZipFile,
    today: dt.date,
    min_date: dt.date | None = None,
    max_date: dt.date | None = None,
) -> dict[str, int]:
    """
    Вычисляет 64-битную маску активности каждого service_id на дни [today .. today + 63].
    Опциональные [min_date] и [max_date] обрезают календарь (calendar.txt и calendar_dates.txt)
    для бесшовной склейки текущего (`cur_`) и будущего (`next_`) расписаний в переходные дни.
    Возвращает только service_id, у которых есть хотя бы 1 активный день в окне [0..60].
    """
    masks: dict[str, int] = defaultdict(int)
    window_dates = [today + dt.timedelta(days=i) for i in range(64)]
    window_ints = [int(d.strftime("%Y%m%d")) for d in window_dates]
    window_weekdays = [d.weekday() for d in window_dates]  # 0=Mon..6=Sun
    date_to_offset = {window_ints[i]: i for i in range(64)}
    min_int = int(min_date.strftime("%Y%m%d")) if min_date is not None else None
    max_int = int(max_date.strftime("%Y%m%d")) if max_date is not None else None

    day_cols = ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    for r in read_zip_csv(zf, "calendar.txt"):
        sid = r.get("service_id", "")
        if not sid:
            continue
        try:
            sd = int(r["start_date"])
            ed = int(r["end_date"])
        except (KeyError, ValueError):
            continue
        if min_int is not None:
            sd = max(sd, min_int)
        if max_int is not None:
            ed = min(ed, max_int)
        if ed < sd or ed < window_ints[0] or sd > window_ints[63]:
            continue
        wd_flags = [r.get(col) == "1" for col in day_cols]
        m = masks[sid]
        for off in range(64):
            d_int = window_ints[off]
            if sd <= d_int <= ed and wd_flags[window_weekdays[off]]:
                m |= (1 << off)
        masks[sid] = m

    for r in read_zip_csv(zf, "calendar_dates.txt"):
        sid = r.get("service_id", "")
        if not sid:
            continue
        try:
            d_int = int(r["date"])
            ex_type = int(r["exception_type"])
        except (KeyError, ValueError):
            continue
        if min_int is not None and d_int < min_int:
            continue
        if max_int is not None and d_int > max_int:
            continue
        off = date_to_offset.get(d_int)
        if off is None:
            continue
        if ex_type == 1:
            masks[sid] |= (1 << off)
        elif ex_type == 2:
            masks[sid] &= ~(1 << off)

    active_61_mask = (1 << (CALENDAR_WINDOW_DAYS + 1)) - 1
    return {sid: m for sid, m in masks.items() if (m & active_61_mask) != 0}


@dataclass
class StopRec:
    stop_id: str
    stop_code: str
    stop_name: str
    lat: float
    lon: float
    zone_id: str
    platform_code: str
    is_rail: bool


@dataclass
class RouteRec:
    route_id: str
    agency: str
    short_name: str
    long_name: str
    route_type: int
    color: str | None
    text_color: str | None


@dataclass
class TripRec:
    trip_id: str
    route_id: str
    service_mask: int
    headsign: str
    direction_id: int
    shape_id: str
    wheelchair: int
    stop_times: list[tuple[int, str, int, int, int]]  # (seq, stop_id, arr_sec, dep_sec, flags)


def parse_ztm_feed(
    zip_path: Path,
    today: dt.date,
    stops: dict[str, StopRec],
    routes: dict[str, RouteRec],
    trips: list[TripRec],
    shapes: dict[str, list[tuple[int, float, float]]],
    raw_transfers: list[tuple[str, str, int]],
    id_prefix: str = "",
    min_date: dt.date | None = None,
    max_date: dt.date | None = None,
    on_demand_stop_ids: set[str] | None = None,
) -> set[str]:
    ztm_route_short_names: set[str] = set()
    with zipfile.ZipFile(zip_path, "r") as zf:
        raw_service_masks = build_service_masks_64(zf, today, min_date=min_date, max_date=max_date)
        service_masks = {f"{id_prefix}{sid}": m for sid, m in raw_service_masks.items()}

        for r in read_zip_csv(zf, "routes.txt"):
            rid = r.get("route_id", "")
            if not rid:
                continue
            short = (r.get("route_short_name") or rid).strip()
            agency_id = (r.get("agency_id") or "").strip() or "ZTM"
            ztm_route_short_names.add(short.upper())
            routes[rid] = RouteRec(
                route_id=rid,
                agency=agency_id,
                short_name=short,
                long_name=r.get("route_long_name", ""),
                route_type=int(r.get("route_type") or 3),
                color=r.get("route_color") or None,
                text_color=r.get("route_text_color") or None,
            )

        for r in read_zip_csv(zf, "stops.txt"):
            sid = r.get("stop_id", "")
            if not sid:
                continue
            try:
                lat = float(r.get("stop_lat", ""))
                lon = float(r.get("stop_lon", ""))
            except ValueError:
                continue
            sname = (r.get("stop_name") or sid).strip()
            stops[sid] = StopRec(
                stop_id=sid,
                stop_code=r.get("stop_code", ""),
                stop_name=sname,
                lat=lat,
                lon=lon,
                zone_id=(r.get("zone_id") or "A").strip() or "A",
                platform_code=r.get("platform_code", ""),
                is_rail=is_rail_station_stop(sid, sname),
            )

        raw_trips: dict[str, dict] = {}
        for r in read_zip_csv(zf, "trips.txt"):
            tid = r.get("trip_id", "")
            rid = r.get("route_id", "")
            sid = f"{id_prefix}{r.get('service_id', '')}"
            if tid and rid in routes and sid in service_masks:
                raw_trips[tid] = r

        st_by_trip: dict[str, list[tuple[int, str, int, int, int]]] = defaultdict(list)
        for r in read_zip_csv(zf, "stop_times.txt"):
            tid = r.get("trip_id", "")
            sid = r.get("stop_id", "")
            if tid not in raw_trips or sid not in stops:
                continue
            try:
                seq = int(r["stop_sequence"])
            except (KeyError, ValueError):
                continue
            arr = parse_gtfs_time_sec(r.get("arrival_time"))
            dep = parse_gtfs_time_sec(r.get("departure_time"))
            arr_sec = arr if arr is not None else dep
            if arr_sec is None:
                continue
            dep_sec = dep if dep is not None else arr_sec
            flags = stop_time_flags(r)
            if on_demand_stop_ids is not None and (flags & 1) != 0:
                on_demand_stop_ids.add(sid)
            st_by_trip[tid].append((seq, sid, arr_sec, dep_sec, flags))

        used_shape_ids: set[str] = set()
        for tid, t in raw_trips.items():
            sts = st_by_trip.get(tid)
            if not sts or len(sts) < 2:
                continue
            sts.sort(key=lambda x: x[0])
            raw_shid = t.get("shape_id", "")
            prefixed_shid = f"{id_prefix}{raw_shid}" if raw_shid else ""
            if raw_shid:
                used_shape_ids.add(raw_shid)
            last_stop_name = stops[sts[-1][1]].stop_name
            prefixed_sid = f"{id_prefix}{t['service_id']}"
            trips.append(TripRec(
                trip_id=f"{id_prefix}{tid}",
                route_id=t["route_id"],
                service_mask=service_masks[prefixed_sid],
                headsign=(t.get("trip_headsign") or last_stop_name).strip(),
                direction_id=int(t.get("direction_id") or 0),
                shape_id=prefixed_shid,
                wheelchair=int(t.get("wheelchair_accessible") or 0),
                stop_times=sts,
            ))

        if used_shape_ids:
            tmp_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
            for r in read_zip_csv(zf, "shapes.txt"):
                shid = r.get("shape_id", "")
                if shid not in used_shape_ids:
                    continue
                try:
                    tmp_shapes[shid].append((int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]), float(r["shape_pt_lon"])))
                except (KeyError, ValueError):
                    continue
            for shid, pts in tmp_shapes.items():
                pts.sort(key=lambda x: x[0])
                shapes[f"{id_prefix}{shid}"] = simplify_shape_dp(pts, SHAPE_SIMPLIFY_METERS)

        read_transfer_rules(zf, raw_transfers, lambda sid: sid if sid in stops else None)

    return ztm_route_short_names


def read_transfer_rules(zf, raw_transfers, resolve):
    for row in read_zip_csv(zf, "transfers.txt"):
        # A trip-specific rule must never block all other services at the stop.
        if any(row.get(k) for k in ("from_trip_id", "to_trip_id", "from_route_id", "to_route_id")):
            continue
        origin = resolve(row.get("from_stop_id", ""))
        target = resolve(row.get("to_stop_id", ""))
        if not origin or not target:
            continue
        if row.get("transfer_type") == "3":
            raw_transfers.append((origin, target, -1))
        elif origin != target:
            raw_transfers.append((origin, target, int(row.get("min_transfer_time") or 120)))


def parse_rail_feed(
    rail_zip_path: Path,
    today: dt.date,
    stops: dict[str, StopRec],
    routes: dict[str, RouteRec],
    trips: list[TripRec],
    shapes: dict[str, list[tuple[int, float, float]]],
    raw_transfers: list[tuple[str, str, int]],
) -> tuple[int, int]:
    """Добавляет KW/Polregio в радиусе 40 км от Познани и в окне [today..today+60]."""
    with zipfile.ZipFile(rail_zip_path, "r") as zf:
        all_agencies: dict[str, dict] = {}
        for r in read_zip_csv(zf, "agency.txt"):
            aid = r.get("agency_id", "")
            if aid in RAIL_AGENCIES:
                all_agencies[aid] = r
        if not all_agencies:
            for r in read_zip_csv(zf, "agency.txt"):
                aid = r.get("agency_id") or "KW"
                name = r.get("agency_name", "").lower()
                if "wielkopolsk" in name or "polregio" in name:
                    all_agencies[aid] = r
        if not all_agencies:
            return 0, 0

        service_masks = build_service_masks_64(zf, today)
        if not service_masks:
            return 0, 0

        raw_stops: dict[str, dict] = {}
        for r in read_zip_csv(zf, "stops.txt"):
            sid = r.get("stop_id", "")
            if not sid:
                continue
            try:
                lat = float(r.get("stop_lat", ""))
                lon = float(r.get("stop_lon", ""))
            except ValueError:
                continue
            if (
                POZNAN_MIN_LAT <= lat <= POZNAN_MAX_LAT
                and POZNAN_MIN_LON <= lon <= POZNAN_MAX_LON
                and haversine_meters(POZNAN_CENTER_LAT, POZNAN_CENTER_LON, lat, lon) <= RAIL_RADIUS_METERS
            ):
                raw_stops[sid] = r

        if not raw_stops:
            return 0, 0

        allowed_routes: dict[str, dict] = {}
        for r in read_zip_csv(zf, "routes.txt"):
            rid = r.get("route_id", "")
            aid = r.get("agency_id", "") or next(iter(all_agencies))
            if not rid or aid not in all_agencies:
                continue
            rtype = int(r.get("route_type") or 2)
            if rtype not in (2, 100, 101, 102, 103, 106, 109):
                continue
            allowed_routes[rid] = r

        raw_trips: dict[str, dict] = {}
        for r in read_zip_csv(zf, "trips.txt"):
            tid = r.get("trip_id", "")
            rid = r.get("route_id", "")
            sid = r.get("service_id", "")
            if tid and rid in allowed_routes and sid in service_masks:
                raw_trips[tid] = r

        st_by_trip: dict[str, list[tuple[int, str, int, int, int]]] = defaultdict(list)
        for r in read_zip_csv(zf, "stop_times.txt"):
            tid = r.get("trip_id", "")
            sid = r.get("stop_id", "")
            if tid not in raw_trips or sid not in raw_stops:
                continue
            try:
                seq = int(r["stop_sequence"])
            except (KeyError, ValueError):
                continue
            arr = parse_gtfs_time_sec(r.get("arrival_time"))
            dep = parse_gtfs_time_sec(r.get("departure_time"))
            arr_sec = arr if arr is not None else dep
            if arr_sec is None:
                continue
            dep_sec = dep if dep is not None else arr_sec
            st_by_trip[tid].append((seq, sid, arr_sec, dep_sec, stop_time_flags(r)))

        used_stops: set[str] = set()
        used_routes: set[str] = set()
        used_shapes: set[str] = set()
        added_trips = 0

        for tid, t in raw_trips.items():
            sts = st_by_trip.get(tid)
            if not sts or len(sts) < 2:
                continue
            sts.sort(key=lambda x: x[0])
            used_routes.add(t["route_id"])
            shid = t.get("shape_id", "")
            if shid:
                used_shapes.add(shid)
            pref_sts = []
            for seq, sid, arr_sec, dep_sec, fl in sts:
                used_stops.add(sid)
                pref_sts.append((seq, RAIL_ID_PREFIX + sid, arr_sec, dep_sec, fl))
            last_name = (raw_stops[sts[-1][1]].get("stop_name") or "").strip()
            trips.append(TripRec(
                trip_id=RAIL_ID_PREFIX + tid,
                route_id=RAIL_ID_PREFIX + t["route_id"],
                service_mask=service_masks[t["service_id"]],
                headsign=(t.get("trip_headsign") or last_name).strip(),
                direction_id=int(t.get("direction_id") or 0),
                shape_id=(RAIL_ID_PREFIX + shid) if shid else "",
                wheelchair=int(t.get("wheelchair_accessible") or 0),
                stop_times=pref_sts,
            ))
            added_trips += 1

        for rid in used_routes:
            r = allowed_routes[rid]
            aid = r.get("agency_id") or next(iter(all_agencies))
            agency_code = "KW" if "KW" in aid.upper() else "REG"
            short = (r.get("route_short_name") or rid).strip()
            routes[RAIL_ID_PREFIX + rid] = RouteRec(
                route_id=RAIL_ID_PREFIX + rid,
                agency=agency_code,
                short_name=short,
                long_name=r.get("route_long_name", ""),
                route_type=2,
                color=r.get("route_color") or ("E6000A" if agency_code == "KW" else "1E4E8C"),
                text_color=r.get("route_text_color") or "FFFFFF",
            )

        for sid in used_stops:
            s = raw_stops[sid]
            lat = float(s["stop_lat"])
            lon = float(s["stop_lon"])
            name = (s.get("stop_name") or sid).strip()
            pref_sid = RAIL_ID_PREFIX + sid
            stops[pref_sid] = StopRec(
                stop_id=pref_sid,
                stop_code=s.get("stop_code", ""),
                stop_name=name,
                lat=lat,
                lon=lon,
                zone_id=infer_rail_zone(name, lat, lon),
                platform_code=s.get("platform_code", ""),
                is_rail=True,
            )

        if used_shapes:
            tmp_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
            for r in read_zip_csv(zf, "shapes.txt"):
                shid = r.get("shape_id", "")
                if shid not in used_shapes:
                    continue
                try:
                    lat = float(r["shape_pt_lat"])
                    lon = float(r["shape_pt_lon"])
                    seq = int(r["shape_pt_sequence"])
                except (KeyError, ValueError):
                    continue
                if (POZNAN_MIN_LAT - 0.10) <= lat <= (POZNAN_MAX_LAT + 0.10) and (POZNAN_MIN_LON - 0.15) <= lon <= (POZNAN_MAX_LON + 0.15):
                    tmp_shapes[shid].append((seq, lat, lon))
            for shid, pts in tmp_shapes.items():
                pts.sort(key=lambda x: x[0])
                shapes[RAIL_ID_PREFIX + shid] = simplify_shape_dp(pts, SHAPE_SIMPLIFY_METERS)

        read_transfer_rules(zf, raw_transfers, lambda sid: RAIL_ID_PREFIX + sid if sid in used_stops else None)
        return len(used_stops), added_trips


def parse_ska_feed(
    ska_zip_path: Path,
    today: dt.date,
    ztm_route_short_names: set[str],
    stops: dict[str, StopRec],
    routes: dict[str, RouteRec],
    trips: list[TripRec],
    shapes: dict[str, list[tuple[int, float, float]]],
    raw_transfers: list[tuple[str, str, int]],
    on_demand_stop_ids: set[str] | None = None,
) -> tuple[int, int, int]:
    """Добавляет SKA (400–499, дедупликация с ZTM по номеру и общим остановкам <= 25 м)."""
    with zipfile.ZipFile(ska_zip_path, "r") as zf:
        service_masks = build_service_masks_64(zf, today)
        if not service_masks:
            return 0, 0, 0

        allowed_routes: dict[str, dict] = {}
        for r in read_zip_csv(zf, "routes.txt"):
            rid = r.get("route_id", "")
            if not rid:
                continue
            short = (r.get("route_short_name") or rid).strip()
            rtype = int(r.get("route_type") or 3)
            if not _is_ska_bus_line(short, rtype):
                continue
            if short.upper() in ztm_route_short_names:
                continue
            allowed_routes[rid] = r

        if not allowed_routes:
            return 0, 0, 0

        raw_stops: dict[str, dict] = {}
        for r in read_zip_csv(zf, "stops.txt"):
            sid = r.get("stop_id", "")
            if not sid:
                continue
            try:
                lat = float(r.get("stop_lat", ""))
                lon = float(r.get("stop_lon", ""))
            except ValueError:
                continue
            if POZNAN_MIN_LAT <= lat <= POZNAN_MAX_LAT and POZNAN_MIN_LON <= lon <= POZNAN_MAX_LON:
                raw_stops[sid] = r

        raw_trips: dict[str, dict] = {}
        for r in read_zip_csv(zf, "trips.txt"):
            tid = r.get("trip_id", "")
            rid = r.get("route_id", "")
            sid = r.get("service_id", "")
            if tid and rid in allowed_routes and sid in service_masks:
                raw_trips[tid] = r

        st_by_trip: dict[str, list[tuple[int, str, int, int, int]]] = defaultdict(list)
        for r in read_zip_csv(zf, "stop_times.txt"):
            tid = r.get("trip_id", "")
            sid = r.get("stop_id", "")
            if tid not in raw_trips or sid not in raw_stops:
                continue
            try:
                seq = int(r["stop_sequence"])
            except (KeyError, ValueError):
                continue
            arr = parse_gtfs_time_sec(r.get("arrival_time"))
            dep = parse_gtfs_time_sec(r.get("departure_time"))
            arr_sec = arr if arr is not None else dep
            if arr_sec is None:
                continue
            dep_sec = dep if dep is not None else arr_sec
            flags = stop_time_flags(r)
            st_by_trip[tid].append((seq, sid, arr_sec, dep_sec, flags))

        ztm_by_folded: dict[str, list[StopRec]] = defaultdict(list)
        for st in stops.values():
            if not st.stop_id.startswith(RAIL_ID_PREFIX) and not st.stop_id.startswith(SKA_ID_PREFIX):
                ztm_by_folded[fold_stop_name(st.stop_name)].append(st)

        used_stops: set[str] = set()
        used_routes: set[str] = set()
        used_shapes: set[str] = set()
        valid_tids = [tid for tid, sts in st_by_trip.items() if len(sts) >= 2]
        if not valid_tids:
            return 0, 0, 0

        for tid in valid_tids:
            t = raw_trips[tid]
            used_routes.add(t["route_id"])
            shid = t.get("shape_id", "")
            if shid:
                used_shapes.add(shid)
            for _, sid, _, _, _ in st_by_trip[tid]:
                used_stops.add(sid)

        stop_id_map: dict[str, str] = {}
        new_stops = 0
        for sid in used_stops:
            s = raw_stops[sid]
            lat = float(s["stop_lat"])
            lon = float(s["stop_lon"])
            name = (s.get("stop_name") or sid).strip()
            folded = fold_stop_name(name)
            matched = None
            for zst in ztm_by_folded.get(folded, ()):
                if haversine_meters(lat, lon, zst.lat, zst.lon) <= 25.0:
                    matched = zst.stop_id
                    break
            if matched is not None:
                stop_id_map[sid] = matched
            else:
                pref_sid = SKA_ID_PREFIX + sid
                stop_id_map[sid] = pref_sid
                zone = (s.get("zone_id") or "").strip() or _infer_ska_zone(name, lat, lon)
                stops[pref_sid] = StopRec(
                    stop_id=pref_sid,
                    stop_code=s.get("stop_code", ""),
                    stop_name=name,
                    lat=lat,
                    lon=lon,
                    zone_id=zone,
                    platform_code=s.get("platform_code", ""),
                    is_rail=False,
                )
                new_stops += 1

        for rid in used_routes:
            r = allowed_routes[rid]
            short = (r.get("route_short_name") or rid).strip()
            routes[SKA_ID_PREFIX + rid] = RouteRec(
                route_id=SKA_ID_PREFIX + rid,
                agency="SKA",
                short_name=short,
                long_name=r.get("route_long_name", ""),
                route_type=3,
                color=r.get("route_color") or "0B6E4F",
                text_color=r.get("route_text_color") or "FFFFFF",
            )

        for tid in valid_tids:
            t = raw_trips[tid]
            sts = sorted(st_by_trip[tid], key=lambda x: x[0])
            mapped_sts = [(seq, stop_id_map[sid], arr, dep, fl) for seq, sid, arr, dep, fl in sts]
            if on_demand_stop_ids is not None:
                for _, mapped_sid, _, _, fl in mapped_sts:
                    if (fl & 1) != 0:
                        on_demand_stop_ids.add(mapped_sid)
            last_name = (raw_stops[sts[-1][1]].get("stop_name") or "").strip()
            shid = t.get("shape_id", "")
            trips.append(TripRec(
                trip_id=SKA_ID_PREFIX + tid,
                route_id=SKA_ID_PREFIX + t["route_id"],
                service_mask=service_masks[t["service_id"]],
                headsign=(t.get("trip_headsign") or last_name).strip(),
                direction_id=int(t.get("direction_id") or 0),
                shape_id=(SKA_ID_PREFIX + shid) if shid else "",
                wheelchair=int(t.get("wheelchair_accessible") or 0),
                stop_times=mapped_sts,
            ))

        if used_shapes:
            tmp_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
            for r in read_zip_csv(zf, "shapes.txt"):
                shid = r.get("shape_id", "")
                if shid not in used_shapes:
                    continue
                try:
                    tmp_shapes[shid].append((int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]), float(r["shape_pt_lon"])))
                except (KeyError, ValueError):
                    continue
            for shid, pts in tmp_shapes.items():
                pts.sort(key=lambda x: x[0])
                shapes[SKA_ID_PREFIX + shid] = simplify_shape_dp(pts, SHAPE_SIMPLIFY_METERS)

        read_transfer_rules(zf, raw_transfers, stop_id_map.get)
        return new_stops, len(used_routes), len(valid_tids)


def _pad_to_8(buf: bytearray) -> None:
    rem = len(buf) & 7
    if rem:
        buf.extend(b"\x00" * (8 - rem))


def _encode_zone_bits(zone_id: str) -> int:
    z = (zone_id or "A").strip().upper()
    if z.startswith("B"):
        return 1
    if z.startswith("C"):
        return 2
    if z.startswith("D"):
        return 3
    return 0


def _is_on_demand_name(name: str) -> bool:
    low = name.lower()
    return "n/ż" in low or "n/z" in low or "(nż)" in low or " nż" in low or "na żądanie" in low


def build_hybrid_artifacts(
    zip_path: Path,
    output_dir: Path,
    rail_zip_path: Path | None = None,
    ska_zip_path: Path | None = None,
    ztm_zip_sha256: str | None = None,
    ztm_etag: str | None = None,
    ztm_last_modified: str | None = None,
    feed_version: str | None = None,
    pedestrian_graph_path: Path | None = None,
    next_ztm_zip_path: Path | None = None,
    transition_date: dt.date | None = None,
    today_override: dt.date | None = None,
    source_hashes: dict | None = None,
    rail_source_url: str | None = None,
    rail_retrieved_at: str | None = None,
) -> dict:
    output_dir.mkdir(parents=True, exist_ok=True)
    today = today_override or get_warsaw_today()
    # base_epoch_day всегда выставляется не позже сегодняшней даты по Варшаве (dayOffset == 0 -> today)
    base_epoch_day = (today - dt.date(1970, 1, 1)).days

    stops: dict[str, StopRec] = {}
    routes: dict[str, RouteRec] = {}
    trips: list[TripRec] = []
    shapes: dict[str, list[tuple[int, float, float]]] = {}
    raw_transfers: list[tuple[str, str, int]] = []
    on_demand_stop_ids: set[str] = set()

    if next_ztm_zip_path is not None and next_ztm_zip_path.exists() and transition_date is not None:
        cutoff_date = transition_date - dt.timedelta(days=1)
        assert cutoff_date >= today or transition_date <= today, (
            f"Unexpected transition cutoff: today={today}, cutoff={cutoff_date}, transition={transition_date}"
        )
        print(
            f"Transition-day ZTM merge: current ({zip_path.name}, <= {cutoff_date.isoformat()} inclusive) "
            f"+ next ({next_ztm_zip_path.name}, >= {transition_date.isoformat()})..."
        )
        cur_names = parse_ztm_feed(
            zip_path,
            today,
            stops,
            routes,
            trips,
            shapes,
            raw_transfers,
            id_prefix="cur_",
            max_date=cutoff_date,
            on_demand_stop_ids=on_demand_stop_ids,
        )
        next_names = parse_ztm_feed(
            next_ztm_zip_path,
            today,
            stops,
            routes,
            trips,
            shapes,
            raw_transfers,
            id_prefix="next_",
            min_date=transition_date,
            on_demand_stop_ids=on_demand_stop_ids,
        )
        ztm_short_names = cur_names | next_names
    else:
        ztm_short_names = parse_ztm_feed(
            zip_path,
            today,
            stops,
            routes,
            trips,
            shapes,
            raw_transfers,
            on_demand_stop_ids=on_demand_stop_ids,
        )
    ztm_trips_count = len(trips)
    day0_ztm_trips = sum(1 for t in trips if (t.service_mask & 1) != 0)
    print(f"ZTM trips merged: total={ztm_trips_count}, active today ({today.isoformat()}, bit 0)={day0_ztm_trips}")
    if day0_ztm_trips == 0:
        print(f"WARNING: No active ZTM trips found for today ({today.isoformat()}) in merged feed!")

    rail_stops_count = 0
    rail_trips_count = 0
    if rail_zip_path is not None and rail_zip_path.exists():
        print(f"Merging regional rail GTFS (KW + Polregio, <=40 km) from {rail_zip_path}...")
        rail_stops_count, rail_trips_count = parse_rail_feed(rail_zip_path, today, stops, routes, trips, shapes, raw_transfers)
        print(f"Merged rail: {rail_stops_count} stops, {rail_trips_count} trips.")

    ska_stops_count = 0
    ska_routes_count = 0
    ska_trips_count = 0
    if ska_zip_path is not None and ska_zip_path.exists():
        print(f"Merging Swarzędz SKA GTFS (400-499, deduplicated) from {ska_zip_path}...")
        ska_stops_count, ska_routes_count, ska_trips_count = parse_ska_feed(
            ska_zip_path, today, ztm_short_names, stops, routes, trips, shapes, raw_transfers,
            on_demand_stop_ids=on_demand_stop_ids,
        )
        print(f"Merged external SKA: {ska_stops_count} stops, {ska_routes_count} routes, {ska_trips_count} trips.")

    # Учитываем в статистике линии SPK Swarzędz (agency_id = "11"), официально входящие в GTFS ZTM Poznań
    spk_stop_ids: set[str] = set()
    spk_route_ids: set[str] = set()
    spk_trips = 0
    for tr in trips:
        r = routes.get(tr.route_id)
        if r is not None and r.agency == SPK_SWARZEDZ_AGENCY_ID:
            spk_trips += 1
            spk_route_ids.add(tr.route_id)
            for _, sid, _, _, _ in tr.stop_times:
                spk_stop_ids.add(sid)
    if spk_trips > 0:
        ska_stops_count += len(spk_stop_ids)
        ska_routes_count += len(spk_route_ids)
        ska_trips_count += spk_trips
        print(f"Included SPK Swarzędz (ZTM agency_id={SPK_SWARZEDZ_AGENCY_ID}): {len(spk_stop_ids)} stops, {len(spk_route_ids)} routes, {spk_trips} trips.")

    # Оставляем только остановки, реально используемые хотя бы в одном рейсе (или при наличии пересадок)
    used_stop_ids: set[str] = set()
    for tr in trips:
        for _, sid, _, _, _ in tr.stop_times:
            used_stop_ids.add(sid)
    sorted_stop_ids = sorted(
        used_stop_ids,
        key=lambda sid: (round(stops[sid].lat, 6), round(stops[sid].lon, 6), sid),
    )
    stop_id_to_idx = {sid: idx for idx, sid in enumerate(sorted_stop_ids)}
    num_stops = len(sorted_stop_ids)

    # Кластеризация остановок по нормализованному названию -> stopGroupId
    folded_to_group: dict[str, int] = {}
    stop_group_ids: list[int] = []
    group_to_stop_indices: dict[int, list[int]] = defaultdict(list)
    for idx, sid in enumerate(sorted_stop_ids):
        folded = fold_stop_name(stops[sid].stop_name)
        gid = folded_to_group.get(folded)
        if gid is None:
            gid = len(folded_to_group)
            folded_to_group[folded] = gid
        stop_group_ids.append(gid)
        group_to_stop_indices[gid].append(idx)

    # Дедупликация полилиний shapes_ui (4 м Дуглас-Пекер + Google Polyline)
    polyline_to_shape_id: dict[str, str] = {}
    shape_id_map: dict[str, str] = {}
    shapes_ui_rows: list[tuple[str, str]] = []
    for shid, pts in sorted(shapes.items()):
        if len(pts) < 2:
            continue
        poly = encode_google_polyline(pts)
        canonical = polyline_to_shape_id.get(poly)
        if canonical is None:
            polyline_to_shape_id[poly] = shid
            shape_id_map[shid] = shid
            shapes_ui_rows.append((shid, poly))
        else:
            shape_id_map[shid] = canonical

    # Дедупликация routes_ui по (route_id, headsign, canonical_shape_id)
    route_ui_key_to_idx: dict[tuple[str, str, str], int] = {}
    routes_ui_rows: list[tuple[int, str, str, str, int, str | None, str | None, str, str, str | None]] = []

    # Группировка рейсов в паттерны: (route_ui_idx, tuple(stop_indices))
    pattern_trips_map: dict[tuple[int, tuple[int, ...], bytes], list[TripRec]] = defaultdict(list)
    for tr in trips:
        r = routes[tr.route_id]
        canon_shape = shape_id_map.get(tr.shape_id, "")
        rui_key = (tr.route_id, tr.headsign, canon_shape)
        rui_idx = route_ui_key_to_idx.get(rui_key)
        if rui_idx is None:
            rui_idx = len(routes_ui_rows)
            route_ui_key_to_idx[rui_key] = rui_idx
            routes_ui_rows.append((
                rui_idx,
                r.route_id,
                r.short_name,
                r.long_name,
                r.route_type,
                r.color,
                r.text_color,
                r.agency,
                tr.headsign,
                canon_shape if canon_shape else None,
            ))
        stop_seq = tuple(stop_id_to_idx[sid] for _, sid, _, _, _ in tr.stop_times)
        # A vehicle that skips a drop-off cannot dominate the next one that serves it.
        restrictions = bytes(flags & 6 for _, _, _, _, flags in tr.stop_times)
        pattern_trips_map[(rui_idx, stop_seq, restrictions)].append(tr)

    sorted_pattern_keys = sorted(pattern_trips_map)
    num_patterns = len(sorted_pattern_keys)

    pattern_stop_offsets = [0]
    pattern_stops: list[int] = []
    pattern_trip_offsets = [0]
    pattern_route_ui_idx: list[int] = []

    stop_to_patterns_list: list[list[int]] = [[] for _ in range(num_stops)]
    stop_flags = [0] * num_stops
    for idx, sid in enumerate(sorted_stop_ids):
        st = stops[sid]
        fl = _encode_zone_bits(st.zone_id)
        if st.is_rail:
            fl |= (1 << 3)
        if _is_on_demand_name(st.stop_name) or sid in on_demand_stop_ids:
            fl |= (1 << 4)
        fl |= ((stop_group_ids[idx] & 0xFFFF) << 16)
        stop_flags[idx] = fl

    trip_service_masks: list[int] = []
    trip_first_dep_sec: list[int] = []
    trip_stop_time_offsets = [0]
    trip_pattern_idx: list[int] = []
    accessibility = bytearray()
    time_flags = bytearray()
    stop_times_delta: list[int] = []
    rt_pairs: list[tuple[int, int]] = []

    for p_idx, p_key in enumerate(sorted_pattern_keys):
        rui_idx, stop_seq, _ = p_key
        pattern_route_ui_idx.append(rui_idx)
        pattern_stops.extend(stop_seq)
        pattern_stop_offsets.append(len(pattern_stops))

        for pos, s_idx in enumerate(stop_seq):
            packed = ((p_idx & 0xFFFFF) << 12) | (pos & 0xFFF)
            stop_to_patterns_list[s_idx].append(packed)

        p_trips = pattern_trips_map[p_key]
        # Строгая сортировка по времени отправления с первой остановки
        p_trips.sort(key=lambda t: (t.stop_times[0][3], t.trip_id))

        for tr in p_trips:
            t_idx = len(trip_service_masks)
            first_dep = tr.stop_times[0][3]
            m = tr.service_mask
            signed_mask = m - (1 << 64) if m >= (1 << 63) else m
            trip_service_masks.append(signed_mask)
            trip_first_dep_sec.append(first_dep)
            trip_pattern_idx.append(p_idx)
            accessibility.append(tr.wheelchair)
            rt_pairs.append((fnv1a_64_signed(tr.trip_id), t_idx))

            for _, _, arr_sec, dep_sec, st_flags in tr.stop_times:
                arr_d = max(0, min(65535, arr_sec - first_dep))
                dep_d = max(0, min(65535, dep_sec - first_dep))
                stop_times_delta.append(((dep_d & 0xFFFF) << 16) | (arr_d & 0xFFFF))
                time_flags.append(st_flags)
            trip_stop_time_offsets.append(len(stop_times_delta))

        pattern_trip_offsets.append(len(trip_service_masks))

    num_trips = len(trip_service_masks)
    num_stop_times = len(stop_times_delta)

    stop_pattern_offsets = [0]
    stop_patterns: list[int] = []
    for s_idx in range(num_stops):
        stop_patterns.extend(stop_to_patterns_list[s_idx])
        stop_pattern_offsets.append(len(stop_patterns))

    # Предрасчёт пересадок и кластеров (transfers.txt + кластеры имён + 350м город / 700м ж/д + матрица хабов)
    ped_graph = None
    if pedestrian_graph_path is not None and pedestrian_graph_path.exists():
        try:
            ped_graph = PtwgPedestrianGraph(pedestrian_graph_path)
            print(f"Loaded OSM pedestrian graph ({ped_graph.node_count} nodes) for transfer precomputation.")
        except Exception as exc:
            print(f"WARNING: Could not load pedestrian graph {pedestrian_graph_path}: {exc}")

    transfer_adj: list[dict[int, tuple[int, int, int]]] = [{} for _ in range(num_stops)]
    blocked = set()
    for f_id, t_id, min_t in raw_transfers:
        fi = stop_id_to_idx.get(f_id)
        ti = stop_id_to_idx.get(t_id)
        if fi is None or ti is None:
            continue
        if min_t < 0:
            blocked.add((fi, ti))
            transfer_adj[fi].pop(ti, None)
            continue
        if (fi, ti) in blocked:
            continue
        dist_m = round(haversine_meters(stops[f_id].lat, stops[f_id].lon, stops[t_id].lat, stops[t_id].lon))
        hub_min = poznan_hub_min_transfer_sec(f_id, stops[f_id].stop_name, t_id, stops[t_id].stop_name, dist_m)
        w = max(min_t, hub_min or 0, math.ceil(dist_m / WALKING_SPEED_MPS))
        prev = transfer_adj[fi].get(ti)
        if prev is None or w < prev[0]:
            transfer_adj[fi][ti] = (w, dist_m, max(min_t, hub_min or 0))

    # Пространственная сетка для 350 м (город) и 700 м (ж/д) + кластеры с тем же именем
    grid: dict[tuple[int, int], list[int]] = defaultdict(list)
    stop_snaps: list[tuple[int, float] | None] = [None] * num_stops
    for idx, sid in enumerate(sorted_stop_ids):
        st = stops[sid]
        grid[(math.floor(st.lat / CELL_LAT_DEG), math.floor(st.lon / CELL_LON_DEG))].append(idx)
        if ped_graph is not None:
            stop_snaps[idx] = ped_graph.find_nearest_node(st.lat, st.lon)

    for s_idx, sid in enumerate(sorted_stop_ids):
        st = stops[sid]
        c_lat = math.floor(st.lat / CELL_LAT_DEG)
        c_lon = math.floor(st.lon / CELL_LON_DEG)
        s_snap = stop_snaps[s_idx]
        # Проверяем в радиусе 2 ячеек (~1 км), чтобы точно покрыть 700 м до ж/д
        for d_lat in (-2, -1, 0, 1, 2):
            for d_lon in (-2, -1, 0, 1, 2):
                for t_idx in grid.get((c_lat + d_lat, c_lon + d_lon), ()):
                    if t_idx == s_idx or t_idx in transfer_adj[s_idx] or (s_idx, t_idx) in blocked:
                        continue
                    tt = stops[sorted_stop_ids[t_idx]]
                    same_group = stop_group_ids[s_idx] == stop_group_ids[t_idx]
                    max_dist = RAIL_FOOTPATH_MAX_METERS if (st.is_rail or tt.is_rail) else FOOTPATH_MAX_METERS
                    straight = haversine_meters(st.lat, st.lon, tt.lat, tt.lon)
                    if straight <= max_dist or same_group:
                        real_dist = straight
                        if ped_graph is not None and straight > 25.0 and s_snap is not None and stop_snaps[t_idx] is not None:
                            routed = ped_graph.shortest_walk_meters(s_snap, stop_snaps[t_idx], straight)
                            if routed is not None and routed <= max_dist * 2.2:
                                real_dist = float(routed)
                        elif straight > 35.0:
                            real_dist = straight * 1.18
                        dist_int = round(real_dist)
                        walk_sec = max(15, math.ceil(real_dist / WALKING_SPEED_MPS))
                        hub_min = poznan_hub_min_transfer_sec(sid, st.stop_name, tt.stop_id, tt.stop_name, dist_int)
                        if hub_min is not None:
                            walk_sec = max(walk_sec, hub_min)
                        transfer_adj[s_idx][t_idx] = (walk_sec, dist_int, hub_min or 0)

    transfer_offsets = [0]
    transfer_details = bytearray()
    transfer_data: list[int] = []
    for s_idx in range(num_stops):
        for t_idx, (walk_sec, meters, minimum) in sorted(transfer_adj[s_idx].items()):
            transfer_details.extend(struct.pack("<ii", meters, minimum))
            packed = ((t_idx & 0xFFFFFFFF) << 32) | (walk_sec & 0xFFFFFFFF)
            transfer_data.append(packed)
        transfer_offsets.append(len(transfer_data))
    num_transfers = len(transfer_data)

    # Сортировка RtLookup по 64-битному знаковому хэшу
    rt_pairs.sort(key=lambda x: x[0])
    rt_hashes = [p[0] for p in rt_pairs]
    rt_trip_indices = [p[1] for p in rt_pairs]

    # --- Сборка бинарного файла raptor_engine.bin ---
    buf = bytearray(64)  # резерв под Header (64 байта)

    off_stops = len(buf)
    buf.extend(struct.pack(f"<{len(stop_pattern_offsets)}i", *stop_pattern_offsets))
    if stop_patterns:
        buf.extend(struct.pack(f"<{len(stop_patterns)}i", *stop_patterns))
    if stop_flags:
        buf.extend(struct.pack(f"<{len(stop_flags)}i", *stop_flags))
    _pad_to_8(buf)

    off_patterns = len(buf)
    buf.extend(struct.pack(f"<{len(pattern_stop_offsets)}i", *pattern_stop_offsets))
    if pattern_stops:
        buf.extend(struct.pack(f"<{len(pattern_stops)}i", *pattern_stops))
    buf.extend(struct.pack(f"<{len(pattern_trip_offsets)}i", *pattern_trip_offsets))
    if pattern_route_ui_idx:
        buf.extend(struct.pack(f"<{len(pattern_route_ui_idx)}i", *pattern_route_ui_idx))
    _pad_to_8(buf)

    off_trips = len(buf)
    if trip_service_masks:
        buf.extend(struct.pack(f"<{len(trip_service_masks)}q", *trip_service_masks))
    if trip_first_dep_sec:
        buf.extend(struct.pack(f"<{len(trip_first_dep_sec)}i", *trip_first_dep_sec))
    buf.extend(struct.pack(f"<{len(trip_stop_time_offsets)}i", *trip_stop_time_offsets))
    if trip_pattern_idx:
        buf.extend(struct.pack(f"<{len(trip_pattern_idx)}i", *trip_pattern_idx))
    _pad_to_8(buf)

    off_stop_times = len(buf)
    if stop_times_delta:
        buf.extend(struct.pack(f"<{len(stop_times_delta)}I", *stop_times_delta))
    _pad_to_8(buf)

    off_transfers = len(buf)
    if transfer_data:
        buf.extend(struct.pack(f"<{len(transfer_data)}q", *transfer_data))
    buf.extend(struct.pack(f"<{len(transfer_offsets)}i", *transfer_offsets))
    _pad_to_8(buf)

    off_rt_lookup = len(buf)
    if rt_hashes:
        buf.extend(struct.pack(f"<{len(rt_hashes)}q", *rt_hashes))
    if rt_trip_indices:
        buf.extend(struct.pack(f"<{len(rt_trip_indices)}i", *rt_trip_indices))
    _pad_to_8(buf)

    # Optional CRC-covered trailer. Existing PYRT v1 readers use the original offsets.
    buf.extend(b"RFL1")
    buf.extend(accessibility)
    buf.extend(time_flags)
    buf.extend(transfer_details)
    buf.extend(struct.pack("<I", len(blocked)))
    for fi, ti in sorted(blocked):
        buf.extend(struct.pack("<ii", fi, ti))
    _pad_to_8(buf)
    total_size = len(buf)
    struct.pack_into(
        "<4sIiI12i",
        buf,
        0,
        PYRT_MAGIC,
        PYRT_VERSION,
        base_epoch_day,
        0,  # crc32 placeholder
        num_stops,
        num_patterns,
        num_trips,
        num_stop_times,
        num_transfers,
        off_stops,
        off_patterns,
        off_trips,
        off_stop_times,
        off_transfers,
        off_rt_lookup,
        total_size,
    )
    crc32_val = zlib.crc32(buf) & 0xFFFFFFFF
    struct.pack_into("<I", buf, 12, crc32_val)

    bin_path = output_dir / "raptor_engine.bin"
    bin_gz_path = output_dir / "raptor_engine.bin.gz"
    bin_path.write_bytes(buf)
    with bin_path.open("rb") as src, gzip.open(bin_gz_path, "wb", compresslevel=9) as dst:
        shutil.copyfileobj(src, dst, length=64 * 1024)

    # --- Сборка лёгкой базы ui_meta.db ---
    ui_db_path = output_dir / "ui_meta.db"
    ui_db_gz_path = output_dir / "ui_meta.db.gz"
    if ui_db_path.exists():
        ui_db_path.unlink()

    conn = sqlite3.connect(str(ui_db_path))
    cur = conn.cursor()
    cur.executescript("""
        PRAGMA page_size = 4096;
        CREATE TABLE stops_ui (
            raptor_stop_idx INTEGER PRIMARY KEY,
            stop_id TEXT NOT NULL UNIQUE,
            stop_code TEXT NOT NULL,
            stop_name TEXT NOT NULL,
            stop_name_folded TEXT NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL,
            zone_id TEXT NOT NULL,
            platform_code TEXT NOT NULL,
            stop_group_id INTEGER NOT NULL,
            is_rail INTEGER NOT NULL
        );
        CREATE VIRTUAL TABLE stops_fts USING fts5(
            stop_name_folded,
            stop_name,
            stop_code,
            content='stops_ui',
            content_rowid='raptor_stop_idx'
        );
        CREATE TABLE routes_ui (
            route_ui_idx INTEGER PRIMARY KEY,
            route_id TEXT NOT NULL,
            short_name TEXT NOT NULL,
            long_name TEXT NOT NULL,
            route_type INTEGER NOT NULL,
            color TEXT,
            text_color TEXT,
            agency TEXT NOT NULL,
            headsign TEXT NOT NULL,
            shape_id TEXT
        );
        CREATE INDEX idx_routes_ui_route_id ON routes_ui(route_id);
        CREATE TABLE shapes_ui (
            shape_id TEXT PRIMARY KEY,
            polyline TEXT NOT NULL
        );
        CREATE TABLE meta (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL
        );
    """)

    stops_ui_rows = []
    for idx, sid in enumerate(sorted_stop_ids):
        st = stops[sid]
        stops_ui_rows.append((
            idx,
            st.stop_id,
            st.stop_code,
            st.stop_name,
            fold_stop_name(st.stop_name),
            round(st.lat, 6),
            round(st.lon, 6),
            st.zone_id,
            st.platform_code,
            stop_group_ids[idx],
            1 if st.is_rail else 0,
        ))
    cur.executemany("INSERT INTO stops_ui VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", stops_ui_rows)
    cur.execute("INSERT INTO stops_fts(stops_fts) VALUES ('rebuild')")
    cur.executemany("INSERT INTO routes_ui VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", routes_ui_rows)
    cur.executemany("INSERT INTO shapes_ui VALUES (?, ?)", shapes_ui_rows)

    resolved_zip_sha256 = ztm_zip_sha256 or sha256_file(zip_path)
    resolved_feed_version = feed_version or extract_feed_version(zip_path)
    attributions_meta: list[dict[str, str]] = []
    attributions_meta.extend(extract_gtfs_attributions(zip_path, "ztm"))
    if rail_zip_path is not None and rail_zip_path.exists() and rail_trips_count > 0:
        # Exclude operator-only attribution records for agencies not imported by RAIL_AGENCIES (e.g., KM)
        attributions_meta.extend(
            extract_gtfs_attributions(rail_zip_path, "rail", allowed_operator_ids=RAIL_AGENCIES)
        )
    if ska_zip_path is not None and ska_zip_path.exists() and ska_trips_count > 0:
        attributions_meta.extend(extract_gtfs_attributions(ska_zip_path, "ska"))
    cur.executemany(
        "INSERT INTO meta VALUES (?, ?)",
        [
            ("base_epoch_day", str(base_epoch_day)),
            ("build_date", today.isoformat()),
            ("feed_version", resolved_feed_version),
            ("format_version", str(HYBRID_FORMAT_VERSION)),
        ],
    )
    conn.commit()
    conn.execute("ANALYZE;")
    conn.execute("VACUUM;")
    conn.close()

    with ui_db_path.open("rb") as src, gzip.open(ui_db_gz_path, "wb", compresslevel=9) as dst:
        shutil.copyfileobj(src, dst, length=64 * 1024)

    bin_sha256 = sha256_file(bin_path)
    ui_sha256 = sha256_file(ui_db_path)

    metadata = {
        "build_date": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "base_epoch_day": base_epoch_day,
        "format_version": HYBRID_FORMAT_VERSION,
        "ztm_zip_sha256": resolved_zip_sha256,
        "source_hashes": source_hashes,
        "ztm_etag": ztm_etag,
        "ztm_last_modified": ztm_last_modified,
        "feed_version": resolved_feed_version,
        "raptor_bin_filename": "raptor_engine.bin.gz",
        "raptor_bin_sha256": bin_sha256,
        "raptor_bin_size_bytes": bin_path.stat().st_size,
        "raptor_bin_gz_size_bytes": bin_gz_path.stat().st_size,
        "ui_meta_filename": "ui_meta.db.gz",
        "ui_meta_sha256": ui_sha256,
        "ui_meta_size_bytes": ui_db_path.stat().st_size,
        "ui_meta_gz_size_bytes": ui_db_gz_path.stat().st_size,
        "stops_count": num_stops,
        "patterns_count": num_patterns,
        "trips_count": num_trips,
        "stop_times_count": num_stop_times,
        "transfers_count": num_transfers,
        "ztm_trips_count": ztm_trips_count,
        "rail_stops_count": rail_stops_count,
        "rail_trips_count": rail_trips_count,
        "ska_stops_count": ska_stops_count,
        "ska_routes_count": ska_routes_count,
        "ska_trips_count": ska_trips_count,
        "attributions": attributions_meta,
        "rail_source": rail_source_metadata(rail_zip_path, rail_source_url, rail_retrieved_at)
        if rail_trips_count and rail_zip_path else None,
    }
    (output_dir / "version.json").write_text(json.dumps(metadata, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return metadata


def extract_gtfs_attributions(
    zip_path: Path | None,
    source_label: str,
    allowed_operator_ids: set[str] | None = None,
) -> list[dict[str, str]]:
    """Extracts relevant `attributions.txt` records from a GTFS archive for `version.json` metadata."""
    if zip_path is None or not zip_path.is_file():
        return []
    out: list[dict[str, str]] = []
    try:
        with zipfile.ZipFile(zip_path, "r") as zf:
            for row in read_zip_csv(zf, "attributions.txt"):
                org = row.get("organization_name", "").strip()
                if not org:
                    continue
                attr_id = row.get("attribution_id", "").strip()
                is_operator = row.get("is_operator", "").strip() == "1"
                is_authority = row.get("is_authority", "").strip() == "1"
                is_producer = row.get("is_producer", "").strip() == "1"
                if (
                    allowed_operator_ids is not None
                    and is_operator
                    and not is_authority
                    and not is_producer
                    and attr_id
                    and attr_id not in allowed_operator_ids
                ):
                    continue
                out.append({
                    "source": source_label,
                    "attribution_id": attr_id,
                    "organization_name": org,
                    "attribution_url": row.get("attribution_url", "").strip(),
                })
    except Exception:
        return []
    return out


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(128 * 1024):
            h.update(chunk)
    return h.hexdigest()


def extract_feed_version(zip_path: Path) -> str:
    try:
        with zipfile.ZipFile(zip_path, "r") as zf:
            for row in read_zip_csv(zf, "feed_info.txt"):
                ver = row.get("feed_version") or row.get("feed_start_date") or ""
                if ver:
                    return ver
    except Exception:
        pass
    return dt.datetime.now(dt.timezone.utc).strftime("%Y.%m.%d")


def write_job_summary(
    summary_path: Path | None,
    check_time_utc: str,
    feed_version: str,
    ztm_zip_sha256: str,
    status_label: str,
    force_rebuild: bool,
    metadata: dict | None = None,
) -> None:
    if summary_path is None:
        return
    lines = [
        "### ZTM Poznań Hybrid Schedule Build (RAPTOR CSR + UI Meta)",
        "",
        f"- **Статус:** {status_label}",
        f"- **Время проверки (UTC):** `{check_time_utc}`",
        f"- **Версия фида ZTM:** `{feed_version}`",
        f"- **SHA-256 GTFS ZIP:** `{ztm_zip_sha256}`",
        f"- **Force rebuild:** `{force_rebuild}`",
    ]
    if metadata:
        bin_mb = metadata["raptor_bin_size_bytes"] / (1024 * 1024)
        bin_gz_mb = metadata["raptor_bin_gz_size_bytes"] / (1024 * 1024)
        ui_kb = metadata["ui_meta_size_bytes"] / 1024
        ui_gz_kb = metadata["ui_meta_gz_size_bytes"] / 1024
        lines.extend([
            f"- **raptor_engine.bin:** `{bin_mb:.2f} MB` (`{bin_gz_mb:.2f} MB` `.gz`)",
            f"- **ui_meta.db:** `{ui_kb:.1f} KB` (`{ui_gz_kb:.1f} KB` `.gz`)",
            f"- **Остановок / Паттернов / Рейсов:** `{metadata['stops_count']}` / `{metadata['patterns_count']}` / `{metadata['trips_count']}`",
            f"- **Ж/Д (KW + Polregio):** `{metadata.get('rail_stops_count', 0)}` ст., `{metadata.get('rail_trips_count', 0)}` рейсов",
            f"- **SKA Swarzędz (400–499):** `{metadata.get('ska_stops_count', 0)}` ост., `{metadata.get('ska_trips_count', 0)}` рейсов",
        ])
    summary_path.parent.mkdir(parents=True, exist_ok=True)
    summary_path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def write_github_output(output_path: Path | None, values: dict[str, str]) -> None:
    if output_path is None:
        return
    with output_path.open("a", encoding="utf-8") as f:
        for k, v in values.items():
            f.write(f"{k}={v}\n")


def rail_source_metadata(path: Path, url: str | None, retrieved_at: str | None) -> dict:
    # feed_version may be an opaque identifier. Never substitute the build date.
    with zipfile.ZipFile(path) as archive:
        row = next(read_zip_csv(archive, "feed_info.txt"), {})
    return {
        "url": url,
        "retrieved_at": retrieved_at,
        "feed_version": (row.get("feed_version") or "").strip() or None,
        "publisher": (row.get("feed_publisher_name") or "").strip() or None,
    }


def download_rail_gtfs_with_fallback(dest: Path) -> tuple[Path | None, str | None, str | None]:
    for label, url in (
        ("Polish Trains (KW + Polregio)", POLISH_TRAINS_GTFS_URL),
        ("Koleje Wielkopolskie Direct", KW_FALLBACK_GTFS_URL),
    ):
        try:
            print(f"Downloading {label} GTFS from {url}...")
            download_gtfs_zip(url, dest)
            return dest, url, dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
        except Exception as exc:
            print(f"WARNING: Failed to download {label} GTFS: {exc}")
    return None, None, None


def download_ska_gtfs_with_fallback(dest: Path, custom_url: str | None = None) -> Path | None:
    candidates: list[tuple[str, str]] = []
    if custom_url:
        candidates.append(("Custom SKA Swarzędz", custom_url))
    for idx, url in enumerate(SKA_GTFS_URLS):
        candidates.append((f"Swarzędzka Komunikacja Autobusowa #{idx + 1}", url))
    for label, url in candidates:
        try:
            print(f"Downloading {label} GTFS from {url}...")
            download_gtfs_zip(url, dest)
            if zipfile.is_zipfile(dest):
                return dest
        except Exception as exc:
            print(f"WARNING: Failed to download {label} GTFS: {exc}")
    return None


def run_self_test() -> None:
    """Локальный самотест сборки raptor_engine.bin + ui_meta.db на синтетическом GTFS."""
    today = get_warsaw_today()
    start_s = today.strftime("%Y%m%d")
    end_s = (today + dt.timedelta(days=30)).strftime("%Y%m%d")

    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        ztm_zip = tmp_path / "ztm.zip"
        with zipfile.ZipFile(ztm_zip, "w") as zf:
            zf.writestr("agency.txt", "agency_id,agency_name,agency_url,agency_timezone\nztm,ZTM Poznan,https://ztm.poznan.pl,Europe/Warsaw\n")
            zf.writestr(
                "routes.txt",
                "route_id,agency_id,route_short_name,route_long_name,route_type,route_color\n"
                "10,2,10,Debiec - Blazejewa,0,0066CC\n"
                "401,11,401,Rondo Srodka - Swarzedz,3,0B6E4F\n",
            )
            zf.writestr(
                "stops.txt",
                "stop_id,stop_code,stop_name,stop_lat,stop_lon,zone_id,platform_code\n"
                "S1,RKAP01,Rondo Kaponiera,52.4077,16.9122,A,1\n"
                "S2,MOST01,Most Teatralny,52.4117,16.9127,A,1\n"
                "S3,RKAP02,Rondo Kaponiera,52.4080,16.9128,A,2\n",
            )
            zf.writestr(
                "calendar.txt",
                f"service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n"
                f"SVC1,1,1,1,1,1,1,1,{start_s},{end_s}\n"
                f"SVC_OLD,1,1,1,1,1,1,1,20200101,20200131\n",
            )
            zf.writestr(
                "trips.txt",
                "route_id,service_id,trip_id,trip_headsign,direction_id,shape_id,wheelchair_accessible\n"
                "10,SVC1,T_LATE,Blazejewa,0,SH1,2\n"
                "10,SVC1,T_EARLY,Blazejewa,0,SH1,1\n"
                "10,SVC_OLD,T_EXPIRED,Blazejewa,0,SH1\n"
                "401,SVC1,T_SPK,Swarzedz,0,SH1\n",
            )
            zf.writestr(
                "stop_times.txt",
                "trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type\n"
                "T_LATE,09:00:00,09:00:00,S1,1,1,0\n"
                "T_LATE,09:04:00,09:04:00,S2,2,0,1\n"
                "T_EARLY,08:00:00,08:00:00,S1,1,0,0\n"
                "T_EARLY,08:04:00,08:04:00,S2,2,0,0\n"
                "T_EXPIRED,10:00:00,10:00:00,S1,1,0,0\n"
                "T_EXPIRED,10:04:00,10:04:00,S2,2,0,0\n"
                "T_SPK,08:30:00,08:30:00,S1,1,0,0\n"
                "T_SPK,08:40:00,08:40:00,S2,2,3,3\n",
            )
            zf.writestr(
                "shapes.txt",
                "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\n"
                "SH1,52.4077,16.9122,1\n"
                "SH1,52.4097,16.9124,2\n"
                "SH1,52.4117,16.9127,3\n",
            )

            zf.writestr("transfers.txt",
                        "from_stop_id,to_stop_id,transfer_type,min_transfer_time\n"
                        "S1,S2,3,\nS2,S1,2,600\n")

        out_dir = tmp_path / "out"
        meta = build_hybrid_artifacts(ztm_zip, out_dir)
        assert meta["trips_count"] == 3, f"Expected 3 active trips (expired dropped), got {meta['trips_count']}"
        assert meta["patterns_count"] == 3
        assert meta["stops_count"] == 2  # S3 unused in trips
        assert meta["ska_routes_count"] == 1 and meta["ska_trips_count"] == 1 and meta["ska_stops_count"] == 2

        raw = (out_dir / "raptor_engine.bin").read_bytes()
        magic, ver, base_day, crc, n_stops, n_pat, n_trips, n_st, n_tr, off_s, off_p, off_t, off_st, off_tr, off_rt, tot = struct.unpack_from(
            "<4sIiI12i", raw, 0
        )
        assert magic == b"PYRT" and ver == 1
        assert tot == len(raw)
        for off in (off_s, off_p, off_t, off_st, off_tr, off_rt):
            assert off % 8 == 0, f"Offset {off} not 8-byte aligned!"
        zeroed = bytearray(raw)
        struct.pack_into("<I", zeroed, 12, 0)
        assert (zlib.crc32(zeroed) & 0xFFFFFFFF) == crc, "CRC32 mismatch!"

        # Check on_demand bit (1 << 4) propagated from stop_times pickup/dropoff=3 even without 'n/ż' in name
        total_sp = struct.unpack_from("<i", raw, off_s + n_stops * 4)[0]
        s_flags = struct.unpack_from(f"<{n_stops}i", raw, off_s + (n_stops + 1 + total_sp) * 4)
        assert (s_flags[0] & (1 << 4)) == 0 and (s_flags[1] & (1 << 4)) != 0, f"Expected S2 on_demand bit set, got {s_flags}"

        # Trips with different pickup/drop-off rules have separate patterns.
        first_deps = struct.unpack_from(f"<{n_trips}i", raw, off_t + n_trips * 8)
        assert first_deps[:2] == (28800, 32400), f"Expected sorted departures, got {first_deps}"

        tail = (off_rt + 12 * n_trips + 7) & ~7
        assert raw[tail:tail+4] == b"RFL1"
        assert raw[tail+4:tail+7] == bytes([1, 2, 0])
        assert raw[tail+7:tail+13] == bytes([0, 0, 2, 4, 0, 1])
        assert n_tr == 1 and struct.unpack_from("<iii", raw, off_tr + 8) == (0, 0, 1)
        meters, minimum, count, fi, ti = struct.unpack_from("<iiIii", raw, tail + 13)
        assert 400 < meters < 600 and minimum == 600
        assert (count, fi, ti) == (1, 0, 1)

        # Check RtLookup binary search
        rt_hashes = struct.unpack_from(f"<{n_trips}q", raw, off_rt)
        rt_idxs = struct.unpack_from(f"<{n_trips}i", raw, off_rt + n_trips * 8)
        target_h = fnv1a_64_signed("T_LATE")
        pos = rt_hashes.index(target_h)
        assert rt_idxs[pos] == 1  # second trip in pattern

        # Check ui_meta.db FTS5, real agency_id preservation and latitude-sorted stop ordering
        conn = sqlite3.connect(str(out_dir / "ui_meta.db"))
        agencies_map = dict(conn.execute("SELECT route_id, agency FROM routes_ui").fetchall())
        assert agencies_map == {"10": "2", "401": "11"}, f"Expected real agency_ids, got {agencies_map}"
        stop_lats = [r[0] for r in conn.execute("SELECT lat FROM stops_ui ORDER BY raptor_stop_idx ASC").fetchall()]
        assert stop_lats == sorted(stop_lats), f"Expected stops sorted by lat, got {stop_lats}"
        hits = conn.execute("SELECT stop_name FROM stops_fts WHERE stops_fts MATCH 'kaponiera*'").fetchall()
        assert len(hits) == 1 and hits[0][0] == "Rondo Kaponiera"
        poly = conn.execute("SELECT polyline FROM shapes_ui WHERE shape_id='SH1'").fetchone()[0]
        assert len(poly) > 0
        conn.close()

        # Check transition-day catalog selection and seamless cur_/next_ merge
        sample_html = (
            '<a href="getGTFSFile?file=20261115_20261130.zip">20261115_20261130.zip</a>'
            '<a href="getGTFSFile?file=20261201_20261218.zip">20261201_20261218.zip</a>'
        )
        cat = parse_ztm_archive_catalog_html(sample_html)
        cur_f, next_f, trans_d = select_ztm_archives_for_today(cat, dt.date(2026, 11, 30))
        assert cur_f == "20261115_20261130.zip" and next_f == "20261201_20261218.zip" and trans_d == dt.date(2026, 12, 1)
        cur_f2, next_f2, trans_d2 = select_ztm_archives_for_today(cat, dt.date(2026, 12, 1))
        assert cur_f2 == "20261201_20261218.zip" and next_f2 is None and trans_d2 is None

        # Merge two synthetic archives across tomorrow's midnight (day 0 = cur_, day 1+ = next_)
        transition_day = today + dt.timedelta(days=1)
        next_start_s = transition_day.strftime("%Y%m%d")
        next_end_s = (transition_day + dt.timedelta(days=15)).strftime("%Y%m%d")
        ztm_next_zip = tmp_path / "ztm_next.zip"
        with zipfile.ZipFile(ztm_next_zip, "w") as zf:
            zf.writestr("routes.txt", "route_id,agency_id,route_short_name,route_long_name,route_type,route_color\n10,ztm,10,Debiec - Blazejewa,0,0066CC\n")
            zf.writestr(
                "stops.txt",
                "stop_id,stop_code,stop_name,stop_lat,stop_lon,zone_id,platform_code\n"
                "S1,RKAP01,Rondo Kaponiera,52.4077,16.9122,A,1\n"
                "S2,MOST01,Most Teatralny,52.4117,16.9127,A,1\n",
            )
            zf.writestr(
                "calendar.txt",
                f"service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n"
                f"SVC1,1,1,1,1,1,1,1,{next_start_s},{next_end_s}\n",
            )
            zf.writestr(
                "trips.txt",
                "route_id,service_id,trip_id,trip_headsign,direction_id,shape_id\n"
                "10,SVC1,T_EARLY,Blazejewa,0,SH1,1\n",
            )
            zf.writestr(
                "stop_times.txt",
                "trip_id,arrival_time,departure_time,stop_id,stop_sequence\n"
                "T_EARLY,08:05:00,08:05:00,S1,1\n"
                "T_EARLY,08:09:00,08:09:00,S2,2\n",
            )
            zf.writestr(
                "shapes.txt",
                "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\n"
                "SH1,52.4077,16.9122,1\n"
                "SH1,52.4117,16.9127,2\n",
            )
        merged_dir = tmp_path / "merged_out"
        merged_meta = build_hybrid_artifacts(
            ztm_zip,
            merged_dir,
            next_ztm_zip_path=ztm_next_zip,
            transition_date=transition_day,
        )
        assert merged_meta["trips_count"] == 4, f"Expected 3 cur_ + 1 next_ trips, got {merged_meta['trips_count']}"
        raw_m = (merged_dir / "raptor_engine.bin").read_bytes()
        _, _, _, _, _, _, m_trips, _, _, _, _, m_off_t, _, _, m_off_rt, _ = struct.unpack_from("<4sIiI12i", raw_m, 0)
        m_masks = struct.unpack_from(f"<{m_trips}Q", raw_m, m_off_t)
        # cur_ trips must be active ONLY on day 0 (mask == 1), next_ trip ONLY on day >= 1 ((mask & 1) == 0)
        assert sorted(m & 1 for m in m_masks) == [0, 1, 1, 1], f"Unexpected day-0 masks: {m_masks}"
        assert all((m & ~1) == 0 for m in m_masks if (m & 1) == 1), f"cur_ trip leaked past transition date: {m_masks}"
        m_rt_hashes = set(struct.unpack_from(f"<{m_trips}q", raw_m, m_off_rt))
        assert fnv1a_64_signed("cur_T_EARLY") in m_rt_hashes
        assert fnv1a_64_signed("next_T_EARLY") in m_rt_hashes
        print("Self-test PASSED successfully!")


def main() -> None:
    parser = argparse.ArgumentParser(description="Build hybrid raptor_engine.bin + ui_meta.db for PyrTransit")
    parser.add_argument("--zip", type=Path, default=None, help="Optional local ZTM GTFS ZIP path")
    parser.add_argument("--rail-zip", type=Path, default=None, help="Optional local Rail GTFS ZIP path")
    parser.add_argument("--no-rail", action="store_true", help="Skip Koleje Wielkopolskie / Polregio rail merge")
    parser.add_argument("--ska-zip", type=Path, default=None, help="Optional local Swarzędz SKA GTFS ZIP path")
    parser.add_argument("--ska-url", type=str, default=None, help="Optional custom Swarzędz SKA GTFS ZIP URL")
    parser.add_argument("--no-ska", action="store_true", help="Skip Swarzędz SKA bus merge")
    parser.add_argument("--output-dir", type=Path, default=Path("dist"), help="Output directory")
    parser.add_argument("--existing-version-json", type=Path, default=None, help="Existing version.json")
    parser.add_argument("--force-rebuild", action="store_true", help="Force rebuild")
    parser.add_argument("--summary-file", type=Path, default=None, help="Optional Markdown summary file path")
    parser.add_argument("--pedestrian-graph", type=Path, default=None, help="Optional pedestrian_graph.bin(.gz)")
    parser.add_argument("--self-test", action="store_true", help="Run built-in synthetic self-test and exit")
    args = parser.parse_args()

    if args.self_test:
        run_self_test()
        return

    check_time_utc = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
    summary_env = os.environ.get("GITHUB_STEP_SUMMARY")
    summary_path = args.summary_file or (Path(summary_env) if summary_env else None)
    gh_output_env = os.environ.get("GITHUB_OUTPUT")
    gh_output_path = Path(gh_output_env) if gh_output_env else None

    existing_zip_sha256 = None
    existing_etag = None
    existing_last_modified = None
    existing_feed_version = "n/a"
    existing_meta = {}
    existing_format_version = 0
    existing_base_epoch_day = 0
    if args.existing_version_json is not None and args.existing_version_json.exists():
        try:
            existing_meta = json.loads(args.existing_version_json.read_text(encoding="utf-8"))
            existing_zip_sha256 = existing_meta.get("ztm_zip_sha256")
            existing_etag = existing_meta.get("ztm_etag")
            existing_last_modified = existing_meta.get("ztm_last_modified")
            existing_feed_version = existing_meta.get("feed_version") or "n/a"
            existing_format_version = int(existing_meta.get("format_version") or 0)
            existing_base_epoch_day = int(existing_meta.get("base_epoch_day") or 0)
        except Exception as exc:
            print(f"WARNING: Could not parse existing version.json: {exc}")

    today_epoch_day = (get_warsaw_today() - dt.date(1970, 1, 1)).days
    existing_covers_today = (
        existing_base_epoch_day > 0
        and existing_base_epoch_day <= today_epoch_day
        and (today_epoch_day - existing_base_epoch_day) < CALENDAR_WINDOW_DAYS
    )
    can_skip_unchanged = (
        not args.force_rebuild
        and existing_format_version == HYBRID_FORMAT_VERSION
        and existing_covers_today
    )

    with tempfile.TemporaryDirectory() as tmp:
        rail_source_url = rail_retrieved_at = None
        rail_zip_path = args.rail_zip
        if rail_zip_path is None and not args.no_rail:
            rail_zip_path, rail_source_url, rail_retrieved_at = download_rail_gtfs_with_fallback(Path(tmp) / "rail_gtfs.zip")

        ska_zip_path = args.ska_zip
        if ska_zip_path is None and not args.no_ska:
            custom_ska = args.ska_url or os.environ.get("SKA_GTFS_URL")
            ska_zip_path = download_ska_gtfs_with_fallback(Path(tmp) / "ska_gtfs.zip", custom_url=custom_ska)

        # Check all auxiliary inputs before any ZTM header, 304 or checksum shortcut.
        source_hashes = {
            "routing_schema": "RFL1",
            "rail": sha256_file(rail_zip_path) if rail_zip_path else None,
            "ska": sha256_file(ska_zip_path) if ska_zip_path else None,
            "pedestrian": sha256_file(args.pedestrian_graph) if args.pedestrian_graph else None,
        }
        previous = existing_meta.get("source_hashes") or {}
        # A temporary download failure must not by itself trigger a reduced release.
        comparable = dict(source_hashes)
        if not args.no_rail and rail_zip_path is None:
            comparable["rail"] = previous.get("rail")
        if not args.no_ska and ska_zip_path is None:
            comparable["ska"] = previous.get("ska")
        if not args.pedestrian_graph:
            comparable["pedestrian"] = previous.get("pedestrian")
        can_skip_unchanged = can_skip_unchanged and previous == comparable

        zip_path = args.zip
        next_ztm_zip_path: Path | None = None
        transition_date: dt.date | None = None
        ztm_etag: str | None = None
        ztm_last_modified: str | None = None
        archive_label: str | None = None

        if zip_path is None:
            today_warsaw = get_warsaw_today()
            catalog = fetch_ztm_archive_catalog()
            cur_name, next_name, trans_date = select_ztm_archives_for_today(catalog, today_warsaw)

            if cur_name and next_name and trans_date is not None:
                # Переходный день: скачиваем текущий действующий архив + будущий архив и склеиваем бесшовно
                cur_url = f"{ZTM_GTFS_URL}?file={cur_name}"
                next_url = f"{ZTM_GTFS_URL}?file={next_name}"
                zip_path = Path(tmp) / cur_name
                next_ztm_zip_path = Path(tmp) / next_name
                transition_date = trans_date
                print(f"Transition period detected (today={today_warsaw}, next starts {trans_date}).")
                print(f"Downloading current ZTM GTFS: {cur_url}...")
                download_gtfs_zip(cur_url, zip_path)
                print(f"Downloading upcoming ZTM GTFS: {next_url}...")
                ztm_etag, ztm_last_modified = download_gtfs_zip(next_url, next_ztm_zip_path)
                archive_label = f"{cur_name}+{next_name}"
            else:
                if can_skip_unchanged and (existing_etag or existing_last_modified):
                    head_etag, head_last_mod = fetch_remote_headers(ZTM_GTFS_URL)
                    if (head_etag == existing_etag if head_etag and existing_etag else
                            head_last_mod and head_last_mod == existing_last_modified):
                        print(f"ZTM GTFS headers unchanged (ETag={head_etag}). Skipping rebuild.")
                        write_job_summary(summary_path, check_time_utc, existing_feed_version, existing_zip_sha256 or "n/a", "Без изменений", False)
                        write_github_output(gh_output_path, {"updated": "false", "feed_version": existing_feed_version, "ztm_zip_sha256": existing_zip_sha256 or ""})
                        return

                zip_path = Path(tmp) / "ztm_poznan_gtfs.zip"
                print(f"Downloading ZTM Poznań GTFS from {ZTM_GTFS_URL}...")
                not_modified, ztm_etag, ztm_last_modified = download_gtfs_zip_conditional(
                    ZTM_GTFS_URL,
                    zip_path,
                    existing_etag=existing_etag if can_skip_unchanged else None,
                    existing_last_modified=existing_last_modified if can_skip_unchanged else None,
                )
                if not_modified and can_skip_unchanged:
                    print("ZTM server returned 304 Not Modified. Skipping rebuild.")
                    write_job_summary(summary_path, check_time_utc, existing_feed_version, existing_zip_sha256 or "n/a", "Без изменений (304)", False)
                    write_github_output(gh_output_path, {"updated": "false", "feed_version": existing_feed_version, "ztm_zip_sha256": existing_zip_sha256 or ""})
                    return

        if next_ztm_zip_path is not None:
            combined_hash = hashlib.sha256(
                f"{sha256_file(zip_path)}+{sha256_file(next_ztm_zip_path)}".encode("utf-8")
            ).hexdigest()
            ztm_zip_sha256 = combined_hash
            feed_version = archive_label or f"{extract_feed_version(zip_path)}+{extract_feed_version(next_ztm_zip_path)}"
        else:
            ztm_zip_sha256 = sha256_file(zip_path)
            feed_version = extract_feed_version(zip_path)

        if can_skip_unchanged and existing_zip_sha256 and existing_zip_sha256.lower() == ztm_zip_sha256.lower():
            print(f"ZTM GTFS unchanged (sha256={ztm_zip_sha256}). Skipping rebuild.")
            write_job_summary(summary_path, check_time_utc, feed_version, ztm_zip_sha256, "Без изменений", False)
            write_github_output(gh_output_path, {"updated": "false", "feed_version": feed_version, "ztm_zip_sha256": ztm_zip_sha256})
            return

        meta = build_hybrid_artifacts(
            zip_path=zip_path,
            output_dir=args.output_dir,
            rail_zip_path=rail_zip_path,
            rail_source_url=rail_source_url,
            rail_retrieved_at=rail_retrieved_at,
            ska_zip_path=ska_zip_path,
            ztm_zip_sha256=ztm_zip_sha256,
            ztm_etag=ztm_etag,
            ztm_last_modified=ztm_last_modified,
            feed_version=feed_version,
            pedestrian_graph_path=args.pedestrian_graph,
            source_hashes=source_hashes,
            next_ztm_zip_path=next_ztm_zip_path,
            transition_date=transition_date,
        )
        status_label = "Обновлено (принудительно)" if args.force_rebuild else "Обновлено"
        write_job_summary(summary_path, check_time_utc, feed_version, ztm_zip_sha256, status_label, args.force_rebuild, metadata=meta)
        write_github_output(gh_output_path, {"updated": "true", "feed_version": feed_version, "ztm_zip_sha256": ztm_zip_sha256})
        print("Build complete:", json.dumps(meta, indent=2))


if __name__ == "__main__":
    # Gradle captures stdout via a pipe, which can default to CP1251 on Windows.
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    main()
