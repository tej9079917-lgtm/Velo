'use strict';

/**
 * Velo Renderer Controller for:
 * 1. EasyList Privacy Shield Popover & Cosmetic Ad-Hiding CSS Injection
 * 2. Website Password Autofill Bar & Save-Password Prompts (works with Locked + Windows Hello Vault)
 * 3. GitHub Releases Update Checker Banner & Settings Integration
 */
window.createVeloShieldAndAutofillController = function createVeloShieldAndAutofillController(ctx) {
  const {
    velo, $, el, clearChildren, toast, openModal, closeModal,
    state, tabWebviews, NEWTAB_URL, getActiveTab, getActiveWebContentsId,
    createTab, openPasswordVaultModal, persistState, refreshDownloads
  } = ctx;

  // =========================================================================
  // 1. PRIVACY SHIELD & COSMETIC BLOCKER
  // =========================================================================
  let latestShieldStatus = null;

  function formatRelativeTime(ts) {
    if (!ts) return 'Built-in core (not refreshed yet)';
    const mins = Math.max(0, Math.round((Date.now() - ts) / 60000));
    if (mins < 1) return 'Updated just now';
    if (mins < 60) return `Updated ${mins}m ago`;
    const hrs = Math.round(mins / 60);
    if (hrs < 48) return `Updated ${hrs}h ago`;
    return `Updated ${Math.round(hrs / 24)}d ago`;
  }

  function syncShieldButton(status) {
    const btn = $('btn-shield');
    const badge = $('shield-count');
    if (!btn || !status) return;
    const paused = Boolean(status.isActiveHostPaused);
    const active = Boolean(status.enabled && !paused);
    btn.classList.toggle('shield-on', active);
    btn.classList.toggle('shield-paused', Boolean(status.enabled && paused));
    const tabBlocked = status.tabStats ? Number(status.tabStats.blocked || 0) : 0;
    if (badge) {
      badge.textContent = String(tabBlocked > 0 ? tabBlocked : (status.totalBlocked || 0));
    }
    btn.title = !status.enabled
      ? 'Privacy Shield: OFF (click to configure)'
      : paused
      ? `Privacy Shield paused on ${status.activeHost}`
      : `Privacy Shield ON • ${tabBlocked} blocked on this tab (${status.totalBlocked || 0} total)`;
  }

  function renderShieldPopover(status) {
    if (!status) return;
    latestShieldStatus = status;
    syncShieldButton(status);

    const masterToggle = $('shield-master-toggle');
    const cosmeticToggle = $('shield-cosmetic-toggle');
    const trackingToggle = $('shield-tracking-toggle');
    const httpsToggle = $('shield-https-toggle');
    const gpcToggle = $('shield-gpc-toggle');
    const siteLabel = $('shield-active-host');
    const pauseSiteBtn = $('btn-shield-toggle-site');
    const ruleSummary = $('shield-rule-summary');
    const tabCountEl = $('shield-tab-blocked-count');
    const totalCountEl = $('shield-total-blocked-count');
    const domainsList = $('shield-blocked-domains');
    const customList = $('shield-custom-rules-list');

    if (masterToggle) masterToggle.checked = Boolean(status.enabled);
    if (cosmeticToggle) cosmeticToggle.checked = Boolean(status.cosmeticBlocking);
    if (trackingToggle) trackingToggle.checked = Boolean(status.stripTrackingParams);
    if (httpsToggle) httpsToggle.checked = Boolean(status.httpsOnly);
    if (gpcToggle) gpcToggle.checked = Boolean(status.gpcEnabled);

    if (ruleSummary) {
      const count = Number(status.ruleCount || 0).toLocaleString();
      ruleSummary.textContent = `${count} EasyList rules • ${formatRelativeTime(status.lastUpdatedAt)}`;
    }
    if (tabCountEl) tabCountEl.textContent = String((status.tabStats && status.tabStats.blocked) || 0);
    if (totalCountEl) totalCountEl.textContent = String(status.totalBlocked || 0);

    if (siteLabel && pauseSiteBtn) {
      if (status.activeHost) {
        siteLabel.textContent = status.activeHost;
        pauseSiteBtn.disabled = !status.enabled;
        pauseSiteBtn.textContent = status.isActiveHostPaused ? 'Resume Shield Here' : 'Pause on This Site';
        pauseSiteBtn.classList.toggle('primary-btn', Boolean(status.isActiveHostPaused));
        pauseSiteBtn.classList.toggle('small-btn', !status.isActiveHostPaused);
      } else {
        siteLabel.textContent = 'Start Page / Local';
        pauseSiteBtn.disabled = true;
        pauseSiteBtn.textContent = 'Pause on This Site';
      }
    }

    if (domainsList) {
      clearChildren(domainsList);
      const top = (status.tabStats && status.tabStats.topDomains) || [];
      if (top.length === 0) {
        domainsList.appendChild(el('div', {
          className: 'modal-sub',
          style: 'margin:4px 0;',
          text: status.enabled ? 'No trackers blocked on this tab yet.' : 'Privacy Shield is currently turned off.'
        }));
      } else {
        for (const item of top.slice(0, 6)) {
          domainsList.appendChild(el('div', { className: 'shield-domain-row' }, [
            el('span', { className: 'shield-domain-name', text: item.domain }),
            el('span', { className: 'badge', text: String(item.count) })
          ]));
        }
      }
    }

    if (customList) {
      clearChildren(customList);
      const rules = status.customRules || [];
      if (rules.length === 0) {
        customList.appendChild(el('span', {
          className: 'modal-sub',
          style: 'margin:0;',
          text: 'No custom rules added'
        }));
      } else {
        for (const r of rules.slice(0, 12)) {
          const removeBtn = el('button', {
            type: 'button',
            className: 'shield-rule-del',
            title: `Remove ${r}`,
            text: '×'
          });
          removeBtn.addEventListener('click', async () => {
            await velo.shieldRemoveRule(r).catch(() => {});
            await refreshShieldStatus();
          });
          customList.appendChild(el('span', { className: 'shield-rule-chip' }, [
            el('span', { text: r }),
            removeBtn
          ]));
        }
      }
    }
  }

  async function refreshShieldStatus() {
    if (!velo.shieldGetStatus) return null;
    const tab = getActiveTab();
    const pageUrl = tab && tab.url && tab.url !== NEWTAB_URL ? tab.url : '';
    const wcId = getActiveWebContentsId() || 0;
    try {
      const status = await velo.shieldGetStatus({ pageUrl, webContentsId: wcId });
      renderShieldPopover(status);
      return status;
    } catch {
      return null;
    }
  }

  async function applyCosmeticCssForTab(tab, wv) {
    if (!tab || !wv || !velo.shieldGetCosmeticCss) return;
    if (!tab.url || !/^https?:\/\//i.test(tab.url)) return;
    try {
      if (tab.shieldCssKey) {
        await wv.removeInsertedCSS(tab.shieldCssKey).catch(() => {});
        tab.shieldCssKey = null;
      }
      const css = await velo.shieldGetCosmeticCss(tab.url);
      if (css && css.trim()) {
        tab.shieldCssKey = await wv.insertCSS(css);
      }
    } catch {}
  }

  // =========================================================================
  // 2. PASSWORD AUTOFILL & SAVE-PASSWORD PROMPTS
  // =========================================================================
  const tabAutofillState = new Map(); // tabId -> { url, hostname, locked, matches, matchCount, hasPasswordField, dismissedUrl }
  const tabSavePromptState = new Map(); // tabId -> { url, origin, hostname, siteName, username, password, isUpdate }
  let pendingPostUnlockAction = null; // { type: 'autofill' | 'save', tabId, payload }

  function renderAutofillBar() {
    const bar = $('autofill-bar');
    if (!bar) return;
    const tab = getActiveTab();
    if (!tab || !tab.url || !/^https?:\/\//i.test(tab.url)) {
      bar.classList.add('hidden');
      return;
    }
    const info = tabAutofillState.get(tab.id);
    if (!info || !info.hasPasswordField || info.matchCount <= 0 || info.dismissedUrl === info.hostname) {
      bar.classList.add('hidden');
      return;
    }

    bar.classList.remove('hidden');
    const textEl = $('autofill-bar-text');
    const selectEl = $('autofill-account-select');
    const fillBtn = $('btn-autofill-apply');
    const unlockBtn = $('btn-autofill-unlock');

    if (info.locked) {
      textEl.textContent = `${info.matchCount} saved login${info.matchCount > 1 ? 's' : ''} for ${info.hostname} — Unlock Vault to Auto-Fill`;
      if (selectEl) selectEl.classList.add('hidden');
      if (fillBtn) fillBtn.classList.add('hidden');
      if (unlockBtn) unlockBtn.classList.remove('hidden');
    } else {
      const matches = info.matches || [];
      if (matches.length === 0) {
        bar.classList.add('hidden');
        return;
      }
      if (unlockBtn) unlockBtn.classList.add('hidden');
      if (fillBtn) fillBtn.classList.remove('hidden');
      if (selectEl) {
        clearChildren(selectEl);
        for (const m of matches) {
          const opt = document.createElement('option');
          opt.value = m.id;
          opt.textContent = `${m.username || '(no username)'}${m.siteName ? ` — ${m.siteName}` : ''}`;
          selectEl.appendChild(opt);
        }
        selectEl.classList.toggle('hidden', matches.length <= 1);
      }
      const primary = matches[0];
      textEl.textContent = matches.length === 1
        ? `Auto-Fill ${primary.username || info.hostname} on ${info.hostname}`
        : `${matches.length} accounts ready for ${info.hostname}`;
    }
  }

  function renderSavePasswordBar() {
    const bar = $('save-password-bar');
    if (!bar) return;
    const tab = getActiveTab();
    if (!tab || tab.isPrivate) {
      bar.classList.add('hidden');
      return;
    }
    const pending = tabSavePromptState.get(tab.id);
    if (!pending) {
      bar.classList.add('hidden');
      return;
    }
    bar.classList.remove('hidden');
    const titleEl = $('save-password-text');
    const saveBtn = $('btn-save-password-confirm');
    const who = pending.username ? `${pending.username} on ${pending.hostname}` : pending.hostname;
    if (titleEl) {
      titleEl.textContent = pending.isUpdate
        ? `Update saved password for ${who}?`
        : `Save password for ${who} in Velo Vault?`;
    }
    if (saveBtn) {
      saveBtn.textContent = pending.needsVaultSetup
        ? 'Set Up Vault & Save'
        : pending.vaultLocked
        ? 'Unlock & Save'
        : (pending.isUpdate ? 'Update Password' : 'Save Password');
    }
  }

  async function evaluateAutofillForTab(tab, hasPasswordField) {
    if (!tab || !tab.url || !/^https?:\/\//i.test(tab.url) || !velo.pwMatchUrl) return;
    try {
      const res = await velo.pwMatchUrl(tab.url);
      const prev = tabAutofillState.get(tab.id);
      const dismissedUrl = prev && prev.dismissedUrl === res.hostname ? prev.dismissedUrl : '';
      tabAutofillState.set(tab.id, {
        url: tab.url,
        hostname: res.hostname || '',
        configured: Boolean(res.configured),
        locked: Boolean(res.locked),
        matchCount: Number(res.matchCount) || 0,
        matches: Array.isArray(res.matches) ? res.matches : [],
        hasPasswordField: Boolean(hasPasswordField || (prev && prev.url === tab.url && prev.hasPasswordField)),
        dismissedUrl
      });
      if (tab.id === state.activeTabId) {
        renderAutofillBar();
      }
    } catch {}
  }

  function applyCredentialsToTab(tabId, cred) {
    if (!cred) return;
    const wv = tabWebviews.get(tabId);
    if (!wv) return;
    try {
      wv.send('velo:autofill-apply', {
        username: cred.username || '',
        password: cred.password || ''
      });
      const info = tabAutofillState.get(tabId);
      if (info) {
        info.dismissedUrl = info.hostname;
      }
      renderAutofillBar();
    } catch (err) {
      toast(`Could not auto-fill page: ${err.message}`);
    }
  }

  async function handleLoginSubmitted(tab, payload) {
    if (!tab || tab.isPrivate || !payload || !payload.password || !velo.pwMatchUrl) return;
    try {
      const res = await velo.pwMatchUrl(payload.url || tab.url);
      const cleanUser = String(payload.username || '').trim().toLowerCase();
      let isUpdate = false;
      if (!res.locked && Array.isArray(res.matches)) {
        const exactSame = res.matches.find((m) =>
          String(m.username || '').trim().toLowerCase() === cleanUser &&
          String(m.password || '') === String(payload.password)
        );
        if (exactSame) return; // Already saved identically — don't nag
        const sameUserDiffPw = res.matches.find((m) =>
          String(m.username || '').trim().toLowerCase() === cleanUser
        );
        isUpdate = Boolean(sameUserDiffPw);
      }
      tabSavePromptState.set(tab.id, {
        url: payload.url || tab.url,
        origin: payload.origin || '',
        hostname: payload.hostname || res.hostname || '',
        siteName: payload.siteName || payload.hostname || 'Website',
        username: payload.username || '',
        password: payload.password,
        isUpdate,
        vaultLocked: Boolean(res.locked),
        needsVaultSetup: !res.configured
      });
      if (tab.id === state.activeTabId) {
        renderSavePasswordBar();
      }
    } catch {}
  }

  async function completePendingSaveForTab(tabId) {
    const pending = tabSavePromptState.get(tabId);
    if (!pending) return;
    try {
      const res = await velo.pwUpsertCaptured({
        siteName: pending.siteName,
        siteUrl: pending.origin || pending.url,
        username: pending.username,
        password: pending.password
      });
      tabSavePromptState.delete(tabId);
      renderSavePasswordBar();
      toast(res && res.updated ? `Updated password for ${pending.hostname}` : `Saved password for ${pending.hostname} in 3-Layer Vault`);
      const tab = state.tabs.find((t) => t.id === tabId);
      if (tab) {
        await evaluateAutofillForTab(tab, false);
      }
    } catch (err) {
      toast(`Could not save password: ${err.message}`);
    }
  }

  async function onVaultUnlocked() {
    const action = pendingPostUnlockAction;
    pendingPostUnlockAction = null;

    const activeTab = getActiveTab();
    if (activeTab) {
      await evaluateAutofillForTab(activeTab, false);
    }

    if (!action) {
      renderAutofillBar();
      renderSavePasswordBar();
      return;
    }

    if (action.type === 'autofill') {
      const tab = state.tabs.find((t) => t.id === action.tabId);
      if (tab) {
        await evaluateAutofillForTab(tab, true);
        const info = tabAutofillState.get(tab.id);
        if (info && !info.locked && info.matches && info.matches.length === 1) {
          closeModal('modal-passwords');
          applyCredentialsToTab(tab.id, info.matches[0]);
          toast(`Auto-filled login for ${info.hostname}`);
        } else if (info && !info.locked && info.matches && info.matches.length > 1) {
          closeModal('modal-passwords');
          renderAutofillBar();
          toast('Vault unlocked — pick an account in the Auto-Fill bar.');
        }
      }
    } else if (action.type === 'save') {
      closeModal('modal-passwords');
      await completePendingSaveForTab(action.tabId);
    }
  }

  function attachWebviewShieldAndAutofill(tab, wv) {
    wv.addEventListener('dom-ready', () => {
      applyCosmeticCssForTab(tab, wv);
    });
    wv.addEventListener('did-finish-load', () => {
      applyCosmeticCssForTab(tab, wv);
      if (tab.id === state.activeTabId) {
        refreshShieldStatus();
      }
    });
    wv.addEventListener('did-start-navigation', (e) => {
      if (e.isMainFrame && e.url && e.url !== tab.url) {
        tabAutofillState.delete(tab.id);
        if (tab.id === state.activeTabId) {
          renderAutofillBar();
        }
      }
    });
    wv.addEventListener('ipc-message', (e) => {
      if (!e || !e.channel) return;
      const payload = Array.isArray(e.args) ? e.args[0] : null;
      if (e.channel === 'velo:login-form-detected') {
        if (payload && payload.hasPasswordField) {
          evaluateAutofillForTab(tab, true);
        } else {
          const prev = tabAutofillState.get(tab.id);
          if (prev) {
            prev.hasPasswordField = false;
            if (tab.id === state.activeTabId) renderAutofillBar();
          }
        }
      } else if (e.channel === 'velo:login-submitted') {
        handleLoginSubmitted(tab, payload);
      } else if (e.channel === 'velo:autofill-result') {
        if (payload && payload.filled) {
          toast('Credentials auto-filled securely');
        } else {
          toast('No editable login fields detected on this view.');
        }
      }
    });
  }

  // =========================================================================
  // 3. GITHUB RELEASES UPDATE CHECKER
  // =========================================================================
  let latestUpdateInfo = null;

  function renderUpdateStatusInSettings(info) {
    const statusEl = $('setting-update-status');
    if (!statusEl || !info) return;
    if (!info.configured) {
      statusEl.textContent = 'Set your GitHub repo (e.g. username/velo-browser) to check for Windows .exe releases.';
      return;
    }
    if (!info.ok) {
      statusEl.textContent = info.error || 'Could not reach GitHub Releases.';
      return;
    }
    if (info.updateAvailable) {
      statusEl.textContent = `Update available: v${info.latestVersion} (installed v${info.currentVersion})`;
    } else {
      statusEl.textContent = `Up to date — Velo v${info.currentVersion} is the latest release.`;
    }
  }

  function showUpdateBanner(info) {
    const banner = $('update-banner');
    if (!banner || !info || !info.ok || !info.updateAvailable) return;
    latestUpdateInfo = info;
    const textEl = $('update-banner-text');
    const dlBtn = $('btn-update-download');
    if (textEl) {
      textEl.textContent = `Velo Browser v${info.latestVersion} is available for Windows (installed v${info.currentVersion})`;
    }
    if (dlBtn) {
      dlBtn.classList.toggle('hidden', !info.setupAsset);
      if (info.setupAsset) {
        dlBtn.textContent = `Download ${info.setupAsset.name}`;
      }
    }
    banner.classList.remove('hidden');
  }

  async function runUpdateCheck({ silent = false, repoSlug = '' } = {}) {
    if (!velo.appCheckUpdates) return null;
    const btn = $('btn-check-updates');
    if (btn && !silent) {
      btn.disabled = true;
      btn.textContent = 'Checking...';
    }
    try {
      const res = await velo.appCheckUpdates({ repoSlug });
      renderUpdateStatusInSettings(res);
      if (res && res.ok && res.updateAvailable) {
        showUpdateBanner(res);
        if (!silent) toast(`Update available: Velo v${res.latestVersion}`);
      } else if (!silent) {
        toast((res && res.error) || `You are running the latest Velo Browser (v${(res && res.currentVersion) || '1.0.0'})`);
      }
      return res;
    } catch (err) {
      if (!silent) toast(`Update check failed: ${err.message}`);
      return null;
    } finally {
      if (btn && !silent) {
        btn.disabled = false;
        btn.textContent = 'Check Now';
      }
    }
  }

  async function initUpdateChecker() {
    if (!velo.appGetInfo) return;
    try {
      const info = await velo.appGetInfo();
      const verEl = $('setting-app-version');
      const repoInput = $('setting-update-repo');
      if (verEl) {
        verEl.textContent = `v${info.version} • Chromium ${info.chromeVersion || ''}`.trim();
      }
      if (repoInput && info.githubReleaseRepo) {
        repoInput.value = info.githubReleaseRepo;
      }
      if (info.githubReleaseRepo) {
        setTimeout(() => {
          runUpdateCheck({ silent: true, repoSlug: info.githubReleaseRepo }).catch(() => {});
        }, 2500);
      }
    } catch {}
  }

  // =========================================================================
  // 4. WIRE ALL EVENTS
  // =========================================================================
  function wireEvents() {
    // Shield Popover Toggle
    const shieldBtn = $('btn-shield');
    const shieldPop = $('shield-popover');
    if (shieldBtn && shieldPop) {
      shieldBtn.addEventListener('click', async (e) => {
        e.stopPropagation();
        $('browser-tools-popover')?.classList.add('hidden');
        $('navbar-context-menu')?.classList.add('hidden');
        const opening = shieldPop.classList.contains('hidden');
        if (opening) {
          await refreshShieldStatus();
          shieldPop.classList.remove('hidden');
        } else {
          shieldPop.classList.add('hidden');
        }
      });

      document.addEventListener('click', (e) => {
        if (!shieldPop.classList.contains('hidden') && !shieldPop.contains(e.target) && e.target !== shieldBtn && !shieldBtn.contains(e.target)) {
          shieldPop.classList.add('hidden');
        }
      });
    }

    const bindShieldToggle = (id, key, reloadActive = false) => {
      const input = $(id);
      if (!input) return;
      input.addEventListener('change', async () => {
        const next = await velo.shieldUpdateConfig({ [key]: Boolean(input.checked) }).catch(() => null);
        if (next) {
          if (key === 'enabled') {
            state.adBlockEnabled = Boolean(next.enabled);
            const settingCb = $('setting-adblock');
            if (settingCb) settingCb.checked = state.adBlockEnabled;
            persistState();
          }
          renderShieldPopover(next);
          const tab = getActiveTab();
          const wv = tab && tabWebviews.get(tab.id);
          if (tab && wv) {
            await applyCosmeticCssForTab(tab, wv);
            if (reloadActive && tab.url && tab.url !== NEWTAB_URL) {
              try { wv.reload(); } catch {}
            }
          }
        }
      });
    };

    bindShieldToggle('shield-master-toggle', 'enabled', true);
    bindShieldToggle('shield-cosmetic-toggle', 'cosmeticBlocking', false);
    bindShieldToggle('shield-tracking-toggle', 'stripTrackingParams', false);
    bindShieldToggle('shield-https-toggle', 'httpsOnly', false);
    bindShieldToggle('shield-gpc-toggle', 'gpcEnabled', false);

    const toggleSiteBtn = $('btn-shield-toggle-site');
    if (toggleSiteBtn) {
      toggleSiteBtn.addEventListener('click', async () => {
        const tab = getActiveTab();
        if (!tab || !tab.url || tab.url === NEWTAB_URL) return;
        const res = await velo.shieldToggleSite(tab.url).catch(() => null);
        if (res && res.ok) {
          toast(res.paused ? `Shield paused on ${res.host}` : `Shield resumed on ${res.host}`);
          await refreshShieldStatus();
          const wv = tabWebviews.get(tab.id);
          if (wv) {
            await applyCosmeticCssForTab(tab, wv);
            try { wv.reload(); } catch {}
          }
        }
      });
    }

    const refreshListsBtn = $('btn-shield-refresh-lists');
    if (refreshListsBtn) {
      refreshListsBtn.addEventListener('click', async () => {
        refreshListsBtn.disabled = true;
        refreshListsBtn.textContent = 'Updating...';
        try {
          const res = await velo.shieldRefreshLists();
          await refreshShieldStatus();
          if (res && res.ok) {
            toast(`EasyList updated (${Number(res.ruleCount || 0).toLocaleString()} rules active)`);
          } else {
            toast((res && res.error) || 'Could not refresh EasyList right now.');
          }
        } finally {
          refreshListsBtn.disabled = false;
          refreshListsBtn.textContent = 'Update Lists';
        }
      });
    }

    const customForm = $('shield-custom-rule-form');
    if (customForm) {
      customForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const inp = $('shield-custom-rule-input');
        const val = (inp && inp.value || '').trim();
        if (!val) return;
        const res = await velo.shieldAddRule(val).catch(() => null);
        if (res && res.ok) {
          inp.value = '';
          toast(`Added filter rule: ${val}`);
          await refreshShieldStatus();
          const tab = getActiveTab();
          const wv = tab && tabWebviews.get(tab.id);
          if (tab && wv) await applyCosmeticCssForTab(tab, wv);
        } else {
          toast((res && res.error) || 'Invalid filter rule.');
        }
      });
    }

    // Live tracker counter updates from main process
    if (velo.onTrackerBlocked) {
      velo.onTrackerBlocked((ev) => {
        if (!ev) return;
        state.totalBlockedCount = Number(ev.total || state.totalBlockedCount || 0);
        const activeWcId = getActiveWebContentsId();
        if (!ev.webContentsId || ev.webContentsId === activeWcId) {
          refreshShieldStatus();
        } else {
          const badge = $('shield-count');
          if (badge && (!latestShieldStatus || !latestShieldStatus.tabStats || !latestShieldStatus.tabStats.blocked)) {
            badge.textContent = String(state.totalBlockedCount);
          }
        }
      });
    }

    // Autofill Bar actions
    const applyBtn = $('btn-autofill-apply');
    if (applyBtn) {
      applyBtn.addEventListener('click', () => {
        const tab = getActiveTab();
        if (!tab) return;
        const info = tabAutofillState.get(tab.id);
        if (!info || info.locked || !info.matches || info.matches.length === 0) return;
        const sel = $('autofill-account-select');
        const chosenId = sel && !sel.classList.contains('hidden') ? sel.value : info.matches[0].id;
        const chosen = info.matches.find((m) => m.id === chosenId) || info.matches[0];
        applyCredentialsToTab(tab.id, chosen);
      });
    }

    const unlockFillBtn = $('btn-autofill-unlock');
    if (unlockFillBtn) {
      unlockFillBtn.addEventListener('click', () => {
        const tab = getActiveTab();
        if (!tab) return;
        pendingPostUnlockAction = { type: 'autofill', tabId: tab.id };
        openPasswordVaultModal();
      });
    }

    const dismissFillBtn = $('btn-autofill-dismiss');
    if (dismissFillBtn) {
      dismissFillBtn.addEventListener('click', () => {
        const tab = getActiveTab();
        if (!tab) return;
        const info = tabAutofillState.get(tab.id);
        if (info) info.dismissedUrl = info.hostname;
        renderAutofillBar();
      });
    }

    // Save Password Bar actions
    const saveConfirmBtn = $('btn-save-password-confirm');
    if (saveConfirmBtn) {
      saveConfirmBtn.addEventListener('click', async () => {
        const tab = getActiveTab();
        if (!tab) return;
        const pending = tabSavePromptState.get(tab.id);
        if (!pending) return;
        const status = await velo.pwStatus().catch(() => null);
        if (!status || !status.unlocked) {
          pendingPostUnlockAction = { type: 'save', tabId: tab.id };
          openPasswordVaultModal();
          return;
        }
        await completePendingSaveForTab(tab.id);
      });
    }

    const saveDismissBtn = $('btn-save-password-dismiss');
    if (saveDismissBtn) {
      saveDismissBtn.addEventListener('click', () => {
        const tab = getActiveTab();
        if (tab) tabSavePromptState.delete(tab.id);
        renderSavePasswordBar();
      });
    }

    // Update Checker actions
    const checkBtn = $('btn-check-updates');
    if (checkBtn) {
      checkBtn.addEventListener('click', () => {
        const repoInput = $('setting-update-repo');
        const repoSlug = (repoInput && repoInput.value || '').trim();
        runUpdateCheck({ silent: false, repoSlug });
      });
    }

    const dlUpdateBtn = $('btn-update-download');
    if (dlUpdateBtn) {
      dlUpdateBtn.addEventListener('click', async () => {
        if (!latestUpdateInfo || !latestUpdateInfo.setupAsset) return;
        try {
          toast(`Downloading ${latestUpdateInfo.setupAsset.name} to Downloads\\Velo...`);
          await velo.downloadUrl({
            url: latestUpdateInfo.setupAsset.downloadUrl,
            filename: latestUpdateInfo.setupAsset.name
          });
          if (typeof refreshDownloads === 'function') await refreshDownloads();
          openModal('modal-downloads');
        } catch (err) {
          toast(`Download failed: ${err.message}`);
        }
      });
    }

    const notesUpdateBtn = $('btn-update-release-notes');
    if (notesUpdateBtn) {
      notesUpdateBtn.addEventListener('click', () => {
        if (latestUpdateInfo && latestUpdateInfo.releaseUrl) {
          createTab(latestUpdateInfo.releaseUrl, { title: latestUpdateInfo.releaseName || 'Velo Release Notes' });
        }
      });
    }

    const dismissUpdateBtn = $('btn-update-dismiss');
    if (dismissUpdateBtn) {
      dismissUpdateBtn.addEventListener('click', () => {
        $('update-banner')?.classList.add('hidden');
      });
    }
  }

  return {
    initAndWire: async () => {
      wireEvents();
      await refreshShieldStatus();
      await initUpdateChecker();
    },
    attachWebviewShieldAndAutofill,
    refreshShieldStatus,
    onVaultUnlocked,
    onVaultLocked: () => {
      for (const info of tabAutofillState.values()) {
        info.locked = true;
        info.matches = [];
      }
      for (const pending of tabSavePromptState.values()) {
        pending.vaultLocked = true;
      }
      renderAutofillBar();
      renderSavePasswordBar();
    },
    onActiveTabChanged: () => {
      refreshShieldStatus();
      renderAutofillBar();
      renderSavePasswordBar();
    },
    onTabClosed: (tabId, wcId) => {
      tabAutofillState.delete(tabId);
      tabSavePromptState.delete(tabId);
      if (wcId && velo.shieldClearTab) {
        velo.shieldClearTab(wcId).catch(() => {});
      }
      renderAutofillBar();
      renderSavePasswordBar();
    }
  };
};
