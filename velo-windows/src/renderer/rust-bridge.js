/**
 * Velo Windows Dual-Runtime Bridge (Tauri v2 Native Rust Backend <-> Electron Fallback)
 * Exposes `window.veloRust` for instant native Rust ad-blocking, QR SVG encoding,
 * 3-layer AES-256-GCM vault cryptography, parallel media probing/downloads,
 * PDF page-range parsing, and HTTPS speed testing.
 */
(function initVeloRustBridge() {
  'use strict';

  function getTauriInvoke() {
    if (typeof window !== 'undefined' && window.__TAURI__ && window.__TAURI__.core && typeof window.__TAURI__.core.invoke === 'function') {
      return window.__TAURI__.core.invoke;
    }
    return null;
  }

  function isRustBackendAvailable() {
    return getTauriInvoke() !== null;
  }

  async function invokeRust(command, args) {
    const invoker = getTauriInvoke();
    if (!invoker) {
      throw new Error('Native Rust backend is only active when launched via Tauri.');
    }
    return invoker(command, args || {});
  }

  window.veloRust = {
    isAvailable: isRustBackendAvailable,
    adblockEvaluate: (requestUrl, pageHost, enabled) =>
      invokeRust('adblock_evaluate', { requestUrl, pageHost, enabled }),
    adblockToggleAllowlist: (host) =>
      invokeRust('adblock_toggle_allowlist', { host }),
    adblockSetCustomRules: (hosts) =>
      invokeRust('adblock_set_custom_rules', { hosts }),
    adblockStats: () =>
      invokeRust('adblock_stats'),
    qrGenerateSvg: (content, quietZone = 4) =>
      invokeRust('qr_generate_svg', { content, quietZone }),
    vaultInit: (passphrase) =>
      invokeRust('vault_init', { passphrase }),
    vaultUnlock: (passphrase, bundle) =>
      invokeRust('vault_unlock', { passphrase, bundle }),
    vaultLock: () =>
      invokeRust('vault_lock'),
    vaultEncryptSecret: (plaintext) =>
      invokeRust('vault_encrypt_secret', { plaintext }),
    vaultDecryptSecret: (blob) =>
      invokeRust('vault_decrypt_secret', { blob }),
    mediaProbeStream: (url, referer = null, userAgent = null) =>
      invokeRust('media_probe_stream', { url, referer, userAgent }),
    mediaDownloadFile: (url, suggestedName = null, referer = null, userAgent = null) =>
      invokeRust('media_download_file', { url, suggestedName, referer, userAgent }),
    pdfParsePageRange: (mode, customRange, currentPage, pageCount) =>
      invokeRust('pdf_parse_page_range', { mode, customRange, currentPage, pageCount }),
    speedtestRun: () =>
      invokeRust('speedtest_run'),
    getDownloadsDir: () =>
      invokeRust('system_get_downloads_dir')
  };
})();
