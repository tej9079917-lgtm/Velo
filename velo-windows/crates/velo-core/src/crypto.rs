#![deny(warnings)]
#![forbid(unsafe_code)]

use aes_gcm::aead::{Aead, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce};
use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine as _;
use hmac::Hmac;
use pbkdf2::pbkdf2;
use rand::rngs::OsRng;
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use thiserror::Error;

const PBKDF2_ITERATIONS: u32 = 210_000;
const KEY_LEN: usize = 32;
const NONCE_LEN: usize = 12;
const SALT_LEN: usize = 16;

#[derive(Debug, Error)]
pub enum CryptoError {
    #[error("invalid passphrase or key length")]
    InvalidInput,
    #[error("base64 decode failed: {0}")]
    Base64(#[from] base64::DecodeError),
    #[error("AES-256-GCM encryption failed")]
    EncryptFailed,
    #[error("AES-256-GCM authentication or decryption failed")]
    DecryptFailed,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VaultKeyBundle {
    pub salt_b64: String,
    pub wrapped_dek_b64: String,
    pub wrap_nonce_b64: String,
    pub key_fingerprint: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EncryptedBlob {
    pub ciphertext_b64: String,
    pub nonce_b64: String,
}

/// 3-Layer AES-256-GCM + PBKDF2-HMAC-SHA256 Vault Cryptography Engine.
/// - Layer 1: PBKDF2-HMAC-SHA256 (210,000 iterations) derives KEK from Master Passphrase + Salt.
/// - Layer 2: Random 256-bit DEK wrapped under KEK via AES-256-GCM.
/// - Layer 3: Individual secrets / vault media encrypted under DEK via AES-256-GCM + random 96-bit nonce.
pub struct VaultCryptoEngine;

impl VaultCryptoEngine {
    pub fn initialize_vault(passphrase: &str) -> Result<(VaultKeyBundle, [u8; KEY_LEN]), CryptoError> {
        if passphrase.trim().len() < 4 {
            return Err(CryptoError::InvalidInput);
        }
        let mut salt = [0_u8; SALT_LEN];
        let mut dek = [0_u8; KEY_LEN];
        let mut wrap_nonce = [0_u8; NONCE_LEN];
        OsRng.fill_bytes(&mut salt);
        OsRng.fill_bytes(&mut dek);
        OsRng.fill_bytes(&mut wrap_nonce);

        let kek = derive_kek(passphrase, &salt);
        let cipher = Aes256Gcm::new_from_slice(&kek).map_err(|_| CryptoError::InvalidInput)?;
        let wrapped = cipher
            .encrypt(Nonce::from_slice(&wrap_nonce), dek.as_ref())
            .map_err(|_| CryptoError::EncryptFailed)?;

        let bundle = VaultKeyBundle {
            salt_b64: BASE64.encode(salt),
            wrapped_dek_b64: BASE64.encode(wrapped),
            wrap_nonce_b64: BASE64.encode(wrap_nonce),
            key_fingerprint: compute_fingerprint(&dek),
        };
        Ok((bundle, dek))
    }

    pub fn unlock_vault(
        passphrase: &str,
        bundle: &VaultKeyBundle,
    ) -> Result<[u8; KEY_LEN], CryptoError> {
        let salt = BASE64.decode(&bundle.salt_b64)?;
        let wrapped = BASE64.decode(&bundle.wrapped_dek_b64)?;
        let nonce = BASE64.decode(&bundle.wrap_nonce_b64)?;
        if salt.len() != SALT_LEN || nonce.len() != NONCE_LEN {
            return Err(CryptoError::InvalidInput);
        }

        let kek = derive_kek(passphrase, &salt);
        let cipher = Aes256Gcm::new_from_slice(&kek).map_err(|_| CryptoError::InvalidInput)?;
        let raw_dek = cipher
            .decrypt(Nonce::from_slice(&nonce), wrapped.as_ref())
            .map_err(|_| CryptoError::DecryptFailed)?;
        if raw_dek.len() != KEY_LEN {
            return Err(CryptoError::DecryptFailed);
        }

        let mut dek = [0_u8; KEY_LEN];
        dek.copy_from_slice(&raw_dek);
        Ok(dek)
    }

    pub fn encrypt_bytes(
        dek: &[u8; KEY_LEN],
        plaintext: &[u8],
    ) -> Result<EncryptedBlob, CryptoError> {
        let mut nonce = [0_u8; NONCE_LEN];
        OsRng.fill_bytes(&mut nonce);
        let cipher = Aes256Gcm::new_from_slice(dek).map_err(|_| CryptoError::InvalidInput)?;
        let ciphertext = cipher
            .encrypt(Nonce::from_slice(&nonce), plaintext)
            .map_err(|_| CryptoError::EncryptFailed)?;
        Ok(EncryptedBlob {
            ciphertext_b64: BASE64.encode(ciphertext),
            nonce_b64: BASE64.encode(nonce),
        })
    }

    pub fn decrypt_bytes(
        dek: &[u8; KEY_LEN],
        blob: &EncryptedBlob,
    ) -> Result<Vec<u8>, CryptoError> {
        let ciphertext = BASE64.decode(&blob.ciphertext_b64)?;
        let nonce = BASE64.decode(&blob.nonce_b64)?;
        if nonce.len() != NONCE_LEN {
            return Err(CryptoError::InvalidInput);
        }
        let cipher = Aes256Gcm::new_from_slice(dek).map_err(|_| CryptoError::InvalidInput)?;
        cipher
            .decrypt(Nonce::from_slice(&nonce), ciphertext.as_ref())
            .map_err(|_| CryptoError::DecryptFailed)
    }
}

fn derive_kek(passphrase: &str, salt: &[u8]) -> [u8; KEY_LEN] {
    let mut key = [0_u8; KEY_LEN];
    let _ = pbkdf2::<Hmac<Sha256>>(passphrase.as_bytes(), salt, PBKDF2_ITERATIONS, &mut key);
    key
}

fn compute_fingerprint(dek: &[u8; KEY_LEN]) -> String {
    let hash = Sha256::digest(dek);
    let mut out = String::with_capacity(16);
    for byte in &hash[..8] {
        use std::fmt::Write as _;
        let _ = write!(out, "{byte:02X}");
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_3_layer_vault_encryption() {
        let (bundle, dek) = VaultCryptoEngine::initialize_vault("VeloStrongPass!2026")
            .expect("vault init");
        let unlocked = VaultCryptoEngine::unlock_vault("VeloStrongPass!2026", &bundle)
            .expect("vault unlock");
        assert_eq!(dek, unlocked);

        let blob = VaultCryptoEngine::encrypt_bytes(&unlocked, b"top-secret-password")
            .expect("encrypt");
        let plain = VaultCryptoEngine::decrypt_bytes(&unlocked, &blob).expect("decrypt");
        assert_eq!(plain, b"top-secret-password");

        assert!(VaultCryptoEngine::unlock_vault("wrong-passphrase", &bundle).is_err());
    }
}
