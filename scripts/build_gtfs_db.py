#!/usr/bin/env python3
"""
Ночной сборщик готовой SQLite-базы расписаний ZTM Poznań для PyrTransit.

Что делает:
1. Скачивает свежий GTFS ZIP с сервера ZTM Poznań (https://www.ztm.poznan.pl/pl/dla-deweloperow/getGTFSFile).
2. Отфильтровывает пустые/битые строки и неиспользуемые данные.
3. Создает SQLite-базу `poznan_schedule.db` с 100% совместимой схемой Room (включая индексы и room_master_table).
4. Генерирует пешие пересадки (< 300 м, 1.2 м/с) по формуле Хаверсина с пространственной сеткой.
5. Оптимизирует базу (ANALYZE + VACUUM), сжимает в `poznan_schedule.db.gz` и создает `version.json`.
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
import shutil
import sqlite3
import struct
import tempfile
import urllib.error
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path

try:
    from zoneinfo import ZoneInfo
except ImportError:  # pragma: no cover
    ZoneInfo = None  # type: ignore

ZTM_GTFS_URL = "https://www.ztm.poznan.pl/pl/dla-deweloperow/getGTFSFile"
POLISH_TRAINS_GTFS_URL = "https://mkuran.pl/gtfs/polish_trains.zip"
KW_FALLBACK_GTFS_URL = "http://ws.kolejewlkp.pl:83/gtfs_kw.zip"
SKA_GTFS_URLS = (
    "https://mkuran.pl/gtfs/swarzedz.zip",
    "https://otwartedane.metropoliapoznan.pl/gtfs/swarzedz.zip",
)
RAIL_AGENCIES = {"KW", "PR"}
RAIL_ID_PREFIX = "rail_"
SKA_ID_PREFIX = "ska_"

# Границы Познаньской агломерации (Зоны A–D + ближайшие пригороды PKM)
POZNAN_MIN_LAT = 52.15
POZNAN_MAX_LAT = 52.62
POZNAN_MIN_LON = 16.45
POZNAN_MAX_LON = 17.35
POZNAN_CENTER_LAT = 52.4082
POZNAN_CENTER_LON = 16.9125

ROOM_DB_VERSION = 4
ROOM_IDENTITY_HASH = "dc4426e9d6a7b832b5461a17d983f804"
SHAPE_SIMPLIFY_METERS = 8.0
RAIL_WINDOW_DAYS = 21

RAPTOR_CACHE_MAGIC = 0x4F445243  # "ODRC" (совпадает с RaptorDataCache.kt)
RAPTOR_CACHE_VERSION = 1
RAPTOR_BUNDLE_MAGIC = 0x4F445242  # "ODRB" (OffDojade Raptor Bundle)
RAPTOR_BUNDLE_VERSION = 1
RAPTOR_PREBUILD_DAYS = 7

FOOTPATH_MAX_METERS = 350.0
RAIL_FOOTPATH_MAX_METERS = 450.0
WALKING_SPEED_MPS = 1.25
EARTH_RADIUS_METERS = 6_371_000.0
CELL_LAT_DEG = 0.0045
CELL_LON_DEG = 0.0075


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
    a = min(1.0, max(0.0, math.sin(d_lat / 2.0) ** 2 + math.cos(r_lat1) * math.cos(r_lat2) * math.sin(d_lon / 2.0) ** 2))
    return EARTH_RADIUS_METERS * 2.0 * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))


def simplify_shape_dp(points: list[tuple[int, float, float]], epsilon_m: float = SHAPE_SIMPLIFY_METERS) -> list[tuple[int, float, float]]:
    """
    Упрощает полилинию `shapes.txt` методом Дугласа-Пекера (порог ~8 м):
    визуально линия остаётся идентичной на карте города, но число точек сокращается на 70–80%,
    что резко уменьшает размер `poznan_schedule.db.gz` и ускоряет первую загрузку.
    """
    n = len(points)
    if n <= 2:
        return points

    # Локальная эквиректангулярная проекция в метрах для широты Познани (~52.4°)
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


def init_room_schema(conn: sqlite3.Connection) -> None:
    cur = conn.cursor()
    cur.executescript(
        f"""
        PRAGMA page_size = 8192;
        PRAGMA journal_mode = OFF;
        PRAGMA synchronous = OFF;
        PRAGMA temp_store = MEMORY;
        PRAGMA user_version = {ROOM_DB_VERSION};

        CREATE TABLE IF NOT EXISTS `agencies` (
            `agency_id` TEXT NOT NULL,
            `agency_name` TEXT NOT NULL,
            `agency_url` TEXT NOT NULL,
            `agency_timezone` TEXT NOT NULL,
            PRIMARY KEY(`agency_id`)
        );

        CREATE TABLE IF NOT EXISTS `routes` (
            `route_id` TEXT NOT NULL,
            `agency_id` TEXT NOT NULL,
            `short_name` TEXT NOT NULL,
            `long_name` TEXT NOT NULL,
            `route_type` INTEGER NOT NULL,
            `route_color` TEXT,
            `route_text_color` TEXT,
            PRIMARY KEY(`route_id`)
        );

        CREATE TABLE IF NOT EXISTS `stops` (
            `stop_id` TEXT NOT NULL,
            `stop_code` TEXT NOT NULL,
            `stop_name` TEXT NOT NULL,
            `stop_lat` REAL NOT NULL,
            `stop_lon` REAL NOT NULL,
            `zone_id` TEXT NOT NULL,
            `platform_code` TEXT NOT NULL,
            PRIMARY KEY(`stop_id`)
        );

        CREATE TABLE IF NOT EXISTS `calendars` (
            `service_id` TEXT NOT NULL,
            `monday` INTEGER NOT NULL,
            `tuesday` INTEGER NOT NULL,
            `wednesday` INTEGER NOT NULL,
            `thursday` INTEGER NOT NULL,
            `friday` INTEGER NOT NULL,
            `saturday` INTEGER NOT NULL,
            `sunday` INTEGER NOT NULL,
            `start_date` INTEGER NOT NULL,
            `end_date` INTEGER NOT NULL,
            PRIMARY KEY(`service_id`)
        );

        CREATE TABLE IF NOT EXISTS `calendar_dates` (
            `service_id` TEXT NOT NULL,
            `date` INTEGER NOT NULL,
            `exception_type` INTEGER NOT NULL,
            PRIMARY KEY(`service_id`, `date`)
        );

        CREATE TABLE IF NOT EXISTS `trips` (
            `trip_id` TEXT NOT NULL,
            `route_id` TEXT NOT NULL,
            `service_id` TEXT NOT NULL,
            `trip_headsign` TEXT NOT NULL,
            `direction_id` INTEGER NOT NULL,
            `shape_id` TEXT NOT NULL,
            `wheelchair_accessible` INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(`trip_id`)
        );

        CREATE TABLE IF NOT EXISTS `stop_times` (
            `trip_id` TEXT NOT NULL,
            `stop_sequence` INTEGER NOT NULL,
            `stop_id` TEXT NOT NULL,
            `arrival_time_sec` INTEGER NOT NULL,
            `departure_time_sec` INTEGER NOT NULL,
            `is_on_demand` INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(`trip_id`, `stop_sequence`)
        );

        CREATE TABLE IF NOT EXISTS `shapes` (
            `shape_id` TEXT NOT NULL,
            `sequence` INTEGER NOT NULL,
            `lat` REAL NOT NULL,
            `lon` REAL NOT NULL,
            PRIMARY KEY(`shape_id`, `sequence`)
        );

        CREATE TABLE IF NOT EXISTS `transfers` (
            `from_stop_id` TEXT NOT NULL,
            `to_stop_id` TEXT NOT NULL,
            `transfer_type` INTEGER NOT NULL,
            `min_transfer_time_sec` INTEGER NOT NULL,
            `distance_meters` INTEGER NOT NULL,
            PRIMARY KEY(`from_stop_id`, `to_stop_id`)
        );

        CREATE TABLE IF NOT EXISTS room_master_table (
            id INTEGER PRIMARY KEY,
            identity_hash TEXT
        );
        INSERT OR REPLACE INTO room_master_table (id, identity_hash)
        VALUES (42, '{ROOM_IDENTITY_HASH}');
        """
    )


def create_room_indexes(conn: sqlite3.Connection) -> None:
    conn.executescript(
        """
        CREATE INDEX IF NOT EXISTS `index_routes_short_name` ON `routes` (`short_name`);
        CREATE INDEX IF NOT EXISTS `index_stops_stop_name` ON `stops` (`stop_name`);
        CREATE INDEX IF NOT EXISTS `index_stops_stop_lat_stop_lon` ON `stops` (`stop_lat`, `stop_lon`);
        CREATE INDEX IF NOT EXISTS `index_calendar_dates_date` ON `calendar_dates` (`date`);
        CREATE INDEX IF NOT EXISTS `index_calendar_dates_service_id` ON `calendar_dates` (`service_id`);
        CREATE INDEX IF NOT EXISTS `index_trips_service_id` ON `trips` (`service_id`);
        CREATE INDEX IF NOT EXISTS `index_trips_route_id` ON `trips` (`route_id`);
        CREATE INDEX IF NOT EXISTS `index_trips_shape_id` ON `trips` (`shape_id`);
        """
    )


def read_zip_csv(zf: zipfile.ZipFile, target_name: str):
    match = next((n for n in zf.namelist() if n.endswith("/" + target_name) or n == target_name), None)
    if not match:
        return
    with zf.open(match, "r") as raw:
        text = io.TextIOWrapper(raw, encoding="utf-8-sig", newline="")
        reader = csv.DictReader(text)
        for row in reader:
            yield {k.strip(): (v.strip() if v is not None else "") for k, v in row.items() if k}


def download_gtfs_zip(url: str, dest: Path) -> tuple[str | None, str | None]:
    req = urllib.request.Request(
        url,
        headers={
            "Accept": "application/octet-stream",
            "User-Agent": "PyrTransit-ScheduleBuilder/1.0",
        },
    )
    with urllib.request.urlopen(req, timeout=120) as resp, dest.open("wb") as out:
        shutil.copyfileobj(resp, out, length=64 * 1024)
        etag = resp.headers.get("ETag")
        last_mod = resp.headers.get("Last-Modified")
    return etag, last_mod


def fetch_remote_headers(url: str) -> tuple[str | None, str | None]:
    req = urllib.request.Request(
        url,
        method="HEAD",
        headers={
            "Accept": "application/octet-stream",
            "User-Agent": "PyrTransit-ScheduleBuilder/1.0",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.headers.get("ETag"), resp.headers.get("Last-Modified")
    except Exception:
        return None, None


def download_gtfs_zip_conditional(
    url: str,
    dest: Path,
    existing_etag: str | None = None,
    existing_last_modified: str | None = None,
) -> tuple[bool, str | None, str | None]:
    """
    Скачивает GTFS ZIP с проверкой `ETag` (`If-None-Match`) и `Last-Modified` (`If-Modified-Since`).
    Возвращает `(not_modified, new_etag, new_last_modified)`.
    """
    headers = {
        "Accept": "application/octet-stream",
        "User-Agent": "PyrTransit-ScheduleBuilder/1.0",
    }
    if existing_etag:
        headers["If-None-Match"] = existing_etag
    if existing_last_modified:
        headers["If-Modified-Since"] = existing_last_modified

    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=120) as resp, dest.open("wb") as out:
            shutil.copyfileobj(resp, out, length=64 * 1024)
            return False, resp.headers.get("ETag"), resp.headers.get("Last-Modified")
    except urllib.error.HTTPError as err:
        if err.code == 304:
            return True, existing_etag, existing_last_modified
        raise


class PtwgPedestrianGraph:
    """Лёгкий ридер бинарного пешеходного графа OSM (`PTWG` v1) для предрасчёта footpaths в Python."""

    def __init__(self, path: Path) -> None:
        raw = gzip.open(path, "rb").read() if path.name.endswith(".gz") else path.read_bytes()
        if len(raw) < 40 or raw[:4] != b"PTWG":
            raise ValueError(f"Invalid PTWG header in {path}")
        (
            version,
            self.node_count,
            self.edge_count,
            _flags,
            self.min_lat_e6,
            self.min_lon_e6,
            self.cell_size_e6,
            self.grid_rows,
            self.grid_cols,
        ) = struct.unpack_from("<IIIIiiiII", raw, 4)
        if version != 1:
            raise ValueError(f"Unsupported PTWG version: {version}")
        off = 40
        n = self.node_count
        e = self.edge_count
        total_cells = self.grid_rows * self.grid_cols
        self.lat_e6 = struct.unpack_from(f"<{n}i", raw, off); off += 4 * n
        self.lon_e6 = struct.unpack_from(f"<{n}i", raw, off); off += 4 * n
        self.adj_offsets = struct.unpack_from(f"<{n + 1}I", raw, off); off += 4 * (n + 1)
        self.edge_to = struct.unpack_from(f"<{e}I", raw, off); off += 4 * e
        self.edge_dist = struct.unpack_from(f"<{e}H", raw, off); off += 2 * e
        self.cell_offsets = struct.unpack_from(f"<{total_cells + 1}I", raw, off); off += 4 * (total_cells + 1)
        self.cell_node_ids = struct.unpack_from(f"<{n}I", raw, off)

    def find_nearest_node(self, lat: float, lon: float, max_radius_m: float = 200.0) -> tuple[int, float] | None:
        t_lat = round(lat * 1_000_000)
        t_lon = round(lon * 1_000_000)
        cr = max(0, min(self.grid_rows - 1, (t_lat - self.min_lat_e6) // self.cell_size_e6))
        cc = max(0, min(self.grid_cols - 1, (t_lon - self.min_lon_e6) // self.cell_size_e6))
        best_node = -1
        best_d = max_radius_m + 1e-6
        for r in range(max(0, cr - 1), min(self.grid_rows, cr + 2)):
            for c in range(max(0, cc - 1), min(self.grid_cols, cc + 2)):
                ci = r * self.grid_cols + c
                for idx in range(self.cell_offsets[ci], self.cell_offsets[ci + 1]):
                    nid = self.cell_node_ids[idx]
                    d = haversine_meters(lat, lon, self.lat_e6[nid] / 1e6, self.lon_e6[nid] / 1e6)
                    if d < best_d:
                        best_d = d
                        best_node = nid
        return (best_node, best_d) if best_node != -1 else None

    def shortest_walk_meters(
        self,
        start_snap: tuple[int, float],
        goal_snap: tuple[int, float],
        straight_m: float,
    ) -> int | None:
        s_node, s_snap_d = start_snap
        g_node, g_snap_d = goal_snap
        if s_node == g_node:
            return max(1, round(max(straight_m, s_snap_d + g_snap_d)))
        g_lat = self.lat_e6[g_node] / 1e6
        g_lon = self.lon_e6[g_node] / 1e6
        m_lon = 111_412.84 * math.cos(math.radians(g_lat))
        max_graph_d = straight_m * 2.8 + 250.0

        g_score = {s_node: 0.0}
        heap: list[tuple[float, int]] = [(straight_m, s_node)]
        expanded = 0
        while heap and expanded < 2500:
            curr_f, u = heapq.heappop(heap)
            curr_g = g_score.get(u, 1e18)
            if u == g_node:
                return max(1, round(s_snap_d + curr_g + g_snap_d))
            if curr_f > curr_g + max_graph_d:
                continue
            expanded += 1
            for e in range(self.adj_offsets[u], self.adj_offsets[u + 1]):
                v = self.edge_to[e]
                ng = curr_g + self.edge_dist[e]
                if ng > max_graph_d:
                    continue
                if ng + 0.01 < g_score.get(v, 1e18):
                    g_score[v] = ng
                    dy = (g_lat - self.lat_e6[v] / 1e6) * 111_132.92
                    dx = (g_lon - self.lon_e6[v] / 1e6) * m_lon
                    heapq.heappush(heap, (ng + math.hypot(dx, dy), v))
        return None


POLISH_FOLD_TRANS = str.maketrans(
    {
        "ą": "a", "Ą": "a",
        "ć": "c", "Ć": "c",
        "ę": "e", "Ę": "e",
        "ł": "l", "Ł": "l",
        "ń": "n", "Ń": "n",
        "ó": "o", "Ó": "o",
        "ś": "s", "Ś": "s",
        "ź": "z", "Ź": "z",
        "ż": "z", "Ż": "z",
    }
)


def fold_stop_name(name: str) -> str:
    return " ".join(name.strip().translate(POLISH_FOLD_TRANS).lower().split())


RAIL_STATION_NAMES_FOLDED = {
    "poznan glowny", "poznan gorczyn", "poznan garbary", "poznan wschod",
    "poznan staroleka", "poznan junikowo", "poznan debiec", "poznan debina",
    "poznan antoninek", "poznan strzeszyn", "poznan podolany", "poznan wola",
    "poznan franowo", "poznan karolin", "poznan krzesiny", "swarzedz",
    "lubon k. poznania", "lubon k poznania", "lubon",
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
        return 240 if (f_rail != t_rail or dist_m >= 120) else 180

    med_hubs = {"rondo srodka", "glogowska/hetmanska", "glogowska / hetmanska", "hetmanska/glogowska", "most teatralny", "ogrody"}
    if (fn in med_hubs and tn == fn) or ("glogowska" in fn and "hetmanska" in fn and "glogowska" in tn and "hetmanska" in tn):
        return None if from_id == to_id else (240 if dist_m >= 120 else 180)

    if f_rail != t_rail:
        return 240 if dist_m >= 180 else 180
    return None


def generate_footpaths(
    stops: list[tuple[str, float, float]],
    existing: set[tuple[str, str]],
    pedestrian_graph: PtwgPedestrianGraph | None = None,
    stop_names_by_id: dict[str, str] | None = None,
) -> list[tuple[str, str, int, int, int]]:
    grid: dict[tuple[int, int], list[tuple[str, float, float]]] = defaultdict(list)
    stop_snaps: dict[str, tuple[int, float] | None] = {}
    for stop_id, lat, lon in stops:
        grid[(math.floor(lat / CELL_LAT_DEG), math.floor(lon / CELL_LON_DEG))].append((stop_id, lat, lon))
        if pedestrian_graph is not None:
            stop_snaps[stop_id] = pedestrian_graph.find_nearest_node(lat, lon)

    names = stop_names_by_id or {}
    generated: list[tuple[str, str, int, int, int]] = []
    osm_routed_count = 0
    for s_id, s_lat, s_lon in stops:
        s_name = names.get(s_id, "")
        s_is_rail = is_rail_station_stop(s_id, s_name)
        c_lat = math.floor(s_lat / CELL_LAT_DEG)
        c_lon = math.floor(s_lon / CELL_LON_DEG)
        s_snap = stop_snaps.get(s_id) if pedestrian_graph is not None else None
        for d_lat in (-1, 0, 1):
            for d_lon in (-1, 0, 1):
                for t_id, t_lat, t_lon in grid.get((c_lat + d_lat, c_lon + d_lon), ()):
                    if s_id == t_id or (s_id, t_id) in existing:
                        continue
                    t_name = names.get(t_id, "")
                    t_is_rail = is_rail_station_stop(t_id, t_name)
                    max_dist = RAIL_FOOTPATH_MAX_METERS if (s_is_rail or t_is_rail) else FOOTPATH_MAX_METERS
                    straight = haversine_meters(s_lat, s_lon, t_lat, t_lon)
                    if straight <= max_dist:
                        real_dist: float = straight
                        if pedestrian_graph is not None and straight > 25.0 and s_snap is not None:
                            t_snap = stop_snaps.get(t_id)
                            if t_snap is not None:
                                routed_m = pedestrian_graph.shortest_walk_meters(s_snap, t_snap, straight)
                                if routed_m is not None and routed_m <= max_dist * 2.2:
                                    real_dist = float(routed_m)
                                    osm_routed_count += 1
                        elif straight > 35.0:
                            real_dist = straight * 1.18
                        dist_int = round(real_dist)
                        walk_sec = max(15, math.ceil(real_dist / WALKING_SPEED_MPS))
                        hub_min = poznan_hub_min_transfer_sec(s_id, s_name, t_id, t_name, dist_int)
                        if hub_min is not None:
                            walk_sec = max(walk_sec, hub_min)
                        generated.append((s_id, t_id, 2, walk_sec, dist_int))
    if pedestrian_graph is not None:
        print(f"Precalculated {len(generated)} footpaths ({osm_routed_count} routed via OSM sidewalks A*).")
    return generated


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


def merge_rail_gtfs(
    cur: sqlite3.Cursor,
    rail_zip_path: Path,
    stops_coords: list[tuple[str, float, float]],
) -> tuple[int, int]:
    """
    Добавляет в SQLite-базу пригородные электрички Koleje Wielkopolskie (KW) и Polregio (PR)
    в пределах Познаньской агломерации (с префиксом `rail_`, без коллизий с ID ZTM).
    Возвращает `(rail_stops_count, rail_trips_count)`.
    """
    with zipfile.ZipFile(rail_zip_path, "r") as zf:
        all_agencies = {}
        for r in read_zip_csv(zf, "agency.txt"):
            aid = r.get("agency_id", "")
            if aid in RAIL_AGENCIES:
                all_agencies[aid] = r
        # Если это прямой фид только от Koleje Wielkopolskie (где agency_id может отличаться)
        if not all_agencies:
            for r in read_zip_csv(zf, "agency.txt"):
                aid = r.get("agency_id") or "KW"
                name = r.get("agency_name", "")
                if "wielkopolsk" in name.lower() or "polregio" in name.lower():
                    all_agencies[aid] = r
        if not all_agencies:
            return 0, 0

        raw_stops: dict[str, dict] = {}
        bbox_stop_ids: set[str] = set()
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
                bbox_stop_ids.add(sid)

        if not bbox_stop_ids:
            return 0, 0

        allowed_routes: dict[str, dict] = {}
        for r in read_zip_csv(zf, "routes.txt"):
            rid = r.get("route_id", "")
            aid = r.get("agency_id", "") or next(iter(all_agencies))
            if not rid or aid not in all_agencies:
                continue
            rtype = int(r.get("route_type") or 2)
            # Включаем электрички (route_type=2 / 100..109) и при желании только ж/д линии
            if rtype not in (2, 100, 101, 102, 103, 106, 109):
                continue
            allowed_routes[rid] = r

        raw_trips: dict[str, dict] = {}
        for r in read_zip_csv(zf, "trips.txt"):
            tid = r.get("trip_id", "")
            rid = r.get("route_id", "")
            sid = r.get("service_id", "")
            if tid and sid and rid in allowed_routes:
                raw_trips[tid] = r

        # Фильтруем ж/д сервисы по скользящему окну [вчера .. +21 день], чтобы не раздувать БД
        # месяцами далёких/устаревших расписаний PKP (с безопасным fallback если окно пустое)
        today_warsaw = get_warsaw_today()
        win_start_int = int((today_warsaw - dt.timedelta(days=1)).strftime("%Y%m%d"))
        win_end_int = int((today_warsaw + dt.timedelta(days=RAIL_WINDOW_DAYS)).strftime("%Y%m%d"))
        window_service_ids: set[str] = set()
        for r in read_zip_csv(zf, "calendar.txt"):
            sid = r.get("service_id", "")
            if not sid:
                continue
            try:
                sd, ed = int(r["start_date"]), int(r["end_date"])
            except (KeyError, ValueError):
                continue
            if ed >= win_start_int and sd <= win_end_int:
                window_service_ids.add(sid)
        for r in read_zip_csv(zf, "calendar_dates.txt"):
            sid = r.get("service_id", "")
            if not sid:
                continue
            try:
                d_int = int(r["date"])
                ex_type = int(r["exception_type"])
            except (KeyError, ValueError):
                continue
            if ex_type == 1 and win_start_int <= d_int <= win_end_int:
                window_service_ids.add(sid)

        if window_service_ids:
            filtered_trips = {tid: t for tid, t in raw_trips.items() if t["service_id"] in window_service_ids}
            if filtered_trips:
                raw_trips = filtered_trips

        trip_stop_times: dict[str, list[tuple[int, str, int, int]]] = defaultdict(list)
        for r in read_zip_csv(zf, "stop_times.txt"):
            tid = r.get("trip_id", "")
            sid = r.get("stop_id", "")
            if tid not in raw_trips or sid not in bbox_stop_ids:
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
            trip_stop_times[tid].append((seq, sid, arr_sec, dep_sec))

        valid_trip_ids = {tid for tid, sts in trip_stop_times.items() if len(sts) >= 2}
        if not valid_trip_ids:
            return 0, 0

        used_stop_ids: set[str] = set()
        used_route_ids: set[str] = set()
        used_service_ids: set[str] = set()
        used_shape_ids: set[str] = set()

        for tid in valid_trip_ids:
            t = raw_trips[tid]
            used_route_ids.add(t["route_id"])
            used_service_ids.add(t["service_id"])
            shid = t.get("shape_id", "")
            if shid:
                used_shape_ids.add(shid)
            for _, sid, _, _ in trip_stop_times[tid]:
                used_stop_ids.add(sid)

        agencies_rows = [
            (
                RAIL_ID_PREFIX + aid,
                a.get("agency_name", aid),
                a.get("agency_url", ""),
                a.get("agency_timezone") or "Europe/Warsaw",
            )
            for aid, a in all_agencies.items()
        ]
        cur.executemany("INSERT OR REPLACE INTO agencies VALUES (?, ?, ?, ?)", agencies_rows)

        routes_rows = []
        for rid in used_route_ids:
            r = allowed_routes[rid]
            aid = r.get("agency_id") or next(iter(all_agencies))
            short = (r.get("route_short_name") or rid).strip()
            routes_rows.append((
                RAIL_ID_PREFIX + rid,
                RAIL_ID_PREFIX + aid,
                short,
                r.get("route_long_name", ""),
                2,  # Нормализуем к стандартному GTFS route_type = 2 (Rail)
                r.get("route_color") or ("E6000A" if aid == "KW" else "1E4E8C"),
                r.get("route_text_color") or "FFFFFF",
            ))
        cur.executemany("INSERT OR REPLACE INTO routes VALUES (?, ?, ?, ?, ?, ?, ?)", routes_rows)

        stops_rows = []
        for sid in used_stop_ids:
            s = raw_stops[sid]
            lat = float(s["stop_lat"])
            lon = float(s["stop_lon"])
            name = (s.get("stop_name") or sid).strip()
            pref_sid = RAIL_ID_PREFIX + sid
            zone = infer_rail_zone(name, lat, lon)
            stops_coords.append((pref_sid, lat, lon))
            stops_rows.append((
                pref_sid,
                s.get("stop_code", ""),
                name,
                lat,
                lon,
                zone,
                s.get("platform_code", ""),
            ))
        cur.executemany("INSERT OR REPLACE INTO stops VALUES (?, ?, ?, ?, ?, ?, ?)", stops_rows)

        calendars_rows = []
        for r in read_zip_csv(zf, "calendar.txt"):
            sid = r.get("service_id", "")
            if sid not in used_service_ids:
                continue
            try:
                start_d = int(r["start_date"])
                end_d = int(r["end_date"])
            except (KeyError, ValueError):
                continue
            calendars_rows.append((
                RAIL_ID_PREFIX + sid,
                1 if r.get("monday") == "1" else 0,
                1 if r.get("tuesday") == "1" else 0,
                1 if r.get("wednesday") == "1" else 0,
                1 if r.get("thursday") == "1" else 0,
                1 if r.get("friday") == "1" else 0,
                1 if r.get("saturday") == "1" else 0,
                1 if r.get("sunday") == "1" else 0,
                start_d,
                end_d,
            ))
        if calendars_rows:
            cur.executemany("INSERT OR REPLACE INTO calendars VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", calendars_rows)

        cal_dates_rows = []
        for r in read_zip_csv(zf, "calendar_dates.txt"):
            sid = r.get("service_id", "")
            if sid not in used_service_ids:
                continue
            try:
                cal_dates_rows.append((RAIL_ID_PREFIX + sid, int(r["date"]), int(r["exception_type"])))
            except (KeyError, ValueError):
                continue
        if cal_dates_rows:
            cur.executemany("INSERT OR REPLACE INTO calendar_dates VALUES (?, ?, ?)", cal_dates_rows)

        trips_rows = []
        st_rows = []
        for tid in valid_trip_ids:
            t = raw_trips[tid]
            sts = sorted(trip_stop_times[tid], key=lambda x: x[0])
            last_stop_name = (raw_stops[sts[-1][1]].get("stop_name") or "").strip()
            headsign = (t.get("trip_headsign") or last_stop_name).strip()
            shid = t.get("shape_id", "")
            trips_rows.append((
                RAIL_ID_PREFIX + tid,
                RAIL_ID_PREFIX + t["route_id"],
                RAIL_ID_PREFIX + t["service_id"],
                headsign,
                int(t.get("direction_id") or 0),
                (RAIL_ID_PREFIX + shid) if shid else "",
                int(t.get("wheelchair_accessible") or 1),
            ))
            for seq, sid, arr_sec, dep_sec in sts:
                st_rows.append((RAIL_ID_PREFIX + tid, seq, RAIL_ID_PREFIX + sid, arr_sec, dep_sec, 0))
        cur.executemany("INSERT OR REPLACE INTO trips VALUES (?, ?, ?, ?, ?, ?, ?)", trips_rows)
        for i in range(0, len(st_rows), 10_000):
            cur.executemany("INSERT OR REPLACE INTO stop_times VALUES (?, ?, ?, ?, ?, ?)", st_rows[i:i + 10_000])

        # Сохраняем только точки геометрии shapes внутри расширенного bbox Познани с упрощением Дугласа-Пекера
        if used_shape_ids:
            rail_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
            for r in read_zip_csv(zf, "shapes.txt"):
                shid = r.get("shape_id", "")
                if shid not in used_shape_ids:
                    continue
                try:
                    lat = float(r["shape_pt_lat"])
                    lon = float(r["shape_pt_lon"])
                    seq = int(r["shape_pt_sequence"])
                except (KeyError, ValueError):
                    continue
                if (POZNAN_MIN_LAT - 0.10) <= lat <= (POZNAN_MAX_LAT + 0.10) and (POZNAN_MIN_LON - 0.15) <= lon <= (POZNAN_MAX_LON + 0.15):
                    rail_shapes[shid].append((seq, lat, lon))
            shape_batch = []
            for shid, pts in rail_shapes.items():
                pts.sort(key=lambda x: x[0])
                simplified = simplify_shape_dp(pts)
                pref_shid = RAIL_ID_PREFIX + shid
                for seq, lat, lon in simplified:
                    shape_batch.append((pref_shid, seq, round(lat, 5), round(lon, 5)))
                if len(shape_batch) >= 10_000:
                    cur.executemany("INSERT OR REPLACE INTO shapes VALUES (?, ?, ?, ?)", shape_batch)
                    shape_batch.clear()
            if shape_batch:
                cur.executemany("INSERT OR REPLACE INTO shapes VALUES (?, ?, ?, ?)", shape_batch)

        return len(stops_rows), len(trips_rows)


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


def merge_ska_gtfs(
    cur: sqlite3.Cursor,
    ska_zip_path: Path,
    ztm_route_short_names: set[str],
    ztm_stops: list[tuple[str, str, float, float]],
    stops_coords: list[tuple[str, float, float]],
    stop_names_by_id: dict[str, str],
) -> tuple[int, int, int]:
    """
    Добавляет в SQLite-базу автобусные линии Swarzędzka Komunikacja Autobusowa (SKA, серия 400–499).
    Выполняет жёсткую дедупликацию по короткому номеру линии относительно основного фида ZTM Poznań
    и переиспользует общие остановки ZTM в радиусе <= 25 м с тем же названием.
    Возвращает `(ska_stops_count, ska_routes_count, ska_trips_count)`.
    """
    with zipfile.ZipFile(ska_zip_path, "r") as zf:
        agencies = {}
        for r in read_zip_csv(zf, "agency.txt"):
            aid = r.get("agency_id") or "ska"
            agencies[aid] = r
        if not agencies:
            agencies["ska"] = {"agency_id": "ska", "agency_name": "Swarzędzka Komunikacja Autobusowa", "agency_url": "", "agency_timezone": "Europe/Warsaw"}

        allowed_routes: dict[str, dict] = {}
        for r in read_zip_csv(zf, "routes.txt"):
            rid = r.get("route_id", "")
            if not rid:
                continue
            short = (r.get("route_short_name") or rid).strip()
            rtype = int(r.get("route_type") or 3)
            if not _is_ska_bus_line(short, rtype):
                continue
            # Дедупликация с основным фидом ZTM Poznań (например, общие линии 400, 401, 405, 406, 407, 412, 425)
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
            if tid and sid and rid in allowed_routes:
                raw_trips[tid] = r

        if not raw_trips:
            return 0, 0, 0

        trip_stop_times: dict[str, list[tuple[int, str, int, int, int]]] = defaultdict(list)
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
            pickup_type = int(r.get("pickup_type") or 0)
            drop_off_type = int(r.get("drop_off_type") or 0)
            is_on_demand = (
                (1 if (pickup_type == 3 or drop_off_type == 3) else 0)
                | (2 if pickup_type == 1 else 0)
                | (4 if drop_off_type == 1 else 0)
            )
            trip_stop_times[tid].append((seq, sid, arr_sec, dep_sec, is_on_demand))

        valid_trip_ids = {tid for tid, sts in trip_stop_times.items() if len(sts) >= 2}
        if not valid_trip_ids:
            return 0, 0, 0

        used_stop_ids: set[str] = set()
        used_route_ids: set[str] = set()
        used_service_ids: set[str] = set()
        used_shape_ids: set[str] = set()

        for tid in valid_trip_ids:
            t = raw_trips[tid]
            used_route_ids.add(t["route_id"])
            used_service_ids.add(t["service_id"])
            shid = t.get("shape_id", "")
            if shid:
                used_shape_ids.add(shid)
            for _, sid, _, _, _ in trip_stop_times[tid]:
                used_stop_ids.add(sid)

        # Сопоставляем общие остановки SKA с существующими остановками ZTM (в радиусе <= 25 м с тем же названием)
        ztm_by_folded: dict[str, list[tuple[str, float, float]]] = defaultdict(list)
        for z_id, z_name, z_lat, z_lon in ztm_stops:
            ztm_by_folded[fold_stop_name(z_name)].append((z_id, z_lat, z_lon))

        stop_id_map: dict[str, str] = {}
        new_stops_rows = []
        for sid in used_stop_ids:
            s = raw_stops[sid]
            lat = float(s["stop_lat"])
            lon = float(s["stop_lon"])
            name = (s.get("stop_name") or sid).strip()
            folded = fold_stop_name(name)
            matched_ztm = None
            for z_id, z_lat, z_lon in ztm_by_folded.get(folded, ()):
                if haversine_meters(lat, lon, z_lat, z_lon) <= 25.0:
                    matched_ztm = z_id
                    break
            if matched_ztm is not None:
                stop_id_map[sid] = matched_ztm
            else:
                pref_sid = SKA_ID_PREFIX + sid
                stop_id_map[sid] = pref_sid
                zone = (s.get("zone_id") or "").strip() or _infer_ska_zone(name, lat, lon)
                stops_coords.append((pref_sid, lat, lon))
                stop_names_by_id[pref_sid] = name
                new_stops_rows.append((
                    pref_sid,
                    s.get("stop_code", ""),
                    name,
                    lat,
                    lon,
                    zone,
                    s.get("platform_code", ""),
                ))

        agencies_rows = [
            (
                SKA_ID_PREFIX + aid,
                a.get("agency_name") or "Swarzędzka Komunikacja Autobusowa",
                a.get("agency_url", ""),
                a.get("agency_timezone") or "Europe/Warsaw",
            )
            for aid, a in agencies.items()
        ]
        cur.executemany("INSERT OR REPLACE INTO agencies VALUES (?, ?, ?, ?)", agencies_rows)

        routes_rows = []
        for rid in used_route_ids:
            r = allowed_routes[rid]
            aid = r.get("agency_id") or next(iter(agencies))
            short = (r.get("route_short_name") or rid).strip()
            routes_rows.append((
                SKA_ID_PREFIX + rid,
                SKA_ID_PREFIX + aid,
                short,
                r.get("route_long_name", ""),
                3,
                r.get("route_color") or "0B6E4F",
                r.get("route_text_color") or "FFFFFF",
            ))
        cur.executemany("INSERT OR REPLACE INTO routes VALUES (?, ?, ?, ?, ?, ?, ?)", routes_rows)

        if new_stops_rows:
            cur.executemany("INSERT OR REPLACE INTO stops VALUES (?, ?, ?, ?, ?, ?, ?)", new_stops_rows)

        calendars_rows = []
        for r in read_zip_csv(zf, "calendar.txt"):
            sid = r.get("service_id", "")
            if sid not in used_service_ids:
                continue
            try:
                start_d = int(r["start_date"])
                end_d = int(r["end_date"])
            except (KeyError, ValueError):
                continue
            calendars_rows.append((
                SKA_ID_PREFIX + sid,
                1 if r.get("monday") == "1" else 0,
                1 if r.get("tuesday") == "1" else 0,
                1 if r.get("wednesday") == "1" else 0,
                1 if r.get("thursday") == "1" else 0,
                1 if r.get("friday") == "1" else 0,
                1 if r.get("saturday") == "1" else 0,
                1 if r.get("sunday") == "1" else 0,
                start_d,
                end_d,
            ))
        if calendars_rows:
            cur.executemany("INSERT OR REPLACE INTO calendars VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", calendars_rows)

        cal_dates_rows = []
        for r in read_zip_csv(zf, "calendar_dates.txt"):
            sid = r.get("service_id", "")
            if sid not in used_service_ids:
                continue
            try:
                cal_dates_rows.append((SKA_ID_PREFIX + sid, int(r["date"]), int(r["exception_type"])))
            except (KeyError, ValueError):
                continue
        if cal_dates_rows:
            cur.executemany("INSERT OR REPLACE INTO calendar_dates VALUES (?, ?, ?)", cal_dates_rows)

        trips_rows = []
        st_rows = []
        for tid in valid_trip_ids:
            t = raw_trips[tid]
            sts = sorted(trip_stop_times[tid], key=lambda x: x[0])
            last_stop_name = (raw_stops[sts[-1][1]].get("stop_name") or "").strip()
            headsign = (t.get("trip_headsign") or last_stop_name).strip()
            shid = t.get("shape_id", "")
            trips_rows.append((
                SKA_ID_PREFIX + tid,
                SKA_ID_PREFIX + t["route_id"],
                SKA_ID_PREFIX + t["service_id"],
                headsign,
                int(t.get("direction_id") or 0),
                (SKA_ID_PREFIX + shid) if shid else "",
                int(t.get("wheelchair_accessible") or 1),
            ))
            for seq, sid, arr_sec, dep_sec, on_dem in sts:
                st_rows.append((SKA_ID_PREFIX + tid, seq, stop_id_map[sid], arr_sec, dep_sec, on_dem))
        cur.executemany("INSERT OR REPLACE INTO trips VALUES (?, ?, ?, ?, ?, ?, ?)", trips_rows)
        for i in range(0, len(st_rows), 10_000):
            cur.executemany("INSERT OR REPLACE INTO stop_times VALUES (?, ?, ?, ?, ?, ?)", st_rows[i:i + 10_000])

        if used_shape_ids:
            ska_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
            for r in read_zip_csv(zf, "shapes.txt"):
                shid = r.get("shape_id", "")
                if shid not in used_shape_ids:
                    continue
                try:
                    lat = float(r["shape_pt_lat"])
                    lon = float(r["shape_pt_lon"])
                    seq = int(r["shape_pt_sequence"])
                except (KeyError, ValueError):
                    continue
                ska_shapes[shid].append((seq, lat, lon))
            shape_batch = []
            for shid, pts in ska_shapes.items():
                pts.sort(key=lambda x: x[0])
                simplified = simplify_shape_dp(pts)
                pref_shid = SKA_ID_PREFIX + shid
                for seq, lat, lon in simplified:
                    shape_batch.append((pref_shid, seq, round(lat, 5), round(lon, 5)))
                if len(shape_batch) >= 10_000:
                    cur.executemany("INSERT OR REPLACE INTO shapes VALUES (?, ?, ?, ?)", shape_batch)
                    shape_batch.clear()
            if shape_batch:
                cur.executemany("INSERT OR REPLACE INTO shapes VALUES (?, ?, ?, ?)", shape_batch)

        return len(new_stops_rows), len(routes_rows), len(trips_rows)


def get_warsaw_today() -> dt.date:
    if ZoneInfo is not None:
        try:
            return dt.datetime.now(ZoneInfo("Europe/Warsaw")).date()
        except Exception:
            pass
    return (dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=1)).date()


def encode_java_utf(s: str) -> bytes:
    """Кодирует строку в формат Java DataOutputStream.writeUTF (2-byte big-endian len + Modified UTF-8)."""
    out = bytearray()
    for ch in s:
        cp = ord(ch)
        if 0x0001 <= cp <= 0x007F:
            out.append(cp)
        elif cp == 0x0000 or (0x0080 <= cp <= 0x07FF):
            out.append(0xC0 | ((cp >> 6) & 0x1F))
            out.append(0x80 | (cp & 0x3F))
        elif cp <= 0xFFFF:
            out.append(0xE0 | ((cp >> 12) & 0x0F))
            out.append(0x80 | ((cp >> 6) & 0x3F))
            out.append(0x80 | (cp & 0x3F))
        else:
            # Surrogate pair in Modified UTF-8
            cp2 = cp - 0x10000
            hi = 0xD800 + (cp2 >> 10)
            lo = 0xDC00 + (cp2 & 0x3FF)
            for sur in (hi, lo):
                out.append(0xE0 | ((sur >> 12) & 0x0F))
                out.append(0x80 | ((sur >> 6) & 0x3F))
                out.append(0x80 | (sur & 0x3F))
    return struct.pack(">H", len(out)) + bytes(out)


def _pack_int_array(values: list[int]) -> bytes:
    if not values:
        return struct.pack(">i", 0)
    return struct.pack(f">i{len(values)}i", len(values), *values)


def _pack_double_array(values: list[float]) -> bytes:
    if not values:
        return struct.pack(">i", 0)
    return struct.pack(f">i{len(values)}d", len(values), *values)


def _pack_string_array(values: list[str]) -> bytes:
    parts = [struct.pack(">i", len(values))]
    for s in values:
        parts.append(encode_java_utf(s))
    return b"".join(parts)


def _pack_nullable_string_array(values: list[str | None]) -> bytes:
    parts = [struct.pack(">i", len(values))]
    for s in values:
        if s is None:
            parts.append(b"\x00")
        else:
            parts.append(b"\x01")
            parts.append(encode_java_utf(s))
    return b"".join(parts)


def _resolve_active_services_for_date(
    target_date: dt.date,
    calendars: list[tuple],
    cal_dates_by_date: dict[int, list[tuple[str, int]]],
) -> list[str]:
    """
    Полный аналог TransitGraphRepository.resolveActiveServicesForDate:
    резолвит ZTM и ж/д (`rail_`) независимо, с раздельными фолбэками.
    """
    date_int = int(target_date.strftime("%Y%m%d"))
    dow_idx = target_date.weekday()  # 0=Mon .. 6=Sun

    exact_active: set[str] = set()
    for cal in calendars:
        # (service_id, mon, tue, wed, thu, fri, sat, sun, start_date, end_date)
        if cal[8] <= date_int <= cal[9] and cal[1 + dow_idx] == 1:
            exact_active.add(cal[0])

    for sid, ex_type in cal_dates_by_date.get(date_int, ()):
        if ex_type == 1:
            exact_active.add(sid)
        elif ex_type == 2:
            exact_active.discard(sid)

    ztm_active = {s for s in exact_active if not s.startswith(RAIL_ID_PREFIX) and not s.startswith(SKA_ID_PREFIX)}
    rail_active = {s for s in exact_active if s.startswith(RAIL_ID_PREFIX)}
    ska_active = {s for s in exact_active if s.startswith(SKA_ID_PREFIX)}

    if not ztm_active:
        ztm_cals = [c for c in calendars if not c[0].startswith(RAIL_ID_PREFIX) and not c[0].startswith(SKA_ID_PREFIX)]
        by_dow = [c[0] for c in ztm_cals if c[1 + dow_idx] == 1]
        ztm_active.update(by_dow if by_dow else [c[0] for c in ztm_cals])

    if not ska_active:
        ska_cals = [c for c in calendars if c[0].startswith(SKA_ID_PREFIX)]
        if ska_cals:
            by_dow = [c[0] for c in ska_cals if c[1 + dow_idx] == 1]
            ska_active.update(by_dow if by_dow else [c[0] for c in ska_cals])

    if not rail_active:
        rail_cals = [c for c in calendars if c[0].startswith(RAIL_ID_PREFIX)]
        by_cal = [c[0] for c in rail_cals if c[1 + dow_idx] == 1]
        rail_active.update(by_cal)
        if not rail_active:
            for delta in (7, -7, 1, -1):
                probe_int = int((target_date + dt.timedelta(days=delta)).strftime("%Y%m%d"))
                probe_rail = [
                    sid for sid, ex_type in cal_dates_by_date.get(probe_int, ())
                    if sid.startswith(RAIL_ID_PREFIX) and ex_type == 1
                ]
                if probe_rail:
                    rail_active.update(probe_rail)
                    break
        if not rail_active:
            avail_rail_dates = [
                (dt.date(d // 10000, (d // 100) % 100, d % 100), d)
                for d, entries in cal_dates_by_date.items()
                if any(sid.startswith(RAIL_ID_PREFIX) and ex_type == 1 for sid, ex_type in entries)
            ]
            if avail_rail_dates:
                same_dow = [pair for pair in avail_rail_dates if pair[0].weekday() == dow_idx]
                pool = same_dow if same_dow else avail_rail_dates
                nearest_d = min(pool, key=lambda pair: abs((pair[0] - target_date).days))[1]
                rail_active.update(
                    sid for sid, ex_type in cal_dates_by_date.get(nearest_d, ())
                    if sid.startswith(RAIL_ID_PREFIX) and ex_type == 1
                )

    return sorted(ztm_active | rail_active | ska_active)


def _serialize_raptor_graph_for_services(
    conn: sqlite3.Connection,
    service_ids: list[str],
    yesterday_service_ids: list[str],
    stops: list[tuple],
    stop_id_to_index: dict[str, int],
    route_by_id: dict[str, tuple],
    footpath_offsets: list[int],
    footpath_to_stop: list[int],
    footpath_walk_sec: list[int],
    footpath_distance_meters: list[int],
) -> bytes:
    """
    Строит граф RaptorData (100% эквивалент TransitGraphBuilder.kt, включая ночные рейсы 24:00+ вчерашнего дня)
    и сериализует его в бинарный формат RaptorDataCache v1 (MAGIC=0x4F445243, FORMAT_VERSION=1).
    Поля dbFingerprint (offset 8..15) и serviceDateYyyymmdd (offset 16..19) заполняются 0
    и патчатся на устройстве при распаковке бандла под актуальный fingerprint БД.
    """
    cur = conn.cursor()
    trips: list[tuple] = []
    for i in range(0, len(service_ids), 500):
        chunk = service_ids[i:i + 500]
        ph = ",".join("?" for _ in chunk)
        cur.execute(
            f"SELECT trip_id, route_id, trip_headsign, shape_id, wheelchair_accessible "
            f"FROM trips WHERE service_id IN ({ph})",
            chunk,
        )
        trips.extend(cur.fetchall())

    trip_by_id = {t[0]: t for t in trips}

    stop_times_by_trip: dict[str, list[tuple[int, int, int, int, int]]] = defaultdict(list)
    for i in range(0, len(service_ids), 500):
        chunk = service_ids[i:i + 500]
        ph = ",".join("?" for _ in chunk)
        cur.execute(
            f"SELECT st.trip_id, st.stop_sequence, st.stop_id, st.arrival_time_sec, st.departure_time_sec, st.is_on_demand "
            f"FROM stop_times st INNER JOIN trips t ON st.trip_id = t.trip_id "
            f"WHERE t.service_id IN ({ph})",
            chunk,
        )
        for tid, seq, sid, arr, dep, on_demand in cur:
            s_idx = stop_id_to_index.get(sid)
            if s_idx is None or tid not in trip_by_id:
                continue
            stop_times_by_trip[tid].append((seq, s_idx, arr, dep, int(on_demand or 0) & 0x07))

    # Добавляем ночные рейсы >= 24:00:00 из вчерашних активных service_id (сдвиг на -86400 сек и префикс prev_)
    if yesterday_service_ids:
        yest_overnight_ids: list[str] = []
        for i in range(0, len(yesterday_service_ids), 500):
            chunk = yesterday_service_ids[i:i + 500]
            ph = ",".join("?" for _ in chunk)
            cur.execute(
                f"SELECT DISTINCT t.trip_id FROM trips t "
                f"INNER JOIN stop_times st ON st.trip_id = t.trip_id "
                f"WHERE t.service_id IN ({ph}) AND (st.departure_time_sec >= 86400 OR st.arrival_time_sec >= 86400)",
                chunk,
            )
            yest_overnight_ids.extend(row[0] for row in cur.fetchall())

        yest_trip_map: dict[str, str] = {}
        for i in range(0, len(yest_overnight_ids), 500):
            chunk = yest_overnight_ids[i:i + 500]
            ph = ",".join("?" for _ in chunk)
            cur.execute(
                f"SELECT trip_id, route_id, trip_headsign, shape_id, wheelchair_accessible "
                f"FROM trips WHERE trip_id IN ({ph})",
                chunk,
            )
            for row in cur.fetchall():
                pref_tid = "prev_" + row[0]
                if pref_tid not in trip_by_id:
                    trip_by_id[pref_tid] = (pref_tid, row[1], row[2], row[3], row[4])
                    yest_trip_map[row[0]] = pref_tid

        for i in range(0, len(yest_overnight_ids), 500):
            chunk = yest_overnight_ids[i:i + 500]
            ph = ",".join("?" for _ in chunk)
            cur.execute(
                f"SELECT trip_id, stop_sequence, stop_id, arrival_time_sec, departure_time_sec, is_on_demand "
                f"FROM stop_times WHERE trip_id IN ({ph})",
                chunk,
            )
            for orig_tid, seq, sid, arr, dep, on_demand in cur:
                pref_tid = yest_trip_map.get(orig_tid)
                s_idx = stop_id_to_index.get(sid)
                if pref_tid is None or s_idx is None:
                    continue
                stop_times_by_trip[pref_tid].append(
                    (seq, s_idx, arr - 86_400, dep - 86_400, int(on_demand or 0) & 0x07)
                )

    # Группируем рейсы в паттерны с идентичной последовательностью остановок
    pattern_map: dict[tuple[str, tuple[int, ...]], list[tuple[tuple, list[tuple[int, int, int, int, int]]]]] = {}
    for tid, st_list in stop_times_by_trip.items():
        if len(st_list) < 2:
            continue
        st_list.sort(key=lambda x: x[0])
        trip = trip_by_id[tid]
        stop_seq = tuple(st[1] for st in st_list)
        key = (trip[1], stop_seq)
        pattern_map.setdefault(key, []).append((trip, st_list))

    entries = list(pattern_map.items())
    pattern_count = len(entries)
    pattern_stop_offsets = [0] * (pattern_count + 1)
    pattern_trip_offsets = [0] * (pattern_count + 1)
    pattern_route_short_name: list[str] = [""] * pattern_count
    pattern_route_type: list[int] = [3] * pattern_count
    pattern_route_color: list[str | None] = [None] * pattern_count
    pattern_headsign: list[str] = [""] * pattern_count

    total_pattern_stops = 0
    total_trips = 0
    total_st_entries = 0

    for p, ((route_id, stop_seq), p_trips) in enumerate(entries):
        p_trips.sort(key=lambda item: item[1][0][3])  # first stop departure_time_sec
        pattern_stop_offsets[p] = total_pattern_stops
        pattern_trip_offsets[p] = total_trips
        total_pattern_stops += len(stop_seq)
        total_trips += len(p_trips)
        total_st_entries += len(p_trips) * len(stop_seq)

        route = route_by_id.get(route_id)
        if route is not None:
            pattern_route_short_name[p] = route[1]
            pattern_route_type[p] = route[3]
            pattern_route_color[p] = route[4]
            route_long_name = route[2] or ""
        else:
            pattern_route_short_name[p] = route_id
            pattern_route_type[p] = 3
            pattern_route_color[p] = None
            route_long_name = ""

        first_hs = p_trips[0][0][2] if p_trips else ""
        pattern_headsign[p] = first_hs if first_hs.strip() else route_long_name

    pattern_stop_offsets[pattern_count] = total_pattern_stops
    pattern_trip_offsets[pattern_count] = total_trips

    stop_count = len(stops)
    pattern_stops: list[int] = []
    trip_ids: list[str] = []
    trip_shape_ids: list[str] = []
    trip_pattern_index: list[int] = []
    trip_wheelchair: list[int] = []
    trip_st_offsets: list[int] = []
    arrival_times: list[int] = []
    departure_times: list[int] = []
    on_demand_bytes = bytearray(total_st_entries)
    stop_pattern_counts = [0] * stop_count

    st_cursor = 0
    for p, ((_, stop_seq), p_trips) in enumerate(entries):
        for s_idx in stop_seq:
            pattern_stops.append(s_idx)
            stop_pattern_counts[s_idx] += 1
        for trip, st_list in p_trips:
            trip_ids.append(trip[0])
            trip_shape_ids.append(trip[3] or "")
            trip_pattern_index.append(p)
            trip_wheelchair.append(trip[4])
            trip_st_offsets.append(st_cursor)
            for _, _, arr, dep, on_dem in st_list:
                arrival_times.append(arr)
                departure_times.append(dep)
                on_demand_bytes[st_cursor] = on_dem
                st_cursor += 1
    trip_st_offsets.append(st_cursor)

    # CSR reverse index: stop -> (pattern, pos)
    stop_to_pattern_offsets = [0] * (stop_count + 1)
    total_sp = 0
    for s in range(stop_count):
        stop_to_pattern_offsets[s] = total_sp
        total_sp += stop_pattern_counts[s]
    stop_to_pattern_offsets[stop_count] = total_sp

    stop_to_patterns = [0] * total_sp
    stop_to_pattern_pos = [0] * total_sp
    stop_fill = list(stop_to_pattern_offsets)
    for p in range(pattern_count):
        p_start = pattern_stop_offsets[p]
        p_end = pattern_stop_offsets[p + 1]
        for pos in range(p_end - p_start):
            s_idx = pattern_stops[p_start + pos]
            w_idx = stop_fill[s_idx]
            stop_fill[s_idx] = w_idx + 1
            stop_to_patterns[w_idx] = p
            stop_to_pattern_pos[w_idx] = pos

    stop_ids = [s[0] for s in stops]
    stop_names = [s[1] for s in stops]
    stop_lats = [float(s[2]) for s in stops]
    stop_lons = [float(s[3]) for s in stops]
    stop_zones = [(s[4] if (s[4] and s[4].strip()) else "A") for s in stops]
    stop_platforms = [s[5] or "" for s in stops]

    chunks = [
        # Header: MAGIC, FORMAT_VERSION, placeholder dbFingerprint (0L), placeholder serviceDate (0)
        struct.pack(">iiqi", RAPTOR_CACHE_MAGIC, RAPTOR_CACHE_VERSION, 0, 0),
        # Stops
        struct.pack(">i", stop_count),
        _pack_string_array(stop_ids),
        _pack_string_array(stop_names),
        _pack_double_array(stop_lats),
        _pack_double_array(stop_lons),
        _pack_string_array(stop_zones),
        _pack_string_array(stop_platforms),
        # Patterns
        struct.pack(">i", pattern_count),
        _pack_int_array(pattern_stop_offsets),
        _pack_int_array(pattern_stops),
        _pack_int_array(pattern_trip_offsets),
        _pack_string_array(pattern_route_short_name),
        _pack_int_array(pattern_route_type),
        _pack_nullable_string_array(pattern_route_color),
        _pack_string_array(pattern_headsign),
        # Trips
        struct.pack(">i", total_trips),
        _pack_string_array(trip_ids),
        _pack_string_array(trip_shape_ids),
        _pack_int_array(trip_pattern_index),
        _pack_int_array(trip_wheelchair),
        _pack_int_array(trip_st_offsets),
        _pack_int_array(arrival_times),
        _pack_int_array(departure_times),
        struct.pack(">i", len(on_demand_bytes)),
        bytes(on_demand_bytes),
        # Reverse index
        _pack_int_array(stop_to_pattern_offsets),
        _pack_int_array(stop_to_patterns),
        _pack_int_array(stop_to_pattern_pos),
        # Footpaths
        _pack_int_array(footpath_offsets),
        _pack_int_array(footpath_to_stop),
        _pack_int_array(footpath_walk_sec),
        _pack_int_array(footpath_distance_meters),
    ]
    return b"".join(chunks)


def build_raptor_bundle(db_path: Path, output_dir: Path, num_days: int = RAPTOR_PREBUILD_DAYS) -> dict:
    """
    Заранее формирует бинарные графы RAPTOR на ближайшие `num_days` дней (с дедупликацией
    одинаковых расписаний Пн–Пт) и упаковывает их в `raptor_graphs.bundle.gz`.
    На телефоне распаковка занимает < 200 мс, полностью исключая первичную сборку графа из SQLite!
    """
    bundle_path = output_dir / "raptor_graphs.bundle.gz"
    conn = sqlite3.connect(str(db_path))
    cur = conn.cursor()

    cur.execute("SELECT stop_id, stop_name, stop_lat, stop_lon, zone_id, platform_code FROM stops ORDER BY stop_name ASC")
    stops = cur.fetchall()
    stop_id_to_index = {s[0]: i for i, s in enumerate(stops)}
    stop_count = len(stops)

    cur.execute("SELECT route_id, short_name, long_name, route_type, route_color FROM routes")
    route_by_id = {r[0]: r for r in cur.fetchall()}

    cur.execute("SELECT service_id, monday, tuesday, wednesday, thursday, friday, saturday, sunday, start_date, end_date FROM calendars")
    calendars = cur.fetchall()

    cal_dates_by_date: dict[int, list[tuple[str, int]]] = defaultdict(list)
    cur.execute("SELECT service_id, date, exception_type FROM calendar_dates")
    for sid, d_int, ex_type in cur.fetchall():
        cal_dates_by_date[d_int].append((sid, ex_type))

    # Предрасчитываем CSR-массивы пересадок один раз (они общие для всех дней)
    fp_by_stop: list[list[tuple[int, int, int]]] = [[] for _ in range(stop_count)]
    cur.execute("SELECT from_stop_id, to_stop_id, min_transfer_time_sec, distance_meters FROM transfers")
    for from_id, to_id, min_sec, dist_m in cur.fetchall():
        f_idx = stop_id_to_index.get(from_id)
        t_idx = stop_id_to_index.get(to_id)
        if f_idx is None or t_idx is None or f_idx == t_idx:
            continue
        fp_by_stop[f_idx].append((t_idx, max(30, int(min_sec)), max(10, int(dist_m))))

    footpath_offsets = [0] * (stop_count + 1)
    footpath_to_stop: list[int] = []
    footpath_walk_sec: list[int] = []
    footpath_distance_meters: list[int] = []
    cursor = 0
    for s in range(stop_count):
        footpath_offsets[s] = cursor
        for t_idx, w_sec, d_m in fp_by_stop[s]:
            footpath_to_stop.append(t_idx)
            footpath_walk_sec.append(w_sec)
            footpath_distance_meters.append(d_m)
            cursor += 1
    footpath_offsets[stop_count] = cursor

    today = get_warsaw_today()
    date_entries: list[tuple[int, int]] = []  # (dateYyyymmdd, unique_graph_idx)
    service_set_to_idx: dict[tuple[tuple[str, ...], tuple[str, ...]], int] = {}
    unique_service_sets: list[tuple[list[str], list[str]]] = []

    for offset in range(num_days):
        target_date = today + dt.timedelta(days=offset)
        date_int = int(target_date.strftime("%Y%m%d"))
        active = _resolve_active_services_for_date(target_date, calendars, cal_dates_by_date)
        yest_active = _resolve_active_services_for_date(target_date - dt.timedelta(days=1), calendars, cal_dates_by_date)
        key = (tuple(active), tuple(yest_active))
        if key not in service_set_to_idx:
            service_set_to_idx[key] = len(unique_service_sets)
            unique_service_sets.append((active, yest_active))
        date_entries.append((date_int, service_set_to_idx[key]))

    unique_payloads: list[bytes] = []
    for svc_ids, yest_svc_ids in unique_service_sets:
        payload = _serialize_raptor_graph_for_services(
            conn=conn,
            service_ids=svc_ids,
            yesterday_service_ids=yest_svc_ids,
            stops=stops,
            stop_id_to_index=stop_id_to_index,
            route_by_id=route_by_id,
            footpath_offsets=footpath_offsets,
            footpath_to_stop=footpath_to_stop,
            footpath_walk_sec=footpath_walk_sec,
            footpath_distance_meters=footpath_distance_meters,
        )
        unique_payloads.append(payload)

    conn.close()

    with gzip.open(bundle_path, "wb", compresslevel=9) as gz:
        gz.write(struct.pack(">iii", RAPTOR_BUNDLE_MAGIC, RAPTOR_BUNDLE_VERSION, len(date_entries)))
        for date_int, g_idx in date_entries:
            gz.write(struct.pack(">ii", date_int, g_idx))
        gz.write(struct.pack(">i", len(unique_payloads)))
        for payload in unique_payloads:
            gz.write(struct.pack(">i", len(payload)))
            gz.write(payload)

    return {
        "raptor_bundle_filename": bundle_path.name,
        "raptor_bundle_sha256": sha256_file(bundle_path),
        "raptor_bundle_size_bytes": bundle_path.stat().st_size,
        "raptor_bundle_dates": [d for d, _ in date_entries],
        "raptor_bundle_unique_graphs": len(unique_payloads),
    }


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def extract_feed_version(zip_path: Path) -> str:
    """Читает `feed_version` из `feed_info.txt` внутри GTFS ZIP (если файл присутствует)."""
    try:
        with zipfile.ZipFile(zip_path, "r") as zf:
            for row in read_zip_csv(zf, "feed_info.txt"):
                fv = (row.get("feed_version") or "").strip()
                if fv:
                    return fv
                start = (row.get("feed_start_date") or "").strip()
                end = (row.get("feed_end_date") or "").strip()
                if start or end:
                    return f"{start}-{end}".strip("-")
    except Exception:
        pass
    return "n/a"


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
        "### PyrTransit • ZTM Poznań Schedule Check",
        "",
        "| Параметр | Значение |",
        "| --- | --- |",
        f"| Время проверки (UTC) | `{check_time_utc}` |",
        f"| `feed_version` (`feed_info.txt`) | `{feed_version}` |",
        f"| SHA-256 архива ZTM | `{ztm_zip_sha256}` |",
        f"| Принудительная пересборка (`force_rebuild`) | `{str(force_rebuild).lower()}` |",
        f"| Статус | **{status_label}** |",
    ]
    if metadata is not None:
        lines.extend([
            f"| Остановок / Рейсов | `{metadata.get('stops_count', 0)}` / `{metadata.get('trips_count', 0)}` |",
            f"| Размер `poznan_schedule.db.gz` | `{metadata.get('compressed_size_bytes', 0) / (1024 * 1024):.2f} MB` |",
        ])
    lines.append("")
    summary_path.parent.mkdir(parents=True, exist_ok=True)
    with summary_path.open("a", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def write_github_output(output_path: Path | None, values: dict[str, str]) -> None:
    if output_path is None:
        return
    with output_path.open("a", encoding="utf-8") as f:
        for key, val in values.items():
            f.write(f"{key}={val}\n")


def build_database(
    zip_path: Path,
    output_dir: Path,
    rail_zip_path: Path | None = None,
    ska_zip_path: Path | None = None,
    ztm_zip_sha256: str | None = None,
    ztm_etag: str | None = None,
    ztm_last_modified: str | None = None,
    feed_version: str | None = None,
    pedestrian_graph_path: Path | None = None,
) -> dict:
    output_dir.mkdir(parents=True, exist_ok=True)
    db_path = output_dir / "poznan_schedule.db"
    gz_path = output_dir / "poznan_schedule.db.gz"
    if db_path.exists():
        db_path.unlink()

    conn = sqlite3.connect(str(db_path))
    init_room_schema(conn)
    cur = conn.cursor()

    stops_coords: list[tuple[str, float, float]] = []
    ztm_stops_lookup: list[tuple[str, str, float, float]] = []
    stop_names_by_id: dict[str, str] = {}
    ztm_route_short_names: set[str] = set()
    existing_transfers: set[tuple[str, str]] = set()
    valid_trip_ids: set[str] = set()
    valid_stop_ids: set[str] = set()

    with zipfile.ZipFile(zip_path, "r") as zf:
        agencies = []
        for r in read_zip_csv(zf, "agency.txt"):
            name = r.get("agency_name", "")
            if not name:
                continue
            agencies.append((
                r.get("agency_id") or "ztm_poznan",
                name,
                r.get("agency_url", ""),
                r.get("agency_timezone") or "Europe/Warsaw",
            ))
        cur.executemany("INSERT OR REPLACE INTO agencies VALUES (?, ?, ?, ?)", agencies)

        routes = []
        for r in read_zip_csv(zf, "routes.txt"):
            rid = r.get("route_id", "")
            if not rid:
                continue
            short = (r.get("route_short_name") or rid).strip()
            ztm_route_short_names.add(short.upper())
            routes.append((
                rid,
                r.get("agency_id", ""),
                short,
                r.get("route_long_name", ""),
                int(r.get("route_type") or 3),
                r.get("route_color") or None,
                r.get("route_text_color") or None,
            ))
        cur.executemany("INSERT OR REPLACE INTO routes VALUES (?, ?, ?, ?, ?, ?, ?)", routes)

        stops = []
        for r in read_zip_csv(zf, "stops.txt"):
            sid = r.get("stop_id", "")
            if not sid:
                continue
            try:
                lat = float(r.get("stop_lat", ""))
                lon = float(r.get("stop_lon", ""))
            except ValueError:
                continue
            valid_stop_ids.add(sid)
            sname = (r.get("stop_name") or sid).strip()
            stops_coords.append((sid, lat, lon))
            ztm_stops_lookup.append((sid, sname, lat, lon))
            stop_names_by_id[sid] = sname
            stops.append((
                sid,
                r.get("stop_code", ""),
                sname,
                lat,
                lon,
                r.get("zone_id") or "A",
                r.get("platform_code", ""),
            ))
        cur.executemany("INSERT OR REPLACE INTO stops VALUES (?, ?, ?, ?, ?, ?, ?)", stops)

        calendars = []
        for r in read_zip_csv(zf, "calendar.txt"):
            sid = r.get("service_id", "")
            if not sid:
                continue
            try:
                start_d = int(r["start_date"])
                end_d = int(r["end_date"])
            except (KeyError, ValueError):
                continue
            calendars.append((
                sid,
                1 if r.get("monday") == "1" else 0,
                1 if r.get("tuesday") == "1" else 0,
                1 if r.get("wednesday") == "1" else 0,
                1 if r.get("thursday") == "1" else 0,
                1 if r.get("friday") == "1" else 0,
                1 if r.get("saturday") == "1" else 0,
                1 if r.get("sunday") == "1" else 0,
                start_d,
                end_d,
            ))
        cur.executemany("INSERT OR REPLACE INTO calendars VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", calendars)

        cal_dates = []
        for r in read_zip_csv(zf, "calendar_dates.txt"):
            sid = r.get("service_id", "")
            if not sid:
                continue
            try:
                cal_dates.append((sid, int(r["date"]), int(r["exception_type"])))
            except (KeyError, ValueError):
                continue
        cur.executemany("INSERT OR REPLACE INTO calendar_dates VALUES (?, ?, ?)", cal_dates)

        trips = []
        used_ztm_shape_ids: set[str] = set()
        for r in read_zip_csv(zf, "trips.txt"):
            tid = r.get("trip_id", "")
            rid = r.get("route_id", "")
            sid = r.get("service_id", "")
            if not (tid and rid and sid):
                continue
            valid_trip_ids.add(tid)
            shid = r.get("shape_id", "")
            if shid:
                used_ztm_shape_ids.add(shid)
            trips.append((
                tid,
                rid,
                sid,
                r.get("trip_headsign", ""),
                int(r.get("direction_id") or 0),
                shid,
                int(r.get("wheelchair_accessible") or 0),
            ))
        cur.executemany("INSERT OR REPLACE INTO trips VALUES (?, ?, ?, ?, ?, ?, ?)", trips)

        batch = []
        for r in read_zip_csv(zf, "stop_times.txt"):
            tid = r.get("trip_id", "")
            sid = r.get("stop_id", "")
            if tid not in valid_trip_ids or sid not in valid_stop_ids:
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
            pickup_type = int(r.get("pickup_type") or 0)
            drop_off_type = int(r.get("drop_off_type") or 0)
            is_on_demand = (
                (1 if (pickup_type == 3 or drop_off_type == 3) else 0)
                | (2 if pickup_type == 1 else 0)
                | (4 if drop_off_type == 1 else 0)
            )
            batch.append((tid, seq, sid, arr_sec, dep_sec, is_on_demand))
            if len(batch) >= 10_000:
                cur.executemany("INSERT OR REPLACE INTO stop_times VALUES (?, ?, ?, ?, ?, ?)", batch)
                batch.clear()
        if batch:
            cur.executemany("INSERT OR REPLACE INTO stop_times VALUES (?, ?, ?, ?, ?, ?)", batch)

        ztm_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
        for r in read_zip_csv(zf, "shapes.txt"):
            shid = r.get("shape_id", "")
            if not shid or (used_ztm_shape_ids and shid not in used_ztm_shape_ids):
                continue
            try:
                ztm_shapes[shid].append((int(r["shape_pt_sequence"]), float(r["shape_pt_lat"]), float(r["shape_pt_lon"])))
            except (KeyError, ValueError):
                continue
        shape_batch = []
        for shid, pts in ztm_shapes.items():
            pts.sort(key=lambda x: x[0])
            for seq, lat, lon in simplify_shape_dp(pts):
                shape_batch.append((shid, seq, round(lat, 5), round(lon, 5)))
            if len(shape_batch) >= 10_000:
                cur.executemany("INSERT OR REPLACE INTO shapes VALUES (?, ?, ?, ?)", shape_batch)
                shape_batch.clear()
        if shape_batch:
            cur.executemany("INSERT OR REPLACE INTO shapes VALUES (?, ?, ?, ?)", shape_batch)

        transfers = []
        for r in read_zip_csv(zf, "transfers.txt"):
            f_id = r.get("from_stop_id", "")
            t_id = r.get("to_stop_id", "")
            if f_id not in valid_stop_ids or t_id not in valid_stop_ids or f_id == t_id:
                continue
            min_time = int(r.get("min_transfer_time") or 120)
            dist_m = int(min_time * WALKING_SPEED_MPS)
            hub_min = poznan_hub_min_transfer_sec(
                f_id, stop_names_by_id.get(f_id, ""),
                t_id, stop_names_by_id.get(t_id, ""),
                dist_m,
            )
            if hub_min is not None:
                min_time = max(min_time, hub_min)
            existing_transfers.add((f_id, t_id))
            transfers.append((f_id, t_id, int(r.get("transfer_type") or 0), min_time, dist_m))
        cur.executemany("INSERT OR REPLACE INTO transfers VALUES (?, ?, ?, ?, ?)", transfers)

    rail_stops_count = 0
    rail_trips_count = 0
    if rail_zip_path is not None and rail_zip_path.exists():
        print(f"Merging regional rail GTFS (Koleje Wielkopolskie + Polregio) from {rail_zip_path}...")
        rail_stops_count, rail_trips_count = merge_rail_gtfs(cur, rail_zip_path, stops_coords)
        cur.execute("SELECT stop_id, stop_name FROM stops WHERE stop_id LIKE 'rail_%'")
        for sid, sname in cur.fetchall():
            stop_names_by_id[sid] = sname
        print(f"Merged rail data: {rail_stops_count} stops, {rail_trips_count} trips.")

    ska_stops_count = 0
    ska_routes_count = 0
    ska_trips_count = 0
    if ska_zip_path is not None and ska_zip_path.exists():
        print(f"Merging Swarzędz SKA GTFS (400-499, deduplicated vs ZTM) from {ska_zip_path}...")
        ska_stops_count, ska_routes_count, ska_trips_count = merge_ska_gtfs(
            cur=cur,
            ska_zip_path=ska_zip_path,
            ztm_route_short_names=ztm_route_short_names,
            ztm_stops=ztm_stops_lookup,
            stops_coords=stops_coords,
            stop_names_by_id=stop_names_by_id,
        )
        print(f"Merged SKA data: {ska_stops_count} stops, {ska_routes_count} routes, {ska_trips_count} trips.")

    ped_graph = None
    if pedestrian_graph_path is not None and pedestrian_graph_path.exists():
        try:
            ped_graph = PtwgPedestrianGraph(pedestrian_graph_path)
            print(f"Loaded OSM pedestrian graph ({ped_graph.node_count} nodes) for footpath precomputation.")
        except Exception as exc:
            print(f"WARNING: Could not load pedestrian graph {pedestrian_graph_path}: {exc}")
    footpaths = generate_footpaths(
        stops_coords,
        existing_transfers,
        pedestrian_graph=ped_graph,
        stop_names_by_id=stop_names_by_id,
    )
    cur.executemany("INSERT OR IGNORE INTO transfers VALUES (?, ?, ?, ?, ?)", footpaths)

    create_room_indexes(conn)
    conn.commit()
    conn.execute("ANALYZE;")
    conn.execute("VACUUM;")
    conn.close()

    db_sha256 = sha256_file(db_path)
    db_size = db_path.stat().st_size

    with db_path.open("rb") as src, gzip.open(gz_path, "wb", compresslevel=9) as dst:
        shutil.copyfileobj(src, dst, length=64 * 1024)

    gz_size = gz_path.stat().st_size
    print(f"Pre-building {RAPTOR_PREBUILD_DAYS}-day binary RAPTOR graph bundle...")
    bundle_meta = build_raptor_bundle(db_path, output_dir, num_days=RAPTOR_PREBUILD_DAYS)
    print(
        f"RAPTOR bundle ready: {bundle_meta['raptor_bundle_filename']} "
        f"({bundle_meta['raptor_bundle_size_bytes'] / (1024 * 1024):.2f} MB, "
        f"{bundle_meta['raptor_bundle_unique_graphs']} unique graphs for {len(bundle_meta['raptor_bundle_dates'])} days)"
    )

    resolved_zip_sha256 = ztm_zip_sha256 or sha256_file(zip_path)
    resolved_feed_version = feed_version or extract_feed_version(zip_path)

    metadata = {
        "build_date": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "sha256": db_sha256,
        "ztm_zip_sha256": resolved_zip_sha256,
        "ztm_etag": ztm_etag,
        "ztm_last_modified": ztm_last_modified,
        "feed_version": resolved_feed_version,
        "db_filename": "poznan_schedule.db.gz",
        "size_bytes": db_size,
        "compressed_size_bytes": gz_size,
        "stops_count": len(stops_coords),
        "trips_count": len(valid_trip_ids) + rail_trips_count + ska_trips_count,
        "rail_stops_count": rail_stops_count,
        "rail_trips_count": rail_trips_count,
        "ska_stops_count": ska_stops_count,
        "ska_routes_count": ska_routes_count,
        "ska_trips_count": ska_trips_count,
        "room_version": ROOM_DB_VERSION,
        **bundle_meta,
    }
    (output_dir / "version.json").write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
    return metadata


def download_rail_gtfs_with_fallback(dest: Path) -> Path | None:
    for label, url in (
        ("Polish Trains (KW + Polregio)", POLISH_TRAINS_GTFS_URL),
        ("Koleje Wielkopolskie Direct", KW_FALLBACK_GTFS_URL),
    ):
        try:
            print(f"Downloading {label} GTFS from {url}...")
            download_gtfs_zip(url, dest)
            return dest
        except Exception as exc:
            print(f"WARNING: Failed to download {label} GTFS: {exc}")
    return None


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


def main() -> None:
    parser = argparse.ArgumentParser(description="Build prebuilt Room SQLite DB for ZTM Poznań + KW/Polregio Rail + SKA Swarzędz")
    parser.add_argument("--zip", type=Path, default=None, help="Optional local ZTM GTFS ZIP path")
    parser.add_argument("--rail-zip", type=Path, default=None, help="Optional local Rail GTFS ZIP path")
    parser.add_argument("--no-rail", action="store_true", help="Skip Koleje Wielkopolskie / Polregio rail merge")
    parser.add_argument("--ska-zip", type=Path, default=None, help="Optional local Swarzędz SKA GTFS ZIP path")
    parser.add_argument("--ska-url", type=str, default=None, help="Optional custom Swarzędz SKA GTFS ZIP URL")
    parser.add_argument("--no-ska", action="store_true", help="Skip Swarzędz SKA bus merge")
    parser.add_argument("--output-dir", type=Path, default=Path("dist"), help="Output directory")
    parser.add_argument(
        "--existing-version-json",
        type=Path,
        default=None,
        help="Path to existing version.json to compare ETag / Last-Modified / ztm_zip_sha256 and skip unchanged builds",
    )
    parser.add_argument(
        "--force-rebuild",
        action="store_true",
        help="Ignore ETag/Last-Modified/SHA-256 match and force full database & release rebuild",
    )
    parser.add_argument(
        "--summary-file",
        type=Path,
        default=None,
        help="Optional Markdown summary file path (defaults to $GITHUB_STEP_SUMMARY if set)",
    )
    parser.add_argument(
        "--pedestrian-graph",
        type=Path,
        default=None,
        help="Optional pedestrian_graph.bin(.gz) to precalculate real OSM sidewalk footpaths (<= 350 m)",
    )
    args = parser.parse_args()

    check_time_utc = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
    summary_env = os.environ.get("GITHUB_STEP_SUMMARY")
    summary_path = args.summary_file or (Path(summary_env) if summary_env else None)
    gh_output_env = os.environ.get("GITHUB_OUTPUT")
    gh_output_path = Path(gh_output_env) if gh_output_env else None

    existing_zip_sha256 = None
    existing_etag = None
    existing_last_modified = None
    existing_feed_version = "n/a"
    if args.existing_version_json is not None and args.existing_version_json.exists():
        try:
            existing_meta = json.loads(args.existing_version_json.read_text(encoding="utf-8"))
            existing_zip_sha256 = existing_meta.get("ztm_zip_sha256")
            existing_etag = existing_meta.get("ztm_etag")
            existing_last_modified = existing_meta.get("ztm_last_modified")
            existing_feed_version = existing_meta.get("feed_version") or "n/a"
        except Exception as exc:
            print(f"WARNING: Could not parse existing version.json: {exc}")

    with tempfile.TemporaryDirectory() as tmp:
        zip_path = args.zip
        ztm_etag: str | None = None
        ztm_last_modified: str | None = None

        if zip_path is None:
            if not args.force_rebuild and (existing_etag or existing_last_modified):
                head_etag, head_last_mod = fetch_remote_headers(ZTM_GTFS_URL)
                if (head_etag and existing_etag and head_etag == existing_etag) or (
                    head_last_mod and existing_last_modified and head_last_mod == existing_last_modified
                ):
                    print(
                        f"ZTM GTFS headers unchanged (ETag={head_etag}, Last-Modified={head_last_mod}). Skipping rebuild."
                    )
                    write_job_summary(
                        summary_path=summary_path,
                        check_time_utc=check_time_utc,
                        feed_version=existing_feed_version,
                        ztm_zip_sha256=existing_zip_sha256 or "n/a",
                        status_label="Без изменений (ETag / Last-Modified)",
                        force_rebuild=False,
                    )
                    write_github_output(
                        gh_output_path,
                        {
                            "updated": "false",
                            "feed_version": existing_feed_version,
                            "ztm_zip_sha256": existing_zip_sha256 or "",
                        },
                    )
                    return

            zip_path = Path(tmp) / "ztm_poznan_gtfs.zip"
            print(f"Downloading ZTM Poznań GTFS from {ZTM_GTFS_URL}...")
            not_modified, ztm_etag, ztm_last_modified = download_gtfs_zip_conditional(
                ZTM_GTFS_URL,
                zip_path,
                existing_etag=None if args.force_rebuild else existing_etag,
                existing_last_modified=None if args.force_rebuild else existing_last_modified,
            )
            if not_modified and not args.force_rebuild:
                print("ZTM server returned 304 Not Modified. Skipping rebuild.")
                write_job_summary(
                    summary_path=summary_path,
                    check_time_utc=check_time_utc,
                    feed_version=existing_feed_version,
                    ztm_zip_sha256=existing_zip_sha256 or "n/a",
                    status_label="Без изменений (304 Not Modified)",
                    force_rebuild=False,
                )
                write_github_output(
                    gh_output_path,
                    {
                        "updated": "false",
                        "feed_version": existing_feed_version,
                        "ztm_zip_sha256": existing_zip_sha256 or "",
                    },
                )
                return

        ztm_zip_sha256 = sha256_file(zip_path)
        feed_version = extract_feed_version(zip_path)

        if (
            not args.force_rebuild
            and existing_zip_sha256
            and existing_zip_sha256.lower() == ztm_zip_sha256.lower()
        ):
            print(f"ZTM GTFS unchanged (sha256={ztm_zip_sha256}, feed_version={feed_version}). Skipping rebuild.")
            write_job_summary(
                summary_path=summary_path,
                check_time_utc=check_time_utc,
                feed_version=feed_version,
                ztm_zip_sha256=ztm_zip_sha256,
                status_label="Без изменений",
                force_rebuild=False,
            )
            write_github_output(
                gh_output_path,
                {
                    "updated": "false",
                    "feed_version": feed_version,
                    "ztm_zip_sha256": ztm_zip_sha256,
                },
            )
            return

        rail_zip_path: Path | None = args.rail_zip
        if rail_zip_path is None and not args.no_rail:
            rail_zip_path = download_rail_gtfs_with_fallback(Path(tmp) / "rail_gtfs.zip")

        ska_zip_path: Path | None = args.ska_zip
        if ska_zip_path is None and not args.no_ska:
            custom_ska = args.ska_url or os.environ.get("SKA_GTFS_URL")
            ska_zip_path = download_ska_gtfs_with_fallback(Path(tmp) / "ska_gtfs.zip", custom_url=custom_ska)

        meta = build_database(
            zip_path=zip_path,
            output_dir=args.output_dir,
            rail_zip_path=rail_zip_path,
            ska_zip_path=ska_zip_path,
            ztm_zip_sha256=ztm_zip_sha256,
            ztm_etag=ztm_etag,
            ztm_last_modified=ztm_last_modified,
            feed_version=feed_version,
            pedestrian_graph_path=args.pedestrian_graph,
        )
        status_label = "Обновлено (принудительно)" if args.force_rebuild else "Обновлено"
        write_job_summary(
            summary_path=summary_path,
            check_time_utc=check_time_utc,
            feed_version=feed_version,
            ztm_zip_sha256=ztm_zip_sha256,
            status_label=status_label,
            force_rebuild=args.force_rebuild,
            metadata=meta,
        )
        write_github_output(
            gh_output_path,
            {
                "updated": "true",
                "feed_version": feed_version,
                "ztm_zip_sha256": ztm_zip_sha256,
            },
        )
        print("Build complete:", json.dumps(meta, indent=2))


if __name__ == "__main__":
    main()
