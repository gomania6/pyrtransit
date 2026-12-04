import {
  readScheduleSlot,
  writeScheduleSlot,
  type SlotName,
  type StoredScheduleSlot,
  type WebSearchIndex,
} from './IndexedDbStore';
import { PyrtBinaryReader, getWarsawTodayEpochDay } from './PyrtBinaryReader';
import { DualSlotSchedule, type ScheduleSlotData } from '../engine/RaptorWebEngine';

const RELEASE_BASE = 'https://github.com/gomania6/pyrtransit/releases/download';
const NETWORK_TIMEOUT_MS = 4000;

interface ReleaseVersionJson {
  base_epoch_day?: number;
  feed_version?: string;
  raptor_bin_filename?: string;
  raptor_bin_sha256?: string;
  web_search_index_filename?: string;
  web_search_index_gz_filename?: string;
  web_search_index_sha256?: string;
}

export interface SearchEntry {
  kind: 'stop' | 'street';
  idx: number;
  name: string;
  folded: string;
  code: string;
  routes: string;
  lat: number;
  lon: number;
}

export interface LoadedScheduleState {
  activeSlot: SlotName;
  feedVersion: string;
  baseEpochDay: number;
  reader: PyrtBinaryReader;
  searchIndex: WebSearchIndex;
  searchEntries: SearchEntry[];
  dualSlot: DualSlotSchedule;
}

export function foldPolish(text: string): string {
  return text
    .toLowerCase()
    .replace(/ł/g, 'l')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .trim();
}

export function buildSearchEntries(index: WebSearchIndex): SearchEntry[] {
  const entries: SearchEntry[] = new Array(index.stops.length + index.streets.length);
  let pos = 0;
  for (let i = 0; i < index.stops.length; i++) {
    const [, name, code, lat, lon, routes] = index.stops[i];
    entries[pos++] = {
      kind: 'stop',
      idx: i,
      name,
      folded: foldPolish(name),
      code,
      routes,
      lat,
      lon,
    };
  }
  for (let i = 0; i < index.streets.length; i++) {
    const [name, lat, lon] = index.streets[i];
    entries[pos++] = {
      kind: 'street',
      idx: i,
      name,
      folded: foldPolish(name),
      code: '',
      routes: '',
      lat,
      lon,
    };
  }
  return entries;
}

async function fetchWithTimeout(url: string, timeoutMs: number = NETWORK_TIMEOUT_MS): Promise<Response> {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(url, { signal: ctrl.signal, cache: 'no-cache' });
    if (!res.ok) throw new Error(`HTTP ${res.status} for ${url}`);
    return res;
  } finally {
    clearTimeout(timer);
  }
}

async function gunzipArrayBuffer(gzBuffer: ArrayBuffer): Promise<ArrayBuffer> {
  if (typeof DecompressionStream === 'undefined') {
    throw new Error('DecompressionStream is not supported in this browser');
  }
  const ds = new DecompressionStream('gzip');
  const stream = new Blob([gzBuffer]).stream().pipeThrough(ds);
  return new Response(stream).arrayBuffer();
}

async function fetchReleaseArtifacts(tag: 'schedule-latest' | 'schedule-prev', meta: ReleaseVersionJson): Promise<{
  raptorBin: ArrayBuffer;
  searchIndex: WebSearchIndex;
}> {
  const binName = meta.raptor_bin_filename || 'raptor_engine.bin.gz';
  const idxGzName = meta.web_search_index_gz_filename || 'web_search_index.json.gz';
  const idxRawName = meta.web_search_index_filename || 'web_search_index.json';

  const [binRes, idxRes] = await Promise.all([
    fetchWithTimeout(`${RELEASE_BASE}/${tag}/${binName}`, 12000),
    fetchWithTimeout(`${RELEASE_BASE}/${tag}/${idxGzName}`, 8000).catch(() =>
      fetchWithTimeout(`${RELEASE_BASE}/${tag}/${idxRawName}`, 8000)
    ),
  ]);

  const binRaw = await binRes.arrayBuffer();
  const raptorBin = binName.endsWith('.gz') ? await gunzipArrayBuffer(binRaw) : binRaw;

  const idxBytes = await idxRes.arrayBuffer();
  const isGz = idxRes.url.endsWith('.gz') || new Uint8Array(idxBytes, 0, 2).every((b, i) => (i === 0 ? b === 0x1f : b === 0x8b));
  const idxText = new TextDecoder().decode(isGz ? await gunzipArrayBuffer(idxBytes) : idxBytes);
  const searchIndex = JSON.parse(idxText) as WebSearchIndex;

  return { raptorBin, searchIndex };
}

function tryOpenSlotData(slotRecord: StoredScheduleSlot | null, todayEpochDay: number): ScheduleSlotData | null {
  if (!slotRecord) return null;
  try {
    const reader = PyrtBinaryReader.open(slotRecord.raptorBin, {
      verifyCrc: false,
      todayEpochDay,
      allowFutureStart: true,
    });
    return { reader, searchIndex: slotRecord.searchIndex };
  } catch {
    return null;
  }
}

export function pickBestCachedSlot(
  current: StoredScheduleSlot | null,
  prev: StoredScheduleSlot | null,
  todayEpochDay: number = getWarsawTodayEpochDay()
): LoadedScheduleState | null {
  const curData = tryOpenSlotData(current, todayEpochDay);
  const prevData = tryOpenSlotData(prev, todayEpochDay);
  const dualSlot = new DualSlotSchedule(curData, prevData);

  const curCovers = curData?.reader.hasServiceForEpochDay(todayEpochDay) ?? false;
  const prevCovers = prevData?.reader.hasServiceForEpochDay(todayEpochDay) ?? false;

  const chosenRecord = curCovers ? current : prevCovers ? prev : curData ? current : prev;
  const chosenData = curCovers ? curData : prevCovers ? prevData : curData ?? prevData;
  if (!chosenRecord || !chosenData) return null;

  return {
    activeSlot: chosenRecord.slot,
    feedVersion: chosenRecord.feedVersion,
    baseEpochDay: chosenRecord.baseEpochDay,
    reader: chosenData.reader,
    searchIndex: chosenData.searchIndex,
    searchEntries: buildSearchEntries(chosenData.searchIndex),
    dualSlot,
  };
}

export async function loadCachedSchedule(): Promise<LoadedScheduleState | null> {
  const [current, prev] = await Promise.all([
    readScheduleSlot('current'),
    readScheduleSlot('prev'),
  ]);
  return pickBestCachedSlot(current, prev);
}

/**
 * Stale-While-Revalidate check against GitHub Releases with a 4-second timeout on version.json.
 * Returns updated LoadedScheduleState if a new schedule was downloaded, or null if unchanged / offline.
 */
export async function revalidateSchedule(): Promise<LoadedScheduleState | null> {
  const verRes = await fetchWithTimeout(`${RELEASE_BASE}/schedule-latest/version.json`, NETWORK_TIMEOUT_MS);
  const latestMeta = (await verRes.json()) as ReleaseVersionJson;
  const current = await readScheduleSlot('current');

  if (
    current &&
    latestMeta.raptor_bin_sha256 &&
    current.raptorSha256 === latestMeta.raptor_bin_sha256 &&
    current.searchIndex?.stops?.length > 0
  ) {
    return null; // Already up-to-date
  }

  const { raptorBin, searchIndex } = await fetchReleaseArtifacts('schedule-latest', latestMeta);
  const todayEpochDay = getWarsawTodayEpochDay();
  const reader = PyrtBinaryReader.open(raptorBin, {
    verifyCrc: true,
    todayEpochDay,
    allowFutureStart: true,
  });

  // Rotate old 'current' -> 'prev' if it covered today or is distinct
  if (current && current.raptorSha256 !== (latestMeta.raptor_bin_sha256 ?? '')) {
    await writeScheduleSlot({
      ...current,
      slot: 'prev',
    });
  } else if ((latestMeta.base_epoch_day ?? reader.baseEpochDay) > todayEpochDay) {
    // Cold start where schedule-latest starts tomorrow: also try to fetch schedule-prev
    try {
      const prevVerRes = await fetchWithTimeout(`${RELEASE_BASE}/schedule-prev/version.json`, NETWORK_TIMEOUT_MS);
      const prevMeta = (await prevVerRes.json()) as ReleaseVersionJson;
      const prevArt = await fetchReleaseArtifacts('schedule-prev', prevMeta);
      await writeScheduleSlot({
        slot: 'prev',
        feedVersion: prevMeta.feed_version || 'prev',
        baseEpochDay: prevMeta.base_epoch_day ?? todayEpochDay,
        raptorSha256: prevMeta.raptor_bin_sha256 || '',
        indexSha256: prevMeta.web_search_index_sha256 || '',
        updatedAt: Date.now(),
        raptorBin: prevArt.raptorBin,
        searchIndex: prevArt.searchIndex,
      });
    } catch {
      // schedule-prev optional
    }
  }

  const newCurrent: StoredScheduleSlot = {
    slot: 'current',
    feedVersion: latestMeta.feed_version || 'latest',
    baseEpochDay: latestMeta.base_epoch_day ?? reader.baseEpochDay,
    raptorSha256: latestMeta.raptor_bin_sha256 || '',
    indexSha256: latestMeta.web_search_index_sha256 || '',
    updatedAt: Date.now(),
    raptorBin,
    searchIndex,
  };
  await writeScheduleSlot(newCurrent);

  const [savedCur, savedPrev] = await Promise.all([
    readScheduleSlot('current'),
    readScheduleSlot('prev'),
  ]);
  return pickBestCachedSlot(savedCur, savedPrev, todayEpochDay);
}
