'use strict';

const { contextBridge, ipcRenderer } = require('electron');

function onEvent(channel, handler) {
  const listener = (_event, payload) => handler(payload);
  ipcRenderer.on(channel, listener);
  return () => ipcRenderer.removeListener(channel, listener);
}

contextBridge.exposeInMainWorld('velo', {
  // State & Window
  loadState: () => ipcRenderer.invoke('state:load'),
  saveState: (partial) => ipcRenderer.invoke('state:save', partial),
  setContentProtection: (enabled) => ipcRenderer.invoke('window:set-content-protection', enabled),
  getSystemTelemetry: () => ipcRenderer.invoke('system:telemetry'),

  // Downloads & Media
  listDownloads: () => ipcRenderer.invoke('downloads:list'),
  downloadUrl: (payload) => ipcRenderer.invoke('downloads:url', payload),
  downloadImageFormat: (payload) => ipcRenderer.invoke('downloads:image-format', payload),
  downloadAllMedia: (payload) => ipcRenderer.invoke('downloads:batch', payload),
  cancelDownload: (id) => ipcRenderer.invoke('downloads:cancel', id),
  listInterceptedStreams: (webContentsId) => ipcRenderer.invoke('streams:list', webContentsId),
  clearInterceptedStreams: (webContentsId) => ipcRenderer.invoke('streams:clear', webContentsId),
  probeStreamMetadata: (payload) => ipcRenderer.invoke('streams:probe', payload),
  downloadStream: (payload) => ipcRenderer.invoke('streams:download', payload),
  openExternalFile: (filePath) => ipcRenderer.invoke('downloads:open-external', filePath),
  showInFolder: (filePath) => ipcRenderer.invoke('downloads:show-in-folder', filePath),
  deleteDownload: (id) => ipcRenderer.invoke('downloads:delete', id),

  // Floating Always-on-Top PiP & Pro Media Player
  openFloatingPip: (payload) => ipcRenderer.invoke('pip:open', payload),
  closeFloatingPip: () => ipcRenderer.invoke('pip:close'),
  saveVideoSnapshot: (payload) => ipcRenderer.invoke('media:save-snapshot', payload),
  pickSubtitleFile: () => ipcRenderer.invoke('media:pick-subtitle'),
  readTextFile: (filePath) => ipcRenderer.invoke('media:read-text-file', filePath),
  readRawYuvFile: (filePath) => ipcRenderer.invoke('media:read-raw-yuv', filePath),
  transcodeCompatVideo: (filePath) => ipcRenderer.invoke('media:transcode-compat', filePath),

  // PDF, Screenshot, QR, Notes & Site Data Tools
  printWebviewToPdf: (payload) => ipcRenderer.invoke('pdf:print-webview', payload),
  pickLocalFiles: (payload) => ipcRenderer.invoke('files:pick', payload),
  imagesToPdf: (payload) => ipcRenderer.invoke('pdf:images-to-pdf', payload),
  inspectPdf: (payload) => ipcRenderer.invoke('pdf:inspect', payload),
  pdfToImages: (payload) => ipcRenderer.invoke('pdf:to-images', payload),
  textToPdf: (payload) => ipcRenderer.invoke('pdf:text-to-pdf', payload),
  captureScreenshot: (payload) => ipcRenderer.invoke('page:capture-screenshot', payload),
  saveQrPng: (payload) => ipcRenderer.invoke('qr:save-png', payload),
  saveTextFile: (payload) => ipcRenderer.invoke('files:save-text', payload),
  clearSiteData: (payload) => ipcRenderer.invoke('site:clear-data', payload),

  // Real Internet Speed Test
  runSpeedTest: () => ipcRenderer.invoke('speedtest:run'),
  cancelSpeedTest: () => ipcRenderer.invoke('speedtest:cancel'),

  // 3-Layer Encrypted Password Vault
  pwStatus: () => ipcRenderer.invoke('pw:status'),
  pwSetup: (passphrase) => ipcRenderer.invoke('pw:setup', passphrase),
  pwUnlock: (passphrase) => ipcRenderer.invoke('pw:unlock', passphrase),
  pwLock: () => ipcRenderer.invoke('pw:lock'),
  pwList: () => ipcRenderer.invoke('pw:list'),
  pwSave: (item) => ipcRenderer.invoke('pw:save', item),
  pwDelete: (id) => ipcRenderer.invoke('pw:delete', id),
  pwCopySecret: (secret) => ipcRenderer.invoke('pw:copy-secret', secret),
  pwGenerate: (options) => ipcRenderer.invoke('pw:generate', options),
  pwBioStatus: () => ipcRenderer.invoke('pw:bio-status'),
  pwBioEnable: () => ipcRenderer.invoke('pw:bio-enable'),
  pwBioDisable: () => ipcRenderer.invoke('pw:bio-disable'),
  pwBioUnlock: () => ipcRenderer.invoke('pw:bio-unlock'),
  pwGetAutoLock: () => ipcRenderer.invoke('pw:get-autolock'),
  pwSetAutoLock: (payload) => ipcRenderer.invoke('pw:set-autolock', payload),
  pwTouchActivity: () => ipcRenderer.invoke('pw:touch-activity'),
  pwAudit: () => ipcRenderer.invoke('pw:audit'),
  pwAuditHibp: () => ipcRenderer.invoke('pw:audit-hibp'),
  pwMatchUrl: (url) => ipcRenderer.invoke('pw:match-url', url),
  pwUpsertCaptured: (item) => ipcRenderer.invoke('pw:upsert-captured', item),

  // EasyList Privacy Shield & Cosmetic Blocker
  shieldGetStatus: (payload) => ipcRenderer.invoke('shield:get-status', payload),
  shieldUpdateConfig: (partial) => ipcRenderer.invoke('shield:update-config', partial),
  shieldToggleSite: (hostOrUrl) => ipcRenderer.invoke('shield:toggle-site', hostOrUrl),
  shieldAddRule: (rule) => ipcRenderer.invoke('shield:add-rule', rule),
  shieldRemoveRule: (rule) => ipcRenderer.invoke('shield:remove-rule', rule),
  shieldRefreshLists: () => ipcRenderer.invoke('shield:refresh-lists'),
  shieldGetCosmeticCss: (pageUrl) => ipcRenderer.invoke('shield:get-cosmetic-css', pageUrl),
  shieldClearTab: (webContentsId) => ipcRenderer.invoke('shield:clear-tab', webContentsId),

  // App Version & GitHub Releases Update Checker
  appGetInfo: () => ipcRenderer.invoke('app:get-info'),
  appCheckUpdates: (payload) => ipcRenderer.invoke('app:check-updates', payload),

  // In-Browser Country VPN & Random Location Rotation Buffer
  vpnGetState: () => ipcRenderer.invoke('vpn:get-state'),
  vpnRefreshServers: () => ipcRenderer.invoke('vpn:refresh-servers'),
  vpnConnectCountry: (countryCode) => ipcRenderer.invoke('vpn:connect-country', countryCode),
  vpnConnectServer: (serverId) => ipcRenderer.invoke('vpn:connect-server', serverId),
  vpnDisconnect: () => ipcRenderer.invoke('vpn:disconnect'),
  vpnHopNow: () => ipcRenderer.invoke('vpn:hop-now'),
  vpnSetBuffer: (minutes) => ipcRenderer.invoke('vpn:set-buffer', minutes),
  vpnAddCustom: (payload) => ipcRenderer.invoke('vpn:add-custom', payload),
  vpnDeleteCustom: (serverId) => ipcRenderer.invoke('vpn:delete-custom', serverId),

  // Gemini AI Inline Page Translator
  translateGetConfig: () => ipcRenderer.invoke('translate:get-config'),
  translateSetConfig: (config) => ipcRenderer.invoke('translate:set-config', config),
  translateBatch: (payload) => ipcRenderer.invoke('translate:batch', payload),

  // Google / GitHub OAuth Compatibility Helpers
  openGoogleAuthWindow: (payload) => ipcRenderer.invoke('auth:open-google-window', payload),
  openExternalHttps: (url) => ipcRenderer.invoke('auth:open-external-https', url),

  // Events
  onTrackerBlocked: (cb) => onEvent('velo:tracker-blocked', cb),
  onDownloadUpdated: (cb) => onEvent('velo:download-updated', cb),
  onStreamsUpdated: (cb) => onEvent('velo:streams-updated', cb),
  onSpeedTestProgress: (cb) => onEvent('velo:speedtest-progress', cb),
  onOpenExternalTarget: (cb) => onEvent('velo:open-external-target', cb),
  onVaultsAutoLocked: (cb) => onEvent('velo:vaults-auto-locked', cb),
  onPwAutoLockTick: (cb) => onEvent('velo:pw-autolock-tick', cb),
  onVpnStateUpdated: (cb) => onEvent('velo:vpn-state-updated', cb),
  onWindowMinimized: (cb) => onEvent('velo:window-minimized', cb),
  onPipReturned: (cb) => onEvent('velo:pip-returned', cb),
  onPipClosed: (cb) => onEvent('velo:pip-closed', cb),
  onPdfExportProgress: (cb) => onEvent('velo:pdf-export-progress', cb),
  onGoogleAuthCompleted: (cb) => onEvent('velo:google-auth-completed', cb)
});
