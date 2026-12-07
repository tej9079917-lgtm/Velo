#![deny(warnings)]
#![forbid(unsafe_code)]

use serde::Serialize;
use std::path::PathBuf;
use std::sync::RwLock;
use tauri::State;
use velo_core::{
    parse_page_selection_range, AdBlockStats, AdBlockerEngine, BlockDecision, DownloadResult,
    EncryptedBlob, MediaDownloadEngine, QrCodeGenerator, SpeedTestEngine, SpeedTestResult,
    StreamProbeResult, VaultCryptoEngine, VaultKeyBundle,
};

pub struct VeloAppState {
    adblock: AdBlockerEngine,
    downloader: MediaDownloadEngine,
    speedtest: SpeedTestEngine,
    unlocked_dek: RwLock<Option<[u8; 32]>>,
}

impl Default for VeloAppState {
    fn default() -> Self {
        Self {
            adblock: AdBlockerEngine::new(),
            downloader: MediaDownloadEngine::new(),
            speedtest: SpeedTestEngine::new(),
            unlocked_dek: RwLock::new(None),
        }
    }
}

#[derive(Debug, Serialize)]
pub struct VaultInitResponse {
    pub bundle: VaultKeyBundle,
    pub unlocked: bool,
}

#[tauri::command]
fn adblock_evaluate(
    state: State<'_, VeloAppState>,
    request_url: String,
    page_host: String,
    enabled: bool,
) -> BlockDecision {
    state
        .adblock
        .evaluate_request(&request_url, &page_host, enabled)
}

#[tauri::command]
fn adblock_toggle_allowlist(state: State<'_, VeloAppState>, host: String) -> bool {
    state.adblock.toggle_site_allowlist(&host)
}

#[tauri::command]
fn adblock_set_custom_rules(state: State<'_, VeloAppState>, hosts: Vec<String>) {
    state.adblock.set_custom_blocked_hosts(&hosts);
}

#[tauri::command]
fn adblock_stats(state: State<'_, VeloAppState>) -> AdBlockStats {
    state.adblock.stats()
}

#[tauri::command]
fn qr_generate_svg(content: String, quiet_zone: Option<usize>) -> Result<String, String> {
    QrCodeGenerator::encode_svg(&content, quiet_zone.unwrap_or(4))
        .ok_or_else(|| "Unable to encode QR content.".to_string())
}

#[tauri::command]
fn vault_init(
    state: State<'_, VeloAppState>,
    passphrase: String,
) -> Result<VaultInitResponse, String> {
    let (bundle, dek) =
        VaultCryptoEngine::initialize_vault(&passphrase).map_err(|e| e.to_string())?;
    if let Ok(mut guard) = state.unlocked_dek.write() {
        *guard = Some(dek);
    }
    Ok(VaultInitResponse {
        bundle,
        unlocked: true,
    })
}

#[tauri::command]
fn vault_unlock(
    state: State<'_, VeloAppState>,
    passphrase: String,
    bundle: VaultKeyBundle,
) -> Result<bool, String> {
    let dek =
        VaultCryptoEngine::unlock_vault(&passphrase, &bundle).map_err(|e| e.to_string())?;
    if let Ok(mut guard) = state.unlocked_dek.write() {
        *guard = Some(dek);
    }
    Ok(true)
}

#[tauri::command]
fn vault_lock(state: State<'_, VeloAppState>) {
    if let Ok(mut guard) = state.unlocked_dek.write() {
        *guard = None;
    }
}

#[tauri::command]
fn vault_encrypt_secret(
    state: State<'_, VeloAppState>,
    plaintext: String,
) -> Result<EncryptedBlob, String> {
    let dek = state
        .unlocked_dek
        .read()
        .ok()
        .and_then(|g| *g)
        .ok_or_else(|| "Vault is locked.".to_string())?;
    VaultCryptoEngine::encrypt_bytes(&dek, plaintext.as_bytes()).map_err(|e| e.to_string())
}

#[tauri::command]
fn vault_decrypt_secret(
    state: State<'_, VeloAppState>,
    blob: EncryptedBlob,
) -> Result<String, String> {
    let dek = state
        .unlocked_dek
        .read()
        .ok()
        .and_then(|g| *g)
        .ok_or_else(|| "Vault is locked.".to_string())?;
    let bytes = VaultCryptoEngine::decrypt_bytes(&dek, &blob).map_err(|e| e.to_string())?;
    String::from_utf8(bytes).map_err(|e| e.to_string())
}

#[tauri::command]
async fn media_probe_stream(
    state: State<'_, VeloAppState>,
    url: String,
    referer: Option<String>,
    user_agent: Option<String>,
) -> Result<StreamProbeResult, String> {
    state
        .downloader
        .probe_stream(&url, referer.as_deref(), user_agent.as_deref())
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn media_download_file(
    state: State<'_, VeloAppState>,
    url: String,
    suggested_name: Option<String>,
    referer: Option<String>,
    user_agent: Option<String>,
) -> Result<DownloadResult, String> {
    let downloads_dir = resolve_velo_downloads_dir();
    state
        .downloader
        .download_direct_to_dir(
            &url,
            &downloads_dir,
            suggested_name.as_deref(),
            referer.as_deref(),
            user_agent.as_deref(),
        )
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
fn pdf_parse_page_range(
    mode: String,
    custom_range: String,
    current_page: usize,
    page_count: usize,
) -> Vec<usize> {
    parse_page_selection_range(&mode, &custom_range, current_page, page_count)
}

#[tauri::command]
async fn speedtest_run(state: State<'_, VeloAppState>) -> Result<SpeedTestResult, String> {
    state.speedtest.run_test().await.map_err(|e| e.to_string())
}

#[tauri::command]
fn system_get_downloads_dir() -> String {
    resolve_velo_downloads_dir().to_string_lossy().to_string()
}

fn resolve_velo_downloads_dir() -> PathBuf {
    dirs::download_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("Velo")
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .manage(VeloAppState::default())
        .invoke_handler(tauri::generate_handler![
            adblock_evaluate,
            adblock_toggle_allowlist,
            adblock_set_custom_rules,
            adblock_stats,
            qr_generate_svg,
            vault_init,
            vault_unlock,
            vault_lock,
            vault_encrypt_secret,
            vault_decrypt_secret,
            media_probe_stream,
            media_download_file,
            pdf_parse_page_range,
            speedtest_run,
            system_get_downloads_dir,
        ])
        .run(tauri::generate_context!())
        .expect("failed to launch Velo Browser Rust desktop host");
}
