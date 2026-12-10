'use strict';

(() => {
  const SUPPORTED_LANGUAGES = [
    { code: 'en', name: 'English' },
    { code: 'es', name: 'Spanish' },
    { code: 'fr', name: 'French' },
    { code: 'de', name: 'German' },
    { code: 'it', name: 'Italian' },
    { code: 'pt', name: 'Portuguese' },
    { code: 'ru', name: 'Russian' },
    { code: 'zh', name: 'Chinese (Simplified)' },
    { code: 'ja', name: 'Japanese' },
    { code: 'ko', name: 'Korean' },
    { code: 'ar', name: 'Arabic' },
    { code: 'hi', name: 'Hindi' },
    { code: 'bn', name: 'Bengali' },
    { code: 'tr', name: 'Turkish' },
    { code: 'nl', name: 'Dutch' },
    { code: 'vi', name: 'Vietnamese' }
  ];

  function getLanguageName(code) {
    const found = SUPPORTED_LANGUAGES.find((l) => l.code === code);
    return found ? found.name : 'English';
  }

  function buildExtractDomScript() {
    return `(() => {
      const SKIP_TAGS = new Set(['SCRIPT','STYLE','NOSCRIPT','TEXTAREA','INPUT','CODE','PRE','SVG','CANVAS','MATH','OPTION']);
      const store = new Map();
      const segments = [];
      let nextId = 1;
      const walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT, {
        acceptNode(node) {
          const parent = node.parentElement;
          if (!parent) return NodeFilter.FILTER_REJECT;
          if (SKIP_TAGS.has(parent.tagName)) return NodeFilter.FILTER_REJECT;
          if (parent.isContentEditable) return NodeFilter.FILTER_REJECT;
          const style = window.getComputedStyle(parent);
          if (style && (style.display === 'none' || style.visibility === 'hidden')) return NodeFilter.FILTER_REJECT;
          const text = (node.nodeValue || '').trim();
          if (text.length < 2 || text.length > 1200) return NodeFilter.FILTER_REJECT;
          if (/^[\\d\\s\\p{P}\\p{S}]+$/u.test(text)) return NodeFilter.FILTER_REJECT;
          return NodeFilter.FILTER_ACCEPT;
        }
      });
      let n;
      while ((n = walker.nextNode()) && segments.length < 220) {
        const raw = n.nodeValue || '';
        const leadMatch = raw.match(/^\\s*/);
        const trailMatch = raw.match(/\\s*$/);
        const lead = leadMatch ? leadMatch[0] : '';
        const trail = trailMatch ? trailMatch[0] : '';
        const trimmed = raw.trim();
        if (!trimmed) continue;
        const id = nextId++;
        store.set(id, { node: n, original: raw, lead, trail, translated: null });
        segments.push({ id, text: trimmed });
      }
      window.__veloInlineTranslator = { store, showingTranslated: false };
      return segments;
    })();`;
  }

  function buildApplyChunkScript(translations) {
    const serialized = JSON.stringify(translations);
    return `(() => {
      const state = window.__veloInlineTranslator;
      if (!state || !state.store) return 0;
      const items = ${serialized};
      let applied = 0;
      for (const item of items) {
        const entry = state.store.get(item.id);
        if (!entry || !entry.node || !entry.node.isConnected) continue;
        entry.translated = entry.lead + String(item.text || '') + entry.trail;
        entry.node.nodeValue = entry.translated;
        applied++;
      }
      state.showingTranslated = true;
      return applied;
    })();`;
  }

  function buildToggleDisplayScript(showTranslated) {
    return `(() => {
      const state = window.__veloInlineTranslator;
      if (!state || !state.store) return false;
      const useTranslated = ${Boolean(showTranslated)};
      for (const entry of state.store.values()) {
        if (!entry.node || !entry.node.isConnected) continue;
        if (useTranslated && entry.translated !== null) {
          entry.node.nodeValue = entry.translated;
        } else {
          entry.node.nodeValue = entry.original;
        }
      }
      state.showingTranslated = useTranslated;
      return true;
    })();`;
  }

  function createVeloTranslatorController(ctx) {
    const { velo, $, toast, openModal, NEWTAB_URL, getActiveTab, tabWebviews } = ctx;
    const tabStates = new Map();
    let config = { preferredLanguage: 'en', hasApiKey: false, keySource: 'none' };
    let activeRunToken = 0;

    function getOrCreateTabState(tabId) {
      if (!tabStates.has(tabId)) {
        tabStates.set(tabId, {
          barVisible: false,
          status: 'idle', // idle | extracting | translating | translated | error
          detectedLanguage: '',
          targetLanguage: config.preferredLanguage,
          showingTranslated: true,
          doneSegments: 0,
          totalSegments: 0,
          errorMessage: '',
          needsApiKey: false
        });
      }
      return tabStates.get(tabId);
    }

    function populateLanguageSelect(selectEl, selectedCode) {
      if (!selectEl) return;
      if (selectEl.options.length === 0) {
        for (const lang of SUPPORTED_LANGUAGES) {
          const opt = document.createElement('option');
          opt.value = lang.code;
          opt.textContent = lang.name;
          selectEl.appendChild(opt);
        }
      }
      selectEl.value = selectedCode || config.preferredLanguage || 'en';
    }

    function renderBar() {
      const bar = $('translate-bar');
      if (!bar) return;
      const tab = getActiveTab();
      if (!tab || tab.url === NEWTAB_URL) {
        bar.classList.add('hidden');
        return;
      }
      const st = tabStates.get(tab.id);
      if (!st || !st.barVisible) {
        bar.classList.add('hidden');
        return;
      }
      bar.classList.remove('hidden');

      populateLanguageSelect($('translate-target-lang'), st.targetLanguage);
      const sourceBadge = $('translate-source-badge');
      const statusText = $('translate-status-text');
      const progressTrack = $('translate-progress-track');
      const progressFill = $('translate-progress-fill');
      const toggleBtn = $('btn-translate-toggle-orig');
      const retryBtn = $('btn-translate-retry');
      const openSettingsBtn = $('btn-translate-open-settings');

      sourceBadge.textContent = st.detectedLanguage ? `${st.detectedLanguage} \u2192` : 'Auto \u2192';
      toggleBtn.classList.add('hidden');
      retryBtn.classList.add('hidden');
      openSettingsBtn.classList.add('hidden');

      if (st.status === 'extracting') {
        statusText.textContent = 'Scanning page text...';
        progressTrack.classList.remove('hidden');
        progressFill.style.width = '18%';
      } else if (st.status === 'translating') {
        const pct = st.totalSegments > 0
          ? Math.max(12, Math.min(98, Math.round((st.doneSegments / st.totalSegments) * 100)))
          : 30;
        statusText.textContent = `Translating with Gemini AI (${st.doneSegments}/${st.totalSegments})...`;
        progressTrack.classList.remove('hidden');
        progressFill.style.width = `${pct}%`;
      } else if (st.status === 'translated') {
        statusText.textContent = st.showingTranslated
          ? `Translated to ${getLanguageName(st.targetLanguage)}`
          : 'Showing Original Page';
        progressTrack.classList.add('hidden');
        toggleBtn.classList.remove('hidden');
        toggleBtn.textContent = st.showingTranslated ? 'Show Original' : 'Show Translated';
        toggleBtn.classList.toggle('active-toggle', st.showingTranslated);
      } else if (st.status === 'error') {
        statusText.textContent = st.errorMessage || 'Translation failed.';
        progressTrack.classList.add('hidden');
        retryBtn.classList.remove('hidden');
        if (st.needsApiKey) {
          openSettingsBtn.classList.remove('hidden');
        }
      } else {
        statusText.textContent = 'Ready to translate';
        progressTrack.classList.add('hidden');
      }
    }

    async function translateActiveTab(explicitLangCode) {
      const tab = getActiveTab();
      if (!tab || tab.url === NEWTAB_URL || !/^https?:\/\//i.test(tab.url)) {
        toast('Open a webpage first to translate it with Gemini AI.');
        return;
      }
      const wv = tabWebviews.get(tab.id);
      if (!wv) {
        toast('Webpage is not ready yet.');
        return;
      }

      const targetCode = explicitLangCode || config.preferredLanguage || 'en';
      const targetName = getLanguageName(targetCode);
      const st = getOrCreateTabState(tab.id);
      st.barVisible = true;
      st.targetLanguage = targetCode;
      st.status = 'extracting';
      st.errorMessage = '';
      st.needsApiKey = false;
      st.doneSegments = 0;
      st.totalSegments = 0;
      st.showingTranslated = true;
      renderBar();

      const runToken = ++activeRunToken;

      try {
        // Restore original text before re-extracting if previously translated
        await wv.executeJavaScript(buildToggleDisplayScript(false)).catch(() => {});
        const segments = await wv.executeJavaScript(buildExtractDomScript());
        if (runToken !== activeRunToken || !tabStates.has(tab.id)) return;

        if (!Array.isArray(segments) || segments.length === 0) {
          st.status = 'error';
          st.errorMessage = 'No translatable text found on this page.';
          renderBar();
          return;
        }

        st.status = 'translating';
        st.totalSegments = segments.length;
        renderBar();

        const chunkSize = 35;
        for (let i = 0; i < segments.length; i += chunkSize) {
          if (runToken !== activeRunToken || !tabStates.has(tab.id)) return;
          const chunk = segments.slice(i, i + chunkSize);
          const res = await velo.translateBatch({
            targetLanguageCode: targetCode,
            targetLanguageName: targetName,
            segments: chunk
          });
          if (runToken !== activeRunToken || !tabStates.has(tab.id)) return;

          if (!res || !res.ok) {
            st.status = 'error';
            st.errorMessage = (res && res.error) || 'Translation failed.';
            st.needsApiKey = Boolean(res && res.needsApiKey);
            renderBar();
            return;
          }

          if (res.detectedLanguage && !st.detectedLanguage) {
            st.detectedLanguage = res.detectedLanguage;
          }
          if (Array.isArray(res.translations) && res.translations.length > 0) {
            await wv.executeJavaScript(buildApplyChunkScript(res.translations));
          }
          st.doneSegments = Math.min(segments.length, i + chunk.length);
          renderBar();
        }

        st.status = 'translated';
        st.showingTranslated = true;
        renderBar();
      } catch (err) {
        if (runToken !== activeRunToken) return;
        st.status = 'error';
        st.errorMessage = err.message || 'Unable to translate page.';
        renderBar();
      }
    }

    async function toggleOriginalDisplay() {
      const tab = getActiveTab();
      if (!tab) return;
      const st = tabStates.get(tab.id);
      const wv = tabWebviews.get(tab.id);
      if (!st || !wv || st.status !== 'translated') return;

      const nextShowTranslated = !st.showingTranslated;
      await wv.executeJavaScript(buildToggleDisplayScript(nextShowTranslated)).catch(() => {});
      st.showingTranslated = nextShowTranslated;
      renderBar();
    }

    async function closeTranslationBar() {
      const tab = getActiveTab();
      if (!tab) return;
      activeRunToken++;
      const st = tabStates.get(tab.id);
      const wv = tabWebviews.get(tab.id);
      if (wv && st && st.status === 'translated') {
        await wv.executeJavaScript(buildToggleDisplayScript(false)).catch(() => {});
      }
      tabStates.delete(tab.id);
      renderBar();
    }

    async function syncSettingsUi() {
      config = await velo.translateGetConfig().catch(() => config);
      populateLanguageSelect($('setting-translate-lang'), config.preferredLanguage);
      const statusEl = $('setting-gemini-key-status');
      const keyInput = $('setting-gemini-key');
      if (keyInput) keyInput.value = '';
      if (statusEl) {
        if (config.keySource === 'settings') {
          statusEl.textContent = 'Gemini API key saved locally in Velo Settings.';
        } else if (config.keySource === 'env') {
          statusEl.textContent = 'Using GEMINI_API_KEY from environment.';
        } else {
          statusEl.textContent = 'No API key set. Enter a Gemini API key to enable webpage translation.';
        }
      }
    }

    async function initAndWire() {
      config = await velo.translateGetConfig().catch(() => config);
      populateLanguageSelect($('translate-target-lang'), config.preferredLanguage);
      populateLanguageSelect($('setting-translate-lang'), config.preferredLanguage);

      const navBtn = $('btn-translate-page');
      if (navBtn) {
        navBtn.addEventListener('click', () => translateActiveTab());
      }
      const toolBtn = $('btn-tool-translate');
      if (toolBtn) {
        toolBtn.addEventListener('click', () => {
          const popover = $('browser-tools-popover');
          if (popover) popover.classList.add('hidden');
          translateActiveTab();
        });
      }
      const targetSelect = $('translate-target-lang');
      if (targetSelect) {
        targetSelect.addEventListener('change', async (e) => {
          const code = e.target.value;
          config = await velo.translateSetConfig({ preferredLanguage: code }).catch(() => ({ ...config, preferredLanguage: code }));
          await translateActiveTab(code);
        });
      }
      const toggleBtn = $('btn-translate-toggle-orig');
      if (toggleBtn) {
        toggleBtn.addEventListener('click', () => toggleOriginalDisplay());
      }
      const retryBtn = $('btn-translate-retry');
      if (retryBtn) {
        retryBtn.addEventListener('click', () => {
          const tab = getActiveTab();
          const st = tab && tabStates.get(tab.id);
          translateActiveTab(st ? st.targetLanguage : config.preferredLanguage);
        });
      }
      const openSettingsBtn = $('btn-translate-open-settings');
      if (openSettingsBtn) {
        openSettingsBtn.addEventListener('click', async () => {
          await syncSettingsUi();
          openModal('modal-settings');
          const keyInput = $('setting-gemini-key');
          if (keyInput) keyInput.focus();
        });
      }
      const closeBtn = $('btn-translate-close');
      if (closeBtn) {
        closeBtn.addEventListener('click', () => closeTranslationBar());
      }

      // Settings controls
      const settingLang = $('setting-translate-lang');
      if (settingLang) {
        settingLang.addEventListener('change', async (e) => {
          const code = e.target.value;
          config = await velo.translateSetConfig({ preferredLanguage: code }).catch(() => config);
          toast(`Default translation language set to ${getLanguageName(code)}`);
        });
      }
      const saveKeyBtn = $('btn-save-gemini-key');
      if (saveKeyBtn) {
        saveKeyBtn.addEventListener('click', async () => {
          const val = ($('setting-gemini-key').value || '').trim();
          if (!val) {
            toast('Enter your Gemini API key first.');
            return;
          }
          config = await velo.translateSetConfig({ geminiApiKey: val });
          await syncSettingsUi();
          toast('Gemini API key saved locally');
        });
      }
      const clearKeyBtn = $('btn-clear-gemini-key');
      if (clearKeyBtn) {
        clearKeyBtn.addEventListener('click', async () => {
          config = await velo.translateSetConfig({ clearApiKey: true });
          await syncSettingsUi();
          toast('Saved Gemini API key cleared');
        });
      }
    }

    return {
      initAndWire,
      syncSettingsUi,
      translateActiveTab,
      onActiveTabChanged: () => renderBar(),
      onTabNavigated: (tabId) => {
        if (tabStates.has(tabId)) {
          tabStates.delete(tabId);
          renderBar();
        }
      },
      onTabClosed: (tabId) => {
        tabStates.delete(tabId);
        renderBar();
      }
    };
  }

  // --- Password & Memorable Passphrase Generator Studio ---
  function createVeloPasswordGeneratorController(ctx) {
    const { velo, $, toast } = ctx;
    const genState = {
      mode: 'random',
      length: 20,
      includeUpper: true,
      includeLower: true,
      includeDigits: true,
      includeSymbols: true,
      excludeAmbiguous: false,
      wordCount: 5,
      separator: '-',
      capitalize: true,
      includeNumber: true,
      lastResult: null
    };

    function renderResult(res) {
      genState.lastResult = res;
      const preview = $('pw-gen-output');
      const entropyLabel = $('pw-gen-entropy-label');
      const strengthFill = $('pw-gen-strength-fill');
      if (preview) preview.textContent = res.value || '';
      if (entropyLabel) {
        entropyLabel.textContent = `${res.strengthLabel} \u2022 ${res.entropyBits} bits entropy`;
        entropyLabel.setAttribute('data-level', res.strengthLevel || 'strong');
      }
      if (strengthFill) {
        strengthFill.style.width = `${Math.round((res.strengthFraction || 0.7) * 100)}%`;
        strengthFill.setAttribute('data-level', res.strengthLevel || 'strong');
      }
    }

    async function regenerate() {
      const payload = genState.mode === 'passphrase'
        ? {
            mode: 'passphrase',
            wordCount: genState.wordCount,
            separator: genState.separator,
            capitalize: genState.capitalize,
            includeNumber: genState.includeNumber
          }
        : {
            mode: 'random',
            length: genState.length,
            includeUpper: genState.includeUpper,
            includeLower: genState.includeLower,
            includeDigits: genState.includeDigits,
            includeSymbols: genState.includeSymbols,
            excludeAmbiguous: genState.excludeAmbiguous
          };
      const res = await velo.pwGenerate(payload);
      renderResult(res);
      return res;
    }

    function syncModePanels() {
      const isPassphrase = genState.mode === 'passphrase';
      const randomTab = $('btn-pw-mode-random');
      const phraseTab = $('btn-pw-mode-passphrase');
      const randomOpts = $('pw-gen-random-opts');
      const phraseOpts = $('pw-gen-passphrase-opts');
      if (randomTab) randomTab.classList.toggle('active', !isPassphrase);
      if (phraseTab) phraseTab.classList.toggle('active', isPassphrase);
      if (randomOpts) randomOpts.classList.toggle('hidden', isPassphrase);
      if (phraseOpts) phraseOpts.classList.toggle('hidden', !isPassphrase);
    }

    function wireEvents() {
      const toggleBtn = $('btn-pw-gen-toggle');
      const studioBody = $('pw-gen-body');
      if (toggleBtn && studioBody) {
        toggleBtn.addEventListener('click', () => {
          const collapsed = studioBody.classList.toggle('hidden');
          toggleBtn.textContent = collapsed ? 'Show Generator' : 'Hide Generator';
          if (!collapsed && !genState.lastResult) {
            regenerate().catch(() => {});
          }
        });
      }

      const modeRandomBtn = $('btn-pw-mode-random');
      const modePhraseBtn = $('btn-pw-mode-passphrase');
      if (modeRandomBtn) {
        modeRandomBtn.addEventListener('click', () => {
          genState.mode = 'random';
          syncModePanels();
          regenerate().catch(() => {});
        });
      }
      if (modePhraseBtn) {
        modePhraseBtn.addEventListener('click', () => {
          genState.mode = 'passphrase';
          syncModePanels();
          regenerate().catch(() => {});
        });
      }

      // Random mode controls
      const lenSlider = $('pw-gen-length');
      const lenVal = $('pw-gen-length-val');
      if (lenSlider) {
        lenSlider.addEventListener('input', (e) => {
          genState.length = Number(e.target.value) || 20;
          if (lenVal) lenVal.textContent = String(genState.length);
          regenerate().catch(() => {});
        });
      }
      const bindToggle = (id, key) => {
        const cb = $(id);
        if (!cb) return;
        cb.addEventListener('change', (e) => {
          genState[key] = Boolean(e.target.checked);
          regenerate().catch(() => {});
        });
      };
      bindToggle('pw-opt-upper', 'includeUpper');
      bindToggle('pw-opt-lower', 'includeLower');
      bindToggle('pw-opt-digits', 'includeDigits');
      bindToggle('pw-opt-symbols', 'includeSymbols');
      bindToggle('pw-opt-no-ambig', 'excludeAmbiguous');

      // Passphrase mode controls
      const wordsSlider = $('pw-gen-words');
      const wordsVal = $('pw-gen-words-val');
      if (wordsSlider) {
        wordsSlider.addEventListener('input', (e) => {
          genState.wordCount = Number(e.target.value) || 5;
          if (wordsVal) wordsVal.textContent = String(genState.wordCount);
          regenerate().catch(() => {});
        });
      }
      const sepSelect = $('pw-opt-separator');
      if (sepSelect) {
        sepSelect.addEventListener('change', (e) => {
          genState.separator = e.target.value;
          regenerate().catch(() => {});
        });
      }
      bindToggle('pw-opt-capitalize', 'capitalize');
      bindToggle('pw-opt-add-num', 'includeNumber');

      // Actions
      const regenBtn = $('btn-pw-gen-regen');
      if (regenBtn) {
        regenBtn.addEventListener('click', () => regenerate().catch(() => {}));
      }
      const copyBtn = $('btn-pw-gen-copy');
      if (copyBtn) {
        copyBtn.addEventListener('click', async () => {
          if (!genState.lastResult || !genState.lastResult.value) return;
          await velo.pwCopySecret(genState.lastResult.value);
          toast('Generated password copied! Clipboard auto-clears in 30s.');
        });
      }
      const useBtn = $('btn-pw-gen-use');
      if (useBtn) {
        useBtn.addEventListener('click', () => {
          if (!genState.lastResult || !genState.lastResult.value) return;
          const secretInput = $('pw-secret');
          if (secretInput) {
            secretInput.value = genState.lastResult.value;
            secretInput.type = 'text';
            setTimeout(() => {
              if (secretInput) secretInput.type = 'password';
            }, 6000);
          }
          const siteInput = $('pw-site-name');
          if (siteInput && !siteInput.value) siteInput.focus();
          toast('Password filled into Save Login form');
        });
      }

      // Master passphrase quick generator during vault setup
      const genMasterBtn = $('btn-pw-gen-master');
      if (genMasterBtn) {
        genMasterBtn.addEventListener('click', async () => {
          try {
            const res = await velo.pwGenerate({
              mode: 'passphrase',
              wordCount: 5,
              separator: '-',
              capitalize: true,
              includeNumber: true
            });
            const mIn = $('pw-master-input');
            const mConfirm = $('pw-master-confirm');
            if (mIn && mConfirm) {
              mIn.value = res.value;
              mConfirm.value = res.value;
              mIn.type = 'text';
              mConfirm.type = 'text';
              setTimeout(() => {
                mIn.type = 'password';
                mConfirm.type = 'password';
              }, 12000);
            }
            toast(`Generated strong master passphrase (${res.entropyBits} bits) — write it down safely!`);
          } catch (err) {
            toast(err.message);
          }
        });
      }
    }

    return {
      wireEvents,
      onVaultOpened: (unlocked) => {
        if (unlocked) {
          syncModePanels();
          regenerate().catch(() => {});
        }
      }
    };
  }

  window.createVeloTranslatorController = createVeloTranslatorController;
  window.createVeloPasswordGeneratorController = createVeloPasswordGeneratorController;
})();
