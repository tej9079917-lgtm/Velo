#![deny(warnings)]
#![forbid(unsafe_code)]

use futures_util::StreamExt;
use reqwest::header::{HeaderMap, HeaderValue, CONTENT_DISPOSITION, CONTENT_LENGTH, CONTENT_TYPE, RANGE, REFERER, USER_AGENT};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::RwLock;
use std::time::Duration;
use thiserror::Error;
use tokio::fs::File;
use tokio::io::{AsyncWriteExt, BufWriter};
use url::Url;

const MAX_DOWNLOAD_BYTES: u64 = 500 * 1024 * 1024;
const MAX_PROBE_CACHE: usize = 128;
const DEFAULT_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

#[derive(Debug, Error)]
pub enum DownloadError {
    #[error("invalid URL: {0}")]
    InvalidUrl(String),
    #[error("restricted host is not downloadable")]
    RestrictedHost,
    #[error("HTTP request failed: {0}")]
    Http(#[from] reqwest::Error),
    #[error("HTTP status {0}")]
    HttpStatus(u16),
    #[error("file exceeds 500 MB safety limit")]
    SizeLimitExceeded,
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HlsVariant {
    pub quality_label: String,
    pub resolution: String,
    pub bandwidth_bps: u64,
    pub url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StreamProbeResult {
    pub file_name: String,
    pub format_label: String,
    pub mime_type: String,
    pub quality_label: String,
    pub byte_size: i64,
    pub is_audio: bool,
    pub hls_variants: Vec<HlsVariant>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadResult {
    pub file_path: String,
    pub file_name: String,
    pub format_label: String,
    pub mime_type: String,
    pub byte_size: u64,
}

pub struct MediaDownloadEngine {
    client: Client,
    probe_cache: RwLock<HashMap<String, StreamProbeResult>>,
}

impl Default for MediaDownloadEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl MediaDownloadEngine {
    #[must_use]
    pub fn new() -> Self {
        let client = Client::builder()
            .pool_max_idle_per_host(8)
            .pool_idle_timeout(Duration::from_secs(300))
            .connect_timeout(Duration::from_secs(20))
            .read_timeout(Duration::from_secs(90))
            .redirect(reqwest::redirect::Policy::limited(10))
            .build()
            .unwrap_or_else(|_| Client::new());
        Self {
            client,
            probe_cache: RwLock::new(HashMap::with_capacity(64)),
        }
    }

    pub async fn probe_stream(
        &self,
        raw_url: &str,
        referer: Option<&str>,
        user_agent: Option<&str>,
    ) -> Result<StreamProbeResult, DownloadError> {
        let parsed = parse_http_url(raw_url)?;
        if is_restricted_host(parsed.host_str().unwrap_or_default()) {
            return Err(DownloadError::RestrictedHost);
        }
        let clean_url = parsed.as_str().to_string();
        if let Ok(cache) = self.probe_cache.read() {
            if let Some(hit) = cache.get(&clean_url) {
                return Ok(hit.clone());
            }
        }

        let headers = build_headers(referer, user_agent);
        let lower_path = parsed.path().to_ascii_lowercase();
        if lower_path.ends_with(".m3u8") {
            let text = self
                .client
                .get(&clean_url)
                .headers(headers)
                .send()
                .await?
                .error_for_status()?
                .text()
                .await?;
            let variants = parse_hls_master_variants(&text, &parsed);
            let best_quality = variants
                .first()
                .map_or_else(|| "HLS Stream".to_string(), |v| v.quality_label.clone());
            let result = StreamProbeResult {
                file_name: format!("{}.mp4", derive_title_from_url(&parsed)),
                format_label: "HLS".to_string(),
                mime_type: "application/vnd.apple.mpegurl".to_string(),
                quality_label: best_quality,
                byte_size: -1,
                is_audio: false,
                hls_variants: variants,
            };
            self.cache_probe(&clean_url, &result);
            return Ok(result);
        }

        let mut content_type = String::new();
        let mut disposition = String::new();
        let mut content_length: i64 = -1;
        let mut final_url = parsed.clone();

        if let Ok(resp) = self
            .client
            .head(&clean_url)
            .headers(headers.clone())
            .send()
            .await
        {
            final_url = resp.url().clone();
            if resp.status().is_success() {
                content_type = header_str(resp.headers(), CONTENT_TYPE)
                    .split(';')
                    .next()
                    .unwrap_or_default()
                    .trim()
                    .to_string();
                disposition = header_str(resp.headers(), CONTENT_DISPOSITION);
                if let Ok(len) = header_str(resp.headers(), CONTENT_LENGTH).parse::<i64>() {
                    content_length = len;
                }
            }
        }

        if content_length <= 0 {
            let mut range_headers = headers;
            range_headers.insert(RANGE, HeaderValue::from_static("bytes=0-0"));
            if let Ok(resp) = self
                .client
                .get(&clean_url)
                .headers(range_headers)
                .send()
                .await
            {
                final_url = resp.url().clone();
                if resp.status().is_success() || resp.status().as_u16() == 206 {
                    let ct = header_str(resp.headers(), CONTENT_TYPE)
                        .split(';')
                        .next()
                        .unwrap_or_default()
                        .trim()
                        .to_string();
                    if !ct.is_empty() {
                        content_type = ct;
                    }
                    let disp = header_str(resp.headers(), CONTENT_DISPOSITION);
                    if !disp.is_empty() {
                        disposition = disp;
                    }
                    if let Some(cr) = resp.headers().get("content-range").and_then(|v| v.to_str().ok()) {
                        if let Some(total_str) = cr.rsplit('/').next() {
                            if let Ok(total) = total_str.parse::<i64>() {
                                content_length = total;
                            }
                        }
                    } else if resp.status().as_u16() == 200 {
                        if let Ok(len) = header_str(resp.headers(), CONTENT_LENGTH).parse::<i64>() {
                            content_length = len;
                        }
                    }
                }
            }
        }

        let (format_label, mime_type, ext) = infer_format_and_mime(final_url.as_str(), &content_type);
        let is_audio = mime_type.starts_with("audio/");
        let disp_name = extract_filename_from_disposition(&disposition);
        let file_name = disp_name
            .filter(|n| !n.is_empty())
            .unwrap_or_else(|| format!("{}.{ext}", derive_title_from_url(&final_url)));
        let quality_label = infer_quality_label(final_url.as_str(), &format_label, is_audio);

        let result = StreamProbeResult {
            file_name: sanitize_file_name(&file_name),
            format_label,
            mime_type,
            quality_label,
            byte_size: content_length,
            is_audio,
            hls_variants: Vec::new(),
        };
        self.cache_probe(&clean_url, &result);
        Ok(result)
    }

    pub async fn download_direct_to_dir(
        &self,
        raw_url: &str,
        output_dir: &Path,
        suggested_name: Option<&str>,
        referer: Option<&str>,
        user_agent: Option<&str>,
    ) -> Result<DownloadResult, DownloadError> {
        let parsed = parse_http_url(raw_url)?;
        if is_restricted_host(parsed.host_str().unwrap_or_default()) {
            return Err(DownloadError::RestrictedHost);
        }
        tokio::fs::create_dir_all(output_dir).await?;

        let headers = build_headers(referer, user_agent);
        let resp = self.client.get(parsed.as_str()).headers(headers).send().await?;
        let status = resp.status();
        if !status.is_success() {
            return Err(DownloadError::HttpStatus(status.as_u16()));
        }

        let ct = header_str(resp.headers(), CONTENT_TYPE)
            .split(';')
            .next()
            .unwrap_or_default()
            .trim()
            .to_string();
        let disp = header_str(resp.headers(), CONTENT_DISPOSITION);
        let final_url = resp.url().clone();
        let (format_label, mime_type, ext) = infer_format_and_mime(final_url.as_str(), &ct);

        let raw_name = suggested_name
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(str::to_string)
            .or_else(|| extract_filename_from_disposition(&disp))
            .unwrap_or_else(|| format!("{}.{ext}", derive_title_from_url(&final_url)));

        let safe_name = sanitize_file_name(&raw_name);
        let target_path = unique_output_path(output_dir, &safe_name);
        let file = File::create(&target_path).await?;
        let mut writer = BufWriter::with_capacity(64 * 1024, file);
        let mut stream = resp.bytes_stream();
        let mut total_written: u64 = 0;

        while let Some(chunk) = stream.next().await {
            let bytes = chunk?;
            total_written = total_written.saturating_add(bytes.len() as u64);
            if total_written > MAX_DOWNLOAD_BYTES {
                let _ = tokio::fs::remove_file(&target_path).await;
                return Err(DownloadError::SizeLimitExceeded);
            }
            writer.write_all(&bytes).await?;
        }
        writer.flush().await?;

        Ok(DownloadResult {
            file_path: target_path.to_string_lossy().to_string(),
            file_name: safe_name,
            format_label,
            mime_type,
            byte_size: total_written,
        })
    }

    fn cache_probe(&self, url: &str, result: &StreamProbeResult) {
        if let Ok(mut cache) = self.probe_cache.write() {
            if cache.len() >= MAX_PROBE_CACHE {
                cache.clear();
            }
            cache.insert(url.to_string(), result.clone());
        }
    }
}

pub fn parse_hls_master_variants(playlist: &str, base_url: &Url) -> Vec<HlsVariant> {
    let lines: Vec<&str> = playlist
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .collect();
    let mut variants = Vec::new();
    let mut i = 0;
    while i < lines.len() {
        let line = lines[i];
        if let Some(attrs) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            let bandwidth = extract_numeric_attr(attrs, "BANDWIDTH=").unwrap_or(0);
            let resolution = extract_token_attr(attrs, "RESOLUTION=").unwrap_or_default();
            let height = resolution
                .split('x')
                .nth(1)
                .and_then(|h| h.parse::<u32>().ok())
                .unwrap_or(0);
            let quality_label = if height >= 2160 {
                format!("4K ({resolution})")
            } else if height >= 1440 {
                "1440p".to_string()
            } else if height >= 1080 {
                "1080p".to_string()
            } else if height >= 720 {
                "720p".to_string()
            } else if height >= 480 {
                "480p".to_string()
            } else if height > 0 {
                format!("{height}p")
            } else if bandwidth >= 3_500_000 {
                "1080p".to_string()
            } else if bandwidth >= 1_500_000 {
                "720p".to_string()
            } else if bandwidth > 0 {
                format!("{} kbps", bandwidth / 1000)
            } else {
                "HLS Stream".to_string()
            };

            let mut next_idx = i + 1;
            while next_idx < lines.len() && lines[next_idx].starts_with('#') {
                next_idx += 1;
            }
            if next_idx < lines.len() {
                if let Ok(resolved) = base_url.join(lines[next_idx]) {
                    variants.push(HlsVariant {
                        quality_label,
                        resolution,
                        bandwidth_bps: bandwidth,
                        url: resolved.to_string(),
                    });
                }
            }
            i = next_idx + 1;
        } else {
            i += 1;
        }
    }
    variants.sort_by(|a, b| b.bandwidth_bps.cmp(&a.bandwidth_bps));
    variants
}

pub fn infer_format_and_mime(url: &str, content_type: &str) -> (String, String, String) {
    let ct = content_type.trim().to_ascii_lowercase();
    let path = url
        .split(['?', '#'])
        .next()
        .unwrap_or(url)
        .to_ascii_lowercase();

    if path.ends_with(".m3u8") || ct.contains("mpegurl") {
        return ("HLS".into(), "application/vnd.apple.mpegurl".into(), "mp4".into());
    }
    if path.ends_with(".mpd") || ct == "application/dash+xml" {
        return ("DASH".into(), "application/dash+xml".into(), "mpd".into());
    }

    let video_ext_table: [(&str, &str, &str, &str); 28] = [
        (".mp4", "MP4", "video/mp4", "mp4"),
        (".m4v", "M4V", "video/x-m4v", "m4v"),
        (".m4p", "M4P", "video/mp4", "m4p"),
        (".mov", "MOV", "video/quicktime", "mov"),
        (".qt", "QT", "video/quicktime", "qt"),
        (".mkv", "MKV", "video/x-matroska", "mkv"),
        (".webm", "WEBM", "video/webm", "webm"),
        (".avi", "AVI", "video/x-msvideo", "avi"),
        (".wmv", "WMV", "video/x-ms-wmv", "wmv"),
        (".asf", "ASF", "video/x-ms-asf", "asf"),
        (".mpg", "MPG", "video/mpeg", "mpg"),
        (".mpeg", "MPEG", "video/mpeg", "mpeg"),
        (".m2v", "M2V", "video/mpeg", "m2v"),
        (".mts", "MTS", "video/mp2t", "mts"),
        (".m2ts", "M2TS", "video/mp2t", "m2ts"),
        (".ts", "TS", "video/mp2t", "ts"),
        (".vob", "VOB", "video/mpeg", "vob"),
        (".mxf", "MXF", "application/mxf", "mxf"),
        (".flv", "FLV", "video/x-flv", "flv"),
        (".f4v", "F4V", "video/x-f4v", "f4v"),
        (".swf", "SWF", "application/x-shockwave-flash", "swf"),
        (".3gp", "3GP", "video/3gpp", "3gp"),
        (".3g2", "3G2", "video/3gpp2", "3g2"),
        (".ogv", "OGV", "video/ogg", "ogv"),
        (".rm", "RM", "application/vnd.rn-realmedia", "rm"),
        (".amv", "AMV", "video/x-amv", "amv"),
        (".yuv", "YUV", "video/x-raw-yuv", "yuv"),
        (".ogg", "OGG", "audio/ogg", "ogg"),
    ];
    for (suffix, label, mime, ext) in video_ext_table {
        if path.ends_with(suffix) {
            if suffix == ".ogg" && ct.starts_with("video/") {
                return ("OGV".into(), "video/ogg".into(), "ogv".into());
            }
            return (label.into(), mime.into(), ext.into());
        }
    }

    if path.ends_with(".mp3") || ct == "audio/mpeg" {
        return ("MP3".into(), "audio/mpeg".into(), "mp3".into());
    }
    if path.ends_with(".m4a") || ct == "audio/mp4" {
        return ("M4A".into(), "audio/mp4".into(), "m4a".into());
    }
    if path.ends_with(".flac") || ct == "audio/flac" {
        return ("FLAC".into(), "audio/flac".into(), "flac".into());
    }
    if path.ends_with(".wav") || ct == "audio/wav" {
        return ("WAV".into(), "audio/wav".into(), "wav".into());
    }
    if path.ends_with(".aac") || ct == "audio/aac" {
        return ("AAC".into(), "audio/aac".into(), "aac".into());
    }
    if path.ends_with(".opus") || ct == "audio/opus" {
        return ("OPUS".into(), "audio/opus".into(), "opus".into());
    }
    if ct == "audio/ogg" {
        return ("OGG".into(), "audio/ogg".into(), "ogg".into());
    }
    if path.ends_with(".pdf") || ct == "application/pdf" {
        return ("PDF".into(), "application/pdf".into(), "pdf".into());
    }
    match ct.as_str() {
        "video/mp4" => return ("MP4".into(), ct, "mp4".into()),
        "video/webm" => return ("WEBM".into(), ct, "webm".into()),
        "video/x-matroska" => return ("MKV".into(), ct, "mkv".into()),
        "video/quicktime" => return ("MOV".into(), ct, "mov".into()),
        "video/x-msvideo" => return ("AVI".into(), ct, "avi".into()),
        "video/x-ms-wmv" => return ("WMV".into(), ct, "wmv".into()),
        "video/x-ms-asf" => return ("ASF".into(), ct, "asf".into()),
        "video/mp2t" => return ("TS".into(), ct, "ts".into()),
        "video/mpeg" => return ("MPEG".into(), ct, "mpeg".into()),
        "application/mxf" => return ("MXF".into(), ct, "mxf".into()),
        "video/x-flv" => return ("FLV".into(), ct, "flv".into()),
        "video/3gpp" => return ("3GP".into(), ct, "3gp".into()),
        "video/3gpp2" => return ("3G2".into(), ct, "3g2".into()),
        "video/ogg" => return ("OGV".into(), ct, "ogv".into()),
        "application/vnd.rn-realmedia" => return ("RM".into(), ct, "rm".into()),
        _ => {}
    }
    if ct.starts_with("video/") {
        return ("VIDEO".into(), ct, "mp4".into());
    }
    if ct.starts_with("audio/") {
        return ("AUDIO".into(), ct, "mp3".into());
    }
    ("FILE".into(), "application/octet-stream".into(), "bin".into())
}

pub fn sanitize_file_name(raw: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| match c {
            '<' | '>' | ':' | '"' | '/' | '\\' | '|' | '?' | '*' => '_',
            c if c.is_control() => '_',
            other => other,
        })
        .collect();
    let trimmed = cleaned.trim().trim_matches('.');
    if trimmed.is_empty() {
        "velo_download.bin".to_string()
    } else {
        trimmed.chars().take(120).collect()
    }
}

fn parse_http_url(raw: &str) -> Result<Url, DownloadError> {
    let url = Url::parse(raw.trim()).map_err(|e| DownloadError::InvalidUrl(e.to_string()))?;
    match url.scheme() {
        "http" | "https" => Ok(url),
        other => Err(DownloadError::InvalidUrl(format!("unsupported scheme {other}"))),
    }
}

fn is_restricted_host(host: &str) -> bool {
    let low = host.to_ascii_lowercase();
    low == "youtube.com"
        || low.ends_with(".youtube.com")
        || low == "youtu.be"
        || low == "googlevideo.com"
        || low.ends_with(".googlevideo.com")
}

fn build_headers(referer: Option<&str>, user_agent: Option<&str>) -> HeaderMap {
    let mut headers = HeaderMap::new();
    let ua = user_agent
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(DEFAULT_UA);
    if let Ok(val) = HeaderValue::from_str(ua) {
        headers.insert(USER_AGENT, val);
    }
    if let Some(ref_url) = referer.map(str::trim).filter(|s| !s.is_empty()) {
        if let Ok(val) = HeaderValue::from_str(ref_url) {
            headers.insert(REFERER, val);
        }
    }
    headers
}

fn header_str(headers: &HeaderMap, name: reqwest::header::HeaderName) -> String {
    headers
        .get(name)
        .and_then(|v| v.to_str().ok())
        .unwrap_or_default()
        .to_string()
}

fn extract_filename_from_disposition(disposition: &str) -> Option<String> {
    let marker = "filename=";
    let lower = disposition.to_ascii_lowercase();
    let idx = lower.find(marker)?;
    let rest = &disposition[idx + marker.len()..];
    let raw = rest.split(';').next()?.trim().trim_matches('"');
    if raw.is_empty() {
        None
    } else {
        Some(raw.to_string())
    }
}

fn derive_title_from_url(url: &Url) -> String {
    let seg = url
        .path_segments()
        .and_then(|mut s| s.rfind(|part| !part.is_empty()))
        .unwrap_or("velo_media");
    let base = seg.rsplit_once('.').map_or(seg, |(stem, _)| stem);
    let clean = sanitize_file_name(base);
    if clean.is_empty() {
        "velo_media".to_string()
    } else {
        clean
    }
}

fn infer_quality_label(url: &str, format_label: &str, is_audio: bool) -> String {
    if is_audio {
        return format_label.to_string();
    }
    let low = url.to_ascii_lowercase();
    if low.contains("2160") || low.contains("4k") {
        "4K".into()
    } else if low.contains("1440") || low.contains("2k") {
        "1440p".into()
    } else if low.contains("1080") {
        "1080p".into()
    } else if low.contains("720") {
        "720p".into()
    } else if low.contains("480") {
        "480p".into()
    } else if low.contains("360") {
        "360p".into()
    } else {
        "HD".into()
    }
}

fn extract_numeric_attr(attrs: &str, prefix: &str) -> Option<u64> {
    let idx = attrs.find(prefix)?;
    let rest = &attrs[idx + prefix.len()..];
    let digits: String = rest.chars().take_while(char::is_ascii_digit).collect();
    digits.parse::<u64>().ok()
}

fn extract_token_attr(attrs: &str, prefix: &str) -> Option<String> {
    let idx = attrs.find(prefix)?;
    let rest = &attrs[idx + prefix.len()..];
    let token: String = rest.chars().take_while(|&c| c != ',' && !c.is_whitespace()).collect();
    if token.is_empty() { None } else { Some(token) }
}

fn unique_output_path(dir: &Path, file_name: &str) -> PathBuf {
    let candidate = dir.join(file_name);
    if !candidate.exists() {
        return candidate;
    }
    let (stem, ext) = match file_name.rsplit_once('.') {
        Some((s, e)) => (s, format!(".{e}")),
        None => (file_name, String::new()),
    };
    for counter in 1..1000 {
        let next = dir.join(format!("{stem} ({counter}){ext}"));
        if !next.exists() {
            return next;
        }
    }
    candidate
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_hls_master_variants_sorted_by_bandwidth() {
        let m3u8 = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=5200000,RESOLUTION=1920x1080\nhd.m3u8\n";
        let base = Url::parse("https://cdn.example.com/video/master.m3u8").expect("url");
        let variants = parse_hls_master_variants(m3u8, &base);
        assert_eq!(variants.len(), 2);
        assert_eq!(variants[0].quality_label, "1080p");
        assert_eq!(variants[0].url, "https://cdn.example.com/video/hd.m3u8");
    }

    #[test]
    fn sanitizes_windows_forbidden_filename_chars() {
        assert_eq!(sanitize_file_name("video: 1080p*<test>?.mp4"), "video_ 1080p__test__.mp4");
    }

    #[test]
    fn infers_all_extended_video_containers() {
        assert_eq!(infer_format_and_mime("https://ex.com/clip.m2ts", "").0, "M2TS");
        assert_eq!(infer_format_and_mime("https://ex.com/broadcast.mxf", "").1, "application/mxf");
        assert_eq!(infer_format_and_mime("https://ex.com/raw_720p.yuv", "").0, "YUV");
        assert_eq!(infer_format_and_mime("https://ex.com/movie.wmv", "").1, "video/x-ms-wmv");
        assert_eq!(infer_format_and_mime("https://ex.com/legacy.rm", "").0, "RM");
        assert_eq!(infer_format_and_mime("https://ex.com/clip.amv", "").0, "AMV");
    }
}
