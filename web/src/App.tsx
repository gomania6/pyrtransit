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
  forceRefreshSchedule,
  loadCachedSchedule,
  revalidateSchedule,
  ScheduleFetchError,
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

type Tab = 'route' | 'map' | 'stops' | 'settings';
type ActiveField = 'from' | 'via' | 'to' | null;
type SyncStatus = 'loading' | 'ready' | 'updating' | 'offline' | 'error';
type TimeMode = 'now' | 'depart' | 'arrive';

interface QuickPlace {
  id: string;
  slotType: 'home' | 'center' | 'work' | 'custom';
  customLabel?: string;
  point: SearchPoint | null;
}

interface HistoryEntry {
  id: string;
  from: SearchPoint;
  via: SearchPoint | null;
  to: SearchPoint;
  timestamp: number;
}

const QUICK_PLACES_KEY = 'pyrtransit_web_quick_places_v1';
const HISTORY_KEY = 'pyrtransit_web_history_v1';
const MAX_HISTORY_ITEMS = 12;

const DEFAULT_QUICK_PLACES: QuickPlace[] = [
  { id: 'home', slotType: 'home', point: null },
  {
    id: 'center',
    slotType: 'center',
    point: { name: 'Centrum Poznań', lat: 52.4064, lon: 16.9252 },
  },
  { id: 'work', slotType: 'work', point: null },
];

function loadQuickPlaces(): QuickPlace[] {
  try {
    const raw = localStorage.getItem(QUICK_PLACES_KEY);
    if (!raw) return DEFAULT_QUICK_PLACES;
    const parsed = JSON.parse(raw) as QuickPlace[];
    if (Array.isArray(parsed) && parsed.length >= 3) return parsed;
  } catch {
    // ignore
  }
  return DEFAULT_QUICK_PLACES;
}

function saveQuickPlaces(places: QuickPlace[]): void {
  try {
    localStorage.setItem(QUICK_PLACES_KEY, JSON.stringify(places));
  } catch {
    // ignore
  }
}

function loadHistory(): HistoryEntry[] {
  try {
    const raw = localStorage.getItem(HISTORY_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw) as HistoryEntry[];
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function saveHistory(items: HistoryEntry[]): void {
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(items));
  } catch {
    // ignore
  }
}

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

function QuickIcon({ type }: { type: QuickPlace['slotType'] }) {
  if (type === 'home') {
    return (
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <path d="M3 10.5L12 3l9 7.5" />
        <path d="M5 9.5V20a1 1 0 0 0 1 1h4v-6h4v6h4a1 1 0 0 0 1-1V9.5" />
      </svg>
    );
  }
  if (type === 'center') {
    return (
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <rect x="4" y="3" width="16" height="18" rx="2" />
        <path d="M9 7h1M14 7h1M9 11h1M14 11h1M9 15h1M14 15h1M10 21v-3h4v3" />
      </svg>
    );
  }
  if (type === 'work') {
    return (
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <rect x="2" y="7" width="20" height="14" rx="2" />
        <path d="M16 7V5a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v2" />
        <path d="M2 12h20" />
      </svg>
    );
  }
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
      <path d="M12 21s-6-5.33-6-10a6 6 0 1 1 12 0c0 4.67-6 10-6 10z" />
      <circle cx="12" cy="11" r="2.2" />
    </svg>
  );
}

export function App() {
  const [lang, setLang] = useState<Lang>(() => detectInitialLang());
  const [tab, setTab] = useState<Tab>('route');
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

  const [quickPlaces, setQuickPlaces] = useState<QuickPlace[]>(() => loadQuickPlaces());
  const [editingQuickId, setEditingQuickId] = useState<string | null>(null);
  const [quickModalQuery, setQuickModalQuery] = useState('');
  const [quickModalLabel, setQuickModalLabel] = useState('');

  const [history, setHistory] = useState<HistoryEntry[]>(() => loadHistory());

  const [stopQuery, setStopQuery] = useState('');
  const [mapFocus, setMapFocus] = useState<{ lat: number; lon: number; label: string } | null>(null);
  const [mapJourney, setMapJourney] = useState<WebJourney | null>(null);
  const [desktopMapActive, setDesktopMapActive] = useState(false);
  const [urlHydrated, setUrlHydrated] = useState(false);
  const [forceRefreshing, setForceRefreshing] = useState(false);
  const [refreshSuccess, setRefreshSuccess] = useState(false);
  const [syncErrorDetail, setSyncErrorDetail] = useState<string | null>(null);

  const formatSyncError = (err: unknown): string => {
    if (err instanceof ScheduleFetchError && err.status === 404) {
      return `HTTP 404: ${t(lang, 'statusNotPublished')}`;
    }
    if (err instanceof ScheduleFetchError && err.status) {
      return `HTTP ${err.status}: ${err.url}`;
    }
    if (err instanceof Error && err.message) {
      return err.message;
    }
    return t(lang, 'statusError');
  };

  const runSync = async () => {
    let hasCache = false;
    setSyncErrorDetail(null);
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
    } catch (err) {
      setSyncErrorDetail(formatSyncError(err));
      setSyncStatus(hasCache ? 'offline' : 'error');
    }
  };

  useEffect(() => {
    runSync();
  }, []);

  const handleForceRefresh = async () => {
    if (forceRefreshing) return;
    setForceRefreshing(true);
    setRefreshSuccess(false);
    setSyncErrorDetail(null);
    setSyncStatus('updating');
    try {
      const updated = await forceRefreshSchedule();
      if (updated) {
        setSchedule(updated);
      }
      setSyncStatus('ready');
      setRefreshSuccess(true);
      setTimeout(() => setRefreshSuccess(false), 3000);
    } catch (err) {
      setSyncErrorDetail(formatSyncError(err));
      setSyncStatus(schedule ? 'offline' : 'error');
    } finally {
      setForceRefreshing(false);
    }
  };

  const pushHistory = (fPt: SearchPoint, vPt: SearchPoint | null, tPt: SearchPoint) => {
    const sig = `${fPt.name}|${vPt?.name ?? ''}|${tPt.name}`;
    setHistory((prev) => {
      const filtered = prev.filter((item) => `${item.from.name}|${item.via?.name ?? ''}|${item.to.name}` !== sig);
      const next: HistoryEntry[] = [
        { id: `${Date.now()}-${Math.random().toString(36).slice(2, 6)}`, from: fPt, via: vPt, to: tPt, timestamp: Date.now() },
        ...filtered,
      ].slice(0, MAX_HISTORY_ITEMS);
      saveHistory(next);
      return next;
    });
  };

  const executeSearch = (
    sched: LoadedScheduleState,
    fPt: SearchPoint,
    tPt: SearchPoint,
    vPt: SearchPoint | null,
    tMode: TimeMode,
    tStr: string,
    offsetSec: number,
    recordHistory = true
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
    if (res.journeys.length > 0) {
      setMapJourney(res.journeys[0]);
      setDesktopMapActive(true);
    }
    if (recordHistory) {
      pushHistory(fPt, vPt, tPt);
    }
  };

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
      executeSearch(schedule, fResolved, tResolved, vResolved, m, ts, 0, false);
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

  const quickModalSuggestions = useMemo(() => {
    if (!schedule || !editingQuickId) return [];
    return searchEntriesList(schedule.searchEntries, quickModalQuery, 12);
  }, [schedule, editingQuickId, quickModalQuery]);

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
      nextOffset,
      false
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
    setDesktopMapActive(true);
    setTab('map');
  };

  const handleOpenJourneyOnMap = (journey: WebJourney) => {
    setMapFocus(null);
    setMapJourney(journey);
    setDesktopMapActive(true);
    setTab('map');
  };

  const getQuickLabel = (qp: QuickPlace): string => {
    if (qp.slotType === 'home') return t(lang, 'quickHome');
    if (qp.slotType === 'center') return t(lang, 'quickCenter');
    if (qp.slotType === 'work') return t(lang, 'quickWork');
    return qp.customLabel || qp.point?.name || '';
  };

  const handleQuickCardClick = (qp: QuickPlace) => {
    if (!qp.point) {
      setEditingQuickId(qp.id);
      setQuickModalQuery('');
      setQuickModalLabel(qp.customLabel ?? '');
      return;
    }
    setToPoint(qp.point);
    setToQuery(qp.point.name);
    setActiveField(null);
    if (schedule && fromPoint) {
      setSearchTimeOffsetSec(0);
      syncUrlParams(fromPoint.name, qp.point.name, viaPoint?.name ?? '', timeMode, customTimeStr, isUlgowy);
      executeSearch(schedule, fromPoint, qp.point, showVia ? viaPoint : null, timeMode, customTimeStr, 0);
    }
  };

  const handleSaveQuickPick = (entry: SearchEntry) => {
    const pt = entryToPoint(entry);
    if (editingQuickId === '__new__') {
      const label = quickModalLabel.trim() || entry.name;
      const newPlace: QuickPlace = {
        id: `custom-${Date.now()}`,
        slotType: 'custom',
        customLabel: label,
        point: pt,
      };
      const next = [...quickPlaces, newPlace];
      setQuickPlaces(next);
      saveQuickPlaces(next);
    } else if (editingQuickId) {
      const next = quickPlaces.map((q) =>
        q.id === editingQuickId ? { ...q, point: pt } : q
      );
      setQuickPlaces(next);
      saveQuickPlaces(next);
    }
    setEditingQuickId(null);
  };

  const handleRemoveQuickPlace = (id: string) => {
    const target = quickPlaces.find((q) => q.id === id);
    if (!target) return;
    const next =
      target.slotType === 'custom'
        ? quickPlaces.filter((q) => q.id !== id)
        : quickPlaces.map((q) => (q.id === id ? { ...q, point: null } : q));
    setQuickPlaces(next);
    saveQuickPlaces(next);
  };

  const handleHistorySelect = (entry: HistoryEntry) => {
    setFromPoint(entry.from);
    setFromQuery(entry.from.name);
    setToPoint(entry.to);
    setToQuery(entry.to.name);
    if (entry.via) {
      setShowVia(true);
      setViaPoint(entry.via);
      setViaQuery(entry.via.name);
    } else {
      setShowVia(false);
      setViaPoint(null);
      setViaQuery('');
    }
    setActiveField(null);
    if (schedule) {
      setSearchTimeOffsetSec(0);
      syncUrlParams(entry.from.name, entry.to.name, entry.via?.name ?? '', timeMode, customTimeStr, isUlgowy);
      executeSearch(schedule, entry.from, entry.to, entry.via, timeMode, customTimeStr, 0);
    }
  };

  const handleHistoryDelete = (id: string) => {
    const next = history.filter((h) => h.id !== id);
    setHistory(next);
    saveHistory(next);
  };

  const handleHistoryClear = () => {
    setHistory([]);
    saveHistory([]);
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

  const showDesktopMap = desktopMapActive || tab === 'map' || selectedJourney !== null || mapJourney !== null || mapFocus !== null;

  return (
    <div class="desktop-layout">
      <div class="app-shell">
        <header class="topbar">
          <div class="brand">
            <img src="./icon-192.png" alt="PyrTransit" width="32" height="32" />
            <div class="brand-text">
              <span class="brand-title">{t(lang, 'appTitle')}</span>
              <span class="brand-sub">{t(lang, 'subtitle')}</span>
            </div>
          </div>
          <span class="status-pill" title={statusText}>
            <span class={dotClass} />
            <span class="status-pill-text">{statusText}</span>
          </span>
        </header>

        {syncStatus === 'error' && !schedule && (
          <div class="error-banner">
            <span>{syncErrorDetail ?? t(lang, 'statusError')}</span>
            <button type="button" class="btn-retry" onClick={runSync}>
              {t(lang, 'retryBtn')}
            </button>
          </div>
        )}

        <main class="content">
          {tab === 'route' && (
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
                  <div class="search-card">
                    <div class="route-inputs">
                      <div class="input-stack">
                        <div class="field-box">
                          <span class="point-dot dot-from" aria-hidden="true" />
                          <input
                            class="field-input"
                            type="text"
                            value={fromQuery}
                            placeholder={t(lang, 'fromPlaceholder')}
                            onFocus={() => setActiveField('from')}
                            onInput={(e) => {
                              setFromQuery((e.target as HTMLInputElement).value);
                              setFromPoint(null);
                              setActiveField('from');
                            }}
                          />
                          {fromQuery && (
                            <button
                              type="button"
                              class="field-clear"
                              aria-label={t(lang, 'clearFieldAria')}
                              onClick={() => {
                                setFromQuery('');
                                setFromPoint(null);
                                setSearchResult(null);
                              }}
                            >
                              ×
                            </button>
                          )}
                        </div>

                        {showVia && (
                          <div class="field-box">
                            <span class="point-dot dot-via" aria-hidden="true" />
                            <input
                              class="field-input"
                              type="text"
                              value={viaQuery}
                              placeholder={t(lang, 'viaPlaceholder')}
                              onFocus={() => setActiveField('via')}
                              onInput={(e) => {
                                setViaQuery((e.target as HTMLInputElement).value);
                                setViaPoint(null);
                                setActiveField('via');
                              }}
                            />
                            {viaQuery && (
                              <button
                                type="button"
                                class="field-clear"
                                aria-label={t(lang, 'clearFieldAria')}
                                onClick={() => {
                                  setViaQuery('');
                                  setViaPoint(null);
                                }}
                              >
                                ×
                              </button>
                            )}
                          </div>
                        )}

                        <div class="field-box">
                          <span class="point-dot dot-to" aria-hidden="true" />
                          <input
                            class="field-input"
                            type="text"
                            value={toQuery}
                            placeholder={t(lang, 'toPlaceholder')}
                            onFocus={() => setActiveField('to')}
                            onInput={(e) => {
                              setToQuery((e.target as HTMLInputElement).value);
                              setToPoint(null);
                              setActiveField('to');
                            }}
                          />
                          {toQuery && (
                            <button
                              type="button"
                              class="field-clear"
                              aria-label={t(lang, 'clearFieldAria')}
                              onClick={() => {
                                setToQuery('');
                                setToPoint(null);
                                setSearchResult(null);
                              }}
                            >
                              ×
                            </button>
                          )}
                        </div>
                      </div>

                      <div class="side-controls">
                        <button
                          type="button"
                          class="circle-ctrl-btn"
                          aria-label={t(lang, 'swapAria')}
                          onClick={handleSwap}
                        >
                          ⇅
                        </button>
                        <button
                          type="button"
                          class={`circle-ctrl-btn ${showVia ? 'active' : ''}`}
                          aria-label={showVia ? t(lang, 'removeViaAria') : t(lang, 'addViaAria')}
                          onClick={() => {
                            const next = !showVia;
                            setShowVia(next);
                            if (!next) {
                              setViaQuery('');
                              setViaPoint(null);
                              if (activeField === 'via') setActiveField(null);
                            }
                          }}
                        >
                          {showVia ? '×' : '+'}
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

                      <div class="pill-group">
                        <button
                          type="button"
                          class="gps-chip-btn"
                          title={t(lang, 'myLocationBtn')}
                          onClick={handleUseMyLocation}
                        >
                          {locating ? '…' : '◎'}
                        </button>
                        <button
                          type="button"
                          class={`pill-btn ${isUlgowy ? 'active' : ''}`}
                          onClick={() => setIsUlgowy((u) => !u)}
                        >
                          {isUlgowy ? t(lang, 'ulgowy') : t(lang, 'normalny')}
                        </button>
                      </div>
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

                  {!activeField && (
                    <div class="quick-row">
                      {quickPlaces.map((qp) => (
                        <div key={qp.id} class={`quick-card ${qp.point ? 'configured' : 'empty'}`}>
                          <button
                            type="button"
                            class="quick-card-main"
                            onClick={() => handleQuickCardClick(qp)}
                          >
                            <span class="quick-icon">
                              <QuickIcon type={qp.slotType} />
                            </span>
                            <span class="quick-label">{getQuickLabel(qp)}</span>
                            <span class="quick-sub">
                              {qp.point ? qp.point.name : t(lang, 'quickNotSet')}
                            </span>
                          </button>
                          {qp.point && (
                            <button
                              type="button"
                              class="quick-remove"
                              aria-label={t(lang, 'clearFieldAria')}
                              onClick={(e) => {
                                e.stopPropagation();
                                handleRemoveQuickPlace(qp.id);
                              }}
                            >
                              ×
                            </button>
                          )}
                        </div>
                      ))}
                      <button
                        type="button"
                        class="quick-add-btn"
                        aria-label={t(lang, 'quickAddTitle')}
                        onClick={() => {
                          setEditingQuickId('__new__');
                          setQuickModalQuery('');
                          setQuickModalLabel('');
                        }}
                      >
                        +
                      </button>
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
                              onSelect={() => {
                                setSelectedJourney(j);
                                setMapJourney(j);
                                setDesktopMapActive(true);
                              }}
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

                  {!activeField && !searchResult && (
                    <section class="history-section">
                      <div class="section-header">
                        <span class="section-title">{t(lang, 'historyTitle')}</span>
                        {history.length > 0 && (
                          <button type="button" class="text-action-btn" onClick={handleHistoryClear}>
                            {t(lang, 'historyClear')}
                          </button>
                        )}
                      </div>

                      {history.length === 0 ? (
                        <div class="info-note">{t(lang, 'historyEmpty')}</div>
                      ) : (
                        <div class="history-list">
                          {history.map((item) => (
                            <div key={item.id} class="history-card">
                              <button
                                type="button"
                                class="history-card-main"
                                onClick={() => handleHistorySelect(item)}
                              >
                                <div class="history-timeline">
                                  <div class="ht-row">
                                    <span class="ht-dot dot-from" />
                                    <span class="ht-name">{item.from.name}</span>
                                  </div>
                                  {item.via && (
                                    <div class="ht-row">
                                      <span class="ht-dot dot-via" />
                                      <span class="ht-name">{item.via.name}</span>
                                    </div>
                                  )}
                                  <div class="ht-row">
                                    <span class="ht-dot dot-to" />
                                    <span class="ht-name">{item.to.name}</span>
                                  </div>
                                </div>
                              </button>
                              <button
                                type="button"
                                class="history-delete"
                                aria-label={t(lang, 'clearFieldAria')}
                                onClick={(e) => {
                                  e.stopPropagation();
                                  handleHistoryDelete(item.id);
                                }}
                              >
                                ×
                              </button>
                            </div>
                          ))}
                        </div>
                      )}
                    </section>
                  )}
                </>
              )}
            </>
          )}

          {tab === 'stops' && (
            <>
              <div class="search-card">
                <div class="field-box">
                  <span class="point-dot dot-from" aria-hidden="true" />
                  <input
                    class="field-input"
                    type="text"
                    value={stopQuery}
                    placeholder={t(lang, 'searchPlaceholder')}
                    onInput={(e) => setStopQuery((e.target as HTMLInputElement).value)}
                  />
                  {stopQuery && (
                    <button
                      type="button"
                      class="field-clear"
                      aria-label={t(lang, 'clearFieldAria')}
                      onClick={() => setStopQuery('')}
                    >
                      ×
                    </button>
                  )}
                </div>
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
            <div class="mobile-map-wrap">
              <LazyMapView lang={lang} focusPoint={mapFocus} journey={mapJourney ?? selectedJourney} />
            </div>
          )}

          {tab === 'settings' && (
            <div class="settings-stack">
              <div class="search-card settings-card">
                <div class="settings-title">{t(lang, 'settingsLangTitle')}</div>
                <div class="lang-grid" role="group" aria-label={t(lang, 'settingsLangTitle')}>
                  {SUPPORTED_LANGS.map((code) => (
                    <button
                      key={code}
                      type="button"
                      class={`lang-tile ${lang === code ? 'active' : ''}`}
                      onClick={() => handleLangChange(code)}
                    >
                      {code.toUpperCase()}
                    </button>
                  ))}
                </div>
              </div>

              <div class="search-card settings-card">
                <div class="settings-title">{t(lang, 'settingsDbTitle')}</div>
                {schedule ? (
                  <div class="settings-meta-list">
                    <div class="settings-meta-row">
                      <span>{t(lang, 'settingsVersionLabel')}</span>
                      <strong>{schedule.feedVersion}</strong>
                    </div>
                    <div class="settings-meta-row">
                      <span>{t(lang, 'slotLabel')}</span>
                      <strong>{schedule.activeSlot}</strong>
                    </div>
                    <div class="settings-meta-row">
                      <span>{t(lang, 'stopsCount')}</span>
                      <strong>{schedule.searchIndex.stops.length}</strong>
                    </div>
                    <div class="settings-meta-row">
                      <span>{t(lang, 'streetsCount')}</span>
                      <strong>{schedule.searchIndex.streets.length}</strong>
                    </div>
                    <div class="settings-meta-row">
                      <span>{t(lang, 'tripsCount')}</span>
                      <strong>{schedule.reader.numTrips}</strong>
                    </div>
                  </div>
                ) : (
                  <div class="info-note">
                    {syncStatus === 'error' && syncErrorDetail ? syncErrorDetail : statusText}
                  </div>
                )}

                <button
                  type="button"
                  class="search-submit-btn"
                  disabled={forceRefreshing}
                  onClick={handleForceRefresh}
                >
                  {forceRefreshing
                    ? t(lang, 'settingsRefreshing')
                    : refreshSuccess
                    ? t(lang, 'settingsRefreshed')
                    : t(lang, 'settingsForceRefresh')}
                </button>
              </div>
            </div>
          )}
        </main>

        <nav class="bottom-nav" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'route'}
            class={`bottom-nav-btn ${tab === 'route' ? 'active' : ''}`}
            onClick={() => setTab('route')}
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <circle cx="6" cy="19" r="3" />
              <path d="M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15" />
              <circle cx="18" cy="5" r="3" />
            </svg>
            <span>{t(lang, 'navRoute')}</span>
          </button>

          <button
            type="button"
            role="tab"
            aria-selected={tab === 'map'}
            class={`bottom-nav-btn ${tab === 'map' ? 'active' : ''}`}
            onClick={() => {
              setDesktopMapActive(true);
              setTab('map');
            }}
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <polygon points="1 6 1 22 8 18 16 22 23 18 23 2 16 6 8 2 1 6" />
              <line x1="8" y1="2" x2="8" y2="18" />
              <line x1="16" y1="6" x2="16" y2="22" />
            </svg>
            <span>{t(lang, 'navMap')}</span>
          </button>

          <button
            type="button"
            role="tab"
            aria-selected={tab === 'stops'}
            class={`bottom-nav-btn ${tab === 'stops' ? 'active' : ''}`}
            onClick={() => setTab('stops')}
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <circle cx="12" cy="12" r="9" />
              <polyline points="12 7 12 12 15 14" />
            </svg>
            <span>{t(lang, 'navTimetables')}</span>
          </button>

          <button
            type="button"
            role="tab"
            aria-selected={tab === 'settings'}
            class={`bottom-nav-btn ${tab === 'settings' ? 'active' : ''}`}
            onClick={() => setTab('settings')}
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <circle cx="12" cy="12" r="3" />
              <path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z" />
            </svg>
            <span>{t(lang, 'navSettings')}</span>
          </button>
        </nav>
      </div>

      <aside class="desktop-map-pane">
        {showDesktopMap ? (
          <LazyMapView lang={lang} focusPoint={mapFocus} journey={mapJourney ?? selectedJourney} />
        ) : (
          <div class="desktop-map-placeholder">
            <div class="dmp-icon" aria-hidden="true">
              <svg width="44" height="44" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round">
                <polygon points="1 6 1 22 8 18 16 22 23 18 23 2 16 6 8 2 1 6" />
                <line x1="8" y1="2" x2="8" y2="18" />
                <line x1="16" y1="6" x2="16" y2="22" />
              </svg>
            </div>
            <h3>{t(lang, 'desktopMapTitle')}</h3>
            <p>{t(lang, 'desktopMapSub')}</p>
            <button
              type="button"
              class="btn-retry"
              onClick={() => setDesktopMapActive(true)}
            >
              {t(lang, 'desktopMapOpenBtn')}
            </button>
          </div>
        )}
      </aside>

      {editingQuickId && (
        <div class="modal-backdrop" onClick={() => setEditingQuickId(null)}>
          <div class="modal-sheet" onClick={(e) => e.stopPropagation()}>
            <div class="modal-head">
              <strong>
                {editingQuickId === '__new__' ? t(lang, 'quickAddTitle') : t(lang, 'quickSetTitle')}
              </strong>
              <button type="button" class="field-clear" onClick={() => setEditingQuickId(null)}>
                ×
              </button>
            </div>
            {editingQuickId === '__new__' && (
              <input
                class="field"
                type="text"
                value={quickModalLabel}
                placeholder={t(lang, 'quickLabelPlaceholder')}
                onInput={(e) => setQuickModalLabel((e.target as HTMLInputElement).value)}
              />
            )}
            <input
              class="field"
              type="text"
              value={quickModalQuery}
              placeholder={t(lang, 'searchPlaceholder')}
              onInput={(e) => setQuickModalQuery((e.target as HTMLInputElement).value)}
            />
            <div class="results-list modal-results">
              {quickModalSuggestions.map((entry) => (
                <button
                  key={`${entry.kind}-${entry.idx}`}
                  type="button"
                  class="result-item"
                  onClick={() => handleSaveQuickPick(entry)}
                >
                  <div class="result-top">
                    <span class="result-name">{entry.name}</span>
                    <span class={`badge ${entry.kind === 'street' ? 'street' : ''}`}>
                      {entry.kind === 'stop' ? t(lang, 'stopBadge') : t(lang, 'streetBadge')}
                    </span>
                  </div>
                </button>
              ))}
            </div>
          </div>
        </div>
      )}

      <IosInstallBanner lang={lang} />
    </div>
  );
}
