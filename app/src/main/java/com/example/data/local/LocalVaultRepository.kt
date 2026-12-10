package com.example.data.local

import kotlinx.coroutines.flow.Flow

/**
 * Local-only repository for Velo's 3-Layer Encrypted Password Vault.
 * All credentials remain encrypted with MLV2 (AES-256-GCM + HKDF + HMAC) on-device in Room SQLite.
 */
class LocalVaultRepository(private val localVaultDao: LocalVaultDao) {

    val vaultConfig: Flow<LocalVaultConfigEntity?> = localVaultDao.observeVaultConfig()

    val encryptedCredentials: Flow<List<LocalVaultCredentialEntity>> = localVaultDao.observeCredentials()

    suspend fun saveVaultConfig(config: LocalVaultConfigEntity) {
        localVaultDao.saveVaultConfig(config)
    }

    suspend fun upsertCredential(entity: LocalVaultCredentialEntity) {
        localVaultDao.upsertCredential(entity)
    }

    suspend fun deleteCredentialById(id: String) {
        localVaultDao.deleteCredentialById(id)
    }
}
