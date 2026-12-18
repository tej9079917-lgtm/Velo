'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { URL, pathToFileURL } = require('url');

const STREAM_EXT_RE = /\.(m3u8|mpd|mp4|m4v|m4p|mov|qt|mkv|webm|avi|wmv|asf|mpg|mpeg|m2v|mts|m2ts|vob|mxf|flv|f4v|swf|3gp|3g2|ogv|rm|amv|yuv|mp3|m4a|aac|ogg|wav|flac|opus)(\?|$)/i;
const STREAM_URL_HINT_RE = /(playlist\.m3u8|master\.m3u8|index\.m3u8|chunklist.*\.m3u8|manifest\.m3u8|manifest\.mpd|mime=video|videoplayback)/i;
const IGNORE_SEGMENT_RE = /\.(m4s|vtt|srt|jpg|jpeg|png|webp|gif|svg|css|js|woff2?|json)(\?|$)/i;

const MASTER_M3U8_HINT_RE = /(master|playlist|manifest|main|abr|multi)[^/]*\.m3u8(\?|$)/i;
const CHILD_M3U8_HINT_RE = /(chunklist|prog_index|media_|tracks-|band_|level_|hls_|seg_|[/_-](2160|1440|1080|720|540|480|360|240|144)p?([/_.-]|$))[^/]*\.m3u8(\?|$)/i;

const GENERIC_TITLES = new Set([
  '',
  'new tab',
  'velo browser',
  'velo://newtab',
  'about:blank',
  'untitled',
  'loading...',
  'loading'
]);

const SAFE_FORWARD_HEADER_RE = /^(authorization|x-playback-session-id|x-auth-token|x-access-token|x-token|x-api-key|x-custom-auth|x-requested-with)$/i;

const STREAM_MIME_PREFIXES = [
  'application/vnd.apple.mpegurl',
  'application/x-mpegurl',
  'audio/mpegurl',
  'application/mpegurl',
  'application/dash+xml',
  'application/mxf',
  'application/vnd.rn-realmedia',
  'application/x-shockwave-flash',
  'application/vnd.ms-asf',
  'video/',
  'audio/mpeg',
  'audio/mp4',
  'audio/aac',
  'audio/webm',
  'audio/ogg',
  'audio/wav',
  'audio/flac',
  'audio/opus'
];

function isHttpUrl(url) {
  return /^https?:\/\//i.test(String(url || '').trim());
}

function isM3u8UrlOrMime(url, mime) {
  const u = String(url || '').toLowerCase();
  const m = String(mime || '').toLowerCase();
  return (
    /\.m3u8(\?|$)/i.test(u) ||
    m.includes('mpegurl') ||
    m.includes('m3u8')
  );
}

function classifyStreamFormat(url, mime) {
  if (isM3u8UrlOrMime(url, mime)) return 'm3u8';
  const m = String(mime || '').toLowerCase();
  const u = String(url || '').toLowerCase().split('?')[0].split('#')[0];
  const extMatch = u.match(/\.([a-z0-9]{2,5})$/i);
  const ext = extMatch ? extMatch[1].toLowerCase() : '';
  const videoExts = new Set([
    'mp4', 'm4v', 'm4p', 'mov', 'qt', 'mkv', 'webm', 'avi',
    'wmv', 'asf', 'mpg', 'mpeg', 'm2v', 'mts', 'm2ts', 'ts', 'vob',
    'mxf', 'flv', 'f4v', 'swf', '3gp', '3g2', 'ogv', 'rm', 'amv', 'yuv', 'mpd'
  ]);
  if (ext && videoExts.has(ext)) return ext;
  if (m.includes('webm')) return 'webm';
  if (m.includes('matroska')) return 'mkv';
  if (m.includes('quicktime')) return 'mov';
  if (m.includes('x-msvideo') || m.includes('video/avi')) return 'avi';
  if (m.includes('wmv')) return 'wmv';
  if (m.includes('asf')) return 'asf';
  if (m.includes('mp2t')) return 'ts';
  if (m.includes('video/mpeg')) return 'mpeg';
  if (m.includes('mxf')) return 'mxf';
  if (m.includes('flv')) return 'flv';
  if (m.includes('3gpp2')) return '3g2';
  if (m.includes('3gpp')) return '3gp';
  if (m.includes('video/ogg')) return 'ogv';
  if (m.includes('realmedia')) return 'rm';
  if (m.startsWith('audio/') || /\.(mp3|m4a|aac|ogg|wav|flac|opus)$/i.test(u)) return 'audio';
  return 'mp4';
}

function normalizeStreamKey(rawUrl) {
  try {
    const parsed = new URL(rawUrl);
    // Strip transient range/cache-buster params so identical streams don't duplicate
    parsed.searchParams.delete('range');
    parsed.searchParams.delete('rn');
    parsed.searchParams.delete('rbuf');
    parsed.searchParams.delete('_');
    parsed.searchParams.delete('cb');
    return parsed.href;
  } catch {
    return String(rawUrl || '');
  }
}

function getUrlDirectoryPrefix(rawUrl) {
  try {
    const parsed = new URL(rawUrl);
    const dir = parsed.pathname.slice(0, parsed.pathname.lastIndexOf('/') + 1);
    return `${parsed.origin}${dir}`.toLowerCase();
  } catch {
    return '';
  }
}

function isMasterM3u8Heuristic(rawUrl) {
  const u = String(rawUrl || '');
  return MASTER_M3U8_HINT_RE.test(u) && !CHILD_M3U8_HINT_RE.test(u);
}

function isChildM3u8Heuristic(rawUrl) {
  return CHILD_M3U8_HINT_RE.test(String(rawUrl || ''));
}

function isMeaningfulTitle(title) {
  const cleaned = String(title || '').trim();
  if (!cleaned || cleaned.length < 2) return false;
  if (GENERIC_TITLES.has(cleaned.toLowerCase())) return false;
  if (/^https?:\/\//i.test(cleaned)) return false;
  return true;
}

function cleanPageTitle(title) {
  const cleaned = String(title || '')
    .replace(/\s*[-–—|•]\s*(Watch|Stream|Online|Free|HD|Video)?\s*$/i, '')
    .replace(/\s+/g, ' ')
    .trim();
  return isMeaningfulTitle(cleaned) ? cleaned.slice(0, 110) : '';
}

function inferQualityHint(rawUrl, mimeType) {
  const lower = `${rawUrl || ''} ${mimeType || ''}`.toLowerCase();
  if (lower.includes('2160') || lower.includes('4k') || lower.includes('uhd')) return '4K (2160p)';
  if (lower.includes('1440') || lower.includes('2k')) return '1440p QHD';
  if (lower.includes('1080') || lower.includes('fullhd') || lower.includes('fhd')) return '1080p Full HD';
  if (lower.includes('720') || lower.includes('_hd') || lower.includes('hd720')) return '720p HD';
  if (lower.includes('540')) return '540p';
  if (lower.includes('480')) return '480p SD';
  if (lower.includes('360')) return '360p';
  if (lower.includes('240')) return '240p';
  if (isM3u8UrlOrMime(rawUrl, mimeType)) return 'HLS Adaptive';
  if (String(mimeType || '').toLowerCase().startsWith('audio/') || /\.(mp3|m4a|aac|ogg|wav|flac)(\?|$)/i.test(lower)) {
    return 'Audio';
  }
  return 'Auto';
}

function extractFilenameFromDisposition(disposition) {
  if (!disposition) return '';
  const utfMatch = disposition.match(/filename\*\s*=\s*UTF-8''([^;\r\n]+)/i);
  if (utfMatch && utfMatch[1]) {
    try { return decodeURIComponent(utfMatch[1].trim().replace(/^"|"$/g, '')); } catch { return utfMatch[1].trim(); }
  }
  const plainMatch = disposition.match(/filename\s*=\s*"?([^";\r\n]+)"?/i);
  return plainMatch && plainMatch[1] ? plainMatch[1].trim() : '';
}

function deriveCleanFileName(rawUrl, format, disposition, pageTitle = '') {
  const fromDisp = extractFilenameFromDisposition(disposition);
  if (fromDisp) return fromDisp;

  const ext = format === 'm3u8' ? 'mp4' : (format === 'audio' ? 'mp3' : (format || 'mp4'));
  const cleanTitle = cleanPageTitle(pageTitle);

  if (format === 'm3u8' && cleanTitle) {
    return `${cleanTitle.replace(/[<>:"/\\|?*\x00-\x1f]/g, '_').slice(0, 96)}.mp4`;
  }

  try {
    const parsed = new URL(rawUrl);
    const base = decodeURIComponent(path.basename(parsed.pathname) || '').trim();
    const isGenericManifest = /^(master|index|playlist|manifest|chunklist|prog_index|videoplayback)(\.[a-z0-9]{2,5})?$/i.test(base);
    if (base && base !== '/' && base.length > 1 && !isGenericManifest) {
      if (/\.[a-z0-9]{2,5}$/i.test(base)) {
        return format === 'm3u8' ? base.replace(/\.m3u8$/i, '.mp4').slice(0, 120) : base.slice(0, 120);
      }
      return `${base.slice(0, 96)}.${ext}`;
    }
    if (cleanTitle) {
      return `${cleanTitle.replace(/[<>:"/\\|?*\x00-\x1f]/g, '_').slice(0, 96)}.${ext}`;
    }
    const hostSlug = parsed.hostname.replace(/^www\./i, '').replace(/[^a-z0-9.-]/gi, '_');
    return `${hostSlug}_video.${ext}`;
  } catch {}
  if (cleanTitle) {
    return `${cleanTitle.replace(/[<>:"/\\|?*\x00-\x1f]/g, '_').slice(0, 96)}.${ext}`;
  }
  return `velo_stream.${ext}`;
}

function deriveStreamLabel(rawUrl, format, fileName, pageTitle = '') {
  const cleanTitle = cleanPageTitle(pageTitle);
  if (cleanTitle) return cleanTitle;
  try {
    const parsed = new URL(rawUrl);
    const base = fileName || decodeURIComponent(path.basename(parsed.pathname) || parsed.hostname);
    return `${base.slice(0, 64)} (${parsed.hostname})`;
  } catch {
    return fileName || `${String(format || 'mp4').toUpperCase()} Stream`;
  }
}

function extractSafeForwardHeaders(rawHeaders) {
  const out = {};
  if (!rawHeaders || typeof rawHeaders !== 'object') return out;
  for (const [k, v] of Object.entries(rawHeaders)) {
    if (!SAFE_FORWARD_HEADER_RE.test(k)) continue;
    const val = Array.isArray(v) ? String(v[0] || '') : String(v || '');
    if (val.trim()) {
      out[k] = val.trim();
    }
  }
  return out;
}

function createMediaInterceptor({ onStreamsChanged, transformRequestHeaders, getTabContext } = {}) {
  // webContentsId -> Map<normalizedKey, StreamEntry>
  const streamsByTab = new Map();
  // webContentsId -> Map<normalizedChildUrl, normalizedMasterKey>
  const childToMasterByTab = new Map();
  // webContentsId -> { title, url }
  const tabMetaById = new Map();
  // requestId -> { referer, origin, capturedHeaders }
  const requestHeadersById = new Map();
  const hookedSessions = new WeakSet();

  function getTabMap(wcId) {
    let map = streamsByTab.get(wcId);
    if (!map) {
      map = new Map();
      streamsByTab.set(wcId, map);
    }
    return map;
  }

  function getChildMap(wcId) {
    let map = childToMasterByTab.get(wcId);
    if (!map) {
      map = new Map();
      childToMasterByTab.set(wcId, map);
    }
    return map;
  }

  function resolveTabContext(wcId) {
    let ctx = tabMetaById.get(wcId) || { title: '', url: '' };
    if (typeof getTabContext === 'function') {
      try {
        const live = getTabContext(wcId);
        if (live) {
          ctx = {
            title: cleanPageTitle(live.title) || ctx.title,
            url: isHttpUrl(live.url) ? live.url : ctx.url
          };
          tabMetaById.set(wcId, ctx);
        }
      } catch {}
    }
    return ctx;
  }

  function deduplicateStreamsList(wcId, entries) {
    const childMap = childToMasterByTab.get(wcId);
    const byKey = new Map();
    for (const item of entries) {
      byKey.set(normalizeStreamKey(item.url), item);
    }

    // Identify master M3U8 directory prefixes present in this tab
    const masterDirs = new Map(); // dirPrefix -> masterEntry
    for (const item of entries) {
      if (item.format !== 'm3u8') continue;
      const isExplicitMaster = item.isMaster || isMasterM3u8Heuristic(item.url) || (Array.isArray(item.variants) && item.variants.length > 1);
      if (isExplicitMaster) {
        const dir = getUrlDirectoryPrefix(item.url);
        if (dir && !masterDirs.has(dir)) {
          masterDirs.set(dir, item);
        }
      }
    }

    const filtered = [];
    for (const item of entries) {
      if (item.format === 'm3u8') {
        const key = normalizeStreamKey(item.url);
        // 1. Explicit master->child link from probed master manifest
        if (childMap && childMap.has(key)) {
          const masterKey = childMap.get(key);
          if (masterKey !== key && byKey.has(masterKey)) {
            continue;
          }
        }
        // 2. Heuristic collapse: child rendition playlist under same host/directory as an active master playlist
        if (!item.isMaster && isChildM3u8Heuristic(item.url)) {
          const dir = getUrlDirectoryPrefix(item.url);
          const parentDir = dir.replace(/[^/]+\/$/, '');
          const master = masterDirs.get(dir) || masterDirs.get(parentDir);
          if (master && normalizeStreamKey(master.url) !== key) {
            continue;
          }
        }
      }
      filtered.push(item);
    }

    return filtered;
  }

  function listStreams(wcId) {
    const id = Number(wcId);
    const map = streamsByTab.get(id);
    if (!map) return [];
    const deduped = deduplicateStreamsList(id, Array.from(map.values()));
    return deduped.sort((a, b) => {
      if (a.format === 'm3u8' && b.format !== 'm3u8') return -1;
      if (b.format === 'm3u8' && a.format !== 'm3u8') return 1;
      if (a.isMaster && !b.isMaster) return -1;
      if (b.isMaster && !a.isMaster) return 1;
      return (b.contentLength || 0) - (a.contentLength || 0) || b.detectedAt - a.detectedAt;
    });
  }

  function updateTabTitle(wcId, rawTitle, rawUrl = '') {
    const id = Number(wcId);
    if (!id || id <= 0) return;
    const prevMeta = tabMetaById.get(id) || { title: '', url: '' };
    const nextTitle = cleanPageTitle(rawTitle) || prevMeta.title;
    const nextUrl = isHttpUrl(rawUrl) ? rawUrl : prevMeta.url;
    tabMetaById.set(id, { title: nextTitle, url: nextUrl });

    const map = streamsByTab.get(id);
    if (!map || !nextTitle) return;

    let changed = false;
    for (const [key, entry] of map.entries()) {
      if (!entry.pageTitle || entry.pageTitle !== nextTitle) {
        const updatedFileName = entry.hasDispositionName
          ? entry.fileName
          : deriveCleanFileName(entry.url, entry.format, '', nextTitle);
        map.set(key, {
          ...entry,
          pageTitle: nextTitle,
          pageUrl: nextUrl || entry.pageUrl || '',
          fileName: updatedFileName,
          label: deriveStreamLabel(entry.url, entry.format, updatedFileName, nextTitle)
        });
        changed = true;
      }
    }
    if (changed && onStreamsChanged) {
      try { onStreamsChanged(id, listStreams(id)); } catch {}
    }
  }

  function registerMasterVariants(wcId, masterUrl, variants = []) {
    const id = Number(wcId);
    if (!id || id <= 0 || !masterUrl || !Array.isArray(variants) || variants.length === 0) return;
    const masterKey = normalizeStreamKey(masterUrl);
    const childMap = getChildMap(id);
    const tabMap = streamsByTab.get(id);

    let changed = false;
    if (tabMap && tabMap.has(masterKey)) {
      const existing = tabMap.get(masterKey);
      tabMap.set(masterKey, {
        ...existing,
        isMaster: true,
        variants
      });
      changed = true;
    }

    for (const v of variants) {
      if (!v || !v.url) continue;
      const childKey = normalizeStreamKey(v.url);
      if (childKey !== masterKey) {
        childMap.set(childKey, masterKey);
        if (tabMap && tabMap.has(childKey)) {
          changed = true;
        }
      }
    }

    if (changed && onStreamsChanged) {
      try { onStreamsChanged(id, listStreams(id)); } catch {}
    }
  }

  function getStreamContext(wcId, targetUrl) {
    const id = Number(wcId);
    const tabMap = streamsByTab.get(id);
    const tabCtx = resolveTabContext(id);
    const key = normalizeStreamKey(targetUrl);
    if (tabMap) {
      const exact = tabMap.get(key);
      if (exact) {
        return {
          referer: exact.referer || tabCtx.url || '',
          origin: exact.origin || '',
          capturedHeaders: exact.capturedHeaders || {},
          pageTitle: exact.pageTitle || tabCtx.title || '',
          pageUrl: exact.pageUrl || tabCtx.url || ''
        };
      }
      // Check if targetUrl is a child variant of a tracked master
      const childMap = childToMasterByTab.get(id);
      if (childMap && childMap.has(key)) {
        const master = tabMap.get(childMap.get(key));
        if (master) {
          return {
            referer: master.referer || tabCtx.url || '',
            origin: master.origin || '',
            capturedHeaders: master.capturedHeaders || {},
            pageTitle: master.pageTitle || tabCtx.title || '',
            pageUrl: master.pageUrl || tabCtx.url || ''
          };
        }
      }
      // Fallback to same-host captured headers if available
      try {
        const host = new URL(targetUrl).hostname;
        for (const entry of tabMap.values()) {
          if (entry.url && new URL(entry.url).hostname === host) {
            return {
              referer: entry.referer || tabCtx.url || '',
              origin: entry.origin || '',
              capturedHeaders: entry.capturedHeaders || {},
              pageTitle: entry.pageTitle || tabCtx.title || '',
              pageUrl: entry.pageUrl || tabCtx.url || ''
            };
          }
        }
      } catch {}
    }
    return {
      referer: tabCtx.url || '',
      origin: '',
      capturedHeaders: {},
      pageTitle: tabCtx.title || '',
      pageUrl: tabCtx.url || ''
    };
  }

  function clearStreams(wcId) {
    const id = Number(wcId);
    childToMasterByTab.delete(id);
    tabMetaById.delete(id);
    if (streamsByTab.has(id)) {
      streamsByTab.delete(id);
      if (onStreamsChanged) {
        try { onStreamsChanged(id, []); } catch {}
      }
    }
  }

  function recordStream(wcId, entry) {
    if (!wcId || wcId <= 0) return;
    const key = normalizeStreamKey(entry.url);
    const map = getTabMap(wcId);
    const prev = map.get(key);
    const tabCtx = resolveTabContext(wcId);
    const pageTitle = cleanPageTitle(entry.pageTitle || tabCtx.title || (prev && prev.pageTitle) || '');
    const pageUrl = isHttpUrl(entry.pageUrl) ? entry.pageUrl : (tabCtx.url || (prev && prev.pageUrl) || '');
    const fmt = entry.format || (prev && prev.format) || 'mp4';
    const mime = entry.mimeType || (prev && prev.mimeType) || '';
    const hasDispositionName = Boolean(entry.hasDispositionName || (prev && prev.hasDispositionName));
    const fileName = hasDispositionName
      ? (entry.fileName || (prev && prev.fileName))
      : deriveCleanFileName(entry.url, fmt, '', pageTitle);
    const quality = (entry.quality && entry.quality !== 'Auto')
      ? entry.quality
      : ((prev && prev.quality && prev.quality !== 'Auto') ? prev.quality : inferQualityHint(entry.url, mime));
    const isAudio = fmt === 'audio' || String(mime).toLowerCase().startsWith('audio/');
    const mergedCapturedHeaders = {
      ...(prev && prev.capturedHeaders ? prev.capturedHeaders : {}),
      ...(entry.capturedHeaders || {})
    };
    const isMaster = Boolean(
      entry.isMaster ||
      (prev && prev.isMaster) ||
      (fmt === 'm3u8' && isMasterM3u8Heuristic(entry.url))
    );

    const merged = {
      id: prev ? prev.id : crypto.randomUUID(),
      webContentsId: wcId,
      url: entry.url,
      format: fmt,
      mimeType: mime,
      fileName,
      hasDispositionName,
      pageTitle,
      pageUrl,
      quality,
      isAudio,
      isMaster,
      variants: (prev && Array.isArray(prev.variants)) ? prev.variants : [],
      contentLength: Math.max(Number(entry.contentLength) || 0, Number(prev && prev.contentLength) || 0),
      referer: entry.referer || (prev && prev.referer) || pageUrl || '',
      origin: entry.origin || (prev && prev.origin) || '',
      capturedHeaders: mergedCapturedHeaders,
      label: deriveStreamLabel(entry.url, fmt, fileName, pageTitle),
      source: 'network',
      detectedAt: prev ? prev.detectedAt : Date.now()
    };
    map.set(key, merged);
    // Cap per-tab tracked streams to 48
    if (map.size > 48) {
      const oldestKey = map.keys().next().value;
      map.delete(oldestKey);
    }
    if (onStreamsChanged) {
      try { onStreamsChanged(wcId, listStreams(wcId)); } catch {}
    }
  }

  function attachToSession(ses) {
    if (!ses || hookedSessions.has(ses)) return;
    hookedSessions.add(ses);

    // 1. Capture Referer/Origin/Auth headers for media requests & normalize browser identity headers
    ses.webRequest.onBeforeSendHeaders({ urls: ['http://*/*', 'https://*/*'] }, (details, callback) => {
      const headers = details.requestHeaders || {};
      if (details.webContentsId && details.webContentsId > 0) {
        const url = details.url || '';
        const ref = headers.Referer || headers.referer || '';
        const origin = headers.Origin || headers.origin || '';
        const capturedHeaders = extractSafeForwardHeaders(headers);

        if (!IGNORE_SEGMENT_RE.test(url) && (STREAM_EXT_RE.test(url) || STREAM_URL_HINT_RE.test(url) || details.resourceType === 'media' || details.resourceType === 'xhr')) {
          requestHeadersById.set(details.id, { referer: ref, origin, capturedHeaders });
          if (requestHeadersById.size > 500) {
            const firstKey = requestHeadersById.keys().next().value;
            requestHeadersById.delete(firstKey);
          }
        }

        // Immediate URL-based detection for M3U8/MP4 so download button lights up right away
        if (!IGNORE_SEGMENT_RE.test(url) && (STREAM_EXT_RE.test(url) || STREAM_URL_HINT_RE.test(url))) {
          const format = classifyStreamFormat(url, '');
          recordStream(details.webContentsId, {
            url,
            format,
            mimeType: format === 'm3u8' ? 'application/vnd.apple.mpegurl' : (format === 'audio' ? 'audio/mpeg' : `video/${format}`),
            referer: ref,
            origin,
            capturedHeaders
          });
        }
      }
      if (typeof transformRequestHeaders === 'function') {
        try {
          const updatedHeaders = transformRequestHeaders(details, headers);
          if (updatedHeaders) {
            return callback({ cancel: false, requestHeaders: updatedHeaders });
          }
        } catch {}
      }
      callback({ cancel: false });
    });

    // 2. Response header inspection (catches extensionless MP4/M3U8 streams & CDN redirects)
    ses.webRequest.onHeadersReceived({ urls: ['http://*/*', 'https://*/*'] }, (details, callback) => {
      try {
        const wcId = details.webContentsId;
        const url = details.url || '';
        const savedHeaders = requestHeadersById.get(details.id) || {};
        requestHeadersById.delete(details.id);

        if (wcId && wcId > 0 && details.statusCode >= 200 && details.statusCode < 400 && !IGNORE_SEGMENT_RE.test(url)) {
          const respHeaders = details.responseHeaders || {};
          let contentType = '';
          let contentLength = 0;
          let contentRangeTotal = 0;
          let contentDisposition = '';

          for (const [k, vals] of Object.entries(respHeaders)) {
            const lk = k.toLowerCase();
            const v = Array.isArray(vals) ? String(vals[0] || '') : String(vals || '');
            if (lk === 'content-type') contentType = v.split(';')[0].trim().toLowerCase();
            else if (lk === 'content-length') contentLength = parseInt(v, 10) || 0;
            else if (lk === 'content-disposition') contentDisposition = v;
            else if (lk === 'content-range') {
              const m = v.match(/\/(\d+)$/);
              if (m) contentRangeTotal = parseInt(m[1], 10) || 0;
            }
          }

          const totalSize = contentRangeTotal || contentLength;
          const mimeMatches = STREAM_MIME_PREFIXES.some((prefix) => contentType.startsWith(prefix));
          const urlMatches = STREAM_EXT_RE.test(url) || STREAM_URL_HINT_RE.test(url);

          if (mimeMatches || urlMatches) {
            const format = classifyStreamFormat(url, contentType);
            // Skip tiny non-m3u8 video probes (< 64 KB) unless we don't know total size
            if (format === 'm3u8' || totalSize === 0 || totalSize >= 64 * 1024) {
              const dispName = extractFilenameFromDisposition(contentDisposition);
              const tabCtx = resolveTabContext(wcId);
              recordStream(wcId, {
                url,
                format,
                mimeType: contentType || (format === 'm3u8' ? 'application/vnd.apple.mpegurl' : (format === 'audio' ? 'audio/mpeg' : 'video/mp4')),
                fileName: deriveCleanFileName(url, format, contentDisposition, tabCtx.title),
                hasDispositionName: Boolean(dispName),
                quality: inferQualityHint(url, contentType),
                contentLength: totalSize,
                referer: savedHeaders.referer || '',
                origin: savedHeaders.origin || '',
                capturedHeaders: savedHeaders.capturedHeaders || {}
              });
            }
          }
        }
      } catch {}
      callback({ cancel: false });
    });
  }

  return {
    attachToSession,
    listStreams,
    clearStreams,
    updateTabTitle,
    registerMasterVariants,
    getStreamContext
  };
}

// =========================================================================
// RESILIENT 4-TIER HLS (M3U8) & DIRECT VIDEO STREAM DOWNLOADER
// =========================================================================

function parseAttributes(line) {
  const attrs = {};
  const re = /([A-Z0-9-]+)=("([^"]*)"|([^,]*))/g;
  let match;
  while ((match = re.exec(line)) !== null) {
    attrs[match[1]] = match[3] !== undefined ? match[3] : match[4];
  }
  return attrs;
}

function resolveRelativeUrl(uri, baseUrl) {
  try {
    return new URL(uri, baseUrl).href;
  } catch {
    return uri;
  }
}

function deriveOriginFromUrl(rawUrl) {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return parsed.origin;
    }
  } catch {}
  return '';
}

function buildFetchHeaders(ses, referer, origin, capturedHeaders = {}) {
  const headers = {
    'User-Agent': (ses && typeof ses.getUserAgent === 'function')
      ? ses.getUserAgent()
      : 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
    Accept: '*/*'
  };
  const safeExtra = extractSafeForwardHeaders(capturedHeaders);
  Object.assign(headers, safeExtra);
  if (isHttpUrl(referer)) headers.Referer = referer;
  if (isHttpUrl(origin)) headers.Origin = origin;
  return headers;
}

function buildHeaderProfiles(ses, { referer = '', origin = '', capturedHeaders = {}, pageUrl = '' } = {}) {
  const effectiveReferer = isHttpUrl(referer) ? referer : (isHttpUrl(pageUrl) ? pageUrl : '');
  const effectiveOrigin = isHttpUrl(origin) ? origin : deriveOriginFromUrl(effectiveReferer);
  const profiles = [];
  const seen = new Set();

  const pushProfile = (id, label, hdrs) => {
    const sig = JSON.stringify(hdrs);
    if (seen.has(sig)) return;
    seen.add(sig);
    profiles.push({ id, label, headers: hdrs });
  };

  // Tier 1: Referer + Captured Auth Headers (no Origin — avoids strict CDN CORS rejections)
  if (effectiveReferer) {
    pushProfile('referer_auth', 'session + Referer', buildFetchHeaders(ses, effectiveReferer, '', capturedHeaders));
  }
  // Tier 2: Referer + Origin + Captured Auth Headers
  if (effectiveReferer || effectiveOrigin) {
    pushProfile('referer_origin_auth', 'session + Referer & Origin', buildFetchHeaders(ses, effectiveReferer, effectiveOrigin, capturedHeaders));
  }
  // Tier 3: Clean session cookies + minimal headers (no Referer/Origin)
  pushProfile('minimal_session', 'clean session', buildFetchHeaders(ses, '', '', {}));

  return profiles;
}

function isLikelyHtmlPayload(text, contentType = '') {
  const ct = String(contentType || '').toLowerCase();
  if (ct.includes('text/html') || ct.includes('application/xhtml')) return true;
  const trimmed = String(text || '').trimStart().slice(0, 200).toLowerCase();
  return (
    trimmed.startsWith('<!doctype html') ||
    trimmed.startsWith('<html') ||
    trimmed.startsWith('<head') ||
    trimmed.includes('<title>just a moment') ||
    trimmed.includes('cloudflare')
  );
}

function canUsePageWebContents(webContents) {
  if (!webContents || typeof webContents.executeJavaScript !== 'function') return false;
  try {
    if (typeof webContents.isDestroyed === 'function' && webContents.isDestroyed()) return false;
    const curUrl = typeof webContents.getURL === 'function' ? String(webContents.getURL() || '') : '';
    return isHttpUrl(curUrl);
  } catch {
    return false;
  }
}

async function fetchViaPageSession(webContents, url, { asBinary = false, capturedHeaders = {}, timeoutMs = 15000 } = {}) {
  if (!isHttpUrl(url)) {
    throw new Error('Only HTTP/HTTPS URLs are permitted for page session fetch.');
  }
  if (!canUsePageWebContents(webContents)) {
    throw new Error('Originating browser tab is unavailable for page-session fallback.');
  }

  const safeHeaders = extractSafeForwardHeaders(capturedHeaders);
  const script = `
    (async () => {
      const targetUrl = ${JSON.stringify(url)};
      const extraHeaders = ${JSON.stringify(safeHeaders)};
      const asBinary = ${Boolean(asBinary)};
      const ac = new AbortController();
      const timer = setTimeout(() => ac.abort(), ${Number(timeoutMs) || 15000});
      try {
        const init = { credentials: 'include', mode: 'cors', redirect: 'follow', signal: ac.signal };
        if (Object.keys(extraHeaders).length > 0) {
          init.headers = extraHeaders;
        }
        const res = await fetch(targetUrl, init);
        const contentType = res.headers.get('content-type') || '';
        const finalUrl = res.url || targetUrl;
        if (!res.ok) {
          return { ok: false, status: res.status, finalUrl, contentType };
        }
        if (asBinary) {
          const bytes = new Uint8Array(await res.arrayBuffer());
          const CHUNK = 0x8000;
          let binary = '';
          for (let i = 0; i < bytes.length; i += CHUNK) {
            binary += String.fromCharCode.apply(null, bytes.subarray(i, i + CHUNK));
          }
          return { ok: true, status: res.status, finalUrl, contentType, base64: btoa(binary) };
        }
        const text = await res.text();
        return { ok: true, status: res.status, finalUrl, contentType, text };
      } catch (err) {
        return { ok: false, status: 0, error: String(err && err.message ? err.message : err) };
      } finally {
        clearTimeout(timer);
      }
    })();
  `;

  const result = await webContents.executeJavaScript(script, true);
  if (!result || !result.ok) {
    const status = result && result.status ? `HTTP ${result.status}` : (result && result.error ? result.error : 'Network error');
    const err = new Error(`Page-session fetch failed (${status})`);
    err.httpStatus = result ? result.status : 0;
    throw err;
  }

  if (asBinary) {
    return {
      buffer: Buffer.from(result.base64 || '', 'base64'),
      finalUrl: result.finalUrl || url,
      contentType: result.contentType || ''
    };
  }
  return {
    text: String(result.text || ''),
    finalUrl: result.finalUrl || url,
    contentType: result.contentType || ''
  };
}

function formatHlsFailureMessage(lastErr, triedPageSession) {
  const msg = String((lastErr && lastErr.message) || 'Could not load HLS playlist.');
  const status = Number(lastErr && lastErr.httpStatus) || 0;
  if (lastErr && lastErr.isHtmlBlock) {
    return 'Website returned a protection/HTML page instead of an M3U8 playlist. Play the video in the tab and retry.';
  }
  if (status === 401 || status === 403) {
    return triedPageSession
      ? `CDN denied access (HTTP ${status}) even via page session. Play the video briefly to refresh its token and retry.`
      : `CDN denied access (HTTP ${status}). Keep the video tab open and retry.`;
  }
  if (status === 404 || status === 410) {
    return `Stream link expired (HTTP ${status}). Reload the video page to capture a fresh link.`;
  }
  if (status === 429) {
    return 'CDN rate-limited requests (HTTP 429). Wait a few seconds and retry.';
  }
  return msg;
}

function buildOrderedTiers(profiles, preferredTierId, includePageSession) {
  const all = profiles.map((p) => ({ kind: 'session', id: p.id, label: p.label, headers: p.headers }));
  if (includePageSession) {
    all.push({ kind: 'page_session', id: 'page_session', label: 'browser page session' });
  }
  if (!preferredTierId) return all;
  const idx = all.findIndex((t) => t.id === preferredTierId);
  if (idx <= 0) return all;
  return [all[idx], ...all.slice(0, idx), ...all.slice(idx + 1)];
}

async function fetchResilientPlaylist({
  ses,
  webContents = null,
  url,
  referer = '',
  origin = '',
  capturedHeaders = {},
  pageUrl = '',
  preferredTierId = null,
  signal,
  onStatus
}) {
  if (!isHttpUrl(url)) {
    throw new Error('Only HTTP/HTTPS URLs are supported for HLS playlists.');
  }

  const profiles = buildHeaderProfiles(ses, { referer, origin, capturedHeaders, pageUrl });
  const canUsePage = canUsePageWebContents(webContents);
  const tiers = buildOrderedTiers(profiles, preferredTierId, canUsePage);
  let lastErr = null;
  let triedPageSession = false;

  for (let i = 0; i < tiers.length; i++) {
    if (signal && signal.aborted) throw new Error('Download cancelled');
    const tier = tiers[i];
    if (i > 0 && typeof onStatus === 'function') {
      onStatus(tier.kind === 'page_session'
        ? 'Retrying playlist via live page session...'
        : `Retrying playlist (${tier.label})...`);
    }

    try {
      let text = '';
      let finalUrl = url;
      let contentType = '';

      if (tier.kind === 'page_session') {
        triedPageSession = true;
        const pageRes = await fetchViaPageSession(webContents, url, { asBinary: false, capturedHeaders });
        text = pageRes.text;
        finalUrl = pageRes.finalUrl;
        contentType = pageRes.contentType;
      } else {
        const res = await ses.fetch(url, { headers: tier.headers, redirect: 'follow', signal });
        if (!res.ok) {
          const err = new Error(`HTTP ${res.status} fetching playlist`);
          err.httpStatus = res.status;
          throw err;
        }
        contentType = res.headers.get('content-type') || '';
        finalUrl = res.url || url;
        text = await res.text();
      }

      if (isLikelyHtmlPayload(text, contentType)) {
        const htmlErr = new Error('Received HTML protection page instead of M3U8 playlist');
        htmlErr.isHtmlBlock = true;
        throw htmlErr;
      }
      if (!text.includes('#EXTM3U')) {
        throw new Error('URL did not return a valid #EXTM3U playlist.');
      }

      return { text, finalUrl, tierId: tier.id };
    } catch (err) {
      if (signal && signal.aborted) throw new Error('Download cancelled');
      lastErr = err;
    }
  }

  throw new Error(formatHlsFailureMessage(lastErr, triedPageSession));
}

async function fetchResilientBuffer({
  ses,
  webContents = null,
  url,
  referer = '',
  origin = '',
  capturedHeaders = {},
  pageUrl = '',
  preferredTierId = null,
  signal,
  expectNonHtml = true
}) {
  if (!isHttpUrl(url)) {
    throw new Error('Only HTTP/HTTPS URLs are supported for HLS segments.');
  }

  const profiles = buildHeaderProfiles(ses, { referer, origin, capturedHeaders, pageUrl });
  const canUsePage = canUsePageWebContents(webContents);
  const tiers = buildOrderedTiers(profiles, preferredTierId, canUsePage);
  let lastErr = null;
  let triedPageSession = false;

  for (let i = 0; i < tiers.length; i++) {
    if (signal && signal.aborted) throw new Error('Download cancelled');
    const tier = tiers[i];
    try {
      let buffer;
      let contentType = '';

      if (tier.kind === 'page_session') {
        triedPageSession = true;
        const pageRes = await fetchViaPageSession(webContents, url, { asBinary: true, capturedHeaders });
        buffer = pageRes.buffer;
        contentType = pageRes.contentType;
      } else {
        const res = await ses.fetch(url, { headers: tier.headers, redirect: 'follow', signal });
        if (!res.ok) {
          const err = new Error(`HTTP ${res.status} fetching segment`);
          err.httpStatus = res.status;
          throw err;
        }
        contentType = res.headers.get('content-type') || '';
        buffer = Buffer.from(await res.arrayBuffer());
      }

      if (!buffer || buffer.length === 0) {
        throw new Error('Empty media segment returned by CDN.');
      }
      if (expectNonHtml && buffer.length < 4096) {
        const headText = buffer.slice(0, 160).toString('utf8');
        if (isLikelyHtmlPayload(headText, contentType)) {
          const htmlErr = new Error('CDN returned HTML error page instead of media segment.');
          htmlErr.isHtmlBlock = true;
          throw htmlErr;
        }
      }
      return { buffer, tierId: tier.id };
    } catch (err) {
      if (signal && signal.aborted) throw new Error('Download cancelled');
      lastErr = err;
    }
  }

  throw new Error(formatHlsFailureMessage(lastErr, triedPageSession));
}

function formatVariantLabel({ resolution = '', bandwidth = 0, frameRate = 0, name = '' }) {
  const hMatch = String(resolution || '').match(/x(\d+)/i);
  const height = hMatch ? parseInt(hMatch[1], 10) : 0;

  let resLabel = '';
  if (height >= 2160) resLabel = '4K (2160p)';
  else if (height >= 1440) resLabel = '1440p QHD';
  else if (height >= 1080) resLabel = '1080p Full HD';
  else if (height >= 720) resLabel = '720p HD';
  else if (height >= 480) resLabel = `${height}p SD`;
  else if (height > 0) resLabel = `${height}p`;
  else if (name) resLabel = name;
  else if (bandwidth > 0) resLabel = `${Math.round(bandwidth / 1000)} Kbps`;
  else resLabel = 'HLS Stream';

  const fps = Math.round(Number(frameRate) || 0);
  const fpsSuffix = fps >= 50 ? ` ${fps}fps` : '';

  let bitrateText = '';
  if (bandwidth >= 1_000_000) {
    bitrateText = `${(bandwidth / 1_000_000).toFixed(1)} Mbps`;
  } else if (bandwidth > 0) {
    bitrateText = `${Math.round(bandwidth / 1000)} Kbps`;
  }

  const label = bitrateText
    ? `${resLabel}${fpsSuffix} • ${bitrateText}`
    : `${resLabel}${fpsSuffix}`;

  const shortTag = height >= 2160
    ? '2160p'
    : (height > 0 ? `${height}p` : (bitrateText ? bitrateText.replace(/\s+/g, '') : 'HLS'));

  return { height, resLabel: `${resLabel}${fpsSuffix}`, bitrateText, label, shortTag };
}

function parseMasterPlaylist(text, baseUrl) {
  const lines = String(text || '').split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
  const variants = [];
  const seenUrls = new Set();

  for (let i = 0; i < lines.length; i++) {
    if (lines[i].startsWith('#EXT-X-STREAM-INF:')) {
      const attrs = parseAttributes(lines[i].slice('#EXT-X-STREAM-INF:'.length));
      // Look ahead for the next non-comment URI line
      let nextUri = '';
      for (let j = i + 1; j < lines.length; j++) {
        if (!lines[j].startsWith('#')) {
          nextUri = lines[j];
          i = j;
          break;
        }
        if (lines[j].startsWith('#EXT-X-STREAM-INF:')) break;
      }
      if (nextUri) {
        const resolvedUrl = resolveRelativeUrl(nextUri, baseUrl);
        if (seenUrls.has(resolvedUrl)) continue;
        seenUrls.add(resolvedUrl);

        const bandwidth = parseInt(attrs['AVERAGE-BANDWIDTH'] || attrs.BANDWIDTH || '0', 10) || 0;
        const resolution = attrs.RESOLUTION || '';
        const frameRate = parseFloat(attrs['FRAME-RATE'] || '0') || 0;
        const codecs = attrs.CODECS || '';
        const name = attrs.NAME || '';
        const fmt = formatVariantLabel({ resolution, bandwidth, frameRate, name });

        variants.push({
          bandwidth,
          resolution,
          frameRate,
          codecs,
          height: fmt.height,
          resLabel: fmt.resLabel,
          bitrateText: fmt.bitrateText,
          label: fmt.label,
          shortTag: fmt.shortTag,
          url: resolvedUrl
        });
      }
    }
  }

  variants.sort((a, b) => (b.height - a.height) || (b.bandwidth - a.bandwidth));
  return variants;
}

function parseMediaPlaylist(text, baseUrl) {
  const lines = String(text || '').split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
  let mediaSequence = 0;
  let initSegmentUrl = null;
  let currentKey = null; // { method, uri, ivHex }
  const segments = [];
  let seqOffset = 0;
  let totalDurationSec = 0;

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (line.startsWith('#EXT-X-MEDIA-SEQUENCE:')) {
      mediaSequence = parseInt(line.split(':')[1], 10) || 0;
    } else if (line.startsWith('#EXTINF:')) {
      const dur = parseFloat(line.slice('#EXTINF:'.length).split(',')[0]);
      if (Number.isFinite(dur) && dur > 0) totalDurationSec += dur;
    } else if (line.startsWith('#EXT-X-MAP:')) {
      const attrs = parseAttributes(line.slice('#EXT-X-MAP:'.length));
      if (attrs.URI) {
        initSegmentUrl = resolveRelativeUrl(attrs.URI, baseUrl);
      }
    } else if (line.startsWith('#EXT-X-KEY:')) {
      const attrs = parseAttributes(line.slice('#EXT-X-KEY:'.length));
      const method = (attrs.METHOD || 'NONE').toUpperCase();
      if (method === 'NONE') {
        currentKey = null;
      } else if (method === 'AES-128' && attrs.URI) {
        currentKey = {
          method: 'AES-128',
          uri: resolveRelativeUrl(attrs.URI, baseUrl),
          ivHex: attrs.IV ? attrs.IV.replace(/^0x/i, '') : null
        };
      } else {
        throw new Error(`This stream uses DRM encryption (${method}) and cannot be downloaded.`);
      }
    } else if (!line.startsWith('#')) {
      segments.push({
        url: resolveRelativeUrl(line, baseUrl),
        sequence: mediaSequence + seqOffset++,
        key: currentKey ? { ...currentKey } : null
      });
    }
  }

  return { initSegmentUrl, segments, totalDurationSec };
}

function ivForSequence(seq, ivHex) {
  if (ivHex) {
    const padded = ivHex.padStart(32, '0').slice(-32);
    return Buffer.from(padded, 'hex');
  }
  const iv = Buffer.alloc(16, 0);
  iv.writeUInt32BE(Math.floor(seq / 0x100000000), 8);
  iv.writeUInt32BE(seq >>> 0, 12);
  return iv;
}

async function downloadHlsStream({
  ses,
  webContents = null,
  url,
  selectedVariantUrl = '',
  qualityLabel = '',
  referer = '',
  origin = '',
  capturedHeaders = {},
  pageUrl = '',
  saveDir,
  baseName,
  uniqueDestPath,
  onProgress,
  onStatus,
  signal
}) {
  const startUrl = isHttpUrl(selectedVariantUrl) ? selectedVariantUrl : url;
  if (typeof onStatus === 'function') onStatus('Fetching HLS playlist...');

  const initial = await fetchResilientPlaylist({
    ses,
    webContents,
    url: startUrl,
    referer,
    origin,
    capturedHeaders,
    pageUrl,
    signal,
    onStatus
  });

  let text = initial.text;
  let finalUrl = initial.finalUrl;
  let preferredTierId = initial.tierId;
  let resolvedQualityTag = String(qualityLabel || '').trim();

  // Resolve master playlist -> highest-quality variant (if not already pointing at a media playlist)
  if (text.includes('#EXT-X-STREAM-INF:')) {
    const variants = parseMasterPlaylist(text, finalUrl);
    if (!variants.length) throw new Error('No playable video renditions found in master M3U8 playlist.');
    const chosen = variants[0];
    if (!resolvedQualityTag && chosen.shortTag) {
      resolvedQualityTag = chosen.shortTag;
    }
    if (typeof onStatus === 'function') {
      onStatus(`Loading ${chosen.resLabel || 'best'} stream playlist...`);
    }
    const resolved = await fetchResilientPlaylist({
      ses,
      webContents,
      url: chosen.url,
      referer,
      origin,
      capturedHeaders,
      pageUrl,
      preferredTierId,
      signal,
      onStatus
    });
    text = resolved.text;
    finalUrl = resolved.finalUrl;
    preferredTierId = resolved.tierId;
  }

  const { initSegmentUrl, segments } = parseMediaPlaylist(text, finalUrl);
  if (!segments.length) {
    throw new Error('No media segments found in M3U8 playlist.');
  }

  // Use .mp4 for fMP4 (init segment or .m4s) streams, .ts for MPEG-TS streams
  const isFmp4 = Boolean(initSegmentUrl) || /\.m4s(\?|$)/i.test(segments[0].url);
  const ext = isFmp4 ? '.mp4' : '.ts';
  const outMime = isFmp4 ? 'video/mp4' : 'video/mp2t';
  const cleanTag = resolvedQualityTag
    .replace(/[<>:"/\\|?*\x00-\x1f]/g, '')
    .replace(/\s*•.*$/, '')
    .trim();
  const taggedBase = (cleanTag && !/auto|adaptive/i.test(cleanTag) && !baseName.toLowerCase().includes(cleanTag.toLowerCase()))
    ? `${baseName} [${cleanTag}]`
    : baseName;
  const savePath = uniqueDestPath(saveDir, `${taggedBase}${ext}`);

  const keyCache = new Map();
  async function getKeyBytes(keyUri) {
    if (keyCache.has(keyUri)) return keyCache.get(keyUri);
    const { buffer: keyBuf, tierId } = await fetchResilientBuffer({
      ses,
      webContents,
      url: keyUri,
      referer,
      origin,
      capturedHeaders,
      pageUrl,
      preferredTierId,
      signal,
      expectNonHtml: false
    });
    preferredTierId = tierId;
    if (keyBuf.length !== 16) {
      throw new Error(`Invalid AES-128 HLS decryption key length (${keyBuf.length} bytes).`);
    }
    keyCache.set(keyUri, keyBuf);
    return keyBuf;
  }

  async function fetchSegmentWithRetry(segUrl) {
    let lastErr = null;
    for (let attempt = 0; attempt < 2; attempt++) {
      if (signal && signal.aborted) throw new Error('Download cancelled');
      try {
        const res = await fetchResilientBuffer({
          ses,
          webContents,
          url: segUrl,
          referer,
          origin,
          capturedHeaders,
          pageUrl,
          preferredTierId,
          signal,
          expectNonHtml: true
        });
        preferredTierId = res.tierId;
        return res.buffer;
      } catch (err) {
        if (signal && signal.aborted) throw new Error('Download cancelled');
        lastErr = err;
        await new Promise((r) => setTimeout(r, 300 * (attempt + 1)));
      }
    }
    throw lastErr;
  }

  const outStream = fs.createWriteStream(savePath);
  let receivedBytes = 0;

  const writeBuffer = (buf) =>
    new Promise((resolve, reject) => {
      receivedBytes += buf.length;
      if (outStream.write(buf)) resolve();
      else outStream.once('drain', resolve);
      outStream.once('error', reject);
    });

  try {
    if (initSegmentUrl) {
      if (signal && signal.aborted) throw new Error('Download cancelled');
      if (typeof onStatus === 'function') onStatus('Downloading MP4 init header...');
      const initBuf = await fetchSegmentWithRetry(initSegmentUrl);
      await writeBuffer(initBuf);
    }

    // Fetch segments in ordered batches of 4 for fast downloads while preserving exact playback order
    const BATCH_SIZE = 4;
    for (let i = 0; i < segments.length; i += BATCH_SIZE) {
      if (signal && signal.aborted) throw new Error('Download cancelled');
      const batch = segments.slice(i, i + BATCH_SIZE);
      const buffers = await Promise.all(
        batch.map(async (seg) => {
          let data = await fetchSegmentWithRetry(seg.url);
          if (seg.key && seg.key.method === 'AES-128') {
            const keyBytes = await getKeyBytes(seg.key.uri);
            const iv = ivForSequence(seg.sequence, seg.key.ivHex);
            const decipher = crypto.createDecipheriv('aes-128-cbc', keyBytes, iv);
            data = Buffer.concat([decipher.update(data), decipher.final()]);
          }
          return data;
        })
      );

      for (const buf of buffers) {
        await writeBuffer(buf);
      }

      if (onProgress) {
        const doneCount = Math.min(i + batch.length, segments.length);
        const estimatedTotal = Math.round((receivedBytes / doneCount) * segments.length);
        onProgress({
          receivedBytes,
          totalBytes: estimatedTotal,
          segmentsDone: doneCount,
          segmentsTotal: segments.length,
          tierId: preferredTierId
        });
      }
    }

    await new Promise((resolve, reject) => {
      outStream.end((err) => (err ? reject(err) : resolve()));
    });

    return {
      filePath: savePath,
      fileUrl: pathToFileURL(savePath).href,
      filename: path.basename(savePath),
      mimeType: outMime,
      receivedBytes,
      qualityTag: cleanTag || ''
    };
  } catch (err) {
    try { outStream.destroy(); } catch {}
    try { if (fs.existsSync(savePath)) fs.unlinkSync(savePath); } catch {}
    throw err;
  }
}

async function downloadDirectStream({
  ses,
  webContents = null,
  url,
  referer = '',
  origin = '',
  capturedHeaders = {},
  pageUrl = '',
  savePath,
  onProgress,
  signal
}) {
  const profiles = buildHeaderProfiles(ses, { referer, origin, capturedHeaders, pageUrl });
  let response = null;
  let lastStatus = 0;

  for (const profile of profiles) {
    if (signal && signal.aborted) throw new Error('Download cancelled');
    try {
      const candidate = await ses.fetch(url, { headers: profile.headers, redirect: 'follow', signal });
      if (candidate.ok) {
        response = candidate;
        break;
      }
      lastStatus = candidate.status;
    } catch (err) {
      if (signal && signal.aborted) throw new Error('Download cancelled');
    }
  }

  if (!response) {
    // Final fallback via page session for small/medium direct media when CDN blocks session fetch
    if (canUsePageWebContents(webContents)) {
      const pageRes = await fetchViaPageSession(webContents, url, { asBinary: true, capturedHeaders, timeoutMs: 30000 });
      fs.writeFileSync(savePath, pageRes.buffer);
      if (onProgress) {
        onProgress({ receivedBytes: pageRes.buffer.length, totalBytes: pageRes.buffer.length });
      }
      return {
        filePath: savePath,
        fileUrl: pathToFileURL(savePath).href,
        filename: path.basename(savePath),
        mimeType: (pageRes.contentType || 'video/mp4').split(';')[0].trim(),
        receivedBytes: pageRes.buffer.length
      };
    }
    throw new Error(`HTTP ${lastStatus || 'network error'} while downloading stream.`);
  }

  const contentType = response.headers.get('content-type') || 'video/mp4';
  const totalBytes = parseInt(response.headers.get('content-length') || '0', 10) || 0;
  const outStream = fs.createWriteStream(savePath);
  let receivedBytes = 0;
  let lastEmit = 0;

  try {
    if (response.body && typeof response.body.getReader === 'function') {
      const reader = response.body.getReader();
      while (true) {
        if (signal && signal.aborted) {
          try { await reader.cancel(); } catch {}
          throw new Error('Download cancelled');
        }
        const { done, value } = await reader.read();
        if (done) break;
        const buf = Buffer.from(value);
        receivedBytes += buf.length;
        if (!outStream.write(buf)) {
          await new Promise((resolve, reject) => {
            outStream.once('drain', resolve);
            outStream.once('error', reject);
          });
        }
        const now = Date.now();
        if (onProgress && now - lastEmit >= 200) {
          lastEmit = now;
          onProgress({ receivedBytes, totalBytes });
        }
      }
    } else {
      const buf = Buffer.from(await response.arrayBuffer());
      receivedBytes = buf.length;
      outStream.write(buf);
    }

    await new Promise((resolve, reject) => {
      outStream.end((err) => (err ? reject(err) : resolve()));
    });

    return {
      filePath: savePath,
      fileUrl: pathToFileURL(savePath).href,
      filename: path.basename(savePath),
      mimeType: contentType.split(';')[0].trim(),
      receivedBytes
    };
  } catch (err) {
    try { outStream.destroy(); } catch {}
    try { if (fs.existsSync(savePath)) fs.unlinkSync(savePath); } catch {}
    throw err;
  }
}

async function probeStreamMetadata({
  ses,
  webContents = null,
  url,
  referer = '',
  origin = '',
  capturedHeaders = {},
  pageUrl = '',
  pageTitle = ''
}) {
  const profiles = buildHeaderProfiles(ses, { referer, origin, capturedHeaders, pageUrl });
  const primaryHeaders = profiles[0] ? profiles[0].headers : buildFetchHeaders(ses, referer, origin, capturedHeaders);
  let mimeType = '';
  let contentLength = 0;
  let disposition = '';
  let finalUrl = url;

  const ac = new AbortController();
  const timeout = setTimeout(() => ac.abort(), 10000);
  try {
    let res = null;
    if (!isM3u8UrlOrMime(url, '')) {
      try {
        res = await ses.fetch(url, { method: 'HEAD', headers: primaryHeaders, redirect: 'follow', signal: ac.signal });
      } catch {}

      if (!res || !res.ok || (!res.headers.get('content-length') && !isM3u8UrlOrMime(url, res.headers.get('content-type') || ''))) {
        try {
          const rangeRes = await ses.fetch(url, {
            method: 'GET',
            headers: { ...primaryHeaders, Range: 'bytes=0-0' },
            redirect: 'follow',
            signal: ac.signal
          });
          if (rangeRes && (rangeRes.ok || rangeRes.status === 206)) {
            res = rangeRes;
          }
        } catch {}
      }

      if (res) {
        finalUrl = res.url || url;
        mimeType = (res.headers.get('content-type') || '').split(';')[0].trim().toLowerCase();
        disposition = res.headers.get('content-disposition') || '';
        const rangeHdr = res.headers.get('content-range') || '';
        const rangeMatch = rangeHdr.match(/\/(\d+)$/);
        const cl = parseInt(res.headers.get('content-length') || '0', 10) || 0;
        contentLength = rangeMatch ? (parseInt(rangeMatch[1], 10) || cl) : cl;
      }
    }

    const format = classifyStreamFormat(finalUrl, mimeType);
    const fileName = deriveCleanFileName(finalUrl, format, disposition, pageTitle);
    let quality = inferQualityHint(finalUrl, mimeType);
    let variants = [];
    let isMaster = false;
    let probeError = '';

    if (format === 'm3u8') {
      try {
        const playlistRes = await fetchResilientPlaylist({
          ses,
          webContents,
          url: finalUrl,
          referer,
          origin,
          capturedHeaders,
          pageUrl,
          signal: ac.signal
        });
        finalUrl = playlistRes.finalUrl || finalUrl;
        if (playlistRes.text && playlistRes.text.includes('#EXT-X-STREAM-INF:')) {
          isMaster = true;
          variants = parseMasterPlaylist(playlistRes.text, finalUrl);
          if (variants.length > 0) {
            quality = variants[0].resLabel || variants[0].label.split('•')[0].trim();
          }
        }
      } catch (err) {
        probeError = String((err && err.message) || '');
      }
    }

    return {
      url,
      finalUrl,
      format,
      mimeType: mimeType || (format === 'm3u8' ? 'application/vnd.apple.mpegurl' : (format === 'audio' ? 'audio/mpeg' : 'video/mp4')),
      fileName,
      contentLength,
      quality,
      isAudio: format === 'audio' || mimeType.startsWith('audio/'),
      isMaster,
      variants,
      probeError
    };
  } finally {
    clearTimeout(timeout);
  }
}

module.exports = {
  createMediaInterceptor,
  isM3u8UrlOrMime,
  classifyStreamFormat,
  inferQualityHint,
  deriveCleanFileName,
  buildHeaderProfiles,
  isLikelyHtmlPayload,
  probeStreamMetadata,
  parseMasterPlaylist,
  parseMediaPlaylist,
  downloadHlsStream,
  downloadDirectStream
};
