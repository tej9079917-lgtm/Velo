'use strict';

window.createVeloVpnAndAutoLockController = function createVeloVpnAndAutoLockController({
  velo,
  $,
  el,
  clearChildren,
  toast,
  openModal
}) {
  let latestVpnState = null;
  let searchQuery = '';
  let autoLockCfg = { minutes: 5, lockOnBackground: true, remainingSec: 0 };

  function fmtMmSs(totalSec) {
    const s = Math.max(0, Math.floor(Number(totalSec) || 0));
    const mm = String(Math.floor(s / 60)).padStart(2, '0');
    const ss = String(s % 60).padStart(2, '0');
    return `${mm}:${ss}`;
  }

  // --- Password Vault Auto-Lock UI ---
  function renderAutoLockBar() {
    const countdown = $('pw-autolock-countdown');
    const bgCheck = $('pw-lock-on-bg');
    const chipsWrap = $('pw-autolock-chips');

    if (countdown) {
      if (autoLockCfg.minutes <= 0) {
        countdown.textContent = 'Timer Off';
      } else if (autoLockCfg.remainingSec > 0) {
        countdown.textContent = `Locks in ${fmtMmSs(autoLockCfg.remainingSec)}`;
      } else {
        countdown.textContent = `${autoLockCfg.minutes}m idle`;
      }
    }
    if (bgCheck) {
      bgCheck.checked = Boolean(autoLockCfg.lockOnBackground);
    }
    if (chipsWrap) {
      chipsWrap.querySelectorAll('[data-autolock-min]').forEach((btn) => {
        const m = Number(btn.getAttribute('data-autolock-min'));
        btn.classList.toggle('active', m === Number(autoLockCfg.minutes));
      });
    }
  }

  async function syncAutoLockSettings() {
    if (!velo.pwGetAutoLock) return;
    try {
      const cfg = await velo.pwGetAutoLock();
      if (cfg) {
        autoLockCfg = {
          minutes: Number.isFinite(cfg.minutes) ? cfg.minutes : 5,
          lockOnBackground: typeof cfg.lockOnBackground === 'boolean' ? cfg.lockOnBackground : true,
          remainingSec: Number(cfg.remainingSec) || 0
        };
        renderAutoLockBar();
      }
    } catch {}
  }

  // --- Country VPN & Rotation Buffer UI ---
  function renderVpnChromePill(vpn) {
    const btn = $('btn-vpn-proxy');
    if (!btn || !vpn) return;
    const isConnected = vpn.status === 'connected' && vpn.activeServer;
    const isBusy = vpn.status === 'probing' || vpn.status === 'rotating';
    btn.classList.toggle('hidden', !isConnected && !isBusy);
    btn.classList.toggle('vpn-pill-connected', Boolean(isConnected));
    btn.classList.toggle('vpn-pill-busy', Boolean(isBusy));
    if (isConnected) {
      if (vpn.rotationRemainingSec > 0) {
        btn.textContent = `VPN • ${vpn.activeServer.countryCode} ${fmtMmSs(vpn.rotationRemainingSec)}`;
      } else {
        btn.textContent = `VPN • ${vpn.activeServer.countryCode}`;
      }
      btn.title = `Connected to ${vpn.activeServer.countryName} (${vpn.activeServer.protocol.toUpperCase()})`;
    } else if (isBusy) {
      btn.textContent = 'VPN • ...';
      btn.title = vpn.statusDetail || 'Connecting VPN...';
    } else {
      btn.textContent = 'VPN';
      btn.title = 'In-Browser Country VPN & Random Location Rotator';
    }
  }

  function renderVpnModal(vpn) {
    if (!vpn) return;
    const isConnected = vpn.status === 'connected' && vpn.activeServer;
    const isBusy = vpn.status === 'probing' || vpn.status === 'rotating' || vpn.status === 'fetching';

    const heroCard = $('vpn-hero-card');
    const dot = $('vpn-status-dot');
    const titleEl = $('vpn-status-title');
    const detailEl = $('vpn-status-detail');
    const protoPill = $('vpn-proto-pill');
    const exitIpBar = $('vpn-exit-ip-bar');
    const exitIpText = $('vpn-exit-ip-text');
    const errBox = $('vpn-error-box');
    const powerBtn = $('btn-vpn-power');
    const hopBtn = $('btn-vpn-hop-now');
    const refreshBtn = $('btn-vpn-refresh');

    if (heroCard) heroCard.classList.toggle('vpn-connected', Boolean(isConnected));
    if (dot) {
      dot.classList.toggle('connected', Boolean(isConnected));
      dot.classList.toggle('busy', Boolean(isBusy));
    }
    if (titleEl) {
      if (isConnected) {
        titleEl.textContent = `${vpn.activeServer.countryName} (${vpn.activeServer.countryCode})`;
      } else if (vpn.status === 'rotating') {
        titleEl.textContent = 'Rotating Country...';
      } else if (vpn.status === 'probing') {
        titleEl.textContent = 'Probing Relay...';
      } else if (vpn.status === 'fetching') {
        titleEl.textContent = 'Loading Live Directory...';
      } else {
        titleEl.textContent = 'Direct Connection';
      }
    }
    if (detailEl) detailEl.textContent = vpn.statusDetail || 'Direct connection (VPN Off)';

    if (protoPill) {
      if (vpn.activeServer) {
        protoPill.classList.remove('hidden');
        const ms = vpn.activeServer.latencyMs ? ` • ${vpn.activeServer.latencyMs}ms` : '';
        protoPill.textContent = `${String(vpn.activeServer.protocol || 'http').toUpperCase()}${ms}`;
      } else {
        protoPill.classList.add('hidden');
      }
    }

    if (exitIpBar && exitIpText) {
      if (isConnected) {
        exitIpBar.classList.remove('hidden');
        if (vpn.verifiedPublicIp) {
          exitIpText.textContent = `Verified Exit IP: ${vpn.verifiedPublicIp} • ${vpn.verifiedCountry || vpn.activeServer.countryName}`;
        } else {
          exitIpText.textContent = `Relay ${vpn.activeServer.host}:${vpn.activeServer.port} • Verifying live exit IP...`;
        }
      } else {
        exitIpBar.classList.add('hidden');
      }
    }

    if (errBox) {
      if (vpn.errorMessage) {
        errBox.textContent = vpn.errorMessage;
        errBox.classList.remove('hidden');
      } else {
        errBox.textContent = '';
        errBox.classList.add('hidden');
      }
    }

    if (powerBtn) {
      powerBtn.disabled = isBusy;
      powerBtn.textContent = isConnected ? 'Disconnect VPN' : 'Quick Connect';
      powerBtn.classList.toggle('danger-btn', Boolean(isConnected));
    }
    if (hopBtn) {
      const hasAny = (vpn.directoryServers && vpn.directoryServers.length > 0) ||
        (vpn.customServers && vpn.customServers.length > 0);
      hopBtn.disabled = isBusy || !hasAny;
    }
    if (refreshBtn) {
      refreshBtn.disabled = Boolean(vpn.isRefreshingDirectory);
      refreshBtn.textContent = vpn.isRefreshingDirectory ? 'Refreshing...' : 'Refresh Live Servers';
    }

    // Rotation buffer chips & countdown
    const bufferChips = $('vpn-buffer-chips');
    if (bufferChips) {
      bufferChips.querySelectorAll('[data-vpn-buffer]').forEach((btn) => {
        const m = Number(btn.getAttribute('data-vpn-buffer'));
        btn.classList.toggle('active', m === Number(vpn.rotationBufferMinutes));
      });
    }
    const bufCountdown = $('vpn-buffer-countdown');
    const progTrack = $('vpn-buffer-progress-track');
    const progFill = $('vpn-buffer-progress-fill');
    if (isConnected && vpn.rotationBufferMinutes > 0 && vpn.rotationRemainingSec > 0) {
      if (bufCountdown) {
        bufCountdown.classList.remove('hidden');
        bufCountdown.textContent = `Next hop ${fmtMmSs(vpn.rotationRemainingSec)}`;
      }
      if (progTrack && progFill) {
        progTrack.classList.remove('hidden');
        const pct = Math.max(0, Math.min(100, (vpn.rotationRemainingSec / (vpn.rotationBufferMinutes * 60)) * 100));
        progFill.style.width = `${pct.toFixed(1)}%`;
      }
    } else {
      if (bufCountdown) bufCountdown.classList.add('hidden');
      if (progTrack) progTrack.classList.add('hidden');
    }

    renderCustomServersList(vpn, isBusy);
    renderCountryDirectoryList(vpn, isBusy);
  }

  function renderCustomServersList(vpn, isBusy) {
    const listEl = $('vpn-custom-list');
    if (!listEl) return;
    clearChildren(listEl);
    const q = searchQuery.trim().toLowerCase();
    const items = (vpn.customServers || []).filter((s) => {
      if (!q) return true;
      return (
        String(s.countryName || '').toLowerCase().includes(q) ||
        String(s.countryCode || '').toLowerCase().includes(q) ||
        String(s.label || '').toLowerCase().includes(q) ||
        String(s.host || '').toLowerCase().includes(q)
      );
    });
    if (items.length === 0) {
      listEl.appendChild(
        el('div', { className: 'modal-sub', style: 'margin:4px 0 0;' }, [
          vpn.customServers && vpn.customServers.length > 0
            ? 'No custom servers match your search.'
            : 'No custom country servers saved yet.'
        ])
      );
      return;
    }

    for (const srv of items) {
      const isActive = vpn.activeServer && vpn.activeServer.id === srv.id;
      const connectBtn = el(
        'button',
        {
          type: 'button',
          className: isActive ? 'small-btn' : 'primary-btn',
          disabled: isBusy
        },
        [isActive ? 'Disconnect' : 'Connect']
      );
      connectBtn.addEventListener('click', () => {
        if (isActive) velo.vpnDisconnect().catch(() => {});
        else velo.vpnConnectServer(srv.id).catch(() => {});
      });

      const delBtn = el('button', { type: 'button', className: 'small-btn danger-btn' }, ['Delete']);
      delBtn.addEventListener('click', () => {
        velo.vpnDeleteCustom(srv.id).catch(() => {});
      });

      const row = el('div', { className: `vpn-country-row${isActive ? ' active' : ''}` }, [
        el('div', { className: 'vpn-country-main' }, [
          el('span', { className: 'vpn-code-badge' }, [srv.countryCode]),
          el('div', { className: 'vpn-country-meta' }, [
            el('div', { className: 'vpn-country-name' }, [srv.label || srv.countryName]),
            el('div', { className: 'vpn-country-sub' }, [
              `${String(srv.protocol || 'http').toUpperCase()} • ${srv.host}:${srv.port}${srv.hasAuth ? ' • AUTH' : ''}`
            ])
          ])
        ]),
        el('div', { className: 'inline-row' }, [connectBtn, delBtn])
      ]);
      listEl.appendChild(row);
    }
  }

  function renderCountryDirectoryList(vpn, isBusy) {
    const listEl = $('vpn-country-list');
    const headingEl = $('vpn-dir-heading');
    if (!listEl) return;
    clearChildren(listEl);

    const q = searchQuery.trim().toLowerCase();
    const filtered = (vpn.directoryServers || []).filter((s) => {
      if (!q) return true;
      return (
        String(s.countryName || '').toLowerCase().includes(q) ||
        String(s.countryCode || '').toLowerCase().includes(q) ||
        String(s.city || '').toLowerCase().includes(q) ||
        String(s.host || '').toLowerCase().includes(q)
      );
    });

    const groupsMap = new Map();
    for (const srv of filtered) {
      if (!groupsMap.has(srv.countryCode)) {
        groupsMap.set(srv.countryCode, {
          countryCode: srv.countryCode,
          countryName: srv.countryName,
          servers: []
        });
      }
      groupsMap.get(srv.countryCode).servers.push(srv);
    }
    const groups = Array.from(groupsMap.values()).sort((a, b) =>
      a.countryName.localeCompare(b.countryName)
    );

    if (headingEl) {
      headingEl.textContent = `Live Country Servers (${groups.length} countries • ${filtered.length} relays)`;
    }

    if (groups.length === 0) {
      listEl.appendChild(
        el('div', { className: 'modal-sub', style: 'padding:12px 0;' }, [
          vpn.isRefreshingDirectory
            ? 'Fetching live country proxy servers...'
            : q
            ? `No countries match "${searchQuery}".`
            : 'Click "Refresh Live Servers" to fetch active global country relays.'
        ])
      );
      return;
    }

    for (const group of groups) {
      const isActive = vpn.activeServer && vpn.activeServer.countryCode === group.countryCode;
      const latencies = group.servers.map((s) => s.latencyMs).filter((n) => Number.isFinite(n));
      const fastest = latencies.length > 0 ? Math.min(...latencies) : null;
      const protos = Array.from(new Set(group.servers.map((s) => String(s.protocol).toUpperCase()))).join('/');

      const actionBtn = el(
        'button',
        {
          type: 'button',
          className: isActive ? 'small-btn' : 'primary-btn',
          disabled: isBusy
        },
        [isActive ? 'Connected' : 'Connect']
      );
      actionBtn.addEventListener('click', () => {
        if (isActive) velo.vpnDisconnect().catch(() => {});
        else velo.vpnConnectCountry(group.countryCode).catch(() => {});
      });

      const row = el('div', { className: `vpn-country-row${isActive ? ' active' : ''}` }, [
        el('div', { className: 'vpn-country-main' }, [
          el('span', { className: 'vpn-code-badge' }, [group.countryCode]),
          el('div', { className: 'vpn-country-meta' }, [
            el('div', { className: 'vpn-country-name' }, [group.countryName]),
            el('div', { className: 'vpn-country-sub' }, [
              `${group.servers.length} relay(s) • ${protos}${fastest ? ` • ~${fastest}ms` : ''}`
            ])
          ])
        ]),
        actionBtn
      ]);
      listEl.appendChild(row);
    }
  }

  function applyVpnState(vpn) {
    if (!vpn) return;
    latestVpnState = vpn;
    renderVpnChromePill(vpn);
    const modal = $('modal-vpn');
    if (modal && !modal.classList.contains('hidden')) {
      renderVpnModal(vpn);
    }
  }

  async function openVpnModal() {
    openModal('modal-vpn');
    const pop = $('browser-tools-popover');
    if (pop) pop.classList.add('hidden');
    if (!latestVpnState && velo.vpnGetState) {
      latestVpnState = await velo.vpnGetState().catch(() => null);
    }
    if (latestVpnState) renderVpnModal(latestVpnState);
    if (
      latestVpnState &&
      (!latestVpnState.directoryServers || latestVpnState.directoryServers.length === 0) &&
      !latestVpnState.isRefreshingDirectory
    ) {
      velo.vpnRefreshServers().catch(() => {});
    }
  }

  function wireEvents() {
    // Password Vault Auto-Lock controls
    const chipsWrap = $('pw-autolock-chips');
    if (chipsWrap) {
      chipsWrap.addEventListener('click', async (ev) => {
        const btn = ev.target.closest('[data-autolock-min]');
        if (!btn) return;
        const mins = Number(btn.getAttribute('data-autolock-min'));
        const updated = await velo.pwSetAutoLock({ minutes: mins }).catch(() => null);
        if (updated) {
          autoLockCfg = updated;
          renderAutoLockBar();
          toast(mins === 0 ? 'Password Vault auto-lock timer disabled.' : `Password Vault will auto-lock after ${mins} min idle.`);
        }
      });
    }

    const bgCheck = $('pw-lock-on-bg');
    if (bgCheck) {
      bgCheck.addEventListener('change', async () => {
        const updated = await velo.pwSetAutoLock({ lockOnBackground: bgCheck.checked }).catch(() => null);
        if (updated) {
          autoLockCfg = updated;
          renderAutoLockBar();
        }
      });
    }

    // Touch activity when user interacts inside unlocked Password Vault
    const unlockedView = $('pw-unlocked-view');
    if (unlockedView) {
      let lastTouch = 0;
      const notifyActivity = () => {
        const now = Date.now();
        if (now - lastTouch < 5000) return;
        lastTouch = now;
        if (velo.pwTouchActivity) velo.pwTouchActivity().catch(() => {});
      };
      unlockedView.addEventListener('click', notifyActivity);
      unlockedView.addEventListener('keydown', notifyActivity);
    }

    if (velo.onPwAutoLockTick) {
      velo.onPwAutoLockTick((tick) => {
        if (!tick) return;
        autoLockCfg = {
          minutes: Number.isFinite(tick.minutes) ? tick.minutes : autoLockCfg.minutes,
          lockOnBackground: typeof tick.lockOnBackground === 'boolean' ? tick.lockOnBackground : autoLockCfg.lockOnBackground,
          remainingSec: Number(tick.remainingSec) || 0
        };
        renderAutoLockBar();
      });
    }

    // VPN buttons & modal actions
    const vpnBtn = $('btn-vpn-proxy');
    if (vpnBtn) vpnBtn.addEventListener('click', () => openVpnModal());
    const toolVpnBtn = $('btn-tool-vpn');
    if (toolVpnBtn) toolVpnBtn.addEventListener('click', () => openVpnModal());

    const refreshBtn = $('btn-vpn-refresh');
    if (refreshBtn) {
      refreshBtn.addEventListener('click', () => {
        velo.vpnRefreshServers().catch(() => {});
      });
    }

    const powerBtn = $('btn-vpn-power');
    if (powerBtn) {
      powerBtn.addEventListener('click', async () => {
        if (latestVpnState && latestVpnState.status === 'connected') {
          await velo.vpnDisconnect().catch(() => {});
          toast('VPN disconnected — direct connection restored.');
        } else {
          await velo.vpnHopNow().catch(() => {});
        }
      });
    }

    const hopBtn = $('btn-vpn-hop-now');
    if (hopBtn) {
      hopBtn.addEventListener('click', () => {
        velo.vpnHopNow().catch(() => {});
      });
    }

    const bufChips = $('vpn-buffer-chips');
    if (bufChips) {
      bufChips.addEventListener('click', async (ev) => {
        const btn = ev.target.closest('[data-vpn-buffer]');
        if (!btn) return;
        const mins = Number(btn.getAttribute('data-vpn-buffer'));
        const next = await velo.vpnSetBuffer(mins).catch(() => null);
        if (next) applyVpnState(next);
        toast(
          mins === 0
            ? 'VPN location rotation buffer turned off.'
            : `VPN will hop to a random different country every ${mins} min.`
        );
      });
    }

    const toggleCustomBtn = $('btn-vpn-toggle-custom');
    const customForm = $('vpn-custom-form');
    if (toggleCustomBtn && customForm) {
      toggleCustomBtn.addEventListener('click', () => {
        const hidden = customForm.classList.toggle('hidden');
        toggleCustomBtn.textContent = hidden ? '+ Add Custom Server' : 'Cancel';
      });
    }

    if (customForm) {
      customForm.addEventListener('submit', async (ev) => {
        ev.preventDefault();
        const errBox = $('vpn-custom-error');
        if (errBox) {
          errBox.textContent = '';
          errBox.classList.add('hidden');
        }
        const res = await velo.vpnAddCustom({
          countryCode: $('vpn-custom-country').value,
          label: $('vpn-custom-label').value,
          protocol: $('vpn-custom-protocol').value,
          host: $('vpn-custom-host').value,
          port: Number($('vpn-custom-port').value),
          username: $('vpn-custom-user').value,
          password: $('vpn-custom-pass').value
        }).catch((err) => ({ ok: false, error: err.message }));

        if (!res || !res.ok) {
          if (errBox) {
            errBox.textContent = (res && res.error) || 'Could not save custom server.';
            errBox.classList.remove('hidden');
          }
          return;
        }
        $('vpn-custom-label').value = '';
        $('vpn-custom-host').value = '';
        $('vpn-custom-port').value = '8080';
        $('vpn-custom-user').value = '';
        $('vpn-custom-pass').value = '';
        customForm.classList.add('hidden');
        if (toggleCustomBtn) toggleCustomBtn.textContent = '+ Add Custom Server';
        if (res.state) applyVpnState(res.state);
        toast('Saved custom country VPN relay.');
      });
    }

    const searchInput = $('vpn-search-input');
    if (searchInput) {
      searchInput.addEventListener('input', () => {
        searchQuery = searchInput.value || '';
        if (latestVpnState) renderVpnModal(latestVpnState);
      });
    }

    if (velo.onVpnStateUpdated) {
      velo.onVpnStateUpdated((next) => applyVpnState(next));
    }
  }

  async function initAndWire() {
    wireEvents();
    await syncAutoLockSettings();
    if (velo.vpnGetState) {
      const initial = await velo.vpnGetState().catch(() => null);
      if (initial) applyVpnState(initial);
    }
  }

  return {
    initAndWire,
    syncAutoLockSettings,
    openVpnModal
  };
};
