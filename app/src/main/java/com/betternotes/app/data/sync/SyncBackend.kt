package com.betternotes.app.data.sync

import kotlinx.serialization.Serializable

@Serializable
data class RegisterVaultRequest(
    val email: String,
    val kdfSalt: String,
    val kdfIterations: Int,
    val authKey: String,
    val encryptedVaultKey: String,
    val vaultKeyIv: String,
    val recoveryEncryptedVaultKey: String,
    val recoveryKeyIv: String,
    val recoveryVerifier: String
)

@Serializable
data class AuthSessionResponse(
    val token: String,
    val refreshToken: String = "",
    val userId: String,
    val email: String,
    val kdfSalt: String = "",
    val kdfIterations: Int = 310_000,
    val encryptedVaultKey: String = "",
    val vaultKeyIv: String = "",
    val recoveryEncryptedVaultKey: String = "",
    val recoveryKeyIv: String = ""
)

@Serializable
data class SaltResponse(
    val kdfSalt: String,
    val kdfIterations: Int
)

@Serializable
data class RecoveryBundleResponse(
    val kdfSalt: String,
    val kdfIterations: Int,
    val recoveryEncryptedVaultKey: String,
    val recoveryKeyIv: String
)

@Serializable
data class RecoverVaultRequest(
    val email: String,
    val recoveryVerifier: String,
    val newKdfSalt: String,
    val newKdfIterations: Int,
    val newAuthKey: String,
    val newEncryptedVaultKey: String,
    val newVaultKeyIv: String
)

@Serializable
data class SyncEnvelopeDto(
    val id: String,
    val ciphertext: String,
    val iv: String,
    val syncVersion: Long,
    val isDeleted: Boolean = false,
    val updatedAt: Long,
    val serverUpdatedAt: Long = 0L
)

@Serializable
data class SyncBatchRequest(
    val since: Long,
    val notes: List<SyncEnvelopeDto>,
    val folders: List<SyncEnvelopeDto>
)

@Serializable
data class SyncBatchResponse(
    val serverTime: Long,
    val notes: List<SyncEnvelopeDto>,
    val folders: List<SyncEnvelopeDto>,
    val hasMore: Boolean = false
)

class SyncException(message: String, val httpCode: Int = 0) : Exception(message)

interface SyncBackend {
    suspend fun healthCheck(): Boolean
    suspend fun register(request: RegisterVaultRequest): AuthSessionResponse
    suspend fun fetchSalt(email: String): SaltResponse
    suspend fun login(email: String, authKey: String): AuthSessionResponse
    suspend fun fetchRecoveryBundle(email: String): RecoveryBundleResponse
    suspend fun recoverAccount(request: RecoverVaultRequest): AuthSessionResponse
    suspend fun refreshSession(refreshToken: String): Pair<String, String>? = null
    suspend fun logout(token: String)
    suspend fun sync(token: String, userId: String, batch: SyncBatchRequest): SyncBatchResponse
}
