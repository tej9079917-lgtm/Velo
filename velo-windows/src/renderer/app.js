'use strict';

(() => {
  const velo = window.velo;
  const NEWTAB_URL = 'velo://newtab';

  // --- Application State ---
  const state = {
    theme: 'dark',
    adBlockEnabled: true,
    notificationsEnabled: true,
    searchEngine: 'google',
    appsBarVisible: true,
    totalBlockedCount: 0,
    bookmarks: [],
    history: [],
    notes: [],
    recentlyClosedTabs: [],
    tabs: [],
    activeTabId: null,
    splitOpen: false,
    downloads: [],
    downloadsFilter: 'all',
    downloadsSort: 'date-desc',
    detectedMedia: { videos: [] },
    interceptedStreams: [],
    imageViewer: { filePath: null, scale: 1, rotation: 0 },
    vaultFilter: 'all',
    vaultItems: [],
    speedTesting: false
  };

  const tabWebviews = new Map();
  const probedStreamCache = new Map();
  let proPlayer = null;
  let browserTools = null;
  let translatorCtrl = null;
  let pwGeneratorCtrl = null;
  let vpnAutoLockCtrl = null;
  let splitWebview = null;
  let revealTimers = new Map();
  const inAppPipState = { active: false, payload: null };

  // --- DOM Helpers (strictly safe textContent, never innerHTML with dynamic data) ---
  const $ = (id) => document.getElementById(id);

  function el(tag, attrs = {}, children = []) {
    const node = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (k === 'className') node.className = v;
      else if (k === 'text') node.textContent = v;
      else if (k.startsWith('on') && typeof v === 'function') node.addEventListener(k.slice(2).toLowerCase(), v);
      else if (v !== undefined && v !== null) node.setAttribute(k, String(v));
    }
    for (const child of children) {
      if (typeof child === 'string') node.appendChild(document.createTextNode(child));
      else if (child) node.appendChild(child);
    }
    return node;
  }

  function clearChildren(node) {
    while (node.firstChild) node.removeChild(node.firstChild);
  }

  function toast(message) {
    const host = $('toast-host');
    const node = el('div', { className: 'toast', text: String(message) });
    host.appendChild(node);
    setTimeout(() => {
      if (node.parentNode) node.parentNode.removeChild(node);
    }, 3200);
  }

  function formatBytes(bytes) {
    const n = Number(bytes) || 0;
    if (n < 1024) return `${n} B`;
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
    if (n < 1024 * 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
    return `${(n / (1024 * 1024 * 1024)).toFixed(2)} GB`;
  }

  function buildSearchUrl(query) {
    const q = encodeURIComponent(query);
    if (state.searchEngine === 'duckduckgo') return `https://duckduckgo.com/?q=${q}`;
    if (state.searchEngine === 'bing') return `https://www.bing.com/search?q=${q}`;
    return `https://www.google.com/search?q=${q}`;
  }

  function normalizeUserInputToUrl(raw) {
    const text = String(raw || '').trim();
    if (!text) return NEWTAB_URL;
    if (/^https?:\/\//i.test(text) || /^file:\/\//i.test(text)) return text;
    if (!text.includes(' ') && /^[a-zA-Z0-9-]+(\.[a-zA-Z0-9-]+)+(:\d+)?(\/.*)?$/.test(text)) {
      return `https://${text}`;
    }
    return buildSearchUrl(text);
  }

  function persistState() {
    const pinnedTabs = state.tabs
      .filter((t) => t.isPinned && !t.isPrivate && t.url && t.url !== NEWTAB_URL)
      .map((t) => ({ title: t.title, url: t.url }));
    velo.saveState({
      theme: state.theme,
      adBlockEnabled: state.adBlockEnabled,
      notificationsEnabled: state.notificationsEnabled,
      searchEngine: state.searchEngine,
      appsBarVisible: state.appsBarVisible,
      bookmarks: state.bookmarks,
      history: state.history.slice(0, 120),
      notes: (state.notes || []).slice(0, 100),
      recentlyClosedTabs: (state.recentlyClosedTabs || []).slice(0, 20),
      pinnedTabs
    }).catch(() => {});
  }

  function applyTheme() {
    document.documentElement.setAttribute('data-theme', state.theme);
    $('apps-bar').classList.toggle('hidden', !state.appsBarVisible);
    $('setting-adblock').checked = state.adBlockEnabled;
    $('setting-appsbar').checked = state.appsBarVisible;
    if ($('setting-notifications')) {
      $('setting-notifications').checked = state.notificationsEnabled;
    }
    $('setting-search-engine').value = state.searchEngine;
    const shieldBtn = $('btn-shield');
    shieldBtn.classList.toggle('shield-on', state.adBlockEnabled);
    $('shield-count').textContent = String(state.totalBlockedCount);
  }

  // --- Modal Helpers ---
  let pwModalCloseTimer = null;
  let pwHelloBusy = false;
  let pendingWindowsHelloReauth = false;
  let dismissedGoogleAuthUrl = '';

  function isGoogleAuthHostClient(hostname) {
    const h = String(hostname || '').trim().toLowerCase();
    return (
      h === 'accounts.google.com' ||
      h.startsWith('accounts.google.') ||
      h === 'accounts.youtube.com' ||
      h === 'oauth2.googleapis.com' ||
      h === 'myaccount.google.com' ||
      h === 'gsi.google.com' ||
      h === 'apis.google.com'
    );
  }

  function isGoogleSignInRejectedUrlClient(rawUrl) {
    if (!rawUrl || typeof rawUrl !== 'string') return false;
    try {
      const parsed = new URL(rawUrl);
      if (parsed.protocol !== 'https:') return false;
      if (!isGoogleAuthHostClient(parsed.hostname)) return false;
      const p = parsed.pathname.toLowerCase();
      const q = parsed.search.toLowerCase();
      return (
        p.includes('/signin/rejected') ||
        p.endsWith('/rejected') ||
        p.includes('/disabled') ||
        p.includes('disallowed_useragent') ||
        q.includes('disallowed_useragent') ||
        q.includes('error=disallowed_useragent')
      );
    } catch {
      return false;
    }
  }

  function trackUniversalOAuthUrls(tab, rawUrl) {
    if (!tab || !rawUrl || typeof rawUrl !== 'string') return;
    try {
      const parsed = new URL(rawUrl);
      if (parsed.protocol !== 'https:') return;
      if (isGoogleSignInRejectedUrlClient(rawUrl)) return;
      const h = parsed.hostname.toLowerCase();
      const p = parsed.pathname.toLowerCase();
      if (isGoogleAuthHostClient(h)) {
        if (p.includes('/oauth2') || p.includes('/signin') || p.includes('/accountchooser') || p.includes('/o/oauth2')) {
          tab.lastOAuthStartUrl = rawUrl;
        }
      } else {
        // Track ANY originating website (GitHub, Notion, Figma, Stack Overflow, Canva, etc.)
        tab.lastNonGoogleUrl = rawUrl;
        tab.lastOAuthOriginHost = h.replace(/^www\./, '');
      }
    } catch {}
  }

  function syncGoogleAuthRecoveryBar() {
    const bar = $('google-auth-recovery-bar');
    if (!bar) return;
    const tab = getActiveTab();
    const url = tab && tab.url ? String(tab.url) : '';
    const show = Boolean(url && isGoogleSignInRejectedUrlClient(url) && dismissedGoogleAuthUrl !== url);
    if (show) {
      const textEl = $('google-auth-recovery-text');
      if (textEl) {
        const originHost = tab && tab.lastOAuthOriginHost ? String(tab.lastOAuthOriginHost) : '';
        textEl.textContent = originHost
          ? `Google blocked embedded sign-in for ${originHost}. Continue in Velo's Auth Window or your system browser.`
          : 'Google blocked embedded sign-in on this page. Continue in Velo\'s Auth Window or your system browser.';
      }
    }
    bar.classList.toggle('hidden', !show);
  }

  function openModal(id) {
    const node = $(id);
    if (!node) return;
    if (id === 'modal-passwords') {
      if (pwModalCloseTimer) {
        clearTimeout(pwModalCloseTimer);
        pwModalCloseTimer = null;
      }
      node.classList.remove('hidden', 'vault-closing', 'vault-open');
      // Force starting frame before applying crisp ~260ms spring settle class
      void node.offsetWidth;
      requestAnimationFrame(() => {
        node.classList.add('vault-open');
      });
      return;
    }
    node.classList.remove('hidden');
  }

  let returnToSecretVaultOnViewerClose = false;

  function pauseActiveWebviewMedia() {
    for (const t of state.tabs) {
      if (t.webview && typeof t.webview.executeJavaScript === 'function') {
        try {
          t.webview.executeJavaScript(
            'document.querySelectorAll("video,audio").forEach(m=>{try{if(!m.paused)m.pause();}catch(e){}});'
          ).catch(() => {});
        } catch {}
      }
    }
  }

  function closeModal(id) {
    const node = $(id);
    if (!node) return;
    if (id === 'modal-passwords') {
      if (node.classList.contains('hidden')) return;
      node.classList.remove('vault-open');
      node.classList.add('vault-closing');
      if (pwModalCloseTimer) clearTimeout(pwModalCloseTimer);
      pwModalCloseTimer = setTimeout(() => {
        node.classList.add('hidden');
        node.classList.remove('vault-closing');
        pwModalCloseTimer = null;
        velo.setContentProtection(false).catch(() => {});
      }, 150);
      return;
    }
    node.classList.add('hidden');
    if (id === 'modal-player' && proPlayer) {
      proPlayer.pauseAndClose();
    }
    if (id === 'modal-reader' && browserTools) {
      browserTools.stopReaderTts();
    }
    if (id === 'modal-secret-vault') {
      returnToSecretVaultOnViewerClose = false;
      velo.setContentProtection(false).catch(() => {});
    }
    if (returnToSecretVaultOnViewerClose && (id === 'modal-player' || id === 'modal-image' || id === 'modal-pdf')) {
      returnToSecretVaultOnViewerClose = false;
      openModal('modal-secret-vault');
    }
  }

  // --- Tab Management ---
  function getActiveTab() {
    return state.tabs.find((t) => t.id === state.activeTabId) || null;
  }

  function createTab(initialUrl = NEWTAB_URL, options = {}) {
    const id = `tab-${Date.now()}-${Math.random().toString(16).slice(2, 7)}`;
    const isPrivate = Boolean(options.isPrivate);
    const isPinned = Boolean(options.isPinned);
    const tab = {
      id,
      title: options.title || (isPrivate ? 'Private Tab' : 'New Tab'),
      url: initialUrl,
      isPrivate,
      isPinned,
      isMuted: false,
      zoomPercent: 100,
      userAgentMode: 'default',
      darkWebPage: false,
      darkWebCssKey: null,
      autoRefreshSec: 0,
      autoRefreshRemaining: 0,
      lastOAuthStartUrl: '',
      lastNonGoogleUrl: '',
      lastOAuthOriginHost: '',
      loading: false,
      canGoBack: false,
      canGoForward: false
    };
    if (isPinned) {
      const firstUnpinned = state.tabs.findIndex((t) => !t.isPinned);
      if (firstUnpinned >= 0) state.tabs.splice(firstUnpinned, 0, tab);
      else state.tabs.push(tab);
    } else {
      state.tabs.push(tab);
    }

    if (initialUrl !== NEWTAB_URL) {
      ensureWebviewForTab(tab, initialUrl);
    }

    if (!options.background) {
      selectTab(id);
    } else {
      renderTabs();
    }
    return tab;
  }

  function getCleanChromeUserAgent() {
    const raw = String(navigator.userAgent || '');
    const stripped = raw
      .replace(/\s*velo[-a-z0-9]*\/[^\s]+/gi, '')
      .replace(/\s*Electron\/[^\s]+/gi, '')
      .replace(/\s{2,}/g, ' ')
      .trim();
    if (/Chrome\/\d+/i.test(stripped) && !/Electron/i.test(stripped)) {
      return stripped;
    }
    return 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
  }

  function ensureWebviewForTab(tab, urlToLoad) {
    let wv = tabWebviews.get(tab.id);
    if (!wv) {
      wv = document.createElement('webview');
      wv.setAttribute('allowpopups', '');
      wv.setAttribute('partition', tab.isPrivate ? `velo-private-${tab.id}` : 'persist:velo-main');
      wv.setAttribute('useragent', getCleanChromeUserAgent());
      wv.className = 'inactive-wv';

      wv.addEventListener('did-start-loading', () => {
        tab.loading = true;
        if (state.activeTabId === tab.id) syncNavChrome();
      });

      wv.addEventListener('did-stop-loading', () => {
        tab.loading = false;
        tab.canGoBack = wv.canGoBack();
        tab.canGoForward = wv.canGoForward();
        if (state.activeTabId === tab.id) {
          syncNavChrome();
          scanActiveWebviewMedia().catch(() => {});
        }
      });

      wv.addEventListener('page-title-updated', (e) => {
        if (e.title) {
          tab.title = e.title;
          renderTabs();
        }
      });

      const onNavUpdate = (e) => {
        if (!e.url) return;
        tab.url = e.url;
        trackUniversalOAuthUrls(tab, e.url);
        tab.canGoBack = wv.canGoBack();
        tab.canGoForward = wv.canGoForward();
        if (!tab.isPrivate && /^https?:\/\//i.test(e.url)) {
          recordHistory(tab.title || e.url, e.url);
        }
        if (state.activeTabId === tab.id) {
          syncNavChrome();
        }
        if (translatorCtrl) translatorCtrl.onTabNavigated(tab.id, e.url);
      };
      wv.addEventListener('did-navigate', onNavUpdate);
      wv.addEventListener('did-navigate-in-page', onNavUpdate);

      wv.addEventListener('new-window', (e) => {
        if (e.url) createTab(e.url, { isPrivate: tab.isPrivate });
      });

      if (browserTools) {
        browserTools.attachWebviewToolListeners(tab, wv);
      }

      $('webview-host').appendChild(wv);
      tabWebviews.set(tab.id, wv);
    }

    if (urlToLoad && urlToLoad !== NEWTAB_URL) {
      wv.src = urlToLoad;
    }
    return wv;
  }

  function selectTab(id) {
    const prevTab = state.activeTabId && state.activeTabId !== id ? getActiveTab() : null;
    if (prevTab && prevTab.url !== NEWTAB_URL) {
      capturePlayingVideoFromWebview(prevTab, true)
        .then((captured) => {
          if (captured && captured.url) {
            openInAppPip(captured);
          }
        })
        .catch(() => {});
    }

    state.activeTabId = id;
    const activeTab = getActiveTab();
    for (const [tid, wv] of tabWebviews.entries()) {
      const visible = activeTab && activeTab.id === tid && activeTab.url !== NEWTAB_URL;
      wv.classList.toggle('inactive-wv', !visible);
    }
    const showStart = !activeTab || activeTab.url === NEWTAB_URL;
    $('start-page').classList.toggle('hidden', !showStart);
    state.detectedMedia = { videos: [] };
    state.interceptedStreams = [];
    updateMediaBadges();
    renderTabs();
    syncNavChrome();
    if (browserTools) browserTools.syncToolsUi();
    if (translatorCtrl) translatorCtrl.onActiveTabChanged();
    if (!showStart) {
      syncInterceptedStreamsForActiveTab().catch(() => {});
      scanActiveWebviewMedia().catch(() => {});
    }
  }

  function closeTab(id) {
    const idx = state.tabs.findIndex((t) => t.id === id);
    if (idx < 0) return;
    const target = state.tabs[idx];
    if (target.isPinned) {
      toast('Tab is pinned. Right-click the nav bar to Unpin Tab first.');
      return;
    }
    if (browserTools) browserTools.clearTabAutoRefresh(id);
    if (translatorCtrl) translatorCtrl.onTabClosed(id);
    if (!target.isPrivate && target.url && target.url !== NEWTAB_URL) {
      state.recentlyClosedTabs = state.recentlyClosedTabs || [];
      state.recentlyClosedTabs.unshift({
        id: `closed-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        title: target.title || target.url,
        url: target.url,
        closedAt: Date.now()
      });
      state.recentlyClosedTabs = state.recentlyClosedTabs.slice(0, 20);
      persistState();
    }
    state.tabs.splice(idx, 1);
    const wv = tabWebviews.get(id);
    if (wv) {
      if (wv.parentNode) wv.parentNode.removeChild(wv);
      tabWebviews.delete(id);
    }
    if (state.tabs.length === 0) {
      createTab(NEWTAB_URL);
      return;
    }
    if (state.activeTabId === id) {
      const nextTab = state.tabs[Math.min(idx, state.tabs.length - 1)];
      selectTab(nextTab.id);
    } else {
      renderTabs();
      if (browserTools) browserTools.syncToolsUi();
    }
  }

  function navigateActiveTab(url) {
    const tab = getActiveTab() || createTab(NEWTAB_URL);
    tab.url = url;
    if (url === NEWTAB_URL) {
      tab.title = tab.isPrivate ? 'Private Tab' : 'New Tab';
      selectTab(tab.id);
      return;
    }
    ensureWebviewForTab(tab, url);
    selectTab(tab.id);
  }

  function renderTabs() {
    const strip = $('tabs-strip');
    clearChildren(strip);
    for (const tab of state.tabs) {
      const children = [];
      if (tab.isPinned) {
        children.push(el('span', { className: 'tab-badge', title: 'Pinned Tab', text: 'PIN' }));
      }
      children.push(el('span', { className: 'tab-title', text: `${tab.isPrivate ? '[Private] ' : ''}${tab.title || 'New Tab'}` }));
      if (tab.autoRefreshSec > 0) {
        children.push(el('span', { className: 'tab-badge refresh-badge', title: 'Auto-Refresh active', text: `${tab.autoRefreshRemaining || tab.autoRefreshSec}s` }));
      }
      if (tab.isMuted) {
        children.push(el('button', {
          className: 'tab-badge mute-badge',
          title: 'Click to unmute tab',
          text: 'MUTE',
          onClick: (e) => {
            e.stopPropagation();
            tab.isMuted = false;
            if (browserTools) browserTools.applyMuteToTab(tab);
          }
        }));
      }
      if (!tab.isPinned) {
        children.push(el('button', {
          className: 'tab-close',
          title: 'Close tab',
          text: '×',
          onClick: (e) => {
            e.stopPropagation();
            closeTab(tab.id);
          }
        }));
      }

      const item = el('div', {
        className: `tab-item${tab.id === state.activeTabId ? ' active' : ''}${tab.isPrivate ? ' private-tab' : ''}${tab.isPinned ? ' pinned-tab' : ''}`,
        role: 'tab',
        'aria-selected': tab.id === state.activeTabId ? 'true' : 'false',
        onClick: () => selectTab(tab.id)
      }, children);
      strip.appendChild(item);
    }
  }

  function syncNavChrome() {
    const tab = getActiveTab();
    const isStart = !tab || tab.url === NEWTAB_URL;
    $('omnibox-input').value = isStart ? '' : tab.url;
    $('btn-back').disabled = isStart || !tab.canGoBack;
    $('btn-forward').disabled = isStart || !tab.canGoForward;
    $('btn-reload').textContent = tab && tab.loading ? '✕' : '↻';
    const lock = $('omnibox-lock-indicator');
    if (isStart) {
      lock.textContent = 'V';
    } else if (tab.url.startsWith('https://')) {
      lock.textContent = 'HTTPS';
    } else {
      lock.textContent = 'WEB';
    }
    const isBookmarked = tab && state.bookmarks.some((b) => b.url === tab.url);
    $('btn-bookmark').textContent = isBookmarked ? '★' : '☆';
    syncGoogleAuthRecoveryBar();
  }

  // --- Bookmarks & History ---
  function renderBookmarks() {
    const grid = $('bookmarks-grid');
    clearChildren(grid);
    for (const bm of state.bookmarks) {
      let host = bm.url;
      try { host = new URL(bm.url).hostname; } catch {}
      grid.appendChild(el('button', {
        className: 'bookmark-tile',
        onClick: () => navigateActiveTab(bm.url)
      }, [
        el('strong', { text: bm.title }),
        el('span', { className: 'bookmark-host', text: host })
      ]));
    }
  }

  function toggleCurrentBookmark() {
    const tab = getActiveTab();
    if (!tab || tab.url === NEWTAB_URL) return;
    const idx = state.bookmarks.findIndex((b) => b.url === tab.url);
    if (idx >= 0) {
      state.bookmarks.splice(idx, 1);
      toast('Bookmark removed');
    } else {
      state.bookmarks.unshift({
        id: `bm-${Date.now()}`,
        title: tab.title || tab.url,
        url: tab.url
      });
      toast('Bookmarked');
    }
    persistState();
    renderBookmarks();
    syncNavChrome();
  }

  function recordHistory(title, url) {
    if (state.history[0] && state.history[0].url === url) return;
    state.history.unshift({ title, url, visitedAt: Date.now() });
    state.history = state.history.slice(0, 120);
    persistState();
  }

  function renderHistory() {
    const list = $('history-list');
    clearChildren(list);
    if (!state.history.length) {
      list.appendChild(el('div', { className: 'empty-state', text: 'No browsing history recorded.' }));
      return;
    }
    for (const entry of state.history.slice(0, 40)) {
      list.appendChild(el('div', { className: 'list-card' }, [
        el('div', { className: 'list-card-info' }, [
          el('div', { className: 'list-card-title', text: entry.title || entry.url }),
          el('div', { className: 'list-card-sub', text: entry.url })
        ]),
        el('div', { className: 'list-card-actions' }, [
          el('button', {
            className: 'small-btn',
            text: 'Open',
            onClick: () => {
              closeModal('modal-settings');
              navigateActiveTab(entry.url);
            }
          })
        ])
      ]));
    }
  }

  // --- Omnibox Submission + Stealth Secret Vault Detection ---
  async function handleOmniboxSubmit(rawValue) {
    const text = String(rawValue || '').trim();
    if (!text) return;

    // Check stealth secret vault code in main process BEFORE ever touching the network
    try {
      const check = await velo.tryOmniboxCode(text);
      if (check && check.matched) {
        $('omnibox-input').value = '';
        $('start-search-input').value = '';
        await openSecretVaultModal(check.isDefaultCode);
        return;
      }
    } catch {}

    navigateActiveTab(normalizeUserInputToUrl(text));
  }

  // --- Video & Audio Stream Sniffer (Webpage Images Excluded) ---
  async function scanActiveWebviewMedia() {
    const tab = getActiveTab();
    if (!tab || tab.url === NEWTAB_URL) {
      state.detectedMedia = { videos: [] };
      updateMediaBadges();
      return;
    }
    const wv = tabWebviews.get(tab.id);
    if (!wv) return;

    const snifferScript = `
      (() => {
        const videos = [];
        const seenV = new Set();
        const pageTitle = (document.title || '').trim();
        const addVid = (url, kind, label, width, height, mime) => {
          if (!url || url.startsWith('blob:') || url.startsWith('data:') || seenV.has(url)) return;
          seenV.add(url);
          let quality = '';
          if (height >= 2160) quality = '4K (2160p)';
          else if (height >= 1440) quality = '1440p';
          else if (height >= 1080) quality = '1080p';
          else if (height >= 720) quality = '720p';
          else if (height >= 480) quality = '480p';
          else if (height > 0) quality = height + 'p';
          videos.push({
            url,
            kind,
            label: label || pageTitle || (kind === 'audio' ? 'Page Audio' : 'Page Video'),
            quality,
            mimeType: mime || ''
          });
        };
        document.querySelectorAll('video').forEach((v, i) => {
          const title = v.title || v.getAttribute('aria-label') || pageTitle || ('Page Video #' + (i + 1));
          const w = v.videoWidth || 0;
          const h = v.videoHeight || 0;
          if (v.currentSrc) addVid(v.currentSrc, 'video', title, w, h, '');
          if (v.src) addVid(v.src, 'video', title, w, h, '');
          v.querySelectorAll('source').forEach((s) => {
            if (s.src) addVid(s.src, 'video', title, w, h, s.type || '');
          });
        });
        document.querySelectorAll('audio').forEach((a, i) => {
          const title = a.title || a.getAttribute('aria-label') || pageTitle || ('Page Audio #' + (i + 1));
          if (a.currentSrc) addVid(a.currentSrc, 'audio', title, 0, 0, '');
          if (a.src) addVid(a.src, 'audio', title, 0, 0, '');
          a.querySelectorAll('source').forEach((s) => {
            if (s.src) addVid(s.src, 'audio', title, 0, 0, s.type || '');
          });
        });
        document.querySelectorAll('a[href]').forEach((a) => {
          const href = a.href || '';
          if (/\\.(mp4|webm|mkv|mov|m3u8|mp3|wav|m4a|aac|ogg|flac)(\\?|$)/i.test(href)) {
            const isAud = /\\.(mp3|wav|m4a|aac|ogg|flac)(\\?|$)/i.test(href);
            addVid(href, isAud ? 'audio' : 'video', a.textContent.trim().slice(0, 70) || pageTitle || 'Linked Media', 0, 0, '');
          }
        });
        return { videos: videos.slice(0, 30) };
      })();
    `;

    try {
      const result = await wv.executeJavaScript(snifferScript, false);
      state.detectedMedia = {
        videos: Array.isArray(result?.videos) ? result.videos : []
      };
      await syncInterceptedStreamsForActiveTab();
      updateMediaBadges();
    } catch {
      await syncInterceptedStreamsForActiveTab().catch(() => {});
      updateMediaBadges();
    }
  }

  function getActiveWebContentsId() {
    const tab = getActiveTab();
    if (!tab || tab.url === NEWTAB_URL) return null;
    const wv = tabWebviews.get(tab.id);
    if (!wv || typeof wv.getWebContentsId !== 'function') return null;
    try {
      return wv.getWebContentsId();
    } catch {
      return null;
    }
  }

  async function syncInterceptedStreamsForActiveTab() {
    const wcId = getActiveWebContentsId();
    if (!wcId) {
      state.interceptedStreams = [];
      updateMediaBadges();
      return;
    }
    const streams = await velo.listInterceptedStreams(wcId);
    state.interceptedStreams = Array.isArray(streams) ? streams : [];
    updateMediaBadges();
  }

  function inferFileNameFromUrl(rawUrl, fmt) {
    try {
      const pathname = new URL(rawUrl).pathname;
      const base = decodeURIComponent(pathname.split('/').pop() || '').trim();
      if (base && base.length > 2) return base;
    } catch {}
    const ext = fmt === 'm3u8' ? 'mp4' : (fmt === 'audio' ? 'mp3' : (fmt || 'mp4'));
    return `velo_stream.${ext}`;
  }

  function getMergedVideoStreams() {
    const seen = new Set();
    const merged = [];
    const activeTab = getActiveTab();
    const activeTabTitle = activeTab && activeTab.title && activeTab.title !== 'New Tab' ? activeTab.title : '';
    const activeTabUrl = activeTab && activeTab.url !== NEWTAB_URL ? activeTab.url : '';
    const activeWcId = getActiveWebContentsId();

    const isGenericTabTitle = (t) => /^(new tab|velo browser|about:blank|untitled|loading\.{0,3})?$/i.test(String(t || '').trim());
    const safeActiveTabTitle = !isGenericTabTitle(activeTabTitle) ? activeTabTitle : '';

    const buildEntry = (raw, intercepted) => {
      const probed = probedStreamCache.get(raw.url) || null;
      const fmt = String(probed?.format || raw.format || 'mp4').toLowerCase();
      const isHls = fmt === 'm3u8' || fmt === 'hls' || /\.m3u8(\?|$)/i.test(raw.url);
      const mimeType = probed?.mimeType || raw.mimeType || (isHls ? 'application/vnd.apple.mpegurl' : (fmt === 'audio' ? 'audio/mpeg' : 'video/mp4'));
      const isAudio = Boolean(probed?.isAudio || raw.isAudio || fmt === 'audio' || mimeType.startsWith('audio/'));
      const contentLength = Math.max(Number(probed?.contentLength) || 0, Number(raw.contentLength) || 0);
      const liveTitle = (!isGenericTabTitle(raw.pageTitle) ? raw.pageTitle : '')
        || (!isGenericTabTitle(raw.title) ? raw.title : '')
        || safeActiveTabTitle;
      const fileName = probed?.fileName || raw.fileName || inferFileNameFromUrl(raw.url, isHls ? 'm3u8' : fmt);
      const quality = (probed?.quality && probed.quality !== 'Auto')
        ? probed.quality
        : ((raw.quality && raw.quality !== 'Auto') ? raw.quality : (isHls ? 'HLS Adaptive' : (isAudio ? 'Audio' : 'Auto')));
      const title = liveTitle || fileName;
      const variants = (Array.isArray(probed?.variants) && probed.variants.length > 0)
        ? probed.variants
        : (Array.isArray(raw.variants) ? raw.variants : []);
      const typeLabel = isHls
        ? (variants.length > 1 ? `HLS Stream (${variants.length} qualities)` : 'HLS Stream (M3U8 → MP4)')
        : `${fmt.toUpperCase()} • ${mimeType}`;

      return {
        url: raw.url,
        format: isHls ? 'm3u8' : fmt,
        mimeType,
        isAudio,
        quality,
        contentLength,
        fileName,
        filename: fileName,
        title,
        typeLabel,
        variants,
        probed: Boolean(probed),
        referer: raw.referer || activeTabUrl,
        origin: raw.origin || '',
        webContentsId: raw.webContentsId || activeWcId,
        intercepted
      };
    };

    // Network-intercepted M3U8/MP4/Audio streams take priority
    for (const s of state.interceptedStreams) {
      if (!s || !s.url || seen.has(s.url)) continue;
      seen.add(s.url);
      merged.push(buildEntry({
        url: s.url,
        format: s.format,
        mimeType: s.mimeType,
        isAudio: s.isAudio,
        quality: s.quality,
        contentLength: s.contentLength,
        fileName: s.fileName,
        pageTitle: s.pageTitle || '',
        title: s.pageTitle || safeActiveTabTitle || s.label || s.fileName,
        variants: s.variants || [],
        referer: s.referer,
        origin: s.origin,
        webContentsId: s.webContentsId
      }, true));
    }

    // Append DOM-detected video/audio tags not already intercepted
    for (const v of state.detectedMedia.videos) {
      if (!v || !v.url || seen.has(v.url)) continue;
      seen.add(v.url);
      const isHls = /\.m3u8(\?|$)/i.test(v.url);
      merged.push(buildEntry({
        url: v.url,
        format: isHls ? 'm3u8' : (v.kind === 'audio' ? 'audio' : 'mp4'),
        mimeType: v.mimeType || (isHls ? 'application/vnd.apple.mpegurl' : (v.kind === 'audio' ? 'audio/mpeg' : 'video/mp4')),
        isAudio: v.kind === 'audio',
        quality: v.quality || '',
        contentLength: 0,
        title: v.label || safeActiveTabTitle,
        referer: activeTabUrl,
        webContentsId: activeWcId
      }, false));
    }

    return merged;
  }

  let probingInFlight = false;
  async function probeDetectedStreams(force = false) {
    if (probingInFlight) return;
    const streams = getMergedVideoStreams();
    const toProbe = streams.filter((s) => force || !probedStreamCache.has(s.url)).slice(0, 12);
    const statusEl = $('stream-probe-status');
    if (!toProbe.length) {
      if (statusEl) statusEl.textContent = streams.length ? `${streams.length} stream(s) inspected` : '';
      return;
    }

    probingInFlight = true;
    if (statusEl) statusEl.textContent = `Inspecting ${toProbe.length} stream(s) for quality, size & type...`;
    try {
      await Promise.all(toProbe.map(async (s) => {
        try {
          const meta = await velo.probeStreamMetadata({
            url: s.url,
            referer: s.referer,
            origin: s.origin,
            webContentsId: s.webContentsId
          });
          if (meta) {
            probedStreamCache.set(s.url, meta);
          }
        } catch {}
      }));
    } finally {
      probingInFlight = false;
      if (statusEl) statusEl.textContent = `${getMergedVideoStreams().length} stream(s) ready`;
      updateMediaBadges();
      if (!$('modal-media').classList.contains('hidden')) {
        renderDetectedMediaModal();
      }
    }
  }

  async function triggerStreamDownload(streamObj) {
    const tab = getActiveTab();
    const wcId = streamObj.webContentsId || getActiveWebContentsId();
    const isHls = streamObj.format === 'm3u8' || streamObj.format === 'hls' || /\.m3u8(\?|$)/i.test(streamObj.url);
    const chosenLabel = streamObj.qualityLabel || '';
    toast(isHls
      ? `Downloading ${chosenLabel ? `${chosenLabel} ` : ''}HLS stream to Downloads\\Velo...`
      : 'Downloading media stream to Downloads\\Velo...');
    const rec = await velo.downloadStream({
      url: streamObj.url,
      selectedVariantUrl: streamObj.selectedVariantUrl || '',
      qualityLabel: chosenLabel,
      mimeType: streamObj.mimeType || (isHls ? 'application/vnd.apple.mpegurl' : ''),
      referer: streamObj.referer || (tab ? tab.url : ''),
      origin: streamObj.origin || '',
      filename: streamObj.fileName || streamObj.filename || streamObj.title || '',
      webContentsId: wcId
    });
    toast(`Saved ${rec.filename} to Downloads\\Velo`);
    return rec;
  }

  let hlsQualityPickerSeq = 0;
  function renderHlsQualityPickerOptions(streamObj, variants) {
    const listEl = $('hls-quality-list');
    const loadingEl = $('hls-quality-loading');
    if (loadingEl) loadingEl.classList.add('hidden');
    if (!listEl) return;
    clearChildren(listEl);

    const startChoice = async (selectedVariantUrl, qualityLabel) => {
      closeModal('modal-hls-quality');
      closeModal('modal-media');
      await refreshDownloads();
      openModal('modal-downloads');
      try {
        await triggerStreamDownload({
          ...streamObj,
          selectedVariantUrl,
          qualityLabel
        });
      } catch (err) {
        toast(`Stream download failed: ${err.message}`);
      }
    };

    const bestVariant = variants[0];
    const bestSub = bestVariant
      ? `Automatically picks highest quality (${bestVariant.label})`
      : 'Automatically selects the highest quality available';

    listEl.appendChild(el('button', {
      type: 'button',
      className: 'hls-quality-option hls-quality-best',
      onClick: () => startChoice(bestVariant ? bestVariant.url : '', bestVariant ? (bestVariant.shortTag || '') : '')
    }, [
      el('div', { className: 'hls-quality-left' }, [
        el('div', { className: 'hls-quality-name', text: 'Best Available (Auto)' }),
        el('div', { className: 'hls-quality-meta', text: bestSub })
      ]),
      el('span', { className: 'hls-quality-badge', text: 'RECOMMENDED' })
    ]));

    for (const v of variants) {
      const metaParts = [];
      if (v.resolution) metaParts.push(v.resolution);
      if (v.bitrateText) metaParts.push(v.bitrateText);
      if (v.codecs) metaParts.push(v.codecs.split(',')[0]);
      const metaText = metaParts.join(' • ') || 'HLS Video Rendition';

      listEl.appendChild(el('button', {
        type: 'button',
        className: 'hls-quality-option',
        onClick: () => startChoice(v.url, v.shortTag || v.resLabel || v.label)
      }, [
        el('div', { className: 'hls-quality-left' }, [
          el('div', { className: 'hls-quality-name', text: v.resLabel || v.label }),
          el('div', { className: 'hls-quality-meta', text: metaText })
        ]),
        el('span', { className: 'hls-quality-badge', text: v.shortTag || 'HLS' })
      ]));
    }
  }

  async function openHlsQualityPickerOrDownload(streamObj) {
    const isHls = streamObj.format === 'm3u8' || streamObj.format === 'hls' || /\.m3u8(\?|$)/i.test(streamObj.url);
    if (!isHls) {
      try {
        await triggerStreamDownload(streamObj);
      } catch (err) {
        toast(`Stream download failed: ${err.message}`);
      }
      return;
    }

    const cached = probedStreamCache.get(streamObj.url);
    const knownVariants = (Array.isArray(streamObj.variants) && streamObj.variants.length > 0)
      ? streamObj.variants
      : (Array.isArray(cached?.variants) ? cached.variants : []);

    const titleEl = $('hls-quality-title');
    const subEl = $('hls-quality-subtitle');
    const listEl = $('hls-quality-list');
    const loadingEl = $('hls-quality-loading');
    const loadingTextEl = $('hls-quality-loading-text');

    if (titleEl) titleEl.textContent = 'Choose Video Quality';
    if (subEl) subEl.textContent = streamObj.title || streamObj.fileName || streamObj.url;

    if (knownVariants.length > 1) {
      renderHlsQualityPickerOptions(streamObj, knownVariants);
      openModal('modal-hls-quality');
      return;
    }

    if (cached && knownVariants.length <= 1) {
      try {
        await triggerStreamDownload(streamObj);
      } catch (err) {
        toast(`Stream download failed: ${err.message}`);
      }
      return;
    }

    // Probe on-demand (e.g., pasted manual .m3u8 URL or stream clicked before auto-probe finished)
    const seq = ++hlsQualityPickerSeq;
    if (listEl) clearChildren(listEl);
    if (loadingTextEl) loadingTextEl.textContent = 'Inspecting HLS master playlist for available qualities...';
    if (loadingEl) loadingEl.classList.remove('hidden');
    openModal('modal-hls-quality');

    try {
      const tab = getActiveTab();
      const meta = await velo.probeStreamMetadata({
        url: streamObj.url,
        referer: streamObj.referer || (tab ? tab.url : ''),
        origin: streamObj.origin || '',
        webContentsId: streamObj.webContentsId || getActiveWebContentsId()
      });
      if (seq !== hlsQualityPickerSeq || $('modal-hls-quality').classList.contains('hidden')) return;
      if (meta) {
        probedStreamCache.set(streamObj.url, meta);
      }
      const variants = Array.isArray(meta?.variants) ? meta.variants : [];
      if (variants.length > 1) {
        renderHlsQualityPickerOptions({
          ...streamObj,
          fileName: streamObj.fileName || meta?.fileName || '',
          variants
        }, variants);
        return;
      }
      // Single-rendition playlist or direct fallback: start downloading immediately
      closeModal('modal-hls-quality');
      closeModal('modal-media');
      await refreshDownloads();
      openModal('modal-downloads');
      await triggerStreamDownload({
        ...streamObj,
        fileName: streamObj.fileName || meta?.fileName || ''
      });
    } catch (err) {
      if (seq !== hlsQualityPickerSeq) return;
      closeModal('modal-hls-quality');
      toast(`Stream download failed: ${err.message}`);
    }
  }

  function updateMediaBadges() {
    const mergedVideos = getMergedVideoStreams();
    const total = mergedVideos.length;
    $('media-count').textContent = String(total);
    const fab = $('fab-save-media');
    if (total > 0 && getActiveTab() && getActiveTab().url !== NEWTAB_URL) {
      fab.classList.remove('hidden');
      if (total === 1) {
        const s = mergedVideos[0];
        const q = s.quality && s.quality !== 'Auto' ? `${s.quality} ` : '';
        const fmt = s.format === 'm3u8' ? 'M3U8' : String(s.format || 'MP4').toUpperCase();
        const sizeStr = s.contentLength > 0 ? ` • ${formatBytes(s.contentLength)}` : '';
        $('fab-media-label').textContent = `Download ${q}${fmt}${sizeStr}`;
      } else {
        $('fab-media-label').textContent = `Download Video (${total} streams)`;
      }
    } else {
      fab.classList.add('hidden');
    }
  }

  function renderDetectedMediaModal() {
    const vList = $('detected-videos-list');
    clearChildren(vList);

    const mergedVideos = getMergedVideoStreams();
    const dlAllBtn = $('btn-download-all-media');
    if (dlAllBtn) {
      dlAllBtn.classList.toggle('hidden', mergedVideos.length < 2);
      dlAllBtn.textContent = `Download All (${mergedVideos.length})`;
    }

    if (!mergedVideos.length) {
      vList.appendChild(el('div', {
        className: 'empty-state',
        text: 'No video or audio streams detected yet. Start playing a video on the page to intercept its stream automatically, or paste a stream URL above. (Webpage images are hidden here.)'
      }));
      return;
    }

    for (const vid of mergedVideos) {
      const sizeText = vid.contentLength > 0
        ? formatBytes(vid.contentLength)
        : (vid.format === 'm3u8' ? 'HLS Adaptive Size' : (vid.probed ? 'Size Unknown' : 'Checking size...'));

      const pills = [
        el('span', { className: 'meta-pill meta-pill-quality', text: `Quality: ${vid.quality}` }),
        el('span', { className: 'meta-pill meta-pill-size', text: `Size: ${sizeText}` }),
        el('span', { className: 'meta-pill meta-pill-type', text: `Type: ${vid.typeLabel}` }),
        el('span', { className: 'meta-pill', text: vid.isAudio ? 'Audio Track' : (vid.intercepted ? 'Intercepted Stream' : 'Page Video') })
      ];

      const hasMultiVariants = vid.format === 'm3u8' && Array.isArray(vid.variants) && vid.variants.length > 1;
      const downloadBtnLabel = vid.isAudio
        ? 'Download Audio'
        : (hasMultiVariants ? `Choose Quality (${vid.variants.length})` : 'Download Video');

      vList.appendChild(el('div', { className: 'stream-card' }, [
        el('div', { className: 'stream-card-top' }, [
          el('div', { className: 'list-card-info' }, [
            el('div', { className: 'list-card-title', text: vid.title }),
            el('div', { className: 'stream-filename', text: `File: ${vid.fileName}` })
          ]),
          el('div', { className: 'list-card-actions' }, [
            el('button', {
              className: 'small-btn',
              text: 'Play',
              onClick: () => {
                closeModal('modal-media');
                openMediaPlayer({
                  title: vid.title,
                  url: vid.url,
                  mimeType: vid.mimeType,
                  mediaType: vid.isAudio ? 'audio' : 'video'
                });
              }
            }),
            el('button', {
              className: 'primary-btn',
              text: downloadBtnLabel,
              onClick: () => openHlsQualityPickerOrDownload(vid)
            })
          ])
        ]),
        el('div', { className: 'stream-meta-pills' }, pills),
        el('div', { className: 'list-card-sub', text: vid.url })
      ]));
    }
  }

  async function triggerBatchDownload(videos) {
    const list = Array.isArray(videos) ? videos : [];
    if (!list.length) {
      toast('No detected video or audio streams to download.');
      return;
    }
    const tab = getActiveTab();
    closeModal('modal-media');
    await refreshDownloads();
    openModal('modal-downloads');
    toast(`Queued ${list.length} stream(s) simultaneously to Downloads\\Velo...`);
    try {
      const res = await velo.downloadAllMedia({
        videos: list,
        images: [],
        referer: tab ? tab.url : '',
        webContentsId: getActiveWebContentsId()
      });
      await refreshDownloads();
      if (res && res.completed > 0) {
        toast(`Completed ${res.completed}/${res.queued} download(s) in Downloads\\Velo`);
      } else if (res && res.failed > 0) {
        toast(`Batch finished with ${res.failed} failed download(s).`);
      }
    } catch (err) {
      toast(`Batch download error: ${err.message}`);
    }
  }

  // --- Downloads Manager (Live Progress + Type Filters + Date Sorting) ---
  function classifyDownloadCategory(record) {
    const type = String(record.mediaType || '').toLowerCase();
    const mime = String(record.mimeType || '').toLowerCase();
    const name = String(record.filename || '').toLowerCase();
    if (type === 'pdf' || mime === 'application/pdf' || name.endsWith('.pdf')) return 'pdf';
    if (type === 'video' || mime.startsWith('video/') || /\.(mp4|webm|mkv|mov|avi|m4v|ts)$/.test(name)) return 'video';
    if (type === 'image' || mime.startsWith('image/') || /\.(jpg|jpeg|png|webp|gif|bmp|svg)$/.test(name)) return 'image';
    return 'other';
  }

  function formatDownloadDate(ts) {
    if (!ts) return '';
    try {
      return new Date(ts).toLocaleString(undefined, {
        month: 'short',
        day: 'numeric',
        hour: 'numeric',
        minute: '2-digit'
      });
    } catch {
      return '';
    }
  }

  function updateDownloadsNavBadge() {
    const badge = $('downloads-badge');
    if (!badge) return;
    const active = state.downloads.filter((d) => d.state === 'in-progress');
    if (active.length > 0) {
      const det = active.filter((d) => Number(d.totalBytes) > 0);
      let label = String(active.length);
      if (det.length > 0) {
        const rec = det.reduce((acc, d) => acc + (Number(d.receivedBytes) || 0), 0);
        const tot = det.reduce((acc, d) => acc + (Number(d.totalBytes) || 0), 0);
        if (tot > 0) {
          const pct = Math.min(100, Math.round((rec / tot) * 100));
          label = `${active.length} • ${pct}%`;
        }
      }
      badge.textContent = label;
      badge.classList.remove('hidden');
      badge.classList.add('badge-live');
    } else {
      const completedCount = state.downloads.filter((d) => d.state === 'completed').length;
      badge.classList.remove('badge-live');
      if (completedCount > 0) {
        badge.textContent = String(completedCount);
        badge.classList.remove('hidden');
      } else {
        badge.classList.add('hidden');
      }
    }
  }

  async function refreshDownloads() {
    state.downloads = await velo.listDownloads();
    updateDownloadsNavBadge();
    renderDownloads();
  }

  function renderDownloads() {
    updateDownloadsNavBadge();

    const activeItems = state.downloads.filter((d) => d.state === 'in-progress' || d.state === 'interrupted');
    const completedItems = state.downloads.filter((d) => d.state === 'completed');

    // 1. Active / In-Progress Transfers Section
    const activeSection = $('active-downloads-section');
    const activeList = $('active-downloads-list');
    if (activeSection && activeList) {
      clearChildren(activeList);
      activeSection.classList.toggle('hidden', activeItems.length === 0);
      const titleEl = $('active-downloads-title');
      if (titleEl) {
        titleEl.textContent = `Downloading Now (${activeItems.length})`;
      }
      for (const d of activeItems) {
        const isFailed = d.state === 'interrupted';
        const received = Number(d.receivedBytes) || 0;
        const total = Number(d.totalBytes) || 0;
        const hasTotal = total > 0;
        const pct = hasTotal ? Math.min(100, Math.round((received / total) * 100)) : null;
        const sizeLabel = isFailed
          ? (d.error || 'Transfer interrupted')
          : hasTotal
            ? `${formatBytes(received)} / ${formatBytes(total)}${d.segmentProgress ? ` • Segments ${d.segmentProgress}` : ''}`
            : received > 0
              ? `${formatBytes(received)} downloaded...`
              : (d.statusText || 'Connecting...');

        const barFill = el('div', {
          className: `progress-fill${!hasTotal && !isFailed ? ' indeterminate' : ''}${isFailed ? ' failed' : ''}`
        });
        if (hasTotal && !isFailed) {
          barFill.style.width = `${pct}%`;
        } else if (isFailed) {
          barFill.style.width = '100%';
        }

        const actionButtons = isFailed
          ? [
              el('button', {
                className: 'small-btn',
                text: 'Retry',
                onClick: async () => {
                  try {
                    await velo.deleteDownload(d.id);
                    await velo.downloadStream({
                      url: d.url,
                      selectedVariantUrl: d.selectedVariantUrl || '',
                      qualityLabel: d.qualityLabel || '',
                      filename: d.filename,
                      mimeType: d.mimeType,
                      referer: d.referer || (getActiveTab()?.url || ''),
                      origin: d.origin || '',
                      webContentsId: d.webContentsId || getActiveWebContentsId()
                    });
                  } catch (err) {
                    toast(`Retry failed: ${err.message}`);
                  }
                }
              }),
              el('button', {
                className: 'small-btn danger-btn',
                text: 'Dismiss',
                onClick: async () => {
                  await velo.deleteDownload(d.id);
                  await refreshDownloads();
                }
              })
            ]
          : [
              el('button', {
                className: 'small-btn danger-btn',
                text: 'Cancel',
                onClick: async () => {
                  await velo.cancelDownload(d.id);
                  await refreshDownloads();
                  toast(`Cancelled ${d.filename}`);
                }
              })
            ];

        const infoNodes = [
          el('div', { className: 'list-card-title', text: d.filename }),
          el('div', { className: 'dl-active-meta' }, [
            el('span', {
              className: `status-pill ${isFailed ? 'status-failed' : 'status-running'}`,
              text: isFailed ? 'FAILED' : 'DOWNLOADING'
            }),
            el('span', { className: 'list-card-sub', text: sizeLabel })
          ])
        ];
        if (!isFailed && d.statusText && hasTotal) {
          infoNodes.push(el('div', { className: 'dl-status-note', text: d.statusText }));
        }

        activeList.appendChild(el('div', { className: `dl-active-card${isFailed ? ' dl-failed' : ''}` }, [
          el('div', { className: 'dl-active-top' }, [
            el('div', { className: 'list-card-info' }, infoNodes),
            el('div', { className: 'dl-active-right' }, [
              el('span', {
                className: `pct-pill${isFailed ? ' failed' : ''}`,
                text: isFailed ? 'ERR' : (pct !== null ? `${pct}%` : '...')
              }),
              ...actionButtons
            ])
          ]),
          el('div', { className: 'progress-track' }, [barFill])
        ]));
      }
    }

    // 2. Update Filter Chip Counts
    const counts = { all: completedItems.length, video: 0, image: 0, pdf: 0, other: 0 };
    for (const item of completedItems) {
      counts[classifyDownloadCategory(item)] += 1;
    }
    const filterBar = $('downloads-filter-bar');
    if (filterBar) {
      const labelMap = { all: 'All', video: 'Video', image: 'Image', pdf: 'PDF', other: 'Other' };
      filterBar.querySelectorAll('.filter-chip').forEach((chip) => {
        const key = chip.getAttribute('data-dl-filter') || 'all';
        chip.textContent = `${labelMap[key] || key} (${counts[key] || 0})`;
        chip.classList.toggle('active', state.downloadsFilter === key);
      });
    }

    // 3. Filter & Sort Completed Downloads
    const filtered = state.downloadsFilter === 'all'
      ? [...completedItems]
      : completedItems.filter((item) => classifyDownloadCategory(item) === state.downloadsFilter);

    filtered.sort((a, b) => {
      switch (state.downloadsSort) {
        case 'date-asc':
          return (Number(a.createdAt) || 0) - (Number(b.createdAt) || 0);
        case 'name-asc':
          return String(a.filename || '').localeCompare(String(b.filename || ''), undefined, { sensitivity: 'base' });
        case 'size-desc':
          return (Number(b.receivedBytes || b.totalBytes) || 0) - (Number(a.receivedBytes || a.totalBytes) || 0);
        case 'date-desc':
        default:
          return (Number(b.createdAt) || 0) - (Number(a.createdAt) || 0);
      }
    });

    const list = $('downloads-list');
    clearChildren(list);
    if (!completedItems.length && !activeItems.length) {
      list.appendChild(el('div', { className: 'empty-state', text: 'No downloads yet.' }));
      return;
    }
    if (!filtered.length) {
      list.appendChild(el('div', { className: 'empty-state' }, [
        el('div', { text: `No ${state.downloadsFilter.toUpperCase()} downloads found.` }),
        el('button', {
          className: 'small-btn',
          text: 'Show All Downloads',
          style: 'margin-top: 10px;',
          onClick: () => {
            state.downloadsFilter = 'all';
            renderDownloads();
          }
        })
      ]));
      return;
    }

    for (const d of filtered) {
      const cat = classifyDownloadCategory(d).toUpperCase();
      const datePart = formatDownloadDate(d.createdAt);
      const subText = `${cat} • ${formatBytes(d.receivedBytes || d.totalBytes)}${datePart ? ` • ${datePart}` : ''}`;
      const actions = [
        el('button', {
          className: 'primary-btn',
          text: 'Open in Velo',
          onClick: () => openFileInVelo(d)
        }),
        el('button', {
          className: 'small-btn',
          text: 'Folder',
          onClick: () => velo.showInFolder(d.filePath)
        }),
        el('button', {
          className: 'small-btn danger-btn',
          text: 'Delete',
          onClick: async () => {
            await velo.deleteDownload(d.id);
            await refreshDownloads();
          }
        })
      ];

      list.appendChild(el('div', { className: 'list-card' }, [
        el('div', { className: 'list-card-info' }, [
          el('div', { className: 'list-card-title', text: d.filename }),
          el('div', { className: 'list-card-sub', text: subText })
        ]),
        el('div', { className: 'list-card-actions' }, actions)
      ]));
    }
  }

  // --- Built-in Viewers (Video, Audio, Image, PDF) ---
  function openFileInVelo(fileInfo) {
    if (!fileInfo || !fileInfo.fileUrl) return;
    const type = fileInfo.mediaType || 'file';
    closeModal('modal-downloads');

    if (type === 'video' || type === 'audio') {
      openMediaPlayer(fileInfo);
    } else if (type === 'image') {
      openImageViewer(fileInfo);
    } else if (type === 'pdf') {
      openPdfViewer(fileInfo);
    } else if (fileInfo.filePath) {
      velo.openExternalFile(fileInfo.filePath).catch((err) => toast(err.message));
    }
  }

  function openMediaPlayer(fileOrList, startIndex = 0, startTimeSec = 0) {
    if (!proPlayer) return;
    closeInAppPip();
    const items = Array.isArray(fileOrList) ? fileOrList : (fileOrList ? [fileOrList] : []);
    proPlayer.openItems(items, startIndex, startTimeSec);
  }

  // --- Floating In-Browser Mini-Player Dock & Auto-PiP Capture ---
  async function capturePlayingVideoFromWebview(tab, pauseAfterCapture = true) {
    if (!tab || tab.url === NEWTAB_URL) return null;
    const wv = tabWebviews.get(tab.id);
    if (!wv) return null;

    const script = `
      (() => {
        const vids = Array.from(document.querySelectorAll('video'));
        const playing = vids.find((v) => !v.paused && !v.ended && v.readyState >= 2);
        if (!playing) return null;
        const src = playing.currentSrc || playing.src || '';
        const curTime = Number(playing.currentTime) || 0;
        const rate = Number(playing.playbackRate) || 1;
        const vol = Number(playing.volume);
        const title = playing.title || document.title || 'Web Video';
        if (${pauseAfterCapture ? 'true' : 'false'}) {
          try { playing.pause(); } catch {}
        }
        return {
          url: /^https?:\\/\\//i.test(src) ? src : '',
          isBlob: src.startsWith('blob:'),
          currentTime: curTime,
          playbackRate: rate,
          volume: Number.isFinite(vol) ? vol : 1,
          title
        };
      })();
    `;

    try {
      const info = await wv.executeJavaScript(script, false);
      if (!info) return null;
      let playableUrl = info.url;
      if (!playableUrl) {
        // Fallback to best intercepted MP4/WebM stream on this tab
        let wcId = null;
        try { wcId = wv.getWebContentsId(); } catch {}
        if (wcId) {
          const streams = await velo.listInterceptedStreams(wcId);
          const direct = (streams || []).find((s) => s && !s.isAudio && s.format !== 'm3u8' && /^https?:\/\//i.test(s.url));
          if (direct) playableUrl = direct.url;
        }
      }
      if (!playableUrl) return null;
      return {
        url: playableUrl,
        title: info.title || tab.title || 'Floating Video',
        mimeType: 'video/mp4',
        mediaType: 'video',
        currentTime: info.currentTime || 0,
        playbackRate: info.playbackRate || 1,
        volume: info.volume ?? 1
      };
    } catch {
      return null;
    }
  }

  function openInAppPip(payload) {
    if (!payload || !payload.url) return;
    const dock = $('in-app-pip-dock');
    const vid = $('in-app-pip-video');
    inAppPipState.active = true;
    inAppPipState.payload = { ...payload };
    $('in-app-pip-title').textContent = payload.title || 'Floating Video';
    dock.classList.remove('hidden');

    vid.src = payload.url;
    vid.playbackRate = Number(payload.playbackRate) || 1;
    vid.volume = Math.max(0, Math.min(1, Number(payload.volume ?? 1)));
    if (payload.currentTime > 0) {
      vid.addEventListener('loadedmetadata', () => {
        try { vid.currentTime = payload.currentTime; } catch {}
      }, { once: true });
    }
    vid.play().catch(() => {});
  }

  function closeInAppPip() {
    const dock = $('in-app-pip-dock');
    const vid = $('in-app-pip-video');
    inAppPipState.active = false;
    inAppPipState.payload = null;
    vid.pause();
    vid.removeAttribute('src');
    vid.load();
    dock.classList.add('hidden');
  }

  function wireInAppPipControls() {
    const dock = $('in-app-pip-dock');
    const handle = $('in-app-pip-drag-handle');
    const vid = $('in-app-pip-video');

    const fmt = (sec) => {
      const s = Math.max(0, Math.floor(Number(sec) || 0));
      const m = Math.floor(s / 60);
      return `${String(m).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
    };

    vid.addEventListener('timeupdate', () => {
      $('in-app-pip-time').textContent = fmt(vid.currentTime);
    });
    vid.addEventListener('play', () => { $('btn-inapp-pip-play').textContent = 'Pause'; });
    vid.addEventListener('pause', () => { $('btn-inapp-pip-play').textContent = 'Play'; });

    $('btn-inapp-pip-play').addEventListener('click', () => {
      if (vid.paused) vid.play().catch(() => {});
      else vid.pause();
    });
    $('btn-inapp-pip-rew').addEventListener('click', () => {
      vid.currentTime = Math.max(0, (vid.currentTime || 0) - 10);
    });
    $('btn-inapp-pip-fwd').addEventListener('click', () => {
      vid.currentTime = (vid.currentTime || 0) + 10;
    });
    $('btn-inapp-pip-close').addEventListener('click', closeInAppPip);

    $('btn-inapp-pip-expand').addEventListener('click', () => {
      const cur = inAppPipState.payload;
      if (!cur) return;
      const resumeAt = vid.currentTime || 0;
      closeInAppPip();
      openMediaPlayer(cur, 0, resumeAt);
    });

    $('btn-inapp-pip-popout').addEventListener('click', async () => {
      const cur = inAppPipState.payload;
      if (!cur) return;
      const payload = {
        ...cur,
        currentTime: vid.currentTime || 0,
        playbackRate: vid.playbackRate || 1,
        volume: vid.volume
      };
      closeInAppPip();
      await velo.openFloatingPip(payload);
    });

    // Pointer dragging for In-Browser Mini-Player Dock
    let dragging = false;
    let startX = 0;
    let startY = 0;
    let origLeft = 0;
    let origTop = 0;
    handle.addEventListener('mousedown', (e) => {
      if (e.target.tagName === 'BUTTON') return;
      dragging = true;
      const rect = dock.getBoundingClientRect();
      const parentRect = dock.parentElement.getBoundingClientRect();
      origLeft = rect.left - parentRect.left;
      origTop = rect.top - parentRect.top;
      startX = e.clientX;
      startY = e.clientY;
      dock.style.right = 'auto';
      dock.style.bottom = 'auto';
      dock.style.left = `${origLeft}px`;
      dock.style.top = `${origTop}px`;
    });
    window.addEventListener('mousemove', (e) => {
      if (!dragging) return;
      const parentRect = dock.parentElement.getBoundingClientRect();
      const maxX = Math.max(0, parentRect.width - dock.offsetWidth - 8);
      const maxY = Math.max(0, parentRect.height - dock.offsetHeight - 8);
      const nextX = Math.max(8, Math.min(maxX, origLeft + (e.clientX - startX)));
      const nextY = Math.max(8, Math.min(maxY, origTop + (e.clientY - startY)));
      dock.style.left = `${nextX}px`;
      dock.style.top = `${nextY}px`;
    });
    window.addEventListener('mouseup', () => { dragging = false; });
  }

  function applyImageTransform() {
    $('velo-image-el').style.transform = `scale(${state.imageViewer.scale}) rotate(${state.imageViewer.rotation}deg)`;
    $('btn-img-zoom-reset').textContent = `${Math.round(state.imageViewer.scale * 100)}%`;
  }

  function openImageViewer(fileInfo) {
    state.imageViewer = { filePath: fileInfo.filePath || null, scale: 1, rotation: 0 };
    $('image-viewer-title').textContent = fileInfo.filename || fileInfo.displayName || 'Velo Image Viewer';
    $('image-viewer-meta').textContent = fileInfo.mimeType || 'Full-resolution preview';
    $('velo-image-el').src = fileInfo.fileUrl;
    applyImageTransform();
    openModal('modal-image');
  }

  function openPdfViewer(fileInfo) {
    if (fileInfo && fileInfo.fileUrl) {
      $('pdf-viewer-title').textContent = fileInfo.filename || fileInfo.displayName || 'PDF Viewer';
      $('pdf-empty-state').classList.add('hidden');
      const frame = $('pdf-embed-frame');
      frame.classList.remove('hidden');
      frame.src = fileInfo.fileUrl;
      if (browserTools) browserTools.setActivePdfForExport(fileInfo);
    }
    openModal('modal-pdf');
  }

  // --- Speed Test Gauge Canvas ---
  function drawSpeedGauge(mbps, phaseLabel) {
    const canvas = $('speed-gauge-canvas');
    const ctx = canvas.getContext('2d');
    const w = canvas.width;
    const h = canvas.height;
    ctx.clearRect(0, 0, w, h);

    const cx = w / 2;
    const cy = h - 26;
    const radius = 122;
    const startAngle = Math.PI;
    const endAngle = Math.PI * 2;

    // Background arc
    ctx.lineWidth = 18;
    ctx.lineCap = 'round';
    ctx.strokeStyle = '#1e293b';
    ctx.beginPath();
    ctx.arc(cx, cy, radius, startAngle, endAngle);
    ctx.stroke();

    // Progress arc (logarithmic scale up to 500 Mbps)
    const clamped = Math.max(0, Math.min(Number(mbps) || 0, 500));
    const ratio = clamped === 0 ? 0 : Math.min(1, Math.log10(clamped + 1) / Math.log10(501));
    const grad = ctx.createLinearGradient(cx - radius, cy, cx + radius, cy);
    grad.addColorStop(0, '#38bdf8');
    grad.addColorStop(1, '#10b981');
    ctx.strokeStyle = grad;
    ctx.beginPath();
    ctx.arc(cx, cy, radius, startAngle, startAngle + Math.PI * ratio);
    ctx.stroke();

    // Center readout
    ctx.fillStyle = getComputedStyle(document.documentElement).getPropertyValue('--text').trim() || '#f1f5f9';
    ctx.font = 'bold 34px "Segoe UI", sans-serif';
    ctx.textAlign = 'center';
    ctx.fillText(clamped.toFixed(1), cx, cy - 32);

    ctx.fillStyle = '#94a3b8';
    ctx.font = '600 13px "Segoe UI", sans-serif';
    ctx.fillText('Mbps', cx, cy - 10);

    if (phaseLabel) {
      $('speed-phase-label').textContent = phaseLabel;
    }
  }

  // --- 3-Layer Password Vault ---
  async function syncWindowsHelloUnlockedBar() {
    const bar = $('pw-hello-bar');
    const statusText = $('pw-hello-status-text');
    const toggleBtn = $('btn-pw-hello-toggle');
    if (!bar || !statusText || !toggleBtn) return;

    const bio = await velo.pwBioStatus().catch(() => ({
      available: false,
      enabled: false,
      reason: 'Windows Hello status unavailable.'
    }));

    bar.classList.toggle('hello-active', Boolean(bio.enabled));
    toggleBtn.classList.toggle('hello-on-btn', Boolean(bio.enabled));
    toggleBtn.setAttribute('data-hello-enabled', bio.enabled ? 'true' : 'false');

    if (bio.enabled) {
      statusText.textContent = 'Enabled — Auto-prompts Windows Hello (Fingerprint, Face, or PIN) when opening the vault.';
      toggleBtn.textContent = 'Disable Windows Hello';
      toggleBtn.disabled = false;
    } else if (bio.available) {
      statusText.textContent = 'Ready — Unlock faster with Windows Hello Fingerprint, Face, or PIN (protected via DPAPI).';
      toggleBtn.textContent = 'Enable Windows Hello';
      toggleBtn.disabled = false;
    } else {
      statusText.textContent = bio.reason || 'Set up Windows Hello in Windows Settings to enable quick unlock.';
      toggleBtn.textContent = 'Unavailable';
      toggleBtn.disabled = true;
    }
  }

  let pwAuditReport = null;
  let pwAuditFilter = 'issues';
  let pwAuditHibpBusy = false;
  let pwEditingEntryId = null;

  function setHelloScannerState(scanState, titleText, subText) {
    const helloBtn = $('btn-pw-hello-unlock');
    const titleEl = $('pw-hello-btn-title');
    const subEl = $('pw-hello-btn-sub');
    if (helloBtn) {
      helloBtn.setAttribute('data-scan-state', scanState || 'idle');
    }
    if (titleEl && titleText) titleEl.textContent = titleText;
    if (subEl && subText) subEl.textContent = subText;
  }

  function resetPasswordFormEditMode() {
    pwEditingEntryId = null;
    const banner = $('pw-editing-banner');
    if (banner) banner.classList.add('hidden');
    const submitBtn = $('btn-pw-save-submit');
    if (submitBtn) submitBtn.textContent = 'Encrypt & Save';
  }

  async function beginFixCredentialInForm(entryOrFinding) {
    if (!entryOrFinding || !entryOrFinding.id) return;
    pwEditingEntryId = entryOrFinding.id;
    let strongPassword = '';
    try {
      const gen = await velo.pwGenerate({
        mode: 'random',
        length: 20,
        upper: true,
        lower: true,
        digits: true,
        symbols: true,
        excludeAmbiguous: true
      });
      strongPassword = gen && gen.value ? gen.value : '';
    } catch {}
    $('pw-site-name').value = entryOrFinding.siteName || '';
    $('pw-site-url').value = entryOrFinding.siteUrl || '';
    $('pw-username').value = entryOrFinding.username || '';
    $('pw-secret').value = strongPassword;
    $('pw-secret').type = 'text';
    const banner = $('pw-editing-banner');
    const bannerText = $('pw-editing-banner-text');
    if (banner && bannerText) {
      bannerText.textContent = `Replacing password for ${entryOrFinding.siteName || entryOrFinding.username} — click Update Password to encrypt & save.`;
      banner.classList.remove('hidden');
    }
    const submitBtn = $('btn-pw-save-submit');
    if (submitBtn) submitBtn.textContent = 'Update Password';
    $('pw-add-form')?.scrollIntoView({ behavior: 'smooth', block: 'center' });
    $('pw-secret')?.focus();
  }

  function renderPasswordSecurityAudit(report) {
    pwAuditReport = report;
    const card = $('pw-audit-card');
    if (!card || !report) return;

    const tone = report.totalCount === 0
      ? 'idle'
      : (report.overallScore >= 80 && report.compromisedCount === 0
        ? 'good'
        : (report.overallScore >= 55 && report.compromisedCount === 0 ? 'warn' : 'bad'));

    card.classList.toggle('audit-risk-high', tone === 'bad');
    card.classList.toggle('audit-risk-good', tone === 'good');

    const miniScore = $('pw-audit-mini-score');
    if (miniScore) {
      miniScore.textContent = report.totalCount === 0 ? '--' : String(report.overallScore);
      miniScore.setAttribute('data-tone', tone);
    }

    const ratingPill = $('pw-audit-rating-pill');
    if (ratingPill) {
      ratingPill.textContent = report.ratingLabel || 'Ready';
      ratingPill.setAttribute('data-tone', tone);
    }

    const summaryEl = $('pw-audit-summary-text');
    if (summaryEl) {
      if (report.totalCount === 0) {
        summaryEl.textContent = 'Add logins to run strength, reuse, and breach checks.';
      } else if (report.issueCount === 0) {
        summaryEl.textContent = `All ${report.totalCount} saved logins are strong and unique.`;
      } else {
        const parts = [];
        if (report.compromisedCount > 0) parts.push(`${report.compromisedCount} compromised`);
        if (report.reusedCount > 0) parts.push(`${report.reusedCount} reused`);
        if (report.weakCount > 0) parts.push(`${report.weakCount} weak`);
        summaryEl.textContent = parts.join(' • ');
      }
    }

    // Ring gauge (circumference = 2 * PI * 35 = 219.91)
    const circ = 219.91;
    const pct = report.totalCount === 0 ? 0 : Math.max(0, Math.min(100, report.overallScore)) / 100;
    const arcEl = $('pw-audit-ring-arc');
    if (arcEl) {
      arcEl.style.strokeDashoffset = String(circ * (1 - pct));
      arcEl.style.stroke = tone === 'good' ? '#10b981' : (tone === 'warn' ? '#f59e0b' : (tone === 'bad' ? '#f43f5e' : '#38bdf8'));
    }
    const ringScoreEl = $('pw-audit-ring-score');
    if (ringScoreEl) {
      ringScoreEl.textContent = report.totalCount === 0 ? '--' : String(report.overallScore);
      ringScoreEl.style.color = tone === 'good' ? '#10b981' : (tone === 'warn' ? '#f59e0b' : (tone === 'bad' ? '#f43f5e' : 'var(--accent)'));
    }

    const denom = Math.max(1, report.strongCount + report.fairCount + report.weakCount);
    const barStrong = $('pw-audit-bar-strong');
    const barFair = $('pw-audit-bar-fair');
    const barWeak = $('pw-audit-bar-weak');
    if (barStrong) barStrong.style.width = `${(report.strongCount / denom) * 100}%`;
    if (barFair) barFair.style.width = `${(report.fairCount / denom) * 100}%`;
    if (barWeak) barWeak.style.width = `${(report.weakCount / denom) * 100}%`;

    if ($('pw-audit-cnt-strong')) $('pw-audit-cnt-strong').textContent = String(report.strongCount);
    if ($('pw-audit-cnt-fair')) $('pw-audit-cnt-fair').textContent = String(report.fairCount);
    if ($('pw-audit-cnt-weak')) $('pw-audit-cnt-weak').textContent = String(report.weakCount);
    if ($('pw-audit-cnt-compromised')) $('pw-audit-cnt-compromised').textContent = String(report.compromisedCount);
    if ($('pw-audit-cnt-reused')) $('pw-audit-cnt-reused').textContent = String(report.reusedCount);
    if ($('pw-audit-cnt-weak-tile')) $('pw-audit-cnt-weak-tile').textContent = String(report.weakCount);

    $('pw-metric-compromised')?.setAttribute('data-tone', report.compromisedCount > 0 ? 'bad' : 'good');
    $('pw-metric-reused')?.setAttribute('data-tone', report.reusedCount > 0 ? 'warn' : 'good');
    $('pw-metric-weak')?.setAttribute('data-tone', report.weakCount > 0 ? 'bad' : 'good');

    const strongCleanCount = (report.findings || []).filter((f) => f.tier === 'strong' && !f.hasIssue).length;
    const filterCounts = {
      issues: report.issueCount,
      compromised: report.compromisedCount,
      reused: report.reusedCount,
      weak: report.weakCount,
      strong: strongCleanCount
    };
    const filterLabels = {
      issues: 'All Issues',
      compromised: 'Compromised',
      reused: 'Reused',
      weak: 'Weak',
      strong: 'Strong'
    };
    document.querySelectorAll('#pw-audit-filters .filter-chip').forEach((btn) => {
      const key = btn.getAttribute('data-audit-filter');
      btn.classList.toggle('active', key === pwAuditFilter);
      if (filterLabels[key]) {
        btn.textContent = `${filterLabels[key]} (${filterCounts[key] || 0})`;
      }
    });

    const hibpBtn = $('btn-pw-audit-hibp');
    if (hibpBtn && !pwAuditHibpBusy) {
      hibpBtn.textContent = report.hibpChecked ? 'Recheck Live Breaches' : 'Check Live Breaches';
      hibpBtn.disabled = report.totalCount === 0;
    }

    const findingsList = $('pw-audit-findings');
    if (!findingsList) return;
    clearChildren(findingsList);

    const allFindings = report.findings || [];
    const filtered = allFindings.filter((f) => {
      if (pwAuditFilter === 'issues') return f.hasIssue;
      if (pwAuditFilter === 'compromised') return f.isCompromised;
      if (pwAuditFilter === 'reused') return f.isReused;
      if (pwAuditFilter === 'weak') return f.isWeak;
      if (pwAuditFilter === 'strong') return f.tier === 'strong' && !f.hasIssue;
      return true;
    });

    if (!filtered.length) {
      findingsList.appendChild(el('div', {
        className: 'empty-state',
        text: pwAuditFilter === 'strong'
          ? 'No strong unique logins in this view yet.'
          : 'No issues detected in this category.'
      }));
      return;
    }

    for (const f of filtered) {
      const fTone = f.isCompromised || f.isWeak ? 'bad' : (f.isReused ? 'warn' : 'good');
      const pills = (f.reasons || []).map((reason) => {
        const cls = reason.startsWith('Exposed') || reason.startsWith('Common')
          ? 'pw-risk-pill risk-bad'
          : (reason.startsWith('Reused') ? 'pw-risk-pill risk-warn' : 'pw-risk-pill');
        return el('span', { className: cls, text: reason });
      });
      if (!pills.length) {
        pills.push(el('span', { className: 'pw-risk-pill risk-good', text: `Strong • ${Math.round(f.entropyBits)} bits entropy` }));
      }

      const infoChildren = [
        el('div', { className: 'list-card-title', text: f.siteName || f.siteUrl || 'Saved Login' }),
        el('div', { className: 'list-card-sub', text: `${f.username} • Strength ${f.strengthScore}/100` }),
        el('div', { className: 'pw-audit-reason-row' }, pills)
      ];
      if (Array.isArray(f.reusedWithSites) && f.reusedWithSites.length) {
        infoChildren.push(el('div', {
          className: 'list-card-sub',
          style: 'color:#fbbf24; margin-top:4px;',
          text: `Shared with: ${f.reusedWithSites.join(', ')}`
        }));
      }

      const cardChildren = [el('div', { className: 'list-card-info' }, infoChildren)];
      if (f.hasIssue) {
        cardChildren.push(el('button', {
          className: 'primary-btn',
          text: 'Fix Password',
          onClick: () => beginFixCredentialInForm(f)
        }));
      }

      const row = el('div', { className: 'pw-audit-finding-card' }, cardChildren);
      row.setAttribute('data-tone', fTone);
      findingsList.appendChild(row);
    }
  }

  async function refreshPasswordSecurityAudit() {
    try {
      const report = await velo.pwAudit();
      renderPasswordSecurityAudit(report);
      return report;
    } catch {
      return null;
    }
  }

  async function triggerWindowsHelloUnlock(isAutoPrompt) {
    if (pwHelloBusy) return;
    const helloBtn = $('btn-pw-hello-unlock');
    const hintEl = $('pw-hello-auth-hint');
    pwHelloBusy = true;
    if (helloBtn) helloBtn.disabled = true;
    setHelloScannerState(
      'scanning',
      'Scanning with Windows Hello…',
      'Waiting for Fingerprint, Face, or Windows PIN verification'
    );
    if (hintEl) {
      hintEl.classList.remove('hidden');
      hintEl.textContent = 'Complete Windows Hello verification, or cancel to use your Master Passphrase.';
    }
    try {
      const res = await velo.pwBioUnlock();
      if (res && res.ok) {
        setHelloScannerState('verified', 'Identity Verified', 'Decrypting 3-Layer Password Vault…');
        toast(`Vault unlocked with Windows Hello (${res.keyFingerprint})`);
        await new Promise((r) => setTimeout(r, 170));
        await openPasswordVaultModal({ skipAutoHello: true, animateReveal: true });
      } else if (res && !res.canceled && res.error) {
        setHelloScannerState('error', 'Verification Failed — Tap to Retry', res.error);
        if (hintEl) {
          hintEl.classList.remove('hidden');
          hintEl.textContent = res.error;
        }
        if (!isAutoPrompt) toast(res.error);
      } else {
        setHelloScannerState('error', 'Windows Hello Dismissed', 'Click the scanner pulse to try again or enter your passphrase');
        if (hintEl) {
          hintEl.classList.remove('hidden');
          hintEl.textContent = 'Windows Hello dismissed. Enter your Master Passphrase or click above to retry.';
          const masterInput = $('pw-master-input');
          if (masterInput) masterInput.focus();
        }
      }
    } catch (err) {
      setHelloScannerState('error', 'Windows Hello Unavailable', 'Enter your Master Passphrase or click to retry');
      if (hintEl) {
        hintEl.classList.remove('hidden');
        hintEl.textContent = err.message || 'Windows Hello failed. Use your Master Passphrase.';
      }
    } finally {
      pwHelloBusy = false;
      if (helloBtn) {
        helloBtn.disabled = false;
        if (helloBtn.getAttribute('data-scan-state') === 'scanning') {
          setHelloScannerState(
            'idle',
            'Unlock with Windows Hello',
            'Fingerprint, Face, or Windows PIN ready — click to scan'
          );
        }
      }
    }
  }

  async function openPasswordVaultModal(options = {}) {
    await velo.setContentProtection(true).catch(() => {});
    const status = await velo.pwStatus();
    const authView = $('pw-auth-view');
    const unlockedView = $('pw-unlocked-view');
    const inactivityBanner = $('pw-inactivity-banner');
    const inactivityBannerText = $('pw-inactivity-banner-text');

    authView.classList.toggle('hidden', status.unlocked);
    unlockedView.classList.toggle('hidden', !status.unlocked);
    $('btn-pw-lock').classList.toggle('hidden', !status.unlocked);

    if (!status.unlocked) {
      unlockedView.classList.remove('vault-view-reveal');
      if (options.animateLockTransition) {
        authView.classList.remove('vault-view-reveal');
        void authView.offsetWidth;
        authView.classList.add('vault-view-reveal');
      }
      $('pw-master-input').value = '';
      $('pw-master-confirm').value = '';
      const genMasterBtn = $('btn-pw-gen-master');
      const helloBtn = $('btn-pw-hello-unlock');
      const hintEl = $('pw-hello-auth-hint');
      if (hintEl) {
        hintEl.classList.add('hidden');
        hintEl.textContent = '';
      }

      const lockReason = status.lockReason || 'none';
      const showReauthBanner = Boolean(status.configured && (lockReason === 'inactivity' || lockReason === 'background'));
      if (inactivityBanner && inactivityBannerText) {
        inactivityBanner.classList.toggle('hidden', !showReauthBanner);
        if (lockReason === 'background') {
          inactivityBannerText.textContent = status.windowsHelloEnabled
            ? 'Locked while Velo was minimized or sleeping — verify with Windows Hello to resume.'
            : 'Locked while Velo was minimized or sleeping — enter your Master Passphrase to resume.';
        } else if (lockReason === 'inactivity') {
          inactivityBannerText.textContent = status.windowsHelloEnabled
            ? 'Locked after inactivity — verify with Windows Hello to resume.'
            : 'Locked after inactivity — enter your Master Passphrase to resume.';
        }
      }

      if (!status.configured) {
        $('pw-auth-heading').textContent = 'Create 3-Layer Encrypted Vault';
        $('pw-auth-desc').textContent = 'Protected with PBKDF2 (210,000 iterations), Ephemeral DEK AES-256-GCM, CBC-HMAC, and Outer GCM Seal.';
        $('pw-master-confirm').classList.remove('hidden');
        if (genMasterBtn) genMasterBtn.classList.remove('hidden');
        if (helloBtn) helloBtn.classList.add('hidden');
        $('pw-auth-submit').textContent = 'Initialize Vault';
      } else {
        $('pw-auth-heading').textContent = showReauthBanner ? 'Resume Password Vault' : 'Unlock Password Vault';
        $('pw-auth-desc').textContent = `Key Fingerprint: ${status.keyFingerprint} • Screen capture protection active.`;
        $('pw-master-confirm').classList.add('hidden');
        if (genMasterBtn) genMasterBtn.classList.add('hidden');
        if (helloBtn) {
          helloBtn.classList.toggle('hidden', !status.windowsHelloEnabled);
          setHelloScannerState(
            'idle',
            'Unlock with Windows Hello',
            'Fingerprint, Face, or Windows PIN ready — click to scan'
          );
        }
        $('pw-auth-submit').textContent = 'Unlock Vault';
      }
    } else {
      pendingWindowsHelloReauth = false;
      resetPasswordFormEditMode();
      if (inactivityBanner) inactivityBanner.classList.add('hidden');
      if (options.animateReveal) {
        unlockedView.classList.remove('vault-view-reveal');
        void unlockedView.offsetWidth;
        unlockedView.classList.add('vault-view-reveal');
      }
      await renderPasswordEntries();
      await syncWindowsHelloUnlockedBar();
      if (pwGeneratorCtrl) pwGeneratorCtrl.onVaultOpened(true);
      if (vpnAutoLockCtrl) await vpnAutoLockCtrl.syncAutoLockSettings();
    }

    const modalWasHidden = $('modal-passwords').classList.contains('hidden');
    if (modalWasHidden) {
      openModal('modal-passwords');
    }

    if (!status.unlocked && status.configured && status.windowsHelloEnabled && !options.skipAutoHello) {
      if (document.hasFocus()) {
        pendingWindowsHelloReauth = false;
        setTimeout(() => {
          if (!$('modal-passwords').classList.contains('hidden') && !$('pw-auth-view').classList.contains('hidden')) {
            triggerWindowsHelloUnlock(true).catch(() => {});
          }
        }, 220);
      } else {
        pendingWindowsHelloReauth = true;
      }
    }
  }

  async function renderPasswordEntries() {
    const list = $('pw-entries-list');
    clearChildren(list);
    for (const timer of revealTimers.values()) clearTimeout(timer);
    revealTimers.clear();

    const [entries, auditReport] = await Promise.all([
      velo.pwList(),
      refreshPasswordSecurityAudit()
    ]);
    const findingById = new Map();
    if (auditReport && Array.isArray(auditReport.findings)) {
      for (const f of auditReport.findings) findingById.set(f.id, f);
    }

    if (!entries.length) {
      list.appendChild(el('div', { className: 'empty-state', text: 'No saved logins yet. Add your first encrypted credential above.' }));
      return;
    }

    for (const item of entries) {
      const secretSpan = el('span', { text: '••••••••••••' });
      let revealed = false;
      const finding = findingById.get(item.id) || null;

      const toggleBtn = el('button', {
        className: 'small-btn',
        text: 'Show (10s)',
        onClick: () => {
          if (revealed) {
            revealed = false;
            secretSpan.textContent = '••••••••••••';
            toggleBtn.textContent = 'Show (10s)';
            if (revealTimers.has(item.id)) clearTimeout(revealTimers.get(item.id));
            return;
          }
          revealed = true;
          secretSpan.textContent = item.password;
          toggleBtn.textContent = 'Hide';
          const t = setTimeout(() => {
            revealed = false;
            secretSpan.textContent = '••••••••••••';
            toggleBtn.textContent = 'Show (10s)';
          }, 10000);
          revealTimers.set(item.id, t);
        }
      });

      const infoChildren = [
        el('div', { className: 'list-card-title', text: item.siteName || item.siteUrl }),
        el('div', { className: 'list-card-sub' }, [
          document.createTextNode(`${item.username} • `),
          secretSpan
        ])
      ];

      if (finding && finding.hasIssue) {
        const badges = [];
        if (finding.isCompromised) {
          badges.push(el('span', {
            className: 'pw-risk-pill risk-bad',
            text: (finding.hibpBreachCount || 0) > 0 ? 'Breached' : 'Compromised'
          }));
        }
        if (finding.isReused) {
          badges.push(el('span', {
            className: 'pw-risk-pill risk-warn',
            text: `Reused ${finding.reuseCount}×`
          }));
        }
        if (finding.isWeak) {
          badges.push(el('span', {
            className: 'pw-risk-pill risk-bad',
            text: `Weak (${finding.strengthScore})`
          }));
        }
        infoChildren.push(el('div', { className: 'pw-audit-reason-row' }, badges));
      }

      const actionButtons = [
        toggleBtn,
        el('button', {
          className: 'primary-btn',
          text: 'Copy',
          onClick: async () => {
            await velo.pwCopySecret(item.password);
            toast('Copied! Clipboard auto-clears in 30s.');
          }
        })
      ];
      if (finding && finding.hasIssue) {
        actionButtons.push(el('button', {
          className: 'small-btn',
          text: 'Fix',
          onClick: () => beginFixCredentialInForm(item)
        }));
      }
      actionButtons.push(el('button', {
        className: 'small-btn danger-btn',
        text: 'Delete',
        onClick: async () => {
          await velo.pwDelete(item.id);
          if (pwEditingEntryId === item.id) {
            $('pw-add-form').reset();
            $('pw-secret').type = 'password';
            resetPasswordFormEditMode();
          }
          await renderPasswordEntries();
        }
      }));

      list.appendChild(el('div', { className: 'list-card' }, [
        el('div', { className: 'list-card-info' }, infoChildren),
        el('div', { className: 'list-card-actions' }, actionButtons)
      ]));
    }
  }

  // --- Stealth Secret Media Vault ---
  async function openSecretVaultModal(isDefaultCode) {
    await velo.setContentProtection(true).catch(() => {});
    $('vault-status-note').textContent = isDefaultCode
      ? 'Unlocked with default code (#0000). Change your secret code below for maximum privacy.'
      : 'Encrypted in Velo with chunked AES-256-GCM. Original files are removed from Windows Explorer.';
    await refreshSecretVaultItems();
    openModal('modal-secret-vault');
  }

  async function refreshSecretVaultItems() {
    state.vaultItems = await velo.vaultList();
    renderSecretVaultItems();
  }

  function renderSecretVaultItems() {
    const list = $('vault-items-list');
    clearChildren(list);
    const filtered = state.vaultFilter === 'all'
      ? state.vaultItems
      : state.vaultItems.filter((x) => x.mediaType === state.vaultFilter);

    if (!filtered.length) {
      list.appendChild(el('div', {
        className: 'empty-state',
        text: 'No hidden files in this category. Click "+ Hide Files" to encrypt videos, photos, PDFs, or audio and remove originals from Explorer.'
      }));
      return;
    }

    for (const item of filtered) {
      list.appendChild(el('div', { className: 'list-card' }, [
        el('div', { className: 'list-card-info' }, [
          el('div', { className: 'list-card-title', text: item.displayName }),
          el('div', {
            className: 'list-card-sub',
            text: `${item.mediaType.toUpperCase()} • ${formatBytes(item.byteSize)} • Encrypted (.vlt)`
          })
        ]),
        el('div', { className: 'list-card-actions' }, [
          el('button', {
            className: 'primary-btn',
            text: 'Open',
            onClick: async () => {
              try {
                const decrypted = await velo.vaultOpenItem(item.id);
                const opensInAppViewer = ['video', 'audio', 'image', 'pdf'].includes(decrypted.mediaType);
                if (opensInAppViewer) {
                  returnToSecretVaultOnViewerClose = true;
                  // Temporarily hide vault modal while keeping content protection enabled
                  $('modal-secret-vault').classList.add('hidden');
                }
                openFileInVelo(decrypted);
              } catch (err) {
                returnToSecretVaultOnViewerClose = false;
                toast(`Decrypt failed: ${err.message}`);
              }
            }
          }),
          el('button', {
            className: 'small-btn',
            text: 'Restore',
            onClick: async () => {
              try {
                const res = await velo.vaultExportItem(item.id);
                if (!res.canceled) toast('Restored file to Windows folder');
              } catch (err) {
                toast(err.message);
              }
            }
          }),
          el('button', {
            className: 'small-btn danger-btn',
            text: 'Delete',
            onClick: async () => {
              await velo.vaultDeleteItem(item.id);
              await refreshSecretVaultItems();
              toast('Encrypted item permanently deleted');
            }
          })
        ])
      ]));
    }
  }

  // --- Split-Screen ---
  function toggleSplitScreen(forceState) {
    state.splitOpen = typeof forceState === 'boolean' ? forceState : !state.splitOpen;
    $('split-pane').classList.toggle('hidden', !state.splitOpen);
    if (state.splitOpen && !splitWebview) {
      splitWebview = document.createElement('webview');
      splitWebview.setAttribute('allowpopups', '');
      splitWebview.setAttribute('partition', 'persist:velo-main');
      splitWebview.setAttribute('useragent', getCleanChromeUserAgent());
      splitWebview.src = 'https://www.google.com';
      $('split-url-input').value = 'https://www.google.com';
      $('split-webview-host').appendChild(splitWebview);
    }
  }

  // --- Wire UI Events ---
  function wireUiEvents() {
    $('btn-new-tab').addEventListener('click', () => createTab(NEWTAB_URL));
    $('btn-new-private').addEventListener('click', () => createTab(NEWTAB_URL, { isPrivate: true }));
    $('btn-split-toggle').addEventListener('click', () => toggleSplitScreen());
    $('btn-split-close').addEventListener('click', () => toggleSplitScreen(false));
    $('btn-split-go').addEventListener('click', () => {
      if (!splitWebview) return;
      const target = normalizeUserInputToUrl($('split-url-input').value);
      splitWebview.src = target;
      $('split-url-input').value = target;
    });

    $('btn-theme-toggle').addEventListener('click', () => {
      state.theme = state.theme === 'dark' ? 'light' : 'dark';
      applyTheme();
      persistState();
    });

    $('btn-back').addEventListener('click', () => {
      const tab = getActiveTab();
      const wv = tab && tabWebviews.get(tab.id);
      if (wv && wv.canGoBack()) wv.goBack();
    });
    $('btn-forward').addEventListener('click', () => {
      const tab = getActiveTab();
      const wv = tab && tabWebviews.get(tab.id);
      if (wv && wv.canGoForward()) wv.goForward();
    });
    $('btn-reload').addEventListener('click', () => {
      const tab = getActiveTab();
      const wv = tab && tabWebviews.get(tab.id);
      if (!wv) return;
      if (tab.loading) wv.stop();
      else wv.reload();
    });
    $('btn-home').addEventListener('click', () => navigateActiveTab(NEWTAB_URL));
    $('btn-bookmark').addEventListener('click', toggleCurrentBookmark);

    $('omnibox-form').addEventListener('submit', (e) => {
      e.preventDefault();
      handleOmniboxSubmit($('omnibox-input').value);
    });
    $('start-search-form').addEventListener('submit', (e) => {
      e.preventDefault();
      handleOmniboxSubmit($('start-search-input').value);
    });

    $('btn-shield').addEventListener('click', () => {
      state.adBlockEnabled = !state.adBlockEnabled;
      applyTheme();
      persistState();
      toast(state.adBlockEnabled ? 'Ad & Tracker Shield enabled' : 'Ad & Tracker Shield paused');
    });

    // All-in-One Apps Bar
    document.querySelectorAll('.app-chip[data-app-url]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const url = btn.getAttribute('data-app-url');
        const title = btn.getAttribute('data-app-title');
        createTab(url, { title });
      });
    });

    $('btn-open-pro-player').addEventListener('click', () => {
      openMediaPlayer([]);
    });
    $('btn-open-local-video').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'video', multiple: true });
      if (files && files.length) openMediaPlayer(files, 0);
    });
    $('btn-open-local-audio').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'audio', multiple: true });
      if (files && files.length) openMediaPlayer(files, 0);
    });
    $('btn-open-local-image').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'image', multiple: false });
      if (files[0]) openImageViewer(files[0]);
    });
    $('btn-open-local-pdf').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'pdf', multiple: false });
      if (files[0]) openPdfViewer(files[0]);
    });

    // Quick start tiles
    document.querySelectorAll('.tool-tile[data-open-modal]').forEach((tile) => {
      tile.addEventListener('click', () => {
        const target = tile.getAttribute('data-open-modal');
        if (target === 'pdf') openPdfViewer(null);
        else if (target === 'speedtest') { drawSpeedGauge(0, 'Ready to test'); openModal('modal-speedtest'); }
        else if (target === 'passwords') openPasswordVaultModal();
        else if (target === 'downloads') { refreshDownloads(); openModal('modal-downloads'); }
      });
    });

    // Video & Audio Stream Downloader Modal (Always displays Name, Quality, Size & Type)
    const openMediaModal = async () => {
      await scanActiveWebviewMedia();
      renderDetectedMediaModal();
      openModal('modal-media');
      probeDetectedStreams(false).catch(() => {});
    };
    $('btn-media-grabber').addEventListener('click', openMediaModal);
    $('fab-save-media').addEventListener('click', openMediaModal);
    $('btn-rescan-media').addEventListener('click', async () => {
      await scanActiveWebviewMedia();
      renderDetectedMediaModal();
      probeDetectedStreams(true).catch(() => {});
      toast('Page rescanned for video & audio streams');
    });
    $('btn-download-all-media').addEventListener('click', () => {
      triggerBatchDownload(getMergedVideoStreams());
    });
    $('btn-hls-quality-cancel')?.addEventListener('click', () => {
      hlsQualityPickerSeq += 1;
      closeModal('modal-hls-quality');
    });
    $('btn-download-manual').addEventListener('click', async () => {
      const url = $('manual-media-url').value.trim();
      if (!url) return;
      try {
        const isM3u8 = /\.m3u8(\?|$)/i.test(url);
        const isStream = isM3u8 || /\.(mp4|webm|mkv|mov|mp3|wav|m4a|aac|ogg|flac)(\?|$)/i.test(url);
        if (isM3u8) {
          $('manual-media-url').value = '';
          await openHlsQualityPickerOrDownload({
            url,
            format: 'm3u8',
            referer: getActiveTab()?.url || '',
            webContentsId: getActiveWebContentsId()
          });
        } else if (isStream) {
          await triggerStreamDownload({
            url,
            format: /\.(mp3|wav|m4a|aac|ogg|flac)(\?|$)/i.test(url) ? 'audio' : 'mp4',
            referer: getActiveTab()?.url || '',
            webContentsId: getActiveWebContentsId()
          });
          $('manual-media-url').value = '';
        } else {
          toast('Downloading...');
          const rec = await velo.downloadUrl({
            url,
            referer: getActiveTab()?.url || '',
            webContentsId: getActiveWebContentsId()
          });
          toast(`Saved ${rec.filename}`);
          $('manual-media-url').value = '';
        }
      } catch (err) {
        toast(`Download failed: ${err.message}`);
      }
    });

    // Downloads Modal + Filter & Sort Controls
    $('btn-downloads').addEventListener('click', async () => {
      await refreshDownloads();
      openModal('modal-downloads');
    });
    $('btn-open-downloads-folder').addEventListener('click', () => velo.showInFolder(null));
    $('downloads-filter-bar').querySelectorAll('.filter-chip').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.downloadsFilter = btn.getAttribute('data-dl-filter') || 'all';
        renderDownloads();
      });
    });
    $('downloads-sort-select').addEventListener('change', (e) => {
      state.downloadsSort = e.target.value || 'date-desc';
      renderDownloads();
    });

    // Pro Player File Picker (Multi-select video/audio queue)
    $('btn-player-pick').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'media', multiple: true });
      if (files && files.length) openMediaPlayer(files, 0);
    });

    // Floating In-Browser Mini-Player Dock Controls
    wireInAppPipControls();

    // Image Viewer Controls
    $('btn-img-zoom-in').addEventListener('click', () => {
      state.imageViewer.scale = Math.min(4, state.imageViewer.scale + 0.25);
      applyImageTransform();
    });
    $('btn-img-zoom-out').addEventListener('click', () => {
      state.imageViewer.scale = Math.max(0.25, state.imageViewer.scale - 0.25);
      applyImageTransform();
    });
    $('btn-img-zoom-reset').addEventListener('click', () => {
      state.imageViewer.scale = 1;
      state.imageViewer.rotation = 0;
      applyImageTransform();
    });
    $('btn-img-rotate').addEventListener('click', () => {
      state.imageViewer.rotation = (state.imageViewer.rotation + 90) % 360;
      applyImageTransform();
    });
    $('btn-img-to-pdf').addEventListener('click', async () => {
      if (!state.imageViewer.filePath) {
        toast('Save image locally first to convert.');
        return;
      }
      try {
        const rec = await velo.imagesToPdf({
          filePaths: [state.imageViewer.filePath],
          outputName: $('image-viewer-title').textContent
        });
        toast(`Created ${rec.filename}`);
        closeModal('modal-image');
        openPdfViewer(rec);
      } catch (err) {
        toast(err.message);
      }
    });

    // PDF Tools Modal
    $('btn-pdf-tools').addEventListener('click', () => openPdfViewer(null));
    $('btn-pdf-open-local').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'pdf', multiple: false });
      if (files[0]) openPdfViewer(files[0]);
    });
    $('btn-pdf-from-page').addEventListener('click', async () => {
      const tab = getActiveTab();
      const wv = tab && tabWebviews.get(tab.id);
      if (!tab || tab.url === NEWTAB_URL || !wv) {
        toast('Open a webpage first to export it as PDF.');
        return;
      }
      try {
        toast('Exporting webpage to PDF...');
        const rec = await velo.printWebviewToPdf({
          webContentsId: wv.getWebContentsId(),
          title: tab.title || 'velo_page'
        });
        toast(`Saved ${rec.filename}`);
        openPdfViewer(rec);
      } catch (err) {
        toast(`PDF export failed: ${err.message}`);
      }
    });
    $('btn-pdf-from-images').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'image', multiple: true });
      if (!files.length) return;
      try {
        toast(`Converting ${files.length} image(s) to PDF...`);
        const rec = await velo.imagesToPdf({
          filePaths: files.map((f) => f.filePath),
          outputName: `velo_images_${Date.now()}`
        });
        toast(`Created ${rec.filename}`);
        openPdfViewer(rec);
      } catch (err) {
        toast(`Conversion failed: ${err.message}`);
      }
    });

    // Speed Test Modal
    $('btn-speedtest').addEventListener('click', () => {
      drawSpeedGauge(0, 'Ready to test');
      openModal('modal-speedtest');
    });
    $('btn-start-speedtest').addEventListener('click', async () => {
      state.speedTesting = true;
      $('btn-start-speedtest').disabled = true;
      $('btn-cancel-speedtest').classList.remove('hidden');
      $('metric-ping').textContent = '-- ms';
      $('metric-jitter').textContent = '-- ms';
      $('metric-down').textContent = '-- Mbps';
      $('metric-up').textContent = '-- Mbps';
      drawSpeedGauge(0, 'Measuring ping...');
      try {
        await velo.runSpeedTest();
      } catch (err) {
        if (!String(err.message).includes('Cancelled')) {
          toast(`Speed test error: ${err.message}`);
        }
        drawSpeedGauge(0, 'Test stopped');
      } finally {
        state.speedTesting = false;
        $('btn-start-speedtest').disabled = false;
        $('btn-cancel-speedtest').classList.add('hidden');
      }
    });
    $('btn-cancel-speedtest').addEventListener('click', () => {
      velo.cancelSpeedTest().catch(() => {});
    });

    // Password Vault Modal
    $('btn-pw-vault').addEventListener('click', () => openPasswordVaultModal());
    $('btn-pw-lock').addEventListener('click', async () => {
      await velo.pwLock();
      closeModal('modal-passwords');
      toast('Password Vault locked');
    });
    const helloUnlockBtn = $('btn-pw-hello-unlock');
    if (helloUnlockBtn) {
      helloUnlockBtn.addEventListener('click', () => {
        triggerWindowsHelloUnlock(false).catch(() => {});
      });
    }
    const helloToggleBtn = $('btn-pw-hello-toggle');
    if (helloToggleBtn) {
      helloToggleBtn.addEventListener('click', async () => {
        const currentlyEnabled = helloToggleBtn.getAttribute('data-hello-enabled') === 'true';
        helloToggleBtn.disabled = true;
        try {
          if (currentlyEnabled) {
            await velo.pwBioDisable();
            toast('Windows Hello quick unlock disabled');
          } else {
            helloToggleBtn.textContent = 'Verifying...';
            const res = await velo.pwBioEnable();
            if (res && res.ok) {
              toast('Windows Hello quick unlock enabled!');
            } else if (res && !res.canceled && res.error) {
              toast(res.error);
            }
          }
        } catch (err) {
          toast(err.message || 'Could not update Windows Hello setting.');
        } finally {
          await syncWindowsHelloUnlockedBar();
        }
      });
    }
    $('pw-auth-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const pass = $('pw-master-input').value;
      const confirmInput = $('pw-master-confirm');
      const isSetup = !confirmInput.classList.contains('hidden');
      try {
        if (isSetup) {
          if (pass !== confirmInput.value) {
            toast('Passphrases do not match.');
            return;
          }
          await velo.pwSetup(pass);
          toast('3-Layer Password Vault created');
        } else {
          await velo.pwUnlock(pass);
        }
        await openPasswordVaultModal({ skipAutoHello: true, animateReveal: true });
      } catch (err) {
        toast(err.message);
      }
    });
    $('pw-add-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      try {
        const wasUpdating = Boolean(pwEditingEntryId);
        await velo.pwSave({
          id: pwEditingEntryId || undefined,
          siteName: $('pw-site-name').value,
          siteUrl: $('pw-site-url').value,
          username: $('pw-username').value,
          password: $('pw-secret').value
        });
        $('pw-add-form').reset();
        $('pw-secret').type = 'password';
        resetPasswordFormEditMode();
        await renderPasswordEntries();
        toast(wasUpdating ? 'Password updated with 3-Layer MLV2 encryption' : 'Password saved with 3-Layer MLV2 encryption');
      } catch (err) {
        toast(err.message);
      }
    });
    $('btn-pw-cancel-edit')?.addEventListener('click', () => {
      $('pw-add-form').reset();
      $('pw-secret').type = 'password';
      resetPasswordFormEditMode();
    });
    $('btn-pw-audit-toggle')?.addEventListener('click', () => {
      const body = $('pw-audit-body');
      const btn = $('btn-pw-audit-toggle');
      if (!body || !btn) return;
      const expanded = body.classList.contains('hidden');
      body.classList.toggle('hidden', !expanded);
      btn.setAttribute('aria-expanded', expanded ? 'true' : 'false');
    });
    $('pw-audit-filters')?.querySelectorAll('.filter-chip').forEach((btn) => {
      btn.addEventListener('click', () => {
        pwAuditFilter = btn.getAttribute('data-audit-filter') || 'issues';
        if (pwAuditReport) renderPasswordSecurityAudit(pwAuditReport);
      });
    });
    $('btn-pw-audit-hibp')?.addEventListener('click', async () => {
      if (pwAuditHibpBusy) return;
      const btn = $('btn-pw-audit-hibp');
      const statusEl = $('pw-audit-hibp-status');
      pwAuditHibpBusy = true;
      if (btn) {
        btn.disabled = true;
        btn.textContent = 'Checking HIBP...';
      }
      if (statusEl) {
        statusEl.textContent = 'Checking 5-character SHA-1 prefixes via Have I Been Pwned k-anonymity...';
      }
      try {
        const res = await velo.pwAuditHibp();
        if (res && res.report) {
          renderPasswordSecurityAudit(res.report);
          await renderPasswordEntries();
        }
        const exposed = res && typeof res.exposedCount === 'number' ? res.exposedCount : 0;
        const msg = exposed === 0
          ? 'Live HIBP check passed — 0 passwords matched known public breaches.'
          : `Live HIBP check found ${exposed} breached password${exposed === 1 ? '' : 's'} — rotate immediately.`;
        if (statusEl) statusEl.textContent = msg;
        toast(msg);
      } catch (err) {
        if (statusEl) {
          statusEl.textContent = `Live breach check unavailable offline (${err.message || 'network error'}).`;
        }
      } finally {
        pwAuditHibpBusy = false;
        if (btn) {
          btn.disabled = false;
          btn.textContent = pwAuditReport && pwAuditReport.hibpChecked ? 'Recheck Live Breaches' : 'Check Live Breaches';
        }
      }
    });

    // Secret Media Vault Modal
    $('btn-vault-hide-files').addEventListener('click', async () => {
      try {
        const res = await velo.vaultHideDialog();
        if (res.added.length) {
          toast(`Encrypted & hid ${res.added.length} file(s). Originals removed from Explorer.`);
          await refreshSecretVaultItems();
        }
        if (res.warnings && res.warnings.length) {
          toast(res.warnings[0]);
        }
      } catch (err) {
        toast(err.message);
      }
    });
    $('btn-vault-lock').addEventListener('click', async () => {
      returnToSecretVaultOnViewerClose = false;
      if (proPlayer && typeof proPlayer.stopAndReleaseFileHandles === 'function') {
        proPlayer.stopAndReleaseFileHandles();
      }
      closeModal('modal-player');
      closeModal('modal-image');
      closeModal('modal-pdf');
      await velo.vaultLock();
      closeModal('modal-secret-vault');
      toast('Secret Vault locked & preview cache wiped');
    });
    $('vault-filter-bar').querySelectorAll('.filter-chip').forEach((btn) => {
      btn.addEventListener('click', () => {
        $('vault-filter-bar').querySelectorAll('.filter-chip').forEach((b) => b.classList.remove('active'));
        btn.classList.add('active');
        state.vaultFilter = btn.getAttribute('data-vault-filter') || 'all';
        renderSecretVaultItems();
      });
    });
    $('vault-code-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const nextCode = $('vault-new-code-input').value.trim();
      if (nextCode.length < 4) {
        toast('Secret code must be at least 4 characters.');
        return;
      }
      try {
        toast('Re-encrypting vault under new secret code...');
        await velo.vaultChangeCode(nextCode);
        $('vault-new-code-input').value = '';
        $('vault-status-note').textContent = 'Custom secret code active. Original files are removed from Windows Explorer.';
        toast('Secret code updated successfully!');
      } catch (err) {
        toast(err.message);
      }
    });

    // Settings Modal
    $('btn-settings').addEventListener('click', () => {
      renderHistory();
      if (translatorCtrl) translatorCtrl.syncSettingsUi().catch(() => {});
      openModal('modal-settings');
    });
    $('setting-adblock').addEventListener('change', (e) => {
      state.adBlockEnabled = e.target.checked;
      applyTheme();
      persistState();
    });
    $('setting-appsbar').addEventListener('change', (e) => {
      state.appsBarVisible = e.target.checked;
      applyTheme();
      persistState();
    });
    if ($('setting-notifications')) {
      $('setting-notifications').addEventListener('change', (e) => {
        state.notificationsEnabled = e.target.checked;
        persistState();
        toast(state.notificationsEnabled ? 'Download notifications enabled' : 'Download notifications muted');
      });
    }
    $('setting-search-engine').addEventListener('change', (e) => {
      state.searchEngine = e.target.value;
      persistState();
    });
    $('btn-clear-history').addEventListener('click', () => {
      state.history = [];
      persistState();
      renderHistory();
      toast('History cleared');
    });

    // Modal Close Buttons & Backdrop click
    document.querySelectorAll('.modal-close').forEach((btn) => {
      btn.addEventListener('click', () => closeModal(btn.getAttribute('data-close')));
    });
    document.querySelectorAll('.modal-backdrop').forEach((backdrop) => {
      backdrop.addEventListener('click', (e) => {
        if (e.target === backdrop) closeModal(backdrop.id);
      });
    });

    // Inline Google Sign-In Recovery Actions (universal across all websites)
    if ($('btn-google-auth-window')) {
      $('btn-google-auth-window').addEventListener('click', async () => {
        const tab = getActiveTab();
        if (!tab || !tab.url) return;
        try {
          await velo.openGoogleAuthWindow({
            url: tab.url,
            fallbackUrl: tab.lastOAuthStartUrl || '',
            originatingUrl: tab.lastNonGoogleUrl || '',
            webContentsId: getActiveWebContentsId(),
            isPrivate: tab.isPrivate
          });
        } catch (err) {
          toast(`Auth window failed: ${err.message}`);
        }
      });
    }
    if ($('btn-google-auth-external')) {
      $('btn-google-auth-external').addEventListener('click', async () => {
        const tab = getActiveTab();
        const target = (tab && (tab.lastNonGoogleUrl || tab.lastOAuthStartUrl || tab.url)) || '';
        if (!target) return;
        try {
          await velo.openExternalHttps(target);
        } catch (err) {
          toast(err.message || 'Unable to open system browser.');
        }
      });
    }
    if ($('btn-google-auth-dismiss')) {
      $('btn-google-auth-dismiss').addEventListener('click', () => {
        const tab = getActiveTab();
        dismissedGoogleAuthUrl = (tab && tab.url) ? String(tab.url) : '';
        syncGoogleAuthRecoveryBar();
      });
    }

    // Trigger pending Windows Hello biometric re-auth as soon as Velo regains focus
    window.addEventListener('focus', () => {
      if (!pendingWindowsHelloReauth) return;
      const pwModal = $('modal-passwords');
      const authView = $('pw-auth-view');
      if (pwModal && !pwModal.classList.contains('hidden') && authView && !authView.classList.contains('hidden')) {
        pendingWindowsHelloReauth = false;
        setTimeout(() => {
          if (!$('modal-passwords').classList.contains('hidden') && !$('pw-auth-view').classList.contains('hidden')) {
            triggerWindowsHelloUnlock(true).catch(() => {});
          }
        }, 180);
      } else {
        pendingWindowsHelloReauth = false;
      }
    });

    // Global Keyboard Shortcuts
    window.addEventListener('keydown', (e) => {
      if (e.ctrlKey && e.key.toLowerCase() === 't') {
        e.preventDefault();
        createTab(NEWTAB_URL);
      } else if (e.ctrlKey && e.shiftKey && e.key.toLowerCase() === 'n') {
        e.preventDefault();
        createTab(NEWTAB_URL, { isPrivate: true });
      } else if (e.ctrlKey && e.key.toLowerCase() === 'w') {
        e.preventDefault();
        if (state.activeTabId) closeTab(state.activeTabId);
      } else if (e.ctrlKey && e.key.toLowerCase() === 'l') {
        e.preventDefault();
        $('omnibox-input').focus();
        $('omnibox-input').select();
      } else if (e.ctrlKey && e.key.toLowerCase() === 'r') {
        e.preventDefault();
        const tab = getActiveTab();
        const wv = tab && tabWebviews.get(tab.id);
        if (wv) wv.reload();
      } else if (e.ctrlKey && e.key.toLowerCase() === 'j') {
        e.preventDefault();
        refreshDownloads().then(() => openModal('modal-downloads'));
      } else if (e.key === 'Escape') {
        document.querySelectorAll('.modal-backdrop:not(.hidden)').forEach((m) => closeModal(m.id));
      }
    });
  }

  // --- Wire IPC Events from Main Process ---
  function wireMainEvents() {
    velo.onTrackerBlocked(({ total }) => {
      state.totalBlockedCount = total;
      $('shield-count').textContent = String(total);
    });

    velo.onDownloadUpdated((record) => {
      if (record.state === 'cancelled') {
        state.downloads = state.downloads.filter((d) => d.id !== record.id);
      } else {
        const idx = state.downloads.findIndex((d) => d.id === record.id);
        if (idx >= 0) state.downloads[idx] = { ...state.downloads[idx], ...record };
        else state.downloads.unshift(record);
      }
      updateDownloadsNavBadge();
      if (!$('modal-downloads').classList.contains('hidden')) {
        renderDownloads();
      }
      if (record.state === 'completed') {
        toast(`Downloaded: ${record.filename}`);
      }
    });

    velo.onStreamsUpdated(({ webContentsId, streams }) => {
      const activeWcId = getActiveWebContentsId();
      if (!activeWcId || Number(webContentsId) !== Number(activeWcId)) {
        return;
      }
      state.interceptedStreams = Array.isArray(streams) ? streams : [];
      updateMediaBadges();
      if (!$('modal-media').classList.contains('hidden')) {
        renderDetectedMediaModal();
        probeDetectedStreams(false).catch(() => {});
      }
    });

    velo.onSpeedTestProgress((data) => {
      if (typeof data.pingMs === 'number') $('metric-ping').textContent = `${data.pingMs} ms`;
      if (typeof data.jitterMs === 'number') $('metric-jitter').textContent = `${data.jitterMs} ms`;
      if (typeof data.downloadMbps === 'number') $('metric-down').textContent = `${data.downloadMbps} Mbps`;
      if (typeof data.uploadMbps === 'number') $('metric-up').textContent = `${data.uploadMbps} Mbps`;

      if (data.phase === 'ping') drawSpeedGauge(0, 'Measuring latency...');
      else if (data.phase === 'download') drawSpeedGauge(data.mbps || 0, 'Testing download speed...');
      else if (data.phase === 'upload') drawSpeedGauge(data.mbps || 0, 'Testing upload speed...');
      else if (data.phase === 'done') drawSpeedGauge(data.downloadMbps || 0, 'Speed test complete');
    });

    velo.onOpenExternalTarget((target) => {
      if (!target) return;
      if (target.kind === 'url' && target.value) {
        createTab(target.value);
      } else if (target.kind === 'file') {
        openFileInVelo(target);
      }
    });

    velo.onVaultsAutoLocked((payload) => {
      const pwModal = $('modal-passwords');
      const wasPwOpen = pwModal && !pwModal.classList.contains('hidden');
      const reason = payload && payload.reason ? payload.reason : '';
      const isInactivityOrBg = reason === 'inactivity' || reason === 'minimize' || reason === 'lock-screen' || reason === 'suspend';

      if (!payload || !payload.passwordOnly) {
        returnToSecretVaultOnViewerClose = false;
        if (proPlayer && typeof proPlayer.stopAndReleaseFileHandles === 'function') {
          proPlayer.stopAndReleaseFileHandles();
        }
        closeModal('modal-secret-vault');
      }

      if (!payload || payload.passwordLocked !== false) {
        if (wasPwOpen && isInactivityOrBg) {
          // Keep the frosted vault modal open and transition smoothly to biometric re-auth
          const isFocused = document.hasFocus();
          if (!isFocused) {
            pendingWindowsHelloReauth = true;
          }
          openPasswordVaultModal({
            skipAutoHello: !isFocused,
            animateLockTransition: true
          }).catch(() => {});
          if (reason === 'inactivity') {
            toast('Password Vault locked after inactivity — re-authenticate to resume.');
          }
        } else {
          closeModal('modal-passwords');
        }
      }
    });

    // Sync parent browser tab when dedicated Google OAuth window finishes sign-in
    velo.onGoogleAuthCompleted(({ webContentsId, url }) => {
      if (!url) return;
      dismissedGoogleAuthUrl = '';
      let targetTab = null;
      if (webContentsId) {
        for (const tab of state.tabs) {
          const wv = tabWebviews.get(tab.id);
          try {
            if (wv && typeof wv.getWebContentsId === 'function' && Number(wv.getWebContentsId()) === Number(webContentsId)) {
              targetTab = tab;
              break;
            }
          } catch {}
        }
      }
      if (!targetTab) {
        targetTab = getActiveTab();
      }
      if (targetTab) {
        ensureWebviewForTab(targetTab, url);
        targetTab.url = url;
        if (state.activeTabId === targetTab.id) {
          syncNavChrome();
        }
      }
      toast('Signed in with Google');
    });

    // Auto-PiP when the main Velo Browser window is minimized while a video is playing
    velo.onWindowMinimized(async () => {
      if (proPlayer && proPlayer.isActivelyPlayingVideo()) {
        await proPlayer.popOutToFloatingPip().catch(() => {});
        return;
      }
      const miniVid = $('in-app-pip-video');
      if (inAppPipState.active && inAppPipState.payload && !miniVid.paused) {
        const payload = {
          ...inAppPipState.payload,
          currentTime: miniVid.currentTime || 0,
          playbackRate: miniVid.playbackRate || 1,
          volume: miniVid.volume
        };
        closeInAppPip();
        await velo.openFloatingPip(payload).catch(() => {});
        return;
      }
      const captured = await capturePlayingVideoFromWebview(getActiveTab(), true);
      if (captured && captured.url) {
        await velo.openFloatingPip(captured).catch(() => {});
      }
    });

    // Resume playback inside Pro Player when user clicks "Back to Velo" in Floating PiP window
    velo.onPipReturned((payload) => {
      if (payload && payload.url) {
        openMediaPlayer(payload, 0, payload.currentTime || 0);
      }
    });
  }

  // --- Bootstrap ---
  async function init() {
    const saved = await velo.loadState();
    state.theme = saved.theme || 'dark';
    state.adBlockEnabled = saved.adBlockEnabled !== false;
    state.notificationsEnabled = saved.notificationsEnabled !== false;
    state.searchEngine = saved.searchEngine || 'google';
    state.appsBarVisible = saved.appsBarVisible !== false;
    state.totalBlockedCount = saved.totalBlockedCount || 0;
    state.bookmarks = Array.isArray(saved.bookmarks) ? saved.bookmarks : [];
    state.history = Array.isArray(saved.history) ? saved.history : [];
    state.notes = Array.isArray(saved.notes) ? saved.notes : [];
    state.recentlyClosedTabs = Array.isArray(saved.recentlyClosedTabs) ? saved.recentlyClosedTabs : [];

    proPlayer = window.createVeloProPlayer({
      velo,
      $,
      el,
      clearChildren,
      toast,
      openModal,
      closeModal,
      getDownloads: () => state.downloads,
      onMediaPlayStart: pauseActiveWebviewMedia
    });

    browserTools = window.createVeloBrowserTools({
      velo,
      $,
      el,
      clearChildren,
      toast,
      openModal,
      closeModal,
      state,
      tabWebviews,
      NEWTAB_URL,
      getActiveTab,
      getActiveWebContentsId,
      selectTab,
      createTab,
      closeTab,
      renderTabs,
      syncNavChrome,
      persistState,
      openImageViewer,
      openPdfViewer,
      refreshDownloads
    });

    translatorCtrl = window.createVeloTranslatorController({
      velo,
      $,
      toast,
      openModal,
      NEWTAB_URL,
      getActiveTab,
      tabWebviews
    });
    pwGeneratorCtrl = window.createVeloPasswordGeneratorController({
      velo,
      $,
      toast
    });
    vpnAutoLockCtrl = window.createVeloVpnAndAutoLockController({
      velo,
      $,
      el,
      clearChildren,
      toast,
      openModal
    });

    applyTheme();
    renderBookmarks();
    wireUiEvents();
    browserTools.wireAllToolEvents();
    await translatorCtrl.initAndWire();
    pwGeneratorCtrl.wireEvents();
    await vpnAutoLockCtrl.initAndWire();
    wireMainEvents();
    refreshDownloads().catch(() => {});
    drawSpeedGauge(0, 'Ready to test');

    const savedPinned = Array.isArray(saved.pinnedTabs) ? saved.pinnedTabs : [];
    for (const pt of savedPinned.slice(0, 8)) {
      if (pt && pt.url) {
        createTab(pt.url, { title: pt.title || pt.url, isPinned: true, background: true });
      }
    }
    createTab(NEWTAB_URL);
  }

  init().catch((err) => {
    toast(`Startup error: ${err.message}`);
  });
})();
