import { describe, it, expect } from 'vitest';
import {
  PyrtBinaryReader,
  MAGIC_PYRT,
  FORMAT_VERSION,
  computePyrtCrc32,
  fnv1a64Signed,
} from '../src/data/PyrtBinaryReader';
import type { WebSearchIndex } from '../src/data/IndexedDbStore';
import {
  DualSlotSchedule,
  searchWebRoutes,
  type ScheduleSlotData,
} from '../src/engine/RaptorWebEngine';

function padTo8(arr: number[]): void {
  while (arr.length % 8 !== 0) arr.push(0);
}

interface SynthPattern {
  routeIdx: number;
  stops: number[];
  trips: Array<{
    id: string;
    mask: bigint;
    firstDepSec: number;
    deltas: Array<[number, number]>; // [arrDelta, depDelta]
  }>;
}

function buildTestSlot(
  baseEpochDay: number,
  stopsMeta: Array<{ id: string; name: string; lat: number; lon: number; zone?: number; isRail?: boolean }>,
  routesMeta: Array<[string, number, string]>,
  patterns: SynthPattern[],
  transfers: Array<[number, number, number]> = [] // [from, to, walkSec]
): ScheduleSlotData {
  const numStops = stopsMeta.length;
  const numPatterns = patterns.length;

  // Build stop -> patterns
  const stopPatternsList: number[][] = Array.from({ length: numStops }, () => []);
  patterns.forEach((p, pIdx) => {
    p.stops.forEach((sIdx, pos) => {
      stopPatternsList[sIdx].push((pIdx << 12) | (pos & 0xfff));
    });
  });

  const stopPatternOffsets: number[] = [0];
  const stopPatterns: number[] = [];
  for (let s = 0; s < numStops; s++) {
    stopPatterns.push(...stopPatternsList[s]);
    stopPatternOffsets.push(stopPatterns.length);
  }
  const stopFlags = stopsMeta.map((s) => ((s.isRail ? 1 << 3 : 0) | (s.zone ?? 0)));

  const patternStopOffsets: number[] = [0];
  const patternStops: number[] = [];
  const patternTripOffsets: number[] = [0];
  const patternRouteUiIdx: number[] = [];

  const tripServiceMasks: bigint[] = [];
  const tripFirstDepSec: number[] = [];
  const tripStopTimeOffsets: number[] = [0];
  const tripPatternIdx: number[] = [];
  const stopTimesDelta: number[] = [];
  const rtPairs: Array<{ hash: bigint; idx: number }> = [];

  patterns.forEach((p, pIdx) => {
    patternStops.push(...p.stops);
    patternStopOffsets.push(patternStops.length);
    patternRouteUiIdx.push(p.routeIdx);

    const sortedTrips = [...p.trips].sort((a, b) => a.firstDepSec - b.firstDepSec);
    for (const tr of sortedTrips) {
      const tIdx = tripServiceMasks.length;
      tripServiceMasks.push(tr.mask);
      tripFirstDepSec.push(tr.firstDepSec);
      tripPatternIdx.push(pIdx);
      rtPairs.push({ hash: fnv1a64Signed(tr.id), idx: tIdx });
      for (const [arrD, depD] of tr.deltas) {
        stopTimesDelta.push(((depD & 0xffff) << 16) | (arrD & 0xffff));
      }
      tripStopTimeOffsets.push(stopTimesDelta.length);
    }
    patternTripOffsets.push(tripServiceMasks.length);
  });

  const numTrips = tripServiceMasks.length;
  const numStopTimes = stopTimesDelta.length;

  const transferAdj: Array<Array<[number, number]>> = Array.from({ length: numStops }, () => []);
  for (const [f, t, w] of transfers) {
    transferAdj[f].push([t, w]);
  }
  const transferOffsets: number[] = [0];
  const transferData: bigint[] = [];
  for (let s = 0; s < numStops; s++) {
    for (const [t, w] of transferAdj[s]) {
      transferData.push((BigInt(t) << 32n) | BigInt(w));
    }
    transferOffsets.push(transferData.length);
  }

  rtPairs.sort((a, b) => (a.hash < b.hash ? -1 : a.hash > b.hash ? 1 : 0));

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

  const offStops = buf.length;
  pushInt32(stopPatternOffsets);
  pushInt32(stopPatterns);
  pushInt32(stopFlags);
  padTo8(buf);

  const offPatterns = buf.length;
  pushInt32(patternStopOffsets);
  pushInt32(patternStops);
  pushInt32(patternTripOffsets);
  pushInt32(patternRouteUiIdx);
  padTo8(buf);

  const offTrips = buf.length;
  pushInt64(tripServiceMasks);
  pushInt32(tripFirstDepSec);
  pushInt32(tripStopTimeOffsets);
  pushInt32(tripPatternIdx);
  padTo8(buf);

  const offStopTimes = buf.length;
  pushUint32(stopTimesDelta);
  padTo8(buf);

  const offTransfers = buf.length;
  pushInt64(transferData);
  pushInt32(transferOffsets);
  padTo8(buf);

  const offRtLookup = buf.length;
  pushInt64(rtPairs.map((p) => p.hash));
  pushInt32(rtPairs.map((p) => p.idx));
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
  dv.setInt32(32, transferData.length, true);
  dv.setInt32(36, offStops, true);
  dv.setInt32(40, offPatterns, true);
  dv.setInt32(44, offTrips, true);
  dv.setInt32(48, offStopTimes, true);
  dv.setInt32(52, offTransfers, true);
  dv.setInt32(56, offRtLookup, true);
  dv.setUint32(60, totalSize, true);
  dv.setUint32(12, computePyrtCrc32(ab), true);

  const reader = PyrtBinaryReader.open(ab, { todayEpochDay: baseEpochDay, allowFutureStart: true });
  const searchIndex: WebSearchIndex = {
    stops: stopsMeta.map((s) => [s.id, s.name, s.id, s.lat, s.lon, '']),
    streets: [],
    routes: routesMeta,
  };
  return { reader, searchIndex };
}

describe('RaptorWebEngine', () => {
  const baseDay = 20790;
  const stopsMeta = [
    { id: 'S0', name: 'Górczyn PKM', lat: 52.382, lon: 16.875 },
    { id: 'S1', name: 'Rondo Kaponiera', lat: 52.407, lon: 16.913 },
    { id: 'S2', name: 'Rondo Rataje', lat: 52.396, lon: 16.946 },
    { id: 'S3', name: 'Franowo', lat: 52.384, lon: 16.995 },
  ];
  const routesMeta: Array<[string, number, string]> = [
    ['14', 0, 'Os. Sobieskiego'],
    ['5', 0, 'Górczyn'],
    ['18', 0, 'Franowo'],
  ];

  it('finds direct trip and 1-transfer trip', () => {
    const slot = buildTestSlot(
      baseDay,
      stopsMeta,
      routesMeta,
      [
        // Line 14: S0 -> S1 at 08:00 -> 08:15
        {
          routeIdx: 0,
          stops: [0, 1],
          trips: [{ id: 'T14', mask: 1n, firstDepSec: 28800, deltas: [[0, 0], [900, 900]] }],
        },
        // Line 18: S1 -> S2 -> S3 at 08:20 -> 08:30 -> 08:42
        {
          routeIdx: 2,
          stops: [1, 2, 3],
          trips: [{ id: 'T18', mask: 1n, firstDepSec: 30000, deltas: [[0, 0], [600, 600], [1320, 1320]] }],
        },
      ]
    );
    const dual = new DualSlotSchedule(slot, null);

    // Direct: S0 -> S1
    const direct = searchWebRoutes(dual, {
      from: { name: 'Górczyn PKM', lat: 52.382, lon: 16.875, stopIdx: 0 },
      to: { name: 'Rondo Kaponiera', lat: 52.407, lon: 16.913, stopIdx: 1 },
      searchEpochDay: baseDay,
      timeSec: 28500,
    });
    expect(direct.journeys.length).toBeGreaterThan(0);
    expect(direct.journeys[0].transferCount).toBe(0);
    expect(direct.journeys[0].legs[0].kind).toBe('transit');
    if (direct.journeys[0].legs[0].kind === 'transit') {
      expect(direct.journeys[0].legs[0].routeShortName).toBe('14');
    }

    // Transfer: S0 -> S3 via S1
    const xfer = searchWebRoutes(dual, {
      from: { name: 'Górczyn PKM', lat: 52.382, lon: 16.875, stopIdx: 0 },
      to: { name: 'Franowo', lat: 52.384, lon: 16.995, stopIdx: 3 },
      searchEpochDay: baseDay,
      timeSec: 28500,
    });
    expect(xfer.journeys.length).toBeGreaterThan(0);
    expect(xfer.journeys[0].transferCount).toBe(1);
    const transitLegs = xfer.journeys[0].legs.filter((l) => l.kind === 'transit');
    expect(transitLegs.map((l) => l.routeShortName)).toEqual(['14', '18']);
  });

  it('supports midnight crossing across prev (today) and current (tomorrow) slots', () => {
    // prev covers baseDay (today): Line 14 departs 23:50 (85800) -> S1 at 24:05 (86700)
    const prevSlot = buildTestSlot(baseDay, stopsMeta, routesMeta, [
      {
        routeIdx: 0,
        stops: [0, 1],
        trips: [{ id: 'T_MID', mask: 1n, firstDepSec: 85800, deltas: [[0, 0], [900, 900]] }],
      },
    ]);
    // current covers baseDay + 1 (tomorrow): Line 18 departs 00:20 (1200) -> S3 at 00:40 (2400)
    const curSlot = buildTestSlot(baseDay + 1, stopsMeta, routesMeta, [
      {
        routeIdx: 2,
        stops: [1, 3],
        trips: [{ id: 'T_NEXT', mask: 1n, firstDepSec: 1200, deltas: [[0, 0], [1200, 1200]] }],
      },
    ]);

    const dual = new DualSlotSchedule(curSlot, prevSlot);

    // Search at 23:45 on baseDay -> finds 23:50 on prevSlot
    const lateRes = searchWebRoutes(dual, {
      from: { name: 'Górczyn PKM', lat: 52.382, lon: 16.875, stopIdx: 0 },
      to: { name: 'Rondo Kaponiera', lat: 52.407, lon: 16.913, stopIdx: 1 },
      searchEpochDay: baseDay,
      timeSec: 23 * 3600 + 45 * 60,
    });
    expect(lateRes.journeys.length).toBeGreaterThan(0);
    expect(lateRes.journeys[0].arrivalTimeSec).toBe(86700); // 24:05

    // Search at 23:55 on baseDay -> finds tomorrow's 00:20 (87600s shifted) on curSlot
    const nextDayRes = searchWebRoutes(dual, {
      from: { name: 'Rondo Kaponiera', lat: 52.407, lon: 16.913, stopIdx: 1 },
      to: { name: 'Franowo', lat: 52.384, lon: 16.995, stopIdx: 3 },
      searchEpochDay: baseDay,
      timeSec: 23 * 3600 + 55 * 60,
    });
    expect(nextDayRes.journeys.length).toBeGreaterThan(0);
    expect(nextDayRes.journeys[0].departureTimeSec).toBe(86400 + 1200);
  });

  it('supports Via intermediate waypoint search with 2-minute buffer', () => {
    const slot = buildTestSlot(baseDay, stopsMeta, routesMeta, [
      {
        routeIdx: 0,
        stops: [0, 1, 3], // Direct 14: S0 -> S1 (08:10) -> S3 (08:30)
        trips: [{ id: 'T14_DIR', mask: 1n, firstDepSec: 28800, deltas: [[0, 0], [600, 600], [1800, 1800]] }],
      },
      {
        routeIdx: 1,
        stops: [0, 2], // Line 5: S0 -> S2 (08:12)
        trips: [{ id: 'T5', mask: 1n, firstDepSec: 28800, deltas: [[0, 0], [720, 720]] }],
      },
      {
        routeIdx: 2,
        stops: [2, 3], // Line 18: S2 (08:15) -> S3 (08:28)
        trips: [{ id: 'T18_VIA', mask: 1n, firstDepSec: 29700, deltas: [[0, 0], [780, 780]] }],
      },
    ]);
    const dual = new DualSlotSchedule(slot, null);

    const viaRes = searchWebRoutes(dual, {
      from: { name: 'Górczyn PKM', lat: 52.382, lon: 16.875, stopIdx: 0 },
      via: { name: 'Rondo Rataje', lat: 52.396, lon: 16.946, stopIdx: 2 },
      to: { name: 'Franowo', lat: 52.384, lon: 16.995, stopIdx: 3 },
      searchEpochDay: baseDay,
      timeSec: 28700,
    });

    expect(viaRes.journeys.length).toBeGreaterThan(0);
    const lines = viaRes.journeys[0].legs
      .filter((l) => l.kind === 'transit')
      .map((l) => l.routeShortName);
    expect(lines).toEqual(['5', '18']);
  });
});
