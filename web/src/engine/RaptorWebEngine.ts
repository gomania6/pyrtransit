import type { WebSearchIndex } from '../data/IndexedDbStore';
import { PyrtBinaryReader } from '../data/PyrtBinaryReader';

const INF = 0x3fffffff;
const MAX_ROUNDS = 4; // up to 3 transfers
const WALK_SPEED_MPS = 1.15;
const MAX_WALK_METERS = 800;
const MAX_RAIL_WALK_METERS = 1100;
const CLUSTER_WALK_METERS = 350;
const RAIL_CLUSTER_WALK_METERS = 700;
const VIA_TRANSFER_BUFFER_SEC = 120; // 2 minutes

export interface SearchPoint {
  name: string;
  lat: number;
  lon: number;
  stopIdx?: number;
}

export interface RouteStop {
  stopIdx: number;
  stopId: string;
  name: string;
  lat: number;
  lon: number;
  zoneId: 'A' | 'B' | 'C' | 'D';
  isRail: boolean;
  timeSec: number;
}

export interface WalkLeg {
  kind: 'walk';
  fromName: string;
  toName: string;
  fromLat: number;
  fromLon: number;
  toLat: number;
  toLon: number;
  startTimeSec: number;
  endTimeSec: number;
  durationSec: number;
  distanceMeters: number;
}

export interface TransitLeg {
  kind: 'transit';
  routeShortName: string;
  routeType: number;
  headsign: string;
  isRail: boolean;
  startTimeSec: number;
  endTimeSec: number;
  boardingStop: RouteStop;
  alightingStop: RouteStop;
  stops: RouteStop[];
  stopsPassed: number;
}

export type JourneyLeg = WalkLeg | TransitLeg;

export interface WebJourney {
  legs: JourneyLeg[];
  departureTimeSec: number;
  arrivalTimeSec: number;
  durationSec: number;
  transferCount: number;
  totalWalkSec: number;
  score: number;
}

export interface ScheduleSlotData {
  reader: PyrtBinaryReader;
  searchIndex: WebSearchIndex;
}

export class DualSlotSchedule {
  constructor(
    readonly current: ScheduleSlotData | null,
    readonly prev: ScheduleSlotData | null
  ) {}

  pickSlotForEpochDay(epochDay: number): ScheduleSlotData | null {
    if (this.current && this.current.reader.hasServiceForEpochDay(epochDay)) {
      return this.current;
    }
    if (this.prev && this.prev.reader.hasServiceForEpochDay(epochDay)) {
      return this.prev;
    }
    if (this.current && this.current.reader.dayOffsetForEpochDay(epochDay) >= 0) {
      return this.current;
    }
    return this.prev ?? this.current;
  }
}

export interface SearchOptions {
  from: SearchPoint;
  to: SearchPoint;
  via?: SearchPoint | null;
  searchEpochDay: number;
  timeSec: number;
  timeMode?: 'depart' | 'arrive';
  maxResults?: number;
}

export interface SearchResult {
  journeys: WebJourney[];
  computeTimeMs: number;
}

interface NearbyStop {
  stopIdx: number;
  walkSec: number;
  distanceMeters: number;
}

interface ParentStep {
  kind: 'transit' | 'walk';
  prevStopIdx: number;
  prevRound: number;
  tripIdx: number;
  boardStopIdx: number;
  boardPos: number;
  alightPos: number;
  walkSec: number;
}

export function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371000;
  const toRad = Math.PI / 180;
  const dLat = (lat2 - lat1) * toRad;
  const dLon = (lon2 - lon1) * toRad;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(lat1 * toRad) * Math.cos(lat2 * toRad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function findNearbyStops(point: SearchPoint, slot: ScheduleSlotData): NearbyStop[] {
  const { reader, searchIndex } = slot;
  const stops = searchIndex.stops;
  const result: NearbyStop[] = [];
  const isStopPoint = point.stopIdx !== undefined && point.stopIdx >= 0 && point.stopIdx < reader.numStops;

  if (isStopPoint) {
    result.push({ stopIdx: point.stopIdx!, walkSec: 0, distanceMeters: 0 });
  }

  for (let i = 0; i < stops.length && i < reader.numStops; i++) {
    if (isStopPoint && i === point.stopIdx) continue;
    const [, , , lat, lon] = stops[i];
    const isRail = reader.stopIsRail(i);
    const maxDist = isStopPoint
      ? isRail
        ? RAIL_CLUSTER_WALK_METERS
        : CLUSTER_WALK_METERS
      : isRail
      ? MAX_RAIL_WALK_METERS
      : MAX_WALK_METERS;

    const straight = haversineMeters(point.lat, point.lon, lat, lon);
    if (straight <= maxDist) {
      const dist = straight > 35 ? Math.round(straight * 1.18) : Math.round(straight);
      const walkSec = dist <= 10 ? 0 : Math.max(15, Math.ceil(dist / WALK_SPEED_MPS));
      result.push({ stopIdx: i, walkSec, distanceMeters: dist });
    }
  }

  result.sort((a, b) => a.walkSec - b.walkSec);
  return result.slice(0, 24);
}

function findEarliestActiveTrip(
  reader: PyrtBinaryReader,
  patternIdx: number,
  boardPos: number,
  minDepSec: number,
  dayOffset: number
): number {
  const tStart = reader.patternTripStart(patternIdx);
  const tEnd = reader.patternTripEnd(patternIdx);
  if (tStart >= tEnd) return -1;

  // Binary search by tripFirstDepartureSec as lower bound, then scan forward
  let lo = tStart;
  let hi = tEnd - 1;
  // Since tripFirstDepartureSec <= tripDepartureSec(t, boardPos), we can only skip trips
  // whose last stop is still before minDepSec, or simply start at 0 when pattern is small.
  // For large patterns, binary search by tripFirstDepartureSec >= minDepSec - 10800 (3h max trip duration).
  const minFirstDep = minDepSec - 10800;
  while (lo < hi) {
    const mid = (lo + hi) >>> 1;
    if (reader.tripFirstDepartureSec(mid) < minFirstDep) {
      lo = mid + 1;
    } else {
      hi = mid;
    }
  }

  for (let t = lo; t < tEnd; t++) {
    if (!reader.isTripActiveOnDayOffset(t, dayOffset)) continue;
    const dep = reader.tripDepartureSec(t, boardPos);
    if (dep >= minDepSec) {
      return t;
    }
  }
  return -1;
}

function buildRouteStop(slot: ScheduleSlotData, stopIdx: number, timeSec: number): RouteStop {
  const [stopId, name, , lat, lon] = slot.searchIndex.stops[stopIdx] ?? ['', `#${stopIdx}`, '', 0, 0, ''];
  return {
    stopIdx,
    stopId,
    name,
    lat,
    lon,
    zoneId: slot.reader.stopZone(stopIdx),
    isRail: slot.reader.stopIsRail(stopIdx),
    timeSec,
  };
}

function buildTransitLeg(
  slot: ScheduleSlotData,
  tripIdx: number,
  boardPos: number,
  alightPos: number,
  timeShiftSec: number
): TransitLeg {
  const { reader, searchIndex } = slot;
  const patternIdx = reader.tripPatternIdx(tripIdx);
  const routeUiIdx = reader.patternRouteUiIdx(patternIdx);
  const routeMeta = searchIndex.routes?.[routeUiIdx];
  const shortName = routeMeta?.[0] ?? `#${routeUiIdx}`;
  const routeType = routeMeta?.[1] ?? 3;
  const headsign = routeMeta?.[2] ?? '';

  const stops: RouteStop[] = [];
  for (let p = boardPos; p <= alightPos; p++) {
    const sIdx = reader.patternStopAt(patternIdx, p);
    const tSec =
      (p === boardPos ? reader.tripDepartureSec(tripIdx, p) : reader.tripArrivalSec(tripIdx, p)) +
      timeShiftSec;
    stops.push(buildRouteStop(slot, sIdx, tSec));
  }

  const boardingStop = stops[0];
  const alightingStop = stops[stops.length - 1];
  const isRail = routeType === 2 || boardingStop.isRail || alightingStop.isRail;

  return {
    kind: 'transit',
    routeShortName: shortName,
    routeType,
    headsign,
    isRail,
    startTimeSec: boardingStop.timeSec,
    endTimeSec: alightingStop.timeSec,
    boardingStop,
    alightingStop,
    stops,
    stopsPassed: Math.max(1, alightPos - boardPos),
  };
}

function computeScore(legs: JourneyLeg[]): {
  durationSec: number;
  transferCount: number;
  totalWalkSec: number;
  score: number;
} {
  if (legs.length === 0) {
    return { durationSec: 0, transferCount: 0, totalWalkSec: 0, score: 0 };
  }
  const dep = legs[0].startTimeSec;
  const arr = legs[legs.length - 1].endTimeSec;
  const durationSec = Math.max(0, arr - dep);
  const transitCount = legs.filter((l) => l.kind === 'transit').length;
  const transferCount = Math.max(0, transitCount - 1);
  const totalWalkSec = legs.reduce((acc, l) => acc + (l.kind === 'walk' ? l.durationSec : 0), 0);

  const score =
    durationSec / 60 + 0.8 * (totalWalkSec / 60) + 6.0 * transferCount;

  return { durationSec, transferCount, totalWalkSec, score };
}

function runSingleRaptor(
  slot: ScheduleSlotData,
  dayOffset: number,
  from: SearchPoint,
  to: SearchPoint,
  originStops: NearbyStop[],
  targetStopsMap: Map<number, NearbyStop>,
  departureTimeSec: number,
  timeShiftSec: number
): WebJourney[] {
  const { reader, searchIndex } = slot;
  const numStops = reader.numStops;
  if (numStops === 0 || originStops.length === 0 || targetStopsMap.size === 0) return [];

  const localDepSec = departureTimeSec - timeShiftSec;
  const bestArr = new Int32Array(numStops).fill(INF);
  const roundArr: Int32Array[] = Array.from({ length: MAX_ROUNDS + 1 }, () =>
    new Int32Array(numStops).fill(INF)
  );
  const parents: Array<Map<number, ParentStep>> = Array.from({ length: MAX_ROUNDS + 1 }, () => new Map());
  const originMap = new Map<number, NearbyStop>();

  let marked = new Set<number>();
  for (const o of originStops) {
    const arr = localDepSec + o.walkSec;
    if (arr < bestArr[o.stopIdx]) {
      bestArr[o.stopIdx] = arr;
      roundArr[0][o.stopIdx] = arr;
      originMap.set(o.stopIdx, o);
      marked.add(o.stopIdx);
    }
  }

  let bestTargetArr = INF;
  const journeys: WebJourney[] = [];

  for (let round = 1; round <= MAX_ROUNDS; round++) {
    if (marked.size === 0) break;

    const prevArr = roundArr[round - 1];
    const curArr = roundArr[round];
    const curParents = parents[round];

    // 1. Collect patterns passing through marked stops, keeping earliest board position
    const queue = new Map<number, number>();
    for (const sIdx of marked) {
      const pStart = reader.stopPatternStart(sIdx);
      const pEnd = reader.stopPatternEnd(sIdx);
      for (let k = pStart; k < pEnd; k++) {
        const packed = reader.stopPatternPacked(k);
        const patIdx = PyrtBinaryReader.unpackPatternIdx(packed);
        const pos = PyrtBinaryReader.unpackStopSeq(packed);
        const existing = queue.get(patIdx);
        if (existing === undefined || pos < existing) {
          queue.set(patIdx, pos);
        }
      }
    }

    const nextMarked = new Set<number>();

    // 2. Scan each pattern
    for (const [patIdx, startPos] of queue.entries()) {
      const stopCount = reader.patternStopCount(patIdx);
      let activeTrip = -1;
      let boardStopIdx = -1;
      let boardPos = -1;

      for (let pos = startPos; pos < stopCount; pos++) {
        const sIdx = reader.patternStopAt(patIdx, pos);

        if (activeTrip >= 0) {
          const arrSec = reader.tripArrivalSec(activeTrip, pos);
          if (arrSec < bestArr[sIdx] && arrSec < bestTargetArr) {
            bestArr[sIdx] = arrSec;
            curArr[sIdx] = arrSec;
            curParents.set(sIdx, {
              kind: 'transit',
              prevStopIdx: boardStopIdx,
              prevRound: round - 1,
              tripIdx: activeTrip,
              boardStopIdx,
              boardPos,
              alightPos: pos,
              walkSec: 0,
            });
            nextMarked.add(sIdx);

            const targetWalk = targetStopsMap.get(sIdx);
            if (targetWalk && arrSec + targetWalk.walkSec < bestTargetArr) {
              bestTargetArr = arrSec + targetWalk.walkSec;
            }
          }
        }

        const prevStopTime = prevArr[sIdx];
        if (prevStopTime < INF) {
          if (activeTrip < 0 || prevStopTime <= reader.tripDepartureSec(activeTrip, pos)) {
            const candidate = findEarliestActiveTrip(reader, patIdx, pos, prevStopTime, dayOffset);
            if (
              candidate >= 0 &&
              (activeTrip < 0 ||
                reader.tripDepartureSec(candidate, pos) < reader.tripDepartureSec(activeTrip, pos))
            ) {
              activeTrip = candidate;
              boardStopIdx = sIdx;
              boardPos = pos;
            }
          }
        }
      }
    }

    // 3. Relax footpaths
    const walkMarked = new Set<number>();
    for (const sIdx of nextMarked) {
      const baseTime = curArr[sIdx];
      const tStart = reader.transferStart(sIdx);
      const tEnd = reader.transferEnd(sIdx);
      for (let k = tStart; k < tEnd; k++) {
        const target = reader.transferTargetStop(k);
        const walkSec = reader.transferWalkSec(k);
        if (walkSec > 900) continue;
        const newArr = baseTime + walkSec;
        if (newArr < bestArr[target] && newArr < bestTargetArr) {
          bestArr[target] = newArr;
          curArr[target] = newArr;
          curParents.set(target, {
            kind: 'walk',
            prevStopIdx: sIdx,
            prevRound: round,
            tripIdx: -1,
            boardStopIdx: -1,
            boardPos: -1,
            alightPos: -1,
            walkSec,
          });
          walkMarked.add(target);
        }
      }
    }

    for (const sIdx of walkMarked) nextMarked.add(sIdx);

    // 4. Reconstruct journeys reaching any target stop in this round
    for (const [tStopIdx, targetWalk] of targetStopsMap.entries()) {
      const arrAtStop = curArr[tStopIdx];
      if (arrAtStop >= INF) continue;

      const legsRev: JourneyLeg[] = [];
      if (targetWalk.walkSec > 0) {
        const [, stopName, , sLat, sLon] = searchIndex.stops[tStopIdx];
        legsRev.push({
          kind: 'walk',
          fromName: stopName,
          toName: to.name,
          fromLat: sLat,
          fromLon: sLon,
          toLat: to.lat,
          toLon: to.lon,
          startTimeSec: arrAtStop + timeShiftSec,
          endTimeSec: arrAtStop + targetWalk.walkSec + timeShiftSec,
          durationSec: targetWalk.walkSec,
          distanceMeters: targetWalk.distanceMeters,
        });
      }

      let curStop = tStopIdx;
      let curR = round;
      let valid = true;
      let guard = 0;
      while (curR > 0 && guard++ < 16) {
        const step = parents[curR].get(curStop);
        if (!step) {
          valid = false;
          break;
        }
        if (step.kind === 'walk') {
          const [, fromN, , fLat, fLon] = searchIndex.stops[step.prevStopIdx];
          const [, toN, , tLat, tLon] = searchIndex.stops[curStop];
          const endS = roundArr[curR][curStop] + timeShiftSec;
          legsRev.push({
            kind: 'walk',
            fromName: fromN,
            toName: toN,
            fromLat: fLat,
            fromLon: fLon,
            toLat: tLat,
            toLon: tLon,
            startTimeSec: endS - step.walkSec,
            endTimeSec: endS,
            durationSec: step.walkSec,
            distanceMeters: Math.round(step.walkSec * WALK_SPEED_MPS),
          });
          curStop = step.prevStopIdx;
        } else {
          legsRev.push(buildTransitLeg(slot, step.tripIdx, step.boardPos, step.alightPos, timeShiftSec));
          curStop = step.boardStopIdx;
          curR = step.prevRound;
        }
      }

      if (!valid) continue;

      const orig = originMap.get(curStop);
      if (!orig) continue;
      if (orig.walkSec > 0) {
        const [, stopName, , sLat, sLon] = searchIndex.stops[curStop];
        legsRev.push({
          kind: 'walk',
          fromName: from.name,
          toName: stopName,
          fromLat: from.lat,
          fromLon: from.lon,
          toLat: sLat,
          toLon: sLon,
          startTimeSec: departureTimeSec,
          endTimeSec: departureTimeSec + orig.walkSec,
          durationSec: orig.walkSec,
          distanceMeters: orig.distanceMeters,
        });
      }

      const legs = legsRev.reverse();
      if (!legs.some((l) => l.kind === 'transit')) continue;
      const metrics = computeScore(legs);
      journeys.push({
        legs,
        departureTimeSec: legs[0].startTimeSec,
        arrivalTimeSec: legs[legs.length - 1].endTimeSec,
        ...metrics,
      });
    }

    marked = nextMarked;
  }

  return journeys;
}

function rankAndFilterJourneys(raw: WebJourney[], maxResults: number): WebJourney[] {
  if (raw.length === 0) return [];

  // Deduplicate by transit line chain + ~4 min departure bucket
  const byChain = new Map<string, WebJourney>();
  for (const j of raw) {
    const chain = j.legs
      .filter((l): l is TransitLeg => l.kind === 'transit')
      .map((l) => `${l.routeShortName}:${l.boardingStop.stopIdx}->${l.alightingStop.stopIdx}`)
      .join('|');
    const bucket = Math.round(j.departureTimeSec / 240);
    const key = `${chain}@${bucket}`;
    const existing = byChain.get(key);
    if (!existing || j.score < existing.score) {
      byChain.set(key, j);
    }
  }

  const candidates = Array.from(byChain.values());
  // Pareto filter: drop journeys strictly dominated in (arrival, transfers, walk)
  // when departing at the same time or later
  const nonDominated = candidates.filter((a) => {
    return !candidates.some(
      (b) =>
        b !== a &&
        b.departureTimeSec >= a.departureTimeSec &&
        b.arrivalTimeSec <= a.arrivalTimeSec &&
        b.transferCount <= a.transferCount &&
        b.totalWalkSec <= a.totalWalkSec &&
        (b.arrivalTimeSec < a.arrivalTimeSec ||
          b.transferCount < a.transferCount ||
          b.totalWalkSec < a.totalWalkSec ||
          b.departureTimeSec > a.departureTimeSec)
    );
  });

  nonDominated.sort((a, b) => a.score - b.score || a.arrivalTimeSec - b.arrivalTimeSec);
  return nonDominated.slice(0, maxResults);
}

function searchDirect(
  schedule: DualSlotSchedule,
  from: SearchPoint,
  to: SearchPoint,
  searchEpochDay: number,
  departureTimeSec: number,
  maxResults: number
): WebJourney[] {
  const all: WebJourney[] = [];
  const probeOffsets = [0, 360, 900, 1680]; // +0, +6m, +15m, +28m

  const runOnDay = (epochDay: number, timeShiftSec: number) => {
    const slot = schedule.pickSlotForEpochDay(epochDay);
    if (!slot) return;
    const dayOffset = slot.reader.dayOffsetForEpochDay(epochDay);
    if (dayOffset < 0 || dayOffset > 63) return;

    const originStops = findNearbyStops(from, slot);
    const targetList = findNearbyStops(to, slot);
    const targetMap = new Map<number, NearbyStop>();
    for (const t of targetList) targetMap.set(t.stopIdx, t);

    for (const delta of probeOffsets) {
      const res = runSingleRaptor(
        slot,
        dayOffset,
        from,
        to,
        originStops,
        targetMap,
        departureTimeSec + delta,
        timeShiftSec
      );
      all.push(...res);
    }
  };

  // Primary day
  runOnDay(searchEpochDay, 0);

  // Overnight 00:00–04:00: also check yesterday's 24:00+ trips (shifted -86400s)
  if (departureTimeSec < 4 * 3600) {
    runOnDay(searchEpochDay - 1, -86400);
  }

  // Late evening (>= 22:00): also check tomorrow's trips (shifted +86400s) for midnight crossing
  if (departureTimeSec >= 22 * 3600) {
    runOnDay(searchEpochDay + 1, 86400);
  }

  return rankAndFilterJourneys(all, maxResults);
}

export function searchWebRoutes(schedule: DualSlotSchedule, options: SearchOptions): SearchResult {
  const t0 = typeof performance !== 'undefined' ? performance.now() : Date.now();
  const maxResults = options.maxResults ?? 8;
  const timeMode = options.timeMode ?? 'depart';

  let results: WebJourney[] = [];

  if (options.via) {
    // Cascade search: From -> Via, then Via -> To with 2-min transfer buffer
    const leg1Options = searchDirect(
      schedule,
      options.from,
      options.via,
      options.searchEpochDay,
      timeMode === 'arrive' ? options.timeSec - 3600 : options.timeSec,
      4
    );
    const combined: WebJourney[] = [];
    for (const j1 of leg1Options) {
      const leg2Options = searchDirect(
        schedule,
        options.via,
        options.to,
        options.searchEpochDay,
        j1.arrivalTimeSec + VIA_TRANSFER_BUFFER_SEC,
        3
      );
      for (const j2 of leg2Options) {
        const legs = [...j1.legs, ...j2.legs];
        const metrics = computeScore(legs);
        combined.push({
          legs,
          departureTimeSec: legs[0].startTimeSec,
          arrivalTimeSec: legs[legs.length - 1].endTimeSec,
          ...metrics,
        });
      }
    }
    results = rankAndFilterJourneys(combined, maxResults);
  } else if (timeMode === 'arrive') {
    const candidates: WebJourney[] = [];
    for (const backSec of [4500, 3600, 2700, 1800, 900]) {
      const dep = options.timeSec - backSec;
      const found = searchDirect(schedule, options.from, options.to, options.searchEpochDay, dep, maxResults);
      for (const j of found) {
        if (j.arrivalTimeSec <= options.timeSec) {
          candidates.push(j);
        }
      }
    }
    results = rankAndFilterJourneys(candidates, maxResults);
    results.sort((a, b) => b.departureTimeSec - a.departureTimeSec || a.score - b.score);
  } else {
    results = searchDirect(
      schedule,
      options.from,
      options.to,
      options.searchEpochDay,
      options.timeSec,
      maxResults
    );
  }

  const t1 = typeof performance !== 'undefined' ? performance.now() : Date.now();
  return {
    journeys: results,
    computeTimeMs: Math.max(1, Math.round(t1 - t0)),
  };
}
