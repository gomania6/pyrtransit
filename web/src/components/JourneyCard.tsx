import type { Lang } from '../i18n';
import { t } from '../i18n';
import type { TransitLeg, WebJourney } from '../engine/RaptorWebEngine';
import { calculateTicketForLegs, formatPln } from '../engine/ZtmTicketCalculator';
import { formatDurationMin, formatTimeSec } from '../engine/timeFormat';

interface JourneyCardProps {
  journey: WebJourney;
  lang: Lang;
  isUlgowy: boolean;
  onSelect: () => void;
}

export function JourneyCard({ journey, lang, isUlgowy, onSelect }: JourneyCardProps) {
  const transitLegs = journey.legs.filter((l): l is TransitLeg => l.kind === 'transit');
  const ticket = calculateTicketForLegs(journey.legs, isUlgowy);
  const durMin = formatDurationMin(journey.durationSec);

  const priceLabel = ticket.hasZtmLegs
    ? `${ticket.cheapestChoice === 'PEKA_TPORTMONETKA' ? 'PEKA' : `${ticket.recommendedTimeTicket.maxMinutes}m`} ${formatPln(ticket.bestPricePln)}`
    : ticket.hasRailLeg
    ? 'KW / PR'
    : '';

  return (
    <button type="button" class="journey-card" onClick={onSelect}>
      <div class="jc-top">
        <span class="jc-times">
          {formatTimeSec(journey.departureTimeSec)} → {formatTimeSec(journey.arrivalTimeSec)}
        </span>
        <span class="jc-dur">
          {durMin} {t(lang, 'minShort')}
        </span>
      </div>

      <div class="jc-lines">
        {transitLegs.map((leg, i) => (
          <span key={`${leg.routeShortName}-${i}`} class="jc-line-wrap">
            {i > 0 && <span class="jc-arrow">→</span>}
            <span class={`line-badge ${leg.isRail ? 'rail' : leg.routeType === 0 ? 'tram' : 'bus'}`}>
              {leg.routeShortName}
            </span>
          </span>
        ))}
      </div>

      <div class="jc-bottom">
        <span>
          {journey.transferCount === 0
            ? t(lang, 'directLabel')
            : `${journey.transferCount} ${t(lang, 'transfersShort')}`}
          {journey.totalWalkSec >= 60
            ? ` • ${t(lang, 'walkLabel')} ${formatDurationMin(journey.totalWalkSec)} ${t(lang, 'minShort')}`
            : ''}
        </span>
        {priceLabel && <span class="jc-price">{priceLabel}</span>}
      </div>
    </button>
  );
}
