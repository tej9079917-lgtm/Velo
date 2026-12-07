#![deny(warnings)]
#![forbid(unsafe_code)]

use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::RwLock;

const MAX_CACHE_ENTRIES: usize = 2048;

const TRACKER_SUFFIXES: &[&str] = &[
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "google-analytics.com",
    "googletagmanager.com",
    "googletagservices.com",
    "adservice.google.com",
    "pagead2.googlesyndication.com",
    "adnxs.com",
    "adsrvr.org",
    "advertising.com",
    "amazon-adsystem.com",
    "taboola.com",
    "outbrain.com",
    "criteo.com",
    "criteo.net",
    "pubmatic.com",
    "rubiconproject.com",
    "openx.net",
    "casalemedia.com",
    "indexww.com",
    "scorecardresearch.com",
    "quantserve.com",
    "moatads.com",
    "doubleverify.com",
    "adsafeprotected.com",
    "smartadserver.com",
    "yieldmo.com",
    "sharethrough.com",
    "spotxchange.com",
    "teads.tv",
    "mgid.com",
    "revcontent.com",
    "zergnet.com",
    "bidswitch.net",
    "bluekai.com",
    "krxd.net",
    "exelator.com",
    "demdex.net",
    "omtrdc.net",
    "2o7.net",
    "hotjar.com",
    "fullstory.com",
    "mixpanel.com",
    "segment.io",
    "segment.com",
    "amplitude.com",
    "branch.io",
    "appsflyer.com",
    "adjust.com",
    "chartbeat.com",
    "chartbeat.net",
    "newrelic.com",
    "nr-data.net",
    "bugsnag.com",
    "clarity.ms",
    "bat.bing.com",
    "ads.twitter.com",
    "ads-twitter.com",
    "analytics.twitter.com",
    "ads.linkedin.com",
    "px.ads.linkedin.com",
    "snap.licdn.com",
    "connect.facebook.net",
    "an.facebook.com",
    "pixel.facebook.com",
    "ads.tiktok.com",
    "analytics.tiktok.com",
    "ads.reddit.com",
    "events.redditmedia.com",
    "ads.yahoo.com",
    "analytics.yahoo.com",
    "gemini.yahoo.com",
    "popads.net",
    "popcash.net",
    "propellerads.com",
    "adsterra.com",
    "adcolony.com",
    "unityads.unity3d.com",
    "applovin.com",
    "vungle.com",
    "inmobi.com",
    "mopub.com",
    "flurry.com",
    "tapjoy.com",
    "medialytics.com",
    "mediavine.com",
    "adthrive.com",
    "ezoic.net",
    "buysellads.com",
    "carbonads.net",
    "srv.carbonads.net",
    "adroll.com",
    "perfectaudience.com",
    "mathtag.com",
    "rlcdn.com",
    "crwdcntrl.net",
    "eyeota.net",
    "tapad.com",
    "liveramp.com",
    "id5-sync.com",
];

const BLOCKED_HOST_PREFIXES: &[&str] = &[
    "ads.",
    "ad.",
    "adserver.",
    "adservice.",
    "analytics.",
    "tracker.",
    "tracking.",
    "telemetry.",
    "metrics.",
    "pixel.",
    "beacon.",
    "banners.",
];

const BLOCKED_PATH_PATTERNS: &[&str] = &[
    "/pagead/",
    "/ads/js/",
    "/adservice/",
    "/gpt/pubads",
    "/adsbygoogle",
    "/tr/?id=",
    "/collect?v=",
    "/beacon.js",
    "/prebid",
];

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BlockDecision {
    pub blocked: bool,
    pub reason: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AdBlockStats {
    pub total_evaluated: u64,
    pub total_blocked: u64,
    pub cache_hits: u64,
    pub custom_rule_count: usize,
    pub allowlist_count: usize,
}

pub struct AdBlockerEngine {
    builtin_domains: HashSet<&'static str>,
    allowlisted_hosts: RwLock<HashSet<String>>,
    custom_blocked_hosts: RwLock<HashSet<String>>,
    decision_cache: RwLock<HashMap<String, BlockDecision>>,
    total_evaluated: AtomicU64,
    total_blocked: AtomicU64,
    cache_hits: AtomicU64,
}

impl Default for AdBlockerEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl AdBlockerEngine {
    #[must_use]
    pub fn new() -> Self {
        let mut builtin_domains = HashSet::with_capacity(TRACKER_SUFFIXES.len());
        for &domain in TRACKER_SUFFIXES {
            builtin_domains.insert(domain);
        }
        Self {
            builtin_domains,
            allowlisted_hosts: RwLock::new(HashSet::new()),
            custom_blocked_hosts: RwLock::new(HashSet::new()),
            decision_cache: RwLock::new(HashMap::with_capacity(256)),
            total_evaluated: AtomicU64::new(0),
            total_blocked: AtomicU64::new(0),
            cache_hits: AtomicU64::new(0),
        }
    }

    pub fn set_custom_blocked_hosts(&self, hosts: &[String]) {
        if let Ok(mut guard) = self.custom_blocked_hosts.write() {
            guard.clear();
            for raw in hosts {
                let norm = normalize_host(raw);
                if !norm.is_empty() {
                    guard.insert(norm);
                }
            }
        }
        self.clear_cache();
    }

    pub fn toggle_site_allowlist(&self, host: &str) -> bool {
        let norm = normalize_host(host);
        if norm.is_empty() {
            return false;
        }
        let added = if let Ok(mut guard) = self.allowlisted_hosts.write() {
            if guard.contains(&norm) {
                guard.remove(&norm);
                false
            } else {
                guard.insert(norm);
                true
            }
        } else {
            false
        };
        self.clear_cache();
        added
    }

    pub fn evaluate_request(
        &self,
        request_url: &str,
        page_host: &str,
        adblock_enabled: bool,
    ) -> BlockDecision {
        self.total_evaluated.fetch_add(1, Ordering::Relaxed);
        if !adblock_enabled {
            return BlockDecision {
                blocked: false,
                reason: "Shield off".to_string(),
            };
        }

        let norm_page = normalize_host(page_host);
        if !norm_page.is_empty() {
            if let Ok(guard) = self.allowlisted_hosts.read() {
                if guard.contains(&norm_page) {
                    return BlockDecision {
                        blocked: false,
                        reason: "Site allowlisted".to_string(),
                    };
                }
            }
        }

        let req_host = extract_host_fast(request_url);
        if req_host.is_empty() {
            return BlockDecision {
                blocked: false,
                reason: "No host".to_string(),
            };
        }

        let is_first_party = req_host == norm_page;
        let cache_key = if is_first_party {
            format!("1|{req_host}")
        } else {
            format!("3|{req_host}")
        };

        let host_decision = if let Ok(cache) = self.decision_cache.read() {
            cache.get(&cache_key).cloned()
        } else {
            None
        };

        let decision = if let Some(cached) = host_decision {
            self.cache_hits.fetch_add(1, Ordering::Relaxed);
            cached
        } else {
            let computed = self.evaluate_host_rules(&req_host, is_first_party);
            if let Ok(mut cache) = self.decision_cache.write() {
                if cache.len() >= MAX_CACHE_ENTRIES {
                    cache.clear();
                }
                cache.insert(cache_key, computed.clone());
            }
            computed
        };

        if decision.blocked {
            self.total_blocked.fetch_add(1, Ordering::Relaxed);
            return decision;
        }

        if let Some(path_part) = extract_path_slice(request_url) {
            let lower_path = path_part.to_ascii_lowercase();
            if BLOCKED_PATH_PATTERNS
                .iter()
                .any(|pat| lower_path.contains(pat))
            {
                self.total_blocked.fetch_add(1, Ordering::Relaxed);
                return BlockDecision {
                    blocked: true,
                    reason: if is_first_party {
                        "Ad script path".to_string()
                    } else {
                        "Tracking pixel".to_string()
                    },
                };
            }
        }

        decision
    }

    #[must_use]
    pub fn stats(&self) -> AdBlockStats {
        let custom_rule_count = self
            .custom_blocked_hosts
            .read()
            .map(|g| g.len())
            .unwrap_or(0);
        let allowlist_count = self
            .allowlisted_hosts
            .read()
            .map(|g| g.len())
            .unwrap_or(0);
        AdBlockStats {
            total_evaluated: self.total_evaluated.load(Ordering::Relaxed),
            total_blocked: self.total_blocked.load(Ordering::Relaxed),
            cache_hits: self.cache_hits.load(Ordering::Relaxed),
            custom_rule_count,
            allowlist_count,
        }
    }

    fn evaluate_host_rules(&self, req_host: &str, is_first_party: bool) -> BlockDecision {
        if let Ok(custom) = self.custom_blocked_hosts.read() {
            if !custom.is_empty() && matches_owned_suffix(req_host, &custom) {
                return BlockDecision {
                    blocked: true,
                    reason: "Custom rule".to_string(),
                };
            }
        }

        if !is_first_party && matches_static_suffix(req_host, &self.builtin_domains) {
            return BlockDecision {
                blocked: true,
                reason: "Tracker domain".to_string(),
            };
        }

        if !is_first_party
            && BLOCKED_HOST_PREFIXES
                .iter()
                .any(|prefix| req_host.starts_with(prefix))
        {
            return BlockDecision {
                blocked: true,
                reason: "Telemetry host".to_string(),
            };
        }

        BlockDecision {
            blocked: false,
            reason: if is_first_party {
                "First-party".to_string()
            } else {
                "Allowed".to_string()
            },
        }
    }

    fn clear_cache(&self) {
        if let Ok(mut cache) = self.decision_cache.write() {
            cache.clear();
        }
    }
}

fn matches_static_suffix(host: &str, set: &HashSet<&'static str>) -> bool {
    if set.contains(host) {
        return true;
    }
    let mut remainder = host;
    while let Some(dot) = remainder.find('.') {
        remainder = &remainder[dot + 1..];
        if set.contains(remainder) {
            return true;
        }
    }
    false
}

fn matches_owned_suffix(host: &str, set: &HashSet<String>) -> bool {
    if set.contains(host) {
        return true;
    }
    let mut remainder = host;
    while let Some(dot) = remainder.find('.') {
        remainder = &remainder[dot + 1..];
        if set.contains(remainder) {
            return true;
        }
    }
    false
}

fn extract_host_fast(url: &str) -> String {
    let after_scheme = match url.find("://") {
        Some(idx) => &url[idx + 3..],
        None => url,
    };
    let authority_end = after_scheme
        .find(['/', '?', '#', ':'])
        .unwrap_or(after_scheme.len());
    let authority = &after_scheme[..authority_end];
    let host_part = match authority.rfind('@') {
        Some(at) => &authority[at + 1..],
        None => authority,
    };
    normalize_host(host_part)
}

fn extract_path_slice(url: &str) -> Option<&str> {
    let start = match url.find("://") {
        Some(idx) => url[idx + 3..].find('/').map(|p| idx + 3 + p),
        None => url.find('/'),
    }?;
    Some(&url[start..])
}

fn normalize_host(raw: &str) -> String {
    let lower = raw.trim().to_ascii_lowercase();
    if let Some(stripped) = lower.strip_prefix("www.") {
        stripped.to_string()
    } else {
        lower
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn blocks_known_trackers_and_caches_hits() {
        let engine = AdBlockerEngine::new();
        let d1 = engine.evaluate_request(
            "https://securepubads.g.doubleclick.net/gampad/ads?sz=300x250",
            "example.com",
            true,
        );
        assert!(d1.blocked);
        assert_eq!(d1.reason, "Tracker domain");

        let d2 = engine.evaluate_request(
            "https://securepubads.g.doubleclick.net/other",
            "example.com",
            true,
        );
        assert!(d2.blocked);
        assert_eq!(engine.stats().cache_hits, 1);
    }

    #[test]
    fn respects_site_allowlist_and_custom_rules() {
        let engine = AdBlockerEngine::new();
        engine.set_custom_blocked_hosts(&["custom-tracker.example".to_string()]);
        let blocked = engine.evaluate_request(
            "https://sub.custom-tracker.example/js",
            "news.site",
            true,
        );
        assert!(blocked.blocked);
        assert_eq!(blocked.reason, "Custom rule");

        assert!(engine.toggle_site_allowlist("news.site"));
        let allowed = engine.evaluate_request(
            "https://sub.custom-tracker.example/js",
            "news.site",
            true,
        );
        assert!(!allowed.blocked);
        assert_eq!(allowed.reason, "Site allowlisted");
    }
}
