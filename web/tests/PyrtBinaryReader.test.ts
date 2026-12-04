import { describe, it, expect } from 'vitest';
import {
  PyrtBinaryReader,
  MAGIC_PYRT,
  FORMAT_VERSION,
  computePyrtCrc32,
  fnv1a64Signed,
} from '../src/data/PyrtBinaryReader';

function padTo8(arr: number[]): void {
  while (arr.length % 8 !== 0) arr.push(0);
}

function buildSyntheticPyrt(baseEpochDay: number): ArrayBuffer {
  const buf: number[] = new Array(64).fill(0);
  const pushInt32 = (vals: number[]) => {
    for (const v of vals) {
      const b = new ArrayBuffer(4);
      new DataView(b).setInt32(0, v, true);
      buf.push(...new Uint8Array(b));
    }
  };
  const pushUint32 = (vals: number[]) => {
    for (const v of vals) {
      const b = new ArrayBuffer(4);
      new DataView(b).setUint32(0, v >>> 0, true);
      buf.push(...new Uint8Array(b));
    }
  };
  const pushInt64 = (vals: bigint[]) => {
    for (const v of vals) {
      const b = new ArrayBuffer(8);
      new DataView(b).setBigInt64(0, v, true);
      buf.push(...new Uint8Array(b));
    }
  };

  // 2 stops, 1 pattern, 2 trips (T_EARLY at 08:00, T_NIGHT at 24:15), 4 stop_times, 2 transfers
  const numStops = 2;
  const numPatterns = 1;
  const numTrips = 2;
  const numStopTimes = 4;
  const numTransfers = 2;

  const offStops = buf.length;
  pushInt32([0, 1, 2]); // stopPatternOffsets
  pushInt32([(0 << 12) | 0, (0 << 12) | 1]); // stopPatterns
  // stop 0: zone A (0), not rail, onDemand (1<<4), group 7
  // stop 1: zone B (1), rail (1<<3), not onDemand, group 12
  pushInt32([(7 << 16) | (1 << 4) | 0, (12 << 16) | (1 << 3) | 1]);
  padTo8(buf);

  const offPatterns = buf.length;
  pushInt32([0, 2]); // patternStopOffsets
  pushInt32([0, 1]); // patternStops
  pushInt32([0, 2]); // patternTripOffsets
  pushInt32([42]); // patternRouteUiIdx
  padTo8(buf);

  const offTrips = buf.length;
  pushInt64([0b11n, 0b01n]); // tripServiceMasks: trip 0 active day 0 & 1, trip 1 active day 0
  pushInt32([28800, 86400]); // tripFirstDepartureSec: 08:00:00, 24:00:00
  pushInt32([0, 2, 4]); // tripStopTimeOffsets
  pushInt32([0, 0]); // tripPatternIdx
  padTo8(buf);

  const offStopTimes = buf.length;
  // trip 0: stop0 arr=0 dep=0, stop1 arr=300 dep=360
  // trip 1: stop0 arr=0 dep=0, stop1 arr=900 dep=900
  pushUint32([
    0,
    (360 << 16) | 300,
    0,
    (900 << 16) | 900,
  ]);
  padTo8(buf);

  const offTransfers = buf.length;
  const tr0 = (1n << 32n) | 95n; // stop 0 -> stop 1 in 95s
  const tr1 = (0n << 32n) | 100n; // stop 1 -> stop 0 in 100s
  pushInt64([tr0, tr1]);
  pushInt32([0, 1, 2]); // transferOffsets
  padTo8(buf);

  const offRtLookup = buf.length;
  const pairs = [
    { hash: fnv1a64Signed('cur_T_EARLY'), idx: 0 },
    { hash: fnv1a64Signed('T_NIGHT'), idx: 1 },
  ].sort((a, b) => (a.hash < b.hash ? -1 : a.hash > b.hash ? 1 : 0));
  pushInt64(pairs.map((p) => p.hash));
  pushInt32(pairs.map((p) => p.idx));
  padTo8(buf);

  const totalSize = buf.length;
  const ab = new Uint8Array(buf).buffer;
  const dv = new DataView(ab);
  dv.setUint32(0, MAGIC_PYRT, true);
  dv.setInt32(4, FORMAT_VERSION, true);
  dv.setInt32(8, baseEpochDay, true);
  dv.setUint32(12, 0, true);
  dv.setInt32(16, numStops, true);
  dv.setInt32(20, numPatterns, true);
  dv.setInt32(24, numTrips, true);
  dv.setInt32(28, numStopTimes, true);
  dv.setInt32(32, numTransfers, true);
  dv.setInt32(36, offStops, true);
  dv.setInt32(40, offPatterns, true);
  dv.setInt32(44, offTrips, true);
  dv.setInt32(48, offStopTimes, true);
  dv.setInt32(52, offTransfers, true);
  dv.setInt32(56, offRtLookup, true);
  dv.setUint32(60, totalSize, true);

  const crc = computePyrtCrc32(ab);
  dv.setUint32(12, crc, true);
  return ab;
}

describe('PyrtBinaryReader', () => {
  it('reads stops, patterns, trips, delta stop times, transfers, masks and RT hashes', () => {
    const baseDay = 20790;
    const ab = buildSyntheticPyrt(baseDay);
    const store = PyrtBinaryReader.open(ab, { todayEpochDay: baseDay });

    expect(store.numStops).toBe(2);
    expect(store.numPatterns).toBe(1);
    expect(store.numTrips).toBe(2);
    expect(store.numTransfers).toBe(2);

    // Stops & flags
    expect(store.stopZone(0)).toBe('A');
    expect(store.stopIsOnDemand(0)).toBe(true);
    expect(store.stopIsRail(0)).toBe(false);
    expect(store.stopGroupId(0)).toBe(7);

    expect(store.stopZone(1)).toBe('B');
    expect(store.stopIsRail(1)).toBe(true);
    expect(store.stopIsOnDemand(1)).toBe(false);
    expect(store.stopGroupId(1)).toBe(12);

    const packed0 = store.stopPatternPacked(store.stopPatternStart(1));
    expect(PyrtBinaryReader.unpackPatternIdx(packed0)).toBe(0);
    expect(PyrtBinaryReader.unpackStopSeq(packed0)).toBe(1);

    // Patterns
    expect(store.patternStopCount(0)).toBe(2);
    expect(store.patternStopAt(0, 0)).toBe(0);
    expect(store.patternStopAt(0, 1)).toBe(1);
    expect(store.patternRouteUiIdx(0)).toBe(42);

    // Trips & stop_times
    expect(store.isTripActiveOnDayOffset(0, 0)).toBe(true);
    expect(store.isTripActiveOnDayOffset(0, 1)).toBe(true);
    expect(store.isTripActiveOnDayOffset(1, 1)).toBe(false);
    expect(store.tripArrivalSec(0, 1)).toBe(28800 + 300);
    expect(store.tripDepartureSec(0, 1)).toBe(28800 + 360);
    expect(store.tripArrivalSec(1, 1)).toBe(86400 + 900);

    // Coverage & overnight masks
    expect(store.hasServiceForEpochDay(baseDay)).toBe(true);
    expect(store.hasServiceForEpochDay(baseDay + 1)).toBe(true);
    expect(store.hasServiceForEpochDay(baseDay + 2)).toBe(false);
    expect((store.overnightActiveDaysMask & 1n) !== 0n).toBe(true);

    // Transfers
    const t0Start = store.transferStart(0);
    expect(store.transferTargetStop(t0Start)).toBe(1);
    expect(store.transferWalkSec(t0Start)).toBe(95);

    // GTFS-RT hash lookup (exact + cur_ stripping)
    expect(store.findTripIndexByGtfsId('cur_T_EARLY')).toBe(0);
    expect(store.findTripIndexByGtfsId('T_EARLY')).toBe(0);
    expect(store.findTripIndexByGtfsId('T_NIGHT')).toBe(1);
    expect(store.findTripIndexByGtfsId('UNKNOWN')).toBe(-1);
  });

  it('rejects corrupted CRC32 and future/expired schedules', () => {
    const baseDay = 20790;
    const ab = buildSyntheticPyrt(baseDay);

    expect(() => PyrtBinaryReader.open(ab, { todayEpochDay: baseDay - 1 })).toThrow(/future/);
    expect(() => PyrtBinaryReader.open(ab, { todayEpochDay: baseDay - 1, allowFutureStart: true })).not.toThrow();
    expect(() => PyrtBinaryReader.open(ab, { todayEpochDay: baseDay + 61 })).toThrow(/expired/);

    const corrupted = ab.slice(0);
    new Uint8Array(corrupted)[64] ^= 0xff;
    expect(() => PyrtBinaryReader.open(corrupted, { todayEpochDay: baseDay })).toThrow(/CRC32/);
  });
});
