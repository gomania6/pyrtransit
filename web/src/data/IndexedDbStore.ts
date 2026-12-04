export type SlotName = 'current' | 'prev';

// [stopId, name, code, lat, lon, routesStr]
export type CompactStopTuple = [string, string, string, number, number, string];
// [name, lat, lon]
export type CompactStreetTuple = [string, number, number];
// [shortName, routeType, headsign]
export type CompactRouteTuple = [string, number, string];

export interface WebSearchIndex {
  stops: CompactStopTuple[];
  streets: CompactStreetTuple[];
  routes?: CompactRouteTuple[];
}

export interface StoredScheduleSlot {
  slot: SlotName;
  feedVersion: string;
  baseEpochDay: number;
  raptorSha256: string;
  indexSha256: string;
  updatedAt: number;
  raptorBin: ArrayBuffer;
  searchIndex: WebSearchIndex;
}

const DB_NAME = 'pyrtransit_db';
const DB_VERSION = 1;
const STORE_NAME = 'schedule_slots';

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'slot' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('IndexedDB open failed'));
  });
}

export async function readScheduleSlot(slot: SlotName): Promise<StoredScheduleSlot | null> {
  if (typeof indexedDB === 'undefined') return null;
  const db = await openDb();
  try {
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readonly');
      const req = tx.objectStore(STORE_NAME).get(slot);
      req.onsuccess = () => resolve((req.result as StoredScheduleSlot | undefined) ?? null);
      req.onerror = () => reject(req.error ?? new Error('IndexedDB read failed'));
    });
  } finally {
    db.close();
  }
}

export async function writeScheduleSlot(record: StoredScheduleSlot): Promise<void> {
  if (typeof indexedDB === 'undefined') return;
  const db = await openDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).put(record);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error ?? new Error('IndexedDB write failed'));
    });
  } finally {
    db.close();
  }
}

export async function clearScheduleSlots(): Promise<void> {
  if (typeof indexedDB === 'undefined') return;
  const db = await openDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).clear();
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error ?? new Error('IndexedDB clear failed'));
    });
  } finally {
    db.close();
  }
}
