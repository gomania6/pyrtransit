"""Общие stdlib-утилиты для скриптов сборки офлайн-артефактов PyrTransit."""

from __future__ import annotations

import datetime as dt
import gzip
import hashlib
import math
from pathlib import Path

try:
    from zoneinfo import ZoneInfo
except ImportError:  # pragma: no cover
    ZoneInfo = None  # type: ignore[assignment]

EARTH_RADIUS_METERS = 6_371_000.0
DEFAULT_CHUNK_SIZE = 128 * 1024


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Расстояние по дуге большого круга (в метрах) между двумя WGS-84 точками."""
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


def sha256_file(path: Path, chunk_size: int = DEFAULT_CHUNK_SIZE) -> str:
    """Вычисляет hex-строку SHA-256 файла потоково."""
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        while chunk := stream.read(chunk_size):
            digest.update(chunk)
    return digest.hexdigest()


def gzip_file(
    src_path: Path,
    dst_path: Path,
    *,
    compresslevel: int = 9,
    deterministic: bool = True,
    chunk_size: int = 256 * 1024,
) -> int:
    """Сжимает [src_path] в [dst_path] (по умолчанию детерминированно: mtime=0, пустое имя)."""
    with src_path.open("rb") as src, dst_path.open("wb") as raw_dst:
        if deterministic:
            with gzip.GzipFile(
                filename="",
                mode="wb",
                fileobj=raw_dst,
                compresslevel=compresslevel,
                mtime=0,
            ) as gz_dst:
                while chunk := src.read(chunk_size):
                    gz_dst.write(chunk)
        else:
            with gzip.GzipFile(
                mode="wb",
                fileobj=raw_dst,
                compresslevel=compresslevel,
            ) as gz_dst:
                while chunk := src.read(chunk_size):
                    gz_dst.write(chunk)
    return dst_path.stat().st_size


def get_warsaw_today() -> dt.date:
    """Текущая календарная дата в часовом поясе Europe/Warsaw (с резервом UTC+1)."""
    if ZoneInfo is not None:
        try:
            return dt.datetime.now(ZoneInfo("Europe/Warsaw")).date()
        except Exception:
            pass
    return (dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=1)).date()
