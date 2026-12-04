import {
  clearScheduleSlots,
  readScheduleSlot,
  writeScheduleSlot,
  type SlotName,
  type StoredScheduleSlot,
  type WebSearchIndex,
} from './IndexedDbStore';
import { PyrtBinaryReader, getWarsawTodayEpochDay } from './PyrtBinaryReader';
import { DualSlotSchedule, type ScheduleSlotData } from '../engine/RaptorWebEngine';

const DATA_BASE = './data';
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

export class ScheduleFetchError extends Error {
  readonly status?: number;
  readonly url: string;

  constructor(message: string, url: string, status?: number) {
    super(message);
    this.name = 'ScheduleFetchError';
    this.url = url;
    this.status = status;
  }
}

async function fetchWithTimeout(url: string, timeoutMs: number = NETWORK_TIMEOUT_MS): Promise<Response> {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(url, { signal: ctrl.signal, cache: 'no-cache' });
    if (!res.ok) {
      throw new ScheduleFetchError(`HTTP ${res.status} for ${url}`, url, res.status);
    }
    return res;
  } catch (err) {
    if (err instanceof ScheduleFetchError) throw err;
    if (err instanceof Error && err.name === 'AbortError') {
      throw new ScheduleFetchError(`Timeout (${timeoutMs}ms) for ${url}`, url);
    }
    throw new ScheduleFetchError(err instanceof Error ? err.message : String(err), url);
  } finally {
    clearTimeout(timer);
  }
}

function isGzipBytes(buf: ArrayBuffer): boolean {
  if (buf.byteLength < 2) return false;
  const head = new Uint8Array(buf, 0, 2);
  return head[0] === 0x1f && head[1] === 0x8b;
}

async function gunzipIfNeeded(buf: ArrayBuffer): Promise<ArrayBuffer> {
  if (!isGzipBytes(buf)) return buf;
  if (typeof DecompressionStream === 'undefined') {
    throw new Error('DecompressionStream is not supported in this browser');
  }
  const ds = new DecompressionStream('gzip');
  const stream = new Blob([buf]).stream().pipeThrough(ds);
  return new Response(stream).arrayBuffer();
}

async function fetchSameOriginArtifacts(): Promise<{
  raptorBin: ArrayBuffer;
  searchIndex: WebSearchIndex;
}> {
  const [binRes, idxRes] = await Promise.all([
    fetchWithTimeout(`${DATA_BASE}/raptor_engine.bin.gz`, 12000),
    fetchWithTimeout(`${DATA_BASE}/web_search_index.json.gz`, 8000),
  ]);

  const [binRaw, idxRaw] = await Promise.all([
    binRes.arrayBuffer(),
    idxRes.arrayBuffer(),
  ]);

  const [raptorBin, idxBytes] = await Promise.all([
    gunzipIfNeeded(binRaw),
    gunzipIfNeeded(idxRaw),
  ]);

  const idxText = new TextDecoder().decode(idxBytes);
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
 * Stale-While-Revalidate check against same-origin ./data/ with a 4-second timeout on version.json.
 * Returns updated LoadedScheduleState if a new schedule was downloaded, or null if unchanged / offline.
 */
export async function revalidateSchedule(force = false): Promise<LoadedScheduleState | null> {
  const verRes = await fetchWithTimeout(`${DATA_BASE}/version.json`, NETWORK_TIMEOUT_MS);
  const latestMeta = (await verRes.json()) as ReleaseVersionJson;
  const current = force ? null : await readScheduleSlot('current');

  if (
    !force &&
    current &&
    latestMeta.raptor_bin_sha256 &&
    current.raptorSha256 === latestMeta.raptor_bin_sha256 &&
    current.searchIndex?.stops?.length > 0
  ) {
    return null; // Already up-to-date
  }

  const { raptorBin, searchIndex } = await fetchSameOriginArtifacts();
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
    // Cold start where latest starts tomorrow: also try to fetch ./data/raptor_engine_prev.bin.gz
    try {
      const prevRes = await fetchWithTimeout(`${DATA_BASE}/raptor_engine_prev.bin.gz`, 12000);
      const prevBin = await gunzipIfNeeded(await prevRes.arrayBuffer());
      const prevReader = PyrtBinaryReader.open(prevBin, {
        verifyCrc: true,
        todayEpochDay,
        allowFutureStart: true,
      });
      await writeScheduleSlot({
        slot: 'prev',
        feedVersion: 'prev',
        baseEpochDay: prevReader.baseEpochDay,
        raptorSha256: '',
        indexSha256: '',
        updatedAt: Date.now(),
        raptorBin: prevBin,
        searchIndex,
      });
    } catch {
      // raptor_engine_prev.bin.gz is optional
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

export async function forceRefreshSchedule(): Promise<LoadedScheduleState | null> {
  await clearScheduleSlots();
  return revalidateSchedule(true);
}
