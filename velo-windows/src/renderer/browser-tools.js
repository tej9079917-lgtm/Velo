'use strict';

/**
 * Velo Browser Toolkit Engine (Windows):
 * - Offline ISO QR Code Generator + PNG Saver
 * - Fixed PDF-to-Image Exporter (PNG/JPG, All/Current/Custom pages, Thumbnail preview)
 * - Reader Mode + Web Speech TTS
 * - Quick Notes / Web Clipper (TXT & PDF export)
 * - Find in Page, Per-Tab Zoom, Mute Tab, Dark Webpages, User-Agent Switcher,
 *   Auto-Refresh Timer, Webpage Screenshots (Visible & Full-Page),
 *   Recently Closed Tabs, Quick Tab Search, and Site Data Cleaner
 */
window.createVeloBrowserTools = function createVeloBrowserTools(ctx) {
  const {
    velo, $, el, clearChildren, toast, openModal, closeModal,
    state, tabWebviews, NEWTAB_URL, getActiveTab, getActiveWebContentsId,
    selectTab, createTab, closeTab, renderTabs, syncNavChrome,
    persistState, openImageViewer, openPdfViewer, refreshDownloads
  } = ctx;

  // =========================================================================
  // 1. PURE OFFLINE QR CODE ENCODER (Model 2, Byte Mode, ECC-L, Versions 1-10)
  // =========================================================================
  const QR_VER_SPECS = [
    null,
    { size: 21, totalCw: 26, ecPerBlock: 7, blocks: [19], align: [] },
    { size: 25, totalCw: 44, ecPerBlock: 10, blocks: [34], align: [6, 18] },
    { size: 29, totalCw: 70, ecPerBlock: 15, blocks: [55], align: [6, 22] },
    { size: 33, totalCw: 100, ecPerBlock: 20, blocks: [80], align: [6, 26] },
    { size: 37, totalCw: 134, ecPerBlock: 26, blocks: [108], align: [6, 30] },
    { size: 41, totalCw: 172, ecPerBlock: 18, blocks: [68, 68], align: [6, 34] },
    { size: 45, totalCw: 196, ecPerBlock: 20, blocks: [78, 78], align: [6, 22, 38] },
    { size: 49, totalCw: 242, ecPerBlock: 24, blocks: [97, 97], align: [6, 24, 42] },
    { size: 53, totalCw: 292, ecPerBlock: 30, blocks: [116, 116], align: [6, 26, 46] },
    { size: 57, totalCw: 346, ecPerBlock: 18, blocks: [68, 68, 69, 69], align: [6, 28, 50] }
  ];

  // GF(256) lookup tables for Reed-Solomon (primitive poly 0x11d)
  const GF_EXP = new Uint8Array(512);
  const GF_LOG = new Uint8Array(256);
  (() => {
    let x = 1;
    for (let i = 0; i < 255; i++) {
      GF_EXP[i] = x;
      GF_LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11d;
    }
    for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
  })();

  function gfMul(a, b) {
    if (a === 0 || b === 0) return 0;
    return GF_EXP[GF_LOG[a] + GF_LOG[b]];
  }

  function rsGeneratorPoly(degree) {
    let poly = [1];
    for (let i = 0; i < degree; i++) {
      const next = new Array(poly.length + 1).fill(0);
      const factor = GF_EXP[i];
      for (let j = 0; j < poly.length; j++) {
        next[j] ^= poly[j];
        next[j + 1] ^= gfMul(poly[j], factor);
      }
      poly = next;
    }
    return poly;
  }

  function rsEncode(data, ecCount) {
    const gen = rsGeneratorPoly(ecCount);
    const res = new Uint8Array(ecCount);
    for (let i = 0; i < data.length; i++) {
      const factor = data[i] ^ res[0];
      res.copyWithin(0, 1);
      res[ecCount - 1] = 0;
      if (factor !== 0) {
        for (let j = 0; j < ecCount; j++) {
          res[j] ^= gfMul(gen[j + 1], factor);
        }
      }
    }
    return res;
  }

  function generateQrMatrix(text) {
    const bytes = new TextEncoder().encode(String(text || '').slice(0, 270));
    let ver = 1;
    while (ver < QR_VER_SPECS.length) {
      const spec = QR_VER_SPECS[ver];
      const dataCap = spec.blocks.reduce((a, b) => a + b, 0);
      const countBits = ver <= 9 ? 8 : 16;
      const neededBits = 4 + countBits + bytes.length * 8;
      if (neededBits <= dataCap * 8) break;
      ver++;
    }
    if (ver >= QR_VER_SPECS.length) ver = QR_VER_SPECS.length - 1;
    const spec = QR_VER_SPECS[ver];
    const dataCap = spec.blocks.reduce((a, b) => a + b, 0);
    const countBits = ver <= 9 ? 8 : 16;
    const maxBytes = Math.floor((dataCap * 8 - 4 - countBits) / 8);
    const payload = bytes.slice(0, maxBytes);

    // Build bitstream: Byte Mode (0100), Length, Data, Terminator, Pad
    const bits = [];
    const pushBits = (val, len) => {
      for (let i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1);
    };
    pushBits(0b0100, 4);
    pushBits(payload.length, countBits);
    for (const b of payload) pushBits(b, 8);
    const totalDataBits = dataCap * 8;
    for (let i = 0; i < 4 && bits.length < totalDataBits; i++) bits.push(0);
    while (bits.length % 8 !== 0) bits.push(0);
    const padBytes = [0xec, 0x11];
    let padIdx = 0;
    while (bits.length < totalDataBits) {
      pushBits(padBytes[padIdx % 2], 8);
      padIdx++;
    }

    const dataCodewords = new Uint8Array(dataCap);
    for (let i = 0; i < dataCap; i++) {
      let b = 0;
      for (let j = 0; j < 8; j++) b = (b << 1) | bits[i * 8 + j];
      dataCodewords[i] = b;
    }

    // Split into blocks & compute RS parity
    const dataBlocks = [];
    const ecBlocks = [];
    let offset = 0;
    for (const len of spec.blocks) {
      const slice = dataCodewords.slice(offset, offset + len);
      offset += len;
      dataBlocks.push(slice);
      ecBlocks.push(rsEncode(slice, spec.ecPerBlock));
    }

    // Interleave data & EC codewords
    const finalBytes = [];
    const maxBlockLen = Math.max(...spec.blocks);
    for (let i = 0; i < maxBlockLen; i++) {
      for (const blk of dataBlocks) if (i < blk.length) finalBytes.push(blk[i]);
    }
    for (let i = 0; i < spec.ecPerBlock; i++) {
      for (const ec of ecBlocks) finalBytes.push(ec[i]);
    }

    // Construct matrix
    const size = spec.size;
    const mod = Array.from({ length: size }, () => new Uint8Array(size));
    const isFunc = Array.from({ length: size }, () => new Uint8Array(size));

    const setFunc = (r, c, dark) => {
      if (r < 0 || c < 0 || r >= size || c >= size) return;
      mod[r][c] = dark ? 1 : 0;
      isFunc[r][c] = 1;
    };

    const drawFinder = (r0, c0) => {
      for (let dr = -1; dr <= 7; dr++) {
        for (let dc = -1; dc <= 7; dc++) {
          const r = r0 + dr;
          const c = c0 + dc;
          if (r < 0 || c < 0 || r >= size || c >= size) continue;
          const inside = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
          const dark = inside && (
            dr === 0 || dr === 6 || dc === 0 || dc === 6 ||
            (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4)
          );
          setFunc(r, c, dark);
        }
      }
    };

    drawFinder(0, 0);
    drawFinder(0, size - 7);
    drawFinder(size - 7, 0);

    // Timing patterns
    for (let i = 8; i < size - 8; i++) {
      setFunc(6, i, i % 2 === 0);
      setFunc(i, 6, i % 2 === 0);
    }

    // Alignment patterns
    for (const r of spec.align) {
      for (const c of spec.align) {
        if ((r === 6 && c === 6) || (r === 6 && c === size - 7) || (r === size - 7 && c === 6)) continue;
        for (let dr = -2; dr <= 2; dr++) {
          for (let dc = -2; dc <= 2; dc++) {
            const dark = Math.max(Math.abs(dr), Math.abs(dc)) !== 1;
            setFunc(r + dr, c + dc, dark);
          }
        }
      }
    }

    // Reserve format & version info areas
    for (let i = 0; i <= 8; i++) {
      if (!isFunc[8][i]) setFunc(8, i, false);
      if (!isFunc[i][8]) setFunc(i, 8, false);
    }
    for (let i = size - 8; i < size; i++) {
      setFunc(8, i, false);
      setFunc(i, 8, false);
    }
    setFunc(size - 8, 8, true); // Dark module

    if (ver >= 7) {
      // BCH(18,6) version info
      let vBits = ver << 12;
      let rem = vBits;
      for (let i = 17; i >= 12; i--) if ((rem >>> i) & 1) rem ^= 0x1f25 << (i - 12);
      const info = vBits | rem;
      for (let i = 0; i < 18; i++) {
        const bit = Boolean((info >>> i) & 1);
        const r = Math.floor(i / 3);
        const c = size - 11 + (i % 3);
        setFunc(r, c, bit);
        setFunc(c, r, bit);
      }
    }

    // Place data bits zig-zag
    let bitIndex = 0;
    const totalBits = finalBytes.length * 8;
    let upward = true;
    for (let right = size - 1; right >= 1; right -= 2) {
      if (right === 6) right = 5;
      for (let step = 0; step < size; step++) {
        const r = upward ? (size - 1 - step) : step;
        for (let dx = 0; dx < 2; dx++) {
          const c = right - dx;
          if (!isFunc[r][c]) {
            let dark = 0;
            if (bitIndex < totalBits) {
              dark = (finalBytes[bitIndex >>> 3] >>> (7 - (bitIndex & 7))) & 1;
              bitIndex++;
            }
            mod[r][c] = dark;
          }
        }
      }
      upward = !upward;
    }

    // Apply Mask 0 ((r + c) % 2 === 0) and write BCH(15,5) format bits for ECC-L (01) + Mask 0 (000)
    const maskId = 0;
    for (let r = 0; r < size; r++) {
      for (let c = 0; c < size; c++) {
        if (!isFunc[r][c] && ((r + c) % 2 === 0)) {
          mod[r][c] ^= 1;
        }
      }
    }

    const fmtData = (0b01 << 3) | maskId;
    let fmtRem = fmtData << 10;
    for (let i = 14; i >= 10; i--) if ((fmtRem >>> i) & 1) fmtRem ^= 0x537 << (i - 10);
    const fmtBits = ((fmtData << 10) | fmtRem) ^ 0x5412;

    const getFmt = (i) => ((fmtBits >>> i) & 1) === 1;
    // Top-left around finder
    for (let i = 0; i <= 5; i++) mod[8][i] = getFmt(14 - i) ? 1 : 0;
    mod[8][7] = getFmt(8) ? 1 : 0;
    mod[8][8] = getFmt(7) ? 1 : 0;
    mod[7][8] = getFmt(6) ? 1 : 0;
    for (let i = 0; i <= 5; i++) mod[5 - i][8] = getFmt(5 - i) ? 1 : 0;
    // Bottom-left & top-right
    for (let i = 0; i <= 6; i++) mod[size - 1 - i][8] = getFmt(14 - i) ? 1 : 0;
    for (let i = 0; i <= 7; i++) mod[8][size - 8 + i] = getFmt(7 - i) ? 1 : 0;

    return { size, matrix: mod };
  }

  function renderQrToCanvas(canvas, text) {
    const { size, matrix } = generateQrMatrix(text);
    const quiet = 4;
    const total = size + quiet * 2;
    const scale = Math.max(4, Math.floor(240 / total));
    const px = total * scale;
    canvas.width = px;
    canvas.height = px;
    const c = canvas.getContext('2d');
    c.fillStyle = '#ffffff';
    c.fillRect(0, 0, px, px);
    c.fillStyle = '#0f172a';
    for (let r = 0; r < size; r++) {
      for (let col = 0; col < size; col++) {
        if (matrix[r][col]) {
          c.fillRect((col + quiet) * scale, (r + quiet) * scale, scale, scale);
        }
      }
    }
  }

  // =========================================================================
  // 2. USER-AGENT PRESETS & DARK WEBPAGE CSS INJECTOR
  // =========================================================================
  const USER_AGENTS = {
    default: { label: 'Default (Velo Chromium)', ua: '' },
    desktop: {
      label: 'Desktop Chrome (Win11)',
      ua: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
    },
    mobile: {
      label: 'Mobile Android Chrome',
      ua: 'Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'
    },
    iphone: {
      label: 'iPhone Safari (iOS 18)',
      ua: 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1'
    },
    firefox: {
      label: 'Desktop Firefox',
      ua: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:132.0) Gecko/20100101 Firefox/132.0'
    }
  };

  const DARK_WEBPAGE_CSS = `
    html { filter: invert(0.92) hue-rotate(180deg) !important; background: #111 !important; }
    img, video, picture, canvas, svg image, iframe, [style*="background-image"] {
      filter: invert(1) hue-rotate(180deg) !important;
    }
  `;

  async function applyDarkWebpageToTab(tab) {
    if (!tab) return;
    const wv = tabWebviews.get(tab.id);
    if (!wv) return;
    try {
      if (tab.darkWebCssKey) {
        await wv.removeInsertedCSS(tab.darkWebCssKey).catch(() => {});
        tab.darkWebCssKey = null;
      }
      if (tab.darkWebPage) {
        tab.darkWebCssKey = await wv.insertCSS(DARK_WEBPAGE_CSS);
      }
    } catch {}
  }

  function applyZoomToTab(tab) {
    if (!tab) return;
    const wv = tabWebviews.get(tab.id);
    const z = Math.max(50, Math.min(200, Number(tab.zoomPercent) || 100));
    tab.zoomPercent = z;
    if (wv) {
      try { wv.setZoomFactor(z / 100); } catch {}
    }
    syncToolsUi();
  }

  function applyMuteToTab(tab) {
    if (!tab) return;
    const wv = tabWebviews.get(tab.id);
    if (wv) {
      try { wv.setAudioMuted(Boolean(tab.isMuted)); } catch {}
    }
    renderTabs();
    syncToolsUi();
  }

  function getCleanDefaultUa() {
    const stripped = String(navigator.userAgent || '')
      .replace(/\s*velo[-a-z0-9]*\/[^\s]+/gi, '')
      .replace(/\s*Electron\/[^\s]+/gi, '')
      .replace(/\s{2,}/g, ' ')
      .trim();
    if (/Chrome\/\d+/i.test(stripped) && !/Electron/i.test(stripped)) {
      return stripped;
    }
    return USER_AGENTS.desktop.ua;
  }

  function applyUserAgentToTab(tab, modeKey) {
    if (!tab) return;
    const preset = USER_AGENTS[modeKey] || USER_AGENTS.default;
    tab.userAgentMode = modeKey in USER_AGENTS ? modeKey : 'default';
    const wv = tabWebviews.get(tab.id);
    if (wv && tab.url && tab.url !== NEWTAB_URL) {
      try {
        wv.setUserAgent(preset.ua || getCleanDefaultUa());
        wv.reload();
      } catch {}
    }
    syncToolsUi();
    toast(`User-Agent switched to ${preset.label}`);
  }

  // =========================================================================
  // 3. PER-TAB AUTO-REFRESH TIMER
  // =========================================================================
  const autoRefreshTimers = new Map();

  function clearTabAutoRefresh(tabId) {
    const handle = autoRefreshTimers.get(tabId);
    if (handle) {
      clearInterval(handle);
      autoRefreshTimers.delete(tabId);
    }
  }

  function setTabAutoRefresh(tab, intervalSec) {
    if (!tab) return;
    clearTabAutoRefresh(tab.id);
    const sec = Math.max(0, Number(intervalSec) || 0);
    tab.autoRefreshSec = sec;
    tab.autoRefreshRemaining = sec;
    if (sec > 0) {
      const h = setInterval(() => {
        const liveTab = state.tabs.find((t) => t.id === tab.id);
        if (!liveTab || !liveTab.autoRefreshSec) {
          clearTabAutoRefresh(tab.id);
          return;
        }
        liveTab.autoRefreshRemaining = Math.max(0, (liveTab.autoRefreshRemaining || liveTab.autoRefreshSec) - 1);
        if (liveTab.autoRefreshRemaining <= 0) {
          liveTab.autoRefreshRemaining = liveTab.autoRefreshSec;
          const wv = tabWebviews.get(liveTab.id);
          if (wv && liveTab.url && liveTab.url !== NEWTAB_URL) {
            try { wv.reload(); } catch {}
          }
        }
        if (liveTab.id === state.activeTabId) {
          syncToolsUi();
        }
        renderTabs();
      }, 1000);
      autoRefreshTimers.set(tab.id, h);
      toast(`Auto-refresh set every ${sec >= 60 ? `${sec / 60}m` : `${sec}s`}`);
    } else {
      toast('Auto-refresh turned off');
    }
    renderTabs();
    syncToolsUi();
  }

  // =========================================================================
  // 4. FIND IN PAGE CONTROLLER (Ctrl+F)
  // =========================================================================
  const findState = { open: false, query: '', active: 0, total: 0 };

  function openFindBar() {
    const tab = getActiveTab();
    if (!tab || tab.url === NEWTAB_URL) {
      toast('Open a webpage first to use Find in Page.');
      return;
    }
    findState.open = true;
    $('find-in-page-bar').classList.remove('hidden');
    const inp = $('find-in-page-input');
    inp.focus();
    inp.select();
  }

  function closeFindBar() {
    findState.open = false;
    findState.query = '';
    findState.active = 0;
    findState.total = 0;
    $('find-in-page-bar').classList.add('hidden');
    $('find-in-page-count').textContent = '0 / 0';
    const tab = getActiveTab();
    const wv = tab && tabWebviews.get(tab.id);
    if (wv) {
      try { wv.stopFindInPage('clearSelection'); } catch {}
    }
  }

  function runFindInPage(forward = true, findNext = false) {
    const tab = getActiveTab();
    const wv = tab && tabWebviews.get(tab.id);
    const q = $('find-in-page-input').value;
    findState.query = q;
    if (!wv || !q) {
      if (wv) try { wv.stopFindInPage('clearSelection'); } catch {}
      $('find-in-page-count').textContent = '0 / 0';
      return;
    }
    try {
      wv.findInPage(q, { forward, findNext });
    } catch {}
  }

  function attachWebviewToolListeners(tab, wv) {
    wv.addEventListener('found-in-page', (e) => {
      if (tab.id !== state.activeTabId || !e.result) return;
      findState.active = e.result.activeMatchOrdinal || 0;
      findState.total = e.result.matches || 0;
      $('find-in-page-count').textContent = `${findState.active} / ${findState.total}`;
    });
    wv.addEventListener('did-finish-load', () => {
      if (tab.zoomPercent && tab.zoomPercent !== 100) {
        try { wv.setZoomFactor(tab.zoomPercent / 100); } catch {}
      }
      if (tab.isMuted) {
        try { wv.setAudioMuted(true); } catch {}
      }
      if (tab.darkWebPage) {
        applyDarkWebpageToTab(tab).catch(() => {});
      }
    });
  }

  // =========================================================================
  // 5. READER MODE + WEB SPEECH TTS
  // =========================================================================
  const readerState = { title: '', url: '', paragraphs: [], speaking: false, fontSize: 17, theme: 'dark', font: 'serif' };

  function stopReaderTts() {
    readerState.speaking = false;
    try { window.speechSynthesis.cancel(); } catch {}
    const btn = $('btn-reader-tts');
    if (btn) btn.textContent = 'Read Aloud';
  }

  function applyReaderStyle() {
    const body = $('reader-article-body');
    const card = $('reader-modal-window');
    if (!body || !card) return;
    body.style.fontSize = `${readerState.fontSize}px`;
    body.style.fontFamily = readerState.font === 'serif'
      ? 'Georgia, "Times New Roman", serif'
      : (readerState.font === 'mono' ? 'Consolas, monospace' : '"Segoe UI", sans-serif');
    card.setAttribute('data-reader-theme', readerState.theme);
  }

  async function openReaderMode() {
    const tab = getActiveTab();
    const wv = tab && tabWebviews.get(tab.id);
    if (!tab || tab.url === NEWTAB_URL || !wv) {
      toast('Open an article or webpage first to use Reader Mode.');
      return;
    }
    const script = `
      (() => {
        const root = document.querySelector('article, main, [role="main"]') || document.body;
        const rawNodes = Array.from(root.querySelectorAll('h1, h2, h3, p, li, blockquote'));
        const paras = [];
        const seen = new Set();
        for (const n of rawNodes) {
          if (n.closest('nav, footer, header, aside, script, style')) continue;
          const txt = (n.innerText || n.textContent || '').replace(/\\s+/g, ' ').trim();
          if (txt.length < 35 && !/^H[1-3]$/.test(n.tagName)) continue;
          if (seen.has(txt)) continue;
          seen.add(txt);
          paras.push({ tag: n.tagName.toLowerCase(), text: txt });
          if (paras.length >= 120) break;
        }
        return {
          title: (document.querySelector('h1')?.innerText || document.title || location.hostname).trim(),
          url: location.href,
          paras
        };
      })();
    `;
    try {
      const res = await wv.executeJavaScript(script, false);
      stopReaderTts();
      readerState.title = res?.title || tab.title || 'Reader Article';
      readerState.url = res?.url || tab.url;
      readerState.paragraphs = Array.isArray(res?.paras) ? res.paras : [];
      $('reader-title').textContent = readerState.title;
      const words = readerState.paragraphs.reduce((acc, p) => acc + p.text.split(/\s+/).length, 0);
      const mins = Math.max(1, Math.round(words / 210));
      $('reader-meta').textContent = `${new URL(readerState.url).hostname} • ~${mins} min read • ${words} words`;
      const container = $('reader-article-body');
      clearChildren(container);
      if (!readerState.paragraphs.length) {
        container.appendChild(el('div', {
          className: 'empty-state',
          text: 'Could not extract readable article paragraphs from this page.'
        }));
      } else {
        for (const p of readerState.paragraphs) {
          const tagName = ['h1', 'h2', 'h3', 'blockquote'].includes(p.tag) ? p.tag : 'p';
          container.appendChild(el(tagName, { text: p.text }));
        }
      }
      applyReaderStyle();
      openModal('modal-reader');
    } catch (err) {
      toast(`Reader Mode unavailable on this page: ${err.message}`);
    }
  }

  // =========================================================================
  // 6. QUICK NOTES / WEB CLIPPER (PERSISTENT + TXT/PDF EXPORT)
  // =========================================================================
  function renderNotesList() {
    const list = $('notes-list');
    if (!list) return;
    clearChildren(list);
    const q = ($('notes-search-input')?.value || '').trim().toLowerCase();
    const notes = (state.notes || []).filter((n) => {
      if (!q) return true;
      return `${n.title} ${n.body} ${n.tag || ''} ${n.sourceUrl || ''}`.toLowerCase().includes(q);
    });
    if (!notes.length) {
      list.appendChild(el('div', {
        className: 'empty-state',
        text: q ? 'No notes match your search.' : 'No notes yet. Write a quick note above or click "Clip Active Page"!'
      }));
      return;
    }
    for (const note of notes) {
      list.appendChild(el('div', { className: 'list-card note-card' }, [
        el('div', { className: 'list-card-info' }, [
          el('div', { className: 'list-card-title', text: `${note.tag ? `[${note.tag}] ` : ''}${note.title}` }),
          el('div', { className: 'note-body-preview', text: note.body }),
          note.sourceUrl
            ? el('div', { className: 'list-card-sub', text: `Source: ${note.sourceUrl}` })
            : null
        ]),
        el('div', { className: 'list-card-actions' }, [
          el('button', {
            className: 'small-btn',
            text: 'Copy',
            onClick: async () => {
              await navigator.clipboard.writeText(`${note.title}\n\n${note.body}${note.sourceUrl ? `\n\nSource: ${note.sourceUrl}` : ''}`).catch(() => {});
              toast('Note copied to clipboard');
            }
          }),
          el('button', {
            className: 'small-btn',
            text: 'TXT',
            onClick: async () => {
              try {
                const rec = await velo.saveTextFile({
                  title: note.title,
                  content: `${note.title}\n${note.sourceUrl ? `Source: ${note.sourceUrl}\n` : ''}\n${note.body}`
                });
                toast(`Saved ${rec.filename} to Downloads\\Velo`);
              } catch (err) { toast(err.message); }
            }
          }),
          el('button', {
            className: 'small-btn',
            text: 'PDF',
            onClick: async () => {
              try {
                const rec = await velo.textToPdf({
                  title: note.title,
                  body: `${note.sourceUrl ? `Source: ${note.sourceUrl}\n\n` : ''}${note.body}`
                });
                toast(`Exported ${rec.filename}`);
                closeModal('modal-notes');
                openPdfViewer(rec);
              } catch (err) { toast(err.message); }
            }
          }),
          el('button', {
            className: 'small-btn danger-btn',
            text: 'Delete',
            onClick: () => {
              state.notes = (state.notes || []).filter((x) => x.id !== note.id);
              persistState();
              renderNotesList();
            }
          })
        ])
      ]));
    }
  }

  async function clipActivePageToNotes() {
    const tab = getActiveTab();
    const wv = tab && tabWebviews.get(tab.id);
    if (!tab || tab.url === NEWTAB_URL || !wv) {
      toast('Open a webpage first to clip it.');
      return;
    }
    try {
      const clipped = await wv.executeJavaScript(`
        (() => {
          const sel = String(window.getSelection ? window.getSelection() : '').trim();
          const desc = document.querySelector('meta[name="description"]')?.content || '';
          const fallback = (document.body?.innerText || '').replace(/\\s+/g, ' ').trim().slice(0, 420);
          return {
            title: document.title || location.hostname,
            url: location.href,
            body: sel || desc || fallback
          };
        })();
      `, false);
      $('note-title-input').value = clipped.title || tab.title;
      $('note-body-input').value = clipped.body || '';
      $('note-tag-input').value = 'Web Clip';
      $('note-source-url').textContent = clipped.url || tab.url;
      $('note-source-url').dataset.url = clipped.url || tab.url;
      toast('Clipped page text into editor — click Save Note!');
    } catch {
      $('note-title-input').value = tab.title || 'Web Clip';
      $('note-body-input').value = tab.url;
      $('note-source-url').textContent = tab.url;
      $('note-source-url').dataset.url = tab.url;
    }
  }

  // =========================================================================
  // 7. FIXED PDF-TO-IMAGE EXPORTER CONTROLLER (WINDOWS)
  // =========================================================================
  const pdfExportState = { currentPdf: null, exported: [] };

  function setActivePdfForExport(fileInfo) {
    pdfExportState.currentPdf = fileInfo || null;
    const status = $('pdf-export-source-label');
    if (!status) return;
    if (!fileInfo || !fileInfo.filePath) {
      status.textContent = 'No PDF selected — click "Pick PDF" or open one above';
      return;
    }
    status.textContent = `${fileInfo.filename || 'Document.pdf'} • Inspecting pages...`;
    velo.inspectPdf({ filePath: fileInfo.filePath })
      .then((meta) => {
        if (pdfExportState.currentPdf && pdfExportState.currentPdf.filePath === fileInfo.filePath) {
          pdfExportState.currentPdf.pageCount = meta.pageCount;
          status.textContent = `${meta.filename} • ${meta.pageCount} page(s)`;
        }
      })
      .catch(() => {
        status.textContent = `${fileInfo.filename || 'Document.pdf'}`;
      });
  }

  function renderExportedPdfThumbnails(items) {
    const grid = $('pdf-exported-grid');
    if (!grid) return;
    clearChildren(grid);
    if (!items || !items.length) return;
    for (const img of items) {
      grid.appendChild(el('div', { className: 'pdf-thumb-card' }, [
        el('img', { src: img.fileUrl, alt: img.filename }),
        el('div', { className: 'pdf-thumb-meta' }, [
          el('span', { text: `Page ${img.pageNumber}` }),
          el('div', { className: 'inline-row' }, [
            el('button', {
              className: 'small-btn',
              text: 'View',
              onClick: () => {
                closeModal('modal-pdf');
                openImageViewer(img);
              }
            }),
            el('button', {
              className: 'small-btn',
              text: 'Folder',
              onClick: () => velo.showInFolder(img.filePath)
            })
          ])
        ])
      ]));
    }
  }

  // =========================================================================
  // 8. QUICK TAB SEARCH & RECENTLY CLOSED TABS (Ctrl+Shift+A / Ctrl+Shift+T)
  // =========================================================================
  function reopenLastClosedTab() {
    if (!state.recentlyClosedTabs || !state.recentlyClosedTabs.length) {
      toast('No recently closed tabs to reopen.');
      return;
    }
    const item = state.recentlyClosedTabs.shift();
    persistState();
    createTab(item.url, { title: item.title });
    toast(`Reopened: ${item.title || item.url}`);
  }

  function renderTabSearchModal() {
    const query = ($('tab-search-input')?.value || '').trim().toLowerCase();
    const openList = $('tab-search-open-list');
    const closedList = $('tab-search-closed-list');
    clearChildren(openList);
    clearChildren(closedList);

    const matchedOpen = state.tabs.filter((t) =>
      !query || `${t.title} ${t.url}`.toLowerCase().includes(query)
    );
    if (!matchedOpen.length) {
      openList.appendChild(el('div', { className: 'empty-state', text: 'No matching open tabs.' }));
    } else {
      for (const t of matchedOpen) {
        const badges = [];
        if (t.isPinned) badges.push('PINNED');
        if (t.isMuted) badges.push('MUTED');
        if (t.isPrivate) badges.push('PRIVATE');
        if (t.autoRefreshSec > 0) badges.push(`AUTO ${t.autoRefreshSec}s`);
        openList.appendChild(el('div', { className: 'list-card' }, [
          el('div', { className: 'list-card-info', style: 'cursor:pointer;', onClick: () => { closeModal('modal-tab-search'); selectTab(t.id); } }, [
            el('div', { className: 'list-card-title', text: `${t.id === state.activeTabId ? '● ' : ''}${t.title || 'New Tab'}${badges.length ? `  [${badges.join(' • ')}]` : ''}` }),
            el('div', { className: 'list-card-sub', text: t.url })
          ]),
          el('div', { className: 'list-card-actions' }, [
            el('button', {
              className: 'primary-btn',
              text: 'Switch',
              onClick: () => { closeModal('modal-tab-search'); selectTab(t.id); }
            })
          ])
        ]));
      }
    }

    const matchedClosed = (state.recentlyClosedTabs || []).filter((c) =>
      !query || `${c.title} ${c.url}`.toLowerCase().includes(query)
    );
    if (!matchedClosed.length) {
      closedList.appendChild(el('div', { className: 'empty-state', text: 'No recently closed tabs.' }));
    } else {
      for (const c of matchedClosed) {
        closedList.appendChild(el('div', { className: 'list-card' }, [
          el('div', { className: 'list-card-info' }, [
            el('div', { className: 'list-card-title', text: c.title || c.url }),
            el('div', { className: 'list-card-sub', text: c.url })
          ]),
          el('div', { className: 'list-card-actions' }, [
            el('button', {
              className: 'small-btn',
              text: 'Reopen',
              onClick: () => {
                state.recentlyClosedTabs = state.recentlyClosedTabs.filter((x) => x.id !== c.id);
                persistState();
                closeModal('modal-tab-search');
                createTab(c.url, { title: c.title });
              }
            })
          ])
        ]));
      }
    }
  }

  // =========================================================================
  // 9. #NAV-BAR RIGHT-CLICK CONTEXT MENU & COPY URL + TOOLS POPOVER
  // =========================================================================
  function hideFloatingMenus() {
    $('navbar-context-menu')?.classList.add('hidden');
    $('browser-tools-popover')?.classList.add('hidden');
  }

  async function copyCurrentTabUrl() {
    const tab = getActiveTab();
    if (!tab || !tab.url || tab.url === NEWTAB_URL) {
      toast('Open a webpage first to copy its URL.');
      return;
    }
    try {
      await navigator.clipboard.writeText(tab.url);
    } catch {
      const ta = document.createElement('textarea');
      ta.value = tab.url;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      ta.remove();
    }
    const btn = $('btn-copy-url');
    if (btn) {
      btn.textContent = '✓';
      btn.classList.add('copied-flash');
      setTimeout(() => {
        btn.textContent = 'Copy';
        btn.classList.remove('copied-flash');
      }, 1400);
    }
    toast('Copied current URL to clipboard');
  }

  function duplicateActiveTab() {
    const tab = getActiveTab();
    if (!tab) return;
    createTab(tab.url, { isPrivate: tab.isPrivate, title: tab.title });
    toast(`Duplicated tab: ${tab.title || 'New Tab'}`);
  }

  function togglePinActiveTab() {
    const tab = getActiveTab();
    if (!tab) return;
    tab.isPinned = !tab.isPinned;
    // Keep pinned tabs sorted at the leading edge of the tab strip
    const pinned = state.tabs.filter((t) => t.isPinned);
    const regular = state.tabs.filter((t) => !t.isPinned);
    state.tabs = [...pinned, ...regular];
    persistState();
    renderTabs();
    syncToolsUi();
    toast(tab.isPinned ? `Pinned tab: ${tab.title || 'Tab'}` : `Unpinned tab: ${tab.title || 'Tab'}`);
  }

  function openNavBarContextMenu(clientX, clientY) {
    const menu = $('navbar-context-menu');
    const tab = getActiveTab();
    if (!menu) return;
    $('browser-tools-popover')?.classList.add('hidden');

    const hasUrl = Boolean(tab && tab.url && tab.url !== NEWTAB_URL);
    $('ctx-nav-copy-url').disabled = !hasUrl;
    $('ctx-nav-pin-tab').textContent = tab && tab.isPinned ? 'Unpin Tab' : 'Pin Tab';

    menu.classList.remove('hidden');
    const maxX = window.innerWidth - menu.offsetWidth - 10;
    const maxY = window.innerHeight - menu.offsetHeight - 10;
    menu.style.left = `${Math.max(8, Math.min(clientX, maxX))}px`;
    menu.style.top = `${Math.max(8, Math.min(clientY, maxY))}px`;
  }

  function syncToolsUi() {
    const tab = getActiveTab();
    const isWeb = Boolean(tab && tab.url && tab.url !== NEWTAB_URL);
    const zoom = tab ? (tab.zoomPercent || 100) : 100;

    const zoomPill = $('btn-zoom-pill');
    if (zoomPill) {
      zoomPill.textContent = `${zoom}%`;
      zoomPill.classList.toggle('hidden', !isWeb || zoom === 100);
    }
    const popZoom = $('tools-zoom-val');
    if (popZoom) popZoom.textContent = `${zoom}%`;
    const statusZoom = $('status-zoom');
    if (statusZoom) statusZoom.textContent = `Zoom: ${zoom}%`;

    const muteBtn = $('btn-tool-mute');
    if (muteBtn) {
      muteBtn.textContent = tab && tab.isMuted ? 'Unmute Tab' : 'Mute Tab';
      muteBtn.classList.toggle('active-tool', Boolean(tab && tab.isMuted));
    }
    const darkBtn = $('btn-tool-dark-web');
    if (darkBtn) {
      darkBtn.textContent = tab && tab.darkWebPage ? 'Dark Webpages: ON' : 'Dark Webpages: OFF';
      darkBtn.classList.toggle('active-tool', Boolean(tab && tab.darkWebPage));
    }
    const uaSel = $('tools-ua-select');
    if (uaSel && tab) {
      uaSel.value = tab.userAgentMode || 'default';
    }
    const refSel = $('tools-autorefresh-select');
    if (refSel && tab) {
      refSel.value = String(tab.autoRefreshSec || 0);
    }
    const refStatus = $('tools-autorefresh-countdown');
    if (refStatus) {
      refStatus.textContent = tab && tab.autoRefreshSec > 0 ? `Next reload: ${tab.autoRefreshRemaining}s` : '';
    }
    const closedCount = (state.recentlyClosedTabs || []).length;
    const closedBtn = $('btn-tool-closed-tabs');
    if (closedBtn) {
      closedBtn.textContent = `Recently Closed (${closedCount})`;
    }
  }

  function openQrShareModal() {
    const tab = getActiveTab();
    if (!tab || !tab.url || tab.url === NEWTAB_URL) {
      toast('Open a webpage first to generate a QR code.');
      return;
    }
    $('qr-url-label').textContent = tab.url;
    renderQrToCanvas($('qr-canvas'), tab.url);
    openModal('modal-qr');
  }

  function openSiteDataModal() {
    const tab = getActiveTab();
    let origin = '';
    if (tab && tab.url && /^https?:\/\//i.test(tab.url)) {
      try { origin = new URL(tab.url).origin; } catch {}
    }
    $('site-data-origin').textContent = origin || 'No active website open (you can still clear all browsing data)';
    $('btn-clear-current-site').disabled = !origin;
    openModal('modal-site-data');
  }

  async function takeWebpageScreenshot(mode) {
    const tab = getActiveTab();
    const wcId = getActiveWebContentsId();
    if (!tab || tab.url === NEWTAB_URL || !wcId) {
      toast('Open a webpage first to capture a screenshot.');
      return;
    }
    hideFloatingMenus();
    toast(mode === 'full' ? 'Capturing full-page screenshot...' : 'Capturing visible screenshot...');
    try {
      const rec = await velo.captureScreenshot({
        webContentsId: wcId,
        title: tab.title || 'velo_page',
        mode,
        format: 'png'
      });
      toast(`Saved screenshot: ${rec.filename}`);
      openImageViewer(rec);
    } catch (err) {
      toast(`Screenshot failed: ${err.message}`);
    }
  }

  // =========================================================================
  // 10. WIRE ALL UI EVENTS
  // =========================================================================
  function wireAllToolEvents() {
    // #nav-bar Copy URL button (right beside bookmark star)
    $('btn-copy-url').addEventListener('click', copyCurrentTabUrl);

    // #nav-bar Right-Click Context Menu
    $('nav-bar').addEventListener('contextmenu', (e) => {
      e.preventDefault();
      openNavBarContextMenu(e.clientX, e.clientY);
    });
    $('ctx-nav-copy-url').addEventListener('click', () => {
      hideFloatingMenus();
      copyCurrentTabUrl();
    });
    $('ctx-nav-open-new-tab').addEventListener('click', () => {
      hideFloatingMenus();
      const tab = getActiveTab();
      const targetUrl = tab && tab.url && tab.url !== NEWTAB_URL ? tab.url : NEWTAB_URL;
      createTab(targetUrl, { title: targetUrl === NEWTAB_URL ? 'New Tab' : tab.title });
    });
    $('ctx-nav-duplicate-tab').addEventListener('click', () => {
      hideFloatingMenus();
      duplicateActiveTab();
    });
    $('ctx-nav-pin-tab').addEventListener('click', () => {
      hideFloatingMenus();
      togglePinActiveTab();
    });

    // Click outside closes floating context menu & tools popover
    document.addEventListener('click', (e) => {
      const menu = $('navbar-context-menu');
      const pop = $('browser-tools-popover');
      const toolsBtn = $('btn-browser-tools');
      if (menu && !menu.contains(e.target)) menu.classList.add('hidden');
      if (pop && !pop.contains(e.target) && e.target !== toolsBtn && !toolsBtn.contains(e.target)) {
        pop.classList.add('hidden');
      }
    });

    // Tab strip quick buttons
    $('btn-tab-search').addEventListener('click', () => {
      $('tab-search-input').value = '';
      renderTabSearchModal();
      openModal('modal-tab-search');
      setTimeout(() => $('tab-search-input').focus(), 40);
    });
    $('btn-reopen-closed').addEventListener('click', reopenLastClosedTab);

    // Zoom pill reset
    $('btn-zoom-pill').addEventListener('click', () => {
      const tab = getActiveTab();
      if (tab) { tab.zoomPercent = 100; applyZoomToTab(tab); }
    });

    // Browser Tools Popover Toggle
    $('btn-browser-tools').addEventListener('click', (e) => {
      e.stopPropagation();
      $('navbar-context-menu')?.classList.add('hidden');
      const pop = $('browser-tools-popover');
      const wasHidden = pop.classList.contains('hidden');
      if (wasHidden) {
        syncToolsUi();
        pop.classList.remove('hidden');
      } else {
        pop.classList.add('hidden');
      }
    });

    // Popover tool buttons
    $('btn-tool-zoom-out').addEventListener('click', () => {
      const tab = getActiveTab();
      if (tab) { tab.zoomPercent = Math.max(50, (tab.zoomPercent || 100) - 10); applyZoomToTab(tab); }
    });
    $('btn-tool-zoom-reset').addEventListener('click', () => {
      const tab = getActiveTab();
      if (tab) { tab.zoomPercent = 100; applyZoomToTab(tab); }
    });
    $('btn-tool-zoom-in').addEventListener('click', () => {
      const tab = getActiveTab();
      if (tab) { tab.zoomPercent = Math.min(200, (tab.zoomPercent || 100) + 10); applyZoomToTab(tab); }
    });
    $('btn-tool-find').addEventListener('click', () => { hideFloatingMenus(); openFindBar(); });
    $('btn-tool-reader').addEventListener('click', () => { hideFloatingMenus(); openReaderMode(); });
    $('btn-tool-qr').addEventListener('click', () => { hideFloatingMenus(); openQrShareModal(); });
    $('btn-tool-screenshot-vis').addEventListener('click', () => takeWebpageScreenshot('visible'));
    $('btn-tool-screenshot-full').addEventListener('click', () => takeWebpageScreenshot('full'));
    $('btn-tool-notes').addEventListener('click', () => {
      hideFloatingMenus();
      renderNotesList();
      openModal('modal-notes');
    });
    $('btn-tool-mute').addEventListener('click', () => {
      const tab = getActiveTab();
      if (!tab) return;
      tab.isMuted = !tab.isMuted;
      applyMuteToTab(tab);
      toast(tab.isMuted ? 'Tab audio muted' : 'Tab audio unmuted');
    });
    $('btn-tool-dark-web').addEventListener('click', () => {
      const tab = getActiveTab();
      if (!tab || tab.url === NEWTAB_URL) {
        toast('Open a webpage first to toggle Dark Webpages.');
        return;
      }
      tab.darkWebPage = !tab.darkWebPage;
      applyDarkWebpageToTab(tab);
      syncToolsUi();
      toast(tab.darkWebPage ? 'Dark mode applied to webpage' : 'Dark mode removed from webpage');
    });
    $('tools-ua-select').addEventListener('change', (e) => {
      applyUserAgentToTab(getActiveTab(), e.target.value);
    });
    $('tools-autorefresh-select').addEventListener('change', (e) => {
      setTabAutoRefresh(getActiveTab(), Number(e.target.value) || 0);
    });
    $('btn-tool-closed-tabs').addEventListener('click', () => {
      hideFloatingMenus();
      $('tab-search-input').value = '';
      renderTabSearchModal();
      openModal('modal-tab-search');
    });
    $('btn-tool-site-data').addEventListener('click', () => {
      hideFloatingMenus();
      openSiteDataModal();
    });

    // Find in Page controls
    $('find-in-page-input').addEventListener('input', () => runFindInPage(true, false));
    $('find-in-page-input').addEventListener('keydown', (e) => {
      if (e.key === 'Enter') {
        e.preventDefault();
        runFindInPage(!e.shiftKey, true);
      } else if (e.key === 'Escape') {
        closeFindBar();
      }
    });
    $('btn-find-prev').addEventListener('click', () => runFindInPage(false, true));
    $('btn-find-next').addEventListener('click', () => runFindInPage(true, true));
    $('btn-find-close').addEventListener('click', closeFindBar);

    // Reader Mode controls
    $('reader-font-select').addEventListener('change', (e) => {
      readerState.font = e.target.value;
      applyReaderStyle();
    });
    $('reader-theme-select').addEventListener('change', (e) => {
      readerState.theme = e.target.value;
      applyReaderStyle();
    });
    $('btn-reader-size-down').addEventListener('click', () => {
      readerState.fontSize = Math.max(13, readerState.fontSize - 2);
      applyReaderStyle();
    });
    $('btn-reader-size-up').addEventListener('click', () => {
      readerState.fontSize = Math.min(28, readerState.fontSize + 2);
      applyReaderStyle();
    });
    $('btn-reader-tts').addEventListener('click', () => {
      if (readerState.speaking) {
        stopReaderTts();
        return;
      }
      const fullText = [readerState.title, ...readerState.paragraphs.map((p) => p.text)].join('. ');
      if (!fullText.trim()) return;
      try {
        window.speechSynthesis.cancel();
        const utter = new SpeechSynthesisUtterance(fullText);
        utter.rate = Number($('reader-tts-speed').value) || 1;
        utter.onend = () => stopReaderTts();
        utter.onerror = () => stopReaderTts();
        readerState.speaking = true;
        $('btn-reader-tts').textContent = 'Stop Reading';
        window.speechSynthesis.speak(utter);
      } catch (err) {
        toast(`TTS unavailable: ${err.message}`);
      }
    });

    // QR Code Share modal controls
    $('btn-qr-copy-url').addEventListener('click', copyCurrentTabUrl);
    $('btn-qr-save-png').addEventListener('click', async () => {
      try {
        const dataUrl = $('qr-canvas').toDataURL('image/png');
        const tab = getActiveTab();
        const rec = await velo.saveQrPng({ dataUrl, label: tab ? tab.title : 'page' });
        toast(`Saved QR code: ${rec.filename}`);
      } catch (err) {
        toast(`Could not save QR PNG: ${err.message}`);
      }
    });

    // Quick Notes modal controls
    $('btn-note-clip-page').addEventListener('click', clipActivePageToNotes);
    $('note-editor-form').addEventListener('submit', (e) => {
      e.preventDefault();
      const title = $('note-title-input').value.trim() || 'Untitled Note';
      const body = $('note-body-input').value.trim();
      const tag = $('note-tag-input').value.trim();
      const sourceUrl = $('note-source-url').dataset.url || '';
      if (!body) {
        toast('Write some note text before saving.');
        return;
      }
      state.notes = state.notes || [];
      state.notes.unshift({
        id: `note-${Date.now()}`,
        title,
        body,
        tag,
        sourceUrl,
        updatedAt: Date.now()
      });
      persistState();
      $('note-editor-form').reset();
      $('note-source-url').textContent = '';
      $('note-source-url').dataset.url = '';
      renderNotesList();
      toast('Note saved');
    });
    $('notes-search-input').addEventListener('input', renderNotesList);

    // Tab Search input
    $('tab-search-input').addEventListener('input', renderTabSearchModal);
    $('btn-clear-closed-tabs').addEventListener('click', () => {
      state.recentlyClosedTabs = [];
      persistState();
      renderTabSearchModal();
      syncToolsUi();
      toast('Cleared recently closed tabs');
    });

    // Site Data Cleaner buttons
    $('btn-clear-current-site').addEventListener('click', async () => {
      const tab = getActiveTab();
      if (!tab || !/^https?:\/\//i.test(tab.url)) return;
      try {
        const origin = new URL(tab.url).origin;
        const res = await velo.clearSiteData({ origin, scope: 'site' });
        toast(res.summary);
        const wv = tabWebviews.get(tab.id);
        if (wv) wv.reload();
        closeModal('modal-site-data');
      } catch (err) {
        toast(err.message);
      }
    });
    $('btn-clear-all-site-data').addEventListener('click', async () => {
      try {
        const res = await velo.clearSiteData({ scope: 'all' });
        toast(res.summary);
        closeModal('modal-site-data');
      } catch (err) {
        toast(err.message);
      }
    });

    // Fixed PDF-to-Image Exporter Controls inside #modal-pdf
    $('btn-pdf-to-images-toggle').addEventListener('click', () => {
      const panel = $('pdf-to-image-panel');
      panel.classList.toggle('hidden');
      if (!panel.classList.contains('hidden') && !pdfExportState.currentPdf) {
        setActivePdfForExport(null);
      }
    });
    $('btn-pdf-export-pick').addEventListener('click', async () => {
      const files = await velo.pickLocalFiles({ kind: 'pdf', multiple: false });
      if (files[0]) {
        openPdfViewer(files[0]);
        setActivePdfForExport(files[0]);
      }
    });
    $('pdf-export-page-mode').addEventListener('change', (e) => {
      const mode = e.target.value;
      $('pdf-export-range-input').classList.toggle('hidden', mode !== 'custom');
      $('pdf-export-current-page').classList.toggle('hidden', mode !== 'current');
    });
    $('btn-pdf-export-run').addEventListener('click', async () => {
      let target = pdfExportState.currentPdf;
      if (!target || !target.filePath) {
        const picked = await velo.pickLocalFiles({ kind: 'pdf', multiple: false });
        if (!picked[0]) return;
        target = picked[0];
        openPdfViewer(target);
        setActivePdfForExport(target);
      }
      const format = $('pdf-export-format').value || 'png';
      const pageMode = $('pdf-export-page-mode').value || 'all';
      const customRange = $('pdf-export-range-input').value.trim();
      const currentPage = Number($('pdf-export-current-page').value) || 1;
      const highDpi = $('pdf-export-dpi').value === 'hd';

      const btn = $('btn-pdf-export-run');
      const prog = $('pdf-export-progress');
      btn.disabled = true;
      prog.textContent = 'Preparing PDF pages...';
      prog.classList.remove('hidden');
      try {
        const res = await velo.pdfToImages({
          filePath: target.filePath,
          format,
          pageMode,
          customRange,
          currentPage,
          highDpi
        });
        pdfExportState.exported = res.exported || [];
        prog.textContent = `Exported ${pdfExportState.exported.length} ${format.toUpperCase()} image(s) to Downloads\\Velo!`;
        renderExportedPdfThumbnails(pdfExportState.exported);
        await refreshDownloads();
        toast(`Saved ${pdfExportState.exported.length} PDF page image(s) to Downloads\\Velo`);
      } catch (err) {
        prog.textContent = `Error: ${err.message}`;
        toast(`PDF to Image failed: ${err.message}`);
      } finally {
        btn.disabled = false;
      }
    });

    velo.onPdfExportProgress(({ current, total, pageNumber }) => {
      const prog = $('pdf-export-progress');
      if (prog) {
        prog.classList.remove('hidden');
        prog.textContent = `Rendering page ${pageNumber} (${current}/${total})...`;
      }
    });

    // Global Browser Toolkit Keyboard Shortcuts
    window.addEventListener('keydown', (e) => {
      const k = e.key.toLowerCase();
      if (e.ctrlKey && !e.shiftKey && k === 'f') {
        e.preventDefault();
        openFindBar();
      } else if (e.ctrlKey && e.shiftKey && k === 't') {
        e.preventDefault();
        reopenLastClosedTab();
      } else if (e.ctrlKey && e.shiftKey && k === 'a') {
        e.preventDefault();
        $('tab-search-input').value = '';
        renderTabSearchModal();
        openModal('modal-tab-search');
        setTimeout(() => $('tab-search-input').focus(), 40);
      } else if (e.ctrlKey && (e.key === '=' || e.key === '+')) {
        e.preventDefault();
        const tab = getActiveTab();
        if (tab) { tab.zoomPercent = Math.min(200, (tab.zoomPercent || 100) + 10); applyZoomToTab(tab); }
      } else if (e.ctrlKey && e.key === '-') {
        e.preventDefault();
        const tab = getActiveTab();
        if (tab) { tab.zoomPercent = Math.max(50, (tab.zoomPercent || 100) - 10); applyZoomToTab(tab); }
      } else if (e.ctrlKey && e.key === '0') {
        e.preventDefault();
        const tab = getActiveTab();
        if (tab) { tab.zoomPercent = 100; applyZoomToTab(tab); }
      } else if (e.key === 'Escape') {
        hideFloatingMenus();
        if (findState.open) closeFindBar();
      }
    });
  }

  return {
    wireAllToolEvents,
    attachWebviewToolListeners,
    syncToolsUi,
    setActivePdfForExport,
    clearTabAutoRefresh,
    stopReaderTts,
    applyMuteToTab,
    togglePinActiveTab,
    openReaderMode,
    openQrShareModal,
    openSiteDataModal,
    takeWebpageScreenshot,
    reopenLastClosedTab
  };
};
