'use strict';

const crypto = require('crypto');
const https = require('https');

const KEYBOARD_WALKS = [
  'qwertyuiop', 'asdfghjkl', 'zxcvbnm',
  '1234567890', '0987654321',
  'qazwsxedc', '1qaz2wsx', '1q2w3e4r',
  'zaq12wsx', 'poiuytrewq', 'lkjhgfdsa', 'mnbvcxz'
];

// Curated offline set of frequently breached/leaked passwords
const COMMON_BREACHED_PASSWORDS = new Set([
  '123456', '123456789', '12345678', '12345', '1234567', '1234567890',
  '1234', '123123', '111111', '000000', '654321', '987654321', '112233',
  '666666', '888888', '7777777', '121212', '555555', '123321', '11111111',
  'password', 'password1', 'password123', 'passw0rd', 'p@ssw0rd', 'p@ssword',
  'qwerty', 'qwerty123', 'qwertyuiop', 'abc123', 'abcdef', 'asdfgh', 'zxcvbnm',
  'iloveyou', 'admin', 'admin123', 'administrator', 'root', 'toor', 'guest',
  'welcome', 'welcome1', 'welcome123', 'letmein', 'monkey', 'dragon',
  'baseball', 'football', 'soccer', 'basketball', 'hockey', 'batman',
  'superman', 'starwars', 'pokemon', 'master', 'shadow', 'sunshine',
  'princess', 'charlie', 'michael', 'jessica', 'ashley', 'daniel',
  'jennifer', 'joshua', 'matthew', 'andrew', 'nicole', 'amanda',
  'trustno1', 'freedom', 'whatever', 'computer', 'internet', 'security',
  'secret', 'secret123', 'login', 'test', 'test123', 'testing', 'sample',
  'demo', 'changeme', 'default', 'temp', 'temp123', 'zaq1zaq1',
  '1q2w3e4r', '1qaz2wsx', 'qazwsx', 'asdf1234', 'qwer1234', 'abcd1234',
  'abc12345', 'a1b2c3d4', 'pass123', 'pass1234', 'user', 'user123',
  'love', 'lovely', 'angel', 'killer', 'hacker', 'hunter', 'matrix',
  'summer', 'winter', 'spring', 'autumn', 'monday', 'friday', 'january',
  'chocolate', 'coffee', 'banana', 'orange', 'purple', 'silver', 'golden',
  'flower', 'butterfly', 'rainbow', 'forever', 'nothing', 'something',
  'google', 'facebook', 'instagram', 'netflix', 'amazon', 'apple', 'windows',
  'android', 'github', 'discord', 'spotify', 'twitter', 'linkedin', 'paypal',
  '123qwe', 'qwe123', 'qweasd', 'asdasd', 'zxcvbn', '0123456789', '999999',
  '2020', '2021', '2022', '2023', '2024', '2025', '2026'
]);

function isCommonBreachedPassword(password) {
  const lower = String(password || '').trim().toLowerCase();
  if (!lower) return false;
  if (COMMON_BREACHED_PASSWORDS.has(lower)) return true;

  const stripped = lower.replace(/[^a-z]+$/g, '');
  if (stripped.length >= 5 && COMMON_BREACHED_PASSWORDS.has(stripped)) return true;

  const unleet = lower
    .replace(/@/g, 'a')
    .replace(/0/g, 'o')
    .replace(/1/g, 'i')
    .replace(/3/g, 'e')
    .replace(/\$/g, 's')
    .replace(/!/g, 'i');
  if (COMMON_BREACHED_PASSWORDS.has(unleet)) return true;
  const unleetStripped = unleet.replace(/[^a-z]+$/g, '');
  return unleetStripped.length >= 5 && COMMON_BREACHED_PASSWORDS.has(unleetStripped);
}

function containsKeyboardWalk(password) {
  const lower = String(password || '').toLowerCase();
  if (lower.length < 4) return false;
  for (const walk of KEYBOARD_WALKS) {
    for (let i = 0; i <= walk.length - 4; i++) {
      if (lower.includes(walk.slice(i, i + 4))) return true;
    }
  }
  return false;
}

function containsSequentialRun(password) {
  const lower = String(password || '').toLowerCase();
  if (lower.length < 4) return false;
  let asc = 1;
  let desc = 1;
  for (let i = 1; i < lower.length; i++) {
    const prev = lower.charCodeAt(i - 1);
    const curr = lower.charCodeAt(i);
    const prevAlphaNum = (prev >= 48 && prev <= 57) || (prev >= 97 && prev <= 122);
    const currAlphaNum = (curr >= 48 && curr <= 57) || (curr >= 97 && curr <= 122);
    if (prevAlphaNum && currAlphaNum) {
      if (curr === prev + 1) {
        asc += 1;
        desc = 1;
      } else if (curr === prev - 1) {
        desc += 1;
        asc = 1;
      } else {
        asc = 1;
        desc = 1;
      }
      if (asc >= 4 || desc >= 4) return true;
    } else {
      asc = 1;
      desc = 1;
    }
  }
  return false;
}

function containsRepeatedRun(password) {
  const s = String(password || '');
  if (s.length < 4) return false;
  let run = 1;
  for (let i = 1; i < s.length; i++) {
    if (s[i] === s[i - 1]) {
      run += 1;
      if (run >= 4) return true;
    } else {
      run = 1;
    }
  }
  return false;
}

function containsUsernameOrSite(password, username, siteName, siteUrl) {
  const lowerPw = String(password || '').toLowerCase();
  const tokens = [];

  const userPart = String(username || '').split('@')[0].toLowerCase();
  if (userPart.length >= 4) tokens.push(userPart);

  const cleanSite = String(siteName || '').toLowerCase().replace(/[^a-z0-9]/g, '');
  if (cleanSite.length >= 4) tokens.push(cleanSite);

  const host = String(siteUrl || '')
    .toLowerCase()
    .replace(/^https?:\/\//, '')
    .replace(/^www\./, '')
    .split('/')[0]
    .split('.')[0];
  if (host.length >= 4) tokens.push(host);

  return tokens.some((t) => lowerPw.includes(t));
}

function formatCount(count) {
  if (count >= 1_000_000) return `${(count / 1_000_000).toFixed(1)}M`;
  if (count >= 1_000) return `${(count / 1_000).toFixed(1)}K`;
  return String(count);
}

function evaluateSingleEntry(entry, reuseCount, reusedWithSites, hibpBreachCount) {
  const pw = String(entry.password || '');
  const len = pw.length;
  const reasons = [];

  const hasLower = /[a-z]/.test(pw);
  const hasUpper = /[A-Z]/.test(pw);
  const hasDigit = /[0-9]/.test(pw);
  const hasSymbol = /[^a-zA-Z0-9]/.test(pw);
  const hasNonAscii = /[^\x00-\x7F]/.test(pw);
  const distinctChars = new Set(pw).size;

  let charset = 0;
  if (hasLower) charset += 26;
  if (hasUpper) charset += 26;
  if (hasDigit) charset += 10;
  if (hasSymbol) charset += 33;
  if (hasNonAscii) charset += 64;

  const rawEntropy = len > 0 && charset > 0 ? len * Math.log2(charset) : 0;
  const uniqueRatio = len > 0 ? distinctChars / len : 0;

  const isOfflineCompromised = isCommonBreachedPassword(pw);
  const hasKeyboardWalk = containsKeyboardWalk(pw);
  const hasSequential = containsSequentialRun(pw);
  const hasRepeated = containsRepeatedRun(pw);
  const containsContext = containsUsernameOrSite(pw, entry.username, entry.siteName, entry.siteUrl);

  let effectiveEntropy = rawEntropy;
  if (uniqueRatio < 0.5 && len > 0) effectiveEntropy *= 0.65;
  if (hasKeyboardWalk) effectiveEntropy -= 16;
  if (hasSequential) effectiveEntropy -= 14;
  if (hasRepeated) effectiveEntropy -= 12;
  if (containsContext) effectiveEntropy -= 16;
  if (isOfflineCompromised) effectiveEntropy = Math.min(effectiveEntropy, 18);
  effectiveEntropy = Math.max(0, effectiveEntropy);

  let score = 0;
  if (len >= 18) score += 40;
  else if (len >= 14) score += 34;
  else if (len >= 12) score += 28;
  else if (len >= 10) score += 20;
  else if (len >= 8) score += 12;
  else if (len >= 6) score += 6;

  const classCount = [hasLower, hasUpper, hasDigit, hasSymbol].filter(Boolean).length;
  score += classCount * 10;

  if (effectiveEntropy >= 80) score += 20;
  else if (effectiveEntropy >= 60) score += 15;
  else if (effectiveEntropy >= 45) score += 9;
  else if (effectiveEntropy >= 30) score += 4;

  if (len < 8) {
    reasons.push(`Too short (${len} chars)`);
    score -= 18;
  } else if (len < 12) {
    reasons.push(`Short (${len} chars — aim for 12+)`);
    score -= 6;
  }

  if (classCount <= 1 && len > 0) {
    reasons.push('Single character type');
    score -= 18;
  } else if (classCount === 2 && len < 14) {
    reasons.push('Mix uppercase, numbers & symbols');
    score -= 8;
  }

  if (hasKeyboardWalk) {
    reasons.push('Keyboard pattern detected');
    score -= 18;
  }
  if (hasSequential) {
    reasons.push('Sequential characters');
    score -= 14;
  }
  if (hasRepeated) {
    reasons.push('Repeated characters');
    score -= 12;
  }
  if (containsContext) {
    reasons.push('Contains username or site name');
    score -= 16;
  }

  const liveBreach = typeof hibpBreachCount === 'number' && hibpBreachCount > 0;
  if (liveBreach) {
    reasons.unshift(`Exposed in ${formatCount(hibpBreachCount)} breaches`);
    score = Math.min(score, 15);
  } else if (isOfflineCompromised) {
    reasons.unshift('Common leaked password');
    score = Math.min(score, 18);
  }

  if (reuseCount > 1) {
    reasons.splice(liveBreach || isOfflineCompromised ? 1 : 0, 0, `Reused across ${reuseCount} logins`);
  }

  score = Math.max(0, Math.min(100, Math.round(score)));
  const tier = score >= 75 ? 'strong' : (score >= 50 ? 'fair' : 'weak');
  const isWeak = tier === 'weak' || len < 8;
  const isCompromised = isOfflineCompromised || liveBreach;
  const isReused = reuseCount > 1;
  const hasIssue = isCompromised || isReused || isWeak;
  const riskRank = isCompromised ? 0 : (isReused ? 1 : (isWeak ? 2 : (tier === 'fair' ? 3 : 4)));

  return {
    id: entry.id,
    siteName: entry.siteName || '',
    siteUrl: entry.siteUrl || '',
    username: entry.username || '',
    notes: entry.notes || '',
    strengthScore: score,
    entropyBits: Math.round(effectiveEntropy * 10) / 10,
    tier,
    isWeak,
    isReused,
    reuseCount,
    reusedWithSites,
    isOfflineCompromised,
    hibpBreachCount: typeof hibpBreachCount === 'number' ? hibpBreachCount : null,
    isCompromised,
    hasIssue,
    riskRank,
    reasons: Array.from(new Set(reasons))
  };
}

function analyzeVault(entries, hibpCounts = {}) {
  const list = Array.isArray(entries) ? entries : [];
  const hibpChecked = Object.keys(hibpCounts || {}).length > 0;
  if (!list.length) {
    return {
      overallScore: 100,
      ratingLabel: 'Empty',
      totalCount: 0,
      strongCount: 0,
      fairCount: 0,
      weakCount: 0,
      reusedCount: 0,
      reusedGroupCount: 0,
      compromisedCount: 0,
      issueCount: 0,
      hibpChecked,
      findings: []
    };
  }

  const groups = new Map();
  for (const e of list) {
    const pw = String(e.password || '');
    if (!pw) continue;
    if (!groups.has(pw)) groups.set(pw, []);
    groups.get(pw).push(e);
  }

  let reusedGroupCount = 0;
  for (const arr of groups.values()) {
    if (arr.length > 1) reusedGroupCount += 1;
  }

  const findings = list.map((e) => {
    const group = groups.get(String(e.password || '')) || [];
    const reuseCount = group.length;
    const reusedWithSites = reuseCount > 1
      ? Array.from(new Set(
        group
          .filter((x) => x.id !== e.id)
          .map((x) => x.siteName || x.siteUrl || 'Another login')
      )).slice(0, 3)
      : [];
    const hibpCount = Object.prototype.hasOwnProperty.call(hibpCounts, e.id)
      ? hibpCounts[e.id]
      : null;
    return evaluateSingleEntry(e, reuseCount, reusedWithSites, hibpCount);
  }).sort((a, b) => (
    a.riskRank - b.riskRank ||
    a.strengthScore - b.strengthScore ||
    a.siteName.toLowerCase().localeCompare(b.siteName.toLowerCase())
  ));

  const strongCount = findings.filter((f) => f.tier === 'strong').length;
  const fairCount = findings.filter((f) => f.tier === 'fair').length;
  const weakCount = findings.filter((f) => f.isWeak).length;
  const reusedCount = findings.filter((f) => f.isReused).length;
  const compromisedCount = findings.filter((f) => f.isCompromised).length;
  const issueCount = findings.filter((f) => f.hasIssue).length;

  const avgStrength = findings.reduce((sum, f) => sum + f.strengthScore, 0) / findings.length;
  const total = findings.length;
  const compromisedPenalty = (compromisedCount / total) * 45;
  const reusePenalty = (reusedCount / total) * 25;
  const weakPenalty = (weakCount / total) * 15;
  const overallScore = Math.max(0, Math.min(100, Math.round(avgStrength - compromisedPenalty - reusePenalty - weakPenalty)));

  let ratingLabel = 'At Risk';
  if (overallScore >= 85 && compromisedCount === 0) ratingLabel = 'Excellent';
  else if (overallScore >= 70 && compromisedCount === 0) ratingLabel = 'Good';
  else if (overallScore >= 50) ratingLabel = 'Fair';

  return {
    overallScore,
    ratingLabel,
    totalCount: total,
    strongCount,
    fairCount,
    weakCount,
    reusedCount,
    reusedGroupCount,
    compromisedCount,
    issueCount,
    hibpChecked,
    findings
  };
}

function fetchHibpRange(prefix) {
  return new Promise((resolve, reject) => {
    const req = https.get({
      hostname: 'api.pwnedpasswords.com',
      path: `/range/${encodeURIComponent(prefix)}`,
      headers: {
        'Add-Padding': 'true',
        'User-Agent': 'VeloBrowser-SecurityAudit/1.0'
      },
      timeout: 10000
    }, (res) => {
      if (res.statusCode < 200 || res.statusCode >= 300) {
        res.resume();
        reject(new Error(`HIBP lookup returned HTTP ${res.statusCode}`));
        return;
      }
      let body = '';
      res.setEncoding('utf8');
      res.on('data', (chunk) => { body += chunk; });
      res.on('end', () => {
        const suffixCounts = new Map();
        for (const rawLine of body.split(/\r?\n/)) {
          const line = rawLine.trim();
          const idx = line.indexOf(':');
          if (idx > 0 && idx < line.length - 1) {
            const suffix = line.slice(0, idx).toUpperCase();
            const count = parseInt(line.slice(idx + 1), 10) || 0;
            if (count > 0) suffixCounts.set(suffix, count);
          }
        }
        resolve(suffixCounts);
      });
    });
    req.on('timeout', () => {
      req.destroy(new Error('HIBP request timed out'));
    });
    req.on('error', reject);
  });
}

async function checkHibpBreaches(entries) {
  const list = Array.isArray(entries) ? entries : [];
  if (!list.length) return {};

  const hashById = new Map();
  const uniquePrefixes = new Set();
  for (const e of list) {
    const fullHash = crypto.createHash('sha1').update(String(e.password || ''), 'utf8').digest('hex').toUpperCase();
    hashById.set(e.id, fullHash);
    uniquePrefixes.add(fullHash.slice(0, 5));
  }

  const prefixMaps = new Map();
  for (const prefix of uniquePrefixes) {
    const suffixMap = await fetchHibpRange(prefix);
    prefixMaps.set(prefix, suffixMap);
  }

  const results = {};
  for (const [id, fullHash] of hashById.entries()) {
    const prefix = fullHash.slice(0, 5);
    const suffix = fullHash.slice(5);
    results[id] = prefixMaps.get(prefix)?.get(suffix) || 0;
  }
  return results;
}

module.exports = {
  analyzeVault,
  checkHibpBreaches
};
