import { useEffect, useMemo, useState } from 'preact/hooks';
import {
  detectInitialLang,
  saveLang,
  SUPPORTED_LANGS,
  t,
  type Lang,
} from './i18n';
import {
  foldPolish,
  loadCachedSchedule,
  revalidateSchedule,
  type LoadedScheduleState,
  type SearchEntry,
} from './data/ScheduleManager';
import { getWarsawTodayEpochDay } from './data/PyrtBinaryReader';
import {
  searchWebRoutes,
  type SearchPoint,
  type SearchResult,
  type WebJourney,
} from './engine/RaptorWebEngine';
import { formatTimeSec, getWarsawNowTimeSec } from './engine/timeFormat';
import { LazyMapView } from './components/LazyMapView';
import { JourneyCard } from './components/JourneyCard';
import { JourneyDetails } from './components/JourneyDetails';
import { IosInstallBanner } from './components/IosInstallBanner';

type Tab = 'search' | 'stops' | 'map';
type ActiveField = 'from' | 'via' | 'to' | null;
type SyncStatus = 'loading' | 'ready' | 'updating' | 'offline' | 'error';
type TimeMode = 'now' | 'depart' | 'arrive';

function searchEntriesList(entries: SearchEntry[], query: string, limit = 25): SearchEntry[] {
  const q = foldPolish(query);
  if (!q) return entries.slice(0, limit);
  const startsWith: SearchEntry[] = [];
  const contains: SearchEntry[] = [];
  for (let i = 0; i < entries.length; i++) {
    const e = entries[i];
    if (e.folded.startsWith(q)) {
      startsWith.push(e);
    } else if (e.folded.includes(q) || (e.code && e.code.toLowerCase().includes(q))) {
      contains.push(e);
    }
    if (startsWith.length >= limit) break;
  }
  return startsWith.concat(contains).slice(0, limit);
}

function entryToPoint(entry: SearchEntry): SearchPoint {
  return {
    name: entry.name,
    lat: entry.lat,
    lon: entry.lon,
    stopIdx: entry.kind === 'stop' ? entry.idx : undefined,
  };
}

function resolvePointByName(entries: SearchEntry[], query: string): SearchPoint | null {
  const q = foldPolish(query);
  if (!q) return null;
  const exact = entries.find((e) => e.folded === q);
  if (exact) return entryToPoint(exact);
  const pref = entries.find((e) => e.folded.startsWith(q));
  return pref ? entryToPoint(pref) : null;
}

function parseTimeStrToSec(val: string): number | null {
  const m = /^(\d{1,2}):(\d{2})$/.exec(val.trim());
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h < 0 || h > 23 || min < 0 || min > 59) return null;
  return h * 3600 + min * 60;
}

export function App() {
  const [lang, setLang] = useState<Lang>(() => detectInitialLang());
  const [tab, setTab] = useState<Tab>('search');
  const [schedule, setSchedule] = useState<LoadedScheduleState | null>(null);
  const [syncStatus, setSyncStatus] = useState<SyncStatus>('loading');

  const [fromQuery, setFromQuery] = useState('');
  const [viaQuery, setViaQuery] = useState('');
  const [toQuery, setToQuery] = useState('');
  const [showVia, setShowVia] = useState(false);

  const [fromPoint, setFromPoint] = useState<SearchPoint | null>(null);
  const [viaPoint, setViaPoint] = useState<SearchPoint | null>(null);
  const [toPoint, setToPoint] = useState<SearchPoint | null>(null);
  const [activeField, setActiveField] = useState<ActiveField>(null);

  const [timeMode, setTimeMode] = useState<TimeMode>('now');
  const [customTimeStr, setCustomTimeStr] = useState(() => formatTimeSec(getWarsawNowTimeSec()));
  const [searchTimeOffsetSec, setSearchTimeOffsetSec] = useState(0);
  const [isUlgowy, setIsUlgowy] = useState(false);
  const [locating, setLocating] = useState(false);

  const [searchResult, setSearchResult] = useState<SearchResult | null>(null);
  const [selectedJourney, setSelectedJourney] = useState<WebJourney | null>(null);

  const [stopQuery, setStopQuery] = useState('');
  const [mapFocus, setMapFocus] = useState<{ lat: number; lon: number; label: string } | null>(null);
  const [mapJourney, setMapJourney] = useState<WebJourney | null>(null);
  const [urlHydrated, setUrlHydrated] = useState(false);

  const runSync = async () => {
    let hasCache = false;
    try {
      const cached = await loadCachedSchedule();
      if (cached) {
        setSchedule(cached);
        setSyncStatus('updating');
        hasCache = true;
      } else {
        setSyncStatus('updating');
      }
    } catch {
      setSyncStatus('updating');
    }

    try {
      const updated = await revalidateSchedule();
      if (updated) {
        setSchedule(updated);
      }
      setSyncStatus('ready');
    } catch {
      setSyncStatus(hasCache ? 'offline' : 'error');
    }
  };

  useEffect(() => {
    runSync();
  }, []);

  const executeSearch = (
    sched: LoadedScheduleState,
    fPt: SearchPoint,
    tPt: SearchPoint,
    vPt: SearchPoint | null,
    tMode: TimeMode,
    tStr: string,
    offsetSec: number
  ) => {
    const baseSec =
      tMode === 'now'
        ? getWarsawNowTimeSec()
        : parseTimeStrToSec(tStr) ?? getWarsawNowTimeSec();
    const effectiveSec = Math.max(0, baseSec + offsetSec);
    const res = searchWebRoutes(sched.dualSlot, {
      from: fPt,
      to: tPt,
      via: vPt,
      searchEpochDay: getWarsawTodayEpochDay(),
      timeSec: effectiveSec,
      timeMode: tMode === 'arrive' ? 'arrive' : 'depart',
      maxResults: 8,
    });
    setSearchResult(res);
    setSelectedJourney(null);
  };

  // Hydrate search state from URL query params once schedule is ready
  useEffect(() => {
    if (!schedule || urlHydrated) return;
    setUrlHydrated(true);

    const params = new URLSearchParams(window.location.search);
    const fParam = params.get('from');
    const tParam = params.get('to');
    const vParam = params.get('via');
    const timeParam = params.get('time');
    const modeParam = params.get('mode') as TimeMode | null;
    const ulgParam = params.get('ulgowy');

    if (ulgParam === '1') setIsUlgowy(true);
    if (modeParam === 'depart' || modeParam === 'arrive' || modeParam === 'now') {
      setTimeMode(modeParam);
    }
    if (timeParam && parseTimeStrToSec(timeParam) !== null) {
      setCustomTimeStr(timeParam);
      if (!modeParam) setTimeMode('depart');
    }

    const fResolved = fParam ? resolvePointByName(schedule.searchEntries, fParam) : null;
    const tResolved = tParam ? resolvePointByName(schedule.searchEntries, tParam) : null;
    const vResolved = vParam ? resolvePointByName(schedule.searchEntries, vParam) : null;

    if (fParam) setFromQuery(fResolved?.name ?? fParam);
    if (tParam) setToQuery(tResolved?.name ?? tParam);
    if (vParam) {
      setShowVia(true);
      setViaQuery(vResolved?.name ?? vParam);
    }
    if (fResolved) setFromPoint(fResolved);
    if (tResolved) setToPoint(tResolved);
    if (vResolved) setViaPoint(vResolved);

    if (fResolved && tResolved) {
      const m = modeParam === 'arrive' || modeParam === 'depart' ? modeParam : timeParam ? 'depart' : 'now';
      const ts = timeParam ?? customTimeStr;
      executeSearch(schedule, fResolved, tResolved, vResolved, m, ts, 0);
    }
  }, [schedule, urlHydrated]);

  const syncUrlParams = (
    fName: string,
    tName: string,
    vName: string,
    tMode: TimeMode,
    tStr: string,
    ulg: boolean
  ) => {
    const params = new URLSearchParams();
    if (fName) params.set('from', fName);
    if (tName) params.set('to', tName);
    if (showVia && vName) params.set('via', vName);
    if (tMode !== 'now') {
      params.set('mode', tMode);
      params.set('time', tStr);
    }
    if (ulg) params.set('ulgowy', '1');
    const qs = params.toString();
    const nextUrl = qs ? `${window.location.pathname}?${qs}` : window.location.pathname;
    window.history.replaceState(null, '', nextUrl);
  };

  const handleLangChange = (next: Lang) => {
    setLang(next);
    saveLang(next);
  };

  const activeQuery =
    activeField === 'to' ? toQuery : activeField === 'via' ? viaQuery : fromQuery;
  const routeSuggestions = useMemo(() => {
    if (!schedule || !activeField) return [];
    return searchEntriesList(schedule.searchEntries, activeQuery, 15);
  }, [schedule, activeField, activeQuery]);

  const stopResults = useMemo(() => {
    if (!schedule) return [];
    return searchEntriesList(schedule.searchEntries, stopQuery, 30);
  }, [schedule, stopQuery]);

  const handleSelectSuggestion = (entry: SearchEntry) => {
    const pt = entryToPoint(entry);
    if (activeField === 'to') {
      setToQuery(entry.name);
      setToPoint(pt);
      setActiveField(null);
      if (schedule && fromPoint) {
        setSearchTimeOffsetSec(0);
        syncUrlParams(fromPoint.name, pt.name, viaPoint?.name ?? '', timeMode, customTimeStr, isUlgowy);
        executeSearch(schedule, fromPoint, pt, showVia ? viaPoint : null, timeMode, customTimeStr, 0);
      }
    } else if (activeField === 'via') {
      setViaQuery(entry.name);
      setViaPoint(pt);
      setActiveField(toPoint ? null : 'to');
    } else {
      setFromQuery(entry.name);
      setFromPoint(pt);
      setActiveField(toPoint ? null : 'to');
    }
  };

  const handleSearchSubmit = () => {
    if (!schedule) return;
    const fPt = fromPoint ?? resolvePointByName(schedule.searchEntries, fromQuery);
    const tPt = toPoint ?? resolvePointByName(schedule.searchEntries, toQuery);
    const vPt = showVia ? viaPoint ?? resolvePointByName(schedule.searchEntries, viaQuery) : null;
    if (!fPt || !tPt) return;
    setFromPoint(fPt);
    setToPoint(tPt);
    if (vPt) setViaPoint(vPt);
    setActiveField(null);
    setSearchTimeOffsetSec(0);
    syncUrlParams(fPt.name, tPt.name, vPt?.name ?? '', timeMode, customTimeStr, isUlgowy);
    executeSearch(schedule, fPt, tPt, vPt, timeMode, customTimeStr, 0);
  };

  const handleShiftTime = (deltaSec: number) => {
    if (!schedule || !fromPoint || !toPoint) return;
    const nextOffset = searchTimeOffsetSec + deltaSec;
    setSearchTimeOffsetSec(nextOffset);
    executeSearch(
      schedule,
      fromPoint,
      toPoint,
      showVia ? viaPoint : null,
      timeMode,
      customTimeStr,
      nextOffset
    );
  };

  const handleSwap = () => {
    setFromQuery(toQuery);
    setToQuery(fromQuery);
    setFromPoint(toPoint);
    setToPoint(fromPoint);
    if (schedule && toPoint && fromPoint) {
      setSearchTimeOffsetSec(0);
      syncUrlParams(toPoint.name, fromPoint.name, viaPoint?.name ?? '', timeMode, customTimeStr, isUlgowy);
      executeSearch(schedule, toPoint, fromPoint, showVia ? viaPoint : null, timeMode, customTimeStr, 0);
    }
  };

  const handleUseMyLocation = () => {
    if (!navigator.geolocation) return;
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const pt: SearchPoint = {
          name: t(lang, 'myLocationName'),
          lat: pos.coords.latitude,
          lon: pos.coords.longitude,
        };
        setFromPoint(pt);
        setFromQuery(pt.name);
        setLocating(false);
        setActiveField(toPoint ? null : 'to');
      },
      () => {
        setLocating(false);
      },
      { enableHighAccuracy: true, timeout: 6000 }
    );
  };

  const handleShareCurrent = async (): Promise<boolean> => {
    if (fromPoint && toPoint) {
      syncUrlParams(fromPoint.name, toPoint.name, viaPoint?.name ?? '', timeMode, customTimeStr, isUlgowy);
    }
    const url = window.location.href;
    try {
      if (navigator.share) {
        await navigator.share({ title: 'PyrTransit', url });
        return true;
      }
      if (navigator.clipboard) {
        await navigator.clipboard.writeText(url);
        return true;
      }
    } catch {
      // ignore cancel/errors
    }
    return false;
  };

  const handleOpenStopOnMap = (entry: SearchEntry) => {
    setMapJourney(null);
    setMapFocus({ lat: entry.lat, lon: entry.lon, label: entry.name });
    setTab('map');
  };

  const handleOpenJourneyOnMap = (journey: WebJourney) => {
    setMapFocus(null);
    setMapJourney(journey);
    setTab('map');
  };

  const dotClass =
    syncStatus === 'error' ? 'dot err' : syncStatus === 'offline' || syncStatus === 'updating' ? 'dot warn' : 'dot';

  const statusText =
    syncStatus === 'loading'
      ? t(lang, 'statusLoadingCache')
      : syncStatus === 'updating'
      ? t(lang, 'statusUpdating')
      : syncStatus === 'offline'
      ? t(lang, 'statusOffline')
      : syncStatus === 'error'
      ? t(lang, 'statusError')
      : t(lang, 'statusReady');

  return (
    <div class="app-shell">
      <header class="topbar">
        <div class="brand">
          <img src="./icon-192.png" alt="PyrTransit" width="34" height="34" />
          <div class="brand-text">
            <span class="brand-title">{t(lang, 'appTitle')}</span>
            <span class="brand-sub">{t(lang, 'subtitle')}</span>
          </div>
        </div>
        <div class="lang-row" role="group" aria-label="Language">
          {SUPPORTED_LANGS.map((code) => (
            <button
              key={code}
              type="button"
              class={`lang-btn ${lang === code ? 'active' : ''}`}
              onClick={() => handleLangChange(code)}
            >
              {code.toUpperCase()}
            </button>
          ))}
        </div>
      </header>

      <div class="status-bar">
        <span class="status-pill">
          <span class={dotClass} />
          <span>{statusText}</span>
        </span>
        {schedule ? (
          <span>
            {t(lang, 'slotLabel')} <strong>{schedule.activeSlot}</strong> •{' '}
            {schedule.searchIndex.stops.length} {t(lang, 'stopsCount')} •{' '}
            {schedule.reader.numTrips} {t(lang, 'tripsCount')}
          </span>
        ) : syncStatus === 'error' ? (
          <button type="button" class="btn-retry" onClick={runSync}>
            {t(lang, 'retryBtn')}
          </button>
        ) : null}
      </div>

      <nav class="tabs" role="tablist">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'search'}
          class={`tab-btn ${tab === 'search' ? 'active' : ''}`}
          onClick={() => setTab('search')}
        >
          {t(lang, 'tabSearch')}
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'stops'}
          class={`tab-btn ${tab === 'stops' ? 'active' : ''}`}
          onClick={() => setTab('stops')}
        >
          {t(lang, 'tabStops')}
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'map'}
          class={`tab-btn ${tab === 'map' ? 'active' : ''}`}
          onClick={() => setTab('map')}
        >
          {t(lang, 'tabMap')}
        </button>
      </nav>

      <main class="content">
        {tab === 'search' && (
          <>
            {selectedJourney ? (
              <JourneyDetails
                journey={selectedJourney}
                lang={lang}
                isUlgowy={isUlgowy}
                onBack={() => setSelectedJourney(null)}
                onShowMap={() => handleOpenJourneyOnMap(selectedJourney)}
                onShare={handleShareCurrent}
              />
            ) : (
              <>
                <div class="card">
                  <div class="route-inputs">
                    <div class="input-stack">
                      <div class="field-row">
                        <input
                          class="field"
                          type="search"
                          value={fromQuery}
                          placeholder={t(lang, 'fromPlaceholder')}
                          onFocus={() => setActiveField('from')}
                          onInput={(e) => {
                            setFromQuery((e.target as HTMLInputElement).value);
                            setFromPoint(null);
                            setActiveField('from');
                          }}
                        />
                        <button
                          type="button"
                          class="gps-btn"
                          title={t(lang, 'myLocationBtn')}
                          onClick={handleUseMyLocation}
                        >
                          {locating ? '…' : '◎'}
                        </button>
                      </div>

                      {showVia && (
                        <input
                          class="field"
                          type="search"
                          value={viaQuery}
                          placeholder={t(lang, 'viaPlaceholder')}
                          onFocus={() => setActiveField('via')}
                          onInput={(e) => {
                            setViaQuery((e.target as HTMLInputElement).value);
                            setViaPoint(null);
                            setActiveField('via');
                          }}
                        />
                      )}

                      <input
                        class="field"
                        type="search"
                        value={toQuery}
                        placeholder={t(lang, 'toPlaceholder')}
                        onFocus={() => setActiveField('to')}
                        onInput={(e) => {
                          setToQuery((e.target as HTMLInputElement).value);
                          setToPoint(null);
                          setActiveField('to');
                        }}
                      />
                    </div>

                    <div class="side-controls">
                      <button
                        type="button"
                        class="swap-btn"
                        aria-label={t(lang, 'swapAria')}
                        onClick={handleSwap}
                      >
                        ⇅
                      </button>
                      <button
                        type="button"
                        class={`via-toggle-btn ${showVia ? 'active' : ''}`}
                        aria-label={showVia ? t(lang, 'removeViaAria') : t(lang, 'addViaAria')}
                        onClick={() => {
                          const next = !showVia;
                          setShowVia(next);
                          if (!next) {
                            setViaQuery('');
                            setViaPoint(null);
                          }
                        }}
                      >
                        {showVia ? '−' : '+'}
                      </button>
                    </div>
                  </div>

                  <div class="options-row">
                    <div class="pill-group">
                      {(['now', 'depart', 'arrive'] as TimeMode[]).map((m) => (
                        <button
                          key={m}
                          type="button"
                          class={`pill-btn ${timeMode === m ? 'active' : ''}`}
                          onClick={() => setTimeMode(m)}
                        >
                          {m === 'now'
                            ? t(lang, 'timeNow')
                            : m === 'depart'
                            ? t(lang, 'timeDepart')
                            : t(lang, 'timeArrive')}
                        </button>
                      ))}
                      {timeMode !== 'now' && (
                        <input
                          type="time"
                          class="time-input"
                          value={customTimeStr}
                          onInput={(e) => setCustomTimeStr((e.target as HTMLInputElement).value)}
                        />
                      )}
                    </div>

                    <button
                      type="button"
                      class={`pill-btn ${isUlgowy ? 'active' : ''}`}
                      onClick={() => setIsUlgowy((u) => !u)}
                    >
                      {isUlgowy ? t(lang, 'ulgowy') : t(lang, 'normalny')}
                    </button>
                  </div>

                  <button
                    type="button"
                    class="search-submit-btn"
                    disabled={!schedule || (!fromPoint && !fromQuery) || (!toPoint && !toQuery)}
                    onClick={handleSearchSubmit}
                  >
                    {t(lang, 'searchBtn')}
                  </button>
                </div>

                {schedule && activeField && (
                  <div class="results-list">
                    {routeSuggestions.length === 0 ? (
                      <div class="info-note">{t(lang, 'noResults')}</div>
                    ) : (
                      routeSuggestions.map((entry) => (
                        <button
                          key={`${entry.kind}-${entry.idx}`}
                          type="button"
                          class="result-item"
                          onClick={() => handleSelectSuggestion(entry)}
                        >
                          <div class="result-top">
                            <span class="result-name">{entry.name}</span>
                            <span class={`badge ${entry.kind === 'street' ? 'street' : ''}`}>
                              {entry.kind === 'stop' ? t(lang, 'stopBadge') : t(lang, 'streetBadge')}
                            </span>
                          </div>
                          {entry.routes && (
                            <div class="result-sub">
                              {t(lang, 'linesPrefix')} {entry.routes}
                            </div>
                          )}
                        </button>
                      ))
                    )}
                  </div>
                )}

                {searchResult && !activeField && (
                  <div class="journeys-section">
                    <div class="raptor-meta">
                      <span>RAPTOR {searchResult.computeTimeMs} ms</span>
                      <button type="button" class="btn-ghost" onClick={() => handleShiftTime(-1500)}>
                        {t(lang, 'showEarlier')}
                      </button>
                    </div>

                    {searchResult.journeys.length === 0 ? (
                      <div class="info-note">{t(lang, 'noRoutesFound')}</div>
                    ) : (
                      <div class="results-list">
                        {searchResult.journeys.map((j, idx) => (
                          <JourneyCard
                            key={`${j.departureTimeSec}-${j.arrivalTimeSec}-${idx}`}
                            journey={j}
                            lang={lang}
                            isUlgowy={isUlgowy}
                            onSelect={() => setSelectedJourney(j)}
                          />
                        ))}
                      </div>
                    )}

                    <button
                      type="button"
                      class="btn-ghost later-btn"
                      onClick={() => handleShiftTime(1500)}
                    >
                      {t(lang, 'showLater')}
                    </button>
                  </div>
                )}
              </>
            )}
          </>
        )}

        {tab === 'stops' && (
          <>
            <div class="card">
              <input
                class="field"
                type="search"
                value={stopQuery}
                placeholder={t(lang, 'searchPlaceholder')}
                onInput={(e) => setStopQuery((e.target as HTMLInputElement).value)}
              />
            </div>

            <div class="results-list">
              {stopResults.length === 0 ? (
                <div class="info-note">{t(lang, 'noResults')}</div>
              ) : (
                stopResults.map((entry) => (
                  <button
                    key={`${entry.kind}-${entry.idx}`}
                    type="button"
                    class="result-item"
                    onClick={() => handleOpenStopOnMap(entry)}
                  >
                    <div class="result-top">
                      <span class="result-name">{entry.name}</span>
                      <span class={`badge ${entry.kind === 'street' ? 'street' : ''}`}>
                        {entry.kind === 'stop' ? t(lang, 'stopBadge') : t(lang, 'streetBadge')}
                      </span>
                    </div>
                    {entry.routes && (
                      <div class="result-sub">
                        {t(lang, 'linesPrefix')} {entry.routes}
                      </div>
                    )}
                  </button>
                ))
              )}
            </div>
          </>
        )}

        {tab === 'map' && (
          <LazyMapView lang={lang} focusPoint={mapFocus} journey={mapJourney} />
        )}
      </main>

      <IosInstallBanner lang={lang} />
    </div>
  );
}
