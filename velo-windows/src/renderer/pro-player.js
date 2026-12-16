'use strict';

/**
 * Velo Pro Video & Music Player Engine (MX Player / VLC-grade) for Windows.
 * Features:
 * - Web Audio API 5-band Equalizer (60Hz–14kHz), 8 Presets, Bass Boost, 200% Volume Gain, & live Canvas Spectrum Visualizer
 * - External .SRT & .VTT Subtitle Parser, Styling, Font Size, and Timing Sync Offset (±5s)
 * - Playlist Queue (multi-select local videos/music, Velo Downloads, Next/Prev, Shuffle, Repeat Off/One/All)
 * - Persistent Bottom Now Playing Bar for Background Audio while browsing
 * - Speed (0.25x–3.0x), Aspect Ratio / Crop (Fit/Fill/Crop/16:9/4:3/21:9), Brightness/Contrast, Screen Lock
 * - A-B Repeat Loop, Sleep Timer (10m–60m / End of Track), PNG Frame Snapshot to Downloads\Velo
 * - Drag-and-Drop media & subtitle files + Full Keyboard & Mouse Wheel Gestures
 * - Seamless handoff to Floating Always-on-Top PiP Window & In-Browser Mini-Player Dock
 */
window.createVeloProPlayer = function createVeloProPlayer({ velo, $, el, clearChildren, toast, openModal, closeModal, getDownloads, onMediaPlayStart }) {
  const videoEl = $('velo-video-el');
  const stageEl = $('pro-player-stage');
  const musicOverlay = $('music-stage-overlay');
  const musicCanvas = $('music-visualizer-canvas');
  const subOverlay = $('player-subtitle-overlay');
  const hudEl = $('player-hud-toast');
  const controlsWrap = $('player-controls-wrap');
  const unlockBtn = $('btn-player-unlock');

  const ASPECT_MODES = [
    { key: 'fit', label: 'Fit' },
    { key: 'fill', label: 'Fill' },
    { key: 'crop', label: 'Crop' },
    { key: '16:9', label: '16:9' },
    { key: '4:3', label: '4:3' },
    { key: '21:9', label: '21:9' }
  ];

  const EQ_FREQS = [60, 230, 910, 3600, 14000];
  const EQ_PRESETS = {
    flat: [0, 0, 0, 0, 0],
    bass: [9, 6, 1, -1, 2],
    cinema: [6, 3, 4, 5, 6],
    vocal: [-2, 2, 7, 6, 1],
    rock: [6, 3, -2, 4, 7],
    pop: [-1, 4, 6, 4, -1],
    classical: [5, 3, -1, 3, 6],
    night: [-4, 2, 6, 4, -3]
  };

  const pState = {
    queue: [],
    currentIndex: -1,
    shuffle: false,
    repeatMode: 'off', // off | one | all
    isAudioMode: false,
    backgroundAudioMode: false,
    aspectIdx: 0,
    locked: false,
    volumePercent: 100, // 0..200
    brightness: 100,
    contrast: 100,
    abPointA: null,
    abPointB: null,
    sleepMode: 0, // 0=off, -1=end of track, >0=minutes
    sleepRemainingSec: 0,
    sleepInterval: null,
    subCues: [],
    subEnabled: true,
    subFontSize: 20,
    subStyle: 'classic',
    subOffsetSec: 0,
    eqEnabled: false,
    eqBands: [0, 0, 0, 0, 0],
    bassBoostDb: 0,
    seeking: false,
    hudTimer: null,
    // Web Audio DSP graph
    audioCtx: null,
    mediaSource: null,
    eqNodes: [],
    bassNode: null,
    gainNode: null,
    analyser: null,
    vizRaf: null
  };

  function fmtTime(sec) {
    const s = Math.max(0, Math.floor(Number(sec) || 0));
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const r = s % 60;
    if (h > 0) return `${h}:${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`;
    return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`;
  }

  function showHud(text) {
    hudEl.textContent = text;
    hudEl.classList.remove('hidden');
    if (pState.hudTimer) clearTimeout(pState.hudTimer);
    pState.hudTimer = setTimeout(() => hudEl.classList.add('hidden'), 1300);
  }

  // --- Web Audio API 5-Band EQ + Bass Boost + 200% Gain + Spectrum Analyser ---
  // Only connect createMediaElementSource lazily on local file:// or blob: media when
  // EQ / Bass Boost / >100% Volume Boost is actually engaged so remote streams without
  // CORS headers are never silenced by Chromium's Web Audio security policy.
  function isLocalMediaUrl(url) {
    const s = String(url || '').trim().toLowerCase();
    return s.startsWith('file://') || s.startsWith('blob:');
  }

  function needsWebAudioDsp() {
    return Boolean(
      pState.eqEnabled ||
      (Number(pState.bassBoostDb) || 0) > 0 ||
      (Number(pState.volumePercent) || 100) > 100
    );
  }

  function ensureAudioGraph() {
    if (pState.audioCtx) {
      if (pState.audioCtx.state === 'suspended') {
        pState.audioCtx.resume().catch(() => {});
      }
      return true;
    }
    const cur = getCurrentItem();
    if (!cur || !isLocalMediaUrl(cur.url)) {
      return false;
    }
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      const ctx = new AudioCtx();
      const source = ctx.createMediaElementSource(videoEl);

      const eqNodes = EQ_FREQS.map((freq, idx) => {
        const f = ctx.createBiquadFilter();
        f.type = idx === 0 ? 'lowshelf' : (idx === EQ_FREQS.length - 1 ? 'highshelf' : 'peaking');
        f.frequency.value = freq;
        f.Q.value = 1.1;
        f.gain.value = 0;
        return f;
      });

      const bassNode = ctx.createBiquadFilter();
      bassNode.type = 'lowshelf';
      bassNode.frequency.value = 110;
      bassNode.gain.value = 0;

      const gainNode = ctx.createGain();
      gainNode.gain.value = 1;

      const analyser = ctx.createAnalyser();
      analyser.fftSize = 64;

      let prev = source;
      for (const node of eqNodes) {
        prev.connect(node);
        prev = node;
      }
      prev.connect(bassNode);
      bassNode.connect(gainNode);
      gainNode.connect(analyser);
      analyser.connect(ctx.destination);

      pState.audioCtx = ctx;
      pState.mediaSource = source;
      pState.eqNodes = eqNodes;
      pState.bassNode = bassNode;
      pState.gainNode = gainNode;
      pState.analyser = analyser;

      if (ctx.state === 'suspended') {
        ctx.resume().catch(() => {});
      }
      return true;
    } catch {
      return false;
    }
  }

  function applyAudioDsp() {
    if (needsWebAudioDsp() && !pState.audioCtx) {
      ensureAudioGraph();
    } else if (pState.audioCtx && pState.audioCtx.state === 'suspended') {
      pState.audioCtx.resume().catch(() => {});
    }

    if (pState.eqNodes.length) {
      pState.eqNodes.forEach((node, idx) => {
        node.gain.value = pState.eqEnabled ? (Number(pState.eqBands[idx]) || 0) : 0;
      });
    }
    if (pState.bassNode) {
      pState.bassNode.gain.value = Number(pState.bassBoostDb) || 0;
    }
    const pct = Math.max(0, Math.min(200, Number(pState.volumePercent) || 0));
    if (pState.gainNode) {
      videoEl.volume = 1;
      pState.gainNode.gain.value = videoEl.muted ? 0 : (pct / 100);
    } else {
      videoEl.volume = Math.min(1, pct / 100);
    }
    $('player-volume-slider').value = String(pct);
    $('player-volume-label').textContent = `${pct}%`;
    $('btn-player-mute').textContent = videoEl.muted || pct === 0 ? 'Muted' : 'Vol';
  }

  function startMusicVisualizer() {
    if (pState.vizRaf) cancelAnimationFrame(pState.vizRaf);
    const ctx = musicCanvas.getContext('2d');
    const draw = () => {
      if (!pState.isAudioMode) return;
      const w = musicCanvas.width;
      const h = musicCanvas.height;
      ctx.clearRect(0, 0, w, h);

      const barCount = 24;
      const gap = 8;
      const barW = (w - gap * (barCount - 1)) / barCount;
      let bins = null;
      if (pState.analyser && !videoEl.paused) {
        bins = new Uint8Array(pState.analyser.frequencyBinCount);
        pState.analyser.getByteFrequencyData(bins);
      }
      const now = performance.now() / 320;
      for (let i = 0; i < barCount; i++) {
        let ratio = 0.14;
        if (!videoEl.paused) {
          if (bins && bins.length > 0) {
            const val = bins[Math.min(bins.length - 1, Math.floor((i / barCount) * bins.length))] || 0;
            ratio = Math.max(0.16, val / 255);
          } else {
            ratio = 0.2 + 0.7 * Math.abs(Math.sin(now + i * 0.45));
          }
        }
        const barH = Math.max(10, h * ratio);
        const x = i * (barW + gap);
        const grad = ctx.createLinearGradient(0, h - barH, 0, h);
        grad.addColorStop(0, '#38bdf8');
        grad.addColorStop(1, '#10b981');
        ctx.fillStyle = grad;
        ctx.fillRect(x, h - barH, barW, barH);
      }
      pState.vizRaf = requestAnimationFrame(draw);
    };
    pState.vizRaf = requestAnimationFrame(draw);
  }

  // --- External .SRT & .VTT Subtitle Parser ---
  function parseTimestampSec(str) {
    const clean = String(str || '').trim().replace(',', '.');
    const parts = clean.split(':');
    if (parts.length === 3) {
      return Number(parts[0]) * 3600 + Number(parts[1]) * 60 + parseFloat(parts[2]);
    }
    if (parts.length === 2) {
      return Number(parts[0]) * 60 + parseFloat(parts[1]);
    }
    return NaN;
  }

  function parseSubtitlesText(rawText) {
    const normalized = String(rawText || '').replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n');
    const blocks = normalized.split(/\n{2,}/);
    const cues = [];
    for (const block of blocks) {
      const lines = block.split('\n').map((l) => l.trim()).filter(Boolean);
      if (!lines.length) continue;
      if (/^(WEBVTT|NOTE|STYLE|REGION)/i.test(lines[0])) continue;
      const timeIdx = lines.findIndex((l) => l.includes('-->'));
      if (timeIdx < 0) continue;
      const [startRaw, endRaw] = lines[timeIdx].split('-->');
      const start = parseTimestampSec(startRaw);
      const end = parseTimestampSec((endRaw || '').trim().split(/\s+/)[0]);
      if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) continue;
      const text = lines.slice(timeIdx + 1)
        .join('\n')
        .replace(/<[^>]+>/g, '')
        .replace(/\{\\[^}]+\}/g, '')
        .trim();
      if (text) cues.push({ start, end, text });
    }
    cues.sort((a, b) => a.start - b.start);
    return cues;
  }

  function applySubtitleStyle() {
    subOverlay.style.fontSize = `${pState.subFontSize}px`;
    if (pState.subStyle === 'gold') {
      subOverlay.style.color = '#ffe066';
      subOverlay.style.background = 'rgba(0,0,0,0.72)';
    } else if (pState.subStyle === 'contrast') {
      subOverlay.style.color = '#ffffff';
      subOverlay.style.background = 'rgba(0,0,0,0.92)';
    } else if (pState.subStyle === 'clean') {
      subOverlay.style.color = '#f8fafc';
      subOverlay.style.background = 'rgba(0,0,0,0.30)';
      subOverlay.style.textShadow = '0 2px 4px #000';
    } else {
      subOverlay.style.color = '#ffffff';
      subOverlay.style.background = 'rgba(0,0,0,0.72)';
    }
  }

  function updateActiveSubtitle() {
    if (!pState.subEnabled || !pState.subCues.length) {
      subOverlay.classList.add('hidden');
      return;
    }
    const t = (videoEl.currentTime || 0) + pState.subOffsetSec;
    const matched = pState.subCues.filter((c) => t >= c.start && t <= c.end);
    if (!matched.length) {
      subOverlay.classList.add('hidden');
      return;
    }
    subOverlay.textContent = matched.map((c) => c.text).join('\n');
    applySubtitleStyle();
    subOverlay.classList.remove('hidden');
  }

  // --- Video Visual Filters & Aspect Ratio ---
  function applyVideoPresentation() {
    const mode = ASPECT_MODES[pState.aspectIdx] || ASPECT_MODES[0];
    $('btn-player-aspect').textContent = `Aspect: ${mode.label}`;
    videoEl.style.objectFit = mode.key === 'fill' ? 'fill' : (mode.key === 'crop' ? 'cover' : 'contain');
    if (mode.key === '16:9') videoEl.style.aspectRatio = '16 / 9';
    else if (mode.key === '4:3') videoEl.style.aspectRatio = '4 / 3';
    else if (mode.key === '21:9') videoEl.style.aspectRatio = '21 / 9';
    else videoEl.style.aspectRatio = '';
    videoEl.style.transform = mode.key === 'crop' ? 'scale(1.16)' : 'scale(1)';
    videoEl.style.filter = `brightness(${pState.brightness}%) contrast(${pState.contrast}%)`;
  }

  function updateAbBanner() {
    const banner = $('player-ab-banner');
    if (pState.abPointA === null && pState.abPointB === null) {
      banner.classList.add('hidden');
      $('btn-player-ab').textContent = 'A-B Loop';
      return;
    }
    const aTxt = pState.abPointA !== null ? fmtTime(pState.abPointA) : '--:--';
    const bTxt = pState.abPointB !== null ? fmtTime(pState.abPointB) : '--:--';
    $('player-ab-label').textContent = `A-B Loop Active: A = ${aTxt} → B = ${bTxt}`;
    $('btn-player-ab').textContent = pState.abPointB === null ? 'Set Point B' : 'A-B: ON';
    banner.classList.remove('hidden');
  }

  // --- Playlist Queue Rendering & Navigation ---
  function getCurrentItem() {
    return pState.queue[pState.currentIndex] || null;
  }

  function renderQueue() {
    $('player-queue-count').textContent = String(pState.queue.length);
    $('btn-queue-shuffle').textContent = `Shuffle: ${pState.shuffle ? 'On' : 'Off'}`;
    const repLabel = pState.repeatMode === 'one' ? 'One' : (pState.repeatMode === 'all' ? 'All' : 'Off');
    $('btn-queue-repeat').textContent = `Repeat: ${repLabel}`;

    const list = $('player-queue-list');
    clearChildren(list);
    if (!pState.queue.length) {
      list.appendChild(el('div', { className: 'empty-state', text: 'Queue is empty. Add local videos, music, or Velo Downloads above.' }));
      return;
    }
    pState.queue.forEach((item, idx) => {
      const isActive = idx === pState.currentIndex;
      list.appendChild(el('div', {
        className: 'list-card',
        style: isActive ? 'border-color: var(--accent); background: rgba(56,189,248,0.1);' : ''
      }, [
        el('div', { className: 'list-card-info', style: 'cursor:pointer;', onClick: () => playQueueIndex(idx) }, [
          el('div', { className: 'list-card-title', text: `${isActive ? '▶ ' : ''}${item.title}` }),
          el('div', { className: 'list-card-sub', text: `${item.mediaType === 'audio' ? 'AUDIO' : 'VIDEO'} • ${item.mimeType || 'Media'}` })
        ]),
        el('div', { className: 'list-card-actions' }, [
          el('button', { className: 'small-btn', text: 'Play', onClick: () => playQueueIndex(idx) }),
          el('button', {
            className: 'small-btn danger-btn',
            text: '×',
            onClick: () => {
              pState.queue.splice(idx, 1);
              if (pState.currentIndex >= pState.queue.length) pState.currentIndex = pState.queue.length - 1;
              renderQueue();
            }
          })
        ])
      ]));
    });
  }

  // --- Complete 14 Video Container Families (29 Extensions) & Key Codecs Registry ---
  const VIDEO_CONTAINERS = [
    { name: 'MP4', exts: ['.mp4', '.m4v', '.m4p'], engine: 'Native + HW' },
    { name: 'MOV / QuickTime', exts: ['.mov', '.qt'], engine: 'Native + FFmpeg' },
    { name: 'MKV / Matroska', exts: ['.mkv'], engine: 'Native + HW' },
    { name: 'WebM', exts: ['.webm'], engine: 'Native + HW' },
    { name: 'AVI', exts: ['.avi'], engine: 'Compat / FFmpeg' },
    { name: 'WMV / ASF', exts: ['.wmv', '.asf'], engine: 'Compat / FFmpeg' },
    { name: 'MPEG / Transport Streams', exts: ['.mpg', '.mpeg', '.m2v', '.mts', '.m2ts', '.ts', '.vob'], engine: 'Compat / FFmpeg' },
    { name: 'MXF', exts: ['.mxf'], engine: 'Compat / FFmpeg' },
    { name: 'FLV / F4V / SWF', exts: ['.flv', '.f4v', '.swf'], engine: 'Compat / FFmpeg' },
    { name: '3GP / 3G2', exts: ['.3gp', '.3g2'], engine: 'Native + FFmpeg' },
    { name: 'OGG / OGV', exts: ['.ogg', '.ogv'], engine: 'Native' },
    { name: 'RM / RealMedia', exts: ['.rm'], engine: 'Compat / FFmpeg' },
    { name: 'AMV', exts: ['.amv'], engine: 'Compat / FFmpeg' },
    { name: 'YUV / Raw Video', exts: ['.yuv'], engine: 'Built-in Raw Engine' }
  ];

  const VIDEO_CODECS = [
    { name: 'H.264 / AVC', probe: 'video/mp4; codecs="avc1.42E01E"' },
    { name: 'H.265 / HEVC', probe: 'video/mp4; codecs="hvc1.1.6.L93.B0"' },
    { name: 'AV1', probe: 'video/mp4; codecs="av01.0.04M.08"' },
    { name: 'VP8', probe: 'video/webm; codecs="vp8"' },
    { name: 'VP9', probe: 'video/webm; codecs="vp09.00.10.08"' },
    { name: 'MPEG-2', probe: 'video/mpeg; codecs="mp2v"' },
    { name: 'MPEG-4 / DivX', probe: 'video/mp4; codecs="mp4v.20.8"' },
    { name: 'CineForm', probe: 'video/quicktime; codecs="CFHD"' },
    { name: 'Apple ProRes', probe: 'video/quicktime; codecs="apcn"' }
  ];

  const rawYuvCanvas = $('raw-yuv-canvas');
  const yuvState = {
    active: false,
    bytes: null,
    width: 640,
    height: 480,
    fps: 30,
    frameCount: 0,
    frameIndex: 0,
    playing: false,
    timer: null
  };

  function isRawYuvName(nameOrUrl) {
    return /\.yuv(\?|$)/i.test(String(nameOrUrl || ''));
  }

  function stopRawYuvLoop() {
    yuvState.playing = false;
    if (yuvState.timer) {
      clearTimeout(yuvState.timer);
      yuvState.timer = null;
    }
  }

  function inferYuvDimensions(name, byteLength) {
    const dimMatch = String(name || '').match(/(\d{3,4})\s*[xX×]\s*(\d{3,4})/);
    if (dimMatch) {
      const w = parseInt(dimMatch[1], 10);
      const h = parseInt(dimMatch[2], 10);
      if (w >= 64 && h >= 64 && w % 2 === 0 && h % 2 === 0) return { width: w, height: h };
    }
    const lower = String(name || '').toLowerCase();
    if (lower.includes('1080')) return { width: 1920, height: 1080 };
    if (lower.includes('720')) return { width: 1280, height: 720 };
    if (lower.includes('vga') || lower.includes('480')) return { width: 640, height: 480 };
    if (lower.includes('qcif')) return { width: 176, height: 144 };
    if (lower.includes('cif')) return { width: 352, height: 288 };
    if (lower.includes('qvga') || lower.includes('240')) return { width: 320, height: 240 };
    const presets = [[1920, 1080], [1280, 720], [640, 480], [352, 288], [320, 240], [176, 144]];
    for (const [w, h] of presets) {
      const fsz = (w * h * 3) / 2;
      if (byteLength >= fsz && byteLength % fsz === 0) return { width: w, height: h };
    }
    return { width: 640, height: 480 };
  }

  function renderRawYuvFrame(frameIdx) {
    if (!yuvState.active || !yuvState.bytes || !rawYuvCanvas) return;
    const w = yuvState.width;
    const h = yuvState.height;
    const frameBytes = (w * h * 3) / 2;
    const safeIdx = Math.max(0, Math.min(frameIdx, Math.max(0, yuvState.frameCount - 1)));
    const offset = safeIdx * frameBytes;
    if (offset + w * h > yuvState.bytes.length) return;

    if (rawYuvCanvas.width !== w || rawYuvCanvas.height !== h) {
      rawYuvCanvas.width = w;
      rawYuvCanvas.height = h;
    }
    const ctx = rawYuvCanvas.getContext('2d');
    const img = ctx.createImageData(w, h);
    const out = img.data;
    const data = yuvState.bytes;
    const yPlane = w * h;
    const uvPlane = (w >> 1) * (h >> 1);
    const uOff = offset + yPlane;
    const vOff = offset + yPlane + uvPlane;
    const halfW = w >> 1;

    let p = 0;
    for (let row = 0; row < h; row++) {
      const yRow = offset + row * w;
      const uvRow = (row >> 1) * halfW;
      for (let col = 0; col < w; col++) {
        const y = data[yRow + col];
        const uvIdx = uvRow + (col >> 1);
        const u = (uOff + uvIdx < data.length ? data[uOff + uvIdx] : 128) - 128;
        const v = (vOff + uvIdx < data.length ? data[vOff + uvIdx] : 128) - 128;
        const c = Math.max(0, y - 16);
        out[p++] = Math.max(0, Math.min(255, (298 * c + 409 * v + 128) >> 8));
        out[p++] = Math.max(0, Math.min(255, (298 * c - 100 * u - 208 * v + 128) >> 8));
        out[p++] = Math.max(0, Math.min(255, (298 * c + 516 * u + 128) >> 8));
        out[p++] = 255;
      }
    }
    ctx.putImageData(img, 0, 0);

    const curSec = safeIdx / yuvState.fps;
    const totalSec = yuvState.frameCount / yuvState.fps;
    $('player-time-current').textContent = fmtTime(curSec);
    $('player-time-total').textContent = fmtTime(totalSec);
    if (!pState.seeking && totalSec > 0) {
      $('player-seek-slider').value = String(Math.round((curSec / totalSec) * 1000));
    }
  }

  function scheduleRawYuvTick() {
    if (!yuvState.active || !yuvState.playing) return;
    renderRawYuvFrame(yuvState.frameIndex);
    const speed = Number($('player-speed-select').value) || 1;
    const delayMs = Math.max(12, Math.round((1000 / yuvState.fps) / speed));
    yuvState.timer = setTimeout(() => {
      if (!yuvState.active || !yuvState.playing) return;
      if (yuvState.frameIndex + 1 < yuvState.frameCount) {
        yuvState.frameIndex += 1;
        scheduleRawYuvTick();
      } else if (pState.repeatMode === 'one' || pState.repeatMode === 'all') {
        yuvState.frameIndex = 0;
        scheduleRawYuvTick();
      } else {
        yuvState.playing = false;
        $('btn-player-playpause').textContent = 'Play';
      }
    }, delayMs);
  }

  async function startRawYuvPlayback(item) {
    stopRawYuvLoop();
    videoEl.pause();
    videoEl.removeAttribute('src');
    videoEl.classList.add('hidden');
    musicOverlay.classList.add('hidden');
    if (rawYuvCanvas) rawYuvCanvas.classList.remove('hidden');
    $('raw-yuv-controls')?.classList.remove('hidden');

    let bytes = null;
    try {
      if (item.rawBytes) {
        bytes = item.rawBytes;
      } else if (String(item.url || '').startsWith('blob:')) {
        const res = await fetch(item.url);
        bytes = new Uint8Array(await res.arrayBuffer());
      } else if (typeof velo.readRawYuvFile === 'function') {
        const res = await velo.readRawYuvFile(item.filePath || item.url);
        bytes = res && res.bytes ? new Uint8Array(res.bytes) : null;
      }
    } catch (err) {
      toast(`Unable to load raw .yuv file: ${err.message}`);
      return;
    }
    if (!bytes || !bytes.length) {
      toast('Raw .yuv file appears empty.');
      return;
    }

    const dims = inferYuvDimensions(item.title, bytes.length);
    yuvState.active = true;
    yuvState.bytes = bytes;
    yuvState.width = dims.width;
    yuvState.height = dims.height;
    yuvState.frameIndex = 0;
    const fsz = (dims.width * dims.height * 3) / 2;
    yuvState.frameCount = Math.max(1, Math.floor(bytes.length / fsz));
    const sel = $('yuv-res-select');
    if (sel) sel.value = `${dims.width}x${dims.height}`;
    $('player-subtitle').textContent = `YUV Raw (${dims.width}×${dims.height}) • ${yuvState.frameCount} frames • ${yuvState.fps} fps`;
    $('player-active-format-badge').textContent = `YUV420p ${dims.width}×${dims.height}`;
    $('btn-player-playpause').textContent = 'Pause';
    yuvState.playing = true;
    scheduleRawYuvTick();
  }

  function renderFormatsDrawer() {
    const codecsGrid = $('player-codecs-grid');
    const containersList = $('player-containers-list');
    if (!codecsGrid || !containersList) return;
    clearChildren(codecsGrid);
    clearChildren(containersList);

    for (const c of VIDEO_CODECS) {
      const res = videoEl.canPlayType(c.probe);
      const status = res === 'probably' ? 'Native HW/SW' : (res === 'maybe' ? 'Supported' : 'Compat / FFmpeg');
      const color = res ? '#10b981' : '#94a3b8';
      codecsGrid.appendChild(el('span', {
        className: 'small-btn',
        style: `cursor:default; border-color:${color}; color:${color}; font-size:11px;`,
        text: `${c.name}: ${status}`
      }));
    }

    for (const c of VIDEO_CONTAINERS) {
      containersList.appendChild(el('div', {
        className: 'list-card',
        style: 'padding:6px 8px; flex-direction:column; align-items:flex-start; gap:2px;'
      }, [
        el('div', { className: 'list-card-title', style: 'font-size:12px;', text: `${c.name}  (${c.engine})` }),
        el('div', { className: 'list-card-sub', style: 'font-family:monospace; color:#38bdf8;', text: c.exts.join(' ') })
      ]));
    }
  }
  renderFormatsDrawer();

  function playQueueIndex(idx, startTimeSec = 0) {
    if (idx < 0 || idx >= pState.queue.length) return;
    stopRawYuvLoop();
    yuvState.active = false;
    pState.seeking = false;
    if (rawYuvCanvas) rawYuvCanvas.classList.add('hidden');
    $('raw-yuv-controls')?.classList.add('hidden');

    pState.currentIndex = idx;
    const item = pState.queue[idx];
    item._compatTried = false;
    pState.isAudioMode = item.mediaType === 'audio';
    pState.abPointA = null;
    pState.abPointB = null;
    updateAbBanner();

    $('player-title').textContent = item.title || 'Velo Pro Media Player';
    $('player-subtitle').textContent = `${item.mediaType === 'audio' ? 'Hi-Fi Audio' : 'Video'} • ${item.mimeType || 'Media'} • Track ${idx + 1}/${pState.queue.length}`;
    $('player-active-format-badge').textContent = (item.title || '').split('.').pop()?.toUpperCase() || 'MEDIA';
    $('music-stage-title').textContent = item.title || 'Audio Track';
    $('mini-music-title').textContent = item.title || 'Audio Track';
    $('player-seek-slider').value = '0';
    $('player-time-current').textContent = '00:00';
    $('player-time-total').textContent = '00:00';

    if (!pState.isAudioMode && (isRawYuvName(item.title) || isRawYuvName(item.url))) {
      renderQueue();
      startRawYuvPlayback(item);
      return;
    }

    musicOverlay.classList.toggle('hidden', !pState.isAudioMode);
    videoEl.classList.toggle('hidden', pState.isAudioMode);

    if (typeof onMediaPlayStart === 'function') {
      try { onMediaPlayStart(); } catch {}
    }

    videoEl.src = item.url;
    videoEl.load();
    videoEl.playbackRate = Number($('player-speed-select').value) || 1;
    applyAudioDsp();
    applyVideoPresentation();

    if (startTimeSec > 0) {
      videoEl.addEventListener('loadedmetadata', () => {
        try { videoEl.currentTime = startTimeSec; } catch {}
      }, { once: true });
    }
    videoEl.play().catch(() => {});
    if (pState.isAudioMode) startMusicVisualizer();
    renderQueue();
    syncMiniMusicBar();
  }

  function nextTrack(manual = false) {
    if (!pState.queue.length) return false;
    if (!manual && pState.repeatMode === 'one') {
      if (yuvState.active) {
        yuvState.frameIndex = 0;
        yuvState.playing = true;
        scheduleRawYuvTick();
        return true;
      }
      videoEl.currentTime = 0;
      videoEl.play().catch(() => {});
      return true;
    }
    if (pState.queue.length === 1) {
      if (pState.repeatMode === 'all' || pState.repeatMode === 'one') {
        if (yuvState.active) {
          yuvState.frameIndex = 0;
          yuvState.playing = true;
          scheduleRawYuvTick();
          return true;
        }
        videoEl.currentTime = 0;
        videoEl.play().catch(() => {});
        return true;
      }
      return false;
    }
    let nextIdx = -1;
    if (pState.shuffle) {
      const candidates = pState.queue.map((_, i) => i).filter((i) => i !== pState.currentIndex);
      nextIdx = candidates[Math.floor(Math.random() * candidates.length)];
    } else if (pState.currentIndex + 1 < pState.queue.length) {
      nextIdx = pState.currentIndex + 1;
    } else if (pState.repeatMode === 'all' || manual) {
      nextIdx = 0;
    }
    if (nextIdx >= 0) {
      playQueueIndex(nextIdx);
      return true;
    }
    return false;
  }

  function prevTrack() {
    if (yuvState.active) {
      if (yuvState.frameIndex > yuvState.fps * 4) {
        yuvState.frameIndex = 0;
        renderRawYuvFrame(0);
        return;
      }
    } else if ((videoEl.currentTime || 0) > 4) {
      videoEl.currentTime = 0;
      return;
    }
    if (pState.queue.length > 1) {
      const prevIdx = pState.currentIndex > 0 ? pState.currentIndex - 1 : pState.queue.length - 1;
      playQueueIndex(prevIdx);
    }
  }

  function syncMiniMusicBar() {
    const bar = $('mini-music-bar');
    const modalHidden = $('modal-player').classList.contains('hidden');
    const active = getCurrentItem();
    const showBar = pState.backgroundAudioMode && modalHidden && active && videoEl.src;
    bar.classList.toggle('hidden', !showBar);
    if (showBar) {
      $('mini-music-title').textContent = active.title;
      $('btn-mini-play').textContent = videoEl.paused ? 'Play' : 'Pause';
      const dur = Number.isFinite(videoEl.duration) ? videoEl.duration : 0;
      $('mini-music-time').textContent = `${fmtTime(videoEl.currentTime)} / ${fmtTime(dur)}`;
    }
  }

  // --- Sleep Timer ---
  function setSleepTimer(minutes) {
    if (pState.sleepInterval) {
      clearInterval(pState.sleepInterval);
      pState.sleepInterval = null;
    }
    pState.sleepMode = Number(minutes) || 0;
    if (pState.sleepMode === 0) {
      pState.sleepRemainingSec = 0;
      $('sleep-timer-status').textContent = 'Off';
      $('btn-player-panel-sleep').textContent = 'Sleep';
      return;
    }
    if (pState.sleepMode === -1) {
      $('sleep-timer-status').textContent = 'Pause at End of Track';
      $('btn-player-panel-sleep').textContent = 'Sleep: End';
      toast('Sleep timer set for End of Track');
      return;
    }
    pState.sleepRemainingSec = pState.sleepMode * 60;
    const tick = () => {
      $('sleep-timer-status').textContent = `Pausing in ${fmtTime(pState.sleepRemainingSec)}`;
      $('btn-player-panel-sleep').textContent = `Sleep ${fmtTime(pState.sleepRemainingSec)}`;
      if (pState.sleepRemainingSec <= 0) {
        clearInterval(pState.sleepInterval);
        pState.sleepInterval = null;
        pState.sleepMode = 0;
        videoEl.pause();
        $('sleep-timer-status').textContent = 'Off';
        $('btn-player-panel-sleep').textContent = 'Sleep';
        toast('Sleep timer finished — playback paused.');
      } else {
        pState.sleepRemainingSec -= 1;
      }
    };
    tick();
    pState.sleepInterval = setInterval(tick, 1000);
    toast(`Sleep timer started for ${pState.sleepMode} minutes`);
  }

  // --- Frame Snapshot PNG ---
  async function captureFrameSnapshot() {
    if (yuvState.active && rawYuvCanvas && rawYuvCanvas.width > 0) {
      try {
        const dataUrl = rawYuvCanvas.toDataURL('image/png');
        const cur = getCurrentItem();
        const rec = await velo.saveVideoSnapshot({ dataUrl, title: cur ? cur.title : 'velo_yuv_frame' });
        showHud('Snapshot Saved!');
        toast(`Saved YUV frame snapshot: ${rec.filename}`);
      } catch (err) {
        toast(`Snapshot failed: ${err.message}`);
      }
      return;
    }
    if (pState.isAudioMode || !videoEl.videoWidth || !videoEl.videoHeight) {
      toast('Play a video frame first to capture a snapshot.');
      return;
    }
    try {
      const c = document.createElement('canvas');
      c.width = videoEl.videoWidth;
      c.height = videoEl.videoHeight;
      const ctx = c.getContext('2d');
      ctx.drawImage(videoEl, 0, 0, c.width, c.height);
      const dataUrl = c.toDataURL('image/png');
      const cur = getCurrentItem();
      const rec = await velo.saveVideoSnapshot({
        dataUrl,
        title: cur ? cur.title : 'velo_video'
      });
      showHud('Snapshot Saved!');
      toast(`Saved frame snapshot: ${rec.filename}`);
    } catch (err) {
      toast(`Snapshot failed: ${err.message}`);
    }
  }

  // --- Pop out to Always-on-Top Floating PiP Window ---
  async function popOutToFloatingPip() {
    const cur = getCurrentItem();
    if (!cur || !cur.url) {
      toast('Open a video first to use Floating PiP.');
      return false;
    }
    if (pState.isAudioMode) {
      toast('Floating PiP is for video playback. Use Bg Audio for music.');
      return false;
    }
    const payload = {
      url: cur.url,
      title: cur.title,
      mimeType: cur.mimeType || 'video/mp4',
      currentTime: videoEl.currentTime || 0,
      playbackRate: videoEl.playbackRate || 1,
      volume: Math.min(1, pState.volumePercent / 100)
    };
    videoEl.pause();
    pState.backgroundAudioMode = false;
    closeModal('modal-player');
    await velo.openFloatingPip(payload);
    return true;
  }

  // --- Drawer Switcher ---
  const DRAWER_IDS = ['panel-player-eq', 'panel-player-subtitles', 'panel-player-queue', 'panel-player-sleep', 'panel-player-formats'];
  function toggleDrawer(id) {
    for (const dId of DRAWER_IDS) {
      const node = $(dId);
      if (!node) continue;
      if (dId === id) node.classList.toggle('hidden');
      else node.classList.add('hidden');
    }
  }

  // --- Lock Screen Controls ---
  function setLocked(locked) {
    pState.locked = Boolean(locked);
    controlsWrap.classList.toggle('hidden', pState.locked);
    unlockBtn.classList.toggle('hidden', !pState.locked);
    if (pState.locked) {
      DRAWER_IDS.forEach((dId) => $(dId)?.classList.add('hidden'));
      showHud('Controls Locked');
    } else {
      showHud('Controls Unlocked');
    }
  }

  // --- Wire Events ---
  videoEl.addEventListener('timeupdate', () => {
    const cur = videoEl.currentTime || 0;
    const dur = Number.isFinite(videoEl.duration) && videoEl.duration > 0 ? videoEl.duration : 0;
    $('player-time-current').textContent = fmtTime(cur);
    $('player-time-total').textContent = fmtTime(dur);
    if (!pState.seeking && dur > 0) {
      $('player-seek-slider').value = String(Math.round((cur / dur) * 1000));
    }
    // Enforce A-B Repeat Loop
    if (pState.abPointA !== null && pState.abPointB !== null && pState.abPointB > pState.abPointA + 0.3 && cur >= pState.abPointB) {
      videoEl.currentTime = pState.abPointA;
    }
    updateActiveSubtitle();
    syncMiniMusicBar();
  });

  videoEl.addEventListener('play', () => {
    if (pState.audioCtx && pState.audioCtx.state === 'suspended') {
      pState.audioCtx.resume().catch(() => {});
    }
    if (typeof onMediaPlayStart === 'function') {
      try { onMediaPlayStart(); } catch {}
    }
    $('btn-player-playpause').textContent = 'Pause';
    if (pState.isAudioMode) startMusicVisualizer();
    syncMiniMusicBar();
  });

  videoEl.addEventListener('pause', () => {
    $('btn-player-playpause').textContent = 'Play';
    syncMiniMusicBar();
  });

  videoEl.addEventListener('ended', () => {
    if (pState.sleepMode === -1) {
      setSleepTimer(0);
      toast('Sleep timer paused playback at end of track.');
      return;
    }
    nextTrack(false);
  });

  videoEl.addEventListener('loadedmetadata', () => {
    if (!pState.isAudioMode && videoEl.videoWidth > 0) {
      const cur = getCurrentItem();
      $('player-subtitle').textContent = `${videoEl.videoWidth}×${videoEl.videoHeight} • ${cur?.mimeType || 'Video'} • ${videoEl.playbackRate}x`;
    }
  });

  // Automatic FFmpeg compatibility remux/transcode fallback for legacy/broadcast containers on Windows
  videoEl.addEventListener('error', async () => {
    // Ignore spurious error events fired when src is intentionally cleared on close or clear-queue
    if (!videoEl.getAttribute('src')) return;
    if (videoEl.error && videoEl.error.code === 1) return; // MEDIA_ERR_ABORTED
    const cur = getCurrentItem();
    if (!cur || yuvState.active || cur._compatTried) return;
    cur._compatTried = true;
    const srcPath = cur.filePath || cur.url || '';
    const isLocalPath = srcPath.startsWith('file://') || /^[a-zA-Z]:[\\/]/.test(srcPath);
    if (!pState.isAudioMode && isLocalPath && typeof velo.transcodeCompatVideo === 'function') {
      showHud('Converting format via FFmpeg...');
      toast(`Container needs compatibility decoding (${cur.title}). Checking FFmpeg...`);
      try {
        const res = await velo.transcodeCompatVideo(srcPath);
        if (res && res.ok && res.fileUrl) {
          videoEl.src = res.fileUrl;
          videoEl.load();
          videoEl.play().catch(() => {});
          showHud('FFmpeg Compat Ready');
          return;
        }
      } catch {}
    }
    toast(`Could not play "${cur.title}". Format may need FFmpeg on PATH or a supported codec.`);
  });

  // Stage mouse gestures: click to play/pause, dblclick fullscreen, wheel for volume (right) / brightness (left)
  stageEl.addEventListener('click', (e) => {
    if (pState.locked || e.target === unlockBtn) return;
    if (videoEl.paused) videoEl.play().catch(() => {});
    else videoEl.pause();
  });

  stageEl.addEventListener('dblclick', () => {
    if (pState.locked) return;
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    else stageEl.requestFullscreen().catch(() => {});
  });

  stageEl.addEventListener('wheel', (e) => {
    if (pState.locked) return;
    e.preventDefault();
    const rect = stageEl.getBoundingClientRect();
    const isLeft = (e.clientX - rect.left) < rect.width * 0.4;
    const step = e.deltaY < 0 ? 1 : -1;
    if (isLeft && !pState.isAudioMode) {
      pState.brightness = Math.max(40, Math.min(180, pState.brightness + step * 5));
      $('video-brightness-slider').value = String(pState.brightness);
      $('video-brightness-val').textContent = `${pState.brightness}%`;
      applyVideoPresentation();
      showHud(`Brightness ${pState.brightness}%`);
    } else {
      pState.volumePercent = Math.max(0, Math.min(200, pState.volumePercent + step * 6));
      videoEl.muted = pState.volumePercent === 0;
      applyAudioDsp();
      showHud(`Volume ${pState.volumePercent}%${pState.volumePercent > 100 ? ' (Boost)' : ''}`);
    }
  }, { passive: false });

  // Drag & Drop local videos, audio, or .SRT/.VTT subtitle files directly onto the stage!
  stageEl.addEventListener('dragover', (e) => {
    e.preventDefault();
    stageEl.classList.add('drag-over');
  });
  stageEl.addEventListener('dragleave', () => stageEl.classList.remove('drag-over'));
  stageEl.addEventListener('drop', async (e) => {
    e.preventDefault();
    stageEl.classList.remove('drag-over');
    const files = Array.from(e.dataTransfer?.files || []);
    if (!files.length) return;
    const mediaAdded = [];
    for (const f of files) {
      const name = f.name || 'Dropped Media';
      if (/\.(srt|vtt)$/i.test(name)) {
        const text = await f.text();
        pState.subCues = parseSubtitlesText(text);
        pState.subEnabled = true;
        $('sub-file-status').textContent = `${name} (${pState.subCues.length} cues)`;
        toast(`Loaded subtitles: ${name}`);
      } else {
        const isVideoExt = /\.(mp4|m4v|m4p|mov|qt|mkv|webm|avi|wmv|asf|mpg|mpeg|m2v|mts|m2ts|ts|vob|mxf|flv|f4v|swf|3gp|3g2|ogv|rm|amv|yuv|m3u8|mpd)$/i.test(name);
        const isAudio = !isVideoExt && (/\.(mp3|wav|ogg|m4a|flac|aac|opus)$/i.test(name) || String(f.type || '').startsWith('audio/'));
        const blobUrl = URL.createObjectURL(f);
        mediaAdded.push({
          title: name,
          url: blobUrl,
          filePath: f.path || '',
          mimeType: f.type || (isAudio ? 'audio/mpeg' : (isRawYuvName(name) ? 'video/x-raw-yuv' : 'video/mp4')),
          mediaType: isAudio ? 'audio' : 'video'
        });
      }
    }
    if (mediaAdded.length) {
      const startIdx = pState.queue.length;
      pState.queue.push(...mediaAdded);
      playQueueIndex(startIdx);
      toast(`Loaded ${mediaAdded.length} dropped file(s)`);
    }
  });

  // Transport & Header Buttons
  $('btn-player-playpause').addEventListener('click', () => {
    if (yuvState.active) {
      if (yuvState.playing) {
        stopRawYuvLoop();
        $('btn-player-playpause').textContent = 'Play';
      } else {
        if (yuvState.frameIndex + 1 >= yuvState.frameCount) yuvState.frameIndex = 0;
        yuvState.playing = true;
        $('btn-player-playpause').textContent = 'Pause';
        scheduleRawYuvTick();
      }
      return;
    }
    if (videoEl.paused) videoEl.play().catch(() => {});
    else videoEl.pause();
  });
  $('btn-player-rew').addEventListener('click', () => {
    if (yuvState.active) {
      yuvState.frameIndex = Math.max(0, yuvState.frameIndex - yuvState.fps * 10);
      renderRawYuvFrame(yuvState.frameIndex);
      showHud('-10s');
      return;
    }
    videoEl.currentTime = Math.max(0, (videoEl.currentTime || 0) - 10);
    showHud('-10s');
  });
  $('btn-player-fwd').addEventListener('click', () => {
    if (yuvState.active) {
      yuvState.frameIndex = Math.min(Math.max(0, yuvState.frameCount - 1), yuvState.frameIndex + yuvState.fps * 10);
      renderRawYuvFrame(yuvState.frameIndex);
      showHud('+10s');
      return;
    }
    const dur = Number.isFinite(videoEl.duration) ? videoEl.duration : Infinity;
    videoEl.currentTime = Math.min(dur, (videoEl.currentTime || 0) + 10);
    showHud('+10s');
  });
  $('btn-player-prev').addEventListener('click', prevTrack);
  $('btn-player-next').addEventListener('click', () => nextTrack(true));
  $('btn-player-lock').addEventListener('click', () => setLocked(true));
  unlockBtn.addEventListener('click', () => setLocked(false));

  const seekSlider = $('player-seek-slider');
  seekSlider.addEventListener('input', () => {
    pState.seeking = true;
    if (yuvState.active && yuvState.frameCount > 0) {
      yuvState.frameIndex = Math.round((Number(seekSlider.value) / 1000) * (yuvState.frameCount - 1));
      renderRawYuvFrame(yuvState.frameIndex);
      return;
    }
    const dur = Number.isFinite(videoEl.duration) && videoEl.duration > 0 ? videoEl.duration : 0;
    if (dur > 0) {
      videoEl.currentTime = (Number(seekSlider.value) / 1000) * dur;
    }
  });
  const endSeekDrag = () => { pState.seeking = false; };
  seekSlider.addEventListener('change', endSeekDrag);
  seekSlider.addEventListener('pointerup', endSeekDrag);
  seekSlider.addEventListener('mouseup', endSeekDrag);
  seekSlider.addEventListener('blur', endSeekDrag);

  $('btn-player-mute').addEventListener('click', () => {
    videoEl.muted = !videoEl.muted;
    applyAudioDsp();
  });
  $('player-volume-slider').addEventListener('input', (e) => {
    pState.volumePercent = Number(e.target.value) || 0;
    videoEl.muted = pState.volumePercent === 0;
    applyAudioDsp();
  });
  $('player-speed-select').addEventListener('change', (e) => {
    const rate = Number(e.target.value) || 1;
    videoEl.playbackRate = rate;
    showHud(`Speed ${rate}x`);
  });
  $('btn-player-aspect').addEventListener('click', () => {
    pState.aspectIdx = (pState.aspectIdx + 1) % ASPECT_MODES.length;
    applyVideoPresentation();
    showHud(`Aspect: ${ASPECT_MODES[pState.aspectIdx].label}`);
  });
  $('btn-player-ab').addEventListener('click', () => {
    const now = videoEl.currentTime || 0;
    if (pState.abPointA === null) {
      pState.abPointA = now;
      showHud(`Point A: ${fmtTime(now)}`);
    } else if (pState.abPointB === null) {
      if (now > pState.abPointA + 0.5) {
        pState.abPointB = now;
        showHud(`A-B Loop: ${fmtTime(pState.abPointA)} → ${fmtTime(now)}`);
      } else {
        pState.abPointA = now;
      }
    } else {
      pState.abPointA = null;
      pState.abPointB = null;
      showHud('A-B Loop Cleared');
    }
    updateAbBanner();
  });
  $('btn-player-ab-clear').addEventListener('click', () => {
    pState.abPointA = null;
    pState.abPointB = null;
    updateAbBanner();
  });
  $('btn-player-snapshot').addEventListener('click', captureFrameSnapshot);
  $('btn-player-fullscreen').addEventListener('click', () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    else stageEl.requestFullscreen().catch(() => {});
  });
  $('btn-player-pip').addEventListener('click', popOutToFloatingPip);
  $('btn-player-bg-minimize').addEventListener('click', () => {
    if (!videoEl.src) return;
    pState.backgroundAudioMode = true;
    $('modal-player').classList.add('hidden');
    syncMiniMusicBar();
    toast('Playing audio in background bar');
  });

  // Mini Now Playing Bar controls
  $('btn-mini-prev').addEventListener('click', prevTrack);
  $('btn-mini-next').addEventListener('click', () => nextTrack(true));
  $('btn-mini-play').addEventListener('click', () => {
    if (videoEl.paused) videoEl.play().catch(() => {});
    else videoEl.pause();
    syncMiniMusicBar();
  });
  $('btn-mini-expand').addEventListener('click', () => {
    pState.backgroundAudioMode = false;
    $('mini-music-bar').classList.add('hidden');
    openModal('modal-player');
    if (pState.isAudioMode) startMusicVisualizer();
  });
  $('btn-mini-close').addEventListener('click', () => {
    pState.backgroundAudioMode = false;
    videoEl.pause();
    $('mini-music-bar').classList.add('hidden');
  });

  // Drawer Toggles
  $('btn-player-panel-formats')?.addEventListener('click', () => { renderFormatsDrawer(); toggleDrawer('panel-player-formats'); });
  $('btn-player-panel-eq').addEventListener('click', () => toggleDrawer('panel-player-eq'));
  $('btn-player-panel-sub').addEventListener('click', () => toggleDrawer('panel-player-subtitles'));
  $('btn-player-panel-queue').addEventListener('click', () => { renderQueue(); toggleDrawer('panel-player-queue'); });
  $('btn-player-panel-sleep').addEventListener('click', () => toggleDrawer('panel-player-sleep'));

  // Raw YUV Resolution & FPS selectors
  $('yuv-res-select')?.addEventListener('change', (e) => {
    if (!yuvState.active || !yuvState.bytes) return;
    const [w, h] = String(e.target.value || '640x480').split('x').map((n) => parseInt(n, 10));
    if (w > 0 && h > 0) {
      yuvState.width = w;
      yuvState.height = h;
      const fsz = (w * h * 3) / 2;
      yuvState.frameCount = Math.max(1, Math.floor(yuvState.bytes.length / fsz));
      yuvState.frameIndex = Math.min(yuvState.frameIndex, yuvState.frameCount - 1);
      $('player-subtitle').textContent = `YUV Raw (${w}×${h}) • ${yuvState.frameCount} frames • ${yuvState.fps} fps`;
      renderRawYuvFrame(yuvState.frameIndex);
    }
  });
  $('yuv-fps-select')?.addEventListener('change', (e) => {
    yuvState.fps = parseInt(e.target.value, 10) || 30;
    if (yuvState.active) {
      $('player-subtitle').textContent = `YUV Raw (${yuvState.width}×${yuvState.height}) • ${yuvState.frameCount} frames • ${yuvState.fps} fps`;
    }
  });

  // EQ Controls
  $('eq-enable-toggle').addEventListener('change', (e) => {
    pState.eqEnabled = e.target.checked;
    applyAudioDsp();
  });
  $('eq-preset-select').addEventListener('change', (e) => {
    const preset = EQ_PRESETS[e.target.value] || EQ_PRESETS.flat;
    pState.eqEnabled = true;
    $('eq-enable-toggle').checked = true;
    pState.eqBands = [...preset];
    document.querySelectorAll('.eq-slider').forEach((sl) => {
      const idx = Number(sl.getAttribute('data-band'));
      sl.value = String(pState.eqBands[idx] || 0);
      $(`eq-val-${idx}`).textContent = `${pState.eqBands[idx] >= 0 ? '+' : ''}${pState.eqBands[idx]} dB`;
    });
    applyAudioDsp();
  });
  document.querySelectorAll('.eq-slider').forEach((sl) => {
    sl.addEventListener('input', () => {
      const idx = Number(sl.getAttribute('data-band'));
      const val = Number(sl.value) || 0;
      pState.eqEnabled = true;
      $('eq-enable-toggle').checked = true;
      pState.eqBands[idx] = val;
      $(`eq-val-${idx}`).textContent = `${val >= 0 ? '+' : ''}${val} dB`;
      applyAudioDsp();
    });
  });
  $('eq-bass-slider').addEventListener('input', (e) => {
    pState.bassBoostDb = Number(e.target.value) || 0;
    $('eq-bass-val').textContent = `+${pState.bassBoostDb} dB`;
    applyAudioDsp();
  });
  $('video-brightness-slider').addEventListener('input', (e) => {
    pState.brightness = Number(e.target.value) || 100;
    $('video-brightness-val').textContent = `${pState.brightness}%`;
    applyVideoPresentation();
  });
  $('video-contrast-slider').addEventListener('input', (e) => {
    pState.contrast = Number(e.target.value) || 100;
    $('video-contrast-val').textContent = `${pState.contrast}%`;
    applyVideoPresentation();
  });
  $('btn-eq-reset').addEventListener('click', () => {
    pState.eqEnabled = false;
    pState.eqBands = [0, 0, 0, 0, 0];
    pState.bassBoostDb = 0;
    pState.volumePercent = 100;
    pState.brightness = 100;
    pState.contrast = 100;
    $('eq-enable-toggle').checked = false;
    $('eq-preset-select').value = 'flat';
    $('eq-bass-slider').value = '0';
    $('eq-bass-val').textContent = '0 dB';
    $('video-brightness-slider').value = '100';
    $('video-brightness-val').textContent = '100%';
    $('video-contrast-slider').value = '100';
    $('video-contrast-val').textContent = '100%';
    document.querySelectorAll('.eq-slider').forEach((sl) => {
      const idx = Number(sl.getAttribute('data-band'));
      sl.value = '0';
      $(`eq-val-${idx}`).textContent = '0 dB';
    });
    applyAudioDsp();
    applyVideoPresentation();
    showHud('EQ & Video Reset');
  });

  // Subtitle Controls
  $('btn-sub-load').addEventListener('click', async () => {
    try {
      const res = await velo.pickSubtitleFile();
      if (!res) return;
      const cues = parseSubtitlesText(res.text);
      if (!cues.length) {
        toast('No valid .SRT or .VTT cues found in file.');
        return;
      }
      pState.subCues = cues;
      pState.subEnabled = true;
      $('sub-enable-toggle').checked = true;
      $('sub-file-status').textContent = `${res.filename} (${cues.length} cues)`;
      updateActiveSubtitle();
      toast(`Loaded ${res.filename}`);
    } catch (err) {
      toast(`Subtitle load error: ${err.message}`);
    }
  });
  $('sub-enable-toggle').addEventListener('change', (e) => {
    pState.subEnabled = e.target.checked;
    updateActiveSubtitle();
  });
  $('btn-sub-clear').addEventListener('click', () => {
    pState.subCues = [];
    $('sub-file-status').textContent = 'No subtitle loaded';
    subOverlay.classList.add('hidden');
  });
  $('sub-size-slider').addEventListener('input', (e) => {
    pState.subFontSize = Number(e.target.value) || 20;
    $('sub-size-val').textContent = `${pState.subFontSize}px`;
    applySubtitleStyle();
  });
  $('sub-style-select').addEventListener('change', (e) => {
    pState.subStyle = e.target.value || 'classic';
    applySubtitleStyle();
  });
  const updateSyncLabel = () => {
    $('sub-sync-val').textContent = `${pState.subOffsetSec >= 0 ? '+' : ''}${pState.subOffsetSec.toFixed(2)}s`;
    updateActiveSubtitle();
  };
  $('btn-sub-sync-minus').addEventListener('click', () => {
    pState.subOffsetSec = Math.max(-5, pState.subOffsetSec - 0.25);
    updateSyncLabel();
  });
  $('btn-sub-sync-reset').addEventListener('click', () => {
    pState.subOffsetSec = 0;
    updateSyncLabel();
  });
  $('btn-sub-sync-plus').addEventListener('click', () => {
    pState.subOffsetSec = Math.min(5, pState.subOffsetSec + 0.25);
    updateSyncLabel();
  });

  // Queue Controls
  $('btn-queue-shuffle').addEventListener('click', () => {
    pState.shuffle = !pState.shuffle;
    renderQueue();
  });
  $('btn-queue-repeat').addEventListener('click', () => {
    const order = ['off', 'one', 'all'];
    pState.repeatMode = order[(order.indexOf(pState.repeatMode) + 1) % order.length];
    renderQueue();
  });
  $('btn-queue-add-videos').addEventListener('click', async () => {
    const files = await velo.pickLocalFiles({ kind: 'video', multiple: true });
    if (files && files.length) {
      const start = pState.queue.length;
      files.forEach((f) => pState.queue.push({ title: f.filename, url: f.fileUrl, filePath: f.filePath || '', mimeType: f.mimeType, mediaType: 'video' }));
      renderQueue();
      if (pState.currentIndex < 0) playQueueIndex(start);
      else toast(`Added ${files.length} video(s) to queue`);
    }
  });
  $('btn-queue-add-audio').addEventListener('click', async () => {
    const files = await velo.pickLocalFiles({ kind: 'audio', multiple: true });
    if (files && files.length) {
      const start = pState.queue.length;
      files.forEach((f) => pState.queue.push({ title: f.filename, url: f.fileUrl, filePath: f.filePath || '', mimeType: f.mimeType, mediaType: 'audio' }));
      renderQueue();
      if (pState.currentIndex < 0) playQueueIndex(start);
      else toast(`Added ${files.length} music track(s) to queue`);
    }
  });
  $('btn-queue-add-downloads').addEventListener('click', () => {
    const dls = (getDownloads() || []).filter((d) => d.state === 'completed' && (d.mediaType === 'video' || d.mediaType === 'audio'));
    if (!dls.length) {
      toast('No downloaded video or audio files yet.');
      return;
    }
    const existingUrls = new Set(pState.queue.map((q) => q.url));
    let added = 0;
    const start = pState.queue.length;
    for (const d of dls) {
      if (d.fileUrl && !existingUrls.has(d.fileUrl)) {
        pState.queue.push({ title: d.filename, url: d.fileUrl, filePath: d.filePath || '', mimeType: d.mimeType, mediaType: d.mediaType });
        added += 1;
      }
    }
    renderQueue();
    if (added > 0 && pState.currentIndex < 0) playQueueIndex(start);
    toast(added > 0 ? `Added ${added} downloaded media file(s) to queue` : 'All downloads are already in queue');
  });
  $('btn-queue-clear').addEventListener('click', () => {
    stopRawYuvLoop();
    yuvState.active = false;
    pState.backgroundAudioMode = false;
    videoEl.pause();
    videoEl.removeAttribute('src');
    videoEl.load();
    pState.queue = [];
    pState.currentIndex = -1;
    renderQueue();
    syncMiniMusicBar();
  });

  // Sleep Timer buttons
  document.querySelectorAll('.sleep-opt-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      setSleepTimer(Number(btn.getAttribute('data-sleep-min')) || 0);
    });
  });

  // Keyboard shortcuts when Pro Player modal is open
  window.addEventListener('keydown', (e) => {
    if ($('modal-player').classList.contains('hidden')) return;
    if (e.target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(e.target.tagName)) return;
    const key = e.key.toLowerCase();
    if (key === 'l') {
      e.preventDefault();
      setLocked(!pState.locked);
      return;
    }
    if (pState.locked) return;
    if (e.code === 'Space') {
      e.preventDefault();
      if (videoEl.paused) videoEl.play().catch(() => {});
      else videoEl.pause();
    } else if (e.key === 'ArrowLeft') {
      e.preventDefault();
      videoEl.currentTime = Math.max(0, (videoEl.currentTime || 0) - 10);
      showHud('-10s');
    } else if (e.key === 'ArrowRight') {
      e.preventDefault();
      videoEl.currentTime = (videoEl.currentTime || 0) + 10;
      showHud('+10s');
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      pState.volumePercent = Math.min(200, pState.volumePercent + 10);
      videoEl.muted = false;
      applyAudioDsp();
      showHud(`Volume ${pState.volumePercent}%`);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      pState.volumePercent = Math.max(0, pState.volumePercent - 10);
      applyAudioDsp();
      showHud(`Volume ${pState.volumePercent}%`);
    } else if (key === 'm') {
      videoEl.muted = !videoEl.muted;
      applyAudioDsp();
      showHud(videoEl.muted ? 'Muted' : `Volume ${pState.volumePercent}%`);
    } else if (key === 'f') {
      if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
      else stageEl.requestFullscreen().catch(() => {});
    } else if (key === 'a') {
      pState.aspectIdx = (pState.aspectIdx + 1) % ASPECT_MODES.length;
      applyVideoPresentation();
      showHud(`Aspect: ${ASPECT_MODES[pState.aspectIdx].label}`);
    } else if (key === 's') {
      captureFrameSnapshot();
    } else if (e.key === ']' || e.key === '[') {
      const sel = $('player-speed-select');
      const nextIdx = Math.max(0, Math.min(sel.options.length - 1, sel.selectedIndex + (e.key === ']' ? 1 : -1)));
      sel.selectedIndex = nextIdx;
      videoEl.playbackRate = Number(sel.value) || 1;
      showHud(`Speed ${videoEl.playbackRate}x`);
    }
  });

  // Public API for app.js
  return {
    openItems(items, startIndex = 0, startTimeSec = 0) {
      pState.backgroundAudioMode = false;
      $('mini-music-bar').classList.add('hidden');
      if (Array.isArray(items) && items.length > 0) {
        pState.queue = items.map((f) => ({
          title: f.title || f.filename || f.displayName || 'Velo Media',
          url: f.url || f.fileUrl,
          filePath: f.filePath || '',
          mimeType: f.mimeType || (f.mediaType === 'audio' ? 'audio/mpeg' : 'video/mp4'),
          mediaType: f.mediaType === 'audio' || String(f.mimeType || '').startsWith('audio/') ? 'audio' : 'video'
        }));
        openModal('modal-player');
        playQueueIndex(Math.max(0, Math.min(startIndex, pState.queue.length - 1)), startTimeSec);
      } else {
        renderQueue();
        openModal('modal-player');
      }
    },
    isActivelyPlayingVideo() {
      if (yuvState.active && yuvState.playing && !$('modal-player').classList.contains('hidden')) return true;
      return !pState.isAudioMode && !videoEl.paused && Boolean(videoEl.src) && !$('modal-player').classList.contains('hidden');
    },
    isBackgroundAudioActive() {
      return pState.backgroundAudioMode;
    },
    pauseAndClose() {
      if (yuvState.active) {
        stopRawYuvLoop();
      } else if (!pState.backgroundAudioMode) {
        videoEl.pause();
      }
      syncMiniMusicBar();
    },
    stopAndReleaseFileHandles() {
      stopRawYuvLoop();
      yuvState.active = false;
      yuvState.bytes = null;
      pState.backgroundAudioMode = false;
      videoEl.pause();
      videoEl.removeAttribute('src');
      videoEl.load();
      pState.queue = [];
      pState.currentIndex = -1;
      syncMiniMusicBar();
    },
    popOutToFloatingPip
  };
};
