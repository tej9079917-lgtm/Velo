# Build & Verify Velo Browser Native Rust Windows Backend
$ErrorActionPreference = "Stop"

Write-Host "==> 1/3 Running Rust Clippy with zero-warning policy..." -ForegroundColor Cyan
cargo clippy --workspace --all-targets -- -D warnings

Write-Host "==> 2/3 Running Rust unit tests (velo-core)..." -ForegroundColor Cyan
cargo test --workspace

Write-Host "==> 3/3 Building optimized LTO Windows release binary (Tauri v2)..." -ForegroundColor Cyan
cargo tauri build

Write-Host "Build completed with zero warnings!" -ForegroundColor Green
