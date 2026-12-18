#!/usr/bin/env python3
"""
PyrTransit Offline OSM Data Builder (Poznań & Agglomeration)
============================================================

Извлекает из OSM PBF (Wielkopolskie, Geofabrik) в границах Познани и агломерации
(Коморники, Любонь, Сважендз, Сухы Ляс, Тарново-Подгурне, Допево, Мосина, Червонак,
Пущиково, Рокетница, Курник и др.):

1. `pedestrian_graph.bin` (+ `.gz`) — компактный бинарный граф пешеходных дорожек,
   тротуаров, переходов и улиц (`PTWG` v1) с CSR-списком смежности и пространственным
   индексом ячеек для сверхбыстрого офлайн A* на Android (< 5 мс).
2. `poznan_addresses.db` (+ `.gz`) — SQLite-база всех адресов (`addr:street` +
   `addr:housenumber`, `addr:place`, `addr:city`), названий улиц и ключевых POI
   (вокзалы, ТЦ, университеты, больницы) с полнотекстовым индексом **SQLite FTS5**
   (с нормализацией польских диакритиков `ą ć ę ł ń ó ś ź ż → a c e l n o s z z`)
   и пространственным B-tree индексом `(lat, lon)` для офлайн обратного геокодинга.

Запуск в CI (GitHub Actions):
    python3 scripts/build_osm_offline_data.py --out-dir dist_osm

Локальный самотест форматов (без скачивания PBF):
    python3 scripts/build_osm_offline_data.py --self-test
"""

from __future__ import annotations

import argparse
import gzip
import math
import os
import shutil
import sqlite3
import struct
import sys
import tempfile
import urllib.request
from collections import defaultdict
from pathlib import Path
from typing import Dict, Iterable, List, Optional, Sequence, Tuple

# Границы Познани и всей агломерации ZTM (Зоны A–D):
# совпадают с bbox карты poznan.pmtiles в build-poznan-map.yml
BBOX_MIN_LON = 16.65
BBOX_MIN_LAT = 52.28
BBOX_MAX_LON = 17.15
BBOX_MAX_LAT = 52.53

GEOFABRIK_WIELKOPOLSKIE_PBF = (
    "https://download.geofabrik.de/europe/poland/wielkopolskie-latest.osm.pbf"
)

# Бинарный формат пешеходного графа (совместим с PedestrianGraph.kt)
PTWG_MAGIC = b"PTWG"
PTWG_VERSION = 1
GRID_CELL_SIZE_E6 = 2000  # 0.002° (~150–220 м ячейка)
GRAPH_SIMPLIFY_TOLERANCE_METERS = 3.5

# Разрешённые для пешеходов типы highway
WALKABLE_HIGHWAYS = {
    "footway",
    "pedestrian",
    "path",
    "steps",
    "living_street",
    "residential",
    "service",
    "unclassified",
    "tertiary",
    "tertiary_link",
    "secondary",
    "secondary_link",
    "primary",
    "primary_link",
    "track",
    "cycleway",
    "crossing",
    "corridor",
    "road",
}

BLOCKED_ACCESS_VALUES = {"no", "private"}
ALLOWED_FOOT_VALUES = {"yes", "designated", "permissive", "official", "use_sidepath"}
SIDEWALK_PRESENT_VALUES = {"yes", "both", "left", "right", "separate"}

# Ключевые типы POI для офлайн-поиска
POI_AMENITIES = {
    "bus_station",
    "university",
    "college",
    "hospital",
    "clinic",
    "townhall",
    "library",
    "cinema",
    "theatre",
    "marketplace",
}
POI_SHOPS = {"mall", "department_store", "supermarket"}
POI_RAILWAYS = {"station", "halt"}
POI_TOURISM = {"attraction", "museum", "zoo", "theme_park"}
POI_LEISURE = {"park", "stadium", "sports_centre"}

POLISH_FOLD_TABLE = str.maketrans(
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
        "ä": "a", "Ä": "a",
        "ö": "o", "Ö": "o",
        "ü": "u", "Ü": "u",
        "ß": "ss",
    }
)

# Известные центры гмин/городов агломерации (для fallback, если в OSM не указан addr:city)
MUNICIPALITY_CENTERS: List[Tuple[str, float, float, float]] = [
    ("Poznań", 52.4064, 16.9252, 8500.0),
    ("Komorniki", 52.3375, 16.8135, 3800.0),
    ("Luboń", 52.3455, 16.8780, 3500.0),
    ("Swarzędz", 52.4112, 17.0785, 4200.0),
    ("Suchy Las", 52.4780, 16.8685, 3600.0),
    ("Tarnowo Podgórne", 52.4635, 16.6680, 4200.0),
    ("Plewiska", 52.3610, 16.8110, 2200.0),
    ("Skórzewo", 52.3935, 16.7920, 2200.0),
    ("Przeźmierowo", 52.4290, 16.7870, 2000.0),
    ("Koziegłowy", 52.4560, 16.9850, 2300.0),
    ("Czerwonak", 52.4675, 16.9830, 2600.0),
    ("Puszczykowo", 52.2835, 16.8570, 3200.0),
    ("Mosina", 52.2460, 16.8460, 3500.0),
    ("Dopiewo", 52.3580, 16.6780, 3200.0),
    ("Rokietnica", 52.5125, 16.7485, 3200.0),
    ("Kórnik", 52.2455, 17.0985, 3500.0),
    ("Zalasewo", 52.3855, 17.0780, 2200.0),
    ("Tulce", 52.3420, 17.0730, 2200.0),
    ("Wiry", 52.3135, 16.8485, 2200.0),
]


def fold_polish(text: str) -> str:
    """Нормализует польские и немецкие диакритики и приводит строку к нижнему регистру."""
    cleaned = text.strip().translate(POLISH_FOLD_TABLE).lower()
    out_chars: List[str] = []
    prev_space = True
    for ch in cleaned:
        if ch.isalnum():
            out_chars.append(ch)
            prev_space = False
        elif not prev_space:
            out_chars.append(" ")
            prev_space = True
    return "".join(out_chars).strip()


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6_371_000.0
    d_lat = math.radians(lat2 - lat1)
    d_lon = math.radians(lon2 - lon1)
    a = (
        math.sin(d_lat / 2.0) ** 2
        + math.cos(math.radians(lat1))
        * math.cos(math.radians(lat2))
        * math.sin(d_lon / 2.0) ** 2
    )
    a = min(1.0, max(0.0, a))
    return 2.0 * r * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))


def in_bbox(lat: float, lon: float) -> bool:
    return (BBOX_MIN_LAT <= lat <= BBOX_MAX_LAT) and (BBOX_MIN_LON <= lon <= BBOX_MAX_LON)


def infer_city(lat: float, lon: float) -> str:
    best_city = "Poznań"
    best_score = float("inf")
    for name, c_lat, c_lon, radius in MUNICIPALITY_CENTERS:
        d = haversine_meters(lat, lon, c_lat, c_lon)
        ratio = d / radius
        if ratio < best_score:
            best_score = ratio
            best_city = name
    return best_city


def point_to_segment_distance_meters(
    p: Tuple[float, float], a: Tuple[float, float], b: Tuple[float, float]
) -> float:
    ref_lat_rad = math.radians((a[0] + b[0]) * 0.5)
    m_lat = 111_132.92
    m_lon = 111_412.84 * math.cos(ref_lat_rad)
    bx = (b[1] - a[1]) * m_lon
    by = (b[0] - a[0]) * m_lat
    px = (p[1] - a[1]) * m_lon
    py = (p[0] - a[0]) * m_lat
    seg_sq = bx * bx + by * by
    if seg_sq <= 1e-9:
        return math.hypot(px, py)
    t = max(0.0, min(1.0, (px * bx + py * by) / seg_sq))
    return math.hypot(px - t * bx, py - t * by)


def simplify_chain(
    chain: List[int],
    coords: Dict[int, Tuple[float, float]],
    tolerance_m: float,
) -> List[int]:
    """Упрощение Дугласа–Пекера цепочки узлов степени 2 для экономии размера графа."""
    if len(chain) <= 2:
        return chain
    keep = [False] * len(chain)
    keep[0] = True
    keep[-1] = True
    stack = [(0, len(chain) - 1)]
    while stack:
        start, end = stack.pop()
        if end - start <= 1:
            continue
        a = coords[chain[start]]
        b = coords[chain[end]]
        max_d = -1.0
        max_idx = -1
        for i in range(start + 1, end):
            d = point_to_segment_distance_meters(coords[chain[i]], a, b)
            if d > max_d:
                max_d = d
                max_idx = i
        if max_d > tolerance_m and max_idx != -1:
            keep[max_idx] = True
            stack.append((start, max_idx))
            stack.append((max_idx, end))
    return [nid for idx, nid in enumerate(chain) if keep[idx]]


def is_walkable_way(tags: Dict[str, str]) -> bool:
    hw = tags.get("highway", "")
    if hw not in WALKABLE_HIGHWAYS:
        return False
    foot = tags.get("foot", "")
    if foot in ("no", "private", "prohibited"):
        return False
    if hw in ("primary", "primary_link", "secondary", "secondary_link") and tags.get("sidewalk") == "no":
        if foot not in ALLOWED_FOOT_VALUES:
            return False
    access = tags.get("access", "")
    if access in BLOCKED_ACCESS_VALUES and foot not in ALLOWED_FOOT_VALUES:
        return False
    if hw == "cycleway" and foot == "no":
        return False
    if hw == "service" and tags.get("service") in ("driveway", "emergency_access") and foot not in ALLOWED_FOOT_VALUES:
        return False
    return True


def write_pedestrian_graph_binary(
    out_bin_path: Path,
    nodes: List[Tuple[float, float]],
    undirected_edges: Iterable[Tuple[int, int, int]],
) -> Tuple[int, int]:
    """
    Записывает бинарный граф `pedestrian_graph.bin` (формат PTWG v1):
      Header:
        magic[4] = "PTWG"
        version (u32) = 1
        nodeCount (u32)
        directedEdgeCount (u32)
        minLatE6 (i32)
        minLonE6 (i32)
        cellSizeE6 (i32)
        gridRows (u32)
        gridCols (u32)
      Body:
        latE6[nodeCount] (i32)
        lonE6[nodeCount] (i32)
        adjOffsets[nodeCount + 1] (u32)
        edgeTo[directedEdgeCount] (u32)
        edgeDistMeters[directedEdgeCount] (u16)
        cellOffsets[gridRows * gridCols + 1] (u32)
        cellNodeIds[nodeCount] (u32)
    """
    node_count = len(nodes)
    if node_count == 0:
        raise ValueError("Pedestrian graph has 0 nodes")

    # Дедупликация рёбер (оставляем минимальную дистанцию между парой узлов)
    adj: List[Dict[int, int]] = [dict() for _ in range(node_count)]
    for u, v, dist_m in undirected_edges:
        if u == v or u < 0 or v < 0 or u >= node_count or v >= node_count:
            continue
        clamped = max(1, min(65535, int(round(dist_m))))
        prev_uv = adj[u].get(v)
        if prev_uv is None or clamped < prev_uv:
            adj[u][v] = clamped
            adj[v][u] = clamped

    lat_e6 = [int(round(lat * 1_000_000)) for lat, _ in nodes]
    lon_e6 = [int(round(lon * 1_000_000)) for _, lon in nodes]

    min_lat_e6 = min(lat_e6)
    max_lat_e6 = max(lat_e6)
    min_lon_e6 = min(lon_e6)
    max_lon_e6 = max(lon_e6)

    cell_size = GRID_CELL_SIZE_E6
    grid_rows = max(1, (max_lat_e6 - min_lat_e6) // cell_size + 1)
    grid_cols = max(1, (max_lon_e6 - min_lon_e6) // cell_size + 1)
    total_cells = grid_rows * grid_cols

    # CSR adjacency
    adj_offsets = [0] * (node_count + 1)
    edge_to: List[int] = []
    edge_dist: List[int] = []
    for u in range(node_count):
        neighbors = adj[u]
        for v, d in neighbors.items():
            edge_to.append(v)
            edge_dist.append(d)
        adj_offsets[u + 1] = len(edge_to)

    directed_edge_count = len(edge_to)

    # Пространственный индекс ячеек (O(1) поиск ближайших узлов при A*)
    cell_buckets: List[List[int]] = [[] for _ in range(total_cells)]
    for idx in range(node_count):
        r = min(grid_rows - 1, max(0, (lat_e6[idx] - min_lat_e6) // cell_size))
        c = min(grid_cols - 1, max(0, (lon_e6[idx] - min_lon_e6) // cell_size))
        cell_buckets[r * grid_cols + c].append(idx)

    cell_offsets = [0] * (total_cells + 1)
    cell_node_ids: List[int] = []
    for cell_idx, bucket in enumerate(cell_buckets):
        cell_node_ids.extend(bucket)
        cell_offsets[cell_idx + 1] = len(cell_node_ids)

    out_bin_path.parent.mkdir(parents=True, exist_ok=True)
    with open(out_bin_path, "wb") as f:
        f.write(PTWG_MAGIC)
        f.write(
            struct.pack(
                "<IIIIiiiII",
                PTWG_VERSION,
                node_count,
                directed_edge_count,
                0,  # reserved flags
                min_lat_e6,
                min_lon_e6,
                cell_size,
                grid_rows,
                grid_cols,
            )
        )
        f.write(struct.pack(f"<{node_count}i", *lat_e6))
        f.write(struct.pack(f"<{node_count}i", *lon_e6))
        f.write(struct.pack(f"<{node_count + 1}I", *adj_offsets))
        f.write(struct.pack(f"<{directed_edge_count}I", *edge_to))
        f.write(struct.pack(f"<{directed_edge_count}H", *edge_dist))
        f.write(struct.pack(f"<{total_cells + 1}I", *cell_offsets))
        f.write(struct.pack(f"<{node_count}I", *cell_node_ids))

    return node_count, directed_edge_count


def write_addresses_sqlite(
    out_db_path: Path,
    rows: Sequence[Tuple[str, str, str, str, str, str, str, float, float, int]],
) -> int:
    """
    Создаёт компактную SQLite-базу адресов, улиц и POI с индексом FTS5 и
    пространственным индексом (lat, lon) для мгновенного обратного геокодинга.

    Формат строки `rows`:
      (street, housenumber, place, city, poi_name, display_name, search_folded, lat, lon, kind)
      kind: 0 = адрес дома, 1 = POI, 2 = улица
    """
    out_db_path.parent.mkdir(parents=True, exist_ok=True)
    if out_db_path.exists():
        out_db_path.unlink()

    conn = sqlite3.connect(str(out_db_path))
    try:
        conn.execute("PRAGMA page_size = 4096")
        conn.execute("PRAGMA journal_mode = OFF")
        conn.execute("PRAGMA synchronous = OFF")
        conn.execute("PRAGMA temp_store = MEMORY")

        conn.executescript(
            """
            CREATE TABLE addresses (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                street TEXT NOT NULL DEFAULT '',
                housenumber TEXT NOT NULL DEFAULT '',
                place TEXT NOT NULL DEFAULT '',
                city TEXT NOT NULL DEFAULT '',
                poi_name TEXT NOT NULL DEFAULT '',
                display_name TEXT NOT NULL,
                search_folded TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                kind INTEGER NOT NULL DEFAULT 0
            );

            CREATE VIRTUAL TABLE addresses_fts USING fts5(
                search_folded,
                content='addresses',
                content_rowid='id',
                tokenize='unicode61 remove_diacritics 2'
            );
            """
        )

        # Дедупликация по (display_name.lower(), city.lower(), kind);
        # для пространственных опорных точек длинных улиц (kind=2) учитываем сетку ~200 м, чтобы не схлопывать их
        seen = set()
        deduped = []
        for row in rows:
            clean_display = row[5].strip()
            if row[9] == 2:
                key = (clean_display.lower(), row[3].lower(), row[9], int(round(row[7] * 500)), int(round(row[8] * 500)))
            else:
                key = (clean_display.lower(), row[3].lower(), row[9])
            if key in seen:
                continue
            seen.add(key)
            deduped.append((row[0], row[1], row[2], row[3], row[4], clean_display, row[6], row[7], row[8], row[9]))

        conn.executemany(
            """
            INSERT INTO addresses (
                street, housenumber, place, city, poi_name,
                display_name, search_folded, lat, lon, kind
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            deduped,
        )

        conn.execute(
            "INSERT INTO addresses_fts(rowid, search_folded) SELECT id, search_folded FROM addresses"
        )
        conn.execute("INSERT INTO addresses_fts(addresses_fts) VALUES('optimize')")

        # Пространственный индекс для быстрого bounding-box поиска (обратный геокодинг < 3 мс)
        conn.execute("CREATE INDEX idx_addresses_lat_lon ON addresses(lat, lon)")
        conn.execute("CREATE INDEX idx_addresses_kind_lat_lon ON addresses(kind, lat, lon)")
        # Индекс-резерв для старых Android ROM без скомпилированного модуля FTS5
        conn.execute("CREATE INDEX idx_addresses_folded ON addresses(search_folded)")

        conn.commit()
        conn.execute("VACUUM")
        return len(deduped)
    finally:
        conn.close()


def gzip_file(src: Path, dst: Path) -> int:
    with src.open("rb") as f_in, dst.open("wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, compresslevel=9, mtime=0) as f_out:
            shutil.copyfileobj(f_in, f_out, length=256 * 1024)
    return dst.stat().st_size


def extract_from_pbf(pbf_path: Path, out_dir: Path) -> None:
    try:
        import osmium  # type: ignore
    except ImportError as exc:
        raise RuntimeError(
            "Требуется библиотека pyosmium (`pip install osmium`)."
        ) from exc

    print(f"[1/4] Чтение пешеходного графа и адресов из {pbf_path} ...")

    raw_ways: List[List[int]] = []
    node_coords: Dict[int, Tuple[float, float]] = {}
    node_degree: Dict[int, int] = defaultdict(int)
    address_rows: List[Tuple[str, str, str, str, str, str, str, float, float, int]] = []
    street_samples: Dict[Tuple[str, str], List[Tuple[float, float]]] = defaultdict(list)

    def add_address_record(
        tags: Dict[str, str],
        lat: float,
        lon: float,
    ) -> None:
        if not in_bbox(lat, lon):
            return

        street = tags.get("addr:street", "").strip()
        housenumber = tags.get("addr:housenumber", "").strip()
        place = tags.get("addr:place", "").strip()
        city = (
            tags.get("addr:city", "").strip()
            or tags.get("addr:town", "").strip()
            or tags.get("addr:village", "").strip()
            or infer_city(lat, lon)
        )
        name = tags.get("name", "").strip()

        # 1) Полный адрес дома (улица + номер или населённый пункт/пригород + номер)
        if housenumber and (street or place):
            base_street = street or place
            display_name = f"{base_street} {housenumber}"
            folded = fold_polish(f"{base_street} {housenumber} {city} {name}")
            address_rows.append(
                (
                    street,
                    housenumber,
                    place,
                    city,
                    "",
                    display_name,
                    folded,
                    round(lat, 6),
                    round(lon, 6),
                    0,  # kind = house address
                )
            )

        # 2) Ключевые POI (вокзалы, ТЦ, университеты, больницы, достопримечательности)
        is_poi = (
            tags.get("amenity") in POI_AMENITIES
            or tags.get("shop") in POI_SHOPS
            or tags.get("railway") in POI_RAILWAYS
            or tags.get("tourism") in POI_TOURISM
            or (tags.get("leisure") in POI_LEISURE and bool(name))
        )
        if is_poi and name:
            addr_part = f"{street} {housenumber}".strip() if street else ""
            display_name = f"{name} ({addr_part})" if addr_part else name
            folded = fold_polish(f"{name} {street} {housenumber} {city}")
            address_rows.append(
                (
                    street,
                    housenumber,
                    place,
                    city,
                    name,
                    display_name,
                    folded,
                    round(lat, 6),
                    round(lon, 6),
                    1,  # kind = POI
                )
            )

    class OsmExtractor(osmium.SimpleHandler):
        def node(self, n) -> None:  # type: ignore
            if not n.location.valid():
                return
            lat = n.location.lat
            lon = n.location.lon
            if not in_bbox(lat, lon):
                return
            if len(n.tags) == 0:
                return
            tags = {t.k: t.v for t in n.tags}
            add_address_record(tags, lat, lon)

        def way(self, w) -> None:  # type: ignore
            if len(w.nodes) < 2 or len(w.tags) == 0:
                return
            tags = {t.k: t.v for t in w.tags}

            # 1. Пешеходные пути
            if is_walkable_way(tags):
                valid_pts: List[Tuple[int, float, float]] = []
                any_in_bbox = False
                for nd in w.nodes:
                    if not nd.location.valid():
                        continue
                    lat = nd.location.lat
                    lon = nd.location.lon
                    if in_bbox(lat, lon):
                        any_in_bbox = True
                    valid_pts.append((nd.ref, lat, lon))

                if any_in_bbox and len(valid_pts) >= 2:
                    seq: List[int] = []
                    for ref, lat, lon in valid_pts:
                        if not in_bbox(lat, lon):
                            continue
                        if seq and seq[-1] == ref:
                            continue
                        seq.append(ref)
                        node_coords[ref] = (lat, lon)
                    if len(seq) >= 2:
                        raw_ways.append(seq)
                        for idx, ref in enumerate(seq):
                            deg_inc = 1 if (idx == 0 or idx == len(seq) - 1) else 2
                            node_degree[ref] += deg_inc

                    # Сэмплируем названия улиц для поиска по улицам и обратного геокодинга
                    st_name = tags.get("name", "").strip()
                    if st_name and seq:
                        mid_ref = seq[len(seq) // 2]
                        mid_lat, mid_lon = node_coords[mid_ref]
                        st_city = infer_city(mid_lat, mid_lon)
                        bucket = street_samples[(st_name, st_city)]
                        if len(bucket) < 12:
                            bucket.append((mid_lat, mid_lon))

            # 2. Здания с адресами и полигоны POI (берём центроид вершин)
            has_addr_or_poi = (
                "addr:housenumber" in tags
                or tags.get("amenity") in POI_AMENITIES
                or tags.get("shop") in POI_SHOPS
                or tags.get("railway") in POI_RAILWAYS
                or tags.get("tourism") in POI_TOURISM
                or tags.get("leisure") in POI_LEISURE
            )
            if has_addr_or_poi:
                lat_sum = 0.0
                lon_sum = 0.0
                cnt = 0
                for nd in w.nodes:
                    if nd.location.valid():
                        lat_sum += nd.location.lat
                        lon_sum += nd.location.lon
                        cnt += 1
                if cnt > 0:
                    add_address_record(tags, lat_sum / cnt, lon_sum / cnt)

    handler = OsmExtractor()
    handler.apply_file(str(pbf_path), locations=True, idx="flex_mem")

    # Добавляем сэмплы названий улиц (kind = 2) для обратного геокодинга вне жилой застройки
    for (st_name, st_city), pts in street_samples.items():
        avg_lat = sum(p[0] for p in pts) / len(pts)
        avg_lon = sum(p[1] for p in pts) / len(pts)
        folded = fold_polish(f"{st_name} {st_city}")
        address_rows.append(
            (
                st_name,
                "",
                "",
                st_city,
                "",
                st_name,
                folded,
                round(avg_lat, 6),
                round(avg_lon, 6),
                2,  # kind = street
            )
        )
        # Для длинных улиц добавляем опорные точки вдоль улицы для точного reverse-geocoding
        for sample_lat, sample_lon in pts:
            if haversine_meters(avg_lat, avg_lon, sample_lat, sample_lon) > 220.0:
                address_rows.append(
                    (
                        st_name,
                        "",
                        "",
                        st_city,
                        "",
                        f"{st_name} ",  # пробел обходит dedup для пространственных опорных точек
                        folded,
                        round(sample_lat, 6),
                        round(sample_lon, 6),
                        2,
                    )
                )

    print(
        f"[2/4] Упрощение графа ({len(raw_ways)} путей, {len(node_coords)} узлов) ..."
    )

    # Разрезаем пути по перекрёсткам (degree != 2) и упрощаем прямые участки
    osm_to_dense: Dict[int, int] = {}
    dense_nodes: List[Tuple[float, float]] = []
    undirected_edges: List[Tuple[int, int, int]] = []

    def get_dense_id(osm_ref: int) -> int:
        did = osm_to_dense.get(osm_ref)
        if did is None:
            did = len(dense_nodes)
            osm_to_dense[osm_ref] = did
            dense_nodes.append(node_coords[osm_ref])
        return did

    for way_seq in raw_ways:
        segment: List[int] = [way_seq[0]]
        for i in range(1, len(way_seq)):
            ref = way_seq[i]
            segment.append(ref)
            is_end = (i == len(way_seq) - 1) or (node_degree[ref] != 2)
            if is_end:
                simplified = simplify_chain(segment, node_coords, GRAPH_SIMPLIFY_TOLERANCE_METERS)
                for j in range(len(simplified) - 1):
                    u_ref = simplified[j]
                    v_ref = simplified[j + 1]
                    u_id = get_dense_id(u_ref)
                    v_id = get_dense_id(v_ref)
                    lat1, lon1 = node_coords[u_ref]
                    lat2, lon2 = node_coords[v_ref]
                    dist_m = max(1, int(round(haversine_meters(lat1, lon1, lat2, lon2))))
                    undirected_edges.append((u_id, v_id, dist_m))
                segment = [ref]

    print("[3/4] Запись pedestrian_graph.bin.gz ...")
    graph_bin = out_dir / "pedestrian_graph.bin"
    graph_gz = out_dir / "pedestrian_graph.bin.gz"
    n_cnt, e_cnt = write_pedestrian_graph_binary(graph_bin, dense_nodes, undirected_edges)
    g_gz_size = gzip_file(graph_bin, graph_gz)
    print(
        f"      Граф готов: {n_cnt} узлов, {e_cnt} направленных рёбер, "
        f"{graph_bin.stat().st_size / 1e6:.2f} МБ raw / {g_gz_size / 1e6:.2f} МБ gz"
    )

    print("[4/4] Запись poznan_addresses.db.gz (SQLite FTS5) ...")
    # Убираем временный хвостовой пробел после дедупликации опорных точек улиц
    cleaned_rows = [
        (r[0], r[1], r[2], r[3], r[4], r[5].strip(), r[6], r[7], r[8], r[9])
        for r in address_rows
    ]
    addr_db = out_dir / "poznan_addresses.db"
    addr_gz = out_dir / "poznan_addresses.db.gz"
    a_cnt = write_addresses_sqlite(addr_db, cleaned_rows)
    a_gz_size = gzip_file(addr_db, addr_gz)
    print(
        f"      Адреса готовы: {a_cnt} записей, "
        f"{addr_db.stat().st_size / 1e6:.2f} МБ raw / {a_gz_size / 1e6:.2f} МБ gz"
    )


def run_self_test() -> None:
    """Локальный самотест бинарного формата PTWG v1 и SQLite FTS5 без скачивания PBF."""
    with tempfile.TemporaryDirectory() as tmp:
        out_dir = Path(tmp)
        nodes = [
            (52.3370, 16.8120),  # 0: Komorniki/Fabianowska
            (52.3375, 16.8140),  # 1: перекрёсток
            (52.3385, 16.8145),  # 2: Komorniki/Centrum
            (52.3392, 16.8160),  # 3: Komorniki/Zakładowa Wirenka
        ]
        edges = [
            (0, 1, int(round(haversine_meters(*nodes[0], *nodes[1])))),
            (1, 2, int(round(haversine_meters(*nodes[1], *nodes[2])))),
            (2, 3, int(round(haversine_meters(*nodes[2], *nodes[3])))),
        ]
        bin_path = out_dir / "pedestrian_graph.bin"
        n_cnt, e_cnt = write_pedestrian_graph_binary(bin_path, nodes, edges)
        assert n_cnt == 4 and e_cnt == 6, f"Unexpected counts: {n_cnt}, {e_cnt}"
        raw = bin_path.read_bytes()
        assert raw[:4] == PTWG_MAGIC
        first, second = out_dir / "first.gz", out_dir / "second.gz"
        gzip_file(bin_path, first)
        gzip_file(bin_path, second)
        packed = first.read_bytes()
        assert packed[4:8] == bytes(4) and packed == second.read_bytes()
        assert gzip.decompress(packed) == raw

        rows = [
            (
                "Fabianowska",
                "144",
                "",
                "Komorniki",
                "",
                "Fabianowska 144",
                fold_polish("Fabianowska 144 Komorniki"),
                52.3370,
                16.8120,
                0,
            ),
            (
                "Głogowska",
                "120",
                "",
                "Poznań",
                "",
                "Głogowska 120",
                fold_polish("Głogowska 120 Poznań"),
                52.3935,
                16.8950,
                0,
            ),
            (
                "Poznańska",
                "",
                "",
                "Komorniki",
                "",
                "Poznańska",
                fold_polish("Poznańska Komorniki"),
                52.3380,
                16.8140,
                2,
            ),
        ]
        db_path = out_dir / "poznan_addresses.db"
        cnt = write_addresses_sqlite(db_path, rows)
        assert cnt == 3

        conn = sqlite3.connect(str(db_path))
        cur = conn.execute(
            """
            SELECT a.display_name, a.city
            FROM addresses_fts f
            JOIN addresses a ON a.id = f.rowid
            WHERE addresses_fts MATCH ?
            """,
            ('"glogowska"* "120"*',),
        )
        found = cur.fetchall()
        conn.close()
        assert found == [("Głogowska 120", "Poznań")], f"FTS5 query failed: {found}"
        print("SELF-TEST PASSED: PTWG v1 binary graph + SQLite FTS5 diacritic search verified.")


def download_pbf(url: str, dst: Path) -> None:
    print(f"Скачивание OSM PBF: {url} -> {dst}")
    req = urllib.request.Request(url, headers={"User-Agent": "PyrTransit-OSM-Builder/1.0"})
    with urllib.request.urlopen(req, timeout=180) as resp, open(dst, "wb") as out:
        shutil.copyfileobj(resp, out, length=512 * 1024)
    print(f"Скачано: {dst.stat().st_size / 1e6:.1f} МБ")


def main() -> int:
    parser = argparse.ArgumentParser(description="PyrTransit OSM Pedestrian Graph & FTS5 Address Builder")
    parser.add_argument("--pbf", type=Path, default=None, help="Путь к локальному .osm.pbf (если не задан — скачается с Geofabrik)")
    parser.add_argument("--pbf-url", type=str, default=GEOFABRIK_WIELKOPOLSKIE_PBF, help="URL архива OSM PBF")
    parser.add_argument("--out-dir", type=Path, default=Path("dist_osm"), help="Каталог для выходных файлов")
    parser.add_argument("--self-test", action="store_true", help="Выполнить локальный самотест форматов и выйти")
    args = parser.parse_args()

    if args.self_test:
        run_self_test()
        return 0

    args.out_dir.mkdir(parents=True, exist_ok=True)
    pbf_path = args.pbf
    tmp_pbf: Optional[Path] = None
    try:
        if pbf_path is None:
            tmp_pbf = args.out_dir / "wielkopolskie-latest.osm.pbf"
            download_pbf(args.pbf_url, tmp_pbf)
            pbf_path = tmp_pbf

        extract_from_pbf(pbf_path, args.out_dir)
    finally:
        if tmp_pbf is not None and tmp_pbf.exists():
            tmp_pbf.unlink()

    return 0


if __name__ == "__main__":
    sys.exit(main())
