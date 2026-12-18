# Velo Browser for Windows (Electron Chromium)

Velo Browser is a fast, private **Windows Desktop** web browser built on Electron Chromium (`x64`), packaged automatically into both an NSIS installer (`VeloBrowser-Setup.exe`) and a standalone portable executable (`VeloBrowser-Portable.exe`).

## Core Features

- **Multi-Tab & Split-Screen Chromium Browsing** with Ad & Tracker Shield, Private Tabs, Dark Webpages, Reader + TTS, QR Share, Quick Notes, and Site Data Cleaner.
- **Resilient HLS (`.m3u8`) & Media Stream Downloader**:
  - Automatic network stream interception with live page titles and master/child playlist deduplication.
  - Pre-download **HLS Quality Picker** showing all detected resolutions and bitrates alongside **Best Available (Auto)**.
  - 4-tier resilient fetcher with multi-profile header retries and live `<webview>` page-session `fetch()` fallback for protected CDNs, plus AES-128 decryption and direct saving into `Downloads\Velo`.
- **Downloads Manager** with live progress tracking, type filters, sorting, cancel/retry controls, and instant file/folder opening.
- **Pro Media Player & Floating PiP**, **Full-Size Image Viewer**, and **PDF Viewer & Converter** (`Page -> PDF`, `Images -> PDF`, `PDF -> PNG/JPG`).
- **3-Layer Encrypted Password Vault (`MLV2:`)** with PBKDF2-SHA256 (210k), Windows Hello unlock, inactivity auto-lock, and Password Security Audit.
- **In-Browser Country VPN & Random Location Rotator**, **Gemini AI Inline Page Translator**, and **Built-In Internet Speed Test**.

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
