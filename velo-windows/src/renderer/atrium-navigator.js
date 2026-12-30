'use strict';

(() => {
  const GROUP_COLORS = {
    gold: { hex: '#c9a465', label: 'Antique Gold' },
    prussian: { hex: '#3b82f6', label: 'Prussian Blue' },
    emerald: { hex: '#10b981', label: 'Archival Emerald' },
    crimson: { hex: '#e11d48', label: 'Wax Seal Crimson' },
    amethyst: { hex: '#8b5cf6', label: 'Royal Amethyst' },
    slate: { hex: '#64748b', label: 'Iron Slate' }
  };

  const THEME_LABELS = {
    aethel: { short: 'Aethel', status: 'Theme: Aethel Atrium (Palatino / Georgia)' },
    dark: { short: 'Dark', status: 'Theme: Midnight Dark (Segoe UI)' },
    light: { short: 'Light', status: 'Theme: Daylight Light (Segoe UI)' }
  };

  const POSTURE_MODES = ['off', 'parchment', 'sepia', 'dark-ink'];
  const POSTURE_LABELS = {
    off: 'Natural',
    parchment: 'Parchment',
    sepia: 'Sepia',
    'dark-ink': 'Dark Ink'
  };

  const GAZETTE_QUOTES = [
    { text: 'A book is a small vessel; reading is navigating the world.', author: 'Archival Almanac' },
    { text: 'Order is the quiet companion of discovery.', author: 'Royal Cartographic Society' },
    { text: 'To organize one’s notes is to chart the coastlines of thought.', author: 'The Aethel Compendium' },
    { text: 'Patience and a clear margin turn fragments into knowledge.', author: 'Scriptorium Notebook' },
    { text: 'Every good instrument disappears into the work it enables.', author: 'Chronometer Guild' }
  ];

  const AMBIENCE_PRESETS = {
    library: { rain: 35, hearth: 45, brown: 25, clock: 22 },
    rainy: { rain: 82, hearth: 20, brown: 30, clock: 0 },
    focus: { rain: 20, hearth: 0, brown: 68, clock: 18 }
  };

  const SESSION_BOOT_TS = Date.now();

  /**
   * Pure Web Audio API offline procedural ambient soundscape engine.
   * Synthesizes Library Rain, Hearth Crackle, Warm Brown Noise, and Chronometer Tick
   * with zero external audio files or network dependencies.
   */
  function createAmbienceEngine() {
    let ctx = null;
    let masterGain = null;
    let rainGain = null;
    let hearthGain = null;
    let brownGain = null;
    let clockGain = null;
    let tickTimer = null;
    let playing = false;

    const levels = {
      master: 0.45,
      rain: 0.55,
      hearth: 0.30,
      brown: 0.20,
      clock: 0.0
    };

    function createNoiseBuffer(audioCtx, mode) {
      const sampleRate = audioCtx.sampleRate;
      const length = sampleRate * 4;
      const buffer = audioCtx.createBuffer(1, length, sampleRate);
      const data = buffer.getChannelData(0);
      let lastOut = 0;
      let b0 = 0;
      let b1 = 0;
      let b2 = 0;

      for (let i = 0; i < length; i++) {
        const white = Math.random() * 2 - 1;
        if (mode === 'brown') {
          lastOut = (lastOut + 0.02 * white) / 1.02;
          data[i] = Math.max(-1, Math.min(1, lastOut * 3.2));
        } else if (mode === 'pink') {
          b0 = 0.99765 * b0 + white * 0.099046;
          b1 = 0.96300 * b1 + white * 0.2965164;
          b2 = 0.57000 * b2 + white * 1.0526913;
          data[i] = Math.max(-1, Math.min(1, (b0 + b1 + b2 + white * 0.1848) * 0.08));
        } else if (mode === 'crackle') {
          lastOut = (lastOut + 0.015 * white) / 1.015;
          const pop = Math.random() > 0.9986 ? (Math.random() * 2 - 1) * 0.85 : 0;
          data[i] = Math.max(-1, Math.min(1, lastOut * 2.1 + pop));
        } else {
          data[i] = white * 0.35;
        }
      }
      return buffer;
    }

    function ensureAudioGraph() {
      if (ctx) return;
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      ctx = new AudioCtx();

      masterGain = ctx.createGain();
      masterGain.gain.value = levels.master * 0.45;
      masterGain.connect(ctx.destination);

      // 1. Library Rain (filtered pink noise)
      const rainSrc = ctx.createBufferSource();
      rainSrc.buffer = createNoiseBuffer(ctx, 'pink');
      rainSrc.loop = true;
      const rainFilter = ctx.createBiquadFilter();
      rainFilter.type = 'bandpass';
      rainFilter.frequency.value = 1150;
      rainFilter.Q.value = 0.55;
      rainGain = ctx.createGain();
      rainGain.gain.value = levels.rain * 0.55;
      rainSrc.connect(rainFilter).connect(rainGain).connect(masterGain);
      rainSrc.start();

      // 2. Hearth Crackle (warm lowpassed rumble + soft crackles)
      const hearthSrc = ctx.createBufferSource();
      hearthSrc.buffer = createNoiseBuffer(ctx, 'crackle');
      hearthSrc.loop = true;
      const hearthFilter = ctx.createBiquadFilter();
      hearthFilter.type = 'lowpass';
      hearthFilter.frequency.value = 640;
      hearthGain = ctx.createGain();
      hearthGain.gain.value = levels.hearth * 0.65;
      hearthSrc.connect(hearthFilter).connect(hearthGain).connect(masterGain);
      hearthSrc.start();

      // 3. Warm Brown Noise
      const brownSrc = ctx.createBufferSource();
      brownSrc.buffer = createNoiseBuffer(ctx, 'brown');
      brownSrc.loop = true;
      const brownFilter = ctx.createBiquadFilter();
      brownFilter.type = 'lowpass';
      brownFilter.frequency.value = 340;
      brownGain = ctx.createGain();
      brownGain.gain.value = levels.brown * 0.6;
      brownSrc.connect(brownFilter).connect(brownGain).connect(masterGain);
      brownSrc.start();

      // 4. Chronometer Tick gain bus
      clockGain = ctx.createGain();
      clockGain.gain.value = levels.clock * 0.45;
      clockGain.connect(masterGain);
    }

    function playChronometerTick(isTock) {
      if (!ctx || !playing || levels.clock <= 0.01) return;
      try {
        const now = ctx.currentTime;
        const osc = ctx.createOscillator();
        const env = ctx.createGain();
        osc.type = 'triangle';
        osc.frequency.setValueAtTime(isTock ? 1420 : 1780, now);
        osc.frequency.exponentialRampToValueAtTime(320, now + 0.022);
        env.gain.setValueAtTime(0.0001, now);
        env.gain.linearRampToValueAtTime(0.32, now + 0.002);
        env.gain.exponentialRampToValueAtTime(0.0001, now + 0.032);
        osc.connect(env).connect(clockGain);
        osc.start(now);
        osc.stop(now + 0.036);
      } catch {}
    }

    function applyLevels() {
      if (!ctx) return;
      const now = ctx.currentTime;
      if (masterGain) masterGain.gain.setTargetAtTime(levels.master * 0.45, now, 0.05);
      if (rainGain) rainGain.gain.setTargetAtTime(levels.rain * 0.55, now, 0.05);
      if (hearthGain) hearthGain.gain.setTargetAtTime(levels.hearth * 0.65, now, 0.05);
      if (brownGain) brownGain.gain.setTargetAtTime(levels.brown * 0.6, now, 0.05);
      if (clockGain) clockGain.gain.setTargetAtTime(levels.clock * 0.45, now, 0.05);
    }

    let tockToggle = false;

    async function start() {
      ensureAudioGraph();
      if (!ctx) return false;
      if (ctx.state === 'suspended') {
        await ctx.resume();
      }
      playing = true;
      applyLevels();
      if (!tickTimer) {
        tickTimer = setInterval(() => {
          tockToggle = !tockToggle;
          playChronometerTick(tockToggle);
        }, 1000);
      }
      return true;
    }

    async function stop() {
      playing = false;
      if (tickTimer) {
        clearInterval(tickTimer);
        tickTimer = null;
      }
      if (ctx && ctx.state === 'running') {
        await ctx.suspend();
      }
    }

    function setLevel(key, pct) {
      levels[key] = Math.max(0, Math.min(1, Number(pct) / 100));
      applyLevels();
    }

    return {
      start,
      stop,
      setLevel,
      isPlaying: () => playing
    };
  }

  function createVeloAtriumNavigator(ctx) {
    const {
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
      createTab,
      selectTab,
      closeTab,
      navigateActiveTab,
      syncNavChrome,
      applyTheme,
      persistState,
      scheduleSessionPersist,
      getBrowserTools
    } = ctx;

    const ambience = createAmbienceEngine();
    const chronicleExpanded = { session: true, today: false, week: false };
    let groupModalContext = { mode: 'create', groupId: null, targetTabId: null, color: 'gold' };
    let quoteIndex = Math.floor(Date.now() / 86400000) % GAZETTE_QUOTES.length;
    let telemetryTimer = null;
    let clockTimer = null;

    function getGroupById(groupId) {
      if (!groupId) return null;
      return (state.tabGroups || []).find((g) => g.id === groupId) || null;
    }

    function getGroupColorHex(colorKey) {
      return (GROUP_COLORS[colorKey] && GROUP_COLORS[colorKey].hex) || GROUP_COLORS.gold.hex;
    }

    function formatShortTime(ts) {
      try {
        return new Date(ts || Date.now()).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
      } catch {
        return '';
      }
    }

    function formatAtriumHeaderClock() {
      const now = new Date();
      try {
        const dayStr = now.toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long' }).toUpperCase();
        const timeStr = now.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }).toUpperCase();
        return `${dayStr} • ${timeStr} • VELO WINDOWS`;
      } catch {
        return 'VELO WINDOWS BROWSER';
      }
    }

    function updateClocks() {
      const now = new Date();
      const shortTime = formatShortTime(now.getTime());
      if ($('sidebar-clock-time')) $('sidebar-clock-time').textContent = shortTime;
      if ($('status-clock')) $('status-clock').textContent = shortTime;
      if ($('atrium-clock-sub')) {
        $('atrium-clock-sub').textContent = state.theme === 'aethel'
          ? formatAtriumHeaderClock()
          : 'Private Windows Browser • 3-Layer Encrypted Vault • Universal Media Downloader';
      }
    }

    // --- Theme Switcher (Aethel / Dark / Light) ---
    function setTheme(nextTheme) {
      const valid = nextTheme === 'dark' || nextTheme === 'light' ? nextTheme : 'aethel';
      state.theme = valid;
      applyTheme();
      syncThemeUi();
      persistState();
    }

    function syncThemeUi() {
      const meta = THEME_LABELS[state.theme] || THEME_LABELS.aethel;
      if ($('btn-theme-toggle')) $('btn-theme-toggle').textContent = meta.short;
      if ($('setting-theme-select')) $('setting-theme-select').value = state.theme;
      if ($('status-typography')) $('status-typography').textContent = meta.status;
      if ($('sidebar-crest-title')) {
        $('sidebar-crest-title').textContent = state.theme === 'aethel' ? 'AETHEL • NAVIGATOR' : 'VELO • NAVIGATOR';
      }
      if ($('start-title')) {
        $('start-title').textContent = state.theme === 'aethel' ? 'THE AETHEL ATRIUM' : 'Velo Browser';
      }
      document.querySelectorAll('.theme-choice-card[data-theme-choice]').forEach((card) => {
        card.classList.toggle('active', card.getAttribute('data-theme-choice') === state.theme);
      });
      updateClocks();
    }

    // --- Collapsible Top Tab Bar & Toggleable Left Sidebar ---
    function syncChromeVisibility() {
      const sidebar = $('atrium-sidebar');
      const tabBar = $('tab-bar');
      const expandTabBarBtn = $('btn-expand-tabbar');
      const open = state.sidebarOpen !== false;
      const collapsedTabBar = Boolean(state.tabBarCollapsed);

      if (sidebar) sidebar.classList.toggle('collapsed', !open);
      if (tabBar) tabBar.classList.toggle('tab-bar-collapsed', collapsedTabBar);
      if (expandTabBarBtn) expandTabBarBtn.classList.toggle('hidden', !collapsedTabBar);
      if ($('btn-toggle-sidebar')) $('btn-toggle-sidebar').setAttribute('aria-pressed', open ? 'true' : 'false');
      if ($('btn-folios-toggle')) $('btn-folios-toggle').classList.toggle('active', open);
      if ($('status-btn-sidebar')) $('status-btn-sidebar').classList.toggle('active', open);
      if ($('status-btn-tabbar')) $('status-btn-tabbar').classList.toggle('active', !collapsedTabBar);
    }

    function toggleSidebar(forceValue) {
      state.sidebarOpen = typeof forceValue === 'boolean' ? forceValue : !state.sidebarOpen;
      syncChromeVisibility();
      persistState();
    }

    function toggleTabBarCollapsed(forceValue) {
      state.tabBarCollapsed = typeof forceValue === 'boolean' ? forceValue : !state.tabBarCollapsed;
      syncChromeVisibility();
      persistState();
    }

    // --- Collapsible Tab Groups Engine ---
    function createTabGroup({ name, color = 'gold', tabId = null }) {
      const cleanName = String(name || '').trim().slice(0, 36) || `Folio ${(state.tabGroups.length || 0) + 1}`;
      const safeColor = GROUP_COLORS[color] ? color : 'gold';
      const group = {
        id: `grp-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        name: cleanName,
        color: safeColor,
        collapsed: false
      };
      state.tabGroups = state.tabGroups || [];
      state.tabGroups.push(group);

      const targetTab = tabId ? state.tabs.find((t) => t.id === tabId) : getActiveTab();
      if (targetTab && !targetTab.isPinned) {
        targetTab.groupId = group.id;
      } else {
        createTab(NEWTAB_URL, { groupId: group.id });
      }
      renderAllViews();
      scheduleSessionPersist();
      toast(`Created group "${group.name}"`);
      return group;
    }

    function updateTabGroup(groupId, { name, color }) {
      const group = getGroupById(groupId);
      if (!group) return;
      if (name && String(name).trim()) group.name = String(name).trim().slice(0, 36);
      if (color && GROUP_COLORS[color]) group.color = color;
      renderAllViews();
      scheduleSessionPersist();
      toast(`Updated group "${group.name}"`);
    }

    function toggleGroupCollapsed(groupId) {
      const group = getGroupById(groupId);
      if (!group) return;
      group.collapsed = !group.collapsed;
      renderAllViews();
      scheduleSessionPersist();
    }

    function assignTabToGroup(tabId, groupId) {
      const tab = state.tabs.find((t) => t.id === tabId);
      if (!tab) return;
      if (tab.isPinned && groupId) {
        toast('Unpin this tab first before adding it to a group.');
        return;
      }
      tab.groupId = groupId || null;
      if (groupId) {
        const g = getGroupById(groupId);
        if (g) g.collapsed = false;
      }
      pruneEmptyGroups();
      renderAllViews();
      scheduleSessionPersist();
    }

    function ungroupTabs(groupId) {
      const group = getGroupById(groupId);
      if (!group) return;
      for (const tab of state.tabs) {
        if (tab.groupId === groupId) tab.groupId = null;
      }
      state.tabGroups = state.tabGroups.filter((g) => g.id !== groupId);
      renderAllViews();
      scheduleSessionPersist();
      toast(`Ungrouped "${group.name}"`);
    }

    function closeGroupTabs(groupId) {
      const group = getGroupById(groupId);
      if (!group) return;
      const memberIds = state.tabs.filter((t) => t.groupId === groupId && !t.isPinned).map((t) => t.id);
      state.tabGroups = state.tabGroups.filter((g) => g.id !== groupId);
      for (const tid of memberIds) {
        closeTab(tid);
      }
      renderAllViews();
      scheduleSessionPersist();
      toast(`Closed group "${group.name}"`);
    }

    function pruneEmptyGroups() {
      const activeGroupIds = new Set(state.tabs.map((t) => t.groupId).filter(Boolean));
      state.tabGroups = (state.tabGroups || []).filter((g) => activeGroupIds.has(g.id));
    }

    // --- The Conservatory (Tab Stash) ---
    function stashGroupToConservatory(groupId) {
      const group = getGroupById(groupId);
      if (!group) return;
      const members = state.tabs.filter((t) => t.groupId === groupId && !t.isPinned);
      const validMembers = members.filter((t) => t.url && t.url !== NEWTAB_URL);
      if (!validMembers.length) {
        toast('Only non-empty web pages can be stashed to The Conservatory.');
        return;
      }

      state.stashedGroups = state.stashedGroups || [];
      state.stashedGroups.unshift({
        id: `stash-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        name: group.name,
        color: group.color || 'gold',
        stashedAt: Date.now(),
        tabs: validMembers.map((t) => ({ title: t.title || t.url, url: t.url }))
      });
      state.stashedGroups = state.stashedGroups.slice(0, 40);

      // Close tabs to reclaim Chromium webview RAM
      state.tabGroups = state.tabGroups.filter((g) => g.id !== groupId);
      for (const tab of members) {
        closeTab(tab.id);
      }
      persistState();
      renderAllViews();
      toast(`Stashed "${group.name}" (${validMembers.length} tab${validMembers.length === 1 ? '' : 's'}) to Conservatory`);
    }

    function stashAllOpenUnpinnedTabs() {
      const openWebTabs = state.tabs.filter((t) => !t.isPinned && !t.isPrivate && t.url && t.url !== NEWTAB_URL);
      if (!openWebTabs.length) {
        toast('No open web pages to stash.');
        return;
      }
      const label = `Session ${new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })}`;
      state.stashedGroups = state.stashedGroups || [];
      state.stashedGroups.unshift({
        id: `stash-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        name: label,
        color: 'prussian',
        stashedAt: Date.now(),
        tabs: openWebTabs.map((t) => ({ title: t.title || t.url, url: t.url }))
      });
      state.stashedGroups = state.stashedGroups.slice(0, 40);
      for (const t of openWebTabs) {
        closeTab(t.id);
      }
      pruneEmptyGroups();
      persistState();
      renderAllViews();
      toast(`Stashed ${openWebTabs.length} open tab(s) to Conservatory`);
    }

    function restoreStashedGroup(stashId, keepCopy = false) {
      const idx = (state.stashedGroups || []).findIndex((s) => s.id === stashId);
      if (idx < 0) return;
      const entry = state.stashedGroups[idx];
      if (!entry.tabs || !entry.tabs.length) return;

      const group = {
        id: `grp-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        name: entry.name || 'Restored Folio',
        color: GROUP_COLORS[entry.color] ? entry.color : 'gold',
        collapsed: false
      };
      state.tabGroups = state.tabGroups || [];
      state.tabGroups.push(group);

      let firstCreated = null;
      for (const item of entry.tabs) {
        const created = createTab(item.url, { title: item.title || item.url, groupId: group.id, background: true });
        if (!firstCreated) firstCreated = created;
      }
      if (firstCreated) selectTab(firstCreated.id);

      if (!keepCopy) {
        state.stashedGroups.splice(idx, 1);
      }
      persistState();
      renderAllViews();
      closeModal('modal-conservatory');
      toast(`Restored "${group.name}" (${entry.tabs.length} tabs)`);
    }

    function deleteStashedGroup(stashId) {
      state.stashedGroups = (state.stashedGroups || []).filter((s) => s.id !== stashId);
      persistState();
      renderConservatoryModal();
      renderSidebarBadges();
    }

    function renderConservatoryModal() {
      const list = $('conservatory-list');
      if (!list) return;
      clearChildren(list);
      const stashed = state.stashedGroups || [];
      if (!stashed.length) {
        list.appendChild(el('div', {
          className: 'empty-state',
          text: 'The Conservatory is empty. Right-click any tab group and choose "Stash to Conservatory" to archive tabs and free memory.'
        }));
        return;
      }

      for (const entry of stashed) {
        const colorHex = getGroupColorHex(entry.color);
        const dateText = new Date(entry.stashedAt || Date.now()).toLocaleString([], {
          month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit'
        });

        const previewRows = (entry.tabs || []).slice(0, 5).map((item) =>
          el('button', {
            type: 'button',
            className: 'chronicle-item-btn',
            style: 'color: var(--text-muted); padding: 2px 4px;',
            text: `• ${item.title || item.url}`,
            onClick: () => {
              createTab(item.url, { title: item.title || item.url });
              closeModal('modal-conservatory');
            }
          })
        );

        list.appendChild(el('div', { className: 'list-card', style: 'align-items:flex-start;' }, [
          el('div', { className: 'list-card-info' }, [
            el('div', { className: 'inline-row', style: 'gap:7px;' }, [
              el('span', { className: 'tab-group-dot', style: `background:${colorHex};` }),
              el('div', { className: 'list-card-title', text: `${entry.name} (${(entry.tabs || []).length} tabs)` })
            ]),
            el('div', { className: 'list-card-sub', text: `Stashed ${dateText}` }),
            el('div', { style: 'margin-top:6px; display:flex; flex-direction:column; gap:2px;' }, previewRows)
          ]),
          el('div', { className: 'list-card-actions' }, [
            el('button', {
              type: 'button',
              className: 'primary-btn',
              text: 'Restore Group',
              onClick: () => restoreStashedGroup(entry.id, false)
            }),
            el('button', {
              type: 'button',
              className: 'small-btn',
              text: 'Copy & Open',
              onClick: () => restoreStashedGroup(entry.id, true)
            }),
            el('button', {
              type: 'button',
              className: 'small-btn danger-btn',
              text: 'Delete',
              onClick: () => deleteStashedGroup(entry.id)
            })
          ])
        ]));
      }
    }

    // --- Tab Group Create / Rename Modal ---
    function openGroupModal({ mode = 'create', groupId = null, targetTabId = null }) {
      const existing = groupId ? getGroupById(groupId) : null;
      groupModalContext = {
        mode,
        groupId: existing ? existing.id : null,
        targetTabId,
        color: existing ? existing.color : 'gold'
      };
      if ($('tab-group-modal-title')) {
        $('tab-group-modal-title').textContent = mode === 'edit' ? 'Rename & Recolor Group' : 'Create Tab Group';
      }
      if ($('tab-group-name-input')) {
        $('tab-group-name-input').value = existing ? existing.name : '';
      }
      if ($('btn-tab-group-submit')) {
        $('btn-tab-group-submit').textContent = mode === 'edit' ? 'Update Group' : 'Create Group';
      }
      document.querySelectorAll('#tab-group-color-picker .group-color-btn').forEach((btn) => {
        btn.classList.toggle('active', btn.getAttribute('data-group-color') === groupModalContext.color);
      });
      openModal('modal-tab-group');
      setTimeout(() => $('tab-group-name-input')?.focus(), 40);
    }

    // --- Tab & Group Context Menu ---
    function hideContextMenu() {
      $('tab-group-context-menu')?.classList.add('hidden');
    }

    function positionContextMenu(menu, x, y) {
      menu.classList.remove('hidden');
      const rect = menu.getBoundingClientRect();
      const left = Math.min(Math.max(8, x), Math.max(8, window.innerWidth - rect.width - 10));
      const top = Math.min(Math.max(8, y), Math.max(8, window.innerHeight - rect.height - 10));
      menu.style.left = `${left}px`;
      menu.style.top = `${top}px`;
    }

    function showTabContextMenu(tab, clientX, clientY) {
      const menu = $('tab-group-context-menu');
      if (!menu) return;
      clearChildren(menu);

      const addItem = (label, onClick, isDanger = false) => {
        menu.appendChild(el('button', {
          type: 'button',
          className: `context-menu-item${isDanger ? ' danger' : ''}`,
          role: 'menuitem',
          text: label,
          onClick: () => {
            hideContextMenu();
            onClick();
          }
        }));
      };
      const addDivider = () => menu.appendChild(el('div', { className: 'context-menu-divider' }));

      if (!tab.isPinned) {
        addItem('+ Add Tab to New Group...', () => openGroupModal({ mode: 'create', targetTabId: tab.id }));
        for (const group of (state.tabGroups || [])) {
          if (group.id !== tab.groupId) {
            addItem(`Move to "${group.name}"`, () => assignTabToGroup(tab.id, group.id));
          }
        }
        if (tab.groupId) {
          addItem('Remove from Group', () => assignTabToGroup(tab.id, null));
        }
        addDivider();
      }

      if (tab.url && tab.url !== NEWTAB_URL) {
        addItem('Save Page to Reading Stack', () => addToReadingStack(tab.title || tab.url, tab.url));
      }
      addItem('Duplicate Tab', () => createTab(tab.url || NEWTAB_URL, { title: tab.title, isPrivate: tab.isPrivate, groupId: tab.groupId }));
      addItem(tab.isPinned ? 'Unpin Tab' : 'Pin Tab', () => {
        tab.isPinned = !tab.isPinned;
        if (tab.isPinned) tab.groupId = null;
        renderAllViews();
        scheduleSessionPersist();
      });
      if (!tab.isPinned) {
        addDivider();
        addItem('Close Tab', () => closeTab(tab.id), true);
      }

      positionContextMenu(menu, clientX, clientY);
    }

    function showGroupContextMenu(group, clientX, clientY) {
      const menu = $('tab-group-context-menu');
      if (!menu) return;
      clearChildren(menu);

      const addItem = (label, onClick, isDanger = false) => {
        menu.appendChild(el('button', {
          type: 'button',
          className: `context-menu-item${isDanger ? ' danger' : ''}`,
          role: 'menuitem',
          text: label,
          onClick: () => {
            hideContextMenu();
            onClick();
          }
        }));
      };
      const addDivider = () => menu.appendChild(el('div', { className: 'context-menu-divider' }));

      addItem(group.collapsed ? 'Expand Group' : 'Collapse Group', () => toggleGroupCollapsed(group.id));
      addItem('+ New Tab in Group', () => {
        group.collapsed = false;
        createTab(NEWTAB_URL, { groupId: group.id });
      });
      addItem('Rename & Recolor Group...', () => openGroupModal({ mode: 'edit', groupId: group.id }));
      addDivider();
      addItem('Stash Group to Conservatory (Free RAM)', () => stashGroupToConservatory(group.id));
      addItem('Ungroup Tabs', () => ungroupTabs(group.id));
      addDivider();
      addItem('Close All Tabs in Group', () => closeGroupTabs(group.id), true);

      positionContextMenu(menu, clientX, clientY);
    }

    // --- Render Top Horizontal Tab Strip (with Collapsible Tab Groups) ---
    function buildTopTabElement(tab, groupColorHex) {
      const tools = getBrowserTools();
      const children = [];
      if (tab.isPinned) {
        children.push(el('span', { className: 'tab-badge', title: 'Pinned Tab', text: 'PIN' }));
      }
      children.push(el('span', {
        className: 'tab-title',
        text: `${tab.isPrivate ? '[Private] ' : ''}${tab.title || 'New Tab'}`
      }));
      if (tab.autoRefreshSec > 0) {
        children.push(el('span', {
          className: 'tab-badge refresh-badge',
          title: 'Auto-Refresh active',
          text: `${tab.autoRefreshRemaining || tab.autoRefreshSec}s`
        }));
      }
      if (tab.isMuted) {
        children.push(el('button', {
          className: 'tab-badge mute-badge',
          title: 'Click to unmute tab',
          text: 'MUTE',
          onClick: (e) => {
            e.stopPropagation();
            tab.isMuted = false;
            if (tools) tools.applyMuteToTab(tab);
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
        className: `tab-item${tab.id === state.activeTabId ? ' active' : ''}${tab.isPrivate ? ' private-tab' : ''}${tab.isPinned ? ' pinned-tab' : ''}${groupColorHex ? ' grouped-tab' : ''}`,
        role: 'tab',
        'aria-selected': tab.id === state.activeTabId ? 'true' : 'false',
        style: groupColorHex ? `--grp-color:${groupColorHex};` : undefined,
        onClick: () => selectTab(tab.id)
      }, children);

      item.addEventListener('contextmenu', (e) => {
        e.preventDefault();
        e.stopPropagation();
        showTabContextMenu(tab, e.clientX, e.clientY);
      });

      return item;
    }

    function renderGroupedTopTabs() {
      const strip = $('tabs-strip');
      if (!strip) return;
      clearChildren(strip);

      // 1. Pinned tabs always first
      const pinned = state.tabs.filter((t) => t.isPinned);
      for (const tab of pinned) {
        strip.appendChild(buildTopTabElement(tab, null));
      }

      // 2. Render each tab group cluster (collapsible pill + member tabs when expanded)
      const renderedTabIds = new Set(pinned.map((t) => t.id));
      for (const group of (state.tabGroups || [])) {
        const members = state.tabs.filter((t) => !t.isPinned && t.groupId === group.id);
        if (!members.length) continue;

        const colorHex = getGroupColorHex(group.color);
        const cluster = el('div', {
          className: 'tab-group-cluster',
          style: `--grp-color:${colorHex};`
        });

        const pill = el('button', {
          type: 'button',
          className: 'tab-group-pill',
          title: `${group.name} (${members.length} tabs) — Click to ${group.collapsed ? 'expand' : 'collapse'}, right-click for options`,
          onClick: () => toggleGroupCollapsed(group.id)
        }, [
          el('span', { className: 'tab-group-dot' }),
          el('span', { text: group.name }),
          el('span', { className: 'tab-group-count', text: String(members.length) }),
          el('span', { className: 'tab-group-caret', text: group.collapsed ? '▸' : '▾' })
        ]);

        pill.addEventListener('contextmenu', (e) => {
          e.preventDefault();
          e.stopPropagation();
          showGroupContextMenu(group, e.clientX, e.clientY);
        });

        cluster.appendChild(pill);

        if (!group.collapsed) {
          for (const tab of members) {
            cluster.appendChild(buildTopTabElement(tab, colorHex));
          }
        }
        for (const tab of members) renderedTabIds.add(tab.id);
        strip.appendChild(cluster);
      }

      // 3. Ungrouped tabs
      for (const tab of state.tabs) {
        if (renderedTabIds.has(tab.id)) continue;
        strip.appendChild(buildTopTabElement(tab, null));
      }

      syncActiveFolioStatus();
    }

    // --- Render Left Navigator Sidebar (Folios + Chronicle + Badges) ---
    function renderSidebarFolios() {
      const container = $('sidebar-folios-list');
      if (!container) return;
      clearChildren(container);

      const groups = state.tabGroups || [];
      const renderedTabIds = new Set();

      for (const group of groups) {
        const members = state.tabs.filter((t) => !t.isPinned && t.groupId === group.id);
        if (!members.length) continue;
        const colorHex = getGroupColorHex(group.color);

        const groupBox = el('div', { className: 'sidebar-folio-group' });
        const header = el('div', {
          className: 'sidebar-folio-header',
          onClick: () => toggleGroupCollapsed(group.id)
        }, [
          el('span', { className: 'tab-group-dot', style: `background:${colorHex};` }),
          el('span', { className: 'sidebar-folio-title', text: group.name }),
          el('span', { className: 'sidebar-pill-badge', text: String(members.length) }),
          el('span', { className: 'sidebar-folio-actions' }, [
            el('button', {
              type: 'button',
              className: 'sidebar-icon-tiny',
              title: 'Add tab to group',
              text: '+',
              onClick: (e) => {
                e.stopPropagation();
                group.collapsed = false;
                createTab(NEWTAB_URL, { groupId: group.id });
              }
            }),
            el('button', {
              type: 'button',
              className: 'sidebar-icon-tiny',
              title: 'Stash group to Conservatory',
              text: '⤓',
              onClick: (e) => {
                e.stopPropagation();
                stashGroupToConservatory(group.id);
              }
            })
          ])
        ]);

        header.addEventListener('contextmenu', (e) => {
          e.preventDefault();
          showGroupContextMenu(group, e.clientX, e.clientY);
        });

        groupBox.appendChild(header);

        if (!group.collapsed) {
          const tabsCol = el('div', { className: 'sidebar-folio-tabs' });
          for (const tab of members) {
            renderedTabIds.add(tab.id);
            const row = el('div', {
              className: `sidebar-tab-row${tab.id === state.activeTabId ? ' active' : ''}`,
              onClick: () => selectTab(tab.id)
            }, [
              el('span', { className: 'sidebar-tab-row-title', text: tab.title || 'New Tab' }),
              el('button', {
                type: 'button',
                className: 'sidebar-icon-tiny',
                title: 'Close tab',
                text: '×',
                onClick: (e) => {
                  e.stopPropagation();
                  closeTab(tab.id);
                }
              })
            ]);
            row.addEventListener('contextmenu', (e) => {
              e.preventDefault();
              showTabContextMenu(tab, e.clientX, e.clientY);
            });
            tabsCol.appendChild(row);
          }
          groupBox.appendChild(tabsCol);
        } else {
          for (const tab of members) renderedTabIds.add(tab.id);
        }

        container.appendChild(groupBox);
      }

      // Ungrouped / Pinned open tabs
      const ungrouped = state.tabs.filter((t) => !renderedTabIds.has(t.id));
      if (ungrouped.length) {
        const ungroupedBox = el('div', { className: 'sidebar-folio-group' });
        ungroupedBox.appendChild(el('div', { className: 'sidebar-folio-header', style: 'cursor:default;' }, [
          el('span', { className: 'tab-group-dot', style: 'background:var(--sidebar-muted);' }),
          el('span', { className: 'sidebar-folio-title', text: 'Open Tabs' }),
          el('span', { className: 'sidebar-pill-badge', text: String(ungrouped.length) }),
          el('button', {
            type: 'button',
            className: 'sidebar-icon-tiny',
            title: 'New tab',
            text: '+',
            onClick: () => createTab(NEWTAB_URL)
          })
        ]));
        const tabsCol = el('div', { className: 'sidebar-folio-tabs' });
        for (const tab of ungrouped) {
          const row = el('div', {
            className: `sidebar-tab-row${tab.id === state.activeTabId ? ' active' : ''}`,
            onClick: () => selectTab(tab.id)
          }, [
            el('span', {
              className: 'sidebar-tab-row-title',
              text: `${tab.isPinned ? '[Pin] ' : ''}${tab.isPrivate ? '[Priv] ' : ''}${tab.title || 'New Tab'}`
            }),
            !tab.isPinned
              ? el('button', {
                  type: 'button',
                  className: 'sidebar-icon-tiny',
                  title: 'Close tab',
                  text: '×',
                  onClick: (e) => {
                    e.stopPropagation();
                    closeTab(tab.id);
                  }
                })
              : null
          ]);
          row.addEventListener('contextmenu', (e) => {
            e.preventDefault();
            showTabContextMenu(tab, e.clientX, e.clientY);
          });
          tabsCol.appendChild(row);
        }
        ungroupedBox.appendChild(tabsCol);
        container.appendChild(ungroupedBox);
      }
    }

    function renderChronicle() {
      const container = $('sidebar-chronicle-list');
      if (!container) return;
      clearChildren(container);

      const now = Date.now();
      const startOfToday = new Date();
      startOfToday.setHours(0, 0, 0, 0);
      const todayMs = startOfToday.getTime();
      const weekMs = now - 7 * 24 * 60 * 60 * 1000;

      const history = state.history || [];
      const sessionItems = history.filter((h) => (h.visitedAt || 0) >= SESSION_BOOT_TS).slice(0, 8);
      const todayItems = history.filter((h) => (h.visitedAt || 0) >= todayMs).slice(0, 10);
      const weekItems = history.filter((h) => (h.visitedAt || 0) >= weekMs && (h.visitedAt || 0) < todayMs).slice(0, 10);

      const todayLabel = new Date().toLocaleDateString([], { day: 'numeric', month: 'short' });
      const buckets = [
        { key: 'session', label: 'Current Session', items: sessionItems },
        { key: 'today', label: `Today (${todayLabel})`, items: todayItems },
        { key: 'week', label: "This Week's Ephemera", items: weekItems }
      ];

      for (const bucket of buckets) {
        const wrap = el('div', { className: 'chronicle-bucket' });
        const expanded = Boolean(chronicleExpanded[bucket.key]);
        wrap.appendChild(el('button', {
          type: 'button',
          className: 'chronicle-bucket-btn',
          onClick: () => {
            chronicleExpanded[bucket.key] = !chronicleExpanded[bucket.key];
            renderChronicle();
          }
        }, [
          el('span', {}, [
            el('span', { className: 'chronicle-dot' }),
            bucket.label
          ]),
          el('span', { className: 'sidebar-pill-badge', text: String(bucket.items.length) })
        ]));

        if (expanded) {
          const list = el('div', { className: 'chronicle-items' });
          if (!bucket.items.length) {
            list.appendChild(el('div', {
              className: 'sidebar-section-sub',
              style: 'padding: 3px 6px;',
              text: 'No entries yet'
            }));
          } else {
            for (const entry of bucket.items) {
              list.appendChild(el('button', {
                type: 'button',
                className: 'chronicle-item-btn',
                title: entry.url,
                text: entry.title || entry.url,
                onClick: () => navigateActiveTab(entry.url)
              }));
            }
          }
          wrap.appendChild(list);
        }
        container.appendChild(wrap);
      }
    }

    function renderSidebarBadges() {
      if ($('sidebar-bookmarks-count')) $('sidebar-bookmarks-count').textContent = String((state.bookmarks || []).length);
      const activeReading = (state.readingStack || []).filter((r) => !r.done).length;
      if ($('sidebar-reading-count')) $('sidebar-reading-count').textContent = String(activeReading);
      if ($('sidebar-notes-count')) {
        const totalNotes = (state.notes || []).length + (state.scratchpadItems || []).filter((s) => !s.done).length;
        $('sidebar-notes-count').textContent = String(totalNotes);
      }
      const stashCount = (state.stashedGroups || []).length;
      if ($('sidebar-stash-count')) $('sidebar-stash-count').textContent = String(stashCount);
      if ($('start-stash-count')) $('start-stash-count').textContent = String(stashCount);
    }

    // --- Reading Stack ---
    function estimateReadMinutes(title, url) {
      const len = String(title || '').length + String(url || '').length;
      return Math.max(3, Math.min(24, Math.round(len / 9)));
    }

    function addToReadingStack(title, rawUrl) {
      const url = String(rawUrl || '').trim();
      if (!/^https?:\/\//i.test(url)) {
        toast('Only http:// or https:// web pages can be added to The Reading Stack.');
        return;
      }
      state.readingStack = state.readingStack || [];
      if (state.readingStack.some((item) => item.url === url)) {
        toast('Page is already in your Reading Stack.');
        return;
      }
      let host = url;
      try { host = new URL(url).hostname.replace(/^www\./, ''); } catch {}
      const cleanTitle = String(title || '').trim() || host;
      state.readingStack.unshift({
        id: `rs-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        title: cleanTitle,
        url,
        host,
        readMinutes: estimateReadMinutes(cleanTitle, url),
        addedAt: Date.now(),
        done: false
      });
      state.readingStack = state.readingStack.slice(0, 60);
      persistState();
      renderReadingStack();
      renderSidebarBadges();
      toast(`Saved "${cleanTitle}" to Reading Stack`);
    }

    function toggleReadingDone(id) {
      const item = (state.readingStack || []).find((r) => r.id === id);
      if (!item) return;
      item.done = !item.done;
      persistState();
      renderReadingStack();
      renderSidebarBadges();
    }

    function removeReadingItem(id) {
      state.readingStack = (state.readingStack || []).filter((r) => r.id !== id);
      persistState();
      renderReadingStack();
      renderSidebarBadges();
    }

    function renderReadingStack() {
      const shelf = $('atrium-reading-stack');
      const modalList = $('reading-stack-modal-list');
      const items = state.readingStack || [];

      if (shelf) {
        clearChildren(shelf);
        const activeItems = items.filter((r) => !r.done).slice(0, 6);
        if (!activeItems.length) {
          shelf.appendChild(el('div', { className: 'reading-card-empty' }, [
            el('span', { text: 'Your Reading Stack is empty. Click "+ Read" in the address bar on any webpage to save it here.' }),
            el('button', {
              type: 'button',
              className: 'small-btn',
              text: '+ Add Link',
              onClick: () => {
                renderReadingStack();
                openModal('modal-reading-stack');
              }
            })
          ]));
        } else {
          for (const item of activeItems) {
            shelf.appendChild(el('div', {
              className: 'reading-card',
              role: 'button',
              tabindex: '0',
              onClick: () => navigateActiveTab(item.url)
            }, [
              el('div', { className: 'reading-card-title', text: item.title }),
              el('div', { className: 'reading-card-meta' }, [
                el('span', { text: `${item.readMinutes || 5} min read • ${item.host || ''}` }),
                el('button', {
                  type: 'button',
                  className: 'sidebar-icon-tiny',
                  style: 'color: var(--text-muted);',
                  title: 'Mark as read',
                  text: '✓',
                  onClick: (e) => {
                    e.stopPropagation();
                    toggleReadingDone(item.id);
                  }
                })
              ])
            ]));
          }
        }
      }

      if (modalList) {
        clearChildren(modalList);
        if (!items.length) {
          modalList.appendChild(el('div', { className: 'empty-state', text: 'No saved articles yet.' }));
        } else {
          for (const item of items) {
            modalList.appendChild(el('div', { className: 'list-card' }, [
              el('div', { className: 'list-card-info' }, [
                el('div', {
                  className: 'list-card-title',
                  style: item.done ? 'text-decoration:line-through; opacity:0.65;' : undefined,
                  text: item.title
                }),
                el('div', { className: 'list-card-sub', text: `${item.readMinutes || 5} min read • ${item.url}` })
              ]),
              el('div', { className: 'list-card-actions' }, [
                el('button', {
                  type: 'button',
                  className: 'primary-btn',
                  text: 'Read',
                  onClick: () => {
                    closeModal('modal-reading-stack');
                    navigateActiveTab(item.url);
                  }
                }),
                el('button', {
                  type: 'button',
                  className: 'small-btn',
                  text: item.done ? 'Unread' : 'Done',
                  onClick: () => toggleReadingDone(item.id)
                }),
                el('button', {
                  type: 'button',
                  className: 'small-btn danger-btn',
                  text: 'Remove',
                  onClick: () => removeReadingItem(item.id)
                })
              ])
            ]));
          }
        }
      }
    }

    // --- Atrium Scratchpad & Daily Gazette ---
    function renderQuote() {
      const q = GAZETTE_QUOTES[quoteIndex % GAZETTE_QUOTES.length];
      if ($('atrium-quote-text')) $('atrium-quote-text').textContent = q.text;
      if ($('atrium-quote-author')) $('atrium-quote-author').textContent = `— ${q.author}`;
    }

    function renderScratchpad() {
      const list = $('atrium-scratchpad-list');
      if (!list) return;
      clearChildren(list);
      const items = state.scratchpadItems || [];
      if (!items.length) {
        list.appendChild(el('li', {
          className: 'modal-sub',
          style: 'margin:4px 0;',
          text: 'No quick annotations yet. Add one below.'
        }));
        return;
      }
      for (const item of items) {
        const chk = el('input', { type: 'checkbox' });
        chk.checked = Boolean(item.done);
        chk.addEventListener('change', () => {
          item.done = chk.checked;
          persistState();
          renderScratchpad();
          renderSidebarBadges();
        });

        list.appendChild(el('li', { className: `scratchpad-row${item.done ? ' done' : ''}` }, [
          chk,
          el('span', { className: 'scratchpad-text', text: item.text }),
          el('button', {
            type: 'button',
            className: 'sidebar-icon-tiny',
            style: 'color: var(--text-muted);',
            title: 'Remove note',
            text: '×',
            onClick: () => {
              state.scratchpadItems = (state.scratchpadItems || []).filter((s) => s.id !== item.id);
              persistState();
              renderScratchpad();
              renderSidebarBadges();
            }
          })
        ]));
      }
    }

    // --- Reading Posture Page Tints ---
    function getReadingPostureCss(mode) {
      if (mode === 'parchment') {
        return `
          html::after {
            content: "";
            position: fixed;
            inset: 0;
            pointer-events: none;
            z-index: 2147483646;
            background: rgba(244, 232, 204, 0.24);
            mix-blend-mode: multiply;
          }
        `;
      }
      if (mode === 'sepia') {
        return `
          html { filter: sepia(0.38) contrast(0.96) brightness(0.98) !important; }
          img, video, canvas { filter: sepia(0) !important; }
        `;
      }
      if (mode === 'dark-ink') {
        return `
          html { filter: invert(0.9) hue-rotate(180deg) brightness(0.95) !important; background: #141923 !important; }
          img, video, picture, canvas, svg { filter: invert(1) hue-rotate(180deg) !important; }
        `;
      }
      return '';
    }

    async function applyReadingPostureToWebview(tab, wv) {
      if (!tab || !wv) return;
      try {
        if (tab.readingPostureCssKey) {
          await wv.removeInsertedCSS(tab.readingPostureCssKey);
          tab.readingPostureCssKey = null;
        }
        const css = getReadingPostureCss(state.readingPosture || 'off');
        if (css) {
          tab.readingPostureCssKey = await wv.insertCSS(css);
        }
      } catch {}
    }

    function applyReadingPostureToAllOpenTabs() {
      for (const tab of state.tabs) {
        const wv = tabWebviews.get(tab.id);
        if (wv && tab.url !== NEWTAB_URL) {
          applyReadingPostureToWebview(tab, wv).catch(() => {});
        }
      }
      const label = POSTURE_LABELS[state.readingPosture || 'off'] || 'Natural';
      if ($('sidebar-posture-label')) $('sidebar-posture-label').textContent = label;
      if ($('btn-sidebar-posture')) $('btn-sidebar-posture').classList.toggle('is-active', state.readingPosture !== 'off');
      if ($('status-reading-posture')) {
        $('status-reading-posture').textContent = `Reading: ${label}`;
        $('status-reading-posture').classList.toggle('active', state.readingPosture !== 'off');
      }
    }

    function cycleReadingPosture() {
      const idx = POSTURE_MODES.indexOf(state.readingPosture || 'off');
      state.readingPosture = POSTURE_MODES[(idx + 1) % POSTURE_MODES.length];
      applyReadingPostureToAllOpenTabs();
      persistState();
      toast(`Reading Posture: ${POSTURE_LABELS[state.readingPosture]}`);
    }

    // --- Acoustic Ambience Controls ---
    function syncAmbienceUi() {
      const playing = ambience.isPlaying();
      if ($('btn-ambience-toggle')) $('btn-ambience-toggle').textContent = playing ? 'Stop' : 'Play';
      if ($('ambience-status-sub')) {
        $('ambience-status-sub').textContent = playing ? 'Playing offline ambient soundscape' : 'Offline focus soundscapes';
      }
      if ($('btn-ambience-quick')) $('btn-ambience-quick').classList.toggle('playing', playing);
      if ($('sidebar-ambience-label')) $('sidebar-ambience-label').textContent = playing ? 'Playing' : 'Off';
      if ($('btn-sidebar-ambience')) $('btn-sidebar-ambience').classList.toggle('is-active', playing);
    }

    // --- Status Bar & Telemetry Polling ---
    function syncActiveFolioStatus() {
      const active = getActiveTab();
      const group = active && active.groupId ? getGroupById(active.groupId) : null;
      if ($('status-active-folio')) {
        $('status-active-folio').textContent = group ? `Folio: ${group.name}` : 'Folio: Ungrouped';
      }
      if ($('status-zoom')) {
        const z = active ? (active.zoomPercent || 100) : 100;
        $('status-zoom').textContent = `Zoom: ${z}%`;
      }
    }

    async function pollTelemetry() {
      if (document.hidden || !velo.getSystemTelemetry) return;
      try {
        const snap = await velo.getSystemTelemetry();
        if (!snap) return;
        const cpu = Math.max(0, Math.min(100, Number(snap.cpuPercent) || 0));
        if ($('cpu-dial-value')) $('cpu-dial-value').textContent = `${cpu}%`;
        const arc = $('cpu-dial-arc');
        if (arc) {
          const circumference = 87.96;
          arc.style.strokeDashoffset = String(circumference - (circumference * cpu) / 100);
          arc.style.stroke = cpu > 80 ? 'var(--danger)' : cpu > 55 ? '#d97706' : 'var(--accent)';
        }
        if ($('btn-cpu-dial')) {
          $('btn-cpu-dial').title = `System CPU: ${cpu}% • Velo RAM: ${snap.appRamMb} MB • System RAM: ${snap.systemRamPercent}%`;
        }
        if ($('status-ram')) {
          $('status-ram').textContent = `RAM: ${snap.appRamMb} MB`;
        }
        const dot = document.querySelector('#status-connection .status-online-dot');
        if (dot) dot.classList.toggle('offline', !snap.online);
        if ($('status-connection-text')) {
          if (!snap.online) {
            $('status-connection-text').textContent = 'Offline';
          } else if (typeof snap.latencyMs === 'number') {
            $('status-connection-text').textContent = `Connected • ${snap.latencyMs}ms`;
          } else {
            $('status-connection-text').textContent = 'Connected';
          }
        }
      } catch {}
    }

    function renderAllViews() {
      renderGroupedTopTabs();
      renderSidebarFolios();
      renderChronicle();
      renderReadingStack();
      renderScratchpad();
      renderSidebarBadges();
      syncActiveFolioStatus();
      if (!$('modal-conservatory')?.classList.contains('hidden')) {
        renderConservatoryModal();
      }
    }

    function attachWebviewHooks(tab, wv) {
      wv.addEventListener('dom-ready', () => {
        if (state.readingPosture && state.readingPosture !== 'off') {
          applyReadingPostureToWebview(tab, wv).catch(() => {});
        }
      });
    }

    function wireEvents() {
      // Theme Picker Popover & Settings Select
      $('btn-theme-toggle')?.addEventListener('click', (e) => {
        e.stopPropagation();
        $('ambience-popover')?.classList.add('hidden');
        $('theme-picker-popover')?.classList.toggle('hidden');
      });

      document.querySelectorAll('.theme-choice-card[data-theme-choice]').forEach((card) => {
        card.addEventListener('click', () => {
          setTheme(card.getAttribute('data-theme-choice'));
          $('theme-picker-popover')?.classList.add('hidden');
          toast(`Theme switched to ${(THEME_LABELS[state.theme] || THEME_LABELS.aethel).short}`);
        });
      });

      $('setting-theme-select')?.addEventListener('change', (e) => {
        setTheme(e.target.value);
      });

      // Sidebar & Top Tab Bar Collapsing
      $('btn-toggle-sidebar')?.addEventListener('click', () => toggleSidebar());
      $('btn-folios-toggle')?.addEventListener('click', () => toggleSidebar());
      $('btn-sidebar-close')?.addEventListener('click', () => toggleSidebar(false));
      $('status-btn-sidebar')?.addEventListener('click', () => toggleSidebar());

      $('btn-collapse-tabbar')?.addEventListener('click', () => toggleTabBarCollapsed(true));
      $('btn-expand-tabbar')?.addEventListener('click', () => toggleTabBarCollapsed(false));
      $('status-btn-tabbar')?.addEventListener('click', () => toggleTabBarCollapsed());

      // Create / Edit Tab Group
      $('btn-new-group')?.addEventListener('click', () => openGroupModal({ mode: 'create', targetTabId: state.activeTabId }));
      $('btn-sidebar-new-group')?.addEventListener('click', () => openGroupModal({ mode: 'create', targetTabId: state.activeTabId }));

      document.querySelectorAll('#tab-group-color-picker .group-color-btn').forEach((btn) => {
        btn.addEventListener('click', () => {
          groupModalContext.color = btn.getAttribute('data-group-color') || 'gold';
          document.querySelectorAll('#tab-group-color-picker .group-color-btn').forEach((b) => {
            b.classList.toggle('active', b === btn);
          });
        });
      });

      $('tab-group-form')?.addEventListener('submit', (e) => {
        e.preventDefault();
        const name = ($('tab-group-name-input')?.value || '').trim();
        if (!name) return;
        if (groupModalContext.mode === 'edit' && groupModalContext.groupId) {
          updateTabGroup(groupModalContext.groupId, { name, color: groupModalContext.color });
        } else {
          createTabGroup({ name, color: groupModalContext.color, tabId: groupModalContext.targetTabId });
        }
        closeModal('modal-tab-group');
      });

      // Reading Stack
      $('btn-save-reading-stack')?.addEventListener('click', () => {
        const active = getActiveTab();
        if (!active || active.url === NEWTAB_URL) {
          renderReadingStack();
          openModal('modal-reading-stack');
          return;
        }
        addToReadingStack(active.title || active.url, active.url);
      });

      $('btn-sidebar-reading-stack')?.addEventListener('click', () => {
        renderReadingStack();
        openModal('modal-reading-stack');
      });
      $('btn-start-open-reading')?.addEventListener('click', () => {
        renderReadingStack();
        openModal('modal-reading-stack');
      });

      $('btn-reading-add-current')?.addEventListener('click', () => {
        const active = getActiveTab();
        if (!active || active.url === NEWTAB_URL) {
          toast('Open a webpage first or paste a URL below.');
          return;
        }
        addToReadingStack(active.title || active.url, active.url);
      });

      $('reading-stack-add-form')?.addEventListener('submit', (e) => {
        e.preventDefault();
        const rawUrl = ($('reading-stack-url-input')?.value || '').trim();
        const rawTitle = ($('reading-stack-title-input')?.value || '').trim();
        if (!rawUrl) return;
        const normalized = /^https?:\/\//i.test(rawUrl) ? rawUrl : `https://${rawUrl}`;
        addToReadingStack(rawTitle, normalized);
        if ($('reading-stack-url-input')) $('reading-stack-url-input').value = '';
        if ($('reading-stack-title-input')) $('reading-stack-title-input').value = '';
      });

      // Conservatory (Tab Stash)
      const openConservatory = () => {
        renderConservatoryModal();
        openModal('modal-conservatory');
      };
      $('btn-sidebar-conservatory')?.addEventListener('click', openConservatory);
      $('btn-start-open-conservatory')?.addEventListener('click', openConservatory);
      $('btn-stash-all-open')?.addEventListener('click', stashAllOpenUnpinnedTabs);

      // Sidebar Scriptorium Quick Links
      $('btn-sidebar-bookmarks')?.addEventListener('click', () => {
        navigateActiveTab(NEWTAB_URL);
        setTimeout(() => $('bookmarks-grid')?.scrollIntoView({ behavior: 'smooth', block: 'center' }), 80);
      });
      $('btn-sidebar-notes')?.addEventListener('click', () => {
        $('btn-tool-notes')?.click();
      });
      $('btn-open-full-notes')?.addEventListener('click', () => {
        $('btn-tool-notes')?.click();
      });
      $('btn-sidebar-settings')?.addEventListener('click', () => {
        $('btn-settings')?.click();
      });

      // Reading Posture
      $('btn-sidebar-posture')?.addEventListener('click', cycleReadingPosture);
      $('status-reading-posture')?.addEventListener('click', cycleReadingPosture);

      // Acoustic Ambience Popover & Sliders
      const toggleAmbiencePopover = (e) => {
        e.stopPropagation();
        $('theme-picker-popover')?.classList.add('hidden');
        $('ambience-popover')?.classList.toggle('hidden');
      };
      $('btn-ambience-quick')?.addEventListener('click', toggleAmbiencePopover);
      $('btn-sidebar-ambience')?.addEventListener('click', toggleAmbiencePopover);

      $('btn-ambience-toggle')?.addEventListener('click', async () => {
        if (ambience.isPlaying()) {
          await ambience.stop();
        } else {
          await ambience.start();
        }
        syncAmbienceUi();
      });

      const sliderMap = [
        ['ambience-master', 'ambience-master-val', 'master'],
        ['ambience-rain', 'ambience-rain-val', 'rain'],
        ['ambience-hearth', 'ambience-hearth-val', 'hearth'],
        ['ambience-brown', 'ambience-brown-val', 'brown'],
        ['ambience-clock', 'ambience-clock-val', 'clock']
      ];
      for (const [inputId, valId, key] of sliderMap) {
        $(inputId)?.addEventListener('input', (e) => {
          const val = Number(e.target.value) || 0;
          if ($(valId)) $(valId).textContent = `${val}%`;
          ambience.setLevel(key, val);
        });
      }

      document.querySelectorAll('.ambience-preset-btn[data-preset]').forEach((btn) => {
        btn.addEventListener('click', async () => {
          const preset = AMBIENCE_PRESETS[btn.getAttribute('data-preset')];
          if (!preset) return;
          for (const [key, val] of Object.entries(preset)) {
            ambience.setLevel(key, val);
            const inp = $(`ambience-${key}`);
            const lbl = $(`ambience-${key}-val`);
            if (inp) inp.value = String(val);
            if (lbl) lbl.textContent = `${val}%`;
          }
          if (!ambience.isPlaying()) {
            await ambience.start();
          }
          syncAmbienceUi();
          toast(`Ambience preset: ${btn.textContent}`);
        });
      });

      // Gazette Quote & Scratchpad
      $('btn-next-quote')?.addEventListener('click', () => {
        quoteIndex = (quoteIndex + 1) % GAZETTE_QUOTES.length;
        renderQuote();
      });

      $('atrium-scratchpad-form')?.addEventListener('submit', (e) => {
        e.preventDefault();
        const text = ($('atrium-scratchpad-input')?.value || '').trim();
        if (!text) return;
        state.scratchpadItems = state.scratchpadItems || [];
        state.scratchpadItems.unshift({
          id: `sp-${Date.now()}-${Math.random().toString(16).slice(2, 5)}`,
          text: text.slice(0, 180),
          done: false
        });
        state.scratchpadItems = state.scratchpadItems.slice(0, 30);
        if ($('atrium-scratchpad-input')) $('atrium-scratchpad-input').value = '';
        persistState();
        renderScratchpad();
        renderSidebarBadges();
      });

      // Status Bar Zoom Reset, CPU Dial Click & Fullscreen Toggle
      $('status-zoom')?.addEventListener('click', () => {
        $('btn-tool-zoom-reset')?.click();
        syncActiveFolioStatus();
      });
      $('btn-cpu-dial')?.addEventListener('click', () => {
        pollTelemetry();
        toast($('btn-cpu-dial')?.title || 'Live system telemetry updated');
      });
      $('status-btn-fullscreen')?.addEventListener('click', () => {
        if (!document.fullscreenElement) {
          document.documentElement.requestFullscreen?.().catch(() => {});
        } else {
          document.exitFullscreen?.().catch(() => {});
        }
      });

      // Global Dismiss for Popovers & Context Menus
      document.addEventListener('click', (e) => {
        const themePop = $('theme-picker-popover');
        if (themePop && !themePop.classList.contains('hidden') && !themePop.contains(e.target) && e.target !== $('btn-theme-toggle')) {
          themePop.classList.add('hidden');
        }
        const ambPop = $('ambience-popover');
        if (ambPop && !ambPop.classList.contains('hidden') && !ambPop.contains(e.target) && e.target !== $('btn-ambience-quick') && e.target !== $('btn-sidebar-ambience')) {
          ambPop.classList.add('hidden');
        }
        const ctxMenu = $('tab-group-context-menu');
        if (ctxMenu && !ctxMenu.classList.contains('hidden') && !ctxMenu.contains(e.target)) {
          hideContextMenu();
        }
      });

      // Keyboard Shortcuts: Ctrl+B (Sidebar), Ctrl+Shift+B (Collapse Tab Bar)
      window.addEventListener('keydown', (e) => {
        if (e.ctrlKey && !e.shiftKey && e.key.toLowerCase() === 'b') {
          e.preventDefault();
          toggleSidebar();
        } else if (e.ctrlKey && e.shiftKey && e.key.toLowerCase() === 'b') {
          e.preventDefault();
          toggleTabBarCollapsed();
        } else if (e.key === 'Escape') {
          hideContextMenu();
          $('theme-picker-popover')?.classList.add('hidden');
          $('ambience-popover')?.classList.add('hidden');
        }
      });

      // Start clock & telemetry timers
      renderQuote();
      syncThemeUi();
      syncChromeVisibility();
      syncAmbienceUi();
      applyReadingPostureToAllOpenTabs();
      renderAllViews();
      updateClocks();
      pollTelemetry();

      clockTimer = setInterval(updateClocks, 15000);
      telemetryTimer = setInterval(pollTelemetry, 2500);
    }

    return {
      wireEvents,
      renderGroupedTopTabs,
      renderAllViews,
      renderChronicle,
      renderSidebarBadges,
      syncThemeUi,
      syncChromeVisibility,
      syncActiveFolioStatus,
      attachWebviewHooks,
      pruneEmptyGroups
    };
  }

  window.createVeloAtriumNavigator = createVeloAtriumNavigator;
})();
