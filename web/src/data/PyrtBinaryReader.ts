export const MAGIC_PYRT = 0x54525950; // "PYRT" little-endian
export const FORMAT_VERSION = 1;
export const HEADER_SIZE_BYTES = 64;
export const VALIDITY_WINDOW_DAYS = 60;
export const NIGHT_WINDOW_END_SEC = 4 * 3600;

export interface PyrtOpenOptions {
  verifyCrc?: boolean;
  todayEpochDay?: number;
  allowFutureStart?: boolean;
}

export interface PyrtHeader {
  magic: number;
  version: number;
  baseEpochDay: number;
  crc32: number;
  numStops: number;
  numPatterns: number;
  numTrips: number;
  numStopTimes: number;
  numTransfers: number;
  offStops: number;
  offPatterns: number;
  offTrips: number;
  offStopTimes: number;
  offTransfers: number;
  offRtLookup: number;
  totalSize: number;
}

const CRC32_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[i] = c >>> 0;
  }
  return table;
})();

/**
 * Computes standard IEEE 802.3 CRC32 over a PYRT buffer with header bytes [12..15] zeroed.
 */
export function computePyrtCrc32(buffer: ArrayBuffer): number {
  const bytes = new Uint8Array(buffer);
  let crc = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) {
    const b = i >= 12 && i < 16 ? 0 : bytes[i];
    crc = CRC32_TABLE[(crc ^ b) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

/**
 * Signed 64-bit FNV-1a hash matching `RaptorBinaryStore.fnv1a64` and `build_gtfs_db.py`.
 */
export function fnv1a64Signed(text: string): bigint {
  const encoder = new TextEncoder();
  const utf8 = encoder.encode(text);
  let h = 0xcbf29ce484222325n;
  const prime = 0x100000001b3n;
  const mask64 = 0xffffffffffffffffn;
  for (let i = 0; i < utf8.length; i++) {
    h = ((h ^ BigInt(utf8[i])) * prime) & mask64;
  }
  return BigInt.asIntN(64, h);
}

export function getWarsawTodayEpochDay(now: Date = new Date()): number {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Warsaw',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(now);
  const year = Number(parts.find((p) => p.type === 'year')?.value ?? 1970);
  const month = Number(parts.find((p) => p.type === 'month')?.value ?? 1);
  const day = Number(parts.find((p) => p.type === 'day')?.value ?? 1);
  return Math.floor(Date.UTC(year, month - 1, day) / 86_400_000);
}

/**
 * Zero-copy TypeScript reader for `raptor_engine.bin` (`PYRT` v1 CSR format).
 * Mirrors `RaptorBinaryStore.kt` on top of `ArrayBuffer` / `DataView`.
 */
export class PyrtBinaryReader {
  readonly baseEpochDay: number;
  readonly crc32: number;
  readonly numStops: number;
  readonly numPatterns: number;
  readonly numTrips: number;
  readonly numStopTimes: number;
  readonly numTransfers: number;
  readonly totalStopPatterns: number;
  readonly totalPatternStops: number;

  private readonly view: DataView;
  private readonly offStops: number;
  private readonly offPatterns: number;
  private readonly offTrips: number;
  private readonly offStopTimes: number;
  private readonly offTransfers: number;
  private readonly offRtLookup: number;

  private readonly offStopPatterns: number;
  private readonly offStopFlags: number;
  private readonly offPatternStops: number;
  private readonly offPatternTripOffsets: number;
  private readonly offPatternRouteUiIdx: number;
  private readonly offTripFirstDep: number;
  private readonly offTripStopTimeOffsets: number;
  private readonly offTripPatternIdx: number;
  private readonly offTransferOffsets: number;
  private readonly offRtTripIdx: number;

  private _activeDaysMask: bigint | null = null;
  private _overnightActiveDaysMask: bigint | null = null;

  private constructor(
    readonly buffer: ArrayBuffer,
    header: PyrtHeader,
    totalStopPatterns: number,
    totalPatternStops: number
  ) {
    this.view = new DataView(buffer);
    this.baseEpochDay = header.baseEpochDay;
    this.crc32 = header.crc32;
    this.numStops = header.numStops;
    this.numPatterns = header.numPatterns;
    this.numTrips = header.numTrips;
    this.numStopTimes = header.numStopTimes;
    this.numTransfers = header.numTransfers;
    this.totalStopPatterns = totalStopPatterns;
    this.totalPatternStops = totalPatternStops;

    this.offStops = header.offStops;
    this.offPatterns = header.offPatterns;
    this.offTrips = header.offTrips;
    this.offStopTimes = header.offStopTimes;
    this.offTransfers = header.offTransfers;
    this.offRtLookup = header.offRtLookup;

    this.offStopPatterns = this.offStops + (this.numStops + 1) * 4;
    this.offStopFlags = this.offStops + (this.numStops + 1 + totalStopPatterns) * 4;

    this.offPatternStops = this.offPatterns + (this.numPatterns + 1) * 4;
    this.offPatternTripOffsets = this.offPatterns + (this.numPatterns + 1 + totalPatternStops) * 4;
    this.offPatternRouteUiIdx =
      this.offPatterns + (this.numPatterns + 1 + totalPatternStops + this.numPatterns + 1) * 4;

    const offTripsIntPart = this.offTrips + this.numTrips * 8;
    this.offTripFirstDep = offTripsIntPart;
    this.offTripStopTimeOffsets = offTripsIntPart + this.numTrips * 4;
    this.offTripPatternIdx = offTripsIntPart + (this.numTrips + 1 + this.numTrips) * 4;

    this.offTransferOffsets = this.offTransfers + this.numTransfers * 8;
    this.offRtTripIdx = this.offRtLookup + this.numTrips * 8;
  }

  static parseHeader(buffer: ArrayBuffer): PyrtHeader {
    if (buffer.byteLength < HEADER_SIZE_BYTES) {
      throw new Error(`Invalid PYRT buffer: too small (${buffer.byteLength} bytes)`);
    }
    const v = new DataView(buffer);
    return {
      magic: v.getUint32(0, true),
      version: v.getInt32(4, true),
      baseEpochDay: v.getInt32(8, true),
      crc32: v.getUint32(12, true),
      numStops: v.getInt32(16, true),
      numPatterns: v.getInt32(20, true),
      numTrips: v.getInt32(24, true),
      numStopTimes: v.getInt32(28, true),
      numTransfers: v.getInt32(32, true),
      offStops: v.getInt32(36, true),
      offPatterns: v.getInt32(40, true),
      offTrips: v.getInt32(44, true),
      offStopTimes: v.getInt32(48, true),
      offTransfers: v.getInt32(52, true),
      offRtLookup: v.getInt32(56, true),
      totalSize: v.getUint32(60, true),
    };
  }

  static open(buffer: ArrayBuffer, options: PyrtOpenOptions = {}): PyrtBinaryReader {
    const {
      verifyCrc = true,
      todayEpochDay = getWarsawTodayEpochDay(),
      allowFutureStart = false,
    } = options;

    const h = PyrtBinaryReader.parseHeader(buffer);
    if (h.magic !== MAGIC_PYRT || h.version !== FORMAT_VERSION) {
      throw new Error(`Unsupported PYRT magic=0x${h.magic.toString(16)} version=${h.version}`);
    }
    if (h.totalSize !== buffer.byteLength) {
      throw new Error(`PYRT size mismatch: header=${h.totalSize} actual=${buffer.byteLength}`);
    }
    if (todayEpochDay < h.baseEpochDay) {
      if (!allowFutureStart || h.baseEpochDay > todayEpochDay + VALIDITY_WINDOW_DAYS) {
        throw new Error(`PYRT schedule starts in future (baseEpochDay=${h.baseEpochDay}, today=${todayEpochDay})`);
      }
    }
    if (todayEpochDay > h.baseEpochDay + VALIDITY_WINDOW_DAYS) {
      throw new Error(`PYRT schedule expired (baseEpochDay=${h.baseEpochDay}, today=${todayEpochDay})`);
    }
    if (verifyCrc) {
      const actualCrc = computePyrtCrc32(buffer);
      if (actualCrc !== h.crc32) {
        throw new Error(`PYRT CRC32 mismatch: expected=${h.crc32} actual=${actualCrc}`);
      }
    }

    const v = new DataView(buffer);
    const totalStopPatterns = v.getInt32(h.offStops + h.numStops * 4, true);
    const totalPatternStops = v.getInt32(h.offPatterns + h.numPatterns * 4, true);

    return new PyrtBinaryReader(buffer, h, totalStopPatterns, totalPatternStops);
  }

  dayOffsetForEpochDay(epochDay: number): number {
    return epochDay - this.baseEpochDay;
  }

  isExpired(todayEpochDay: number = getWarsawTodayEpochDay()): boolean {
    return todayEpochDay > this.baseEpochDay + VALIDITY_WINDOW_DAYS;
  }

  get activeDaysMask(): bigint {
    if (this._activeDaysMask !== null) return this._activeDaysMask;
    let mask = 0n;
    for (let t = 0; t < this.numTrips; t++) {
      mask |= this.tripServiceMask(t);
    }
    this._activeDaysMask = mask;
    return mask;
  }

  get overnightActiveDaysMask(): bigint {
    if (this._overnightActiveDaysMask !== null) return this._overnightActiveDaysMask;
    let mask = 0n;
    for (let t = 0; t < this.numTrips; t++) {
      const stStart = this.tripStopTimeStart(t);
      const stEnd = this.tripStopTimeEnd(t);
      if (stEnd > stStart) {
        const lastPos = stEnd - stStart - 1;
        if (this.tripDepartureSec(t, lastPos) >= 86_400 || this.tripArrivalSec(t, lastPos) >= 86_400) {
          mask |= this.tripServiceMask(t);
        }
      }
    }
    this._overnightActiveDaysMask = mask;
    return mask;
  }

  hasServiceForEpochDay(epochDay: number): boolean {
    if (this.numTrips <= 0) return false;
    const offset = this.dayOffsetForEpochDay(epochDay);
    if (offset < 0 || offset > Math.min(VALIDITY_WINDOW_DAYS, 63)) return false;
    return (this.activeDaysMask & (1n << BigInt(offset))) !== 0n;
  }

  coversEpochDay(epochDay: number, requirePrevDayForNight = false): boolean {
    if (!this.hasServiceForEpochDay(epochDay)) return false;
    if (requirePrevDayForNight && !this.hasServiceForEpochDay(epochDay - 1)) return false;
    return true;
  }

  // --- Stops CSR ---
  stopPatternStart(stopIdx: number): number {
    return this.view.getInt32(this.offStops + stopIdx * 4, true);
  }
  stopPatternEnd(stopIdx: number): number {
    return this.view.getInt32(this.offStops + (stopIdx + 1) * 4, true);
  }
  stopPatternPacked(k: number): number {
    return this.view.getInt32(this.offStopPatterns + k * 4, true);
  }
  static unpackPatternIdx(packedStopPattern: number): number {
    return packedStopPattern >>> 12;
  }
  static unpackStopSeq(packedStopPattern: number): number {
    return packedStopPattern & 0xfff;
  }
  stopFlagsAt(stopIdx: number): number {
    return this.view.getInt32(this.offStopFlags + stopIdx * 4, true);
  }
  stopZone(stopIdx: number): 'A' | 'B' | 'C' | 'D' {
    switch (this.stopFlagsAt(stopIdx) & 0x7) {
      case 1:
        return 'B';
      case 2:
        return 'C';
      case 3:
        return 'D';
      default:
        return 'A';
    }
  }
  stopIsRail(stopIdx: number): boolean {
    return (this.stopFlagsAt(stopIdx) & (1 << 3)) !== 0;
  }
  stopIsOnDemand(stopIdx: number): boolean {
    return (this.stopFlagsAt(stopIdx) & (1 << 4)) !== 0;
  }
  stopGroupId(stopIdx: number): number {
    return (this.stopFlagsAt(stopIdx) >>> 16) & 0xffff;
  }

  // --- Patterns CSR ---
  patternStopStart(patternIdx: number): number {
    return this.view.getInt32(this.offPatterns + patternIdx * 4, true);
  }
  patternStopEnd(patternIdx: number): number {
    return this.view.getInt32(this.offPatterns + (patternIdx + 1) * 4, true);
  }
  patternStopCount(patternIdx: number): number {
    return this.patternStopEnd(patternIdx) - this.patternStopStart(patternIdx);
  }
  patternStopAt(patternIdx: number, pos: number): number {
    return this.view.getInt32(this.offPatternStops + (this.patternStopStart(patternIdx) + pos) * 4, true);
  }
  patternTripStart(patternIdx: number): number {
    return this.view.getInt32(this.offPatternTripOffsets + patternIdx * 4, true);
  }
  patternTripEnd(patternIdx: number): number {
    return this.view.getInt32(this.offPatternTripOffsets + (patternIdx + 1) * 4, true);
  }
  patternRouteUiIdx(patternIdx: number): number {
    return this.view.getInt32(this.offPatternRouteUiIdx + patternIdx * 4, true);
  }

  // --- Trips & 64-bit Calendar Masks ---
  tripServiceMask(tripIdx: number): bigint {
    return this.view.getBigUint64(this.offTrips + tripIdx * 8, true);
  }
  tripFirstDepartureSec(tripIdx: number): number {
    return this.view.getInt32(this.offTripFirstDep + tripIdx * 4, true);
  }
  tripStopTimeStart(tripIdx: number): number {
    return this.view.getInt32(this.offTripStopTimeOffsets + tripIdx * 4, true);
  }
  tripStopTimeEnd(tripIdx: number): number {
    return this.view.getInt32(this.offTripStopTimeOffsets + (tripIdx + 1) * 4, true);
  }
  tripPatternIdx(tripIdx: number): number {
    return this.view.getInt32(this.offTripPatternIdx + tripIdx * 4, true);
  }
  isTripActiveOnDayOffset(tripIdx: number, dayOffset: number): boolean {
    if (dayOffset < 0 || dayOffset > 63) return false;
    return (this.tripServiceMask(tripIdx) & (1n << BigInt(dayOffset))) !== 0n;
  }

  // --- Delta-packed StopTimes (UInt16 arrDelta | UInt16 depDelta) ---
  tripArrivalSec(tripIdx: number, pos: number): number {
    const idx = this.tripStopTimeStart(tripIdx) + pos;
    const packed = this.view.getUint32(this.offStopTimes + idx * 4, true);
    const arrDelta = packed & 0xffff;
    return this.tripFirstDepartureSec(tripIdx) + arrDelta;
  }
  tripDepartureSec(tripIdx: number, pos: number): number {
    const idx = this.tripStopTimeStart(tripIdx) + pos;
    const packed = this.view.getUint32(this.offStopTimes + idx * 4, true);
    const depDelta = (packed >>> 16) & 0xffff;
    return this.tripFirstDepartureSec(tripIdx) + depDelta;
  }

  // --- Transfers CSR ---
  transferStart(stopIdx: number): number {
    return this.view.getInt32(this.offTransferOffsets + stopIdx * 4, true);
  }
  transferEnd(stopIdx: number): number {
    return this.view.getInt32(this.offTransferOffsets + (stopIdx + 1) * 4, true);
  }
  transferTargetStop(k: number): number {
    const val = this.view.getBigUint64(this.offTransfers + k * 8, true);
    return Number((val >> 32n) & 0xffffffffn) | 0;
  }
  transferWalkSec(k: number): number {
    const val = this.view.getBigUint64(this.offTransfers + k * 8, true);
    return Number(val & 0xffffffffn) | 0;
  }

  // --- GTFS-RT Fast Hash Lookup ---
  findTripIndexByGtfsId(gtfsTripId: string): number {
    if (this.numTrips === 0 || !gtfsTripId.trim()) return -1;
    const exact = this.findTripIndexByExactHash(fnv1a64Signed(gtfsTripId));
    if (exact >= 0) return exact;

    if (!gtfsTripId.startsWith('cur_') && !gtfsTripId.startsWith('next_')) {
      const curIdx = this.findTripIndexByExactHash(fnv1a64Signed(`cur_${gtfsTripId}`));
      if (curIdx >= 0) return curIdx;
      const nextIdx = this.findTripIndexByExactHash(fnv1a64Signed(`next_${gtfsTripId}`));
      if (nextIdx >= 0) return nextIdx;
    } else {
      const stripped = gtfsTripId.replace(/^(cur_|next_)/, '');
      if (stripped.length > 0 && stripped !== gtfsTripId) {
        const strippedIdx = this.findTripIndexByExactHash(fnv1a64Signed(stripped));
        if (strippedIdx >= 0) return strippedIdx;
      }
    }
    return -1;
  }

  private findTripIndexByExactHash(targetHash: bigint): number {
    let lo = 0;
    let hi = this.numTrips - 1;
    while (lo <= hi) {
      const mid = (lo + hi) >>> 1;
      const midVal = this.view.getBigInt64(this.offRtLookup + mid * 8, true);
      if (midVal < targetHash) {
        lo = mid + 1;
      } else if (midVal > targetHash) {
        hi = mid - 1;
      } else {
        return this.view.getInt32(this.offRtTripIdx + mid * 4, true);
      }
    }
    return -1;
  }
}
