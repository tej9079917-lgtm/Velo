'use strict';

/**
 * Domain-scoped Google Auth compatibility helpers for Velo Browser (Windows).
 *
 * Google Sign-In's BotGuard rejects embedded Chromium `<webview>` containers with
 * `accounts.google.com/v3/signin/rejected` ("This browser or app may not be secure")
 * when Chromium Client Hints (`Sec-CH-UA*`) and embedded webview signatures appear.
 *
 * Scoping a clean desktop Firefox User-Agent and stripping `Sec-CH-UA*` + `X-Requested-With`
 * strictly to Google Auth hosts resolves embedded sign-in without disturbing Chrome-dependent
 * apps like WhatsApp Web, Spotify, or GitHub.
 */

const GOOGLE_AUTH_FIREFOX_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0';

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
    h === 'myaccount.google.com'
  );
}

function isOAuthFlowHost(hostname) {
  const h = String(hostname || '').trim().toLowerCase();
  if (!h) return false;
  if (isGoogleAuthHost(h)) return true;
  return (
    h === 'github.com' ||
    h.endsWith('.github.com') ||
    h === 'gstatic.com' ||
    h.endsWith('.gstatic.com') ||
    h === 'googleusercontent.com' ||
    h.endsWith('.googleusercontent.com') ||
    h === 'googleapis.com' ||
    h.endsWith('.googleapis.com') ||
    h === 'recaptcha.net' ||
    h.endsWith('.recaptcha.net') ||
    h === 'google.com' ||
    h.endsWith('.google.com')
  );
}

function isGoogleSignInRejectedUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return false;
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== 'https:') return false;
    if (!isGoogleAuthHost(parsed.hostname)) return false;
    const p = parsed.pathname.toLowerCase();
    return p.includes('/signin/rejected') || p.endsWith('/rejected');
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
 * Given a rejected Google Sign-In URL and an optional tracked OAuth start URL,
 * pick the cleanest HTTPS entry point so the dedicated native auth window starts
 * a fresh un-rejected OAuth flow instead of re-loading `/signin/rejected`.
 */
function resolveGoogleAuthStartUrl(currentUrl, fallbackStartUrl) {
  if (isSafeExternalHttpsUrl(currentUrl) && !isGoogleSignInRejectedUrl(currentUrl)) {
    return String(currentUrl).trim();
  }
  if (isSafeExternalHttpsUrl(fallbackStartUrl) && !isGoogleSignInRejectedUrl(fallbackStartUrl)) {
    return String(fallbackStartUrl).trim();
  }
  if (isSafeExternalHttpsUrl(currentUrl)) {
    try {
      const parsed = new URL(currentUrl);
      const continueParam = parsed.searchParams.get('continue');
      if (continueParam && isSafeExternalHttpsUrl(continueParam) && !isGoogleSignInRejectedUrl(continueParam)) {
        return continueParam;
      }
      // Strip `/v3/signin/rejected` down to interactive Google AccountChooser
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

  // Domain-scoped Google Auth compatibility profile: clean Firefox UA, zero Chromium Client Hints
  if (isGoogleAuthHost(reqHost)) {
    headers[uaKey] = GOOGLE_AUTH_FIREFOX_UA;
    for (const k of Object.keys(headers)) {
      const lk = k.toLowerCase();
      if (lk === 'sec-ch-ua' || lk.startsWith('sec-ch-ua-') || lk === 'x-requested-with') {
        delete headers[k];
      }
    }
    return headers;
  }

  let ua = String(headers[uaKey] || '');
  if (!ua || /electron\/|velo-browser/i.test(ua)) {
    ua = chromeIdentity.ua;
    headers[uaKey] = ua;
  }

  // Always strip Electron/app X-Requested-With markers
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
        lk === 'sec-ch-ua-platform'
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
  }

  return headers;
}

module.exports = {
  GOOGLE_AUTH_FIREFOX_UA,
  parseHostname,
  isGoogleAuthHost,
  isOAuthFlowHost,
  isGoogleSignInRejectedUrl,
  isSafeExternalHttpsUrl,
  resolveGoogleAuthStartUrl,
  rewriteRequestHeadersForAuthAndChrome
};
