#![deny(warnings)]
#![forbid(unsafe_code)]

//! High-performance native Rust core engine for Velo Browser on Windows.
//! Provides zero-allocation ad/tracker blocking, pure-Rust ISO QR generation,
//! 3-layer AES-256-GCM vault cryptography, parallel Tokio HLS/direct media downloads,
//! PDF page-range export parsing, and HTTPS network speed testing.

pub mod adblock;
pub mod crypto;
pub mod downloader;
pub mod pdf;
pub mod qr;
pub mod speedtest;

pub use adblock::{AdBlockerEngine, AdBlockStats, BlockDecision};
pub use crypto::{EncryptedBlob, VaultCryptoEngine, VaultKeyBundle};
pub use downloader::{DownloadResult, HlsVariant, MediaDownloadEngine, StreamProbeResult};
pub use pdf::parse_page_selection_range;
pub use qr::QrCodeGenerator;
pub use speedtest::{SpeedTestEngine, SpeedTestResult};
