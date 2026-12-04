import { describe, it, expect } from 'vitest';
import type { TransitLeg, RouteStop } from '../src/engine/RaptorWebEngine';
import {
  calculatePekaCostPln,
  calculateTicketForLegs,
} from '../src/engine/ZtmTicketCalculator';

function makeStop(name: string, zoneId: 'A' | 'B' | 'C' | 'D' = 'A', timeSec = 0, isRail = false): RouteStop {
  return {
    stopIdx: 0,
    stopId: name,
    name,
    lat: 52.4,
    lon: 16.9,
    zoneId,
    isRail,
    timeSec,
  };
}

function makeTransitLeg(
  line: string,
  startSec: number,
  endSec: number,
  stopsPassed: number,
  zone: 'A' | 'B' | 'C' | 'D' = 'A',
  routeType = 0
): TransitLeg {
  const b = makeStop('Start', zone, startSec, routeType === 2);
  const a = makeStop('End', zone, endSec, routeType === 2);
  return {
    kind: 'transit',
    routeShortName: line,
    routeType,
    headsign: 'Test',
    isRail: routeType === 2,
    startTimeSec: startSec,
    endTimeSec: endSec,
    boardingStop: b,
    alightingStop: a,
    stops: [b, a],
    stopsPassed,
  };
}

describe('ZtmTicketCalculator', () => {
  it('continues PEKA tPortmonetka degressive tariff when transfer <= 20 min', () => {
    // 3 stops + 3 stops with 10 min transfer = 6 stops continuous (0.86 + 0.72*2 + 0.48*2 + 0.22 = 3.48)
    const leg1 = makeTransitLeg('14', 36000, 36300, 3);
    const leg2 = makeTransitLeg('18', 36900, 37200, 3); // 10 min gap
    const rec = calculateTicketForLegs([leg1, leg2], false);

    expect(rec.pekaStopGroups).toEqual([6]);
    expect(rec.pekaCostPln).toBe(calculatePekaCostPln(6, false));
    expect(rec.pekaCostPln).toBe(3.48);
    expect(rec.recommendedTimeTicket.id).toBe('t45'); // 20 min pure + 5 min buffer = 25 min -> 45 min ticket (7.00 zł)
    expect(rec.cheapestChoice).toBe('PEKA_TPORTMONETKA');
  });

  it('resets PEKA tPortmonetka counter when transfer > 20 min', () => {
    const leg1 = makeTransitLeg('14', 36000, 36300, 2); // 0.86 + 0.72 = 1.58
    const leg2 = makeTransitLeg('18', 37600, 37900, 2); // 21m 40s gap -> new chain: 1.58
    const rec = calculateTicketForLegs([leg1, leg2], false);

    expect(rec.pekaStopGroups).toEqual([2, 2]);
    expect(rec.pekaCostPln).toBe(3.16);
  });

  it('applies Ulgowy 50% discount and +5 min safety buffer for time tickets', () => {
    // 12 min pure + 5 min buffer = 17 min -> recommends 45 min (7.00 -> 3.50 ulgowy)
    const leg = makeTransitLeg('163', 36000, 36720, 8);
    const rec = calculateTicketForLegs([leg], true);

    expect(rec.pureDurationMinutes).toBe(12);
    expect(rec.totalEstimatedMinutes).toBe(17);
    expect(rec.recommendedTimeTicket.id).toBe('t45');
    expect(rec.recommendedTimeTicketPricePln).toBe(3.5);
  });

  it('flags KW/POLREGIO rail legs separately from ZTM fares', () => {
    const railLeg = makeTransitLeg('KW', 36000, 36900, 3, 'A', 2);
    const rec = calculateTicketForLegs([railLeg], false);

    expect(rec.hasRailLeg).toBe(true);
    expect(rec.hasZtmLegs).toBe(false);
    expect(rec.pekaCostPln).toBe(0);
  });
});
