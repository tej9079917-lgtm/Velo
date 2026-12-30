'use strict';

const https = require('https');

const REPO_SLUG_REGEX = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/;

function normalizeRepoSlug(raw) {
  let s = String(raw || '').trim();
  if (!s) return '';
  s = s
    .replace(/^https?:\/\/github\.com\//i, '')
    .replace(/\.git$/i, '')
    .replace(/\/releases.*$/i, '')
    .replace(/^\/+|\/+$/g, '');
  return REPO_SLUG_REGEX.test(s) ? s : '';
}

/**
 * Extracts a comparable tuple [major, minor, patch, build] from semver tags
 * such as "v1.2.3", "1.2.3", or CI tags such as "win-v1.0.42".
 */
function parseVersionTuple(raw) {
  const str = String(raw || '').trim();
  const m = str.match(/(\d+)\.(\d+)(?:\.(\d+))?(?:[.-](\d+))?/);
  if (!m) return [0, 0, 0, 0];
  return [
    Number(m[1]) || 0,
    Number(m[2]) || 0,
    Number(m[3]) || 0,
    Number(m[4]) || 0
  ];
}

function compareVersions(a, b) {
  const va = parseVersionTuple(a);
  const vb = parseVersionTuple(b);
  for (let i = 0; i < 4; i++) {
    if (va[i] > vb[i]) return 1;
    if (va[i] < vb[i]) return -1;
  }
  return 0;
}

function isTrustedGitHubUrl(rawUrl) {
  try {
    const u = new URL(String(rawUrl || ''));
    if (u.protocol !== 'https:') return false;
    const h = u.hostname.toLowerCase();
    return h === 'github.com' || h.endsWith('.githubusercontent.com');
  } catch {
    return false;
  }
}

function fetchGitHubJson(apiPath, timeoutMs = 8000) {
  return new Promise((resolve, reject) => {
    const req = https.request(
      {
        hostname: 'api.github.com',
        path: apiPath,
        method: 'GET',
        headers: {
          'User-Agent': 'Velo-Browser-Windows-Updater',
          Accept: 'application/vnd.github+json'
        }
      },
      (res) => {
        let body = '';
        res.on('data', (chunk) => {
          body += chunk;
          if (body.length > 512 * 1024) {
            req.destroy(new Error('GitHub API response exceeded size limit.'));
          }
        });
        res.on('end', () => {
          if (res.statusCode === 404) {
            return reject(new Error('No GitHub Releases found for this repository yet.'));
          }
          if (res.statusCode === 403) {
            return reject(new Error('GitHub API rate limit reached. Try again in a few minutes.'));
          }
          if (res.statusCode < 200 || res.statusCode >= 300) {
            return reject(new Error(`GitHub Releases returned HTTP ${res.statusCode}.`));
          }
          try {
            resolve(JSON.parse(body));
          } catch {
            reject(new Error('Invalid JSON response from GitHub Releases API.'));
          }
        });
      }
    );
    req.setTimeout(timeoutMs, () => {
      req.destroy(new Error('Update check timed out. Check your internet connection.'));
    });
    req.on('error', reject);
    req.end();
  });
}

async function checkForGitHubUpdate({ repoSlug, currentVersion }) {
  const cleanSlug = normalizeRepoSlug(repoSlug);
  const current = String(currentVersion || '1.0.0').trim();
  const checkedAt = Date.now();

  if (!cleanSlug) {
    return {
      ok: false,
      configured: false,
      currentVersion: current,
      checkedAt,
      error: 'Enter your GitHub repository (owner/repo) in Settings to check for Windows .exe updates.'
    };
  }

  try {
    const data = await fetchGitHubJson(`/repos/${cleanSlug}/releases/latest`);
    const tagName = String(data.tag_name || '').trim();
    const latestVersion = tagName.replace(/^(?:win-)?v/i, '') || current;
    const updateAvailable = compareVersions(latestVersion, current) > 0;

    const assets = Array.isArray(data.assets) ? data.assets : [];
    const pickAsset = (matcher) => {
      const found = assets.find((a) => a && matcher(String(a.name || '')) && isTrustedGitHubUrl(a.browser_download_url));
      if (!found) return null;
      return {
        name: String(found.name),
        size: Number(found.size) || 0,
        downloadUrl: String(found.browser_download_url)
      };
    };

    const setupAsset =
      pickAsset((n) => /setup.*\.exe$/i.test(n)) ||
      pickAsset((n) => /\.exe$/i.test(n) && !/portable/i.test(n)) ||
      pickAsset((n) => /\.exe$/i.test(n));
    const portableAsset = pickAsset((n) => /portable.*\.exe$/i.test(n));

    return {
      ok: true,
      configured: true,
      repoSlug: cleanSlug,
      currentVersion: current,
      latestVersion,
      tagName,
      releaseName: String(data.name || tagName || `Velo ${latestVersion}`).trim(),
      publishedAt: data.published_at || '',
      releaseUrl: isTrustedGitHubUrl(data.html_url) ? data.html_url : `https://github.com/${cleanSlug}/releases`,
      notes: String(data.body || '').trim().slice(0, 1200),
      setupAsset,
      portableAsset,
      updateAvailable,
      checkedAt
    };
  } catch (err) {
    return {
      ok: false,
      configured: true,
      repoSlug: cleanSlug,
      currentVersion: current,
      checkedAt,
      error: err.message || 'Could not check GitHub Releases.'
    };
  }
}

module.exports = {
  normalizeRepoSlug,
  parseVersionTuple,
  compareVersions,
  checkForGitHubUpdate
};
