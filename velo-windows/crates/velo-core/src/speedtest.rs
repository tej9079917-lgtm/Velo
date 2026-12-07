#![deny(warnings)]
#![forbid(unsafe_code)]

use futures_util::StreamExt;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::time::Duration;
use thiserror::Error;
use tokio::time::Instant;

#[derive(Debug, Error)]
pub enum SpeedTestError {
    #[error("network speed test failed: {0}")]
    Http(#[from] reqwest::Error),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SpeedTestResult {
    pub ping_ms: f64,
    pub jitter_ms: f64,
    pub download_mbps: f64,
    pub upload_mbps: f64,
}

pub struct SpeedTestEngine {
    client: Client,
}

impl Default for SpeedTestEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl SpeedTestEngine {
    #[must_use]
    pub fn new() -> Self {
        let client = Client::builder()
            .connect_timeout(Duration::from_secs(10))
            .read_timeout(Duration::from_secs(20))
            .build()
            .unwrap_or_else(|_| Client::new());
        Self { client }
    }

    pub async fn run_test(&self) -> Result<SpeedTestResult, SpeedTestError> {
        let mut rtts = Vec::with_capacity(5);
        for _ in 0..5 {
            let start = Instant::now();
            let _ = self
                .client
                .head("https://speed.cloudflare.com/__down?bytes=0")
                .send()
                .await?;
            rtts.push(start.elapsed().as_secs_f64() * 1000.0);
        }

        let ping_ms = rtts.iter().copied().sum::<f64>() / (rtts.len().max(1) as f64);
        let jitter_ms = if rtts.len() > 1 {
            let diffs: f64 = rtts.windows(2).map(|w| (w[1] - w[0]).abs()).sum();
            diffs / ((rtts.len() - 1) as f64)
        } else {
            0.0
        };

        let dl_start = Instant::now();
        let resp = self
            .client
            .get("https://speed.cloudflare.com/__down?bytes=5000000")
            .send()
            .await?;
        let mut dl_bytes: u64 = 0;
        let mut stream = resp.bytes_stream();
        while let Some(chunk) = stream.next().await {
            let bytes = chunk?;
            dl_bytes = dl_bytes.saturating_add(bytes.len() as u64);
        }
        let dl_secs = dl_start.elapsed().as_secs_f64().max(0.001);
        let download_mbps = (dl_bytes as f64 * 8.0) / (dl_secs * 1_000_000.0);

        let payload = vec![0x55_u8; 1_000_000];
        let ul_start = Instant::now();
        let _ = self
            .client
            .post("https://speed.cloudflare.com/__up")
            .body(payload.clone())
            .send()
            .await?;
        let ul_secs = ul_start.elapsed().as_secs_f64().max(0.001);
        let upload_mbps = (payload.len() as f64 * 8.0) / (ul_secs * 1_000_000.0);

        Ok(SpeedTestResult {
            ping_ms: (ping_ms * 10.0).round() / 10.0,
            jitter_ms: (jitter_ms * 10.0).round() / 10.0,
            download_mbps: (download_mbps * 100.0).round() / 100.0,
            upload_mbps: (upload_mbps * 100.0).round() / 100.0,
        })
    }
}
