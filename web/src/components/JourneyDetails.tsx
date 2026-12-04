import { useState } from 'preact/hooks';
import type { Lang } from '../i18n';
import { t } from '../i18n';
import type { WebJourney } from '../engine/RaptorWebEngine';
import { calculateTicketForLegs, formatPln } from '../engine/ZtmTicketCalculator';
import { formatDurationMin, formatTimeSec } from '../engine/timeFormat';

interface JourneyDetailsProps {
  journey: WebJourney;
  lang: Lang;
  isUlgowy: boolean;
  onBack: () => void;
  onShowMap: () => void;
  onShare: () => Promise<boolean>;
}

export function JourneyDetails({
  journey,
  lang,
  isUlgowy,
  onBack,
  onShowMap,
  onShare,
}: JourneyDetailsProps) {
  const [expandedStops, setExpandedStops] = useState<Record<number, boolean>>({});
  const [copied, setCopied] = useState(false);
  const ticket = calculateTicketForLegs(journey.legs, isUlgowy);

  const handleShareClick = async () => {
    const ok = await onShare();
    if (ok) {
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    }
  };

  return (
    <div class="details-wrap">
      <div class="details-actions">
        <button type="button" class="btn-ghost" onClick={onBack}>
          {t(lang, 'backToResults')}
        </button>
        <div class="details-right-actions">
          <button type="button" class="btn-ghost" onClick={handleShareClick}>
            {copied ? t(lang, 'linkCopied') : t(lang, 'shareRoute')}
          </button>
          <button type="button" class="btn-retry" onClick={onShowMap}>
            {t(lang, 'showOnMap')}
          </button>
        </div>
      </div>

      <div class="card details-summary">
        <div class="jc-top">
          <span class="jc-times">
            {formatTimeSec(journey.departureTimeSec)} → {formatTimeSec(journey.arrivalTimeSec)}
          </span>
          <span class="jc-dur">
            {formatDurationMin(journey.durationSec)} {t(lang, 'minShort')}
          </span>
        </div>
      </div>

      <div class="timeline">
        {journey.legs.map((leg, idx) => {
          if (leg.kind === 'walk') {
            return (
              <div key={`walk-${idx}`} class="tl-step walk">
                <div class="tl-time">{formatTimeSec(leg.startTimeSec)}</div>
                <div class="tl-body">
                  <div class="tl-title">
                    {t(lang, 'walkLabel')} {formatDurationMin(leg.durationSec)} {t(lang, 'minShort')} ({leg.distanceMeters} m)
                  </div>
                  <div class="tl-sub">
                    {leg.fromName} → {leg.toName}
                  </div>
                </div>
              </div>
            );
          }

          const isOpen = !!expandedStops[idx];
          const midStops = leg.stops.slice(1, -1);

          return (
            <div key={`tr-${idx}`} class="tl-step transit">
              <div class="tl-time">{formatTimeSec(leg.startTimeSec)}</div>
              <div class="tl-body">
                <div class="tl-head">
                  <span class={`line-badge ${leg.isRail ? 'rail' : leg.routeType === 0 ? 'tram' : 'bus'}`}>
                    {leg.routeShortName}
                  </span>
                  <span class="tl-headsign">{leg.headsign}</span>
                </div>
                <div class="tl-stop-row">
                  <strong>{leg.boardingStop.name}</strong>
                  <span>{formatTimeSec(leg.startTimeSec)}</span>
                </div>

                {midStops.length > 0 && (
                  <button
                    type="button"
                    class="tl-stops-toggle"
                    onClick={() => setExpandedStops((prev) => ({ ...prev, [idx]: !prev[idx] }))}
                  >
                    {leg.stopsPassed} {t(lang, 'stopsWord')} ({formatDurationMin(leg.endTimeSec - leg.startTimeSec)} {t(lang, 'minShort')}) {isOpen ? '▴' : '▾'}
                  </button>
                )}

                {isOpen && (
                  <div class="tl-mid-stops">
                    {midStops.map((s, sIdx) => (
                      <div key={`${s.stopIdx}-${sIdx}`} class="tl-mid-row">
                        <span>{s.name}</span>
                        <span>{formatTimeSec(s.timeSec)}</span>
                      </div>
                    ))}
                  </div>
                )}

                <div class="tl-stop-row">
                  <strong>{leg.alightingStop.name}</strong>
                  <span>{formatTimeSec(leg.endTimeSec)}</span>
                </div>
              </div>
            </div>
          );
        })}
      </div>

      <div class="card ticket-card">
        <div class="ticket-title">{t(lang, 'ticketTitle')}</div>
        {ticket.hasZtmLegs && (
          <div class="ticket-grid">
            <div class={`ticket-box ${ticket.cheapestChoice === 'PEKA_TPORTMONETKA' ? 'best' : ''}`}>
              <div class="tb-label">
                {t(lang, 'pekaLabel')}
                {ticket.cheapestChoice === 'PEKA_TPORTMONETKA' && (
                  <span class="badge">{t(lang, 'cheapestBadge')}</span>
                )}
              </div>
              <div class="tb-price">{formatPln(ticket.pekaCostPln)}</div>
              <div class="tb-sub">
                {ticket.totalStopsPassed} {t(lang, 'stopsWord')}
              </div>
            </div>

            <div class={`ticket-box ${ticket.cheapestChoice === 'TIME_TICKET' ? 'best' : ''}`}>
              <div class="tb-label">
                {t(lang, 'timeTicketLabel')} ({ticket.recommendedTimeTicket.maxMinutes === 1440 ? '24h' : `${ticket.recommendedTimeTicket.maxMinutes} min`})
                {ticket.cheapestChoice === 'TIME_TICKET' && (
                  <span class="badge">{t(lang, 'cheapestBadge')}</span>
                )}
              </div>
              <div class="tb-price">{formatPln(ticket.recommendedTimeTicketPricePln)}</div>
              <div class="tb-sub">
                {ticket.pureDurationMinutes}+{ticket.bufferMinutes} {t(lang, 'minShort')} • {ticket.zones.join('+')}
              </div>
            </div>
          </div>
        )}
        {ticket.hasRailLeg && <div class="ticket-rail-note">{t(lang, 'railHint')}</div>}
      </div>
    </div>
  );
}
