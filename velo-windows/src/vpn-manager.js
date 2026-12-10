'use strict';

const crypto = require('crypto');
const https = require('https');
const net = require('net');

const GEONODE_API_URL =
  'https://proxylist.geonode.com/api/proxy-list?limit=150&page=1&sort_by=lastChecked&sort_type=desc&protocols=http%2Chttps%2Csocks5';
const PROXYSCRAPE_API_URL =
  'https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&proxy_format=protocolipport&format=json&timeout=5000';
const IP_VERIFY_URL = 'https://ipwho.is/';
const ALLOWED_PROTOCOLS = new Set(['http', 'https', 'socks5']);

let regionDisplayNames = null;
try {
  regionDisplayNames = new Intl.DisplayNames(['en'], { type: 'region' });
} catch {
  regionDisplayNames = null;
}

function countryNameForCode(code) {
  const clean = String(code || '').trim().toUpperCase();
  if (clean.length !== 2) return clean || 'Global';
  try {
    return (regionDisplayNames && regionDisplayNames.of(clean)) || clean;
  } catch {
    return clean;
  }
}

function validateServerEndpoint(protocol, host, port) {
  const proto = String(protocol || '').trim().toLowerCase();
  if (!ALLOWED_PROTOCOLS.has(proto)) {
    return 'Protocol must be HTTP, HTTPS, or SOCKS5.';
  }
  const trimmed = String(host || '').trim();
  if (!trimmed) return 'Proxy host is required.';
  if (trimmed.length > 253) return 'Proxy host is too long.';

  const numPort = Number(port);
  if (!Number.isInteger(numPort) || numPort < 1 || numPort > 65535) {
    return 'Port must be an integer between 1 and 65535.';
  }
  if (/[\s@/?#\\'"]/.test(trimmed) || /[\x00-\x1f]/.test(trimmed)) {
    return 'Proxy host contains invalid characters.';
  }
  if (trimmed.includes('://')) {
    return 'Enter only the hostname or IP address (without scheme).';
  }

  const lower = trimmed.toLowerCase().replace(/^\[|\]$/g, '');
  if (
    lower === 'localhost' ||
    lower.endsWith('.localhost') ||
    lower.endsWith('.local') ||
    lower.endsWith('.internal')
  ) {
    return 'Local and internal hosts are blocked for security.';
  }

  if (
    lower === '::' ||
    lower === '::1' ||
    lower.startsWith('fe80:') ||
    lower.startsWith('fc') ||
    lower.startsWith('fd')
  ) {
    return 'Loopback and private IPv6 hosts are blocked.';
  }

  const ipv4Parts = lower.split('.');
  if (ipv4Parts.length === 4 && ipv4Parts.every((p) => /^\d+$/.test(p))) {
    const octets = ipv4Parts.map((p) => Number(p));
    if (octets.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) {
      return 'Invalid IPv4 address.';
    }
    const [a, b] = octets;
    const isBlocked =
      a === 0 ||
      a === 10 ||
      a === 127 ||
      (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) ||
      (a === 100 && b >= 64 && b <= 127) ||
      a >= 224;
    if (isBlocked) {
      return 'Loopback, private LAN, and link-local IPs are blocked.';
    }
  }
  return null;
}

function pickRandomDifferentCountry(servers, currentCountryCode) {
  const distinct = Array.from(
    new Set(
      (servers || [])
        .map((s) => String(s.countryCode || '').trim().toUpperCase())
        .filter((c) => c.length === 2)
    )
  );
  if (distinct.length === 0) return null;
  const cur = String(currentCountryCode || '').trim().toUpperCase();
  const candidates =
    distinct.length > 1 && cur
      ? distinct.filter((c) => c !== cur)
      : distinct;
  const idx = crypto.randomInt(0, candidates.length);
  return candidates[idx];
}

function fetchJson(url, userAgent, timeoutMs = 12000) {
  return new Promise((resolve, reject) => {
    const req = https.get(
      url,
      {
        headers: {
          'User-Agent':
            userAgent ||
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
          Accept: 'application/json'
        },
        timeout: timeoutMs
      },
      (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          res.resume();
          return reject(new Error(`HTTP ${res.statusCode}`));
        }
        const chunks = [];
        let total = 0;
        res.on('data', (chunk) => {
          total += chunk.length;
          if (total <= 5 * 1024 * 1024) chunks.push(chunk);
        });
        res.on('end', () => {
          try {
            resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
          } catch (err) {
            reject(err);
          }
        });
      }
    );
    req.on('timeout', () => {
      req.destroy(new Error('Request timed out'));
    });
    req.on('error', reject);
  });
}

function probeTcpLatencyMs(host, port, timeoutMs = 2500) {
  return new Promise((resolve) => {
    if (validateServerEndpoint('http', host, port) !== null) {
      return resolve(null);
    }
    const start = Date.now();
    let settled = false;
    const finish = (val) => {
      if (settled) return;
      settled = true;
      try {
        socket.destroy();
      } catch {}
      resolve(val);
    };
    const socket = net.createConnection({ host: String(host).trim(), port: Number(port) });
    socket.setTimeout(timeoutMs);
    socket.once('connect', () => finish(Math.max(1, Date.now() - start)));
    socket.once('timeout', () => finish(null));
    socket.once('error', () => finish(null));
  });
}

function curateDirectoryServers(raw) {
  const unique = new Map();
  for (const srv of raw) {
    const key = `${srv.protocol}:${srv.host}:${srv.port}`;
    if (!unique.has(key)) unique.set(key, srv);
  }
  const byCountry = new Map();
  for (const srv of unique.values()) {
    if (!byCountry.has(srv.countryCode)) byCountry.set(srv.countryCode, []);
    byCountry.get(srv.countryCode).push(srv);
  }
  const protoRank = { https: 0, http: 1, socks5: 2 };
  const curated = [];
  for (const list of byCountry.values()) {
    list.sort((a, b) => {
      const pr = (protoRank[a.protocol] ?? 3) - (protoRank[b.protocol] ?? 3);
      if (pr !== 0) return pr;
      return (a.latencyMs || 9999) - (b.latencyMs || 9999);
    });
    curated.push(...list.slice(0, 4));
  }
  curated.sort((a, b) => {
    const cmp = a.countryName.localeCompare(b.countryName);
    if (cmp !== 0) return cmp;
    return (a.latencyMs || 9999) - (b.latencyMs || 9999);
  });
  return curated;
}

function sanitizeServerForIpc(srv) {
  if (!srv) return null;
  return {
    id: srv.id,
    countryCode: srv.countryCode,
    countryName: srv.countryName,
    city: srv.city || '',
    label: srv.label || srv.countryName,
    protocol: srv.protocol,
    host: srv.host,
    port: srv.port,
    latencyMs: srv.latencyMs || null,
    isCustom: Boolean(srv.isCustom),
    hasAuth: Boolean(srv.username)
  };
}

function createVpnManager({
  getSessions,
  getMainSession,
  loadPersistedConfig,
  savePersistedConfig,
  onStateChanged,
  userAgent
}) {
  const initial = loadPersistedConfig ? loadPersistedConfig() : {};
  const persistedCustom = Array.isArray(initial.vpnCustomServers)
    ? initial.vpnCustomServers.filter(
        (s) => s && validateServerEndpoint(s.protocol, s.host, s.port) === null
      )
    : [];
  const persistedBuffer = Number.isInteger(initial.vpnRotationBufferMinutes)
    ? Math.max(0, Math.min(60, initial.vpnRotationBufferMinutes))
    : 0;

  const state = {
    status: 'disconnected', // disconnected | fetching | probing | connected | rotating | error
    activeServer: null,
    verifiedPublicIp: null,
    verifiedCountry: null,
    rotationBufferMinutes: persistedBuffer,
    rotationRemainingSec: 0,
    directoryServers: [],
    customServers: persistedCustom,
    isRefreshingDirectory: false,
    lastUpdatedMillis: 0,
    statusDetail: 'Direct connection (VPN Off)',
    errorMessage: null
  };

  let rotationTimer = null;
  let connectSeq = 0;

  function emitState() {
    if (typeof onStateChanged === 'function') {
      onStateChanged(getPublicState());
    }
  }

  function getPublicState() {
    return {
      status: state.status,
      activeServer: sanitizeServerForIpc(state.activeServer),
      verifiedPublicIp: state.verifiedPublicIp,
      verifiedCountry: state.verifiedCountry,
      rotationBufferMinutes: state.rotationBufferMinutes,
      rotationRemainingSec: state.rotationRemainingSec,
      directoryServers: state.directoryServers.map(sanitizeServerForIpc),
      customServers: state.customServers.map(sanitizeServerForIpc),
      isRefreshingDirectory: state.isRefreshingDirectory,
      lastUpdatedMillis: state.lastUpdatedMillis,
      statusDetail: state.statusDetail,
      errorMessage: state.errorMessage
    };
  }

  function persistConfig() {
    if (typeof savePersistedConfig === 'function') {
      savePersistedConfig({
        vpnRotationBufferMinutes: state.rotationBufferMinutes,
        vpnCustomServers: state.customServers
      });
    }
  }

  async function applyProxyToSession(ses, server) {
    if (!ses || typeof ses.setProxy !== 'function') return;
    if (!server) {
      await ses.setProxy({ mode: 'direct' });
      return;
    }
    const proxyRules = `${server.protocol}://${server.host}:${server.port}`;
    await ses.setProxy({
      proxyRules,
      proxyBypassRules: 'localhost,127.0.0.1,<local>'
    });
  }

  async function applyProxyToAllSessions(server) {
    const sessions = (typeof getSessions === 'function' ? getSessions() : []) || [];
    await Promise.all(
      sessions.map((ses) => applyProxyToSession(ses, server).catch(() => {}))
    );
  }

  async function verifyPublicIpAndCountry(expectedServerId) {
    try {
      const mainSes = typeof getMainSession === 'function' ? getMainSession() : null;
      let data = null;
      if (mainSes && typeof mainSes.fetch === 'function') {
        const controller = new AbortController();
        const t = setTimeout(() => controller.abort(), 8000);
        try {
          const resp = await mainSes.fetch(IP_VERIFY_URL, {
            headers: { Accept: 'application/json', 'User-Agent': userAgent || 'Mozilla/5.0' },
            signal: controller.signal
          });
          if (resp && resp.ok) {
            data = await resp.json();
          }
        } finally {
          clearTimeout(t);
        }
      }
      if (!data || data.success === false || !data.ip) return;
      if (!state.activeServer || state.activeServer.id !== expectedServerId) return;
      const country = String(data.country || '').trim();
      const code = String(data.country_code || '').trim().toUpperCase();
      state.verifiedPublicIp = String(data.ip).trim();
      state.verifiedCountry = country && code ? `${country} (${code})` : (country || countryNameForCode(code));
      emitState();
    } catch {
      // Verification is best-effort; relay may block third-party geo APIs
    }
  }

  function stopRotationTimer() {
    if (rotationTimer) {
      clearInterval(rotationTimer);
      rotationTimer = null;
    }
  }

  function restartRotationTimer() {
    stopRotationTimer();
    if (state.status !== 'connected' || state.rotationBufferMinutes <= 0) {
      state.rotationRemainingSec = 0;
      emitState();
      return;
    }
    state.rotationRemainingSec = state.rotationBufferMinutes * 60;
    emitState();
    rotationTimer = setInterval(() => {
      if (state.status !== 'connected' || state.rotationBufferMinutes <= 0) {
        stopRotationTimer();
        state.rotationRemainingSec = 0;
        emitState();
        return;
      }
      state.rotationRemainingSec = Math.max(0, state.rotationRemainingSec - 1);
      emitState();
      if (state.rotationRemainingSec <= 0) {
        stopRotationTimer();
        hopToRandomDifferentCountry().catch(() => {});
      }
    }, 1000);
  }

  async function refreshDirectory() {
    if (state.isRefreshingDirectory) return getPublicState();
    state.isRefreshingDirectory = true;
    state.errorMessage = null;
    if (state.status === 'disconnected' || state.status === 'error') {
      state.status = 'fetching';
      state.statusDetail = 'Fetching live global country servers...';
    }
    emitState();

    let fetched = [];
    try {
      const geo = await fetchJson(GEONODE_API_URL, userAgent);
      const list = Array.isArray(geo && geo.data) ? geo.data : [];
      for (const item of list) {
        const ip = String(item.ip || '').trim();
        const port = Number(item.port);
        const countryCode = String(item.country || '').trim().toUpperCase();
        const city = String(item.city || '').trim();
        const latency = Number(item.latency) > 0 ? Math.round(Number(item.latency)) : null;
        const protos = Array.isArray(item.protocols)
          ? item.protocols.map((p) => String(p).toLowerCase())
          : [];
        const protocol = protos.includes('https')
          ? 'https'
          : protos.includes('http')
          ? 'http'
          : protos.includes('socks5')
          ? 'socks5'
          : null;
        if (!protocol || countryCode.length !== 2) continue;
        if (validateServerEndpoint(protocol, ip, port) !== null) continue;
        const countryName = countryNameForCode(countryCode);
        fetched.push({
          id: `dir_${protocol}_${ip}_${port}`,
          countryCode,
          countryName,
          city,
          label: city ? `${countryName} — ${city}` : countryName,
          protocol,
          host: ip,
          port,
          latencyMs: latency,
          isCustom: false
        });
      }
    } catch {
      // Fall through to ProxyScrape
    }

    if (fetched.length === 0) {
      try {
        const ps = await fetchJson(PROXYSCRAPE_API_URL, userAgent);
        const list = Array.isArray(ps && ps.proxies) ? ps.proxies : [];
        for (const item of list) {
          const ip = String(item.ip || '').trim();
          const port = Number(item.port);
          const protocol = String(item.protocol || 'http').trim().toLowerCase();
          const ipData = item.ip_data || {};
          const countryCode = String(ipData.countryCode || '').trim().toUpperCase();
          const city = String(ipData.city || '').trim();
          const latency = Number(item.timeout) > 0 ? Math.round(Number(item.timeout)) : null;
          if (!ALLOWED_PROTOCOLS.has(protocol) || countryCode.length !== 2) continue;
          if (validateServerEndpoint(protocol, ip, port) !== null) continue;
          const countryName = countryNameForCode(countryCode);
          fetched.push({
            id: `dir_${protocol}_${ip}_${port}`,
            countryCode,
            countryName,
            city,
            label: city ? `${countryName} — ${city}` : countryName,
            protocol,
            host: ip,
            port,
            latencyMs: latency,
            isCustom: false
          });
        }
      } catch {
        // Handled below
      }
    }

    state.isRefreshingDirectory = false;
    if (fetched.length > 0) {
      state.directoryServers = curateDirectoryServers(fetched);
      state.lastUpdatedMillis = Date.now();
      const countryCount = new Set(state.directoryServers.map((s) => s.countryCode)).size;
      if (state.status === 'fetching') state.status = 'disconnected';
      if (!state.activeServer) {
        state.statusDetail = `Loaded ${state.directoryServers.length} live servers across ${countryCount} countries`;
      }
      state.errorMessage = null;
    } else {
      if (state.status === 'fetching') state.status = 'disconnected';
      state.errorMessage = 'Unable to reach live proxy directories. Check internet or add a custom country server.';
    }
    emitState();
    return getPublicState();
  }

  async function activateServer(server, isRotationHop, seq) {
    if (seq !== connectSeq) return getPublicState();
    await applyProxyToAllSessions(server);
    if (seq !== connectSeq) return getPublicState();
    state.status = 'connected';
    state.activeServer = server;
    state.verifiedPublicIp = null;
    state.verifiedCountry = null;
    state.errorMessage = null;
    state.statusDetail = `${isRotationHop ? 'Rotated' : 'Connected'} • ${server.countryName} (${server.protocol.toUpperCase()}, ${server.latencyMs}ms)`;
    restartRotationTimer();
    verifyPublicIpAndCountry(server.id).catch(() => {});
    return getPublicState();
  }

  async function connectServerById(serverId) {
    const combined = [...state.customServers, ...state.directoryServers];
    const target = combined.find((s) => s.id === serverId);
    if (!target) {
      state.errorMessage = 'Selected relay not found.';
      emitState();
      return getPublicState();
    }
    const seq = ++connectSeq;
    state.status = 'probing';
    state.statusDetail = `Probing ${target.countryName} (${target.protocol.toUpperCase()})...`;
    state.errorMessage = null;
    emitState();

    const ms = await probeTcpLatencyMs(target.host, target.port);
    if (seq !== connectSeq) return getPublicState();
    if (ms === null) {
      state.status = state.activeServer ? 'connected' : 'error';
      state.errorMessage = `${target.countryName} relay (${target.host}:${target.port}) did not respond. Try another server or Refresh.`;
      emitState();
      return getPublicState();
    }
    return activateServer({ ...target, latencyMs: ms }, false, seq);
  }

  async function connectCountry(countryCode) {
    const targetCode = String(countryCode || '').trim().toUpperCase();
    const combined = [...state.customServers, ...state.directoryServers];
    const candidates = combined.filter((s) => s.countryCode === targetCode);
    if (candidates.length === 0) {
      state.errorMessage = `No servers available for ${targetCode}. Refresh live directory first.`;
      emitState();
      return getPublicState();
    }

    const seq = ++connectSeq;
    const countryName = candidates[0].countryName;
    state.status = 'probing';
    state.statusDetail = `Finding fastest reachable ${countryName} server...`;
    state.errorMessage = null;
    emitState();

    let liveMatch = null;
    for (const cand of candidates.slice(0, 6)) {
      const ms = await probeTcpLatencyMs(cand.host, cand.port);
      if (seq !== connectSeq) return getPublicState();
      if (ms !== null) {
        liveMatch = { ...cand, latencyMs: ms };
        break;
      }
    }

    if (!liveMatch) {
      state.status = state.activeServer ? 'connected' : 'error';
      state.errorMessage = `No ${countryName} relay responded in time. Try refreshing live servers or another country.`;
      emitState();
      return getPublicState();
    }
    return activateServer(liveMatch, false, seq);
  }

  async function hopToRandomDifferentCountry() {
    const combined = [...state.customServers, ...state.directoryServers];
    if (combined.length === 0) {
      await refreshDirectory();
    }
    const poolAll = [...state.customServers, ...state.directoryServers];
    if (poolAll.length === 0) {
      return getPublicState();
    }

    const seq = ++connectSeq;
    const currentCode = state.activeServer ? state.activeServer.countryCode : null;
    const tried = new Set(currentCode ? [currentCode] : []);

    state.status = 'rotating';
    state.statusDetail = 'Hopping to a random different country...';
    state.errorMessage = null;
    emitState();

    let chosen = null;
    for (let attempt = 0; attempt < 6 && !chosen; attempt++) {
      const remaining = poolAll.filter((s) => !tried.has(s.countryCode));
      const nextCode = pickRandomDifferentCountry(
        remaining.length > 0 ? remaining : poolAll,
        currentCode
      );
      if (!nextCode) break;
      tried.add(nextCode);

      const candidates = poolAll.filter((s) => s.countryCode === nextCode).slice(0, 3);
      for (const cand of candidates) {
        const ms = await probeTcpLatencyMs(cand.host, cand.port);
        if (seq !== connectSeq) return getPublicState();
        if (ms !== null) {
          chosen = { ...cand, latencyMs: ms };
          break;
        }
      }
    }

    if (!chosen) {
      state.status = state.activeServer ? 'connected' : 'error';
      state.errorMessage = 'No reachable alternate country relay found. Refresh live directory and retry.';
      if (state.status === 'connected') {
        restartRotationTimer();
      } else {
        emitState();
      }
      return getPublicState();
    }
    return activateServer(chosen, true, seq);
  }

  async function disconnect() {
    connectSeq++;
    stopRotationTimer();
    await applyProxyToAllSessions(null);
    state.status = 'disconnected';
    state.activeServer = null;
    state.verifiedPublicIp = null;
    state.verifiedCountry = null;
    state.rotationRemainingSec = 0;
    state.statusDetail = 'Direct connection (VPN Off)';
    state.errorMessage = null;
    emitState();
    return getPublicState();
  }

  function setRotationBufferMinutes(minutes) {
    const num = Number(minutes);
    const clamped = !Number.isFinite(num) || num <= 0 ? 0 : Math.min(60, Math.max(1, Math.round(num)));
    state.rotationBufferMinutes = clamped;
    persistConfig();
    if (state.status === 'connected') {
      restartRotationTimer();
    } else {
      state.rotationRemainingSec = 0;
      emitState();
    }
    return getPublicState();
  }

  function addCustomServer(payload) {
    const code = String((payload && payload.countryCode) || '').trim().toUpperCase();
    if (!/^[A-Z]{2}$/.test(code)) {
      return { ok: false, error: 'Enter a valid 2-letter ISO country code (e.g. US, DE, JP).' };
    }
    const protocol = String((payload && payload.protocol) || 'https').trim().toLowerCase();
    const host = String((payload && payload.host) || '').trim();
    const port = Number(payload && payload.port);
    const err = validateServerEndpoint(protocol, host, port);
    if (err) return { ok: false, error: err };

    const countryName = countryNameForCode(code);
    const label = String((payload && payload.label) || '').trim().slice(0, 60) || `${countryName} Custom`;
    const srv = {
      id: `custom_${crypto.randomUUID().slice(0, 10)}`,
      countryCode: code,
      countryName,
      city: '',
      label,
      protocol,
      host,
      port,
      username: String((payload && payload.username) || '').trim().slice(0, 120),
      password: String((payload && payload.password) || '').slice(0, 200),
      isCustom: true
    };
    state.customServers = [
      ...state.customServers.filter(
        (s) => !(s.host === srv.host && s.port === srv.port && s.protocol === srv.protocol)
      ),
      srv
    ];
    persistConfig();
    emitState();
    return { ok: true, state: getPublicState() };
  }

  async function deleteCustomServer(serverId) {
    const wasActive = state.activeServer && state.activeServer.id === serverId;
    state.customServers = state.customServers.filter((s) => s.id !== serverId);
    persistConfig();
    if (wasActive) {
      await disconnect();
    } else {
      emitState();
    }
    return getPublicState();
  }

  function getActiveProxyAuth() {
    const srv = state.activeServer;
    if (!srv || !srv.isCustom || !srv.username) return null;
    return {
      host: srv.host,
      port: srv.port,
      username: srv.username,
      password: srv.password || ''
    };
  }

  function applyCurrentProxyToSession(ses) {
    if (state.status === 'connected' && state.activeServer) {
      applyProxyToSession(ses, state.activeServer).catch(() => {});
    }
  }

  function shutdown() {
    stopRotationTimer();
  }

  return {
    getPublicState,
    refreshDirectory,
    connectServerById,
    connectCountry,
    hopToRandomDifferentCountry,
    disconnect,
    setRotationBufferMinutes,
    addCustomServer,
    deleteCustomServer,
    getActiveProxyAuth,
    applyCurrentProxyToSession,
    shutdown
  };
}

module.exports = {
  createVpnManager,
  validateServerEndpoint,
  pickRandomDifferentCountry,
  countryNameForCode
};
