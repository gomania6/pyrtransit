(() => {
  'use strict';

  const REPO = 'gomania6/pyrtransit';
  const RELEASES_URL = `https://api.github.com/repos/${REPO}/releases?per_page=100`;
  const RUNS_URL = `https://api.github.com/repos/${REPO}/actions/runs?per_page=10`;

  const RELEASE_CATEGORIES = [
    {
      id: 'app',
      tag: 'app',
      titleKey: 'datacenter.cat.app.title',
      descKey: 'datacenter.cat.app.desc',
      expectedAssets: ['PyrTransit.apk']
    },
    {
      id: 'scheduleLatest',
      tag: 'schedule-latest',
      titleKey: 'datacenter.cat.scheduleLatest.title',
      descKey: 'datacenter.cat.scheduleLatest.desc',
      expectedAssets: ['raptor_engine.bin.gz', 'ui_meta.db.gz', 'version.json']
    },
    {
      id: 'schedulePrev',
      tag: 'schedule-prev',
      titleKey: 'datacenter.cat.schedulePrev.title',
      descKey: 'datacenter.cat.schedulePrev.desc',
      expectedAssets: ['raptor_engine.bin.gz', 'ui_meta.db.gz', 'version.json']
    },
    {
      id: 'mapV1',
      tag: 'map-v1',
      titleKey: 'datacenter.cat.mapV1.title',
      descKey: 'datacenter.cat.mapV1.desc',
      expectedAssets: [
        'poznan.pmtiles',
        'pedestrian_graph.bin.gz',
        'poznan_addresses.db.gz',
        'map_version.json'
      ]
    }
  ];

  const cache = {
    releases: {
      data: null,
      error: null,
      lastSuccessAt: null,
      lastAttemptAt: null,
      isStale: false
    },
    runs: {
      data: null,
      error: null,
      lastSuccessAt: null,
      lastAttemptAt: null,
      isStale: false
    }
  };

  function extractSha256(digest) {
    if (typeof digest !== 'string' || !digest.trim()) return null;
    const trimmed = digest.trim();
    if (trimmed.toLowerCase().startsWith('sha256:')) {
      return trimmed.slice(7);
    }
    return trimmed;
  }

  function getLatestAssetTimestamp(release) {
    if (!release || !Array.isArray(release.assets)) return null;
    let latest = null;
    release.assets.forEach((a) => {
      if (a && a.updated_at && (!latest || a.updated_at > latest)) {
        latest = a.updated_at;
      }
    });
    return latest;
  }

  async function fetchJson(url) {
    const res = await fetch(url, {
      headers: {
        Accept: 'application/vnd.github+json'
      }
    });

    const remaining = res.headers.get('X-RateLimit-Remaining');
    if (res.status === 429 || (res.status === 403 && remaining === '0')) {
      const err = new Error('RATE_LIMIT');
      err.code = 'RATE_LIMIT';
      throw err;
    }

    if (!res.ok) {
      const err = new Error(`HTTP_${res.status}`);
      err.code = `HTTP_${res.status}`;
      throw err;
    }

    return res.json();
  }

  function snapshotEntry(entry) {
    return {
      data: entry.data,
      error: entry.error,
      lastSuccessAt: entry.lastSuccessAt,
      lastAttemptAt: entry.lastAttemptAt,
      isStale: entry.isStale
    };
  }

  async function fetchReleases(force = false) {
    const entry = cache.releases;
    if (!force && entry.data !== null && !entry.error) {
      return snapshotEntry(entry);
    }

    const attemptAt = new Date().toISOString();
    entry.lastAttemptAt = attemptAt;

    try {
      const data = await fetchJson(RELEASES_URL);
      entry.data = Array.isArray(data) ? data : [];
      entry.error = null;
      entry.lastSuccessAt = attemptAt;
      entry.isStale = false;
    } catch (err) {
      entry.error = err;
      // Preserve last successful response as stale data when refresh fails
      entry.isStale = entry.data !== null;
    }

    return snapshotEntry(entry);
  }

  async function fetchWorkflowRuns(force = false) {
    const entry = cache.runs;
    if (!force && entry.data !== null && !entry.error) {
      return snapshotEntry(entry);
    }

    const attemptAt = new Date().toISOString();
    entry.lastAttemptAt = attemptAt;

    try {
      const json = await fetchJson(RUNS_URL);
      entry.data = Array.isArray(json.workflow_runs) ? json.workflow_runs : [];
      entry.error = null;
      entry.lastSuccessAt = attemptAt;
      entry.isStale = false;
    } catch (err) {
      entry.error = err;
      // Preserve last successful response as stale data when refresh fails
      entry.isStale = entry.data !== null;
    }

    return snapshotEntry(entry);
  }

  function evaluateCategories(releases, error) {
    const hasData = Array.isArray(releases);

    return RELEASE_CATEGORIES.map((cat) => {
      if (!hasData) {
        return {
          category: cat,
          status: error ? 'failed' : 'unknown',
          release: null,
          latestAssetUpdate: null,
          expected: cat.expectedAssets.map((name) => ({
            name,
            status: 'unknown',
            asset: null,
            sha256: null
          })),
          additional: []
        };
      }

      const release = releases.find((r) => r && r.tag_name === cat.tag);
      if (!release) {
        return {
          category: cat,
          status: 'missing',
          release: null,
          latestAssetUpdate: null,
          expected: cat.expectedAssets.map((name) => ({
            name,
            status: 'missing',
            asset: null,
            sha256: null
          })),
          additional: []
        };
      }

      const assets = Array.isArray(release.assets) ? release.assets : [];
      const assetMap = new Map(assets.map((a) => [a.name, a]));
      const latestAssetUpdate = getLatestAssetTimestamp(release);

      const expected = cat.expectedAssets.map((name) => {
        const asset = assetMap.get(name) || null;
        return {
          name,
          status: asset ? 'available' : 'missing',
          asset,
          sha256: asset ? extractSha256(asset.digest) : null
        };
      });

      const expectedSet = new Set(cat.expectedAssets);
      const additional = assets
        .filter((a) => !expectedSet.has(a.name))
        .map((asset) => ({
          name: asset.name,
          status: 'available',
          asset,
          sha256: extractSha256(asset.digest)
        }));

      const availableCount = expected.filter((e) => e.status === 'available').length;
      let status = 'missing';
      if (availableCount === expected.length && expected.length > 0) {
        status = 'available';
      } else if (availableCount > 0) {
        status = 'partial';
      }

      return {
        category: cat,
        status,
        release,
        latestAssetUpdate,
        expected,
        additional
      };
    });
  }

  function classifyWorkflowRun(run) {
    if (!run || typeof run !== 'object') return 'unknown';
    if (run.status === 'in_progress' || run.status === 'queued' || run.status === 'waiting') {
      return 'inProgress';
    }
    if (run.status === 'completed') {
      if (run.conclusion === 'success') return 'success';
      if (run.conclusion === 'cancelled' || run.conclusion === 'skipped') return 'cancelled';
      if (
        run.conclusion === 'failure' ||
        run.conclusion === 'timed_out' ||
        run.conclusion === 'startup_failure' ||
        run.conclusion === 'action_required'
      ) {
        return 'failed';
      }
    }
    return 'unknown';
  }

  function categorizeReleasesForChangelog(releases) {
    const groups = { app: [], schedule: [], map: [] };
    if (!Array.isArray(releases)) return groups;

    releases.forEach((rel) => {
      if (!rel || rel.draft) return;
      const tag = String(rel.tag_name || '').toLowerCase();
      if (tag === 'schedule-latest' || tag === 'schedule-prev' || tag.startsWith('schedule')) {
        groups.schedule.push(rel);
      } else if (tag === 'map-v1' || tag.startsWith('map')) {
        groups.map.push(rel);
      } else {
        groups.app.push(rel);
      }
    });

    return groups;
  }

  window.PyrGitHub = {
    REPO,
    RELEASE_CATEGORIES,
    fetchReleases,
    fetchWorkflowRuns,
    evaluateCategories,
    classifyWorkflowRun,
    categorizeReleasesForChangelog,
    extractSha256,
    getLatestAssetTimestamp
  };
})();
