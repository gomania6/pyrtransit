(() => {
  'use strict';

  const SHOTS = [
    { src: 'screenshots/home.jpg', titleKey: 'gallery.s0.title', descKey: 'gallery.s0.desc' },
    { src: 'screenshots/results.jpg', titleKey: 'gallery.s1.title', descKey: 'gallery.s1.desc' },
    { src: 'screenshots/details.jpg', titleKey: 'gallery.s2.title', descKey: 'gallery.s2.desc' },
    { src: 'screenshots/route-map.jpg', titleKey: 'gallery.s3.title', descKey: 'gallery.s3.desc' },
    { src: 'screenshots/live-map.jpg', titleKey: 'gallery.s4.title', descKey: 'gallery.s4.desc' },
    { src: 'screenshots/timetables.jpg', titleKey: 'gallery.s5.title', descKey: 'gallery.s5.desc' }
  ];

  const FOCUSABLE_SELECTOR =
    'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])';

  const state = {
    appInfo: null,
    releasesResult: null,
    runsResult: null,
    activeChangelogTab: 'app',
    shotIndex: 0,
    lastFocusEl: null,
    touchStartX: null,
    isRefreshingReleases: false,
    isRefreshingRuns: false
  };

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = text;
    return node;
  }

  /* ==========================================================================
     Clipboard (Reliable with Fallback + Explicit Error Feedback)
     ========================================================================== */

  function fallbackCopyText(text) {
    const textarea = document.createElement('textarea');
    textarea.value = text;
    textarea.setAttribute('readonly', '');
    textarea.style.position = 'fixed';
    textarea.style.top = '-9999px';
    textarea.style.left = '-9999px';
    textarea.style.opacity = '0';
    document.body.appendChild(textarea);

    let copied = false;
    try {
      textarea.focus();
      textarea.select();
      textarea.setSelectionRange(0, text.length);
      copied = document.execCommand('copy');
    } catch (_) {
      copied = false;
    } finally {
      document.body.removeChild(textarea);
    }
    return copied;
  }

  async function copyText(text, btn) {
    if (!text) return false;
    const i18n = window.PyrI18n;
    let succeeded = false;

    if (navigator.clipboard && window.isSecureContext && typeof navigator.clipboard.writeText === 'function') {
      try {
        await navigator.clipboard.writeText(text);
        succeeded = true;
      } catch (_) {
        succeeded = false;
      }
    }

    if (!succeeded) {
      succeeded = fallbackCopyText(text);
    }

    if (btn) {
      if (btn._copyTimer) clearTimeout(btn._copyTimer);
      btn.classList.remove('btn-copy-error');
      if (succeeded) {
        btn.textContent = i18n.t('common.copied');
      } else {
        btn.classList.add('btn-copy-error');
        btn.textContent = i18n.t('common.copyFailed');
      }
      btn._copyTimer = setTimeout(() => {
        btn.classList.remove('btn-copy-error');
        btn.textContent = i18n.t('common.copy');
        btn._copyTimer = null;
      }, succeeded ? 1600 : 2400);
    }

    return succeeded;
  }

  function statusBadgeClass(status) {
    switch (status) {
      case 'available':
      case 'success':
        return 'status-badge badge-ok';
      case 'partial':
      case 'inProgress':
        return 'status-badge badge-warn';
      case 'missing':
      case 'failed':
        return 'status-badge badge-err';
      case 'cancelled':
      case 'unknown':
      default:
        return 'status-badge badge-muted';
    }
  }

  function renderTimestamps(res, successElId, attemptRowId, attemptElId) {
    const i18n = window.PyrI18n;
    const successEl = document.getElementById(successElId);
    const attemptRow = document.getElementById(attemptRowId);
    const attemptEl = document.getElementById(attemptElId);

    if (successEl) {
      successEl.textContent = res && res.lastSuccessAt ? i18n.formatDateTime(res.lastSuccessAt) : '—';
    }
    if (attemptRow && attemptEl) {
      const showAttempt = Boolean(res && res.lastAttemptAt && res.lastAttemptAt !== res.lastSuccessAt);
      attemptRow.hidden = !showAttempt;
      if (showAttempt) {
        attemptEl.textContent = i18n.formatDateTime(res.lastAttemptAt);
      }
    }
  }

  /* ==========================================================================
     Hero Release Metadata Hydration
     ========================================================================== */

  // Тег app постоянный, поэтому привязываем описание версии к содержимому APK.
  function matchingAppInfo(release) {
    if (release?.tag_name !== 'app' || !state.appInfo?.sha256) return null;
    const apk = release.assets?.find((asset) => asset.name === 'PyrTransit.apk');
    const sha = window.PyrGitHub.extractSha256(apk?.digest);
    return sha?.toLowerCase() === state.appInfo.sha256 ? state.appInfo : null;
  }

  function renderHeroRelease() {
    const i18n = window.PyrI18n;
    const gh = window.PyrGitHub;
    const summaryEl = document.getElementById('hero-release-summary');
    const downloadBtn = document.getElementById('hero-download-btn');
    const releaseLink = document.getElementById('hero-release-link');
    const shaEl = document.getElementById('hero-sha-value');
    const copyBtn = document.getElementById('hero-copy-sha');

    const res = state.releasesResult;
    if (!res || !Array.isArray(res.data)) {
      if (summaryEl) summaryEl.textContent = 'PyrTransit.apk • Android 8.0+';
      if (shaEl) {
        shaEl.textContent = res && res.error
          ? i18n.t('datacenter.status.failed')
          : i18n.t('datacenter.loadingShort');
      }
      if (copyBtn) copyBtn.disabled = true;
      return;
    }

    const appRelease = res.data.find((r) => r && r.tag_name === 'app');
    const apkAsset = appRelease && Array.isArray(appRelease.assets)
      ? appRelease.assets.find((a) => a.name === 'PyrTransit.apk')
      : null;

    if (apkAsset) {
      if (downloadBtn && apkAsset.browser_download_url) {
        downloadBtn.href = apkAsset.browser_download_url;
      }
      if (releaseLink && appRelease.html_url) {
        releaseLink.href = appRelease.html_url;
      }

      const updatedDate = i18n.formatDate(apkAsset.updated_at || appRelease.published_at);
      const sizeStr = i18n.formatBytes(apkAsset.size);
      if (summaryEl) {
        const info = matchingAppInfo(appRelease);
        const label = info ? `PyrTransit ${info.version}` : apkAsset.name;
        summaryEl.textContent = `${label} • ${sizeStr} • ${updatedDate} • Android 8.0+`;
      }

      const sha = gh.extractSha256(apkAsset.digest);
      if (shaEl) {
        shaEl.textContent = sha || i18n.t('common.notPublished');
      }
      if (copyBtn) {
        copyBtn.disabled = !sha;
        copyBtn.dataset.copyValue = sha || '';
      }
    } else {
      if (summaryEl) summaryEl.textContent = 'PyrTransit.apk • Android 8.0+';
      if (shaEl) shaEl.textContent = i18n.t('common.notPublished');
      if (copyBtn) copyBtn.disabled = true;
    }
  }

  /* ==========================================================================
     D. Data Center Rendering (Including Additional Release Assets)
     ========================================================================== */

  function buildAssetRow(item, isSecondary = false) {
    const i18n = window.PyrI18n;
    const isMissing = item.status === 'missing';
    let rowClass = 'dc-asset-row';
    if (isMissing) rowClass += ' asset-missing';
    if (isSecondary) rowClass += ' asset-secondary';

    const row = el('div', rowClass);

    const top = el('div', 'dc-asset-top');
    const left = el('div', 'dc-tag-row');
    left.appendChild(el('span', 'dc-asset-name', item.name));

    if (!isSecondary) {
      const badgeKey = `datacenter.status.${item.status}`;
      left.appendChild(el('span', statusBadgeClass(item.status), i18n.t(badgeKey)));
    }
    top.appendChild(left);

    const right = el('div', 'dc-asset-right');
    if (item.asset) {
      right.appendChild(el('span', 'dc-asset-size', i18n.formatBytes(item.asset.size)));
      if (item.asset.browser_download_url) {
        const dl = el('a', 'dc-download-link', i18n.t('common.download'));
        dl.href = item.asset.browser_download_url;
        dl.rel = 'noopener noreferrer';
        dl.setAttribute('download', item.name);
        right.appendChild(dl);
      }
    }
    top.appendChild(right);
    row.appendChild(top);

    if (item.asset) {
      const hashLine = el('div', 'dc-asset-hash');
      const leftHash = el('span');
      leftHash.appendChild(document.createTextNode(`${i18n.t('datacenter.checksum')} `));
      if (item.sha256) {
        const shortHash = `${item.sha256.slice(0, 16)}…${item.sha256.slice(-8)}`;
        const codeEl = el('code', '', shortHash);
        codeEl.title = item.sha256;
        leftHash.appendChild(codeEl);
      } else {
        leftHash.appendChild(el('code', '', i18n.t('common.notPublished')));
      }
      hashLine.appendChild(leftHash);

      if (item.sha256) {
        const copyBtn = el('button', 'btn-mini-light', i18n.t('common.copy'));
        copyBtn.type = 'button';
        copyBtn.addEventListener('click', () => copyText(item.sha256, copyBtn));
        hashLine.appendChild(copyBtn);
      }
      row.appendChild(hashLine);
    }

    return row;
  }

  function renderDataCenter() {
    const i18n = window.PyrI18n;
    const gh = window.PyrGitHub;
    const grid = document.getElementById('dc-grid');
    const banner = document.getElementById('dc-banner');

    if (!grid) return;

    const res = state.releasesResult;
    renderTimestamps(res, 'dc-last-success', 'dc-attempt-row', 'dc-last-attempt');

    if (banner) {
      if (res && res.error) {
        banner.hidden = false;
        const isWarn = res.isStale || res.error.code === 'RATE_LIMIT';
        banner.className = isWarn ? 'api-banner banner-warn' : 'api-banner';
        banner.textContent = '';

        const errText = res.isStale
          ? i18n.t('datacenter.staleWarning')
          : res.error.code === 'RATE_LIMIT'
            ? i18n.t('datacenter.errorRateLimit')
            : i18n.t('datacenter.errorGeneric');

        const link = el('a', '', 'GitHub Releases ↗');
        link.href = `https://github.com/${gh.REPO}/releases`;
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
        banner.appendChild(el('span', '', errText));
        banner.appendChild(link);
      } else {
        banner.hidden = true;
      }
    }

    const evaluated = gh.evaluateCategories(res ? res.data : null, res ? res.error : null);
    grid.textContent = '';

    evaluated.forEach((entry) => {
      const card = el('article', 'dc-card');

      // Card Header
      const header = el('div', 'dc-card-header');
      const titleGroup = el('div', 'dc-card-title-group');
      const tagRow = el('div', 'dc-tag-row');
      tagRow.appendChild(el('span', 'tag-pill', entry.category.tag));
      titleGroup.appendChild(tagRow);
      titleGroup.appendChild(el('h3', '', i18n.t(entry.category.titleKey)));
      titleGroup.appendChild(el('p', 'dc-card-desc', i18n.t(entry.category.descKey)));
      if (entry.category.id === 'scheduleLatest' && state.appInfo?.scheduleSha256) {
        const manifest = entry.expected.find((file) => file.name === 'version.json');
        const { scheduleSha256, stopsCount, tripsCount } = state.appInfo;
        if (manifest?.sha256 === scheduleSha256) {
          const format = new Intl.NumberFormat(i18n.getLocale());
          const stats = i18n.t('datacenter.scheduleStats')
            .replace('{stops}', format.format(stopsCount))
            .replace('{trips}', format.format(tripsCount));
          titleGroup.appendChild(el('p', 'dc-card-desc', stats));
        }
      }
      header.appendChild(titleGroup);

      header.appendChild(
        el('span', statusBadgeClass(entry.status), i18n.t(`datacenter.status.${entry.status}`))
      );
      card.appendChild(header);

      // Dates box
      if (entry.release) {
        const dates = el('div', 'dc-dates');
        const pubSpan = el('span');
        pubSpan.appendChild(el('strong', '', `${i18n.t('datacenter.publishedAt')} `));
        pubSpan.appendChild(document.createTextNode(i18n.formatDateTime(entry.release.published_at)));
        dates.appendChild(pubSpan);

        if (entry.latestAssetUpdate) {
          const updSpan = el('span');
          updSpan.appendChild(el('strong', '', `${i18n.t('datacenter.assetsUpdated')} `));
          updSpan.appendChild(document.createTextNode(i18n.formatDateTime(entry.latestAssetUpdate)));
          dates.appendChild(updSpan);
        }
        card.appendChild(dates);
      } else if (entry.status === 'missing') {
        card.appendChild(el('p', 'dc-card-desc', i18n.t('datacenter.missingReleaseNote')));
      }

      // Expected assets
      const assetsWrap = el('div', 'dc-assets-list');
      entry.expected.forEach((item) => {
        assetsWrap.appendChild(buildAssetRow(item, false));
      });
      card.appendChild(assetsWrap);

      // Additional release assets (visually secondary, collapsible)
      if (entry.additional && entry.additional.length > 0) {
        const details = el('details', 'dc-additional');
        const summary = el(
          'summary',
          'dc-additional-summary',
          `${i18n.t('datacenter.additionalAssets')} (${entry.additional.length})`
        );
        details.appendChild(summary);

        const extraList = el('div', 'dc-additional-list');
        entry.additional.forEach((item) => {
          extraList.appendChild(buildAssetRow(item, true));
        });
        details.appendChild(extraList);
        card.appendChild(details);
      }

      // Footer
      const footer = el('div', 'dc-card-footer');
      const info = matchingAppInfo(entry.release);
      const releaseName = info ? `PyrTransit ${info.version}` : entry.release?.name || entry.category.tag;
      footer.appendChild(el('span', 'mono-meta', releaseName));

      const ghLink = el('a', 'dc-gh-link', i18n.t('common.viewOnGithub'));
      ghLink.href = entry.release && entry.release.html_url
        ? entry.release.html_url
        : `https://github.com/${gh.REPO}/releases/tag/${encodeURIComponent(entry.category.tag)}`;
      ghLink.target = '_blank';
      ghLink.rel = 'noopener noreferrer';
      footer.appendChild(ghLink);

      card.appendChild(footer);
      grid.appendChild(card);
    });
  }

  /* ==========================================================================
     F. Infrastructure Status (GitHub Actions)
     ========================================================================== */

  function renderInfrastructureStatus() {
    const i18n = window.PyrI18n;
    const gh = window.PyrGitHub;
    const container = document.getElementById('status-container');
    const banner = document.getElementById('status-banner');
    if (!container) return;

    const res = state.runsResult;
    renderTimestamps(res, 'status-last-success', 'status-attempt-row', 'status-last-attempt');

    if (banner) {
      if (res && res.error) {
        banner.hidden = false;
        const isWarn = res.isStale || res.error.code === 'RATE_LIMIT';
        banner.className = isWarn ? 'api-banner banner-warn' : 'api-banner';
        banner.textContent = '';

        const errText = res.isStale
          ? i18n.t('status.staleWarning')
          : res.error.code === 'RATE_LIMIT'
            ? i18n.t('datacenter.errorRateLimit')
            : i18n.t('status.error');

        banner.appendChild(el('span', '', errText));
        const link = el('a', '', 'GitHub Actions ↗');
        link.href = `https://github.com/${gh.REPO}/actions`;
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
        banner.appendChild(link);
      } else {
        banner.hidden = true;
      }
    }

    container.textContent = '';

    if (!res || !Array.isArray(res.data)) {
      container.appendChild(el('div', 'changelog-empty', i18n.t('status.error')));
      return;
    }

    const runs = res.data;
    if (runs.length === 0) {
      container.appendChild(el('div', 'changelog-empty', i18n.t('status.empty')));
      return;
    }

    const table = el('table', 'status-table');
    const thead = el('thead');
    const headRow = el('tr');
    [
      'status.colWorkflow',
      'status.colTrigger',
      'status.colCompleted',
      'status.colConclusion',
      'status.colLink'
    ].forEach((k) => {
      headRow.appendChild(el('th', '', i18n.t(k)));
    });
    thead.appendChild(headRow);
    table.appendChild(thead);

    const tbody = el('tbody');
    runs.forEach((run) => {
      const tr = el('tr');

      tr.appendChild(el('td', 'run-name', run.name || 'Workflow'));

      const tdEvent = el('td');
      tdEvent.appendChild(el('span', 'run-event', run.event || '—'));
      tr.appendChild(tdEvent);

      tr.appendChild(el('td', 'run-time', i18n.formatDateTime(run.updated_at || run.created_at)));

      const conclusion = gh.classifyWorkflowRun(run);
      const tdStatus = el('td');
      tdStatus.appendChild(
        el('span', statusBadgeClass(conclusion), i18n.t(`status.label.${conclusion}`))
      );
      tr.appendChild(tdStatus);

      const tdLink = el('td');
      if (run.html_url) {
        const a = el('a', 'run-link', i18n.t('status.openRun'));
        a.href = run.html_url;
        a.target = '_blank';
        a.rel = 'noopener noreferrer';
        tdLink.appendChild(a);
      } else {
        tdLink.textContent = '—';
      }
      tr.appendChild(tdLink);

      tbody.appendChild(tr);
    });

    table.appendChild(tbody);
    container.appendChild(table);
  }

  /* ==========================================================================
     G. Changelog Rendering
     ========================================================================== */

  function renderChangelog() {
    const i18n = window.PyrI18n;
    const gh = window.PyrGitHub;
    const panel = document.getElementById('changelog-panel');
    if (!panel) return;

    panel.textContent = '';

    const res = state.releasesResult;
    if (!res || !Array.isArray(res.data)) {
      panel.appendChild(el('div', 'changelog-empty', i18n.t('changelog.error')));
      return;
    }

    const groups = gh.categorizeReleasesForChangelog(res.data);
    const items = groups[state.activeChangelogTab] || [];

    if (items.length === 0) {
      panel.appendChild(el('div', 'changelog-empty', i18n.t('changelog.emptyCategory')));
      return;
    }

    items.forEach((rel) => {
      const entry = el('article', 'changelog-entry');
      const top = el('div', 'changelog-entry-top');

      const titleWrap = el('div', 'changelog-entry-title');
      titleWrap.appendChild(el('span', 'tag-pill', rel.tag_name || 'release'));
      const info = matchingAppInfo(rel);
      titleWrap.appendChild(el('h3', '', info ? `PyrTransit ${info.version}` : rel.name || rel.tag_name));
      top.appendChild(titleWrap);

      const latestDate = gh.getLatestAssetTimestamp(rel) || rel.published_at;
      top.appendChild(el('span', 'run-time', i18n.formatDateTime(latestDate)));
      entry.appendChild(top);

      const notes = info?.changelogI18n?.[i18n.getLang()] || info?.changelog;
      const bodyText = notes?.join('\n') || rel.body?.trim() || i18n.t('changelog.noDescription');
      entry.appendChild(el('p', 'changelog-body', bodyText));

      const downloads = el('div', 'changelog-downloads');
      if (Array.isArray(rel.assets)) {
        rel.assets.slice(0, 6).forEach((asset) => {
          if (!asset.browser_download_url) return;
          const a = el('a', 'dc-download-link', `${asset.name} (${i18n.formatBytes(asset.size)})`);
          a.href = asset.browser_download_url;
          a.rel = 'noopener noreferrer';
          a.setAttribute('download', asset.name);
          downloads.appendChild(a);
        });
      }
      if (rel.html_url) {
        const ghLink = el('a', 'btn-mini-light', i18n.t('common.viewOnGithub'));
        ghLink.href = rel.html_url;
        ghLink.target = '_blank';
        ghLink.rel = 'noopener noreferrer';
        downloads.appendChild(ghLink);
      }

      entry.appendChild(downloads);
      panel.appendChild(entry);
    });
  }

  /* ==========================================================================
     Lightbox (Focus Trap, Background Inert, Keyboard & Touch Swipe)
     ========================================================================== */

  function setBackgroundInert(isInert) {
    document.querySelectorAll('body > header, body > main, body > footer, .skip-link').forEach((node) => {
      if ('inert' in node) {
        node.inert = isInert;
      }
      if (isInert) {
        node.setAttribute('aria-hidden', 'true');
      } else {
        node.removeAttribute('aria-hidden');
      }
    });
  }

  function renderLightbox() {
    const i18n = window.PyrI18n;
    const safeIdx = ((state.shotIndex % SHOTS.length) + SHOTS.length) % SHOTS.length;
    state.shotIndex = safeIdx;
    const shot = SHOTS[safeIdx];

    const imgEl = document.getElementById('lightbox-img');
    const titleEl = document.getElementById('lightbox-title');
    const captionEl = document.getElementById('lightbox-caption');
    const counterEl = document.getElementById('lightbox-counter');

    if (imgEl) {
      imgEl.src = shot.src;
      imgEl.alt = i18n.t(shot.titleKey);
    }
    if (titleEl) titleEl.textContent = i18n.t(shot.titleKey);
    if (captionEl) captionEl.textContent = i18n.t(shot.descKey);
    if (counterEl) counterEl.textContent = `${safeIdx + 1} / ${SHOTS.length}`;
  }

  function openLightbox(index) {
    const modal = document.getElementById('lightbox');
    const closeBtn = document.getElementById('lightbox-close');
    if (!modal) return;
    state.lastFocusEl = document.activeElement;
    state.shotIndex = index;
    renderLightbox();
    modal.hidden = false;
    setBackgroundInert(true);
    document.body.style.overflow = 'hidden';
    if (closeBtn) closeBtn.focus();
  }

  function closeLightbox() {
    const modal = document.getElementById('lightbox');
    if (!modal || modal.hidden) return;
    modal.hidden = true;
    setBackgroundInert(false);
    document.body.style.overflow = '';
    if (state.lastFocusEl && typeof state.lastFocusEl.focus === 'function') {
      state.lastFocusEl.focus();
    }
    state.lastFocusEl = null;
  }

  function handleLightboxKeydown(e) {
    const modal = document.getElementById('lightbox');
    if (!modal || modal.hidden) return;

    if (e.key === 'Escape') {
      e.preventDefault();
      closeLightbox();
      return;
    }
    if (e.key === 'ArrowLeft') {
      e.preventDefault();
      state.shotIndex -= 1;
      renderLightbox();
      return;
    }
    if (e.key === 'ArrowRight') {
      e.preventDefault();
      state.shotIndex += 1;
      renderLightbox();
      return;
    }
    if (e.key === 'Tab') {
      const focusables = Array.from(modal.querySelectorAll(FOCUSABLE_SELECTOR)).filter(
        (node) => node.offsetParent !== null
      );
      if (focusables.length === 0) {
        e.preventDefault();
        return;
      }
      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      if (e.shiftKey) {
        if (document.activeElement === first || !modal.contains(document.activeElement)) {
          e.preventDefault();
          last.focus();
        }
      } else if (document.activeElement === last || !modal.contains(document.activeElement)) {
        e.preventDefault();
        first.focus();
      }
    }
  }

  /* ==========================================================================
     Independent Data Loading Orchestration
     ========================================================================== */

  function setButtonLoading(btnId, isLoading, idleKey) {
    const i18n = window.PyrI18n;
    const btn = document.getElementById(btnId);
    if (!btn) return;
    const icon = btn.querySelector('.refresh-icon');
    const label = btn.querySelector('span');
    btn.disabled = isLoading;
    if (icon) icon.classList.toggle('spinning', isLoading);
    if (label) label.textContent = i18n.t(isLoading ? 'datacenter.refreshing' : idleKey);
  }

  async function loadAppInfo() {
    try {
      const response = await fetch('./version.json', { cache: 'no-cache' });
      if (!response.ok) return;
      state.appInfo = await response.json();
    } catch {
      // Данные GitHub доступны и без локального описания версии.
      return;
    }
    if (state.releasesResult) {
      renderHeroRelease();
      renderDataCenter();
      renderChangelog();
    }
  }

  async function loadReleases(force = false) {
    if (state.isRefreshingReleases) return;
    state.isRefreshingReleases = true;
    loadAppInfo();
    setButtonLoading('dc-refresh-btn', true, 'datacenter.refresh');

    try {
      state.releasesResult = await window.PyrGitHub.fetchReleases(force);
      renderHeroRelease();
      renderDataCenter();
      renderChangelog();
    } finally {
      state.isRefreshingReleases = false;
      setButtonLoading('dc-refresh-btn', false, 'datacenter.refresh');
    }
  }

  async function loadWorkflowRuns(force = false) {
    if (state.isRefreshingRuns) return;
    state.isRefreshingRuns = true;
    setButtonLoading('status-refresh-btn', true, 'status.refresh');

    try {
      state.runsResult = await window.PyrGitHub.fetchWorkflowRuns(force);
      renderInfrastructureStatus();
    } finally {
      state.isRefreshingRuns = false;
      setButtonLoading('status-refresh-btn', false, 'status.refresh');
    }
  }

  function renderDynamicSections() {
    renderHeroRelease();
    renderDataCenter();
    renderInfrastructureStatus();
    renderChangelog();
    const modal = document.getElementById('lightbox');
    if (modal && !modal.hidden) renderLightbox();
  }

  /* ==========================================================================
     Reveal Animations
     ========================================================================== */

  function initScrollReveal() {
    const prefersReduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (prefersReduced || !('IntersectionObserver' in window)) return;

    document.documentElement.classList.add('reveal-ready');
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add('revealed');
            observer.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.08, rootMargin: '0px 0px -30px 0px' }
    );

    document.querySelectorAll('[data-reveal]').forEach((node) => observer.observe(node));
  }

  /* ==========================================================================
     Init
     ========================================================================== */

  function init() {
    const i18n = window.PyrI18n;

    // Language switcher
    document.querySelectorAll('.lang-btn').forEach((btn) => {
      btn.addEventListener('click', () => {
        const lang = btn.getAttribute('data-lang');
        if (lang) {
          i18n.setLang(lang);
          renderDynamicSections();
        }
      });
    });

    // Mobile nav toggle
    const navToggle = document.getElementById('nav-toggle');
    const mobileNav = document.getElementById('mobile-nav');
    if (navToggle && mobileNav) {
      navToggle.addEventListener('click', () => {
        const expanded = navToggle.getAttribute('aria-expanded') === 'true';
        navToggle.setAttribute('aria-expanded', String(!expanded));
        mobileNav.hidden = expanded;
      });
      mobileNav.querySelectorAll('a').forEach((link) => {
        link.addEventListener('click', () => {
          navToggle.setAttribute('aria-expanded', 'false');
          mobileNav.hidden = true;
        });
      });
    }

    // Hero SHA copy button
    const heroCopyBtn = document.getElementById('hero-copy-sha');
    if (heroCopyBtn) {
      heroCopyBtn.addEventListener('click', () => {
        const val = heroCopyBtn.dataset.copyValue;
        if (val) copyText(val, heroCopyBtn);
      });
    }

    // Independent manual refresh buttons
    const dcRefreshBtn = document.getElementById('dc-refresh-btn');
    if (dcRefreshBtn) {
      dcRefreshBtn.addEventListener('click', () => loadReleases(true));
    }

    const statusRefreshBtn = document.getElementById('status-refresh-btn');
    if (statusRefreshBtn) {
      statusRefreshBtn.addEventListener('click', () => loadWorkflowRuns(true));
    }

    // Changelog tabs
    document.querySelectorAll('[data-changelog-tab]').forEach((tabBtn) => {
      tabBtn.addEventListener('click', () => {
        const tab = tabBtn.getAttribute('data-changelog-tab');
        if (!tab) return;
        state.activeChangelogTab = tab;
        document.querySelectorAll('[data-changelog-tab]').forEach((b) => {
          const active = b.getAttribute('data-changelog-tab') === tab;
          b.classList.toggle('active', active);
          b.setAttribute('aria-selected', String(active));
        });
        renderChangelog();
      });
    });

    // Gallery & Hero screenshots -> Lightbox
    document.querySelectorAll('[data-shot-index]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const idx = Number(btn.getAttribute('data-shot-index'));
        if (!Number.isNaN(idx)) openLightbox(idx);
      });
    });

    const prevBtn = document.getElementById('lightbox-prev');
    const nextBtn = document.getElementById('lightbox-next');
    const closeBtn = document.getElementById('lightbox-close');
    const backdrop = document.getElementById('lightbox-backdrop');
    const panel = document.getElementById('lightbox-panel');

    if (prevBtn) prevBtn.addEventListener('click', () => { state.shotIndex -= 1; renderLightbox(); });
    if (nextBtn) nextBtn.addEventListener('click', () => { state.shotIndex += 1; renderLightbox(); });
    if (closeBtn) closeBtn.addEventListener('click', closeLightbox);
    if (backdrop) backdrop.addEventListener('click', closeLightbox);

    if (panel) {
      panel.addEventListener('touchstart', (e) => {
        if (e.touches && e.touches.length === 1) {
          state.touchStartX = e.touches[0].clientX;
        }
      }, { passive: true });

      panel.addEventListener('touchend', (e) => {
        if (state.touchStartX === null || !e.changedTouches || !e.changedTouches.length) return;
        const deltaX = e.changedTouches[0].clientX - state.touchStartX;
        state.touchStartX = null;
        if (Math.abs(deltaX) > 40) {
          state.shotIndex += deltaX < 0 ? 1 : -1;
          renderLightbox();
        }
      }, { passive: true });
    }

    document.addEventListener('keydown', handleLightboxKeydown);

    // Apply initial language, reveal animations, and load GitHub data independently
    i18n.setLang(i18n.detectInitialLang());
    initScrollReveal();
    loadReleases(false);
    loadWorkflowRuns(false);
  }

  document.addEventListener('DOMContentLoaded', init);
})();
