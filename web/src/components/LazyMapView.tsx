import { useEffect, useRef, useState } from 'preact/hooks';
import type { Map as MapLibreMap } from 'maplibre-gl';
import type { Lang } from '../i18n';
import { t } from '../i18n';
import type { WebJourney } from '../engine/RaptorWebEngine';

const PMTILES_URL = 'https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan.pmtiles';
const POZNAN_CENTER: [number, number] = [16.9252, 52.4064];
const SEGMENT_COLORS = ['#2ecc71', '#3b82f6', '#f59e0b', '#a855f7'];

interface LazyMapViewProps {
  lang: Lang;
  focusPoint?: { lat: number; lon: number; label: string } | null;
  journey?: WebJourney | null;
}

export function LazyMapView({ lang, focusPoint, journey }: LazyMapViewProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<MapLibreMap | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    let mapInstance: MapLibreMap | null = null;

    async function initMap() {
      try {
        setLoading(true);
        setError(null);

        const [{ default: maplibregl }, { Protocol }] = await Promise.all([
          import('maplibre-gl'),
          import('pmtiles'),
          import('maplibre-gl/dist/maplibre-gl.css'),
        ]);

        if (cancelled || !containerRef.current) return;

        const protocol = new Protocol();
        maplibregl.addProtocol('pmtiles', protocol.tile);

        const center: [number, number] = focusPoint
          ? [focusPoint.lon, focusPoint.lat]
          : POZNAN_CENTER;

        const map = new maplibregl.Map({
          container: containerRef.current,
          center,
          zoom: focusPoint ? 15 : 12.5,
          attributionControl: false,
          style: {
            version: 8,
            sources: {
              protomaps: {
                type: 'vector',
                url: `pmtiles://${PMTILES_URL}`,
              },
            },
            layers: [
              {
                id: 'background',
                type: 'background',
                paint: { 'background-color': '#0d1711' },
              },
              {
                id: 'water',
                type: 'fill',
                source: 'protomaps',
                'source-layer': 'water',
                paint: { 'fill-color': '#102c38' },
              },
              {
                id: 'landuse-park',
                type: 'fill',
                source: 'protomaps',
                'source-layer': 'landuse',
                filter: ['in', 'kind', 'park', 'forest', 'grass', 'garden'],
                paint: { 'fill-color': '#122a1c' },
              },
              {
                id: 'buildings',
                type: 'fill',
                source: 'protomaps',
                'source-layer': 'buildings',
                minzoom: 13,
                paint: { 'fill-color': '#18281f', 'fill-opacity': 0.85 },
              },
              {
                id: 'roads-minor',
                type: 'line',
                source: 'protomaps',
                'source-layer': 'roads',
                filter: ['!=', 'kind', 'highway'],
                paint: {
                  'line-color': '#263d30',
                  'line-width': ['interpolate', ['linear'], ['zoom'], 11, 0.6, 15, 2.2],
                },
              },
              {
                id: 'roads-major',
                type: 'line',
                source: 'protomaps',
                'source-layer': 'roads',
                filter: ['in', 'kind', 'highway', 'major_road'],
                paint: {
                  'line-color': '#2e5740',
                  'line-width': ['interpolate', ['linear'], ['zoom'], 10, 1.2, 15, 3.6],
                },
              },
              {
                id: 'transit-rail',
                type: 'line',
                source: 'protomaps',
                'source-layer': 'transit',
                paint: {
                  'line-color': '#1db954',
                  'line-width': 1.8,
                  'line-opacity': 0.75,
                },
              },
            ],
          },
        });

        map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');

        map.on('load', () => {
          if (cancelled) return;

          if (journey && journey.legs.length > 0) {
            const features: Array<{
              type: 'Feature';
              properties: { kind: string; color: string };
              geometry: { type: 'LineString'; coordinates: Array<[number, number]> };
            }> = [];
            const bounds = new maplibregl.LngLatBounds();
            let transitIdx = 0;

            for (const leg of journey.legs) {
              if (leg.kind === 'walk') {
                const coords: Array<[number, number]> = [
                  [leg.fromLon, leg.fromLat],
                  [leg.toLon, leg.toLat],
                ];
                coords.forEach((c) => bounds.extend(c));
                features.push({
                  type: 'Feature',
                  properties: { kind: 'walk', color: '#98b2a2' },
                  geometry: { type: 'LineString', coordinates: coords },
                });
              } else {
                const color = SEGMENT_COLORS[transitIdx % SEGMENT_COLORS.length];
                transitIdx++;
                const coords: Array<[number, number]> = leg.stops.map((s) => [s.lon, s.lat]);
                coords.forEach((c) => bounds.extend(c));
                features.push({
                  type: 'Feature',
                  properties: { kind: 'transit', color },
                  geometry: { type: 'LineString', coordinates: coords },
                });

                new maplibregl.Marker({ color })
                  .setLngLat([leg.boardingStop.lon, leg.boardingStop.lat])
                  .addTo(map);
                new maplibregl.Marker({ color })
                  .setLngLat([leg.alightingStop.lon, leg.alightingStop.lat])
                  .addTo(map);
              }
            }

            map.addSource('route-source', {
              type: 'geojson',
              data: { type: 'FeatureCollection', features },
            });

            map.addLayer({
              id: 'route-walk',
              type: 'line',
              source: 'route-source',
              filter: ['==', 'kind', 'walk'],
              paint: {
                'line-color': '#98b2a2',
                'line-width': 3,
                'line-dasharray': [2, 2],
              },
            });

            map.addLayer({
              id: 'route-transit',
              type: 'line',
              source: 'route-source',
              filter: ['==', 'kind', 'transit'],
              layout: { 'line-join': 'round', 'line-cap': 'round' },
              paint: {
                'line-color': ['get', 'color'],
                'line-width': 5,
              },
            });

            if (!bounds.isEmpty()) {
              map.fitBounds(bounds, { padding: 48, maxZoom: 15.5, duration: 0 });
            }
          } else if (focusPoint) {
            new maplibregl.Marker({ color: '#2ecc71' })
              .setLngLat([focusPoint.lon, focusPoint.lat])
              .addTo(map);
          }

          setLoading(false);
        });

        map.on('error', () => {
          if (!cancelled) setLoading(false);
        });

        mapInstance = map;
        mapRef.current = map;
      } catch (err) {
        if (!cancelled) {
          setError(err instanceof Error ? err.message : t(lang, 'mapError'));
          setLoading(false);
        }
      }
    }

    initMap();

    return () => {
      cancelled = true;
      if (mapInstance) {
        mapInstance.remove();
      }
      mapRef.current = null;
    };
  }, [focusPoint?.lat, focusPoint?.lon, journey]);

  const handleRecenter = () => {
    if (mapRef.current) {
      mapRef.current.flyTo({ center: POZNAN_CENTER, zoom: 12.5 });
    }
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
      <div class="map-toolbar">
        <span>{t(lang, 'mapHint')}</span>
        <button type="button" class="btn-retry" onClick={handleRecenter}>
          {t(lang, 'mapCenterBtn')}
        </button>
      </div>
      <div class="map-wrap">
        <div ref={containerRef} class="map-canvas" />
        {(loading || error) && (
          <div class="map-overlay">
            <span>{error ? `${t(lang, 'mapError')}: ${error}` : t(lang, 'mapLoading')}</span>
          </div>
        )}
      </div>
    </div>
  );
}
