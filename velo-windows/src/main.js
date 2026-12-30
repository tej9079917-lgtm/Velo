'use strict';

const {
  app,
  BrowserWindow,
  ipcMain,
  dialog,
  shell,
  clipboard,
  session,
  nativeImage,
  webContents,
  Notification,
  screen,
  powerMonitor
} = require('electron');
const path = require('path');
const fs = require('fs');
const os = require('os');
const crypto = require('crypto');
const https = require('https');
const { pathToFileURL } = require('url');
const cryptoEngine = require('./crypto-engine');
const mediaInterceptorLib = require('./media-interceptor');
const windowsHello = require('./windows-hello');
const { createVpnManager } = require('./vpn-manager');
const googleAuthCompat = require('./google-auth-compat');
const passwordAuditor = require('./password-auditor');
const privacyShieldLib = require('./privacy-shield');
const updateChecker = require('./update-checker');
const { createSystemTelemetry } = require('./system-telemetry');
const appPkg = require('../package.json');
const systemTelemetry = createSystemTelemetry();

// Ensure single instance on Windows so double-clicking PDFs/MP4s/Images opens in existing Velo window
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
}

// Prevent Chromium from exposing navigator.webdriver / automation markers to Google BotGuard
app.commandLine.appendSwitch('disable-blink-features', 'AutomationControlled');

// Present a genuine modern Google Chrome Desktop identity across all websites (including Google Sign-In)
function buildChromeIdentity() {
  const rawVer = (process.versions && process.versions.chrome) ? String(process.versions.chrome) : '131.0.0.0';
  const major = rawVer.split('.')[0] || '131';
  const ua = `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${rawVer} Safari/537.36`;
  return {
    ua,
    chromeVersion: rawVer,
    majorVersion: major,
    secChUa: `"Chromium";v="${major}", "Google Chrome";v="${major}", "Not?A_Brand";v="99"`,
    secChUaFullVersionList: `"Chromium";v="${rawVer}", "Google Chrome";v="${rawVer}", "Not?A_Brand";v="99.0.0.0"`,
    secChUaPlatformVersion: '"15.0.0"'
  };
}
const CHROME_IDENTITY = buildChromeIdentity();
app.userAgentFallback = CHROME_IDENTITY.ua;

const SUPPORTED_MEDIA_EXTS = new Set([
  '.pdf', '.mp4', '.webm', '.mkv', '.mov', '.avi', '.m4v',
  '.mp3', '.wav', '.ogg', '.m4a', '.flac',
  '.jpg', '.jpeg', '.png', '.webp', '.gif', '.bmp'
]);

let mainWindow = null;
let pipWindow = null;
let googleAuthWindow = null;
let isAppQuitting = false;
let isMainWindowClosing = false;
let pendingPipPayload = null;
let pendingLaunchTargets = [];
let adBlockEnabled = true;
let notificationsEnabled = true;
let totalBlockedCount = 0;
let privacyShield = null;
let vaultAutoLockMinutes = 5;
let vaultLockOnBackground = true;
let pwAutoLockRemainingSec = 0;
let pwAutoLockTimer = null;
let pwLockReason = 'none';

// In-memory cryptographic session key (never written to disk)
let passwordMasterKey = null;
const pwHibpBreachCache = new Map();
let clipboardClearTimer = null;
let lastCopiedSecret = null;
let activeSpeedTestAbort = null;
const activeDownloadHandles = new Map();

// --- File Paths ---
function userDataPath(...parts) {
  return path.join(app.getPath('userData'), ...parts);
}

function getDownloadsDir() {
  const dir = path.join(app.getPath('downloads'), 'Velo');
  fs.mkdirSync(dir, { recursive: true });
  return dir;
}

function readJsonSafe(filePath, fallback) {
  try {
    if (!fs.existsSync(filePath)) return fallback;
    return JSON.parse(fs.readFileSync(filePath, 'utf8'));
  } catch {
    return fallback;
  }
}

function writeJsonAtomic(filePath, data) {
  const tmpPath = `${filePath}.${crypto.randomBytes(4).toString('hex')}.tmp`;
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(tmpPath, JSON.stringify(data, null, 2), 'utf8');
  fs.renameSync(tmpPath, filePath);
}

function safeSendToWindow(win, channel, payload) {
  if (!win || win.isDestroyed()) return false;
  try {
    const wc = win.webContents;
    if (!wc || wc.isDestroyed()) return false;
    wc.send(channel, payload);
    return true;
  } catch {
    return false;
  }
}

function sendToRenderer(channel, payload) {
  if (isAppQuitting || isMainWindowClosing) return;
  safeSendToWindow(mainWindow, channel, payload);
}

function getDialogParent() {
  return (mainWindow && !mainWindow.isDestroyed()) ? mainWindow : undefined;
}

function sanitizeFilename(name, fallback = 'download') {
  const cleaned = String(name || fallback)
    .replace(/[<>:"/\\|?*\x00-\x1f]/g, '_')
    .replace(/\s+/g, ' ')
    .trim();
  return cleaned.slice(0, 140) || fallback;
}

function uniqueDestPath(dir, filename) {
  const parsed = path.parse(sanitizeFilename(filename));
  let candidate = path.join(dir, `${parsed.name}${parsed.ext}`);
  let idx = 1;
  while (fs.existsSync(candidate)) {
    candidate = path.join(dir, `${parsed.name} (${idx++})${parsed.ext}`);
  }
  return candidate;
}

const ALL_VIDEO_EXTENSIONS = [
  'mp4', 'm4v', 'm4p', 'mov', 'qt', 'mkv', 'webm', 'avi',
  'wmv', 'asf', 'mpg', 'mpeg', 'm2v', 'mts', 'm2ts', 'ts', 'vob',
  'mxf', 'flv', 'f4v', 'swf', '3gp', '3g2', 'ogv', 'rm', 'amv', 'yuv',
  'm3u8', 'mpd'
];
const ALL_VIDEO_EXT_RE = new RegExp(`\\.(${ALL_VIDEO_EXTENSIONS.join('|')})$`, 'i');

function classifyMediaType(filePathOrMime) {
  const lower = String(filePathOrMime || '').toLowerCase();
  if (lower.includes('pdf') || lower.endsWith('.pdf')) return 'pdf';
  if (
    lower.startsWith('video/') ||
    lower === 'application/mxf' ||
    lower === 'application/vnd.rn-realmedia' ||
    lower === 'application/x-shockwave-flash' ||
    lower === 'application/vnd.ms-asf' ||
    lower === 'application/vnd.apple.mpegurl' ||
    lower === 'application/x-mpegurl' ||
    lower === 'application/dash+xml' ||
    ALL_VIDEO_EXT_RE.test(lower)
  ) return 'video';
  if (
    lower.startsWith('audio/') ||
    /\.(mp3|wav|ogg|m4a|flac|aac|opus)$/.test(lower)
  ) return 'audio';
  if (
    lower.startsWith('image/') ||
    /\.(jpg|jpeg|png|webp|gif|bmp|svg|avif)$/.test(lower)
  ) return 'image';
  return 'file';
}

function mimeFromExt(filePath) {
  const ext = path.extname(String(filePath || '')).toLowerCase();
  const map = {
    '.pdf': 'application/pdf',
    '.mp4': 'video/mp4',
    '.m4v': 'video/x-m4v',
    '.m4p': 'video/mp4',
    '.mov': 'video/quicktime',
    '.qt': 'video/quicktime',
    '.mkv': 'video/x-matroska',
    '.webm': 'video/webm',
    '.avi': 'video/x-msvideo',
    '.wmv': 'video/x-ms-wmv',
    '.asf': 'video/x-ms-asf',
    '.mpg': 'video/mpeg',
    '.mpeg': 'video/mpeg',
    '.m2v': 'video/mpeg',
    '.mts': 'video/mp2t',
    '.m2ts': 'video/mp2t',
    '.ts': 'video/mp2t',
    '.vob': 'video/mpeg',
    '.mxf': 'application/mxf',
    '.flv': 'video/x-flv',
    '.f4v': 'video/x-f4v',
    '.swf': 'application/x-shockwave-flash',
    '.3gp': 'video/3gpp',
    '.3g2': 'video/3gpp2',
    '.ogv': 'video/ogg',
    '.rm': 'application/vnd.rn-realmedia',
    '.amv': 'video/x-amv',
    '.yuv': 'video/x-raw-yuv',
    '.m3u8': 'application/vnd.apple.mpegurl',
    '.mpd': 'application/dash+xml',
    '.mp3': 'audio/mpeg',
    '.wav': 'audio/wav',
    '.ogg': 'audio/ogg',
    '.m4a': 'audio/mp4',
    '.flac': 'audio/flac',
    '.aac': 'audio/aac',
    '.opus': 'audio/opus',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.png': 'image/png',
    '.webp': 'image/webp',
    '.gif': 'image/gif'
  };
  return map[ext] || 'application/octet-stream';
}

// --- Downloads Store ---
const DOWNLOADS_DB_PATH = () => userDataPath('velo-downloads.json');
const STATE_DB_PATH = () => userDataPath('velo-state.json');
const PW_VAULT_PATH = () => userDataPath('velo-password-vault.json');
const SHIELD_DB_PATH = () => userDataPath('velo-shield.json');

function loadDownloads() {
  return readJsonSafe(DOWNLOADS_DB_PATH(), []);
}

function upsertDownloadRecord(record) {
  const list = loadDownloads();
  const idx = list.findIndex((item) => item.id === record.id);
  if (idx >= 0) {
    list[idx] = { ...list[idx], ...record };
  } else {
    list.unshift(record);
  }
  const trimmed = list.slice(0, 200);
  writeJsonAtomic(DOWNLOADS_DB_PATH(), trimmed);
  sendToRenderer('velo:download-updated', record);
  return record;
}

function formatBytesBrief(bytes) {
  const n = Number(bytes) || 0;
  if (n >= 1024 * 1024 * 1024) return `${(n / (1024 * 1024 * 1024)).toFixed(2)} GB`;
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  if (n >= 1024) return `${Math.max(1, Math.round(n / 1024))} KB`;
  return `${n} B`;
}

function showDownloadCompleteNotification(record) {
  if (!notificationsEnabled || !record || record.state !== 'completed') return;
  try {
    if (!Notification.isSupported()) return;
    const sizeText = formatBytesBrief(record.receivedBytes || record.totalBytes);
    const notif = new Notification({
      title: 'Download Complete — Velo Browser',
      body: `${record.filename} (${sizeText}) • Click to open in Velo`,
      silent: false
    });
    notif.on('click', () => {
      if (mainWindow && !mainWindow.isDestroyed()) {
        if (mainWindow.isMinimized()) mainWindow.restore();
        mainWindow.focus();
      }
      sendToRenderer('velo:open-external-target', {
        kind: 'file',
        filePath: record.filePath,
        fileUrl: record.fileUrl,
        filename: record.filename,
        mimeType: record.mimeType,
        mediaType: record.mediaType
      });
    });
    notif.show();
  } catch {}
}

// --- Session Ad-Blocker, Media Stream Interceptor & Download Hook ---
function normalizeChromeRequestHeaders(details, headers) {
  const chromeHeaders = googleAuthCompat.rewriteRequestHeadersForAuthAndChrome(details, headers, CHROME_IDENTITY);
  return privacyShield
    ? privacyShield.applyPrivacyHeaders(chromeHeaders, details && details.url)
    : chromeHeaders;
}

const hookedSessions = new WeakSet();
const trackedSessions = new Set();
let vpnManager = null;
const mediaInterceptor = mediaInterceptorLib.createMediaInterceptor({
  onStreamsChanged: (wcId, streams) => {
    sendToRenderer('velo:streams-updated', { webContentsId: wcId, streams });
  },
  transformRequestHeaders: normalizeChromeRequestHeaders,
  getTabContext: (wcId) => {
    try {
      const target = webContents.fromId(Number(wcId));
      if (target && !target.isDestroyed()) {
        return {
          title: String(target.getTitle() || ''),
          url: String(target.getURL() || '')
        };
      }
    } catch {}
    return null;
  }
});

const ALLOWED_WEB_PERMISSIONS = new Set([
  'notifications',
  'media',
  'mediaKeySystem',
  'clipboard-read',
  'clipboard-sanitized-write',
  'fullscreen',
  'pointerLock'
]);

function attachSessionHooks(ses) {
  if (!ses || hookedSessions.has(ses)) return;
  hookedSessions.add(ses);
  trackedSessions.add(ses);
  if (vpnManager) {
    vpnManager.applyCurrentProxyToSession(ses);
  }

  // Enforce clean Google Chrome UA on the session (eliminates Electron/x.x rejection on WhatsApp Web)
  try {
    ses.setUserAgent(CHROME_IDENTITY.ua);
  } catch {}

  // Allow modern web-app permissions (WhatsApp Web notifications, mic/camera calls, clipboard) on HTTPS
  try {
    ses.setPermissionRequestHandler((wc, permission, callback) => {
      const url = (wc && !wc.isDestroyed()) ? String(wc.getURL() || '') : '';
      const isHttps = url.startsWith('https://') || url.startsWith('file://');
      callback(isHttps && ALLOWED_WEB_PERMISSIONS.has(permission));
    });
  } catch {}

  // Network-level M3U8/MP4/Audio stream interceptor (+ clean Chrome User-Agent & Client Hints)
  mediaInterceptor.attachToSession(ses);

  // EasyList Privacy Shield: HTTPS-Only upgrade, tracking query stripping, and ad/tracker blocking
  ses.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*'] }, (details, callback) => {
    if (!privacyShield || !adBlockEnabled) {
      return callback({ cancel: false });
    }
    try {
      const targetWc = details.webContentsId ? webContents.fromId(Number(details.webContentsId)) : null;
      const pageUrl = (targetWc && !targetWc.isDestroyed()) ? String(targetWc.getURL() || '') : '';

      if (details.resourceType === 'mainFrame') {
        const upgraded = privacyShield.maybeUpgradeHttps(details.url);
        if (upgraded && upgraded !== details.url) {
          return callback({ redirectURL: upgraded });
        }
        const cleaned = privacyShield.rewriteTrackingUrl(details.url);
        if (cleaned && cleaned.url && cleaned.url !== details.url) {
          privacyShield.recordTabBlock(details.webContentsId, privacyShieldLib.normalizeHost(details.url), 'tracking-param');
          return callback({ redirectURL: cleaned.url });
        }
      }

      const verdict = privacyShield.shouldBlockRequest({
        url: details.url,
        referrer: details.referrer || '',
        pageUrl,
        resourceType: details.resourceType || ''
      });
      if (verdict.blocked) {
        privacyShield.recordTabBlock(details.webContentsId, verdict.host, verdict.reason || 'tracker');
        return callback({ cancel: true });
      }
    } catch {}
    callback({ cancel: false });
  });

  // Native Chromium Download Interceptor -> saves directly into Downloads/Velo
  ses.on('will-download', (_event, item) => {
    const id = crypto.randomUUID();
    const downloadsDir = getDownloadsDir();
    const rawName = item.getFilename() || 'download';
    const savePath = uniqueDestPath(downloadsDir, rawName);
    item.setSavePath(savePath);

    const record = {
      id,
      filename: path.basename(savePath),
      filePath: savePath,
      fileUrl: pathToFileURL(savePath).href,
      url: item.getURL(),
      mimeType: item.getMimeType() || mimeFromExt(savePath),
      mediaType: classifyMediaType(item.getMimeType() || savePath),
      receivedBytes: 0,
      totalBytes: item.getTotalBytes(),
      state: 'in-progress',
      createdAt: Date.now()
    };
    upsertDownloadRecord(record);
    activeDownloadHandles.set(id, {
      cancel: () => {
        try { item.cancel(); } catch {}
      }
    });

    item.on('updated', (_e, state) => {
      upsertDownloadRecord({
        ...record,
        receivedBytes: item.getReceivedBytes(),
        totalBytes: item.getTotalBytes(),
        state: state === 'interrupted' ? 'interrupted' : 'in-progress'
      });
    });

    item.once('done', (_e, state) => {
      activeDownloadHandles.delete(id);
      let finalSize = item.getReceivedBytes();
      try {
        if (fs.existsSync(savePath)) {
          finalSize = fs.statSync(savePath).size;
        }
      } catch {}
      const doneRec = upsertDownloadRecord({
        ...record,
        receivedBytes: finalSize,
        totalBytes: finalSize || item.getTotalBytes(),
        state: state === 'completed' ? 'completed' : state
      });
      if (state === 'completed') {
        showDownloadCompleteNotification(doneRec);
      }
    });
  });
}

// --- Parse CLI Args for Windows File Associations ---
function extractTargetsFromArgv(argv) {
  const targets = [];
  for (const arg of argv.slice(1)) {
    if (!arg || arg.startsWith('-')) continue;
    if (/^https?:\/\//i.test(arg)) {
      targets.push({ kind: 'url', value: arg });
      continue;
    }
    try {
      const resolved = path.resolve(arg);
      if (fs.existsSync(resolved) && fs.statSync(resolved).isFile()) {
        const ext = path.extname(resolved).toLowerCase();
        if (SUPPORTED_MEDIA_EXTS.has(ext)) {
          targets.push({
            kind: 'file',
            filePath: resolved,
            fileUrl: pathToFileURL(resolved).href,
            filename: path.basename(resolved),
            mimeType: mimeFromExt(resolved),
            mediaType: classifyMediaType(resolved)
          });
        }
      }
    } catch {}
  }
  return targets;
}

// --- Create Main Browser Window ---
function createMainWindow() {
  const iconCandidate = path.join(__dirname, '..', 'build', 'icon.png');
  const savedCfg = readJsonSafe(STATE_DB_PATH(), {});
  const initialTheme = savedCfg.aethelThemeActivatedV1 ? (savedCfg.theme || 'aethel') : 'aethel';
  const startupBg = initialTheme === 'light' ? '#F8FAFC' : initialTheme === 'dark' ? '#090D16' : '#EFE4CE';
  const winOpts = {
    width: 1360,
    height: 860,
    minWidth: 960,
    minHeight: 620,
    backgroundColor: startupBg,
    title: 'Velo Browser',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      webviewTag: true,
      sandbox: false
    }
  };
  if (fs.existsSync(iconCandidate)) {
    winOpts.icon = iconCandidate;
  }

  isMainWindowClosing = false;
  mainWindow = new BrowserWindow(winOpts);
  mainWindow.loadFile(path.join(__dirname, 'renderer', 'index.html'));

  // Prevent main shell from navigating away from Velo UI
  mainWindow.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith('file://')) {
      event.preventDefault();
    }
  });

  // Ensure every attached <webview> uses authentic Chrome UA + isolated password autofill preload
  mainWindow.webContents.on('will-attach-webview', (_event, webPreferences, params) => {
    webPreferences.preload = path.join(__dirname, 'webview-autofill-preload.js');
    webPreferences.contextIsolation = true;
    webPreferences.nodeIntegration = false;
    if (!params.useragent || /electron\/|velo-browser/i.test(String(params.useragent))) {
      params.useragent = CHROME_IDENTITY.ua;
    }
  });

  mainWindow.webContents.on('did-finish-load', () => {
    if (pendingLaunchTargets.length > 0) {
      for (const target of pendingLaunchTargets) {
        sendToRenderer('velo:open-external-target', target);
      }
      pendingLaunchTargets = [];
    }
  });

  // Auto-lock sensitive vaults & trigger auto-PiP when main window is minimized
  mainWindow.on('minimize', () => {
    lockSensitiveVaultsOnBackground('minimize');
    sendToRenderer('velo:window-minimized', {});
  });

  mainWindow.on('close', () => {
    isMainWindowClosing = true;
  });

  mainWindow.on('closed', () => {
    isMainWindowClosing = true;
    lockAllSensitiveVaults('window-closed');
    if (googleAuthWindow && !googleAuthWindow.isDestroyed()) {
      try { googleAuthWindow.close(); } catch {}
    }
    googleAuthWindow = null;
    if (pipWindow && !pipWindow.isDestroyed()) {
      try { pipWindow.close(); } catch {}
    }
    pipWindow = null;
    mainWindow = null;
  });
}

// --- Dedicated Sandboxed Native OAuth Window (Shares Active Tab Session Cookies) ---
function openGoogleAuthPopupWindow({
  url,
  fallbackUrl = '',
  originatingUrl = '',
  sourceWebContents = null,
  isPrivate = false
} = {}) {
  const startUrl = googleAuthCompat.resolveGoogleAuthStartUrl(url, fallbackUrl, originatingUrl);
  if (!googleAuthCompat.isSafeExternalHttpsUrl(startUrl)) {
    throw new Error('Only secure HTTPS sign-in URLs are allowed.');
  }

  const targetSession = (sourceWebContents && !sourceWebContents.isDestroyed() && sourceWebContents.session)
    ? sourceWebContents.session
    : session.fromPartition(isPrivate ? 'velo-private-auth' : 'persist:velo-main');
  attachSessionHooks(targetSession);

  const sourceWcId = (sourceWebContents && !sourceWebContents.isDestroyed()) ? sourceWebContents.id : null;

  if (googleAuthWindow && !googleAuthWindow.isDestroyed()) {
    try { googleAuthWindow.close(); } catch {}
    googleAuthWindow = null;
  }

  const authWin = new BrowserWindow({
    width: 540,
    height: 700,
    minWidth: 420,
    minHeight: 540,
    parent: getDialogParent(),
    autoHideMenuBar: true,
    backgroundColor: '#0f172a',
    title: 'Sign in with Google — Velo Browser',
    webPreferences: {
      session: targetSession,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });
  googleAuthWindow = authWin;

  let sawGoogleHost = googleAuthCompat.isGoogleAuthHost(googleAuthCompat.parseHostname(startUrl));
  let completed = false;

  const checkOAuthCompletion = (navUrl) => {
    if (completed || authWin.isDestroyed()) return;
    const h = googleAuthCompat.parseHostname(navUrl);
    if (!h) return;
    if (googleAuthCompat.isGoogleAuthHost(h)) {
      sawGoogleHost = true;
      return;
    }
    // Once redirected away from Google Auth back to the originating app (GitHub, Notion, Figma, etc.), sync parent tab
    if (sawGoogleHost && googleAuthCompat.isSafeExternalHttpsUrl(navUrl)) {
      completed = true;
      try { targetSession.cookies.flushStore().catch(() => {}); } catch {}
      setTimeout(() => {
        sendToRenderer('velo:google-auth-completed', {
          webContentsId: sourceWcId,
          url: navUrl
        });
        if (!authWin.isDestroyed()) {
          try { authWin.close(); } catch {}
        }
      }, 300);
    }
  };

  authWin.webContents.setUserAgent(CHROME_IDENTITY.ua);
  authWin.webContents.on('did-navigate', (_e, navUrl) => checkOAuthCompletion(navUrl));
  authWin.webContents.on('did-navigate-in-page', (_e, navUrl) => checkOAuthCompletion(navUrl));

  // Preserve window.opener for secondary OAuth popups launched from inside the auth window
  authWin.webContents.setWindowOpenHandler(({ url: popupUrl }) => {
    if (googleAuthCompat.isPopupOAuthUrl(popupUrl)) {
      return {
        action: 'allow',
        overrideBrowserWindowOptions: {
          width: 520,
          height: 680,
          parent: authWin,
          autoHideMenuBar: true,
          backgroundColor: '#0f172a',
          webPreferences: {
            session: targetSession,
            contextIsolation: true,
            nodeIntegration: false,
            sandbox: true
          }
        }
      };
    }
    if (googleAuthCompat.isSafeExternalHttpsUrl(popupUrl)) {
      authWin.loadURL(popupUrl).catch(() => {});
    }
    return { action: 'deny' };
  });

  authWin.on('closed', () => {
    if (googleAuthWindow === authWin) {
      googleAuthWindow = null;
    }
  });

  authWin.loadURL(startUrl).catch(() => {});
  return { ok: true, url: startUrl };
}

// --- Dedicated Floating Always-On-Top Picture-in-Picture Window ---
function openFloatingPipWindow(payload) {
  pendingPipPayload = payload || null;
  if (pipWindow && !pipWindow.isDestroyed()) {
    pipWindow.show();
    pipWindow.setAlwaysOnTop(true, 'floating');
    safeSendToWindow(pipWindow, 'velo-pip:load', payload);
    return;
  }

  const display = screen.getPrimaryDisplay();
  const area = display.workArea;
  const width = 440;
  const height = 272;
  const x = Math.max(area.x + 16, area.x + area.width - width - 22);
  const y = Math.max(area.y + 16, area.y + area.height - height - 22);

  pipWindow = new BrowserWindow({
    width,
    height,
    minWidth: 300,
    minHeight: 190,
    x,
    y,
    frame: false,
    resizable: true,
    minimizable: false,
    maximizable: false,
    alwaysOnTop: true,
    skipTaskbar: false,
    backgroundColor: '#000000',
    title: 'Velo Floating Player',
    webPreferences: {
      preload: path.join(__dirname, 'pip-preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });

  pipWindow.setAlwaysOnTop(true, 'floating');
  pipWindow.loadFile(path.join(__dirname, 'renderer', 'pip.html'));

  pipWindow.webContents.once('did-finish-load', () => {
    if (pendingPipPayload) {
      safeSendToWindow(pipWindow, 'velo-pip:load', pendingPipPayload);
    }
  });

  pipWindow.on('closed', () => {
    pipWindow = null;
    pendingPipPayload = null;
    sendToRenderer('velo:pip-closed', {});
  });
}

function stopPwAutoLockTimer() {
  if (pwAutoLockTimer) {
    clearInterval(pwAutoLockTimer);
    pwAutoLockTimer = null;
  }
  pwAutoLockRemainingSec = 0;
  sendToRenderer('velo:pw-autolock-tick', {
    remainingSec: 0,
    minutes: vaultAutoLockMinutes,
    lockOnBackground: vaultLockOnBackground
  });
}

function restartPwAutoLockTimer() {
  if (pwAutoLockTimer) {
    clearInterval(pwAutoLockTimer);
    pwAutoLockTimer = null;
  }
  if (!passwordMasterKey || vaultAutoLockMinutes <= 0) {
    pwAutoLockRemainingSec = 0;
    sendToRenderer('velo:pw-autolock-tick', {
      remainingSec: 0,
      minutes: vaultAutoLockMinutes,
      lockOnBackground: vaultLockOnBackground
    });
    return;
  }
  pwAutoLockRemainingSec = vaultAutoLockMinutes * 60;
  sendToRenderer('velo:pw-autolock-tick', {
    remainingSec: pwAutoLockRemainingSec,
    minutes: vaultAutoLockMinutes,
    lockOnBackground: vaultLockOnBackground
  });
  pwAutoLockTimer = setInterval(() => {
    if (!passwordMasterKey || vaultAutoLockMinutes <= 0) {
      stopPwAutoLockTimer();
      return;
    }
    pwAutoLockRemainingSec = Math.max(0, pwAutoLockRemainingSec - 1);
    sendToRenderer('velo:pw-autolock-tick', {
      remainingSec: pwAutoLockRemainingSec,
      minutes: vaultAutoLockMinutes,
      lockOnBackground: vaultLockOnBackground
    });
    if (pwAutoLockRemainingSec <= 0) {
      lockPasswordVaultOnly('inactivity');
    }
  }, 1000);
}

function lockPasswordVaultOnly(reason = 'manual') {
  const wasUnlocked = Boolean(passwordMasterKey);
  if (passwordMasterKey) {
    passwordMasterKey.fill(0);
    passwordMasterKey = null;
  }
  pwHibpBreachCache.clear();
  stopPwAutoLockTimer();
  if (wasUnlocked) {
    pwLockReason = reason === 'inactivity' ? 'inactivity' : 'manual';
  }
  if (wasUnlocked && mainWindow && !mainWindow.isDestroyed()) {
    try { mainWindow.setContentProtection(false); } catch {}
    sendToRenderer('velo:vaults-auto-locked', { reason, passwordOnly: true, passwordLocked: true, lockReason: pwLockReason });
  }
}

function lockSensitiveVaultsOnBackground(reason = 'background') {
  let lockedPassword = false;
  if (vaultLockOnBackground && passwordMasterKey) {
    passwordMasterKey.fill(0);
    passwordMasterKey = null;
    pwHibpBreachCache.clear();
    stopPwAutoLockTimer();
    pwLockReason = 'background';
    lockedPassword = true;
  }
  if (mainWindow && !mainWindow.isDestroyed()) {
    if (!passwordMasterKey) {
      try { mainWindow.setContentProtection(false); } catch {}
    }
    if (lockedPassword) {
      sendToRenderer('velo:vaults-auto-locked', {
        reason,
        passwordLocked: true,
        lockReason: 'background'
      });
    }
  }
}

function lockAllSensitiveVaults(reason = 'system') {
  const hadPw = Boolean(passwordMasterKey);
  if (passwordMasterKey) {
    passwordMasterKey.fill(0);
    passwordMasterKey = null;
  }
  pwHibpBreachCache.clear();
  stopPwAutoLockTimer();
  if (hadPw) {
    pwLockReason = 'background';
  }
  if (mainWindow && !mainWindow.isDestroyed()) {
    try { mainWindow.setContentProtection(false); } catch {}
    if (hadPw) {
      sendToRenderer('velo:vaults-auto-locked', { reason, passwordLocked: true, lockReason: pwLockReason });
    }
  }
}

// --- Direct Fetch Helper (Uses Browser Session Cookies + Referer) ---
async function fetchBufferWithSession(url, referer) {
  if (url.startsWith('data:')) {
    const match = url.match(/^data:([^;]+);base64,(.+)$/);
    if (!match) throw new Error('Unsupported data URL format.');
    return {
      buffer: Buffer.from(match[2], 'base64'),
      contentType: match[1]
    };
  }
  const ses = session.fromPartition('persist:velo-main');
  const headers = {
    'User-Agent': ses.getUserAgent()
  };
  if (referer && /^https?:\/\//i.test(referer)) {
    headers.Referer = referer;
  }
  const response = await ses.fetch(url, { headers, redirect: 'follow' });
  if (!response.ok) {
    throw new Error(`HTTP ${response.status} while downloading resource.`);
  }
  const arrayBuf = await response.arrayBuffer();
  return {
    buffer: Buffer.from(arrayBuf),
    contentType: response.headers.get('content-type') || 'application/octet-stream'
  };
}

// --- Offscreen HTML -> PDF Renderer ---
async function renderHtmlToPdfBuffer(htmlContent, pageSize = 'A4') {
  const hiddenWin = new BrowserWindow({
    show: false,
    width: 1200,
    height: 1600,
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });
  try {
    const dataUrl = `data:text/html;charset=utf-8,${encodeURIComponent(htmlContent)}`;
    await hiddenWin.loadURL(dataUrl);
    await new Promise((r) => setTimeout(r, 250));
    const pdfBuf = await hiddenWin.webContents.printToPDF({
      printBackground: true,
      pageSize,
      margins: { top: 0.25, bottom: 0.25, left: 0.25, right: 0.25 }
    });
    return pdfBuf;
  } finally {
    if (!hiddenWin.isDestroyed()) hiddenWin.destroy();
  }
}

// --- Offscreen Image -> WebP Converter ---
async function convertImageBufferToWebp(imgBuffer, mime) {
  const hiddenWin = new BrowserWindow({
    show: false,
    width: 64,
    height: 64,
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });
  try {
    await hiddenWin.loadURL('data:text/html,<!doctype html><html><body></body></html>');
    const b64 = imgBuffer.toString('base64');
    const safeMime = (mime || 'image/png').split(';')[0];
    const webpDataUrl = await hiddenWin.webContents.executeJavaScript(`
      new Promise((resolve, reject) => {
        const img = new Image();
        img.onload = () => {
          const c = document.createElement('canvas');
          c.width = img.naturalWidth || img.width;
          c.height = img.naturalHeight || img.height;
          const ctx = c.getContext('2d');
          ctx.drawImage(img, 0, 0);
          resolve(c.toDataURL('image/webp', 0.95));
        };
        img.onerror = () => reject(new Error('Image decode failed'));
        img.src = ${JSON.stringify(`data:${safeMime};base64,${b64}`)};
      });
    `);
    const comma = webpDataUrl.indexOf(',');
    return Buffer.from(webpDataUrl.slice(comma + 1), 'base64');
  } finally {
    if (!hiddenWin.isDestroyed()) hiddenWin.destroy();
  }
}

// --- App Lifecycle ---
app.on('session-created', (ses) => {
  attachSessionHooks(ses);
});

app.on('web-contents-created', (_event, wc) => {
  const wcId = wc.id;
  try {
    if (wc.getType() === 'webview') {
      const currentUa = String(wc.getUserAgent() || '');
      if (!currentUa || /electron\/|velo-browser/i.test(currentUa)) {
        wc.setUserAgent(CHROME_IDENTITY.ua);
      }

      // Preserve window.opener and shared cookies for Google Identity Services / OAuth popups on ALL websites
      wc.setWindowOpenHandler(({ url: popupUrl, disposition }) => {
        const isAuthPopup =
          googleAuthCompat.isPopupOAuthUrl(popupUrl) ||
          disposition === 'new-window';
        if (isAuthPopup) {
          return {
            action: 'allow',
            overrideBrowserWindowOptions: {
              width: 540,
              height: 700,
              minWidth: 420,
              minHeight: 540,
              parent: getDialogParent(),
              autoHideMenuBar: true,
              backgroundColor: '#0f172a',
              title: 'Sign in — Velo Browser',
              webPreferences: {
                session: wc.session,
                contextIsolation: true,
                nodeIntegration: false,
                sandbox: true
              }
            }
          };
        }
        if (googleAuthCompat.isSafeExternalHttpsUrl(popupUrl) || /^http:\/\//i.test(String(popupUrl || ''))) {
          sendToRenderer('velo:open-external-target', { kind: 'url', value: popupUrl });
          return { action: 'deny' };
        }
        return { action: 'deny' };
      });

      wc.on('did-create-window', (childWindow) => {
        try {
          childWindow.setMenuBarVisibility(false);
          childWindow.webContents.setUserAgent(CHROME_IDENTITY.ua);
          attachSessionHooks(childWindow.webContents.session);
        } catch {}
      });
    }
  } catch {}
  wc.on('did-start-navigation', (_e, _url, isInPlace, isMainFrame) => {
    if (isMainFrame && !isInPlace) {
      mediaInterceptor.clearStreams(wcId);
    }
  });
  wc.on('page-title-updated', (_e, title) => {
    try {
      mediaInterceptor.updateTabTitle(wcId, title, wc.getURL());
    } catch {}
  });
  wc.on('did-finish-load', () => {
    try {
      mediaInterceptor.updateTabTitle(wcId, wc.getTitle(), wc.getURL());
    } catch {}
  });
  wc.on('destroyed', () => {
    mediaInterceptor.clearStreams(wcId);
  });
});

app.on('second-instance', (_event, argv) => {
  const targets = extractTargetsFromArgv(argv);
  if (mainWindow && !mainWindow.isDestroyed()) {
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.focus();
    for (const target of targets) {
      sendToRenderer('velo:open-external-target', target);
    }
  }
});

app.on('login', (event, _webContents, _request, authInfo, callback) => {
  if (authInfo && authInfo.isProxy && vpnManager) {
    const auth = vpnManager.getActiveProxyAuth();
    if (
      auth &&
      String(authInfo.host || '').toLowerCase() === String(auth.host || '').toLowerCase() &&
      Number(authInfo.port) === Number(auth.port)
    ) {
      event.preventDefault();
      callback(auth.username, auth.password);
    }
  }
});

app.whenReady().then(async () => {
  const savedState = readJsonSafe(STATE_DB_PATH(), {});
  if (typeof savedState.adBlockEnabled === 'boolean') {
    adBlockEnabled = savedState.adBlockEnabled;
  }
  if (typeof savedState.notificationsEnabled === 'boolean') {
    notificationsEnabled = savedState.notificationsEnabled;
  }
  if (Number.isInteger(savedState.vaultAutoLockMinutes)) {
    vaultAutoLockMinutes = Math.max(0, Math.min(60, savedState.vaultAutoLockMinutes));
  }
  if (typeof savedState.vaultLockOnBackground === 'boolean') {
    vaultLockOnBackground = savedState.vaultLockOnBackground;
  }

  privacyShield = privacyShieldLib.createPrivacyShield({
    storagePath: SHIELD_DB_PATH(),
    isOAuthExemptHost: (host) =>
      googleAuthCompat.isOAuthFlowHost(host) || googleAuthCompat.isGoogleAuthHost(host),
    onStatsChanged: (ev) => {
      totalBlockedCount = ev.total;
      sendToRenderer('velo:tracker-blocked', ev);
    }
  });
  if (typeof savedState.adBlockEnabled === 'boolean') {
    privacyShield.updateConfig({ enabled: savedState.adBlockEnabled });
  } else {
    adBlockEnabled = privacyShield.getStatus().enabled;
  }

  const mainSession = session.fromPartition('persist:velo-main');
  vpnManager = createVpnManager({
    getSessions: () => Array.from(trackedSessions),
    getMainSession: () => mainSession,
    loadPersistedConfig: () => readJsonSafe(STATE_DB_PATH(), {}),
    savePersistedConfig: (partial) => {
      const cur = readJsonSafe(STATE_DB_PATH(), {});
      writeJsonAtomic(STATE_DB_PATH(), { ...cur, ...partial });
    },
    onStateChanged: (vpnState) => {
      sendToRenderer('velo:vpn-state-updated', vpnState);
    },
    userAgent: CHROME_IDENTITY.ua
  });

  attachSessionHooks(session.defaultSession);
  attachSessionHooks(mainSession);

  try {
    powerMonitor.on('lock-screen', () => lockSensitiveVaultsOnBackground('lock-screen'));
    powerMonitor.on('suspend', () => lockSensitiveVaultsOnBackground('suspend'));
  } catch {}

  // One-time cleanup of any stale WhatsApp Web Service Worker cached under an older Electron UA
  if (!savedState.whatsappSwMigratedV1) {
    try {
      await mainSession.clearStorageData({
        origin: 'https://web.whatsapp.com',
        storages: ['serviceworkers', 'cachestorage']
      });
      writeJsonAtomic(STATE_DB_PATH(), { ...savedState, whatsappSwMigratedV1: true });
    } catch {}
  }

  pendingLaunchTargets = extractTargetsFromArgv(process.argv);
  createMainWindow();
});

app.on('before-quit', () => {
  isAppQuitting = true;
  if (vpnManager) vpnManager.shutdown();
  lockAllSensitiveVaults('quit');
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

// =========================================================================
// IPC HANDLERS
// =========================================================================

// --- State & Settings ---
ipcMain.handle('state:load', () => {
  const defaults = {
    theme: 'aethel',
    aethelThemeActivatedV1: true,
    sidebarOpen: true,
    tabBarCollapsed: false,
    readingPosture: 'off',
    adBlockEnabled: true,
    notificationsEnabled: true,
    searchEngine: 'google',
    appsBarVisible: false,
    restoreSessionOnStartup: true,
    sessionTabs: [],
    activeSessionTabIndex: 0,
    tabGroups: [],
    stashedGroups: [],
    readingStack: [],
    scratchpadItems: [
      { id: 'sp-1', text: 'Group related tabs with + Group or right-click any tab', done: false },
      { id: 'sp-2', text: 'Save articles to your Reading Stack for focused reading', done: false }
    ],
    githubReleaseRepo: '',
    bookmarks: [
      { id: 'bm-1', title: 'Google', url: 'https://www.google.com' },
      { id: 'bm-2', title: 'YouTube', url: 'https://www.youtube.com' },
      { id: 'bm-3', title: 'GitHub', url: 'https://github.com' },
      { id: 'bm-4', title: 'Wikipedia', url: 'https://www.wikipedia.org' }
    ],
    history: []
  };
  const saved = readJsonSafe(STATE_DB_PATH(), {});
  const { geminiApiKey: _omitApiKey, ...safeSaved } = saved;
  // Activate the new Aethel Parchment & Brass theme once for users upgrading from older builds
  if (!safeSaved.aethelThemeActivatedV1) {
    safeSaved.theme = 'aethel';
    safeSaved.aethelThemeActivatedV1 = true;
    if (typeof safeSaved.sidebarOpen !== 'boolean') {
      safeSaved.sidebarOpen = true;
    }
    try {
      writeJsonAtomic(STATE_DB_PATH(), { ...saved, theme: 'aethel', aethelThemeActivatedV1: true, sidebarOpen: safeSaved.sidebarOpen });
    } catch {}
  }
  return { ...defaults, ...safeSaved, totalBlockedCount };
});

ipcMain.handle('state:save', (_event, partial) => {
  const current = readJsonSafe(STATE_DB_PATH(), {});
  const next = { ...current, ...partial };
  if (typeof next.adBlockEnabled === 'boolean') {
    adBlockEnabled = next.adBlockEnabled;
    if (privacyShield) privacyShield.updateConfig({ enabled: adBlockEnabled });
  }
  if (typeof next.notificationsEnabled === 'boolean') {
    notificationsEnabled = next.notificationsEnabled;
  }
  writeJsonAtomic(STATE_DB_PATH(), next);
  return { ok: true };
});

ipcMain.handle('window:set-content-protection', (_event, enabled) => {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.setContentProtection(Boolean(enabled));
  }
  return { ok: true };
});

ipcMain.handle('system:telemetry', () => {
  const visible = Boolean(mainWindow && !mainWindow.isDestroyed() && mainWindow.isVisible() && !mainWindow.isMinimized());
  return systemTelemetry.getSnapshot({ triggerLatencyProbe: visible });
});

// --- Universal Media, M3U8/MP4 Stream & Image Downloader ---
ipcMain.handle('downloads:list', () => loadDownloads());

ipcMain.handle('streams:list', (_event, webContentsId) => {
  return mediaInterceptor.listStreams(webContentsId);
});

ipcMain.handle('streams:clear', (_event, webContentsId) => {
  mediaInterceptor.clearStreams(webContentsId);
  return { ok: true };
});

ipcMain.handle('streams:probe', async (_event, { url, referer = '', origin = '', webContentsId = null } = {}) => {
  if (!url || !/^https?:\/\//i.test(url)) {
    return null;
  }
  const targetWc = webContentsId ? webContents.fromId(Number(webContentsId)) : null;
  const activeWc = (targetWc && !targetWc.isDestroyed()) ? targetWc : null;
  const ses = (activeWc && activeWc.session)
    ? activeWc.session
    : session.fromPartition('persist:velo-main');
  const streamCtx = webContentsId
    ? mediaInterceptor.getStreamContext(webContentsId, url)
    : { referer: '', origin: '', capturedHeaders: {}, pageTitle: '', pageUrl: '' };

  const meta = await mediaInterceptorLib.probeStreamMetadata({
    ses,
    webContents: activeWc,
    url,
    referer: referer || streamCtx.referer,
    origin: origin || streamCtx.origin,
    capturedHeaders: streamCtx.capturedHeaders || {},
    pageUrl: streamCtx.pageUrl || (activeWc ? activeWc.getURL() : ''),
    pageTitle: streamCtx.pageTitle || (activeWc ? activeWc.getTitle() : '')
  });

  if (meta && webContentsId && Array.isArray(meta.variants) && meta.variants.length > 0) {
    mediaInterceptor.registerMasterVariants(webContentsId, url, meta.variants);
  }
  return meta;
});

// --- Floating Always-on-Top PiP & Pro Media Player Helpers ---
ipcMain.handle('pip:open', (_event, payload) => {
  if (!payload || !payload.url) return { ok: false };
  openFloatingPipWindow(payload);
  return { ok: true };
});

ipcMain.handle('pip:close', () => {
  if (pipWindow && !pipWindow.isDestroyed()) {
    pipWindow.close();
  }
  pipWindow = null;
  return { ok: true };
});

ipcMain.handle('pip:return-to-main', (_event, statePayload) => {
  if (mainWindow && !mainWindow.isDestroyed()) {
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.show();
    mainWindow.focus();
  }
  sendToRenderer('velo:pip-returned', statePayload || {});
  if (pipWindow && !pipWindow.isDestroyed()) {
    pipWindow.close();
  }
  pipWindow = null;
  return { ok: true };
});

ipcMain.handle('media:save-snapshot', (_event, { dataUrl, title } = {}) => {
  const match = String(dataUrl || '').match(/^data:image\/png;base64,(.+)$/);
  if (!match) throw new Error('Invalid PNG snapshot data.');
  const buf = Buffer.from(match[1], 'base64');
  const base = sanitizeFilename(title || 'velo_frame').replace(/\.[^.]+$/, '');
  const savePath = uniqueDestPath(getDownloadsDir(), `${base}_snapshot_${Date.now()}.png`);
  fs.writeFileSync(savePath, buf);
  const rec = upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: 'velo://snapshot',
    mimeType: 'image/png',
    mediaType: 'image',
    receivedBytes: buf.length,
    totalBytes: buf.length,
    state: 'completed',
    createdAt: Date.now()
  });
  showDownloadCompleteNotification(rec);
  return rec;
});

ipcMain.handle('media:pick-subtitle', async () => {
  const res = await dialog.showOpenDialog(getDialogParent(), {
    title: 'Select Subtitle File (.SRT or .VTT)',
    properties: ['openFile'],
    filters: [{ name: 'Subtitles (SRT, VTT)', extensions: ['srt', 'vtt'] }]
  });
  if (res.canceled || !res.filePaths.length) return null;
  const fp = res.filePaths[0];
  return {
    filename: path.basename(fp),
    filePath: fp,
    text: fs.readFileSync(fp, 'utf8')
  };
});

ipcMain.handle('media:read-text-file', (_event, filePath) => {
  if (!filePath || !fs.existsSync(filePath)) throw new Error('Subtitle file not found.');
  const ext = path.extname(filePath).toLowerCase();
  if (ext !== '.srt' && ext !== '.vtt') {
    throw new Error('Only .srt and .vtt subtitle files are supported.');
  }
  return {
    filename: path.basename(filePath),
    text: fs.readFileSync(filePath, 'utf8')
  };
});

async function executeStreamOrFileDownload({
  url,
  selectedVariantUrl = '',
  qualityLabel = '',
  filename = '',
  referer = '',
  origin = '',
  mimeType = '',
  webContentsId = null,
  silentNotification = false
}) {
  if (!url || (!/^https?:\/\//i.test(url) && !url.startsWith('data:'))) {
    throw new Error('Only HTTP, HTTPS, or Data URLs can be downloaded.');
  }

  const targetWc = webContentsId ? webContents.fromId(Number(webContentsId)) : null;
  const activeWc = (targetWc && !targetWc.isDestroyed()) ? targetWc : null;
  const ses = (activeWc && activeWc.session)
    ? activeWc.session
    : session.fromPartition('persist:velo-main');

  const streamCtx = webContentsId
    ? mediaInterceptor.getStreamContext(webContentsId, url)
    : { referer: '', origin: '', capturedHeaders: {}, pageTitle: '', pageUrl: '' };

  const effectiveReferer = referer || streamCtx.referer || (activeWc ? activeWc.getURL() : '');
  const effectiveOrigin = origin || streamCtx.origin || '';
  const effectivePageUrl = streamCtx.pageUrl || (activeWc ? activeWc.getURL() : '');
  const capturedHeaders = streamCtx.capturedHeaders || {};

  const id = crypto.randomUUID();
  const ac = new AbortController();
  activeDownloadHandles.set(id, {
    cancel: () => ac.abort()
  });

  const downloadsDir = getDownloadsDir();
  const effectiveTargetUrl = (selectedVariantUrl && /^https?:\/\//i.test(selectedVariantUrl)) ? selectedVariantUrl : url;
  const isHls = mediaInterceptorLib.isM3u8UrlOrMime(effectiveTargetUrl, mimeType) || mediaInterceptorLib.isM3u8UrlOrMime(url, mimeType);
  const rawPreferredName = filename && !/^(new tab|velo browser|untitled)(\.[a-z0-9]+)?$/i.test(String(filename).trim())
    ? filename
    : (streamCtx.pageTitle || mediaInterceptorLib.deriveCleanFileName(url, isHls ? 'm3u8' : 'mp4', '', streamCtx.pageTitle));
  const baseTitle = sanitizeFilename(rawPreferredName || `velo_video_${Date.now()}`)
    .replace(/\.(m3u8|mp4|ts)$/i, '');

  if (isHls) {
    upsertDownloadRecord({
      id,
      filename: qualityLabel ? `${baseTitle} [${qualityLabel}] (HLS Stream)` : `${baseTitle} (HLS Stream)`,
      filePath: '',
      fileUrl: '',
      url,
      selectedVariantUrl: selectedVariantUrl || '',
      qualityLabel: qualityLabel || '',
      referer: effectiveReferer,
      origin: effectiveOrigin,
      webContentsId: webContentsId || null,
      mimeType: 'video/mp4',
      mediaType: 'video',
      receivedBytes: 0,
      totalBytes: 0,
      statusText: 'Fetching HLS playlist...',
      state: 'in-progress',
      createdAt: Date.now()
    });

    try {
      const result = await mediaInterceptorLib.downloadHlsStream({
        ses,
        webContents: activeWc,
        url,
        selectedVariantUrl,
        qualityLabel,
        referer: effectiveReferer,
        origin: effectiveOrigin,
        capturedHeaders,
        pageUrl: effectivePageUrl,
        saveDir: downloadsDir,
        baseName: baseTitle,
        uniqueDestPath,
        signal: ac.signal,
        onStatus: (statusText) => {
          upsertDownloadRecord({
            id,
            statusText,
            state: 'in-progress'
          });
        },
        onProgress: ({ receivedBytes, totalBytes, segmentsDone, segmentsTotal }) => {
          upsertDownloadRecord({
            id,
            filename: `${baseTitle} (${segmentsDone}/${segmentsTotal} segments)`,
            segmentProgress: `${segmentsDone}/${segmentsTotal}`,
            statusText: `Downloading segment ${segmentsDone} of ${segmentsTotal}`,
            receivedBytes,
            totalBytes,
            state: 'in-progress'
          });
        }
      });

      const doneRec = upsertDownloadRecord({
        id,
        filename: result.filename,
        filePath: result.filePath,
        fileUrl: result.fileUrl,
        url,
        selectedVariantUrl: selectedVariantUrl || '',
        qualityLabel: result.qualityTag || qualityLabel || '',
        mimeType: result.mimeType,
        mediaType: 'video',
        receivedBytes: result.receivedBytes,
        totalBytes: result.receivedBytes,
        statusText: '',
        error: '',
        state: 'completed',
        createdAt: Date.now()
      });
      if (!silentNotification) showDownloadCompleteNotification(doneRec);
      return doneRec;
    } catch (err) {
      const wasCancelled = ac.signal.aborted || String(err.message || '').toLowerCase().includes('cancel');
      upsertDownloadRecord({
        id,
        statusText: '',
        state: wasCancelled ? 'cancelled' : 'interrupted',
        error: wasCancelled ? 'Cancelled' : err.message
      });
      throw err;
    } finally {
      activeDownloadHandles.delete(id);
    }
  }

  // Direct MP4 / WebM / Audio / Image / PDF / File stream
  const hasExt = /\.[a-z0-9]{2,5}$/i.test(rawPreferredName || '');
  const extFromFmt = (() => {
    const m = String(mimeType || '').toLowerCase();
    if (m === 'application/pdf') return '.pdf';
    if (m === 'image/png') return '.png';
    if (m === 'image/webp') return '.webp';
    if (m === 'image/gif') return '.gif';
    if (m.startsWith('image/')) return '.jpg';
    const fmt = mediaInterceptorLib.classifyStreamFormat(url, mimeType);
    if (fmt === 'webm') return '.webm';
    if (fmt === 'mkv') return '.mkv';
    if (fmt === 'mov') return '.mov';
    if (fmt === 'audio') return '.mp3';
    return '.mp4';
  })();
  const finalName = hasExt ? sanitizeFilename(rawPreferredName) : `${baseTitle}${extFromFmt}`;
  const savePath = uniqueDestPath(downloadsDir, finalName);

  upsertDownloadRecord({
    id,
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url,
    referer: effectiveReferer,
    origin: effectiveOrigin,
    webContentsId: webContentsId || null,
    mimeType: mimeType || mimeFromExt(savePath),
    mediaType: classifyMediaType(mimeType || savePath),
    receivedBytes: 0,
    totalBytes: 0,
    state: 'in-progress',
    createdAt: Date.now()
  });

  try {
    if (url.startsWith('data:')) {
      const { buffer, contentType } = await fetchBufferWithSession(url, effectiveReferer);
      fs.writeFileSync(savePath, buffer);
      const doneRec = upsertDownloadRecord({
        id,
        filename: path.basename(savePath),
        filePath: savePath,
        fileUrl: pathToFileURL(savePath).href,
        url,
        mimeType: contentType || mimeFromExt(savePath),
        mediaType: classifyMediaType(contentType || savePath),
        receivedBytes: buffer.length,
        totalBytes: buffer.length,
        state: 'completed',
        createdAt: Date.now()
      });
      if (!silentNotification) showDownloadCompleteNotification(doneRec);
      return doneRec;
    }

    const result = await mediaInterceptorLib.downloadDirectStream({
      ses,
      webContents: activeWc,
      url,
      referer: effectiveReferer,
      origin: effectiveOrigin,
      capturedHeaders,
      pageUrl: effectivePageUrl,
      savePath,
      signal: ac.signal,
      onProgress: ({ receivedBytes, totalBytes }) => {
        upsertDownloadRecord({
          id,
          receivedBytes,
          totalBytes,
          state: 'in-progress'
        });
      }
    });

    const doneRec = upsertDownloadRecord({
      id,
      filename: result.filename,
      filePath: result.filePath,
      fileUrl: result.fileUrl,
      url,
      mimeType: result.mimeType || mimeFromExt(savePath),
      mediaType: classifyMediaType(result.mimeType || savePath),
      receivedBytes: result.receivedBytes,
      totalBytes: result.receivedBytes,
      error: '',
      state: 'completed',
      createdAt: Date.now()
    });
    if (!silentNotification) showDownloadCompleteNotification(doneRec);
    return doneRec;
  } catch (err) {
    const wasCancelled = ac.signal.aborted || String(err.message || '').toLowerCase().includes('cancel');
    upsertDownloadRecord({
      id,
      state: wasCancelled ? 'cancelled' : 'interrupted',
      error: wasCancelled ? 'Cancelled' : err.message
    });
    throw err;
  } finally {
    activeDownloadHandles.delete(id);
  }
}

async function executeImageFormatDownload({ url, referer, format, suggestedName, silentNotification = false }) {
  const id = crypto.randomUUID();
  const fmt = String(format || 'original').toLowerCase();
  const baseName = sanitizeFilename(suggestedName || `velo_image_${Date.now()}`).replace(/\.[^.]+$/, '');

  upsertDownloadRecord({
    id,
    filename: `${baseName}.${fmt === 'original' ? 'img' : fmt}`,
    filePath: '',
    fileUrl: '',
    url,
    mimeType: fmt === 'pdf' ? 'application/pdf' : 'image/jpeg',
    mediaType: fmt === 'pdf' ? 'pdf' : 'image',
    receivedBytes: 0,
    totalBytes: 0,
    state: 'in-progress',
    createdAt: Date.now()
  });

  try {
    const { buffer, contentType } = await fetchBufferWithSession(url, referer);
    const downloadsDir = getDownloadsDir();

    let outBuffer = buffer;
    let ext = '.jpg';
    let outMime = contentType || 'image/jpeg';

    if (fmt === 'original') {
      if (contentType.includes('png')) { ext = '.png'; outMime = 'image/png'; }
      else if (contentType.includes('webp')) { ext = '.webp'; outMime = 'image/webp'; }
      else if (contentType.includes('gif')) { ext = '.gif'; outMime = 'image/gif'; }
      else if (contentType.includes('svg')) { ext = '.svg'; outMime = 'image/svg+xml'; }
      else { ext = '.jpg'; outMime = 'image/jpeg'; }
    } else if (fmt === 'png') {
      const img = nativeImage.createFromBuffer(buffer);
      if (img.isEmpty()) throw new Error('Unable to decode image for PNG conversion.');
      outBuffer = img.toPNG();
      ext = '.png';
      outMime = 'image/png';
    } else if (fmt === 'jpeg' || fmt === 'jpg') {
      const img = nativeImage.createFromBuffer(buffer);
      if (img.isEmpty()) throw new Error('Unable to decode image for JPEG conversion.');
      outBuffer = img.toJPEG(95);
      ext = '.jpg';
      outMime = 'image/jpeg';
    } else if (fmt === 'webp') {
      if (contentType.includes('webp')) {
        outBuffer = buffer;
      } else {
        outBuffer = await convertImageBufferToWebp(buffer, contentType);
      }
      ext = '.webp';
      outMime = 'image/webp';
    } else if (fmt === 'pdf') {
      const safeMime = (contentType || 'image/png').split(';')[0];
      const dataUri = `data:${safeMime};base64,${buffer.toString('base64')}`;
      const html = `<!doctype html><html><head><style>
        html,body{margin:0;padding:0;background:#fff;display:flex;align-items:center;justify-content:center;min-height:100vh;}
        img{max-width:100%;max-height:100vh;object-fit:contain;}
      </style></head><body><img src="${dataUri}" /></body></html>`;
      outBuffer = await renderHtmlToPdfBuffer(html, 'A4');
      ext = '.pdf';
      outMime = 'application/pdf';
    } else {
      throw new Error(`Unsupported target format: ${fmt}`);
    }

    const savePath = uniqueDestPath(downloadsDir, `${baseName}${ext}`);
    fs.writeFileSync(savePath, outBuffer);

    const doneRec = upsertDownloadRecord({
      id,
      filename: path.basename(savePath),
      filePath: savePath,
      fileUrl: pathToFileURL(savePath).href,
      url,
      mimeType: outMime,
      mediaType: classifyMediaType(outMime),
      receivedBytes: outBuffer.length,
      totalBytes: outBuffer.length,
      state: 'completed',
      createdAt: Date.now()
    });
    if (!silentNotification) showDownloadCompleteNotification(doneRec);
    return doneRec;
  } catch (err) {
    upsertDownloadRecord({
      id,
      state: 'interrupted',
      error: err.message
    });
    throw err;
  }
}

ipcMain.handle('downloads:url', async (_event, payload) => {
  return executeStreamOrFileDownload(payload || {});
});

ipcMain.handle('streams:download', async (_event, payload) => {
  return executeStreamOrFileDownload(payload || {});
});

ipcMain.handle('downloads:image-format', async (_event, payload) => {
  return executeImageFormatDownload(payload || {});
});

ipcMain.handle('downloads:batch', async (_event, { videos = [], images = [], imageFormat = 'original', referer = '', webContentsId = null } = {}) => {
  const tasks = [];
  const seen = new Set();

  for (const vid of (Array.isArray(videos) ? videos : [])) {
    if (!vid || !vid.url || seen.has(vid.url)) continue;
    seen.add(vid.url);
    tasks.push(() => executeStreamOrFileDownload({
      url: vid.url,
      filename: vid.filename || vid.label || '',
      referer: vid.referer || referer,
      origin: vid.origin || '',
      mimeType: vid.mimeType || '',
      webContentsId: vid.webContentsId || webContentsId,
      silentNotification: true
    }));
  }

  for (const img of (Array.isArray(images) ? images : [])) {
    if (!img || !img.url || seen.has(img.url)) continue;
    seen.add(img.url);
    tasks.push(() => executeImageFormatDownload({
      url: img.url,
      referer: img.referer || referer,
      format: imageFormat || 'original',
      suggestedName: img.alt || `velo_image_${Date.now()}`,
      silentNotification: true
    }));
  }

  if (!tasks.length) {
    return { queued: 0, completed: 0, failed: 0 };
  }

  // Run batch simultaneously with a concurrency pool of 4 workers
  let completed = 0;
  let failed = 0;
  let lastCompletedRecord = null;
  let cursor = 0;
  const workers = Array.from({ length: Math.min(4, tasks.length) }, async () => {
    while (cursor < tasks.length) {
      const idx = cursor++;
      try {
        const rec = await tasks[idx]();
        completed += 1;
        lastCompletedRecord = rec;
      } catch {
        failed += 1;
      }
    }
  });

  await Promise.all(workers);

  if (completed > 0 && notificationsEnabled) {
    try {
      if (Notification.isSupported()) {
        const notif = new Notification({
          title: 'Batch Download Complete — Velo Browser',
          body: `Saved ${completed} file(s) to Downloads\\Velo${failed ? ` (${failed} failed)` : ''}. Click to view.`
        });
        notif.on('click', () => {
          if (mainWindow && !mainWindow.isDestroyed()) {
            if (mainWindow.isMinimized()) mainWindow.restore();
            mainWindow.focus();
          }
          if (lastCompletedRecord) {
            sendToRenderer('velo:open-external-target', {
              kind: 'file',
              filePath: lastCompletedRecord.filePath,
              fileUrl: lastCompletedRecord.fileUrl,
              filename: lastCompletedRecord.filename,
              mimeType: lastCompletedRecord.mimeType,
              mediaType: lastCompletedRecord.mediaType
            });
          }
        });
        notif.show();
      }
    } catch {}
  }

  return { queued: tasks.length, completed, failed };
});

ipcMain.handle('downloads:cancel', (_event, id) => {
  const handle = activeDownloadHandles.get(id);
  if (handle) {
    handle.cancel();
    activeDownloadHandles.delete(id);
  }
  const list = loadDownloads().filter((d) => d.id !== id);
  writeJsonAtomic(DOWNLOADS_DB_PATH(), list);
  sendToRenderer('velo:download-updated', { id, state: 'cancelled' });
  return { ok: true };
});

ipcMain.handle('downloads:open-external', async (_event, filePath) => {
  if (!filePath || !fs.existsSync(filePath)) throw new Error('File no longer exists.');
  const errMsg = await shell.openPath(filePath);
  if (errMsg) throw new Error(errMsg);
  return { ok: true };
});

ipcMain.handle('downloads:show-in-folder', (_event, filePath) => {
  if (filePath && fs.existsSync(filePath)) {
    shell.showItemInFolder(filePath);
    return { ok: true };
  }
  shell.openPath(getDownloadsDir());
  return { ok: true };
});

ipcMain.handle('downloads:delete', (_event, id) => {
  const handle = activeDownloadHandles.get(id);
  if (handle) {
    handle.cancel();
    activeDownloadHandles.delete(id);
  }
  const list = loadDownloads();
  const target = list.find((d) => d.id === id);
  if (target && target.filePath && fs.existsSync(target.filePath)) {
    try { fs.unlinkSync(target.filePath); } catch {}
  }
  const filtered = list.filter((d) => d.id !== id);
  writeJsonAtomic(DOWNLOADS_DB_PATH(), filtered);
  return { ok: true };
});

// --- PDF Viewer & Converter ---
ipcMain.handle('pdf:print-webview', async (_event, { webContentsId, title }) => {
  const targetWc = webContents.fromId(Number(webContentsId));
  if (!targetWc || targetWc.isDestroyed()) throw new Error('Active webpage is not ready to export as PDF.');
  const pdfBuf = await targetWc.printToPDF({
    printBackground: true,
    pageSize: 'A4',
    margins: { top: 0.35, bottom: 0.35, left: 0.35, right: 0.35 }
  });
  const baseName = sanitizeFilename(title || `velo_page_${Date.now()}`);
  const savePath = uniqueDestPath(getDownloadsDir(), `${baseName}.pdf`);
  fs.writeFileSync(savePath, pdfBuf);

  return upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: targetWc.getURL(),
    mimeType: 'application/pdf',
    mediaType: 'pdf',
    receivedBytes: pdfBuf.length,
    totalBytes: pdfBuf.length,
    state: 'completed',
    createdAt: Date.now()
  });
});

ipcMain.handle('files:pick', async (_event, { kind, multiple }) => {
  const filtersByKind = {
    pdf: [{ name: 'PDF Documents', extensions: ['pdf'] }],
    video: [
      { name: 'All Supported Videos (MP4, MOV, MKV, WebM, AVI, WMV, MPEG/TS, MXF, FLV, 3GP, OGV, RM, AMV, YUV)', extensions: [...ALL_VIDEO_EXTENSIONS, 'ogg'] },
      { name: 'All Files', extensions: ['*'] }
    ],
    audio: [{ name: 'Audio Files', extensions: ['mp3', 'wav', 'ogg', 'm4a', 'flac', 'aac', 'opus'] }],
    image: [{ name: 'Images', extensions: ['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'avif'] }],
    media: [
      { name: 'Videos, Images, PDFs & Audio', extensions: [...ALL_VIDEO_EXTENSIONS, 'jpg', 'jpeg', 'png', 'webp', 'gif', 'pdf', 'mp3', 'wav', 'ogg', 'm4a', 'flac', 'aac'] },
      { name: 'All Files', extensions: ['*'] }
    ]
  };
  const properties = ['openFile'];
  if (multiple) properties.push('multiSelections');

  const res = await dialog.showOpenDialog(getDialogParent(), {
    title: 'Select Files',
    properties,
    filters: filtersByKind[kind] || filtersByKind.media
  });
  if (res.canceled || !res.filePaths.length) return [];
  return res.filePaths.map((fp) => ({
    filePath: fp,
    fileUrl: pathToFileURL(fp).href,
    filename: path.basename(fp),
    mimeType: mimeFromExt(fp),
    mediaType: classifyMediaType(fp),
    byteSize: fs.statSync(fp).size
  }));
});

ipcMain.handle('media:read-raw-yuv', async (_event, fileUrlOrPath) => {
  const raw = String(fileUrlOrPath || '').trim();
  const resolved = raw.startsWith('file://') ? new URL(raw) : raw;
  const stat = fs.statSync(resolved);
  const maxBytes = 128 * 1024 * 1024;
  const readLen = Math.min(stat.size, maxBytes);
  const fd = fs.openSync(resolved, 'r');
  try {
    const buf = Buffer.allocUnsafe(readLen);
    fs.readSync(fd, buf, 0, readLen, 0);
    return {
      byteLength: stat.size,
      bytes: new Uint8Array(buf.buffer, buf.byteOffset, buf.byteLength)
    };
  } finally {
    fs.closeSync(fd);
  }
});

ipcMain.handle('media:transcode-compat', async (_event, fileUrlOrPath) => {
  const { execFile } = require('child_process');
  const raw = String(fileUrlOrPath || '').trim();
  if (!raw) return { ok: false, reason: 'Empty source path.' };
  let localPath = raw;
  if (raw.startsWith('file://')) {
    const { fileURLToPath } = require('url');
    localPath = fileURLToPath(raw);
  }
  if (!fs.existsSync(localPath)) return { ok: false, reason: 'File not found on disk.' };

  const outDir = path.join(os.tmpdir(), 'velo-compat-cache');
  fs.mkdirSync(outDir, { recursive: true });
  const hash = crypto.createHash('sha1').update(`${localPath}:${fs.statSync(localPath).mtimeMs}`).digest('hex').slice(0, 16);
  const outFile = path.join(outDir, `velo_${hash}.mp4`);
  if (fs.existsSync(outFile) && fs.statSync(outFile).size > 1024) {
    return { ok: true, fileUrl: pathToFileURL(outFile).href, filePath: outFile };
  }

  return new Promise((resolve) => {
    const args = [
      '-y', '-i', localPath,
      '-c:v', 'libx264', '-preset', 'veryfast', '-pix_fmt', 'yuv420p',
      '-c:a', 'aac', '-movflags', '+faststart',
      outFile
    ];
    execFile('ffmpeg', args, { timeout: 120000, windowsHide: true }, (err) => {
      if (err || !fs.existsSync(outFile)) {
        resolve({ ok: false, reason: 'FFmpeg not found on Windows PATH or transcode failed.' });
      } else {
        resolve({ ok: true, fileUrl: pathToFileURL(outFile).href, filePath: outFile });
      }
    });
  });
});

ipcMain.handle('pdf:images-to-pdf', async (_event, { filePaths, outputName }) => {
  if (!Array.isArray(filePaths) || filePaths.length === 0) {
    throw new Error('Select at least one image.');
  }
  const pages = [];
  for (const fp of filePaths) {
    if (!fs.existsSync(fp)) continue;
    const buf = fs.readFileSync(fp);
    const mime = mimeFromExt(fp);
    const dataUri = `data:${mime};base64,${buf.toString('base64')}`;
    pages.push(`<div class="page"><img src="${dataUri}" /></div>`);
  }
  if (!pages.length) throw new Error('No readable images selected.');

  const html = `<!doctype html><html><head><style>
    @page { size: A4; margin: 10mm; }
    html,body { margin: 0; padding: 0; background: #fff; }
    .page { page-break-after: always; display: flex; align-items: center; justify-content: center; width: 100%; height: 96vh; }
    .page:last-child { page-break-after: auto; }
    img { max-width: 100%; max-height: 100%; object-fit: contain; }
  </style></head><body>${pages.join('')}</body></html>`;

  const pdfBuf = await renderHtmlToPdfBuffer(html, 'A4');
  const baseName = sanitizeFilename(outputName || `velo_images_${Date.now()}`).replace(/\.pdf$/i, '');
  const savePath = uniqueDestPath(getDownloadsDir(), `${baseName}.pdf`);
  fs.writeFileSync(savePath, pdfBuf);

  return upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: 'velo://pdf-converter',
    mimeType: 'application/pdf',
    mediaType: 'pdf',
    receivedBytes: pdfBuf.length,
    totalBytes: pdfBuf.length,
    state: 'completed',
    createdAt: Date.now()
  });
});

function escapeHtmlText(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function inspectPdfFileMetadata(filePath) {
  const buf = fs.readFileSync(filePath);
  const raw = buf.toString('latin1');
  let pageCount = 0;
  const countMatches = raw.matchAll(/\/Type\s*\/Pages\b[\s\S]{0,400}?\/Count\s+(\d+)/g);
  for (const m of countMatches) {
    const n = parseInt(m[1], 10);
    if (Number.isFinite(n) && n > pageCount) pageCount = n;
  }
  if (pageCount <= 0) {
    const leafPages = raw.match(/\/Type\s*\/Page\b(?!s)/g);
    pageCount = leafPages ? leafPages.length : 1;
  }
  let widthPt = 595;
  let heightPt = 842;
  const mb = raw.match(/\/MediaBox\s*\[\s*([\d.-]+)\s+([\d.-]+)\s+([\d.-]+)\s+([\d.-]+)\s*\]/);
  if (mb) {
    const w = Math.abs(parseFloat(mb[3]) - parseFloat(mb[1]));
    const h = Math.abs(parseFloat(mb[4]) - parseFloat(mb[2]));
    if (w >= 100 && h >= 100) {
      widthPt = w;
      heightPt = h;
    }
  }
  return {
    filePath,
    fileUrl: pathToFileURL(filePath).href,
    filename: path.basename(filePath),
    byteSize: buf.length,
    pageCount: Math.max(1, pageCount),
    widthPt,
    heightPt
  };
}

function parsePdfPageSelection(mode, customRange, currentPage, totalPages) {
  const maxP = Math.max(1, Number(totalPages) || 1);
  if (mode === 'current') {
    const p = Math.max(1, Math.min(maxP, parseInt(currentPage, 10) || 1));
    return [p];
  }
  if (mode === 'custom') {
    const raw = String(customRange || '').trim();
    if (!raw) throw new Error('Enter page numbers or ranges (for example: 1-3, 5).');
    const set = new Set();
    for (const part of raw.split(',')) {
      const token = part.trim();
      if (!token) continue;
      if (token.includes('-')) {
        const [aStr, bStr] = token.split('-');
        const a = parseInt(aStr.trim(), 10);
        const b = parseInt(bStr.trim(), 10);
        if (!Number.isFinite(a) || !Number.isFinite(b) || a < 1 || b < a) {
          throw new Error(`Invalid page range "${token}". Use format like 1-3, 5.`);
        }
        for (let p = a; p <= Math.min(b, maxP); p++) set.add(p);
      } else {
        const p = parseInt(token, 10);
        if (!Number.isFinite(p) || p < 1) {
          throw new Error(`Invalid page number "${token}".`);
        }
        if (p <= maxP) set.add(p);
      }
    }
    const sorted = Array.from(set).sort((a, b) => a - b);
    if (!sorted.length) throw new Error(`No pages matched within 1-${maxP}.`);
    return sorted.slice(0, 40);
  }
  const all = [];
  for (let p = 1; p <= Math.min(maxP, 40); p++) all.push(p);
  return all;
}

ipcMain.handle('pdf:inspect', async (_event, { filePath }) => {
  if (!filePath || !fs.existsSync(filePath)) {
    throw new Error('PDF file not found.');
  }
  return inspectPdfFileMetadata(filePath);
});

ipcMain.handle('pdf:to-images', async (_event, { filePath, format = 'png', pageMode = 'all', customRange = '', currentPage = 1, highDpi = true }) => {
  if (!filePath || !fs.existsSync(filePath)) {
    throw new Error('Select or open a valid PDF file first.');
  }
  const meta = inspectPdfFileMetadata(filePath);
  const pages = parsePdfPageSelection(pageMode, customRange, currentPage, meta.pageCount);
  const ext = String(format || 'png').toLowerCase() === 'jpg' ? 'jpg' : 'png';
  const mime = ext === 'jpg' ? 'image/jpeg' : 'image/png';
  const aspect = Math.max(0.45, Math.min(2.2, meta.widthPt / meta.heightPt));
  const targetH = highDpi ? 1480 : 1020;
  const targetW = Math.round(targetH * aspect);
  const baseName = sanitizeFilename(path.basename(filePath, path.extname(filePath)) || 'velo_pdf');
  const downloadsDir = getDownloadsDir();

  const renderWin = new BrowserWindow({
    width: targetW,
    height: targetH,
    show: false,
    backgroundColor: '#ffffff',
    paintWhenInitiallyHidden: true,
    webPreferences: {
      plugins: true,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false
    }
  });

  const exported = [];
  try {
    for (let i = 0; i < pages.length; i++) {
      const pageNum = pages[i];
      sendToRenderer('velo:pdf-export-progress', {
        current: i + 1,
        total: pages.length,
        pageNumber: pageNum
      });

      // Reset to about:blank so Chromium PDFium reliably re-seeks to #page=N
      await renderWin.loadURL('about:blank');
      const targetUrl = `${meta.fileUrl}#page=${pageNum}&toolbar=0&navpanes=0&scrollbar=0&view=Fit`;
      await renderWin.loadURL(targetUrl);
      await new Promise((r) => setTimeout(r, 650));

      const image = await renderWin.webContents.capturePage();
      const outBuf = ext === 'jpg' ? image.toJPEG(92) : image.toPNG();
      if (!outBuf || outBuf.length < 128) {
        throw new Error(`Could not render PDF page ${pageNum}.`);
      }

      const savePath = uniqueDestPath(downloadsDir, `${baseName}_page_${pageNum}.${ext}`);
      fs.writeFileSync(savePath, outBuf);
      const record = upsertDownloadRecord({
        id: crypto.randomUUID(),
        filename: path.basename(savePath),
        filePath: savePath,
        fileUrl: pathToFileURL(savePath).href,
        url: `velo://pdf-to-image/${encodeURIComponent(meta.filename)}#page=${pageNum}`,
        mimeType: mime,
        mediaType: 'image',
        receivedBytes: outBuf.length,
        totalBytes: outBuf.length,
        state: 'completed',
        createdAt: Date.now()
      });
      exported.push({ ...record, pageNumber: pageNum });
    }
  } finally {
    if (!renderWin.isDestroyed()) renderWin.close();
  }

  if (exported.length > 0) {
    showDownloadCompleteNotification(exported[0]);
  }
  return {
    sourceFilename: meta.filename,
    totalPages: meta.pageCount,
    exported
  };
});

ipcMain.handle('pdf:text-to-pdf', async (_event, { title, body }) => {
  const cleanBody = String(body || '').trim();
  if (!cleanBody) throw new Error('Enter note content to export as PDF.');
  const cleanTitle = String(title || 'Velo Note').trim() || 'Velo Note';
  const html = `<!doctype html><html><head><meta charset="utf-8"><style>
    @page { size: A4; margin: 16mm; }
    body { font-family: "Segoe UI", Arial, sans-serif; color: #0f172a; line-height: 1.65; }
    h1 { font-size: 20px; margin: 0 0 12px; padding-bottom: 8px; border-bottom: 1px solid #cbd5e1; }
    pre { white-space: pre-wrap; word-wrap: break-word; font-family: inherit; font-size: 13px; margin: 0; }
  </style></head><body><h1>${escapeHtmlText(cleanTitle)}</h1><pre>${escapeHtmlText(cleanBody)}</pre></body></html>`;

  const pdfBuf = await renderHtmlToPdfBuffer(html, 'A4');
  const baseName = sanitizeFilename(cleanTitle).replace(/\.pdf$/i, '');
  const savePath = uniqueDestPath(getDownloadsDir(), `${baseName}.pdf`);
  fs.writeFileSync(savePath, pdfBuf);

  return upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: 'velo://notes-pdf',
    mimeType: 'application/pdf',
    mediaType: 'pdf',
    receivedBytes: pdfBuf.length,
    totalBytes: pdfBuf.length,
    state: 'completed',
    createdAt: Date.now()
  });
});

// --- Webpage Screenshot (Visible & Full-Page Stitched), QR Save, Note TXT Export, Site Data Cleaner ---
async function stitchImageSlicesDataUrls(slices) {
  const stitchWin = new BrowserWindow({
    width: 120,
    height: 120,
    show: false,
    webPreferences: { contextIsolation: true, nodeIntegration: false }
  });
  try {
    await stitchWin.loadURL('data:text/html;charset=utf-8,<html><body><canvas id="c"></canvas></body></html>');
    const dataUrl = await stitchWin.webContents.executeJavaScript(`
      (async () => {
        const slices = ${JSON.stringify(slices)};
        const imgs = await Promise.all(slices.map((s) => new Promise((res, rej) => {
          const im = new Image();
          im.onload = () => res({ im, cropTop: s.cropTop || 0 });
          im.onerror = rej;
          im.src = s.dataUrl;
        })));
        const width = imgs[0].im.width;
        const totalHeight = imgs.reduce((sum, x) => sum + Math.max(0, x.im.height - x.cropTop), 0);
        const canvas = document.getElementById('c');
        canvas.width = width;
        canvas.height = Math.min(totalHeight, 16000);
        const ctx = canvas.getContext('2d');
        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, canvas.width, canvas.height);
        let y = 0;
        for (const item of imgs) {
          const drawH = item.im.height - item.cropTop;
          if (drawH > 0 && y < canvas.height) {
            ctx.drawImage(item.im, 0, item.cropTop, item.im.width, drawH, 0, y, width, drawH);
            y += drawH;
          }
        }
        return canvas.toDataURL('image/png');
      })();
    `);
    return dataUrl;
  } finally {
    if (!stitchWin.isDestroyed()) stitchWin.close();
  }
}

ipcMain.handle('page:capture-screenshot', async (_event, { webContentsId, title, mode = 'visible', format = 'png' }) => {
  const targetWc = webContents.fromId(Number(webContentsId));
  if (!targetWc || targetWc.isDestroyed()) {
    throw new Error('Open a webpage first to take a screenshot.');
  }
  const ext = String(format || 'png').toLowerCase() === 'jpg' ? 'jpg' : 'png';
  const mime = ext === 'jpg' ? 'image/jpeg' : 'image/png';
  const baseName = sanitizeFilename(`${title || 'velo_screenshot'}_${mode}_${Date.now()}`);
  let outBuf;

  if (mode === 'full') {
    const metrics = await targetWc.executeJavaScript(`(() => ({
      scrollY: window.scrollY || 0,
      innerH: window.innerHeight || 720,
      scrollH: Math.max(document.body.scrollHeight || 0, document.documentElement.scrollHeight || 0, window.innerHeight || 720),
      dpr: window.devicePixelRatio || 1
    }))()`);
    const maxSlices = 7;
    const stepH = Math.max(200, metrics.innerH);
    const totalH = Math.min(metrics.scrollH, stepH * maxSlices);
    const slices = [];
    let y = 0;
    try {
      while (y < totalH && slices.length < maxSlices) {
        const targetY = Math.min(y, Math.max(0, totalH - stepH));
        await targetWc.executeJavaScript(`window.scrollTo(0, ${targetY});`);
        await new Promise((r) => setTimeout(r, 180));
        const img = await targetWc.capturePage();
        const prevEnd = slices.length === 0 ? 0 : (slices.length * stepH);
        const overlapCss = slices.length === 0 ? 0 : Math.max(0, prevEnd - targetY);
        const cropTop = Math.round(overlapCss * (metrics.dpr || 1));
        slices.push({ dataUrl: img.toDataURL(), cropTop });
        if (targetY + stepH >= totalH) break;
        y += stepH;
      }
    } finally {
      await targetWc.executeJavaScript(`window.scrollTo(0, ${metrics.scrollY || 0});`).catch(() => {});
    }

    if (slices.length <= 1) {
      const single = await targetWc.capturePage();
      outBuf = ext === 'jpg' ? single.toJPEG(92) : single.toPNG();
    } else {
      const stitchedDataUrl = await stitchImageSlicesDataUrls(slices);
      const rawPng = Buffer.from(stitchedDataUrl.replace(/^data:image\/\w+;base64,/, ''), 'base64');
      if (ext === 'jpg') {
        const ni = nativeImage.createFromBuffer(rawPng);
        outBuf = ni.toJPEG(92);
      } else {
        outBuf = rawPng;
      }
    }
  } else {
    const img = await targetWc.capturePage();
    outBuf = ext === 'jpg' ? img.toJPEG(92) : img.toPNG();
  }

  const savePath = uniqueDestPath(getDownloadsDir(), `${baseName}.${ext}`);
  fs.writeFileSync(savePath, outBuf);
  const record = upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: targetWc.getURL(),
    mimeType: mime,
    mediaType: 'image',
    receivedBytes: outBuf.length,
    totalBytes: outBuf.length,
    state: 'completed',
    createdAt: Date.now()
  });
  showDownloadCompleteNotification(record);
  return record;
});

ipcMain.handle('qr:save-png', async (_event, { dataUrl, label }) => {
  if (!dataUrl || !String(dataUrl).startsWith('data:image/png;base64,')) {
    throw new Error('Invalid QR image data.');
  }
  const buf = Buffer.from(String(dataUrl).replace(/^data:image\/png;base64,/, ''), 'base64');
  const baseName = sanitizeFilename(`velo_qr_${label || Date.now()}`);
  const savePath = uniqueDestPath(getDownloadsDir(), `${baseName}.png`);
  fs.writeFileSync(savePath, buf);
  return upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: 'velo://qr-share',
    mimeType: 'image/png',
    mediaType: 'image',
    receivedBytes: buf.length,
    totalBytes: buf.length,
    state: 'completed',
    createdAt: Date.now()
  });
});

ipcMain.handle('files:save-text', async (_event, { title, content }) => {
  const baseName = sanitizeFilename(title || `velo_note_${Date.now()}`);
  const savePath = uniqueDestPath(getDownloadsDir(), `${baseName}.txt`);
  const buf = Buffer.from(String(content || ''), 'utf8');
  fs.writeFileSync(savePath, buf);
  return upsertDownloadRecord({
    id: crypto.randomUUID(),
    filename: path.basename(savePath),
    filePath: savePath,
    fileUrl: pathToFileURL(savePath).href,
    url: 'velo://quick-notes',
    mimeType: 'text/plain',
    mediaType: 'file',
    receivedBytes: buf.length,
    totalBytes: buf.length,
    state: 'completed',
    createdAt: Date.now()
  });
});

ipcMain.handle('site:clear-data', async (_event, { origin, scope = 'site' }) => {
  const ses = session.fromPartition('persist:velo-main');
  const storages = ['cookies', 'localstorage', 'indexdb', 'cachestorage', 'serviceworkers', 'shadercache'];
  if (scope === 'all') {
    await ses.clearCache();
    await ses.clearStorageData({ storages });
    return { ok: true, summary: 'Cleared all cookies, site storage, and browser cache.' };
  }
  if (!origin || !/^https?:\/\//i.test(origin)) {
    throw new Error('Open a website to clear data for its origin.');
  }
  await ses.clearStorageData({ origin, storages });
  return { ok: true, summary: `Cleared cookies and site storage for ${origin}.` };
});

// --- Real Internet Speed Test Meter ---
function httpsPing(url, signal) {
  return new Promise((resolve, reject) => {
    const start = performance.now();
    const req = https.get(url, { headers: { 'Cache-Control': 'no-store' } }, (res) => {
      res.resume();
      res.on('end', () => resolve(performance.now() - start));
    });
    req.on('error', reject);
    if (signal) {
      signal.addEventListener('abort', () => {
        req.destroy(new Error('Cancelled'));
      }, { once: true });
    }
  });
}

function httpsMeasureDownload(url, signal, onTick) {
  return new Promise((resolve, reject) => {
    const start = performance.now();
    let bytes = 0;
    let lastEmit = start;
    const req = https.get(url, { headers: { 'Cache-Control': 'no-store' } }, (res) => {
      if (res.statusCode && res.statusCode >= 400) {
        reject(new Error(`HTTP ${res.statusCode}`));
        return;
      }
      res.on('data', (chunk) => {
        bytes += chunk.length;
        const now = performance.now();
        if (now - lastEmit >= 120) {
          const secs = Math.max((now - start) / 1000, 0.01);
          onTick((bytes * 8) / (secs * 1e6));
          lastEmit = now;
        }
      });
      res.on('end', () => {
        const secs = Math.max((performance.now() - start) / 1000, 0.01);
        resolve((bytes * 8) / (secs * 1e6));
      });
    });
    req.on('error', reject);
    if (signal) {
      signal.addEventListener('abort', () => req.destroy(new Error('Cancelled')), { once: true });
    }
  });
}

function httpsMeasureUpload(url, totalBytes, signal, onTick) {
  return new Promise((resolve, reject) => {
    const payload = crypto.randomBytes(totalBytes);
    const start = performance.now();
    const req = https.request(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/octet-stream',
        'Content-Length': payload.length
      }
    }, (res) => {
      res.resume();
      res.on('end', () => {
        const secs = Math.max((performance.now() - start) / 1000, 0.01);
        const mbps = (payload.length * 8) / (secs * 1e6);
        onTick(mbps);
        resolve(mbps);
      });
    });
    req.on('error', reject);
    if (signal) {
      signal.addEventListener('abort', () => req.destroy(new Error('Cancelled')), { once: true });
    }
    const chunkSize = 128 * 1024;
    let offset = 0;
    const writeNext = () => {
      while (offset < payload.length) {
        const slice = payload.subarray(offset, Math.min(offset + chunkSize, payload.length));
        offset += slice.length;
        const ok = req.write(slice);
        const secs = Math.max((performance.now() - start) / 1000, 0.02);
        onTick((offset * 8) / (secs * 1e6));
        if (!ok) {
          req.once('drain', writeNext);
          return;
        }
      }
      req.end();
    };
    writeNext();
  });
}

ipcMain.handle('speedtest:run', async () => {
  if (activeSpeedTestAbort) {
    activeSpeedTestAbort.abort();
  }
  const ac = new AbortController();
  activeSpeedTestAbort = ac;

  try {
    // 1. Ping & Jitter
    sendToRenderer('velo:speedtest-progress', { phase: 'ping', mbps: 0, progress: 0.1 });
    const pings = [];
    for (let i = 0; i < 5; i++) {
      const ms = await httpsPing(`https://speed.cloudflare.com/__down?bytes=0&t=${Date.now()}_${i}`, ac.signal);
      pings.push(ms);
    }
    const avgPing = pings.reduce((a, b) => a + b, 0) / pings.length;
    let jitterSum = 0;
    for (let i = 1; i < pings.length; i++) jitterSum += Math.abs(pings[i] - pings[i - 1]);
    const jitter = pings.length > 1 ? jitterSum / (pings.length - 1) : 0;

    sendToRenderer('velo:speedtest-progress', {
      phase: 'download',
      pingMs: Math.round(avgPing),
      jitterMs: Math.round(jitter),
      mbps: 0,
      progress: 0.25
    });

    // 2. Download (10 MB)
    const downloadMbps = await httpsMeasureDownload(
      `https://speed.cloudflare.com/__down?bytes=10000000&t=${Date.now()}`,
      ac.signal,
      (liveMbps) => {
        sendToRenderer('velo:speedtest-progress', {
          phase: 'download',
          pingMs: Math.round(avgPing),
          jitterMs: Math.round(jitter),
          mbps: Number(liveMbps.toFixed(1)),
          progress: 0.55
        });
      }
    );

    // 3. Upload (4 MB)
    sendToRenderer('velo:speedtest-progress', {
      phase: 'upload',
      pingMs: Math.round(avgPing),
      jitterMs: Math.round(jitter),
      downloadMbps: Number(downloadMbps.toFixed(1)),
      mbps: 0,
      progress: 0.72
    });

    const uploadMbps = await httpsMeasureUpload(
      'https://speed.cloudflare.com/__up',
      4 * 1024 * 1024,
      ac.signal,
      (liveMbps) => {
        sendToRenderer('velo:speedtest-progress', {
          phase: 'upload',
          pingMs: Math.round(avgPing),
          jitterMs: Math.round(jitter),
          downloadMbps: Number(downloadMbps.toFixed(1)),
          mbps: Number(liveMbps.toFixed(1)),
          progress: 0.9
        });
      }
    );

    const result = {
      phase: 'done',
      pingMs: Math.round(avgPing),
      jitterMs: Math.round(jitter),
      downloadMbps: Number(downloadMbps.toFixed(1)),
      uploadMbps: Number(uploadMbps.toFixed(1)),
      testedAt: Date.now()
    };
    sendToRenderer('velo:speedtest-progress', result);
    return result;
  } finally {
    if (activeSpeedTestAbort === ac) activeSpeedTestAbort = null;
  }
});

ipcMain.handle('speedtest:cancel', () => {
  if (activeSpeedTestAbort) {
    activeSpeedTestAbort.abort();
    activeSpeedTestAbort = null;
  }
  return { ok: true };
});

// --- 3-Layer Multi-Layer Encrypted Password Vault (MLV2:) ---
function readPasswordVaultStore() {
  return readJsonSafe(PW_VAULT_PATH(), { config: null, items: [] });
}

ipcMain.handle('pw:status', () => {
  const store = readPasswordVaultStore();
  return {
    configured: Boolean(store.config),
    unlocked: Boolean(passwordMasterKey),
    count: Array.isArray(store.items) ? store.items.length : 0,
    keyFingerprint: store.config ? store.config.keyFingerprint : null,
    iterations: store.config ? store.config.iterations : cryptoEngine.KDF_ITERATIONS,
    windowsHelloEnabled: Boolean(store.windowsHello && store.windowsHello.enabled && store.windowsHello.protectedKeyBase64),
    lockReason: passwordMasterKey ? 'none' : pwLockReason
  };
});

ipcMain.handle('pw:setup', (_event, passphrase) => {
  if (!passphrase || passphrase.length < 6) {
    throw new Error('Master passphrase must be at least 6 characters.');
  }
  const { config, masterKey } = cryptoEngine.createVaultConfig(passphrase);
  if (passwordMasterKey) passwordMasterKey.fill(0);
  passwordMasterKey = masterKey;
  pwLockReason = 'none';
  writeJsonAtomic(PW_VAULT_PATH(), { config, items: [] });
  restartPwAutoLockTimer();
  return { ok: true, keyFingerprint: config.keyFingerprint };
});

function extractRegistrableDomain(raw) {
  const host = privacyShieldLib.normalizeHost(raw);
  if (!host) return '';
  const parts = host.split('.').filter(Boolean);
  if (parts.length <= 2) return host;
  const lastTwo = parts.slice(-2).join('.');
  const multiTlds = new Set(['co.uk', 'org.uk', 'ac.uk', 'com.au', 'co.jp', 'co.in', 'com.br', 'com.mx', 'co.nz']);
  if (multiTlds.has(lastTwo) && parts.length >= 3) {
    return parts.slice(-3).join('.');
  }
  return lastTwo;
}

function hashDomainForVault(domain) {
  return crypto.createHash('sha256').update(`velo-pw-domain:${domain}`).digest('hex').slice(0, 24);
}

function computeDomainHashes(siteUrl, siteName = '') {
  const candidates = new Set();
  const h1 = privacyShieldLib.normalizeHost(siteUrl);
  if (h1) {
    candidates.add(h1);
    const root1 = extractRegistrableDomain(h1);
    if (root1) candidates.add(root1);
  }
  if (!h1 && siteName && siteName.includes('.')) {
    const h2 = privacyShieldLib.normalizeHost(siteName);
    if (h2) {
      candidates.add(h2);
      const root2 = extractRegistrableDomain(h2);
      if (root2) candidates.add(root2);
    }
  }
  return Array.from(candidates).map(hashDomainForVault);
}

function backfillVaultDomainHashes() {
  if (!passwordMasterKey) return;
  const store = readPasswordVaultStore();
  if (!Array.isArray(store.items) || store.items.length === 0) return;
  let dirty = false;
  const nextItems = store.items.map((entry) => {
    if (Array.isArray(entry.domainHashes) && entry.domainHashes.length > 0) return entry;
    try {
      const payload = JSON.parse(cryptoEngine.decryptMultiLayer(entry.ciphertext, entry.iv, passwordMasterKey));
      const hashes = computeDomainHashes(payload.siteUrl || '', payload.siteName || '');
      if (hashes.length > 0) {
        dirty = true;
        return { ...entry, domainHashes: hashes };
      }
    } catch {}
    return entry;
  });
  if (dirty) {
    writeJsonAtomic(PW_VAULT_PATH(), { ...store, items: nextItems });
  }
}

ipcMain.handle('pw:unlock', (_event, passphrase) => {
  const store = readPasswordVaultStore();
  if (!store.config) throw new Error('Password vault is not set up yet.');
  const masterKey = cryptoEngine.verifyAndUnlockVault(passphrase || '', store.config);
  if (!masterKey) {
    throw new Error('Incorrect master passphrase.');
  }
  if (passwordMasterKey) passwordMasterKey.fill(0);
  passwordMasterKey = masterKey;
  pwLockReason = 'none';
  backfillVaultDomainHashes();
  restartPwAutoLockTimer();
  return { ok: true, keyFingerprint: store.config.keyFingerprint };
});

ipcMain.handle('pw:lock', () => {
  if (passwordMasterKey) {
    passwordMasterKey.fill(0);
    passwordMasterKey = null;
  }
  pwHibpBreachCache.clear();
  pwLockReason = 'manual';
  stopPwAutoLockTimer();
  return { ok: true };
});

ipcMain.handle('pw:get-autolock', () => {
  return {
    minutes: vaultAutoLockMinutes,
    lockOnBackground: vaultLockOnBackground,
    remainingSec: passwordMasterKey ? pwAutoLockRemainingSec : 0
  };
});

ipcMain.handle('pw:set-autolock', (_event, payload) => {
  const cur = readJsonSafe(STATE_DB_PATH(), {});
  if (payload && payload.minutes !== undefined) {
    const m = Number(payload.minutes);
    vaultAutoLockMinutes = !Number.isFinite(m) || m <= 0 ? 0 : Math.min(60, Math.max(1, Math.round(m)));
  }
  if (payload && typeof payload.lockOnBackground === 'boolean') {
    vaultLockOnBackground = payload.lockOnBackground;
  }
  writeJsonAtomic(STATE_DB_PATH(), {
    ...cur,
    vaultAutoLockMinutes,
    vaultLockOnBackground
  });
  if (passwordMasterKey) {
    restartPwAutoLockTimer();
  }
  return {
    minutes: vaultAutoLockMinutes,
    lockOnBackground: vaultLockOnBackground,
    remainingSec: passwordMasterKey ? pwAutoLockRemainingSec : 0
  };
});

ipcMain.handle('pw:touch-activity', () => {
  if (passwordMasterKey) {
    restartPwAutoLockTimer();
  }
  return { remainingSec: passwordMasterKey ? pwAutoLockRemainingSec : 0 };
});

function readDecryptedPasswordEntries() {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  const store = readPasswordVaultStore();
  return (store.items || []).map((entry) => {
    const jsonStr = cryptoEngine.decryptMultiLayer(entry.ciphertext, entry.iv, passwordMasterKey);
    const payload = JSON.parse(jsonStr);
    return {
      id: entry.id,
      siteName: payload.siteName || '',
      siteUrl: payload.siteUrl || '',
      username: payload.username || '',
      password: payload.password || '',
      notes: payload.notes || '',
      updatedAt: entry.updatedAt || Date.now()
    };
  });
}

ipcMain.handle('pw:list', () => {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  restartPwAutoLockTimer();
  return readDecryptedPasswordEntries();
});

ipcMain.handle('pw:audit', () => {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  restartPwAutoLockTimer();
  const entries = readDecryptedPasswordEntries();
  return passwordAuditor.analyzeVault(entries, Object.fromEntries(pwHibpBreachCache.entries()));
});

ipcMain.handle('pw:audit-hibp', async () => {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  restartPwAutoLockTimer();
  const entries = readDecryptedPasswordEntries();
  const counts = await passwordAuditor.checkHibpBreaches(entries);
  pwHibpBreachCache.clear();
  for (const [id, count] of Object.entries(counts)) {
    pwHibpBreachCache.set(id, count);
  }
  const report = passwordAuditor.analyzeVault(entries, counts);
  const exposedCount = Object.values(counts).filter((c) => c > 0).length;
  return { report, exposedCount };
});

ipcMain.handle('pw:save', (_event, item) => {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  restartPwAutoLockTimer();
  const store = readPasswordVaultStore();
  const id = item.id || crypto.randomUUID();
  const siteName = String(item.siteName || '').trim();
  const siteUrl = String(item.siteUrl || '').trim();
  const payload = JSON.stringify({
    siteName,
    siteUrl,
    username: String(item.username || '').trim(),
    password: String(item.password || ''),
    notes: String(item.notes || '').trim()
  });
  const encrypted = cryptoEngine.encryptMultiLayer(payload, passwordMasterKey);
  const record = {
    id,
    ciphertext: encrypted.ciphertext,
    iv: encrypted.iv,
    domainHashes: computeDomainHashes(siteUrl, siteName),
    updatedAt: Date.now()
  };
  const items = Array.isArray(store.items) ? store.items : [];
  const idx = items.findIndex((x) => x.id === id);
  if (idx >= 0) items[idx] = record;
  else items.unshift(record);
  pwHibpBreachCache.delete(id);
  writeJsonAtomic(PW_VAULT_PATH(), { ...store, items });
  return { ok: true, id };
});

ipcMain.handle('pw:match-url', (_event, rawUrl) => {
  const store = readPasswordVaultStore();
  const hostname = privacyShieldLib.normalizeHost(rawUrl);
  const configured = Boolean(store.config);
  if (!configured || !hostname) {
    return { configured, locked: !passwordMasterKey, hostname, matchCount: 0, matches: [] };
  }
  const targetHashes = new Set(computeDomainHashes(rawUrl));
  if (!passwordMasterKey) {
    const matchCount = (store.items || []).filter((entry) =>
      Array.isArray(entry.domainHashes) && entry.domainHashes.some((h) => targetHashes.has(h))
    ).length;
    return { configured: true, locked: true, hostname, matchCount, matches: [] };
  }
  const entries = readDecryptedPasswordEntries();
  const matches = entries.filter((entry) => {
    const entryHashes = computeDomainHashes(entry.siteUrl || '', entry.siteName || '');
    return entryHashes.some((h) => targetHashes.has(h));
  });
  return {
    configured: true,
    locked: false,
    hostname,
    matchCount: matches.length,
    matches
  };
});

ipcMain.handle('pw:upsert-captured', (_event, item = {}) => {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  restartPwAutoLockTimer();
  const siteUrl = String(item.siteUrl || '').trim();
  const hostname = privacyShieldLib.normalizeHost(siteUrl);
  const siteName = String(item.siteName || hostname || 'Website').trim();
  const username = String(item.username || '').trim();
  const password = String(item.password || '');
  if (!password) throw new Error('Password cannot be empty.');

  const entries = readDecryptedPasswordEntries();
  const targetHashes = new Set(computeDomainHashes(siteUrl, siteName));
  const existing = entries.find((e) => {
    const sameUser = String(e.username || '').trim().toLowerCase() === username.toLowerCase();
    const hashes = computeDomainHashes(e.siteUrl || '', e.siteName || '');
    return sameUser && hashes.some((h) => targetHashes.has(h));
  });

  const store = readPasswordVaultStore();
  const id = existing ? existing.id : crypto.randomUUID();
  const payload = JSON.stringify({
    siteName: existing ? (existing.siteName || siteName) : siteName,
    siteUrl: siteUrl || (existing ? existing.siteUrl : ''),
    username,
    password,
    notes: existing ? (existing.notes || '') : ''
  });
  const encrypted = cryptoEngine.encryptMultiLayer(payload, passwordMasterKey);
  const record = {
    id,
    ciphertext: encrypted.ciphertext,
    iv: encrypted.iv,
    domainHashes: computeDomainHashes(siteUrl || (existing ? existing.siteUrl : ''), siteName),
    updatedAt: Date.now()
  };
  const items = Array.isArray(store.items) ? store.items : [];
  const idx = items.findIndex((x) => x.id === id);
  if (idx >= 0) items[idx] = record;
  else items.unshift(record);
  pwHibpBreachCache.delete(id);
  writeJsonAtomic(PW_VAULT_PATH(), { ...store, items });
  return { ok: true, id, updated: Boolean(existing) };
});

ipcMain.handle('pw:delete', (_event, id) => {
  if (!passwordMasterKey) throw new Error('Vault is locked.');
  restartPwAutoLockTimer();
  const store = readPasswordVaultStore();
  const items = (store.items || []).filter((x) => x.id !== id);
  pwHibpBreachCache.delete(id);
  writeJsonAtomic(PW_VAULT_PATH(), { ...store, items });
  return { ok: true };
});

ipcMain.handle('pw:copy-secret', (_event, secret) => {
  if (passwordMasterKey) restartPwAutoLockTimer();
  const str = String(secret || '');
  clipboard.writeText(str);
  lastCopiedSecret = str;
  if (clipboardClearTimer) clearTimeout(clipboardClearTimer);
  clipboardClearTimer = setTimeout(() => {
    try {
      if (clipboard.readText() === lastCopiedSecret) {
        clipboard.writeText('');
      }
    } catch {}
    lastCopiedSecret = null;
  }, 30000);
  return { ok: true, clearSeconds: 30 };
});

ipcMain.handle('pw:generate', (_event, options) => {
  if (passwordMasterKey) restartPwAutoLockTimer();
  return cryptoEngine.generateSecret(options || {});
});

ipcMain.handle('pw:bio-status', async () => {
  const store = readPasswordVaultStore();
  const avail = await windowsHello.checkWindowsHelloAvailability();
  return {
    ...avail,
    enabled: Boolean(store.windowsHello && store.windowsHello.enabled && store.windowsHello.protectedKeyBase64)
  };
});

ipcMain.handle('pw:bio-enable', async () => {
  if (!passwordMasterKey) {
    throw new Error('Unlock the Password Vault with your Master Passphrase first.');
  }
  const avail = await windowsHello.checkWindowsHelloAvailability();
  if (!avail.available) {
    return { ok: false, canceled: false, error: avail.reason };
  }
  const verify = await windowsHello.requestWindowsHelloVerification('enable');
  if (!verify.verified) {
    return { ok: false, canceled: Boolean(verify.canceled), error: verify.error };
  }
  const protectedKeyBase64 = windowsHello.protectMasterKeyWithDpapi(passwordMasterKey);
  const store = readPasswordVaultStore();
  writeJsonAtomic(PW_VAULT_PATH(), {
    ...store,
    windowsHello: {
      enabled: true,
      protectedKeyBase64,
      enabledAt: Date.now()
    }
  });
  return { ok: true };
});

ipcMain.handle('pw:bio-disable', () => {
  const store = readPasswordVaultStore();
  const next = { ...store };
  delete next.windowsHello;
  writeJsonAtomic(PW_VAULT_PATH(), next);
  return { ok: true };
});

ipcMain.handle('pw:bio-unlock', async () => {
  const store = readPasswordVaultStore();
  if (!store.config) {
    return { ok: false, canceled: false, error: 'Password vault is not set up yet.' };
  }
  if (!store.windowsHello || !store.windowsHello.enabled || !store.windowsHello.protectedKeyBase64) {
    return { ok: false, canceled: false, error: 'Windows Hello unlock is not enabled for this vault.' };
  }
  const verify = await windowsHello.requestWindowsHelloVerification('unlock');
  if (!verify.verified) {
    return { ok: false, canceled: Boolean(verify.canceled), error: verify.error };
  }
  let candidateKey = null;
  try {
    candidateKey = windowsHello.unprotectMasterKeyWithDpapi(store.windowsHello.protectedKeyBase64);
    if (!cryptoEngine.verifyMasterKey(candidateKey, store.config)) {
      if (candidateKey) candidateKey.fill(0);
      const next = { ...store };
      delete next.windowsHello;
      writeJsonAtomic(PW_VAULT_PATH(), next);
      return {
        ok: false,
        canceled: false,
        error: 'Stored Windows Hello key could not verify this vault. Unlock with your Master Passphrase.'
      };
    }
    if (passwordMasterKey) passwordMasterKey.fill(0);
    passwordMasterKey = candidateKey;
    pwLockReason = 'none';
    backfillVaultDomainHashes();
    restartPwAutoLockTimer();
    return { ok: true, keyFingerprint: store.config.keyFingerprint };
  } catch (err) {
    if (candidateKey) candidateKey.fill(0);
    return {
      ok: false,
      canceled: false,
      error: err.message || 'Windows Hello decryption failed. Unlock with your Master Passphrase.'
    };
  }
});

// --- In-Browser Country VPN & Random Location Rotation Buffer ---
ipcMain.handle('vpn:get-state', () => {
  return vpnManager ? vpnManager.getPublicState() : null;
});

ipcMain.handle('vpn:refresh-servers', async () => {
  if (!vpnManager) return null;
  return vpnManager.refreshDirectory();
});

ipcMain.handle('vpn:connect-country', async (_event, countryCode) => {
  if (!vpnManager) return null;
  return vpnManager.connectCountry(countryCode);
});

ipcMain.handle('vpn:connect-server', async (_event, serverId) => {
  if (!vpnManager) return null;
  return vpnManager.connectServerById(serverId);
});

ipcMain.handle('vpn:disconnect', async () => {
  if (!vpnManager) return null;
  return vpnManager.disconnect();
});

ipcMain.handle('vpn:hop-now', async () => {
  if (!vpnManager) return null;
  return vpnManager.hopToRandomDifferentCountry();
});

ipcMain.handle('vpn:set-buffer', (_event, minutes) => {
  if (!vpnManager) return null;
  return vpnManager.setRotationBufferMinutes(minutes);
});

ipcMain.handle('vpn:add-custom', (_event, payload) => {
  if (!vpnManager) return { ok: false, error: 'VPN manager not initialized.' };
  return vpnManager.addCustomServer(payload);
});

ipcMain.handle('vpn:delete-custom', async (_event, serverId) => {
  if (!vpnManager) return null;
  return vpnManager.deleteCustomServer(serverId);
});

// --- Gemini AI Inline Page Translator ---
const TRANSLATE_PRIMARY_MODEL = 'gemini-4-hydrogen';
const TRANSLATE_FALLBACK_MODEL = 'gemini-3.5-flash-lite';

function getTranslateConfigInternal() {
  const saved = readJsonSafe(STATE_DB_PATH(), {});
  const savedKey = typeof saved.geminiApiKey === 'string' ? saved.geminiApiKey.trim() : '';
  const envKey = typeof process.env.GEMINI_API_KEY === 'string' ? process.env.GEMINI_API_KEY.trim() : '';
  const preferredLanguage = typeof saved.preferredTranslateLanguage === 'string' && saved.preferredTranslateLanguage
    ? saved.preferredTranslateLanguage
    : 'en';
  return {
    preferredLanguage,
    apiKey: savedKey || envKey,
    hasApiKey: Boolean(savedKey || envKey),
    keySource: savedKey ? 'settings' : (envKey ? 'env' : 'none')
  };
}

function callGeminiTranslateModel({ apiKey, model, thinkingLevel, timeoutMs, targetLanguageName, targetLanguageCode, segments }) {
  return new Promise((resolve, reject) => {
    const promptLines = [
      `Translate the following webpage UI and article text segments into ${targetLanguageName} (ISO code: ${targetLanguageCode}).`,
      'Rules:',
      '1. Preserve every numeric id exactly.',
      '2. Keep brand names, URLs, code snippets, numbers, and symbols accurate.',
      '3. Return ONLY valid JSON matching the schema with "detectedLanguage" (short English name like "Spanish", "Japanese", "English") and "translations" array of { "id": number, "text": string }.',
      '4. If a segment is already in the target language, keep it natural in the target language.',
      '',
      'Segments JSON:',
      JSON.stringify(segments)
    ];

    const bodyObj = {
      contents: [
        {
          role: 'user',
          parts: [{ text: promptLines.join('\n') }]
        }
      ],
      generationConfig: {
        temperature: 0.2,
        responseMimeType: 'application/json',
        responseSchema: {
          type: 'OBJECT',
          properties: {
            detectedLanguage: { type: 'STRING' },
            translations: {
              type: 'ARRAY',
              items: {
                type: 'OBJECT',
                properties: {
                  id: { type: 'INTEGER' },
                  text: { type: 'STRING' }
                },
                required: ['id', 'text']
              }
            }
          },
          required: ['detectedLanguage', 'translations']
        }
      }
    };
    if (thinkingLevel) {
      bodyObj.generationConfig.thinkingConfig = { thinkingLevel };
    }

    const payloadBuf = Buffer.from(JSON.stringify(bodyObj), 'utf8');
    const req = https.request(
      {
        hostname: 'generativelanguage.googleapis.com',
        port: 443,
        path: `/v1beta/models/${encodeURIComponent(model)}:generateContent`,
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Content-Length': payloadBuf.length,
          'x-goog-api-key': apiKey
        }
      },
      (res) => {
        const chunks = [];
        res.on('data', (chunk) => chunks.push(chunk));
        res.on('end', () => {
          const rawBody = Buffer.concat(chunks).toString('utf8');
          const status = res.statusCode || 0;
          if (status < 200 || status >= 300) {
            let errMsg = `Gemini API HTTP ${status}`;
            try {
              const parsedErr = JSON.parse(rawBody);
              if (parsedErr && parsedErr.error && parsedErr.error.message) {
                errMsg = parsedErr.error.message;
              }
            } catch {}
            const err = new Error(errMsg);
            err.statusCode = status;
            reject(err);
            return;
          }
          try {
            const responseJson = JSON.parse(rawBody);
            const parts = responseJson?.candidates?.[0]?.content?.parts || [];
            const textPart = parts.map((p) => p.text || '').join('').trim();
            if (!textPart) {
              reject(new Error('Gemini returned an empty translation response.'));
              return;
            }
            const cleaned = textPart
              .replace(/^```(?:json)?\s*/i, '')
              .replace(/\s*```$/i, '')
              .trim();
            const parsed = JSON.parse(cleaned);
            const list = Array.isArray(parsed.translations) ? parsed.translations : [];
            resolve({
              modelUsed: model,
              detectedLanguage: String(parsed.detectedLanguage || 'Detected'),
              translations: list
                .filter((item) => item && typeof item.id === 'number' && typeof item.text === 'string')
                .map((item) => ({ id: item.id, text: item.text }))
            });
          } catch (parseErr) {
            reject(new Error(`Failed to parse translation JSON: ${parseErr.message}`));
          }
        });
      }
    );

    req.setTimeout(timeoutMs, () => {
      const err = new Error('Translation request timed out.');
      err.code = 'ETIMEDOUT';
      req.destroy(err);
    });
    req.on('error', (err) => reject(err));
    req.write(payloadBuf);
    req.end();
  });
}

ipcMain.handle('translate:get-config', () => {
  const cfg = getTranslateConfigInternal();
  return {
    preferredLanguage: cfg.preferredLanguage,
    hasApiKey: cfg.hasApiKey,
    keySource: cfg.keySource
  };
});

ipcMain.handle('translate:set-config', (_event, payload = {}) => {
  const current = readJsonSafe(STATE_DB_PATH(), {});
  const next = { ...current };
  if (typeof payload.preferredLanguage === 'string' && payload.preferredLanguage.trim()) {
    next.preferredTranslateLanguage = payload.preferredLanguage.trim();
  }
  if (payload.clearApiKey === true) {
    delete next.geminiApiKey;
  } else if (typeof payload.geminiApiKey === 'string' && payload.geminiApiKey.trim()) {
    next.geminiApiKey = payload.geminiApiKey.trim();
  }
  writeJsonAtomic(STATE_DB_PATH(), next);
  const cfg = getTranslateConfigInternal();
  return {
    ok: true,
    preferredLanguage: cfg.preferredLanguage,
    hasApiKey: cfg.hasApiKey,
    keySource: cfg.keySource
  };
});

ipcMain.handle('translate:batch', async (_event, payload = {}) => {
  const cfg = getTranslateConfigInternal();
  if (!cfg.apiKey) {
    return {
      ok: false,
      needsApiKey: true,
      error: 'Gemini API key required. Open Settings to save your Gemini API key.'
    };
  }
  const targetLanguageCode = String(payload.targetLanguageCode || cfg.preferredLanguage || 'en');
  const targetLanguageName = String(payload.targetLanguageName || 'English');
  const segments = Array.isArray(payload.segments)
    ? payload.segments
        .filter((s) => s && typeof s.id === 'number' && typeof s.text === 'string' && s.text.trim())
        .slice(0, 60)
    : [];

  if (segments.length === 0) {
    return { ok: true, detectedLanguage: targetLanguageName, translations: [] };
  }

  try {
    const primaryRes = await callGeminiTranslateModel({
      apiKey: cfg.apiKey,
      model: TRANSLATE_PRIMARY_MODEL,
      thinkingLevel: 'LOW',
      timeoutMs: 25000,
      targetLanguageName,
      targetLanguageCode,
      segments
    });
    return { ok: true, ...primaryRes };
  } catch (primaryErr) {
    const status = primaryErr && primaryErr.statusCode;
    const shouldFailover =
      primaryErr.code === 'ETIMEDOUT' ||
      status === 429 ||
      status === 503 ||
      status === 504 ||
      status === 404 ||
      status === 400;
    if (!shouldFailover) {
      return { ok: false, error: primaryErr.message || 'Translation failed.' };
    }
    try {
      const fallbackRes = await callGeminiTranslateModel({
        apiKey: cfg.apiKey,
        model: TRANSLATE_FALLBACK_MODEL,
        thinkingLevel: 'MINIMAL',
        timeoutMs: 35000,
        targetLanguageName,
        targetLanguageCode,
        segments
      });
      return { ok: true, ...fallbackRes };
    } catch (fallbackErr) {
      return {
        ok: false,
        error: fallbackErr.message || primaryErr.message || 'Translation failed on both Gemini models.'
      };
    }
  }
});

// --- EasyList Privacy Shield IPC ---
ipcMain.handle('shield:get-status', (_event, payload = {}) => {
  if (!privacyShield) return { enabled: adBlockEnabled, totalBlocked: totalBlockedCount, tabStats: { blocked: 0, topDomains: [], recent: [] } };
  return privacyShield.getStatus(payload || {});
});

ipcMain.handle('shield:update-config', (_event, partial = {}) => {
  if (!privacyShield) return { enabled: adBlockEnabled };
  const next = privacyShield.updateConfig(partial || {});
  adBlockEnabled = Boolean(next.enabled);
  const cur = readJsonSafe(STATE_DB_PATH(), {});
  writeJsonAtomic(STATE_DB_PATH(), { ...cur, adBlockEnabled });
  return next;
});

ipcMain.handle('shield:toggle-site', (_event, hostOrUrl) => {
  if (!privacyShield) return { ok: false };
  return privacyShield.toggleSitePaused(hostOrUrl);
});

ipcMain.handle('shield:add-rule', (_event, rule) => {
  if (!privacyShield) return { ok: false };
  return privacyShield.addCustomRule(rule);
});

ipcMain.handle('shield:remove-rule', (_event, rule) => {
  if (!privacyShield) return { ok: false };
  return privacyShield.removeCustomRule(rule);
});

ipcMain.handle('shield:refresh-lists', async () => {
  if (!privacyShield) return { ok: false, error: 'Privacy Shield not initialized.' };
  const mainSession = session.fromPartition('persist:velo-main');
  return privacyShield.refreshFilterLists(mainSession);
});

ipcMain.handle('shield:get-cosmetic-css', (_event, pageUrl) => {
  if (!privacyShield) return '';
  return privacyShield.getCosmeticCss(pageUrl);
});

ipcMain.handle('shield:clear-tab', (_event, webContentsId) => {
  if (privacyShield) privacyShield.clearTabStats(webContentsId);
  return { ok: true };
});

// --- App Version & GitHub Releases Update Checker IPC ---
function resolveConfiguredReleaseRepo(explicitRepo) {
  const saved = readJsonSafe(STATE_DB_PATH(), {});
  const pkgRepo = typeof appPkg.repository === 'string'
    ? appPkg.repository
    : (appPkg.repository && appPkg.repository.url ? appPkg.repository.url : '');
  return updateChecker.normalizeRepoSlug(explicitRepo || saved.githubReleaseRepo || pkgRepo || '');
}

ipcMain.handle('app:get-info', () => {
  const saved = readJsonSafe(STATE_DB_PATH(), {});
  return {
    name: appPkg.build ? appPkg.build.productName : 'Velo Browser',
    version: app.getVersion() || appPkg.version || '1.0.0',
    electronVersion: process.versions.electron || '',
    chromeVersion: CHROME_IDENTITY.chromeVersion,
    githubReleaseRepo: resolveConfiguredReleaseRepo(''),
    lastUpdateCheck: saved.lastUpdateCheck || null
  };
});

ipcMain.handle('app:check-updates', async (_event, payload = {}) => {
  const currentVersion = app.getVersion() || appPkg.version || '1.0.0';
  const rawSlug = payload && typeof payload.repoSlug === 'string' ? payload.repoSlug : '';
  const slug = resolveConfiguredReleaseRepo(rawSlug);
  const cur = readJsonSafe(STATE_DB_PATH(), {});
  if (payload && typeof payload.repoSlug === 'string') {
    cur.githubReleaseRepo = updateChecker.normalizeRepoSlug(payload.repoSlug);
  }
  const result = await updateChecker.checkForGitHubUpdate({
    repoSlug: slug,
    currentVersion
  });
  writeJsonAtomic(STATE_DB_PATH(), {
    ...cur,
    lastUpdateCheck: {
      ok: Boolean(result.ok),
      updateAvailable: Boolean(result.updateAvailable),
      latestVersion: result.latestVersion || currentVersion,
      checkedAt: result.checkedAt
    }
  });
  return result;
});

// --- Universal Google Sign-In & OAuth Compatibility IPC ---
ipcMain.handle('auth:open-google-window', (_event, payload = {}) => {
  const {
    url = '',
    fallbackUrl = '',
    originatingUrl = '',
    webContentsId = null,
    isPrivate = false
  } = payload || {};
  const sourceWc = webContentsId ? webContents.fromId(Number(webContentsId)) : null;
  return openGoogleAuthPopupWindow({
    url,
    fallbackUrl,
    originatingUrl,
    sourceWebContents: sourceWc,
    isPrivate: Boolean(isPrivate)
  });
});

ipcMain.handle('auth:open-external-https', async (_event, rawUrl) => {
  if (!googleAuthCompat.isSafeExternalHttpsUrl(rawUrl)) {
    throw new Error('Only secure HTTPS links can be opened in your system browser.');
  }
  await shell.openExternal(String(rawUrl).trim());
  return { ok: true };
});
