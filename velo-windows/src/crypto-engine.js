'use strict';

const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const KDF_ITERATIONS = 210000;
const KEY_LENGTH = 32;
const GCM_IV_BYTES = 12;
const GCM_TAG_BYTES = 16;
const CBC_IV_BYTES = 16;
const RECORD_SALT_BYTES = 32;
const MLV2_PREFIX = 'MLV2:';
const VERIFIER_TEXT = 'VELO_E2EE_VERIFIER_V2';
const VAULT_MAGIC = Buffer.from('VLT1', 'ascii');
const VAULT_CHUNK_SIZE = 512 * 1024; // 512 KB

function hkdfSha256(ikm, salt, info, length = 32) {
  const prk = crypto.createHmac('sha256', salt).update(ikm).digest();
  const infoBuf = Buffer.from(info, 'utf8');
  let t = Buffer.alloc(0);
  const chunks = [];
  let counter = 1;
  let totalLen = 0;
  while (totalLen < length) {
    const hmac = crypto.createHmac('sha256', prk);
    hmac.update(t);
    hmac.update(infoBuf);
    hmac.update(Buffer.from([counter++]));
    t = hmac.digest();
    chunks.push(t);
    totalLen += t.length;
  }
  return Buffer.concat(chunks, length).subarray(0, length);
}

function deriveMasterKey(passphrase, saltBuf, iterations = KDF_ITERATIONS) {
  return crypto.pbkdf2Sync(
    Buffer.from(passphrase, 'utf8'),
    saltBuf,
    iterations,
    KEY_LENGTH,
    'sha256'
  );
}

function keyFingerprint(masterKey) {
  const hash = crypto.createHash('sha256').update(masterKey).digest('hex').toUpperCase();
  return `${hash.slice(0, 4)}-${hash.slice(4, 8)}-${hash.slice(8, 12)}`;
}

function createVaultConfig(passphrase) {
  const salt = crypto.randomBytes(32);
  const masterKey = deriveMasterKey(passphrase, salt, KDF_ITERATIONS);
  const verifier = encryptMultiLayer(VERIFIER_TEXT, masterKey);
  return {
    config: {
      saltBase64: salt.toString('base64'),
      iterations: KDF_ITERATIONS,
      verifierCiphertext: verifier.ciphertext,
      verifierIv: verifier.iv,
      keyFingerprint: keyFingerprint(masterKey),
      createdAt: Date.now()
    },
    masterKey
  };
}

function verifyAndUnlockVault(passphrase, config) {
  if (!config || !config.saltBase64 || !config.verifierCiphertext) return null;
  try {
    const salt = Buffer.from(config.saltBase64, 'base64');
    const iterations = Number(config.iterations) || KDF_ITERATIONS;
    const masterKey = deriveMasterKey(passphrase, salt, iterations);
    const decrypted = decryptMultiLayer(config.verifierCiphertext, config.verifierIv || '', masterKey);
    const expected = Buffer.from(VERIFIER_TEXT, 'utf8');
    const actual = Buffer.from(decrypted, 'utf8');
    if (actual.length === expected.length && crypto.timingSafeEqual(actual, expected)) {
      return masterKey;
    }
    return null;
  } catch {
    return null;
  }
}

function verifyMasterKey(candidateKey, config) {
  if (!Buffer.isBuffer(candidateKey) || candidateKey.length !== KEY_LENGTH) return false;
  if (!config || !config.verifierCiphertext) return false;
  try {
    const decrypted = decryptMultiLayer(config.verifierCiphertext, config.verifierIv || '', candidateKey);
    const expected = Buffer.from(VERIFIER_TEXT, 'utf8');
    const actual = Buffer.from(decrypted, 'utf8');
    return actual.length === expected.length && crypto.timingSafeEqual(actual, expected);
  } catch {
    return false;
  }
}

/**
 * 3-Layer Defense-in-Depth Multi-Layer Encryption (MLV2:):
 *  - Layer 1: Random 32B record salt + Ephemeral 256-bit DEK + random 16..63B length padding + AES-256-GCM
 *  - Layer 2: HKDF-SHA256 sub-keys + AES-256-CBC wrapping (DEK + Layer-1) + Encrypt-then-MAC HMAC-SHA256
 *  - Layer 3: Independent HKDF-SHA256 outer key + AES-256-GCM envelope
 */
function encryptMultiLayer(plaintext, masterKey) {
  const recordSalt = crypto.randomBytes(RECORD_SALT_BYTES);
  const dek = crypto.randomBytes(32);

  // Layer 1: Length obfuscation padding + Ephemeral DEK AES-256-GCM
  const plainBuf = Buffer.from(String(plaintext), 'utf8');
  const padLen = 16 + crypto.randomInt(0, 48); // 16..63 bytes
  const padding = crypto.randomBytes(padLen);
  const l1Plain = Buffer.alloc(4 + plainBuf.length + 1 + padLen);
  l1Plain.writeUInt32BE(plainBuf.length, 0);
  plainBuf.copy(l1Plain, 4);
  l1Plain[4 + plainBuf.length] = padLen;
  padding.copy(l1Plain, 5 + plainBuf.length);

  const l1Iv = crypto.randomBytes(GCM_IV_BYTES);
  const l1Cipher = crypto.createCipheriv('aes-256-gcm', dek, l1Iv);
  l1Cipher.setAAD(Buffer.from('VELO_L1_CRED_V2', 'utf8'));
  const l1Enc = Buffer.concat([l1Cipher.update(l1Plain), l1Cipher.final()]);
  const l1Tag = l1Cipher.getAuthTag();

  // Layer 2: AES-256-CBC + HMAC-SHA256 (Encrypt-then-MAC)
  const wrapEncKey = hkdfSha256(masterKey, recordSalt, 'VELO_WRAP_ENC_V2', 32);
  const wrapMacKey = hkdfSha256(masterKey, recordSalt, 'VELO_WRAP_MAC_V2', 32);
  const l2Plain = Buffer.concat([dek, l1Iv, l1Tag, l1Enc]);
  const l2Iv = crypto.randomBytes(CBC_IV_BYTES);
  const l2Cipher = crypto.createCipheriv('aes-256-cbc', wrapEncKey, l2Iv);
  const l2Enc = Buffer.concat([l2Cipher.update(l2Plain), l2Cipher.final()]);
  const l2Mac = crypto.createHmac('sha256', wrapMacKey).update(l2Iv).update(l2Enc).digest();

  // Layer 3: Outer AES-256-GCM seal
  const outerKey = hkdfSha256(masterKey, recordSalt, 'VELO_OUTER_SEAL_V2', 32);
  const outerIv = crypto.randomBytes(GCM_IV_BYTES);
  const outerPayload = Buffer.concat([l2Iv, l2Mac, l2Enc]);
  const l3Cipher = crypto.createCipheriv('aes-256-gcm', outerKey, outerIv);
  l3Cipher.setAAD(Buffer.from('VELO_L3_SEAL_V2', 'utf8'));
  const l3Enc = Buffer.concat([l3Cipher.update(outerPayload), l3Cipher.final()]);
  const l3Tag = l3Cipher.getAuthTag();

  // Wipe ephemeral buffers
  dek.fill(0);
  l1Plain.fill(0);
  l2Plain.fill(0);
  wrapEncKey.fill(0);
  wrapMacKey.fill(0);
  outerKey.fill(0);

  const envelope = Buffer.concat([recordSalt, outerIv, l3Tag, l3Enc]);
  return {
    ciphertext: MLV2_PREFIX + envelope.toString('base64'),
    iv: outerIv.toString('base64')
  };
}

function decryptMultiLayer(ciphertextWithPrefix, _ivBase64, masterKey) {
  if (!ciphertextWithPrefix || !ciphertextWithPrefix.startsWith(MLV2_PREFIX)) {
    throw new Error('Unsupported ciphertext format.');
  }
  const envelope = Buffer.from(ciphertextWithPrefix.slice(MLV2_PREFIX.length), 'base64');
  if (envelope.length < RECORD_SALT_BYTES + GCM_IV_BYTES + GCM_TAG_BYTES + 32) {
    throw new Error('Corrupted encrypted envelope.');
  }

  let offset = 0;
  const recordSalt = envelope.subarray(offset, offset + RECORD_SALT_BYTES);
  offset += RECORD_SALT_BYTES;
  const outerIv = envelope.subarray(offset, offset + GCM_IV_BYTES);
  offset += GCM_IV_BYTES;
  const l3Tag = envelope.subarray(offset, offset + GCM_TAG_BYTES);
  offset += GCM_TAG_BYTES;
  const l3Enc = envelope.subarray(offset);

  // Unwrap Layer 3
  const outerKey = hkdfSha256(masterKey, recordSalt, 'VELO_OUTER_SEAL_V2', 32);
  const l3Decipher = crypto.createDecipheriv('aes-256-gcm', outerKey, outerIv);
  l3Decipher.setAAD(Buffer.from('VELO_L3_SEAL_V2', 'utf8'));
  l3Decipher.setAuthTag(l3Tag);
  const outerPayload = Buffer.concat([l3Decipher.update(l3Enc), l3Decipher.final()]);
  outerKey.fill(0);

  // Unwrap Layer 2 (verify HMAC-SHA256 in constant time BEFORE CBC decrypt)
  const l2Iv = outerPayload.subarray(0, CBC_IV_BYTES);
  const l2Mac = outerPayload.subarray(CBC_IV_BYTES, CBC_IV_BYTES + 32);
  const l2Enc = outerPayload.subarray(CBC_IV_BYTES + 32);
  const wrapEncKey = hkdfSha256(masterKey, recordSalt, 'VELO_WRAP_ENC_V2', 32);
  const wrapMacKey = hkdfSha256(masterKey, recordSalt, 'VELO_WRAP_MAC_V2', 32);
  const expectedMac = crypto.createHmac('sha256', wrapMacKey).update(l2Iv).update(l2Enc).digest();
  if (!crypto.timingSafeEqual(l2Mac, expectedMac)) {
    wrapEncKey.fill(0);
    wrapMacKey.fill(0);
    throw new Error('MAC integrity verification failed.');
  }

  const l2Decipher = crypto.createDecipheriv('aes-256-cbc', wrapEncKey, l2Iv);
  const l2Plain = Buffer.concat([l2Decipher.update(l2Enc), l2Decipher.final()]);
  wrapEncKey.fill(0);
  wrapMacKey.fill(0);

  // Unwrap Layer 1
  const dek = l2Plain.subarray(0, 32);
  const l1Iv = l2Plain.subarray(32, 32 + GCM_IV_BYTES);
  const l1Tag = l2Plain.subarray(32 + GCM_IV_BYTES, 32 + GCM_IV_BYTES + GCM_TAG_BYTES);
  const l1Enc = l2Plain.subarray(32 + GCM_IV_BYTES + GCM_TAG_BYTES);

  const l1Decipher = crypto.createDecipheriv('aes-256-gcm', dek, l1Iv);
  l1Decipher.setAAD(Buffer.from('VELO_L1_CRED_V2', 'utf8'));
  l1Decipher.setAuthTag(l1Tag);
  const l1Plain = Buffer.concat([l1Decipher.update(l1Enc), l1Decipher.final()]);

  const plainLen = l1Plain.readUInt32BE(0);
  if (plainLen > l1Plain.length - 5) {
    throw new Error('Invalid decrypted payload length.');
  }
  const result = l1Plain.subarray(4, 4 + plainLen).toString('utf8');
  l2Plain.fill(0);
  l1Plain.fill(0);
  return result;
}

// --- CHUNKED AES-256-GCM SECRET MEDIA VAULT FILE ENCRYPTION ---

function deriveChunkIv(baseIv, chunkIndex) {
  const iv = Buffer.from(baseIv);
  iv[8] ^= (chunkIndex >>> 24) & 0xff;
  iv[9] ^= (chunkIndex >>> 16) & 0xff;
  iv[10] ^= (chunkIndex >>> 8) & 0xff;
  iv[11] ^= chunkIndex & 0xff;
  return iv;
}

function encryptFileToVault(sourcePath, vaultDir, masterKey) {
  fs.mkdirSync(vaultDir, { recursive: true });
  const encryptedFileName = `${crypto.randomUUID()}.vlt`;
  const destPath = path.join(vaultDir, encryptedFileName);
  const baseIv = crypto.randomBytes(GCM_IV_BYTES);

  const inFd = fs.openSync(sourcePath, 'r');
  const outFd = fs.openSync(destPath, 'w');
  let totalPlain = 0;
  let chunkIdx = 0;
  try {
    fs.writeSync(outFd, VAULT_MAGIC);
    const buf = Buffer.allocUnsafe(VAULT_CHUNK_SIZE);
    while (true) {
      const bytesRead = fs.readSync(inFd, buf, 0, VAULT_CHUNK_SIZE, null);
      if (bytesRead <= 0) break;
      totalPlain += bytesRead;
      const chunkIv = deriveChunkIv(baseIv, chunkIdx++);
      const cipher = crypto.createCipheriv('aes-256-gcm', masterKey, chunkIv);
      const enc = Buffer.concat([cipher.update(buf.subarray(0, bytesRead)), cipher.final()]);
      const tag = cipher.getAuthTag();
      const payload = Buffer.concat([enc, tag]);
      const lenBuf = Buffer.alloc(4);
      lenBuf.writeUInt32BE(payload.length, 0);
      fs.writeSync(outFd, lenBuf);
      fs.writeSync(outFd, payload);
    }
    fs.fsyncSync(outFd);
  } catch (err) {
    try { fs.closeSync(inFd); } catch {}
    try { fs.closeSync(outFd); } catch {}
    try { fs.unlinkSync(destPath); } catch {}
    throw err;
  }
  fs.closeSync(inFd);
  fs.closeSync(outFd);

  if (totalPlain === 0) {
    try { fs.unlinkSync(destPath); } catch {}
    throw new Error('Source file is empty.');
  }

  return {
    encryptedFileName,
    ivBase64: baseIv.toString('base64'),
    byteSize: totalPlain
  };
}

function readExactSync(fd, targetBuf) {
  let total = 0;
  while (total < targetBuf.length) {
    const n = fs.readSync(fd, targetBuf, total, targetBuf.length - total, null);
    if (n <= 0) break;
    total += n;
  }
  return total;
}

function decryptVaultFileToPath(vaultDir, encryptedFileName, ivBase64, destPath, masterKey) {
  const safeName = path.basename(encryptedFileName);
  const resolvedVaultDir = path.resolve(vaultDir);
  const srcPath = path.resolve(resolvedVaultDir, safeName);
  if (!srcPath.startsWith(resolvedVaultDir + path.sep) || !fs.existsSync(srcPath)) {
    throw new Error('Encrypted vault file not found.');
  }
  const baseIv = Buffer.from(ivBase64, 'base64');
  fs.mkdirSync(path.dirname(destPath), { recursive: true });

  const inFd = fs.openSync(srcPath, 'r');
  const outFd = fs.openSync(destPath, 'w');
  let chunkIdx = 0;
  let totalWritten = 0;
  try {
    const magicBuf = Buffer.alloc(VAULT_MAGIC.length);
    if (readExactSync(inFd, magicBuf) !== VAULT_MAGIC.length || !magicBuf.equals(VAULT_MAGIC)) {
      throw new Error('Invalid vault file header.');
    }

    const lenBuf = Buffer.alloc(4);
    const maxChunkPayload = VAULT_CHUNK_SIZE + GCM_TAG_BYTES + 64;
    while (true) {
      const lenRead = readExactSync(inFd, lenBuf);
      if (lenRead === 0) break;
      if (lenRead !== 4) {
        throw new Error('Truncated encrypted chunk length.');
      }
      const encLen = lenBuf.readUInt32BE(0);
      if (encLen < GCM_TAG_BYTES || encLen > maxChunkPayload) {
        throw new Error('Corrupted encrypted chunk size.');
      }
      const chunkPayload = Buffer.allocUnsafe(encLen);
      if (readExactSync(inFd, chunkPayload) !== encLen) {
        throw new Error('Corrupted or truncated encrypted chunk.');
      }
      const encBytes = chunkPayload.subarray(0, encLen - GCM_TAG_BYTES);
      const tag = chunkPayload.subarray(encLen - GCM_TAG_BYTES);
      const chunkIv = deriveChunkIv(baseIv, chunkIdx++);
      const decipher = crypto.createDecipheriv('aes-256-gcm', masterKey, chunkIv);
      decipher.setAuthTag(tag);
      const plain = Buffer.concat([decipher.update(encBytes), decipher.final()]);
      if (plain.length > 0) {
        fs.writeSync(outFd, plain);
        totalWritten += plain.length;
      }
    }
    if (totalWritten === 0) {
      throw new Error('Decrypted vault file is empty.');
    }
    fs.fsyncSync(outFd);
  } catch (err) {
    try { fs.closeSync(inFd); } catch {}
    try { fs.closeSync(outFd); } catch {}
    try { fs.unlinkSync(destPath); } catch {}
    throw err;
  }
  fs.closeSync(inFd);
  fs.closeSync(outFd);
  return destPath;
}

// --- CSPRNG Password & Memorable Passphrase Generator ---

const UPPER_CHARS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ';
const LOWER_CHARS = 'abcdefghijklmnopqrstuvwxyz';
const DIGIT_CHARS = '0123456789';
const SYMBOL_CHARS = '!@#$%^&*()-_=+[]{};:,.?';
const AMBIGUOUS_SET = new Set(['0', 'O', '1', 'l', 'I']);

// 256 distinct, easy-to-type English words (8 bits of entropy per word)
const PASSPHRASE_WORDLIST = [
  'acorn', 'admiral', 'alpine', 'amber', 'anchor', 'antler', 'apollo', 'apricot',
  'arcade', 'archer', 'arctic', 'aspen', 'atlas', 'aurora', 'autumn', 'avocado',
  'badger', 'bamboo', 'banjo', 'banyan', 'basalt', 'beacon', 'beaver', 'bison',
  'blossom', 'boulder', 'breeze', 'bridge', 'bronze', 'brook', 'cactus', 'canyon',
  'caravan', 'cardinal', 'cascade', 'castle', 'cedar', 'chalet', 'cinder', 'citrus',
  'cliff', 'clover', 'cobalt', 'comet', 'compass', 'condor', 'copper', 'coral',
  'cosmos', 'cougar', 'crater', 'crimson', 'crystal', 'cypress', 'dagger', 'dahlia',
  'delta', 'desert', 'dolphin', 'dragon', 'drift', 'drizzle', 'dune', 'eagle',
  'eclipse', 'ember', 'emerald', 'empire', 'falcon', 'fennel', 'ferret', 'fjord',
  'flint', 'forest', 'fossil', 'foxglove', 'frost', 'galaxy', 'garnet', 'gazelle',
  'geyser', 'ginger', 'glacier', 'granite', 'griffin', 'grove', 'harbor', 'harvest',
  'hawk', 'hazel', 'heather', 'helium', 'heron', 'hickory', 'horizon', 'husky',
  'iceberg', 'iguana', 'indigo', 'island', 'ivory', 'jackal', 'jaguar', 'jasmine',
  'jasper', 'juniper', 'kayak', 'kestrel', 'kettle', 'kingdom', 'kiwi', 'lagoon',
  'lantern', 'larch', 'laurel', 'lava', 'lemon', 'leopard', 'lichen', 'lilac',
  'linden', 'lotus', 'lunar', 'lynx', 'magnet', 'magpie', 'mango', 'mantis',
  'maple', 'marble', 'marigold', 'marmot', 'meadow', 'mercury', 'meteor', 'mimosa',
  'mineral', 'mirage', 'monarch', 'monsoon', 'moose', 'mosaic', 'mulberry', 'mustang',
  'myrtle', 'narwhal', 'nebula', 'nectar', 'nickel', 'nimbus', 'nomad', 'nutmeg',
  'oasis', 'obsidian', 'ocelot', 'olive', 'omega', 'onyx', 'opal', 'orion',
  'osprey', 'otter', 'panther', 'papaya', 'paradox', 'pebble', 'pelican', 'pepper',
  'peregrine', 'phoenix', 'pinecone', 'pioneer', 'planet', 'plover', 'polar', 'poplar',
  'prairie', 'prism', 'puffin', 'pulsar', 'puma', 'quartz', 'quasar', 'quiver',
  'radar', 'raven', 'redwood', 'reef', 'ridge', 'ripple', 'river', 'robin',
  'rocket', 'rosemary', 'ruby', 'saffron', 'saguaro', 'salmon', 'sapphire', 'saturn',
  'savanna', 'scarlet', 'schooner', 'sequoia', 'shadow', 'sherpa', 'sierra', 'silver',
  'skylark', 'slate', 'solstice', 'sparrow', 'spruce', 'starling', 'summit', 'sundial',
  'sunrise', 'sycamore', 'tangerine', 'tempest', 'thistle', 'thunder', 'timber', 'titanium',
  'topaz', 'torrent', 'toucan', 'trident', 'tundra', 'turbine', 'twilight', 'umbra',
  'valkyrie', 'valley', 'velvet', 'verbena', 'vertex', 'vesper', 'viking', 'violet',
  'voyager', 'walnut', 'walrus', 'whisper', 'willow', 'wombat', 'yarrow', 'zenith'
];

function filterAmbiguous(chars, excludeAmbiguous) {
  if (!excludeAmbiguous) return chars;
  return [...chars].filter((ch) => !AMBIGUOUS_SET.has(ch)).join('');
}

function classifyEntropy(bits) {
  const rounded = Math.round(bits);
  if (rounded < 50) return { entropyBits: rounded, strengthLabel: 'Fair', strengthLevel: 'fair', strengthFraction: 0.35 };
  if (rounded < 75) return { entropyBits: rounded, strengthLabel: 'Strong', strengthLevel: 'strong', strengthFraction: 0.68 };
  if (rounded < 100) return { entropyBits: rounded, strengthLabel: 'Very Strong', strengthLevel: 'very-strong', strengthFraction: 0.88 };
  return { entropyBits: rounded, strengthLabel: 'Unbreakable', strengthLevel: 'unbreakable', strengthFraction: 1.0 };
}

function generateStrongPassword(options = {}) {
  const length = Math.max(12, Math.min(64, Number(options.length) || 20));
  const excludeAmbiguous = Boolean(options.excludeAmbiguous);
  const pools = [];
  if (options.includeUpper !== false) pools.push(filterAmbiguous(UPPER_CHARS, excludeAmbiguous));
  if (options.includeLower !== false) pools.push(filterAmbiguous(LOWER_CHARS, excludeAmbiguous));
  if (options.includeDigits !== false) pools.push(filterAmbiguous(DIGIT_CHARS, excludeAmbiguous));
  if (options.includeSymbols !== false) pools.push(filterAmbiguous(SYMBOL_CHARS, excludeAmbiguous));

  if (pools.length === 0) {
    pools.push(filterAmbiguous(LOWER_CHARS, excludeAmbiguous));
    pools.push(filterAmbiguous(DIGIT_CHARS, excludeAmbiguous));
  }

  const combined = pools.join('');
  const chars = [];

  for (const pool of pools) {
    if (pool.length > 0 && chars.length < length) {
      chars.push(pool[crypto.randomInt(0, pool.length)]);
    }
  }
  while (chars.length < length) {
    chars.push(combined[crypto.randomInt(0, combined.length)]);
  }

  // Cryptographic Fisher-Yates shuffle
  for (let i = chars.length - 1; i > 0; i--) {
    const j = crypto.randomInt(0, i + 1);
    const tmp = chars[i];
    chars[i] = chars[j];
    chars[j] = tmp;
  }

  const entropyBits = length * Math.log2(Math.max(2, combined.length));
  return {
    mode: 'random',
    value: chars.join(''),
    ...classifyEntropy(entropyBits)
  };
}

function generateMemorablePassphrase(options = {}) {
  const wordCount = Math.max(4, Math.min(8, Number(options.wordCount) || 5));
  const allowedSeps = ['-', '_', '.', ' '];
  const separator = allowedSeps.includes(options.separator) ? options.separator : '-';
  const capitalize = options.capitalize !== false;
  const includeNumber = options.includeNumber !== false;

  const words = [];
  for (let i = 0; i < wordCount; i++) {
    let w = PASSPHRASE_WORDLIST[crypto.randomInt(0, PASSPHRASE_WORDLIST.length)];
    if (capitalize) {
      w = w.charAt(0).toUpperCase() + w.slice(1);
    }
    words.push(w);
  }

  if (includeNumber) {
    const num = crypto.randomInt(10, 100);
    const targetIdx = crypto.randomInt(0, words.length);
    words[targetIdx] = `${words[targetIdx]}${num}`;
  }

  const baseBits = wordCount * Math.log2(PASSPHRASE_WORDLIST.length);
  const numBits = includeNumber ? Math.log2(90) + Math.log2(wordCount) : 0;
  return {
    mode: 'passphrase',
    value: words.join(separator),
    ...classifyEntropy(baseBits + numBits)
  };
}

function generateSecret(options = {}) {
  if (options && options.mode === 'passphrase') {
    return generateMemorablePassphrase(options);
  }
  return generateStrongPassword(options);
}

module.exports = {
  KDF_ITERATIONS,
  createVaultConfig,
  verifyAndUnlockVault,
  verifyMasterKey,
  encryptMultiLayer,
  decryptMultiLayer,
  encryptFileToVault,
  decryptVaultFileToPath,
  generateStrongPassword,
  generateMemorablePassphrase,
  generateSecret
};
