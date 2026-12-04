import type { JourneyLeg, TransitLeg } from './RaptorWebEngine';

export interface TimeTicketOption {
  id: 't15' | 't45' | 't90' | 't24h';
  maxMinutes: number;
  pricePln: number;
  pricePlnZonesAbcd: number;
}

export const TIME_TICKETS: readonly TimeTicketOption[] = [
  { id: 't15', maxMinutes: 15, pricePln: 5.0, pricePlnZonesAbcd: 5.0 },
  { id: 't45', maxMinutes: 45, pricePln: 7.0, pricePlnZonesAbcd: 7.0 },
  { id: 't90', maxMinutes: 90, pricePln: 9.0, pricePlnZonesAbcd: 9.0 },
  { id: 't24h', maxMinutes: 24 * 60, pricePln: 18.0, pricePlnZonesAbcd: 24.0 },
];

export const SAFETY_BUFFER_MINUTES = 5;
export const PEKA_MAX_CAP_NORMAL_PLN = 18.0;
export const PEKA_MAX_CAP_ULGOWY_PLN = 9.0;
export const PEKA_MAX_TRANSFER_WINDOW_SEC = 20 * 60;
export const PEKA_MAX_CONTINUOUS_TRANSFERS = 3;

const PEKA_STOP_TIERS: ReadonlyArray<{ upTo: number; price: number }> = [
  { upTo: 1, price: 0.86 },
  { upTo: 3, price: 0.72 },
  { upTo: 5, price: 0.48 },
  { upTo: 7, price: 0.22 },
  { upTo: 20, price: 0.1 },
  { upTo: Number.MAX_SAFE_INTEGER, price: 0.06 },
];

export function timeTicketPrice(
  ticket: TimeTicketOption,
  isUlgowy: boolean,
  requiresAbcdZones: boolean
): number {
  const base = requiresAbcdZones ? ticket.pricePlnZonesAbcd : ticket.pricePln;
  return isUlgowy ? Math.round(base * 50) / 100 : base;
}

export function calculatePekaCostPln(totalStops: number, isUlgowy = false): number {
  if (totalStops <= 0) return 0;
  let cost = 0;
  for (let s = 1; s <= totalStops; s++) {
    const tier = PEKA_STOP_TIERS.find((t) => s <= t.upTo)!;
    cost += tier.price;
  }
  const adjusted = isUlgowy ? cost * 0.5 : cost;
  const cap = isUlgowy ? PEKA_MAX_CAP_ULGOWY_PLN : PEKA_MAX_CAP_NORMAL_PLN;
  return Math.round(Math.min(adjusted, cap) * 100) / 100;
}

export function calculatePekaCostForGroupsPln(stopGroups: number[], isUlgowy = false): number {
  if (stopGroups.length === 0) return 0;
  let sum = 0;
  for (const stops of stopGroups) {
    sum += calculatePekaCostPln(stops, isUlgowy);
  }
  const cap = isUlgowy ? PEKA_MAX_CAP_ULGOWY_PLN : PEKA_MAX_CAP_NORMAL_PLN;
  return Math.round(Math.min(sum, cap) * 100) / 100;
}

export function isRailTransitLeg(leg: TransitLeg): boolean {
  if (leg.isRail || leg.routeType === 2 || (leg.routeType >= 100 && leg.routeType <= 117)) {
    return true;
  }
  const line = leg.routeShortName.trim().toUpperCase();
  return (
    line.startsWith('PKM') ||
    line.startsWith('KW') ||
    line.startsWith('PR') ||
    line.startsWith('REG') ||
    line.startsWith('IC') ||
    line.startsWith('TLK') ||
    line.includes('POLREGIO') ||
    line.includes('PKP')
  );
}

export type CheapestTicketChoice = 'PEKA_TPORTMONETKA' | 'TIME_TICKET' | 'EQUAL';

export interface TicketRecommendation {
  pureDurationMinutes: number;
  bufferMinutes: number;
  totalEstimatedMinutes: number;
  recommendedTimeTicket: TimeTicketOption;
  recommendedTimeTicketPricePln: number;
  totalStopsPassed: number;
  pekaCostPln: number;
  pekaStopGroups: number[];
  cheapestChoice: CheapestTicketChoice;
  bestPricePln: number;
  savingsPln: number;
  zones: string[];
  isUlgowy: boolean;
  hasRailLeg: boolean;
  hasZtmLegs: boolean;
}

export function calculateTicketForLegs(legs: JourneyLeg[], isUlgowy = false): TicketRecommendation {
  const transitLegs = legs.filter((l): l is TransitLeg => l.kind === 'transit');
  const railLegs = transitLegs.filter(isRailTransitLeg);
  const ztmLegs = transitLegs.filter((l) => !isRailTransitLeg(l));
  const hasRailLeg = railLegs.length > 0;
  const hasZtmLegs = ztmLegs.length > 0;

  if (!hasZtmLegs) {
    return {
      pureDurationMinutes: 0,
      bufferMinutes: 0,
      totalEstimatedMinutes: 0,
      recommendedTimeTicket: TIME_TICKETS[0],
      recommendedTimeTicketPricePln: 0,
      totalStopsPassed: 0,
      pekaCostPln: 0,
      pekaStopGroups: [],
      cheapestChoice: 'TIME_TICKET',
      bestPricePln: 0,
      savingsPln: 0,
      zones: ['A'],
      isUlgowy,
      hasRailLeg,
      hasZtmLegs: false,
    };
  }

  const firstZtm = ztmLegs[0];
  const lastZtm = ztmLegs[ztmLegs.length - 1];
  const pureSec = Math.max(60, lastZtm.endTimeSec - firstZtm.startTimeSec);
  const pureDurationMinutes = Math.ceil(pureSec / 60);
  const bufferMinutes = SAFETY_BUFFER_MINUTES;
  const totalEstimatedMinutes = pureDurationMinutes + bufferMinutes;

  const zoneSet = new Set<string>();
  for (const leg of ztmLegs) {
    for (const s of leg.stops) {
      if (s.zoneId) zoneSet.add(s.zoneId);
    }
  }
  const zones = zoneSet.size > 0 ? Array.from(zoneSet).sort() : ['A'];
  const requiresAbcd = zones.some((z) => z !== 'A');

  const recommendedTimeTicket =
    TIME_TICKETS.find((t) => totalEstimatedMinutes <= t.maxMinutes) ??
    TIME_TICKETS[TIME_TICKETS.length - 1];
  const recommendedTimeTicketPricePln = timeTicketPrice(recommendedTimeTicket, isUlgowy, requiresAbcd);

  const totalStopsPassed = ztmLegs.reduce((sum, l) => sum + l.stopsPassed, 0);

  // PEKA tPortmonetka 20-minute transfer continuation (max 3 transfers per chain)
  const pekaStopGroups: number[] = [];
  let currentGroupStops = ztmLegs[0].stopsPassed;
  let transfersInGroup = 0;
  for (let i = 1; i < ztmLegs.length; i++) {
    const prev = ztmLegs[i - 1];
    const cur = ztmLegs[i];
    const gapSec = Math.max(0, cur.startTimeSec - prev.endTimeSec);
    if (gapSec <= PEKA_MAX_TRANSFER_WINDOW_SEC && transfersInGroup < PEKA_MAX_CONTINUOUS_TRANSFERS) {
      currentGroupStops += cur.stopsPassed;
      transfersInGroup++;
    } else {
      pekaStopGroups.push(currentGroupStops);
      currentGroupStops = cur.stopsPassed;
      transfersInGroup = 0;
    }
  }
  pekaStopGroups.push(currentGroupStops);

  const pekaCostPln = calculatePekaCostForGroupsPln(pekaStopGroups, isUlgowy);
  const diff = Math.round((recommendedTimeTicketPricePln - pekaCostPln) * 100) / 100;

  let cheapestChoice: CheapestTicketChoice = 'EQUAL';
  if (diff > 0.005) cheapestChoice = 'PEKA_TPORTMONETKA';
  else if (diff < -0.005) cheapestChoice = 'TIME_TICKET';

  return {
    pureDurationMinutes,
    bufferMinutes,
    totalEstimatedMinutes,
    recommendedTimeTicket,
    recommendedTimeTicketPricePln,
    totalStopsPassed,
    pekaCostPln,
    pekaStopGroups,
    cheapestChoice,
    bestPricePln: Math.min(pekaCostPln, recommendedTimeTicketPricePln),
    savingsPln: Math.round(Math.abs(diff) * 100) / 100,
    zones,
    isUlgowy,
    hasRailLeg,
    hasZtmLegs: true,
  };
}

export function formatPln(amount: number): string {
  return `${amount.toFixed(2)} zł`;
}
