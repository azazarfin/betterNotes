package com.betternotes.app.data.repository

import com.betternotes.app.data.crypto.DeviceKeyStoreManager
import com.betternotes.app.data.crypto.VaultCrypto
import com.betternotes.app.data.local.AccountVaultMeta
import com.betternotes.app.data.local.AuthMode
import com.betternotes.app.data.local.BetterNotesDatabase
import com.betternotes.app.data.local.EncryptedFolderEntity
import com.betternotes.app.data.local.EncryptedNoteEntity
import com.betternotes.app.data.local.SettingsStore
import com.betternotes.app.data.sync.RecoverVaultRequest
import com.betternotes.app.data.sync.RegisterVaultRequest
import com.betternotes.app.data.sync.SelfHostedSyncBackend
import com.betternotes.app.data.sync.SupabaseSyncBackend
import com.betternotes.app.data.sync.SyncBackend
import com.betternotes.app.data.sync.SyncBatchRequest
import com.betternotes.app.data.sync.SyncEnvelopeDto
import com.betternotes.app.data.sync.SyncException
import com.betternotes.app.domain.model.Folder
import com.betternotes.app.domain.model.FolderPayload
import com.betternotes.app.domain.model.Note
import com.betternotes.app.domain.model.NoteContentPayload
import com.betternotes.app.domain.model.SyncBackendType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Arrays

sealed class VaultLockState {
    data object Loading : VaultLockState()
    data object Onboarding : VaultLockState()
    data class Locked(val email: String, val biometricAvailable: Boolean) : VaultLockState()
    data class Unlocked(
        val isDeviceOnly: Boolean,
        val email: String?,
        val ownerScope: String
    ) : VaultLockState()
}

data class SyncStatus(
    val isSyncing: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val error: String? = null
)

data class SignUpSuccess(
    val email: String,
    val recoveryKey: String,
    val migratedLocalNotesCount: Int
)

private val vaultJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@OptIn(ExperimentalCoroutinesApi::class)
class VaultRepository(
    private val database: BetterNotesDatabase,
    private val settingsStore: SettingsStore,
    private val keyStoreManager: DeviceKeyStoreManager
) {
    private val noteDao = database.noteDao()
    private val folderDao = database.folderDao()

    @Volatile
    private var activeVaultKey: ByteArray? = null

    private val _lockState = MutableStateFlow<VaultLockState>(VaultLockState.Loading)
    val lockState: StateFlow<VaultLockState> = _lockState.asStateFlow()

    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private suspend fun activeSyncBackend(): SyncBackend {
        val settings = settingsStore.current()
        return when (settings.syncBackendType) {
            SyncBackendType.SELF_HOSTED -> SelfHostedSyncBackend(settings.selfHostedUrl)
            SyncBackendType.SUPABASE -> SupabaseSyncBackend(settings.supabaseUrl, settings.supabaseAnonKey)
        }
    }

    suspend fun initializeSession() = withContext(Dispatchers.IO) {
        val settings = settingsStore.current()
        _syncStatus.value = SyncStatus(lastSyncedAt = settings.lastSyncTime)
        when (settings.authMode) {
            AuthMode.UNSET -> {
                _lockState.value = VaultLockState.Onboarding
            }
            AuthMode.DEVICE_ONLY -> {
                activeVaultKey = keyStoreManager.getOrCreateDeviceOnlyKey()
                _lockState.value = VaultLockState.Unlocked(
                    isDeviceOnly = true,
                    email = null,
                    ownerScope = LOCAL_SCOPE
                )
            }
            AuthMode.ACCOUNT -> {
                val meta = settings.accountMeta
                if (meta == null) {
                    _lockState.value = VaultLockState.Onboarding
                } else {
                    _lockState.value = VaultLockState.Locked(
                        email = meta.email,
                        biometricAvailable = settings.biometricEnabled && keyStoreManager.hasBiometricVaultKey()
                    )
                }
            }
        }
    }

    suspend fun continueWithoutAccount() = withContext(Dispatchers.IO) {
        settingsStore.setDeviceOnlyMode()
        activeVaultKey = keyStoreManager.getOrCreateDeviceOnlyKey()
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = true,
            email = null,
            ownerScope = LOCAL_SCOPE
        )
    }

    suspend fun signUp(email: String, password: String): SignUpSuccess = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        require(cleanEmail.contains("@") && cleanEmail.contains(".")) {
            "Please enter a valid email address."
        }
        require(password.length >= 6) {
            "Use at least 6 characters for your password."
        }

        val settings = settingsStore.current()
        val backend = activeSyncBackend()

        // In Supabase mode, deterministic email salt ensures login can derive the same authKey
        val bundle = if (settings.syncBackendType == SyncBackendType.SUPABASE) {
            val saltResp = backend.fetchSalt(cleanEmail)
            val vaultKey = VaultCrypto.generateRandomKey()
            val recoveryKey = VaultCrypto.generateRecoveryKey()
            val pwdKeys = VaultCrypto.derivePasswordKeys(password, saltResp.kdfSalt, saltResp.kdfIterations)
            val recKeys = VaultCrypto.deriveRecoveryKeys(recoveryKey, saltResp.kdfSalt)
            val wrappedPwd = VaultCrypto.encryptBytes(vaultKey, pwdKeys.wrapKey, "vault-key-password")
            val wrappedRec = VaultCrypto.encryptBytes(vaultKey, recKeys.recoveryWrapKey, "vault-key-recovery")
            com.betternotes.app.data.crypto.NewVaultBundle(
                vaultKey = vaultKey,
                kdfSaltBase64 = saltResp.kdfSalt,
                kdfIterations = saltResp.kdfIterations,
                authKeyBase64 = pwdKeys.authKeyBase64,
                encryptedVaultKeyBase64 = wrappedPwd.ciphertextBase64,
                vaultKeyIvBase64 = wrappedPwd.ivBase64,
                recoveryKeyFormatted = recoveryKey,
                recoveryEncryptedVaultKeyBase64 = wrappedRec.ciphertextBase64,
                recoveryKeyIvBase64 = wrappedRec.ivBase64,
                recoveryVerifierBase64 = recKeys.recoveryVerifierBase64
            )
        } else {
            VaultCrypto.createNewVaultBundle(password)
        }

        val response = backend.register(
            RegisterVaultRequest(
                email = cleanEmail,
                kdfSalt = bundle.kdfSaltBase64,
                kdfIterations = bundle.kdfIterations,
                authKey = bundle.authKeyBase64,
                encryptedVaultKey = bundle.encryptedVaultKeyBase64,
                vaultKeyIv = bundle.vaultKeyIvBase64,
                recoveryEncryptedVaultKey = bundle.recoveryEncryptedVaultKeyBase64,
                recoveryKeyIv = bundle.recoveryKeyIvBase64,
                recoveryVerifier = bundle.recoveryVerifierBase64
            )
        )

        val meta = AccountVaultMeta(
            userId = response.userId,
            email = cleanEmail,
            sessionToken = response.token,
            kdfSalt = bundle.kdfSaltBase64,
            kdfIterations = bundle.kdfIterations,
            encryptedVaultKey = bundle.encryptedVaultKeyBase64,
            vaultKeyIv = bundle.vaultKeyIvBase64,
            recoveryEncryptedVaultKey = bundle.recoveryEncryptedVaultKeyBase64,
            recoveryKeyIv = bundle.recoveryKeyIvBase64
        )
        settingsStore.saveAccountSession(meta)

        // Seamless migration: encrypt any existing on-device ("Skip") notes & folders under the new account vault key
        val migratedCount = migrateLocalVaultToAccount(newScope = response.userId, newVaultKey = bundle.vaultKey)

        activeVaultKey = bundle.vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = cleanEmail,
            ownerScope = response.userId
        )

        runCatching { syncNow() }

        SignUpSuccess(
            email = cleanEmail,
            recoveryKey = bundle.recoveryKeyFormatted,
            migratedLocalNotesCount = migratedCount
        )
    }

    suspend fun signIn(email: String, password: String): Int = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val backend = activeSyncBackend()
        val saltResp = backend.fetchSalt(cleanEmail)
        val pwdKeys = VaultCrypto.derivePasswordKeys(password, saltResp.kdfSalt, saltResp.kdfIterations)
        val resp = backend.login(cleanEmail, pwdKeys.authKeyBase64)

        val vaultKey = runCatching {
            VaultCrypto.unwrapVaultKeyWithPassword(
                password = password,
                saltBase64 = resp.kdfSalt.ifBlank { saltResp.kdfSalt },
                iterations = resp.kdfIterations,
                encryptedVaultKeyBase64 = resp.encryptedVaultKey,
                vaultKeyIvBase64 = resp.vaultKeyIv
            )
        }.getOrElse {
            throw SyncException("Could not decrypt your vault with this password.")
        }

        val meta = AccountVaultMeta(
            userId = resp.userId,
            email = cleanEmail,
            sessionToken = resp.token,
            kdfSalt = resp.kdfSalt.ifBlank { saltResp.kdfSalt },
            kdfIterations = resp.kdfIterations,
            encryptedVaultKey = resp.encryptedVaultKey,
            vaultKeyIv = resp.vaultKeyIv,
            recoveryEncryptedVaultKey = resp.recoveryEncryptedVaultKey,
            recoveryKeyIv = resp.recoveryKeyIv
        )
        settingsStore.saveAccountSession(meta)
        settingsStore.setLastSyncTime(0L)

        val migrated = migrateLocalVaultToAccount(newScope = resp.userId, newVaultKey = vaultKey)
        activeVaultKey = vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = cleanEmail,
            ownerScope = resp.userId
        )

        runCatching { syncNow() }
        migrated
    }

    suspend fun unlockWithPassword(password: String) = withContext(Dispatchers.IO) {
        val meta = settingsStore.current().accountMeta
            ?: throw SyncException("No signed-in account found.")
        val vaultKey = runCatching {
            VaultCrypto.unwrapVaultKeyWithPassword(
                password = password,
                saltBase64 = meta.kdfSalt,
                iterations = meta.kdfIterations,
                encryptedVaultKeyBase64 = meta.encryptedVaultKey,
                vaultKeyIvBase64 = meta.vaultKeyIv
            )
        }.getOrElse {
            throw SyncException("Incorrect password. Please try again.")
        }
        activeVaultKey = vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = meta.email,
            ownerScope = meta.userId
        )
        runCatching { syncNow() }
    }

    suspend fun unlockAfterBiometricSuccess(): Boolean = withContext(Dispatchers.IO) {
        val meta = settingsStore.current().accountMeta ?: return@withContext false
        val vaultKey = keyStoreManager.loadBiometricVaultKey() ?: return@withContext false
        activeVaultKey = vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = meta.email,
            ownerScope = meta.userId
        )
        runCatching { syncNow() }
        true
    }

    suspend fun setBiometricUnlock(enabled: Boolean) = withContext(Dispatchers.IO) {
        val key = activeVaultKey
        if (enabled && key != null) {
            keyStoreManager.saveBiometricVaultKey(key)
            settingsStore.setBiometricEnabled(true)
        } else {
            keyStoreManager.clearBiometricVaultKey()
            settingsStore.setBiometricEnabled(false)
        }
    }

    suspend fun recoverAccountWithKey(
        email: String,
        recoveryKey: String,
        newPassword: String
    ) = withContext(Dispatchers.IO) {
        require(newPassword.length >= 6) { "Use at least 6 characters for your new password." }
        val cleanEmail = email.trim().lowercase()
        val backend = activeSyncBackend()
        val bundle = backend.fetchRecoveryBundle(cleanEmail)
        val (vaultKey, recoveryVerifier) = runCatching {
            VaultCrypto.unwrapVaultKeyWithRecoveryKey(
                recoveryKey = recoveryKey,
                saltBase64 = bundle.kdfSalt,
                recoveryEncryptedVaultKeyBase64 = bundle.recoveryEncryptedVaultKey,
                recoveryKeyIvBase64 = bundle.recoveryKeyIv
            )
        }.getOrElse {
            throw SyncException("That recovery key could not unlock this vault. Check for typos.")
        }

        // Keep bundle.kdfSalt so the user's saved recovery key stays valid after password reset
        val pwdKeysSameSalt = VaultCrypto.derivePasswordKeys(newPassword, bundle.kdfSalt, bundle.kdfIterations)
        val wrappedSameSalt = VaultCrypto.encryptBytes(vaultKey, pwdKeysSameSalt.wrapKey, "vault-key-password")

        val resp = backend.recoverAccount(
            RecoverVaultRequest(
                email = cleanEmail,
                recoveryVerifier = recoveryVerifier,
                newKdfSalt = bundle.kdfSalt,
                newKdfIterations = bundle.kdfIterations,
                newAuthKey = pwdKeysSameSalt.authKeyBase64,
                newEncryptedVaultKey = wrappedSameSalt.ciphertextBase64,
                newVaultKeyIv = wrappedSameSalt.ivBase64
            )
        )

        val meta = AccountVaultMeta(
            userId = resp.userId,
            email = cleanEmail,
            sessionToken = resp.token,
            kdfSalt = bundle.kdfSalt,
            kdfIterations = bundle.kdfIterations,
            encryptedVaultKey = wrappedSameSalt.ciphertextBase64,
            vaultKeyIv = wrappedSameSalt.ivBase64,
            recoveryEncryptedVaultKey = bundle.recoveryEncryptedVaultKey,
            recoveryKeyIv = bundle.recoveryKeyIv
        )
        settingsStore.saveAccountSession(meta)
        settingsStore.setLastSyncTime(0L)
        activeVaultKey = vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = cleanEmail,
            ownerScope = resp.userId
        )
        runCatching { syncNow() }
    }

    suspend fun lockVault() = withContext(Dispatchers.IO) {
        val settings = settingsStore.current()
        val meta = settings.accountMeta ?: return@withContext
        clearActiveKey()
        _lockState.value = VaultLockState.Locked(
            email = meta.email,
            biometricAvailable = settings.biometricEnabled && keyStoreManager.hasBiometricVaultKey()
        )
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val meta = settingsStore.current().accountMeta
        if (meta != null) {
            runCatching { activeSyncBackend().logout(meta.sessionToken) }
            noteDao.deleteAllByScope(meta.userId)
            folderDao.deleteAllByScope(meta.userId)
        }
        clearActiveKey()
        keyStoreManager.clearBiometricVaultKey()
        settingsStore.clearAccountToWelcome()
        _lockState.value = VaultLockState.Onboarding
    }

    private fun clearActiveKey() {
        activeVaultKey?.let { Arrays.fill(it, 0.toByte()) }
        activeVaultKey = null
    }

    private suspend fun migrateLocalVaultToAccount(newScope: String, newVaultKey: ByteArray): Int {
        val localNotes = noteDao.getAllByScope(LOCAL_SCOPE).filter { !it.isDeleted }
        val localFolders = folderDao.getAllByScope(LOCAL_SCOPE).filter { !it.isDeleted }
        if (localNotes.isEmpty() && localFolders.isEmpty()) return 0

        val deviceKey = keyStoreManager.getOrCreateDeviceOnlyKey()
        var migrated = 0

        for (entity in localFolders) {
            val decrypted = runCatching {
                val json = VaultCrypto.decryptString(entity.ciphertext, entity.iv, deviceKey, aadFolder(entity.id))
                vaultJson.decodeFromString<FolderPayload>(json)
            }.getOrNull() ?: continue
            val enc = VaultCrypto.encryptString(vaultJson.encodeToString(decrypted), newVaultKey, aadFolder(entity.id))
            folderDao.upsert(
                EncryptedFolderEntity(
                    id = entity.id,
                    ownerScope = newScope,
                    ciphertext = enc.ciphertextBase64,
                    iv = enc.ivBase64,
                    syncVersion = entity.syncVersion + 1,
                    isDeleted = false,
                    isDirty = true,
                    updatedAt = entity.updatedAt
                )
            )
        }

        for (entity in localNotes) {
            val decrypted = runCatching {
                val json = VaultCrypto.decryptString(entity.ciphertext, entity.iv, deviceKey, aadNote(entity.id))
                vaultJson.decodeFromString<NoteContentPayload>(json)
            }.getOrNull() ?: continue
            val enc = VaultCrypto.encryptString(vaultJson.encodeToString(decrypted), newVaultKey, aadNote(entity.id))
            noteDao.upsert(
                EncryptedNoteEntity(
                    id = entity.id,
                    ownerScope = newScope,
                    ciphertext = enc.ciphertextBase64,
                    iv = enc.ivBase64,
                    syncVersion = entity.syncVersion + 1,
                    isDeleted = false,
                    isDirty = true,
                    updatedAt = entity.updatedAt
                )
            )
            migrated++
        }

        noteDao.deleteAllByScope(LOCAL_SCOPE)
        folderDao.deleteAllByScope(LOCAL_SCOPE)
        return migrated
    }

    fun observeAllNotes(): Flow<List<Note>> = lockState.flatMapLatest { state ->
        if (state !is VaultLockState.Unlocked) {
            flowOf(emptyList())
        } else {
            val key = activeVaultKey ?: return@flatMapLatest flowOf(emptyList())
            noteDao.observeByScope(state.ownerScope).map { entities ->
                entities.mapNotNull { decryptNoteEntity(it, key) }
                    .sortedWith(compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAt })
            }
        }
    }

    fun observeFolders(): Flow<List<Folder>> = lockState.flatMapLatest { state ->
        if (state !is VaultLockState.Unlocked) {
            flowOf(emptyList())
        } else {
            val key = activeVaultKey ?: return@flatMapLatest flowOf(emptyList())
            folderDao.observeByScope(state.ownerScope).map { entities ->
                entities.mapNotNull { decryptFolderEntity(it, key) }
                    .sortedBy { it.name.lowercase() }
            }
        }
    }

    suspend fun getNoteById(id: String): Note? = withContext(Dispatchers.IO) {
        val key = activeVaultKey ?: return@withContext null
        val entity = noteDao.getById(id) ?: return@withContext null
        if (entity.isDeleted) return@withContext null
        decryptNoteEntity(entity, key)
    }

    suspend fun saveNote(note: Note): Note = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked
            ?: error("Vault is locked.")
        val key = activeVaultKey ?: error("Encryption key not unlocked.")
        val now = System.currentTimeMillis()
        val updated = note.copy(
            updatedAt = now,
            syncVersion = note.syncVersion + 1,
            isDirty = true
        )
        val payloadJson = vaultJson.encodeToString(updated.toPayload())
        val enc = VaultCrypto.encryptString(payloadJson, key, aadNote(updated.id))
        noteDao.upsert(
            EncryptedNoteEntity(
                id = updated.id,
                ownerScope = state.ownerScope,
                ciphertext = enc.ciphertextBase64,
                iv = enc.ivBase64,
                syncVersion = updated.syncVersion,
                isDeleted = false,
                isDirty = true,
                updatedAt = now
            )
        )
        updated
    }

    suspend fun deleteNotePermanently(note: Note) = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked ?: return@withContext
        val key = activeVaultKey ?: return@withContext
        if (state.isDeviceOnly) {
            noteDao.hardDelete(note.id)
        } else {
            val now = System.currentTimeMillis()
            val tombstone = VaultCrypto.encryptString("{}", key, aadNote(note.id))
            noteDao.upsert(
                EncryptedNoteEntity(
                    id = note.id,
                    ownerScope = state.ownerScope,
                    ciphertext = tombstone.ciphertextBase64,
                    iv = tombstone.ivBase64,
                    syncVersion = note.syncVersion + 1,
                    isDeleted = true,
                    isDirty = true,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun saveFolder(folder: Folder): Folder = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked ?: error("Vault locked")
        val key = activeVaultKey ?: error("Key unavailable")
        val now = System.currentTimeMillis()
        val updated = folder.copy(
            updatedAt = now,
            syncVersion = folder.syncVersion + 1,
            isDirty = true
        )
        val payload = FolderPayload(
            name = updated.name,
            colorLabel = updated.colorLabel,
            createdAt = updated.createdAt,
            updatedAt = now
        )
        val enc = VaultCrypto.encryptString(vaultJson.encodeToString(payload), key, aadFolder(updated.id))
        folderDao.upsert(
            EncryptedFolderEntity(
                id = updated.id,
                ownerScope = state.ownerScope,
                ciphertext = enc.ciphertextBase64,
                iv = enc.ivBase64,
                syncVersion = updated.syncVersion,
                isDeleted = false,
                isDirty = true,
                updatedAt = now
            )
        )
        updated
    }

    suspend fun deleteFolder(folder: Folder) = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked ?: return@withContext
        val key = activeVaultKey ?: return@withContext
        val now = System.currentTimeMillis()
        val tombstone = VaultCrypto.encryptString("{}", key, aadFolder(folder.id))
        folderDao.upsert(
            EncryptedFolderEntity(
                id = folder.id,
                ownerScope = state.ownerScope,
                ciphertext = tombstone.ciphertextBase64,
                iv = tombstone.ivBase64,
                syncVersion = folder.syncVersion + 1,
                isDeleted = true,
                isDirty = true,
                updatedAt = now
            )
        )
    }

    suspend fun syncNow(): Result<Unit> = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked
            ?: return@withContext Result.failure(SyncException("Unlock your vault to sync."))
        if (state.isDeviceOnly) {
            return@withContext Result.success(Unit)
        }
        val settings = settingsStore.current()
        val meta = settings.accountMeta
            ?: return@withContext Result.failure(SyncException("No cloud account connected."))

        _syncStatus.value = _syncStatus.value.copy(isSyncing = true, error = null)
        try {
            val dirtyNotes = noteDao.getDirtyByScope(state.ownerScope)
            val dirtyFolders = folderDao.getDirtyByScope(state.ownerScope)

            val backend = activeSyncBackend()
            val resp = backend.sync(
                token = meta.sessionToken,
                userId = meta.userId,
                batch = SyncBatchRequest(
                    since = settings.lastSyncTime,
                    notes = dirtyNotes.map {
                        SyncEnvelopeDto(
                            id = it.id,
                            ciphertext = it.ciphertext,
                            iv = it.iv,
                            syncVersion = it.syncVersion,
                            isDeleted = it.isDeleted,
                            updatedAt = it.updatedAt
                        )
                    },
                    folders = dirtyFolders.map {
                        SyncEnvelopeDto(
                            id = it.id,
                            ciphertext = it.ciphertext,
                            iv = it.iv,
                            syncVersion = it.syncVersion,
                            isDeleted = it.isDeleted,
                            updatedAt = it.updatedAt
                        )
                    }
                )
            )

            if (dirtyNotes.isNotEmpty()) {
                noteDao.markSynced(dirtyNotes.map { it.id })
            }
            if (dirtyFolders.isNotEmpty()) {
                folderDao.markSynced(dirtyFolders.map { it.id })
            }

            // Merge remote encrypted envelopes (last-write-wins by updatedAt)
            val localNotesMap = noteDao.getAllByScope(state.ownerScope).associateBy { it.id }
            val mergedNotes = resp.notes.mapNotNull { remote ->
                val local = localNotesMap[remote.id]
                if (local == null || remote.updatedAt >= local.updatedAt) {
                    EncryptedNoteEntity(
                        id = remote.id,
                        ownerScope = state.ownerScope,
                        ciphertext = remote.ciphertext,
                        iv = remote.iv,
                        syncVersion = remote.syncVersion,
                        isDeleted = remote.isDeleted,
                        isDirty = false,
                        updatedAt = remote.updatedAt
                    )
                } else null
            }
            if (mergedNotes.isNotEmpty()) {
                noteDao.upsertAll(mergedNotes)
            }

            val localFoldersMap = folderDao.getAllByScope(state.ownerScope).associateBy { it.id }
            val mergedFolders = resp.folders.mapNotNull { remote ->
                val local = localFoldersMap[remote.id]
                if (local == null || remote.updatedAt >= local.updatedAt) {
                    EncryptedFolderEntity(
                        id = remote.id,
                        ownerScope = state.ownerScope,
                        ciphertext = remote.ciphertext,
                        iv = remote.iv,
                        syncVersion = remote.syncVersion,
                        isDeleted = remote.isDeleted,
                        isDirty = false,
                        updatedAt = remote.updatedAt
                    )
                } else null
            }
            if (mergedFolders.isNotEmpty()) {
                folderDao.upsertAll(mergedFolders)
            }

            settingsStore.setLastSyncTime(resp.serverTime)
            _syncStatus.value = SyncStatus(
                isSyncing = false,
                lastSyncedAt = resp.serverTime,
                error = null
            )
            Result.success(Unit)
        } catch (e: Exception) {
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                error = e.message ?: "Sync failed"
            )
            Result.failure(e)
        }
    }

    private fun decryptNoteEntity(entity: EncryptedNoteEntity, key: ByteArray): Note? =
        runCatching {
            val json = VaultCrypto.decryptString(entity.ciphertext, entity.iv, key, aadNote(entity.id))
            val payload = vaultJson.decodeFromString<NoteContentPayload>(json)
            Note.fromPayload(entity.id, payload, entity.syncVersion, entity.isDirty)
        }.getOrNull()

    private fun decryptFolderEntity(entity: EncryptedFolderEntity, key: ByteArray): Folder? =
        runCatching {
            val json = VaultCrypto.decryptString(entity.ciphertext, entity.iv, key, aadFolder(entity.id))
            val payload = vaultJson.decodeFromString<FolderPayload>(json)
            Folder(
                id = entity.id,
                name = payload.name,
                colorLabel = payload.colorLabel,
                createdAt = payload.createdAt,
                updatedAt = payload.updatedAt,
                syncVersion = entity.syncVersion,
                isDirty = entity.isDirty
            )
        }.getOrNull()

    private fun aadNote(noteId: String) = "betternotes:note:$noteId"
    private fun aadFolder(folderId: String) = "betternotes:folder:$folderId"

    companion object {
        const val LOCAL_SCOPE = "local"
    }
}
