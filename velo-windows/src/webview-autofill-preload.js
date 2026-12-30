'use strict';

/**
 * Velo Webview Password Autofill & Credential Capture Preload
 * Runs isolated inside every <webview> (contextIsolation: true, nodeIntegration: false).
 * Communicates strictly with the host Velo renderer via ipcRenderer.sendToHost.
 */

const { ipcRenderer } = require('electron');

const USERNAME_SELECTOR = [
  'input[type="email"]',
  'input[autocomplete="username"]',
  'input[autocomplete="email"]',
  'input[type="text"][name*="user" i]',
  'input[type="text"][name*="email" i]',
  'input[type="text"][name*="login" i]',
  'input[type="text"][id*="user" i]',
  'input[type="text"][id*="email" i]',
  'input[type="text"][id*="login" i]',
  'input[type="text"][placeholder*="email" i]',
  'input[type="text"][placeholder*="user" i]',
  'input[type="tel"][autocomplete="username"]',
  'input[type="text"]'
].join(', ');

function isVisibleInput(el) {
  if (!el || el.disabled || el.readOnly) return false;
  const style = window.getComputedStyle(el);
  if (!style || style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') {
    return false;
  }
  const rect = el.getBoundingClientRect();
  return rect.width > 12 && rect.height > 10;
}

function findPasswordInputs(root = document) {
  try {
    return Array.from(root.querySelectorAll('input[type="password"]')).filter(isVisibleInput);
  } catch {
    return [];
  }
}

function findUsernameInputFor(pwInput) {
  const scope = (pwInput && pwInput.form) || (pwInput && pwInput.closest('form, main, section, [role="dialog"]')) || document;
  const candidates = Array.from(scope.querySelectorAll(USERNAME_SELECTOR)).filter((el) => {
    if (!isVisibleInput(el)) return false;
    if (el === pwInput) return false;
    const type = String(el.type || 'text').toLowerCase();
    if (type === 'hidden' || type === 'password' || type === 'search' || type === 'checkbox' || type === 'radio') {
      return false;
    }
    const nameOrId = `${el.name || ''} ${el.id || ''} ${el.placeholder || ''}`.toLowerCase();
    if (/\b(search|captcha|otp|totp|2fa|code|searchbox)\b/.test(nameOrId)) return false;
    return true;
  });

  if (candidates.length === 0) return null;

  // Prefer explicit email/username inputs that appear before the password field
  const ranked = candidates.sort((a, b) => {
    const score = (el) => {
      let s = 0;
      const t = String(el.type || '').toLowerCase();
      const ac = String(el.autocomplete || '').toLowerCase();
      const meta = `${el.name || ''} ${el.id || ''} ${el.placeholder || ''}`.toLowerCase();
      if (ac === 'username' || ac === 'email') s += 40;
      if (t === 'email') s += 30;
      if (/email|user|login|account|handle/.test(meta)) s += 20;
      if (pwInput && (a.compareDocumentPosition(pwInput) & Node.DOCUMENT_POSITION_FOLLOWING)) s += 10;
      return s;
    };
    return score(b) - score(a);
  });

  return ranked[0] || null;
}

function setNativeInputValue(inputEl, value) {
  if (!inputEl) return false;
  const strVal = String(value || '');
  try {
    const proto = window.HTMLInputElement && window.HTMLInputElement.prototype;
    const descriptor = proto && Object.getOwnPropertyDescriptor(proto, 'value');
    if (descriptor && typeof descriptor.set === 'function') {
      descriptor.set.call(inputEl, strVal);
    } else {
      inputEl.value = strVal;
    }
    inputEl.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
    inputEl.dispatchEvent(new Event('change', { bubbles: true, cancelable: true }));
    return true;
  } catch {
    return false;
  }
}

let lastNotifiedSignature = '';
let detectTimer = null;

function notifyFormPresence() {
  if (!/^https?:$/i.test(window.location.protocol)) return;
  const pwInputs = findPasswordInputs();
  const hasPasswordField = pwInputs.length > 0;
  const userInput = hasPasswordField ? findUsernameInputFor(pwInputs[0]) : null;
  const sig = `${window.location.origin}|${window.location.pathname}|${hasPasswordField}|${Boolean(userInput)}`;
  if (sig === lastNotifiedSignature) return;
  lastNotifiedSignature = sig;
  try {
    ipcRenderer.sendToHost('velo:login-form-detected', {
      url: window.location.href,
      origin: window.location.origin,
      hostname: window.location.hostname,
      title: document.title || window.location.hostname,
      hasPasswordField,
      hasUsernameField: Boolean(userInput)
    });
  } catch {}
}

function scheduleFormDetection() {
  if (detectTimer) clearTimeout(detectTimer);
  detectTimer = setTimeout(notifyFormPresence, 260);
}

let lastCapturedKey = '';
function captureCredentialsFromContext(rootEl) {
  if (!/^https?:$/i.test(window.location.protocol)) return;
  const scope = rootEl && typeof rootEl.querySelectorAll === 'function' ? rootEl : document;
  let pwInputs = findPasswordInputs(scope);
  if (pwInputs.length === 0 && scope !== document) {
    pwInputs = findPasswordInputs(document);
  }
  const activePw = pwInputs.find((inp) => String(inp.value || '').trim().length >= 3);
  if (!activePw) return;

  const password = String(activePw.value || '');
  const userInput = findUsernameInputFor(activePw);
  const username = userInput ? String(userInput.value || '').trim() : '';

  const dedupKey = `${window.location.hostname}|${username}|${password.length}`;
  if (dedupKey === lastCapturedKey) return;
  lastCapturedKey = dedupKey;
  setTimeout(() => {
    if (lastCapturedKey === dedupKey) lastCapturedKey = '';
  }, 5000);

  try {
    ipcRenderer.sendToHost('velo:login-submitted', {
      url: window.location.href,
      origin: window.location.origin,
      hostname: window.location.hostname,
      siteName: (document.title || window.location.hostname).slice(0, 80),
      username,
      password
    });
  } catch {}
}

ipcRenderer.on('velo:autofill-apply', (_event, payload) => {
  if (!payload) return;
  const pwInputs = findPasswordInputs(document);
  const pwInput = pwInputs[0] || null;
  const userInput = pwInput ? findUsernameInputFor(pwInput) : findUsernameInputFor(null);
  let filledCount = 0;

  if (userInput && payload.username) {
    userInput.focus();
    if (setNativeInputValue(userInput, payload.username)) filledCount += 1;
  }
  if (pwInput && payload.password) {
    pwInput.focus();
    if (setNativeInputValue(pwInput, payload.password)) filledCount += 1;
  }

  try {
    ipcRenderer.sendToHost('velo:autofill-result', {
      filled: filledCount > 0,
      filledUsername: Boolean(userInput && payload.username),
      filledPassword: Boolean(pwInput && payload.password)
    });
  } catch {}
});

function installListeners() {
  scheduleFormDetection();

  document.addEventListener('submit', (e) => {
    captureCredentialsFromContext(e.target);
  }, true);

  document.addEventListener('click', (e) => {
    const btn = e.target && e.target.closest ? e.target.closest('button, input[type="submit"], [role="button"]') : null;
    if (!btn) return;
    const form = btn.closest('form') || document;
    captureCredentialsFromContext(form);
  }, true);

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && e.target && e.target.tagName === 'INPUT' && e.target.type === 'password') {
      captureCredentialsFromContext(e.target.form || document);
    }
  }, true);

  try {
    const observer = new MutationObserver(() => scheduleFormDetection());
    if (document.documentElement) {
      observer.observe(document.documentElement, { childList: true, subtree: true });
    }
  } catch {}
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', installListeners, { once: true });
} else {
  installListeners();
}
