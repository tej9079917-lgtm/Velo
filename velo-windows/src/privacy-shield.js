'use strict';

const fs = require('fs');
const path = require('path');

/**
 * Velo Privacy Shield & EasyList Filter Engine (Windows)
 * - Network-level EasyList / EasyPrivacy host + URL pattern blocking
 * - Per-site pause/whitelist & custom filter rules
 * - Tracking query parameter stripping (utm_*, fbclid, gclid, etc.)
 * - HTTPS-Only automatic upgrade (skips localhost & private LAN)
 * - Global Privacy Control (Sec-GPC: 1) & DNT headers
 * - Cosmetic ad-element hiding CSS generator
 * - Optional live EasyList / Peter Lowe filter-list refresh
 */

const BUILTIN_BLOCK_DOMAINS = [
  // Google & DoubleClick Ads / Analytics
  'doubleclick.net', 'googlesyndication.com', 'googleadservices.com', 'adservice.google.com',
  'pagead2.googlesyndication.com', 'tpc.googlesyndication.com', 'google-analytics.com',
  'ssl.google-analytics.com', 'googletagmanager.com', 'googletagservices.com',
  'analytics.google.com', 'fundingchoicesmessages.google.com', 'ade.googlesyndication.com',
  // Major Ad Exchanges & Programmatic Networks
  'adnxs.com', 'ib.adnxs.com', 'amazon-adsystem.com', 'aax.amazon-adsystem.com',
  'criteo.com', 'criteo.net', 'pubmatic.com', 'rubiconproject.com', 'openx.net',
  'casalemedia.com', 'indexww.com', 'smartadserver.com', 'advertising.com',
  'adform.net', 'adroll.com', 'adcolony.com', 'applovin.com', 'unityads.unity3d.com',
  'media.net', 'contextual.media.net', 'mgid.com', 'revcontent.com', 'zergnet.com',
  'taboola.com', 'cdn.taboola.com', 'trc.taboola.com', 'outbrain.com', 'widgets.outbrain.com',
  'sharethrough.com', 'triplelift.com', '33across.com', 'yieldmo.com', 'teads.tv',
  'spotxchange.com', 'springserve.com', 'imasdk.googleapis.com', 'innovid.com',
  'flashtalking.com', 'sizmek.com', 'serving-sys.com', 'bidswitch.net', 'lijit.com',
  'sovrn.com', 'sonobi.com', 'contextweb.com', 'gumgum.com', 'kargo.com', 'nativo.com',
  'zemanta.com', 'adition.com', 'adblade.com', 'undertone.com', 'conversantmedia.com',
  'mediaplex.com', 'zedo.com', 'buysellads.com', 'carbonads.net', 'srv.carbonads.net',
  'ethicalads.io', 'revjet.com', 'rlcdn.com', 'bluekai.com', 'exelator.com', 'krxd.net',
  'demdex.net', 'everesttech.net', 'omtrdc.net', '2o7.net', 'mathtag.com', 'turn.com',
  'tapad.com', 'eyeota.net', 'lotame.com', 'crwdcntrl.net', 'agkn.com', 'rfihub.com',
  // Popunders, Malvertising & Redirect Ad Networks
  'popads.net', 'popcash.net', 'propellerads.com', 'onclickmax.com', 'adsterra.com',
  'highcpmgate.com', 'exoclick.com', 'trafficjunky.net', 'juicyads.com', 'hilltopads.net',
  'clickadu.com', 'admaven.com', 'bidvertiser.com', 'infolinks.com', 'chitika.net',
  'revive-adserver.net', 'skimresources.com', 'viglink.com', 'narrativ.com',
  // Social Trackers & Pixels (OAuth domains are separately protected by googleAuthCompat)
  'pixel.facebook.com', 'an.facebook.com', 'connect.facebook.net', 'ads-twitter.com',
  'static.ads-twitter.com', 'analytics.twitter.com', 'analytics.tiktok.com',
  'ads.tiktok.com', 'business-api.tiktok.com', 'ads.linkedin.com', 'px.ads.linkedin.com',
  'snap.licdn.com', 'tr.snapchat.com', 'sc-static.net', 'ct.pinterest.com',
  'trk.pinterest.com', 'ads.reddit.com', 'events.redditmedia.com', 'alb.reddit.com',
  'bat.bing.com', 'c.bing.com', 'ads.yahoo.com', 'analytics.yahoo.com', 'gemini.yahoo.com',
  // Analytics, Session Replay, Fingerprinting & Telemetry
  'scorecardresearch.com', 'sb.scorecardresearch.com', 'quantserve.com', 'pixel.quantserve.com',
  'moatads.com', 'doubleverify.com', 'adsafeprotected.com', 'iasds01.com',
  'hotjar.com', 'static.hotjar.com', 'script.hotjar.com', 'vars.hotjar.com',
  'fullstory.com', 'rs.fullstory.com', 'mouseflow.com', 'crazyegg.com', 'luckyorange.com',
  'clarity.ms', 'mixpanel.com', 'api-js.mixpanel.com', 'cdn.mxpnl.com', 'amplitude.com',
  'api.amplitude.com', 'segment.io', 'cdn.segment.com', 'api.segment.io', 'heap.io',
  'heapanalytics.com', 'kissmetrics.com', 'chartbeat.com', 'static.chartbeat.com',
  'parsely.com', 'cdn.parsely.com', 'newrelic.com', 'bam.nr-data.net', 'js-agent.newrelic.com',
  'bugsnag.com', 'rollbar.com', 'browser-intake-datadoghq.com', 'logrocket.io',
  'pendo.io', 'intercom.io', 'js.hs-analytics.net', 'js.hs-banner.com', 'js.hsadspixel.net',
  'track.hubspot.com', 'munchkin.marketo.net', 'pardot.com', 'pi.pardot.com',
  'branch.io', 'app.link', 'adjust.com', 'appsflyer.com', 'kochava.com', 'singular.net',
  'onesignal.com', 'pushwoosh.com', 'braze.com', 'clevertap.com', 'leanplum.com',
  'fpjs.io', 'api.fpjs.io', 'openfpcdn.io', 'cdn.cookielaw.org', 'geolocation.onetrust.com',
  // Cryptominers
  'coinhive.com', 'coin-hive.com', 'authedmine.com', 'cryptoloot.pro', 'minero.cc', 'webminepool.com'
];

const BUILTIN_URL_PATTERNS = [
  /\/pagead\/(?:js|ads|aclk|conversion)/i,
  /\/adsense\/|\/adserver\/|\/adservice\//i,
  /\/doubleclick\/|\/gpt\/pubads_impl/i,
  /\/(?:prebid|pbjs)(?:\.min)?\.js(?:$|\?)/i,
  /\/(?:popunder|popads|adframe|adbanner|sponsored-content)(?:[-_.]|$)/i,
  /[?&](?:ad_type|adunit|ad_slot|doubleclick)=/i,
  /\/beacon\.min\.js|\/analytics\.js(?:\?|$)|\/fbevents\.js(?:\?|$)/i,
  /\/collect\?v=[12]&tid=(?:UA-|G-)/i
];

const TRACKING_QUERY_PARAMS = new Set([
  'utm_source', 'utm_medium', 'utm_campaign', 'utm_term', 'utm_content',
  'utm_id', 'utm_source_platform', 'utm_creative_format', 'utm_marketing_tactic',
  'fbclid', 'gclid', 'dclid', 'gbraid', 'wbraid', 'yclid', 'msclkid',
  'mc_cid', 'mc_eid', 'igshid', 'igsh', 'ref_src', 'ref_url',
  '_hsenc', '_hsmi', 'mkt_tok', 'oly_anon_id', 'oly_enc_id',
  'vero_conv', 'vero_id', 'wickedid', 'spm', 'scm', 'si'
]);

const BASE_COSMETIC_SELECTORS = [
  '.adsbygoogle',
  'ins.adsbygoogle',
  'iframe[src*="doubleclick.net"]',
  'iframe[src*="googlesyndication.com"]',
  'iframe[src*="amazon-adsystem.com"]',
  'iframe[id^="google_ads_iframe"]',
  'div[id^="google_ads_iframe"]',
  'div[id^="div-gpt-ad"]',
  'div[data-ad-slot]',
  'div[data-google-query-id]',
  'aside[aria-label*="Sponsored" i]',
  '[id*="taboola-"]',
  '[class*="taboola"]',
  '.OUTBRAIN',
  '[data-widget-id*="outbrain"]',
  '.ad-banner',
  '.ad-leaderboard',
  '.ad-skyscraper',
  '.sponsored-ads',
  '.promoted-ad',
  '#ad-container',
  '#carbonads'
];

const LIVE_FILTER_LIST_SOURCES = [
  {
    name: 'Peter Lowe Ad & Tracking List',
    url: 'https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext'
  },
  {
    name: 'EasyList General Domains',
    url: 'https://easylist.to/easylist/easylist.txt'
  }
];

function normalizeHost(raw) {
  let s = String(raw || '').trim().toLowerCase();
  if (!s) return '';
  if (/^https?:\/\//i.test(s)) {
    try {
      s = new URL(s).hostname.toLowerCase();
    } catch {
      return '';
    }
  }
  s = s.replace(/^www\./, '').replace(/\.$/, '').replace(/:\d+$/, '');
  return /^[a-z0-9.-]+$/.test(s) ? s : '';
}

function isLocalOrPrivateHost(hostname) {
  const h = String(hostname || '').toLowerCase();
  if (!h || h === 'localhost' || h === '127.0.0.1' || h === '::1' || h.endsWith('.local') || h.endsWith('.lan')) {
    return true;
  }
  if (/^10\.\d+\.\d+\.\d+$/.test(h)) return true;
  if (/^192\.168\.\d+\.\d+$/.test(h)) return true;
  if (/^172\.(1[6-9]|2\d|3[01])\.\d+\.\d+$/.test(h)) return true;
  return false;
}

/**
 * Parse EasyList / Adblock Plus / hosts-file rules into structured sets.
 * Keeps memory footprint lean (capped to protect startup & lookup speed).
 */
function parseFilterListText(rawText, limits = {}) {
  const maxDomains = limits.maxDomains || 25000;
  const maxExceptions = limits.maxExceptions || 2000;
  const maxCosmetic = limits.maxCosmetic || 400;
  const domains = new Set();
  const exceptions = new Set();
  const cosmetic = new Set();
  const lines = String(rawText || '').split(/\r?\n/);

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith('!') || line.startsWith('[') || line.startsWith('# ')) continue;

    // Cosmetic rule: ##.selector (global)
    if (line.startsWith('##')) {
      if (cosmetic.size < maxCosmetic) {
        const sel = line.slice(2).trim();
        if (sel && sel.length <= 120 && !/[{}<>]/.test(sel) && !sel.includes(':has(')) {
          cosmetic.add(sel);
        }
      }
      continue;
    }

    // Exception domain rule: @@||example.com^
    if (line.startsWith('@@||')) {
      if (exceptions.size < maxExceptions) {
        const m = line.match(/^@@\|\|([a-z0-9.-]+)\^?(?:\$|$)/i);
        if (m && m[1]) exceptions.add(m[1].toLowerCase().replace(/^www\./, ''));
      }
      continue;
    }

    // Adblock domain rule: ||ads.example.com^ or ||ads.example.com^$script,third-party
    if (line.startsWith('||')) {
      if (domains.size < maxDomains) {
        const m = line.match(/^\|\|([a-z0-9.-]+)\^?(?:\$([^\s]+))?$/i);
        if (m && m[1] && m[1].includes('.')) {
          const opts = String(m[2] || '').toLowerCase();
          if (!opts || (!opts.includes('domain=') && !opts.includes('badfilter') && !opts.includes('csp='))) {
            domains.add(m[1].toLowerCase().replace(/^www\./, ''));
          }
        }
      }
      continue;
    }

    // Hosts file format: 0.0.0.0 tracker.example.com
    const hostMatch = line.match(/^(?:0\.0\.0\.0|127\.0\.0\.1)\s+([a-z0-9.-]+)$/i);
    if (hostMatch && hostMatch[1] && hostMatch[1].includes('.') && domains.size < maxDomains) {
      const h = hostMatch[1].toLowerCase().replace(/^www\./, '');
      if (h !== 'localhost') domains.add(h);
      continue;
    }

    // Bare domain custom rule: ads.example.com
    if (/^[a-z0-9-]+(?:\.[a-z0-9-]+)+$/i.test(line) && domains.size < maxDomains) {
      domains.add(line.toLowerCase().replace(/^www\./, ''));
    }
  }

  return {
    domains: Array.from(domains),
    exceptions: Array.from(exceptions),
    cosmetic: Array.from(cosmetic)
  };
}

function hostMatchesDomainSet(hostname, domainSet) {
  if (!hostname || !domainSet || domainSet.size === 0) return null;
  let candidate = hostname.toLowerCase();
  if (candidate.startsWith('www.')) {
    const bare = candidate.slice(4);
    if (domainSet.has(bare)) return bare;
  }
  while (candidate) {
    if (domainSet.has(candidate)) return candidate;
    const dot = candidate.indexOf('.');
    if (dot < 0) break;
    candidate = candidate.slice(dot + 1);
  }
  return null;
}

function createPrivacyShield({ storagePath, isOAuthExemptHost = () => false, onStatsChanged = () => {} } = {}) {
  const defaultConfig = {
    enabled: true,
    httpsOnly: false,
    stripTrackingParams: true,
    cosmeticBlocking: true,
    gpcEnabled: true,
    pausedHosts: [],
    customRules: [],
    cachedEasyListDomains: [],
    cachedEasyListExceptions: [],
    cachedEasyListCosmetic: [],
    lastUpdatedAt: 0,
    lastListSource: 'Built-in EasyList + EasyPrivacy Core'
  };

  let config = { ...defaultConfig };
  let totalBlocked = 0;
  const tabStats = new Map(); // webContentsId -> { blocked: number, domains: Map<host, count>, recent: [] }

  let blockDomainSet = new Set();
  let exceptionDomainSet = new Set();
  let cosmeticSelectors = [...BASE_COSMETIC_SELECTORS];
  let pausedHostSet = new Set();

  function loadFromDisk() {
    if (!storagePath) return;
    try {
      if (fs.existsSync(storagePath)) {
        const parsed = JSON.parse(fs.readFileSync(storagePath, 'utf8'));
        config = {
          ...defaultConfig,
          ...(parsed || {}),
          pausedHosts: Array.isArray(parsed && parsed.pausedHosts) ? parsed.pausedHosts : [],
          customRules: Array.isArray(parsed && parsed.customRules) ? parsed.customRules : [],
          cachedEasyListDomains: Array.isArray(parsed && parsed.cachedEasyListDomains) ? parsed.cachedEasyListDomains : [],
          cachedEasyListExceptions: Array.isArray(parsed && parsed.cachedEasyListExceptions) ? parsed.cachedEasyListExceptions : [],
          cachedEasyListCosmetic: Array.isArray(parsed && parsed.cachedEasyListCosmetic) ? parsed.cachedEasyListCosmetic : []
        };
      }
    } catch {}
    rebuildMatchers();
  }

  function saveToDisk() {
    if (!storagePath) return;
    try {
      fs.mkdirSync(path.dirname(storagePath), { recursive: true });
      const tmp = `${storagePath}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(config, null, 2), 'utf8');
      fs.renameSync(tmp, storagePath);
    } catch {}
  }

  function rebuildMatchers() {
    blockDomainSet = new Set(BUILTIN_BLOCK_DOMAINS);
    exceptionDomainSet = new Set();
    const cosmeticSet = new Set(BASE_COSMETIC_SELECTORS);

    for (const d of config.cachedEasyListDomains || []) blockDomainSet.add(d);
    for (const e of config.cachedEasyListExceptions || []) exceptionDomainSet.add(e);
    for (const c of config.cachedEasyListCosmetic || []) cosmeticSet.add(c);

    // Apply user custom rules on top
    const customParsed = parseFilterListText((config.customRules || []).join('\n'), {
      maxDomains: 2000,
      maxExceptions: 500,
      maxCosmetic: 200
    });
    for (const d of customParsed.domains) blockDomainSet.add(d);
    for (const e of customParsed.exceptions) exceptionDomainSet.add(e);
    for (const c of customParsed.cosmetic) cosmeticSet.add(c);

    pausedHostSet = new Set((config.pausedHosts || []).map(normalizeHost).filter(Boolean));
    cosmeticSelectors = Array.from(cosmeticSet);
  }

  function isHostPaused(rawHostOrUrl) {
    const h = normalizeHost(rawHostOrUrl);
    if (!h) return false;
    return Boolean(hostMatchesDomainSet(h, pausedHostSet));
  }

  function recordTabBlock(webContentsId, host, category = 'tracker') {
    totalBlocked += 1;
    const wcId = Number(webContentsId) || 0;
    if (wcId > 0) {
      let entry = tabStats.get(wcId);
      if (!entry) {
        entry = { blocked: 0, domains: new Map(), recent: [] };
        tabStats.set(wcId, entry);
      }
      entry.blocked += 1;
      const cleanHost = normalizeHost(host) || String(host || 'tracker');
      entry.domains.set(cleanHost, (entry.domains.get(cleanHost) || 0) + 1);
      entry.recent.unshift({ host: cleanHost, category, at: Date.now() });
      if (entry.recent.length > 25) entry.recent.length = 25;
    }
    onStatsChanged({ total: totalBlocked, webContentsId: wcId, host, category });
  }

  function clearTabStats(webContentsId) {
    const wcId = Number(webContentsId) || 0;
    if (wcId > 0) tabStats.delete(wcId);
  }

  function getTabStats(webContentsId) {
    const wcId = Number(webContentsId) || 0;
    const entry = tabStats.get(wcId);
    if (!entry) {
      return { blocked: 0, topDomains: [], recent: [] };
    }
    const topDomains = Array.from(entry.domains.entries())
      .sort((a, b) => b[1] - a[1])
      .slice(0, 12)
      .map(([domain, count]) => ({ domain, count }));
    return {
      blocked: entry.blocked,
      topDomains,
      recent: entry.recent.slice(0, 12)
    };
  }

  function shouldBlockRequest({ url, referrer = '', pageUrl = '', resourceType = '' } = {}) {
    if (!config.enabled || !url) return { blocked: false };
    let parsed;
    try {
      parsed = new URL(url);
    } catch {
      return { blocked: false };
    }
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      return { blocked: false };
    }

    const reqHost = parsed.hostname.toLowerCase();
    const pageHost = normalizeHost(pageUrl || referrer);

    // Never interfere with OAuth / Google Sign-In / GitHub login flows
    if (isOAuthExemptHost(reqHost) || (pageHost && isOAuthExemptHost(pageHost))) {
      return { blocked: false };
    }

    // Respect per-site pause on the active page
    if (pageHost && isHostPaused(pageHost)) {
      return { blocked: false };
    }
    // Never block direct top-level navigation unless explicitly listed in custom rules
    if (resourceType === 'mainFrame') {
      return { blocked: false };
    }

    // Respect exception rules
    if (hostMatchesDomainSet(reqHost, exceptionDomainSet)) {
      return { blocked: false };
    }

    const matchedDomain = hostMatchesDomainSet(reqHost, blockDomainSet);
    if (matchedDomain) {
      return { blocked: true, reason: 'domain', rule: matchedDomain, host: reqHost };
    }

    // Check URL ad/tracker regexes (skip same-origin first-party scripts only when obvious? Keep strict path patterns)
    for (const rx of BUILTIN_URL_PATTERNS) {
      if (rx.test(url)) {
        return { blocked: true, reason: 'pattern', rule: rx.source, host: reqHost };
      }
    }

    return { blocked: false };
  }

  function rewriteTrackingUrl(rawUrl) {
    if (!config.enabled || !config.stripTrackingParams || !rawUrl) return null;
    try {
      const parsed = new URL(rawUrl);
      if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return null;
      if (isOAuthExemptHost(parsed.hostname) || isHostPaused(parsed.hostname)) return null;
      let removed = 0;
      const keys = Array.from(parsed.searchParams.keys());
      for (const k of keys) {
        if (TRACKING_QUERY_PARAMS.has(k.toLowerCase())) {
          parsed.searchParams.delete(k);
          removed += 1;
        }
      }
      if (removed === 0) return null;
      return { url: parsed.toString(), removed };
    } catch {
      return null;
    }
  }

  function maybeUpgradeHttps(rawUrl) {
    if (!config.enabled || !config.httpsOnly || !rawUrl) return null;
    try {
      const parsed = new URL(rawUrl);
      if (parsed.protocol !== 'http:') return null;
      if (isLocalOrPrivateHost(parsed.hostname) || isHostPaused(parsed.hostname)) return null;
      parsed.protocol = 'https:';
      return parsed.toString();
    } catch {
      return null;
    }
  }

  function applyPrivacyHeaders(requestHeaders, requestUrl = '') {
    if (!config.enabled || !config.gpcEnabled) return requestHeaders;
    const h = normalizeHost(requestUrl);
    if (h && isHostPaused(h)) return requestHeaders;
    const next = { ...(requestHeaders || {}) };
    next['Sec-GPC'] = '1';
    next['DNT'] = '1';
    return next;
  }

  function getCosmeticCss(pageUrlOrHost) {
    if (!config.enabled || !config.cosmeticBlocking) return '';
    const host = normalizeHost(pageUrlOrHost);
    if (!host || isHostPaused(host) || isOAuthExemptHost(host)) return '';
    if (!cosmeticSelectors.length) return '';
    return `${cosmeticSelectors.join(',\n')} {\n  display: none !important;\n  visibility: hidden !important;\n  min-height: 0 !important;\n  height: 0 !important;\n}\n`;
  }

  function getStatus({ pageUrl = '', webContentsId = 0 } = {}) {
    const host = normalizeHost(pageUrl);
    return {
      enabled: Boolean(config.enabled),
      httpsOnly: Boolean(config.httpsOnly),
      stripTrackingParams: Boolean(config.stripTrackingParams),
      cosmeticBlocking: Boolean(config.cosmeticBlocking),
      gpcEnabled: Boolean(config.gpcEnabled),
      pausedHosts: [...config.pausedHosts],
      customRules: [...config.customRules],
      activeHost: host,
      isActiveHostPaused: host ? isHostPaused(host) : false,
      ruleCount: blockDomainSet.size + BUILTIN_URL_PATTERNS.length + cosmeticSelectors.length,
      domainRuleCount: blockDomainSet.size,
      cosmeticRuleCount: cosmeticSelectors.length,
      lastUpdatedAt: config.lastUpdatedAt || 0,
      lastListSource: config.lastListSource || 'Built-in EasyList Core',
      totalBlocked,
      tabStats: getTabStats(webContentsId)
    };
  }

  function updateConfig(partial = {}) {
    if (typeof partial.enabled === 'boolean') config.enabled = partial.enabled;
    if (typeof partial.httpsOnly === 'boolean') config.httpsOnly = partial.httpsOnly;
    if (typeof partial.stripTrackingParams === 'boolean') config.stripTrackingParams = partial.stripTrackingParams;
    if (typeof partial.cosmeticBlocking === 'boolean') config.cosmeticBlocking = partial.cosmeticBlocking;
    if (typeof partial.gpcEnabled === 'boolean') config.gpcEnabled = partial.gpcEnabled;
    rebuildMatchers();
    saveToDisk();
    return getStatus();
  }

  function toggleSitePaused(rawHostOrUrl) {
    const host = normalizeHost(rawHostOrUrl);
    if (!host) return { ok: false, error: 'No active website host.' };
    const idx = config.pausedHosts.indexOf(host);
    let paused = false;
    if (idx >= 0) {
      config.pausedHosts.splice(idx, 1);
      paused = false;
    } else {
      config.pausedHosts.unshift(host);
      config.pausedHosts = config.pausedHosts.slice(0, 200);
      paused = true;
    }
    rebuildMatchers();
    saveToDisk();
    return { ok: true, host, paused, pausedHosts: [...config.pausedHosts] };
  }

  function addCustomRule(rawRule) {
    const rule = String(rawRule || '').trim();
    if (!rule || rule.length > 180) {
      return { ok: false, error: 'Enter a domain (e.g. ads.example.com), ||domain.com^, @@||allow.com^, or ##.selector.' };
    }
    if (!config.customRules.includes(rule)) {
      config.customRules.unshift(rule);
      config.customRules = config.customRules.slice(0, 300);
      rebuildMatchers();
      saveToDisk();
    }
    return { ok: true, customRules: [...config.customRules], ruleCount: blockDomainSet.size + BUILTIN_URL_PATTERNS.length + cosmeticSelectors.length };
  }

  function removeCustomRule(rawRule) {
    const rule = String(rawRule || '').trim();
    config.customRules = config.customRules.filter((r) => r !== rule);
    rebuildMatchers();
    saveToDisk();
    return { ok: true, customRules: [...config.customRules], ruleCount: blockDomainSet.size + BUILTIN_URL_PATTERNS.length + cosmeticSelectors.length };
  }

  async function refreshFilterLists(ses) {
    const mergedDomains = new Set();
    const mergedExceptions = new Set();
    const mergedCosmetic = new Set();
    const succeededSources = [];

    for (const src of LIVE_FILTER_LIST_SOURCES) {
      try {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 10000);
        let text = '';
        try {
          const fetchFn = (ses && typeof ses.fetch === 'function') ? ses.fetch.bind(ses) : fetch;
          const resp = await fetchFn(src.url, {
            method: 'GET',
            signal: controller.signal,
            headers: { Accept: 'text/plain,*/*' }
          });
          if (!resp.ok) continue;
          text = await resp.text();
        } finally {
          clearTimeout(timer);
        }
        const parsed = parseFilterListText(text, {
          maxDomains: 15000,
          maxExceptions: 1000,
          maxCosmetic: 250
        });
        for (const d of parsed.domains) mergedDomains.add(d);
        for (const e of parsed.exceptions) mergedExceptions.add(e);
        for (const c of parsed.cosmetic) mergedCosmetic.add(c);
        succeededSources.push(src.name);
      } catch {
        // Continue to next source gracefully
      }
    }

    if (succeededSources.length === 0) {
      return {
        ok: false,
        error: 'Could not reach EasyList servers right now. Using built-in EasyList core rules.',
        ruleCount: blockDomainSet.size + BUILTIN_URL_PATTERNS.length + cosmeticSelectors.length
      };
    }

    config.cachedEasyListDomains = Array.from(mergedDomains).slice(0, 22000);
    config.cachedEasyListExceptions = Array.from(mergedExceptions).slice(0, 1500);
    config.cachedEasyListCosmetic = Array.from(mergedCosmetic).slice(0, 300);
    config.lastUpdatedAt = Date.now();
    config.lastListSource = succeededSources.join(' + ');
    rebuildMatchers();
    saveToDisk();

    return {
      ok: true,
      sources: succeededSources,
      lastUpdatedAt: config.lastUpdatedAt,
      ruleCount: blockDomainSet.size + BUILTIN_URL_PATTERNS.length + cosmeticSelectors.length,
      domainRuleCount: blockDomainSet.size,
      cosmeticRuleCount: cosmeticSelectors.length
    };
  }

  loadFromDisk();

  return {
    getStatus,
    updateConfig,
    toggleSitePaused,
    addCustomRule,
    removeCustomRule,
    refreshFilterLists,
    shouldBlockRequest,
    rewriteTrackingUrl,
    maybeUpgradeHttps,
    applyPrivacyHeaders,
    getCosmeticCss,
    recordTabBlock,
    clearTabStats,
    getTabStats,
    isHostPaused,
    getTotalBlocked: () => totalBlocked
  };
}

module.exports = {
  createPrivacyShield,
  parseFilterListText,
  normalizeHost,
  isLocalOrPrivateHost,
  BUILTIN_BLOCK_DOMAINS
};
