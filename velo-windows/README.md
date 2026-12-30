# Velo Browser for Windows (Electron Chromium)

Velo Browser is a fast, private **Windows Desktop** web browser built on Electron Chromium (`x64`), packaged automatically into both an NSIS installer (`VeloBrowser-Setup.exe`) and a standalone portable executable (`VeloBrowser-Portable.exe`).

## Core Features

- **Streamlined Multi-Tab & Split-Screen Chromium Browsing** with **Session Restore on Startup**, Private Tabs, Dark Webpages, Reader + TTS, QR Share, Quick Notes, Site Data Cleaner, and an optional dockable Apps Bar.
- **EasyList Privacy Shield**:
  - Network-level EasyList/EasyPrivacy ad & tracker blocking with live filter-list refresh, custom filter rules, and per-site pause/resume.
  - Cosmetic ad-container hiding CSS, tracking query-parameter stripping (`utm_*`, `fbclid`, `gclid`), optional HTTPS-Only upgrade, and Global Privacy Control (`Sec-GPC: 1`).
- **3-Layer Encrypted Password Vault (`MLV2:`) + Website Autofill**:
  - PBKDF2-SHA256 (210k), Windows Hello quick unlock, inactivity auto-lock, and Password Security Audit (weak/reused/HIBP).
  - Automatic login-form detection with 1-click **Auto-Fill** (including Unlock & Auto-Fill from locked vault via hashed domain matching) and **Save / Update Password** prompts on non-private tabs.
- **Resilient HLS (`.m3u8`) & Media Stream Downloader**:
  - Automatic network stream interception with live page titles, master/child playlist deduplication, and a pre-download **HLS Quality Picker**.
  - 4-tier resilient fetcher with multi-profile header retries and live `<webview>` page-session `fetch()` fallback for protected CDNs, plus AES-128 decryption into `Downloads\Velo`.
- **GitHub Releases Update Checker**: Checks your configured GitHub repository for newer Windows `.exe` releases with 1-click installer download.
- **Pro Media Player & Floating PiP**, **PDF Viewer & Converter**, **Country VPN Rotator**, **Gemini AI Inline Translator**, and **Built-In Internet Speed Test**.

## Local Development (Windows)

```powershell
cd velo-windows
npm install
npm run verify
npm start
```

## Build Windows `.exe` Installers Locally

```powershell
cd velo-windows
npm run build:win
```

Outputs are generated in `velo-windows/dist/`:
- `VeloBrowser-Setup.exe` (NSIS Installer with shortcuts & media/PDF file associations)
- `VeloBrowser-Portable.exe` (Single-file portable executable)

## Automated GitHub Actions Releases

Every push to `main` / `master` (or manual `workflow_dispatch`) runs `.github/workflows/release-windows.yml` on `windows-latest`, verifies all Electron modules, compiles both `.exe` targets, uploads artifacts, and publishes a GitHub Release.
