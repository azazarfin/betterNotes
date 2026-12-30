package com.betternotes.app.data.repository

import android.content.Context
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
import com.betternotes.app.domain.model.NoteBlock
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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Arrays
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher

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

private data class CachedNoteEntry(
    val ciphertext: String,
    val iv: String,
    val syncVersion: Long,
    val isDirty: Boolean,
    val note: Note
)

private data class CachedFolderEntry(
    val ciphertext: String,
    val iv: String,
    val syncVersion: Long,
    val isDirty: Boolean,
    val folder: Folder
)

private val vaultJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@OptIn(ExperimentalCoroutinesApi::class)
class VaultRepository(
    private val appContext: Context,
    private val database: BetterNotesDatabase,
    private val settingsStore: SettingsStore,
    private val keyStoreManager: DeviceKeyStoreManager
) {
    private val noteDao = database.noteDao()
    private val folderDao = database.folderDao()

    @Volatile
    private var activeVaultKey: ByteArray? = null

    @Volatile
    private var backgroundedAtMs: Long = 0L

    private val decryptedNoteCache = ConcurrentHashMap<String, CachedNoteEntry>()
    private val decryptedFolderCache = ConcurrentHashMap<String, CachedFolderEntry>()
    private val syncMutex = Mutex()
    private val syncQueuedAgain = AtomicBoolean(false)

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
        // Migrate any legacy plaintext tokens to Keystore-wrapped storage & prune stale exported PDFs
        runCatching { settingsStore.migratePlaintextTokensIfNeeded() }
        pruneStaleExports()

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
                    val hasBioKey = keyStoreManager.hasBiometricVaultKey()
                    if (settings.biometricEnabled && !hasBioKey) {
                        settingsStore.setBiometricEnabled(false)
                    }
                    _lockState.value = VaultLockState.Locked(
                        email = meta.email,
                        biometricAvailable = settings.biometricEnabled && hasBioKey
                    )
                }
            }
        }
    }

    fun onAppBackgrounded() {
        val state = _lockState.value
        if (state is VaultLockState.Unlocked && !state.isDeviceOnly) {
            backgroundedAtMs = System.currentTimeMillis()
        }
    }

    suspend fun onAppForegrounded() {
        val bgAt = backgroundedAtMs
        backgroundedAtMs = 0L
        if (bgAt <= 0L) return
        val state = _lockState.value
        if (state is VaultLockState.Unlocked && !state.isDeviceOnly) {
            if (System.currentTimeMillis() - bgAt >= AUTO_LOCK_TIMEOUT_MS) {
                lockVault()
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
        require(password.length >= VaultCrypto.MIN_NEW_PASSWORD_LENGTH) {
            "Use at least ${VaultCrypto.MIN_NEW_PASSWORD_LENGTH} characters for your password."
        }

        val settings = settingsStore.current()
        val backend = activeSyncBackend()

        // In Supabase mode: derive login authKey with the deterministic email salt so login
        // reproduces the Supabase Auth password, while wrapping the MVK with a SEPARATE random salt!
        val bundle = if (settings.syncBackendType == SyncBackendType.SUPABASE) {
            val authSaltResp = backend.fetchSalt(cleanEmail)
            val safeIters = VaultCrypto.validateServerKdfIterations(authSaltResp.kdfIterations)
            val authPwdKeys = VaultCrypto.derivePasswordKeys(password, authSaltResp.kdfSalt, safeIters)
            val vaultBundle = VaultCrypto.createNewVaultBundle(password, safeIters)
            try {
                vaultBundle.copy(authKeyBase64 = authPwdKeys.authKeyBase64)
            } finally {
                Arrays.fill(authPwdKeys.wrapKey, 0.toByte())
            }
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
            refreshToken = response.refreshToken,
            kdfSalt = bundle.kdfSaltBase64,
            kdfIterations = bundle.kdfIterations,
            encryptedVaultKey = bundle.encryptedVaultKeyBase64,
            vaultKeyIv = bundle.vaultKeyIvBase64,
            recoveryEncryptedVaultKey = bundle.recoveryEncryptedVaultKeyBase64,
            recoveryKeyIv = bundle.recoveryKeyIvBase64
        )
        settingsStore.saveAccountSession(meta)

        val migratedCount = migrateLocalVaultToAccount(newScope = response.userId, newVaultKey = bundle.vaultKey)

        clearDecryptionCaches()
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
        val safeAuthIters = VaultCrypto.validateServerKdfIterations(saltResp.kdfIterations)
        val pwdKeys = VaultCrypto.derivePasswordKeys(password, saltResp.kdfSalt, safeAuthIters)
        val resp = try {
            backend.login(cleanEmail, pwdKeys.authKeyBase64)
        } finally {
            Arrays.fill(pwdKeys.wrapKey, 0.toByte())
        }

        val safeVaultIters = VaultCrypto.validateServerKdfIterations(resp.kdfIterations)
        val vaultKey = runCatching {
            VaultCrypto.unwrapVaultKeyWithPassword(
                password = password,
                saltBase64 = resp.kdfSalt.ifBlank { saltResp.kdfSalt },
                iterations = safeVaultIters,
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
            refreshToken = resp.refreshToken,
            kdfSalt = resp.kdfSalt.ifBlank { saltResp.kdfSalt },
            kdfIterations = safeVaultIters,
            encryptedVaultKey = resp.encryptedVaultKey,
            vaultKeyIv = resp.vaultKeyIv,
            recoveryEncryptedVaultKey = resp.recoveryEncryptedVaultKey,
            recoveryKeyIv = resp.recoveryKeyIv
        )
        settingsStore.saveAccountSession(meta)
        settingsStore.setLastSyncTime(0L)

        val migrated = migrateLocalVaultToAccount(newScope = resp.userId, newVaultKey = vaultKey)
        clearDecryptionCaches()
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
        val safeIters = VaultCrypto.validateServerKdfIterations(meta.kdfIterations)
        val vaultKey = runCatching {
            VaultCrypto.unwrapVaultKeyWithPassword(
                password = password,
                saltBase64 = meta.kdfSalt,
                iterations = safeIters,
                encryptedVaultKeyBase64 = meta.encryptedVaultKey,
                vaultKeyIvBase64 = meta.vaultKeyIv
            )
        }.getOrElse {
            throw SyncException("Incorrect password. Please try again.")
        }
        clearDecryptionCaches()
        activeVaultKey = vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = meta.email,
            ownerScope = meta.userId
        )
        runCatching { syncNow() }
    }

    fun createBiometricEncryptCipher(): Cipher? =
        runCatching { keyStoreManager.createBiometricEncryptCipher() }.getOrNull()

    fun createBiometricDecryptCipher(): Cipher? =
        keyStoreManager.createBiometricDecryptCipher()

    suspend fun unlockAfterBiometricSuccess(authenticatedCipher: Cipher): Boolean = withContext(Dispatchers.IO) {
        val meta = settingsStore.current().accountMeta ?: return@withContext false
        val vaultKey = keyStoreManager.loadBiometricVaultKey(authenticatedCipher) ?: return@withContext false
        clearDecryptionCaches()
        activeVaultKey = vaultKey
        _lockState.value = VaultLockState.Unlocked(
            isDeviceOnly = false,
            email = meta.email,
            ownerScope = meta.userId
        )
        runCatching { syncNow() }
        true
    }

    suspend fun setBiometricUnlock(enabled: Boolean, authenticatedCipher: Cipher? = null) = withContext(Dispatchers.IO) {
        val key = activeVaultKey
        if (enabled && key != null && authenticatedCipher != null) {
            keyStoreManager.saveBiometricVaultKey(key, authenticatedCipher)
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
        require(newPassword.length >= VaultCrypto.MIN_NEW_PASSWORD_LENGTH) {
            "Use at least ${VaultCrypto.MIN_NEW_PASSWORD_LENGTH} characters for your new password."
        }
        val cleanEmail = email.trim().lowercase()
        val backend = activeSyncBackend()
        val bundle = backend.fetchRecoveryBundle(cleanEmail)
        val safeIters = VaultCrypto.validateServerKdfIterations(bundle.kdfIterations)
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
        val pwdKeysSameSalt = VaultCrypto.derivePasswordKeys(newPassword, bundle.kdfSalt, safeIters)
        val wrappedSameSalt = try {
            VaultCrypto.encryptBytes(vaultKey, pwdKeysSameSalt.wrapKey, "vault-key-password")
        } finally {
            Arrays.fill(pwdKeysSameSalt.wrapKey, 0.toByte())
        }

        val resp = backend.recoverAccount(
            RecoverVaultRequest(
                email = cleanEmail,
                recoveryVerifier = recoveryVerifier,
                newKdfSalt = bundle.kdfSalt,
                newKdfIterations = safeIters,
                newAuthKey = pwdKeysSameSalt.authKeyBase64,
                newEncryptedVaultKey = wrappedSameSalt.ciphertextBase64,
                newVaultKeyIv = wrappedSameSalt.ivBase64
            )
        )

        val meta = AccountVaultMeta(
            userId = resp.userId,
            email = cleanEmail,
            sessionToken = resp.token,
            refreshToken = resp.refreshToken,
            kdfSalt = bundle.kdfSalt,
            kdfIterations = safeIters,
            encryptedVaultKey = wrappedSameSalt.ciphertextBase64,
            vaultKeyIv = wrappedSameSalt.ivBase64,
            recoveryEncryptedVaultKey = bundle.recoveryEncryptedVaultKey,
            recoveryKeyIv = bundle.recoveryKeyIv
        )
        settingsStore.saveAccountSession(meta)
        settingsStore.setLastSyncTime(0L)
        clearDecryptionCaches()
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
        // Purge all plaintext local attachments, cached web images, PDFs, and exported PDFs on sign-out
        purgeAllPlaintextMediaDirs()
        settingsStore.clearAccountToWelcome()
        _lockState.value = VaultLockState.Onboarding
    }

    private fun clearDecryptionCaches() {
        decryptedNoteCache.clear()
        decryptedFolderCache.clear()
    }

    private fun clearActiveKey() {
        activeVaultKey?.let { Arrays.fill(it, 0.toByte()) }
        activeVaultKey = null
        clearDecryptionCaches()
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
            noteDao.observeByScope(state.ownerScope)
                .map { entities ->
                    val activeIds = HashSet<String>(entities.size)
                    val notes = entities.mapNotNull { entity ->
                        activeIds.add(entity.id)
                        decryptNoteEntityCached(entity, key)
                    }.sortedWith(compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAt })
                    decryptedNoteCache.keys.retainAll(activeIds)
                    notes
                }
                .flowOn(Dispatchers.Default)
        }
    }

    fun observeFolders(): Flow<List<Folder>> = lockState.flatMapLatest { state ->
        if (state !is VaultLockState.Unlocked) {
            flowOf(emptyList())
        } else {
            val key = activeVaultKey ?: return@flatMapLatest flowOf(emptyList())
            folderDao.observeByScope(state.ownerScope)
                .map { entities ->
                    val activeIds = HashSet<String>(entities.size)
                    val folders = entities.mapNotNull { entity ->
                        activeIds.add(entity.id)
                        decryptFolderEntityCached(entity, key)
                    }.sortedBy { it.name.lowercase() }
                    decryptedFolderCache.keys.retainAll(activeIds)
                    folders
                }
                .flowOn(Dispatchers.Default)
        }
    }

    suspend fun getNoteById(id: String): Note? = withContext(Dispatchers.IO) {
        val key = activeVaultKey ?: return@withContext null
        val entity = noteDao.getById(id) ?: return@withContext null
        if (entity.isDeleted) return@withContext null
        decryptNoteEntityCached(entity, key)
    }

    suspend fun saveNote(note: Note): Note = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked
            ?: error("Vault is locked.")
        val key = activeVaultKey ?: error("Encryption key not unlocked.")
        val now = System.currentTimeMillis()
        // Keep syncVersion strictly monotonic even when editor autosaves repeatedly from the same draft
        val existingVersion = noteDao.getById(note.id)?.syncVersion ?: 0L
        val nextVersion = maxOf(existingVersion, note.syncVersion) + 1L
        val updated = note.copy(
            updatedAt = now,
            syncVersion = nextVersion,
            isDirty = true
        )
        val payloadJson = vaultJson.encodeToString(updated.toPayload())
        val enc = VaultCrypto.encryptString(payloadJson, key, aadNote(updated.id))
        // Pre-populate cache so the immediate Room emission needs zero AES/JSON work for this note
        decryptedNoteCache[updated.id] = CachedNoteEntry(
            ciphertext = enc.ciphertextBase64,
            iv = enc.ivBase64,
            syncVersion = nextVersion,
            isDirty = true,
            note = updated
        )
        noteDao.upsert(
            EncryptedNoteEntity(
                id = updated.id,
                ownerScope = state.ownerScope,
                ciphertext = enc.ciphertextBase64,
                iv = enc.ivBase64,
                syncVersion = nextVersion,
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
        decryptedNoteCache.remove(note.id)

        val existingVersion = noteDao.getById(note.id)?.syncVersion ?: note.syncVersion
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
                    syncVersion = maxOf(existingVersion, note.syncVersion) + 1L,
                    isDeleted = true,
                    isDirty = true,
                    updatedAt = now
                )
            )
        }

        // Remove unreferenced plaintext PDFs & images owned by this deleted note
        deleteUnreferencedAttachments(note)
    }

    suspend fun saveFolder(folder: Folder): Folder = withContext(Dispatchers.IO) {
        val state = _lockState.value as? VaultLockState.Unlocked ?: error("Vault locked")
        val key = activeVaultKey ?: error("Key unavailable")
        val now = System.currentTimeMillis()
        val existingVersion = folderDao.getById(folder.id)?.syncVersion ?: 0L
        val nextVersion = maxOf(existingVersion, folder.syncVersion) + 1L
        val updated = folder.copy(
            updatedAt = now,
            syncVersion = nextVersion,
            isDirty = true
        )
        val payload = FolderPayload(
            name = updated.name,
            colorLabel = updated.colorLabel,
            createdAt = updated.createdAt,
            updatedAt = now
        )
        val enc = VaultCrypto.encryptString(vaultJson.encodeToString(payload), key, aadFolder(updated.id))
        decryptedFolderCache[updated.id] = CachedFolderEntry(
            ciphertext = enc.ciphertextBase64,
            iv = enc.ivBase64,
            syncVersion = nextVersion,
            isDirty = true,
            folder = updated
        )
        folderDao.upsert(
            EncryptedFolderEntity(
                id = updated.id,
                ownerScope = state.ownerScope,
                ciphertext = enc.ciphertextBase64,
                iv = enc.ivBase64,
                syncVersion = nextVersion,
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
        decryptedFolderCache.remove(folder.id)
        val now = System.currentTimeMillis()
        val existingVersion = folderDao.getById(folder.id)?.syncVersion ?: folder.syncVersion
        val tombstone = VaultCrypto.encryptString("{}", key, aadFolder(folder.id))
        folderDao.upsert(
            EncryptedFolderEntity(
                id = folder.id,
                ownerScope = state.ownerScope,
                ciphertext = tombstone.ciphertextBase64,
                iv = tombstone.ivBase64,
                syncVersion = maxOf(existingVersion, folder.syncVersion) + 1L,
                isDeleted = true,
                isDirty = true,
                updatedAt = now
            )
        )
    }

    /**
     * Single-flight encrypted sync: concurrent callers coalesce cleanly instead of spawning
     * overlapping HTTP requests or racing `markSynced` against concurrent edits.
     */
    suspend fun syncNow(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!syncMutex.tryLock()) {
            syncQueuedAgain.set(true)
            return@withContext Result.success(Unit)
        }
        try {
            var lastResult: Result<Unit> = Result.success(Unit)
            do {
                syncQueuedAgain.set(false)
                lastResult = performSingleSyncPass()
            } while (syncQueuedAgain.getAndSet(false) && lastResult.isSuccess)
            lastResult
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun performSingleSyncPass(): Result<Unit> {
        val state = _lockState.value as? VaultLockState.Unlocked
            ?: return Result.failure(SyncException("Unlock your vault to sync."))
        if (state.isDeviceOnly) {
            return Result.success(Unit)
        }
        val settings = settingsStore.current()
        var meta = settings.accountMeta
            ?: return Result.failure(SyncException("No cloud account connected."))

        _syncStatus.value = _syncStatus.value.copy(isSyncing = true, error = null)
        return try {
            val backend = activeSyncBackend()
            var sinceCursor = settings.lastSyncTime
            var pageGuard = 0

            do {
                pageGuard++
                val dirtyNotes = noteDao.getDirtyByScope(state.ownerScope)
                val dirtyFolders = folderDao.getDirtyByScope(state.ownerScope)

                val batch = SyncBatchRequest(
                    since = sinceCursor,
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

                val resp = try {
                    backend.sync(token = meta.sessionToken, userId = meta.userId, batch = batch)
                } catch (e: SyncException) {
                    // Auto-refresh expired JWT (e.g. Supabase 1h access tokens) once on HTTP 401
                    if (e.httpCode == 401 && meta.refreshToken.isNotBlank()) {
                        val refreshed = backend.refreshSession(meta.refreshToken)
                        if (refreshed != null) {
                            settingsStore.updateSessionTokens(refreshed.first, refreshed.second)
                            meta = meta.copy(sessionToken = refreshed.first, refreshToken = refreshed.second)
                            backend.sync(token = meta.sessionToken, userId = meta.userId, batch = batch)
                        } else {
                            throw e
                        }
                    } else {
                        throw e
                    }
                }

                // Only clear isDirty for rows whose syncVersion still matches what was actually uploaded
                for (n in dirtyNotes) {
                    noteDao.markSyncedIfVersion(n.id, n.syncVersion)
                }
                for (f in dirtyFolders) {
                    folderDao.markSyncedIfVersion(f.id, f.syncVersion)
                }

                // Merge remote encrypted envelopes (last-write-wins by updatedAt, skip identical ciphertext)
                if (resp.notes.isNotEmpty()) {
                    val localNotesMap = noteDao.getAllByScope(state.ownerScope).associateBy { it.id }
                    val mergedNotes = resp.notes.mapNotNull { remote ->
                        val local = localNotesMap[remote.id]
                        if (local != null && local.ciphertext == remote.ciphertext && local.iv == remote.iv && local.isDeleted == remote.isDeleted) {
                            null
                        } else if (local == null || remote.updatedAt >= local.updatedAt) {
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
                }

                if (resp.folders.isNotEmpty()) {
                    val localFoldersMap = folderDao.getAllByScope(state.ownerScope).associateBy { it.id }
                    val mergedFolders = resp.folders.mapNotNull { remote ->
                        val local = localFoldersMap[remote.id]
                        if (local != null && local.ciphertext == remote.ciphertext && local.iv == remote.iv && local.isDeleted == remote.isDeleted) {
                            null
                        } else if (local == null || remote.updatedAt >= local.updatedAt) {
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
                }

                sinceCursor = resp.serverTime
                settingsStore.setLastSyncTime(resp.serverTime)
            } while (resp.hasMore && pageGuard < 20)

            _syncStatus.value = SyncStatus(
                isSyncing = false,
                lastSyncedAt = sinceCursor,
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

    private fun decryptNoteEntityCached(entity: EncryptedNoteEntity, key: ByteArray): Note? {
        val cached = decryptedNoteCache[entity.id]
        if (cached != null &&
            cached.ciphertext == entity.ciphertext &&
            cached.iv == entity.iv &&
            cached.syncVersion == entity.syncVersion &&
            cached.isDirty == entity.isDirty
        ) {
            return cached.note
        }
        val decrypted = runCatching {
            val json = VaultCrypto.decryptString(entity.ciphertext, entity.iv, key, aadNote(entity.id))
            val payload = vaultJson.decodeFromString<NoteContentPayload>(json)
            Note.fromPayload(entity.id, payload, entity.syncVersion, entity.isDirty)
        }.getOrNull() ?: return null
        decryptedNoteCache[entity.id] = CachedNoteEntry(
            ciphertext = entity.ciphertext,
            iv = entity.iv,
            syncVersion = entity.syncVersion,
            isDirty = entity.isDirty,
            note = decrypted
        )
        return decrypted
    }

    private fun decryptFolderEntityCached(entity: EncryptedFolderEntity, key: ByteArray): Folder? {
        val cached = decryptedFolderCache[entity.id]
        if (cached != null &&
            cached.ciphertext == entity.ciphertext &&
            cached.iv == entity.iv &&
            cached.syncVersion == entity.syncVersion &&
            cached.isDirty == entity.isDirty
        ) {
            return cached.folder
        }
        val decrypted = runCatching {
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
        }.getOrNull() ?: return null
        decryptedFolderCache[entity.id] = CachedFolderEntry(
            ciphertext = entity.ciphertext,
            iv = entity.iv,
            syncVersion = entity.syncVersion,
            isDirty = entity.isDirty,
            folder = decrypted
        )
        return decrypted
    }

    private fun deleteUnreferencedAttachments(deletedNote: Note) {
        val candidatePaths = buildSet {
            deletedNote.pdfLocalPath?.takeIf { it.isNotBlank() }?.let(::add)
            deletedNote.blocks.filterIsInstance<NoteBlock.Image>()
                .mapNotNull { it.localPath.takeIf(String::isNotBlank) }
                .forEach(::add)
        }
        if (candidatePaths.isEmpty()) return

        val stillReferenced = buildSet {
            for (entry in decryptedNoteCache.values) {
                val other = entry.note
                if (other.id == deletedNote.id) continue
                other.pdfLocalPath?.takeIf { it.isNotBlank() }?.let(::add)
                other.blocks.filterIsInstance<NoteBlock.Image>()
                    .mapNotNull { it.localPath.takeIf(String::isNotBlank) }
                    .forEach(::add)
            }
        }

        val allowedDirs = listOf(
            File(appContext.filesDir, "documents").canonicalFile,
            File(appContext.filesDir, "images").canonicalFile,
            File(appContext.filesDir, "web_images").canonicalFile
        )

        for (rawPath in candidatePaths) {
            if (rawPath in stillReferenced) continue
            runCatching {
                val file = File(rawPath).canonicalFile
                if (allowedDirs.any { dir -> file.path.startsWith(dir.path + File.separator) }) {
                    file.delete()
                }
            }
        }
    }

    private fun purgeAllPlaintextMediaDirs() {
        val dirs = listOf(
            File(appContext.filesDir, "documents"),
            File(appContext.filesDir, "images"),
            File(appContext.filesDir, "web_images"),
            File(appContext.cacheDir, "exports")
        )
        for (dir in dirs) {
            runCatching {
                if (dir.exists()) {
                    dir.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
        }
    }

    private fun pruneStaleExports() {
        runCatching {
            val exportDir = File(appContext.cacheDir, "exports")
            if (!exportDir.exists()) return
            val cutoff = System.currentTimeMillis() - EXPORT_CACHE_TTL_MS
            exportDir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) {
                    f.delete()
                }
            }
        }
    }

    private fun aadNote(noteId: String) = "betternotes:note:$noteId"
    private fun aadFolder(folderId: String) = "betternotes:folder:$folderId"

    companion object {
        const val LOCAL_SCOPE = "local"
        private const val AUTO_LOCK_TIMEOUT_MS = 60_000L
        private const val EXPORT_CACHE_TTL_MS = 60 * 60 * 1000L
    }
}
