'use strict';

(() => {
  const api = window.veloPip;
  const root = document.getElementById('pip-root');
  const video = document.getElementById('pip-video');
  const titleEl = document.getElementById('pip-title');
  const seekEl = document.getElementById('pip-seek');
  const timeEl = document.getElementById('pip-time');
  const playBtn = document.getElementById('btn-play');
  const rewBtn = document.getElementById('btn-rew');
  const fwdBtn = document.getElementById('btn-fwd');
  const muteBtn = document.getElementById('btn-mute');
  const volEl = document.getElementById('pip-vol');
  const returnBtn = document.getElementById('btn-return');
  const closeBtn = document.getElementById('btn-close');

  let currentPayload = null;
  let seeking = false;

  function fmt(sec) {
    const s = Math.max(0, Math.floor(Number(sec) || 0));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`;
  }

  function syncUi() {
    const isPaused = video.paused;
    root.classList.toggle('paused', isPaused);
    playBtn.textContent = isPaused ? 'Play' : 'Pause';
    muteBtn.textContent = video.muted || video.volume === 0 ? 'Muted' : 'Vol';
    const dur = Number.isFinite(video.duration) && video.duration > 0 ? video.duration : 0;
    const cur = video.currentTime || 0;
    timeEl.textContent = `${fmt(cur)} / ${fmt(dur)}`;
    if (!seeking && dur > 0) {
      seekEl.value = String((cur / dur) * 100);
    }
  }

  api.onLoad((payload) => {
    if (!payload || !payload.url) return;
    currentPayload = payload;
    titleEl.textContent = payload.title || 'Velo Floating Player';
    video.src = payload.url;
    video.playbackRate = Number(payload.playbackRate) || 1;
    video.volume = Math.max(0, Math.min(1, Number(payload.volume ?? 1)));
    volEl.value = String(video.volume);
    video.addEventListener('loadedmetadata', () => {
      if (payload.currentTime && Number(payload.currentTime) > 0) {
        try { video.currentTime = Number(payload.currentTime); } catch {}
      }
      video.play().catch(() => {});
      syncUi();
    }, { once: true });
    video.play().catch(() => {});
    syncUi();
  });

  video.addEventListener('play', syncUi);
  video.addEventListener('pause', syncUi);
  video.addEventListener('timeupdate', syncUi);
  video.addEventListener('click', () => {
    if (video.paused) video.play().catch(() => {});
    else video.pause();
  });

  playBtn.addEventListener('click', () => {
    if (video.paused) video.play().catch(() => {});
    else video.pause();
  });
  rewBtn.addEventListener('click', () => {
    video.currentTime = Math.max(0, (video.currentTime || 0) - 10);
  });
  fwdBtn.addEventListener('click', () => {
    const dur = Number.isFinite(video.duration) ? video.duration : Infinity;
    video.currentTime = Math.min(dur, (video.currentTime || 0) + 10);
  });
  muteBtn.addEventListener('click', () => {
    video.muted = !video.muted;
    syncUi();
  });
  volEl.addEventListener('input', () => {
    video.volume = Number(volEl.value);
    video.muted = video.volume <= 0;
    syncUi();
  });
  seekEl.addEventListener('input', () => {
    seeking = true;
    const dur = Number.isFinite(video.duration) && video.duration > 0 ? video.duration : 0;
    if (dur > 0) {
      video.currentTime = (Number(seekEl.value) / 100) * dur;
    }
    syncUi();
  });
  seekEl.addEventListener('change', () => { seeking = false; });

  returnBtn.addEventListener('click', () => {
    video.pause();
    api.returnToMain({
      url: currentPayload ? currentPayload.url : video.src,
      title: currentPayload ? currentPayload.title : 'Velo Video',
      mimeType: currentPayload ? currentPayload.mimeType : 'video/mp4',
      currentTime: video.currentTime || 0,
      playbackRate: video.playbackRate || 1,
      volume: video.volume
    });
  });

  closeBtn.addEventListener('click', () => {
    video.pause();
    api.closeWindow();
  });

  window.addEventListener('keydown', (e) => {
    if (e.code === 'Space') {
      e.preventDefault();
      if (video.paused) video.play().catch(() => {});
      else video.pause();
    } else if (e.key === 'ArrowLeft') {
      video.currentTime = Math.max(0, (video.currentTime || 0) - 10);
    } else if (e.key === 'ArrowRight') {
      video.currentTime = (video.currentTime || 0) + 10;
    } else if (e.key === 'Escape') {
      api.closeWindow();
    }
  });
})();
