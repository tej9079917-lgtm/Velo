'use strict';

/**
 * Universal Google Sign-In & OAuth compatibility helpers for Velo Browser (Windows).
 *
 * Root cause of `accounts.google.com/v3/signin/rejected` ("This browser or app may not be secure"):
 * Spoofing a Firefox User-Agent on a Chromium (Blink + V8) engine creates an immediate
 * fingerprint contradiction (`navigator.userAgentData`, `navigator.vendor`, V8 stack signatures,
 * and Chromium Client Hints disagree with Firefox) that Google BotGuard rejects instantly.
 *
 * Instead, Velo presents an authentic, internally consistent Google Chrome Desktop identity
 * across every website (stripping Electron/app markers and `X-Requested-With`, aligning
 * `Sec-CH-UA*` headers with the exact bundled Chromium version), preserves `window.opener`
 * on OAuth popups, and provides a clean fallback for any website if Google still enforces
 * an embedded-browser restriction.
 */

function parseHostname(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return '';
  try {
    return new URL(rawUrl).hostname.toLowerCase();
  } catch {
    return '';
  }
}

function isGoogleAuthHost(hostname) {
  const h = String(hostname || '').trim().toLowerCase();
  if (!h) return false;
  return (
    h === 'accounts.google.com' ||
    h.startsWith('accounts.google.') ||
    h === 'accounts.youtube.com' ||
    h === 'oauth2.googleapis.com' ||
    h === 'myaccount.google.com' ||
    h === 'gsi.google.com' ||
    h === 'apis.google.com' ||
    h === 'identitytoolkit.googleapis.com' ||
    h === 'securetoken.googleapis.com'
  );
}

function isOAuthFlowHost(hostname) {
  const h = String(hostname || '').trim().toLowerCase();
  if (!h) return false;
  if (isGoogleAuthHost(h)) return true;
  return (
    h === 'gstatic.com' ||
    h.endsWith('.gstatic.com') ||
    h === 'googleusercontent.com' ||
    h.endsWith('.googleusercontent.com') ||
    h === 'googleapis.com' ||
    h.endsWith('.googleapis.com') ||
    h === 'recaptcha.net' ||
    h.endsWith('.recaptcha.net') ||
    h === 'google.com' ||
    h.endsWith('.google.com') ||
    h === 'hcaptcha.com' ||
    h.endsWith('.hcaptcha.com') ||
    h === 'challenges.cloudflare.com' ||
    h === 'turnstile.cloudflare.com'
  );
}

function isPopupOAuthUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return false;
  const trimmed = rawUrl.trim();
  if (!trimmed || trimmed === 'about:blank') return true;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'https:') return false;
    const h = parsed.hostname.toLowerCase();
    const p = parsed.pathname.toLowerCase();
    const q = parsed.search.toLowerCase();
    if (isGoogleAuthHost(h)) return true;
    if (
      h === 'login.microsoftonline.com' ||
      h === 'appleid.apple.com' ||
      h.endsWith('.firebaseapp.com') ||
      h.endsWith('.web.app')
    ) {
      return true;
    }
    if (
      p.includes('/oauth') ||
      p.includes('/__/auth/') ||
      p.includes('/signin/oauth') ||
      p.includes('/auth/google') ||
      p.includes('/google_oauth') ||
      q.includes('client_id=') ||
      q.includes('redirect_uri=')
    ) {
      return true;
    }
    return false;
  } catch {
    return false;
  }
}

function isGoogleSignInRejectedUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return false;
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== 'https:') return false;
    if (!isGoogleAuthHost(parsed.hostname)) return false;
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

function isSafeExternalHttpsUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return false;
  try {
    const parsed = new URL(rawUrl.trim());
    return parsed.protocol === 'https:' && Boolean(parsed.hostname);
  } catch {
    return false;
  }
}

/**
 * Given a rejected Google Sign-In URL and optional tracked OAuth/originating site URLs,
 * pick the cleanest HTTPS entry point so the dedicated native auth window or system browser
 * restarts a fresh un-rejected OAuth flow for any website.
 */
function resolveGoogleAuthStartUrl(currentUrl, fallbackStartUrl, originatingSiteUrl = '') {
  if (isSafeExternalHttpsUrl(currentUrl) && !isGoogleSignInRejectedUrl(currentUrl)) {
    return String(currentUrl).trim();
  }
  if (isSafeExternalHttpsUrl(fallbackStartUrl) && !isGoogleSignInRejectedUrl(fallbackStartUrl)) {
    return String(fallbackStartUrl).trim();
  }
  if (isSafeExternalHttpsUrl(originatingSiteUrl) && !isGoogleSignInRejectedUrl(originatingSiteUrl)) {
    return String(originatingSiteUrl).trim();
  }
  if (isSafeExternalHttpsUrl(currentUrl)) {
    try {
      const parsed = new URL(currentUrl);
      const continueParam = parsed.searchParams.get('continue') || parsed.searchParams.get('redirect_uri');
      if (continueParam && isSafeExternalHttpsUrl(continueParam) && !isGoogleSignInRejectedUrl(continueParam)) {
        return continueParam;
      }
      return 'https://accounts.google.com/AccountChooser';
    } catch {
      return 'https://accounts.google.com/AccountChooser';
    }
  }
  return 'https://accounts.google.com/AccountChooser';
}

function rewriteRequestHeadersForAuthAndChrome(details, headers, chromeIdentity) {
  if (!headers || typeof headers !== 'object') return null;

  let uaKey = 'User-Agent';
  for (const k of Object.keys(headers)) {
    if (k.toLowerCase() === 'user-agent') {
      uaKey = k;
      break;
    }
  }

  const reqHost = parseHostname(details && details.url);

  // Strip Electron/app markers unconditionally
  let ua = String(headers[uaKey] || '');
  if (!ua || /electron\/|velo-browser/i.test(ua)) {
    ua = chromeIdentity.ua;
    headers[uaKey] = ua;
  }

  // Always enforce coherent Desktop Chrome identity on Google Auth hosts so Blink/V8 matches HTTP headers
  if (isGoogleAuthHost(reqHost)) {
    ua = chromeIdentity.ua;
    headers[uaKey] = ua;
  }

  // Always strip X-Requested-With markers that identify embedded webviews/shells
  for (const k of Object.keys(headers)) {
    if (k.toLowerCase() === 'x-requested-with') {
      delete headers[k];
    }
  }

  const isDesktopChrome = /Chrome\/\d+/i.test(ua) && !/Mobile|Android|iPhone|iPad|Firefox\//i.test(ua);
  const isNonChromium = /Firefox\/|iPhone|iPad/i.test(ua) && !/Chrome\//i.test(ua);

  if (isDesktopChrome || isNonChromium) {
    for (const k of Object.keys(headers)) {
      const lk = k.toLowerCase();
      if (
        lk === 'sec-ch-ua' ||
        lk === 'sec-ch-ua-full-version-list' ||
        lk === 'sec-ch-ua-mobile' ||
        lk === 'sec-ch-ua-platform' ||
        lk === 'sec-ch-ua-platform-version'
      ) {
        delete headers[k];
      }
    }
  }

  if (isDesktopChrome) {
    headers['Sec-CH-UA'] = chromeIdentity.secChUa;
    headers['Sec-CH-UA-Full-Version-List'] = chromeIdentity.secChUaFullVersionList;
    headers['Sec-CH-UA-Mobile'] = '?0';
    headers['Sec-CH-UA-Platform'] = '"Windows"';
    if (chromeIdentity.secChUaPlatformVersion) {
      headers['Sec-CH-UA-Platform-Version'] = chromeIdentity.secChUaPlatformVersion;
    }
  }

  return headers;
}

module.exports = {
  parseHostname,
  isGoogleAuthHost,
  isOAuthFlowHost,
  isPopupOAuthUrl,
  isGoogleSignInRejectedUrl,
  isSafeExternalHttpsUrl,
  resolveGoogleAuthStartUrl,
  rewriteRequestHeadersForAuthAndChrome
};
