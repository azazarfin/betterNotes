package com.betternotes.app.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

private val syncJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Process-wide singleton OkHttpClient for sync traffic so HTTP/2, TLS sessions,
 * connection pool, and dispatcher threads are properly reused across sync batches.
 */
val sharedSyncHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 2, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}

@Serializable
private data class ErrorBody(val error: String? = null, val msg: String? = null, val message: String? = null)

@Serializable
private data class EmailRequest(val email: String)

@Serializable
private data class LoginRequest(val email: String, val authKey: String)

/**
 * Connects to the self-hosted zero-knowledge sync server in /server/server.mjs.
 */
class SelfHostedSyncBackend(
    private val baseUrl: String,
    private val client: OkHttpClient = sharedSyncHttpClient
) : SyncBackend {

    private val cleanBase = baseUrl.trim().trimEnd('/')

    private fun requireConfigured() {
        if (cleanBase.isBlank() || (!cleanBase.startsWith("https://") && !cleanBase.startsWith("http://"))) {
            throw SyncException("Set your sync server URL in Server settings first.")
        }
    }

    override suspend fun healthCheck(): Boolean = withContext(Dispatchers.IO) {
        if (cleanBase.isBlank() || (!cleanBase.startsWith("https://") && !cleanBase.startsWith("http://"))) {
            return@withContext false
        }
        runCatching {
            val req = Request.Builder().url("$cleanBase/api/health").get().build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    override suspend fun register(request: RegisterVaultRequest): AuthSessionResponse =
        postJson("/api/auth/register", syncJson.encodeToString(request), null)

    override suspend fun fetchSalt(email: String): SaltResponse =
        postJson("/api/auth/salt", syncJson.encodeToString(EmailRequest(email)), null)

    override suspend fun login(email: String, authKey: String): AuthSessionResponse =
        postJson("/api/auth/login", syncJson.encodeToString(LoginRequest(email, authKey)), null)

    override suspend fun fetchRecoveryBundle(email: String): RecoveryBundleResponse =
        postJson("/api/auth/recovery-bundle", syncJson.encodeToString(EmailRequest(email)), null)

    override suspend fun recoverAccount(request: RecoverVaultRequest): AuthSessionResponse =
        postJson("/api/auth/recover", syncJson.encodeToString(request), null)

    override suspend fun logout(token: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$cleanBase/api/auth/logout")
                    .header("Authorization", "Bearer $token")
                    .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                client.newCall(req).execute().close()
            }
        }
    }

    override suspend fun sync(token: String, userId: String, batch: SyncBatchRequest): SyncBatchResponse {
        val raw = postRaw("/api/sync", syncJson.encodeToString(batch), token)
        val obj = syncJson.parseToJsonElement(raw).jsonObject
        val serverTime = obj["serverTime"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        val notes = parseEnvelopeList(obj["notes"]?.jsonArray)
        val folders = parseEnvelopeList(obj["folders"]?.jsonArray)
        val hasMore = obj["hasMore"]?.jsonPrimitive?.booleanOrNull ?: false
        return SyncBatchResponse(
            serverTime = serverTime,
            notes = notes,
            folders = folders,
            hasMore = hasMore
        )
    }

    private fun parseEnvelopeList(array: JsonArray?): List<SyncEnvelopeDto> {
        if (array == null) return emptyList()
        return array.mapNotNull { elem ->
            val o = elem.jsonObject
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val ct = o["ciphertext"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val iv = o["iv"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val delPrim = o["isDeleted"]?.jsonPrimitive
            val isDeleted = delPrim?.booleanOrNull ?: ((delPrim?.longOrNull ?: 0L) != 0L)
            SyncEnvelopeDto(
                id = id,
                ciphertext = ct,
                iv = iv,
                syncVersion = o["syncVersion"]?.jsonPrimitive?.longOrNull ?: 1L,
                isDeleted = isDeleted,
                updatedAt = o["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                serverUpdatedAt = o["serverUpdatedAt"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }
    }

    private suspend inline fun <reified T> postJson(path: String, jsonBody: String, token: String?): T {
        val raw = postRaw(path, jsonBody, token)
        return syncJson.decodeFromString(raw)
    }

    private suspend fun postRaw(path: String, jsonBody: String, token: String?): String =
        withContext(Dispatchers.IO) {
            requireConfigured()
            try {
                val builder = Request.Builder()
                    .url("$cleanBase$path")
                    .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                if (!token.isNullOrBlank()) {
                    builder.header("Authorization", "Bearer $token")
                }
                client.newCall(builder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val parsed = runCatching { syncJson.decodeFromString<ErrorBody>(text) }.getOrNull()
                        val msg = parsed?.error ?: parsed?.message ?: parsed?.msg
                            ?: "Couldn't reach sync server (code ${resp.code})."
                        throw SyncException(msg, resp.code)
                    }
                    text
                }
            } catch (e: SyncException) {
                throw e
            } catch (_: IOException) {
                throw SyncException("Could not connect to sync server at $cleanBase. Check your connection or server address.")
            }
        }
}

/**
 * Drop-in zero-knowledge Supabase adapter using Supabase Auth + PostgREST with strict RLS.
 * Notes are still encrypted client-side with AES-256-GCM before upload.
 */
class SupabaseSyncBackend(
    private val projectUrl: String,
    private val anonKey: String,
    private val client: OkHttpClient = sharedSyncHttpClient
) : SyncBackend {

    private val cleanUrl = projectUrl.trim().trimEnd('/')

    private fun requireConfigured() {
        if (cleanUrl.isBlank() || anonKey.isBlank()) {
            throw SyncException("Enter your Supabase Project URL and Anon Key in Settings first.")
        }
        if (!cleanUrl.startsWith("https://")) {
            throw SyncException("Supabase Project URL must use HTTPS.")
        }
    }

    override suspend fun healthCheck(): Boolean = withContext(Dispatchers.IO) {
        if (cleanUrl.isBlank() || anonKey.isBlank() || !cleanUrl.startsWith("https://")) return@withContext false
        runCatching {
            val req = Request.Builder()
                .url("$cleanUrl/auth/v1/health")
                .header("apikey", anonKey)
                .get()
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    override suspend fun register(request: RegisterVaultRequest): AuthSessionResponse =
        withContext(Dispatchers.IO) {
            requireConfigured()
            val authPayload = """{"email":${syncJson.encodeToString(request.email)},"password":${syncJson.encodeToString(request.authKey)}}"""
            val signupRaw = exec(
                Request.Builder()
                    .url("$cleanUrl/auth/v1/signup")
                    .header("apikey", anonKey)
                    .post(authPayload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            )
            val root = syncJson.parseToJsonElement(signupRaw).jsonObject
            val token = root["access_token"]?.jsonPrimitive?.contentOrNull
                ?: throw SyncException("Account created. Please confirm your email in Supabase or disable email confirmation for instant sign-in.")
            val refreshToken = root["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val userId = root["user"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                ?: throw SyncException("Could not read Supabase user id.")

            val vaultRow = """{
                "user_id":${syncJson.encodeToString(userId)},
                "kdf_salt":${syncJson.encodeToString(request.kdfSalt)},
                "kdf_iterations":${request.kdfIterations},
                "encrypted_vault_key":${syncJson.encodeToString(request.encryptedVaultKey)},
                "vault_key_iv":${syncJson.encodeToString(request.vaultKeyIv)},
                "recovery_encrypted_vault_key":${syncJson.encodeToString(request.recoveryEncryptedVaultKey)},
                "recovery_key_iv":${syncJson.encodeToString(request.recoveryKeyIv)}
            }"""
            exec(
                Request.Builder()
                    .url("$cleanUrl/rest/v1/user_vaults")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .header("Prefer", "resolution=merge-duplicates")
                    .post(vaultRow.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            )
            AuthSessionResponse(
                token = token,
                refreshToken = refreshToken,
                userId = userId,
                email = request.email,
                kdfSalt = request.kdfSalt,
                kdfIterations = request.kdfIterations,
                encryptedVaultKey = request.encryptedVaultKey,
                vaultKeyIv = request.vaultKeyIv,
                recoveryEncryptedVaultKey = request.recoveryEncryptedVaultKey,
                recoveryKeyIv = request.recoveryKeyIv
            )
        }

    override suspend fun fetchSalt(email: String): SaltResponse {
        // Deterministic domain-separated salt ONLY for deriving the Supabase Auth login password.
        // Vault key wrapping uses a separate random per-user kdf_salt stored in user_vaults under RLS.
        val deterministicSalt = java.util.Base64.getEncoder().encodeToString(
            java.security.MessageDigest.getInstance("SHA-256")
                .digest("betternotes-supabase-salt:${email.trim().lowercase()}".toByteArray())
                .copyOf(16)
        )
        return SaltResponse(kdfSalt = deterministicSalt, kdfIterations = 310_000)
    }

    override suspend fun login(email: String, authKey: String): AuthSessionResponse =
        withContext(Dispatchers.IO) {
            requireConfigured()
            val payload = """{"email":${syncJson.encodeToString(email)},"password":${syncJson.encodeToString(authKey)}}"""
            val raw = exec(
                Request.Builder()
                    .url("$cleanUrl/auth/v1/token?grant_type=password")
                    .header("apikey", anonKey)
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            )
            val root = syncJson.parseToJsonElement(raw).jsonObject
            val token = root["access_token"]?.jsonPrimitive?.contentOrNull
                ?: throw SyncException("Incorrect email or password.")
            val refreshToken = root["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val userId = root["user"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                ?: throw SyncException("Could not load account profile.")
            val encodedUid = URLEncoder.encode(userId, StandardCharsets.UTF_8.name())

            val vaultRaw = exec(
                Request.Builder()
                    .url("$cleanUrl/rest/v1/user_vaults?user_id=eq.$encodedUid&select=*")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            )
            val arr = syncJson.parseToJsonElement(vaultRaw).jsonArray
            val row = arr.firstOrNull()?.jsonObject
                ?: throw SyncException("Vault metadata not found for this Supabase account.")

            AuthSessionResponse(
                token = token,
                refreshToken = refreshToken,
                userId = userId,
                email = email,
                kdfSalt = row["kdf_salt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                kdfIterations = row["kdf_iterations"]?.jsonPrimitive?.longOrNull?.toInt() ?: 310_000,
                encryptedVaultKey = row["encrypted_vault_key"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                vaultKeyIv = row["vault_key_iv"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                recoveryEncryptedVaultKey = row["recovery_encrypted_vault_key"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                recoveryKeyIv = row["recovery_key_iv"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }

    override suspend fun refreshSession(refreshToken: String): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            if (refreshToken.isBlank()) return@withContext null
            requireConfigured()
            runCatching {
                val payload = """{"refresh_token":${syncJson.encodeToString(refreshToken)}}"""
                val raw = exec(
                    Request.Builder()
                        .url("$cleanUrl/auth/v1/token?grant_type=refresh_token")
                        .header("apikey", anonKey)
                        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                )
                val root = syncJson.parseToJsonElement(raw).jsonObject
                val newAccess = root["access_token"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val newRefresh = root["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken
                newAccess to newRefresh
            }.getOrNull()
        }

    override suspend fun fetchRecoveryBundle(email: String): RecoveryBundleResponse {
        throw SyncException("For Supabase accounts, reset your login through Supabase Auth or switch to the built-in sync server.")
    }

    override suspend fun recoverAccount(request: RecoverVaultRequest): AuthSessionResponse {
        throw SyncException("Password recovery via recovery key is handled by the built-in zero-knowledge server.")
    }

    override suspend fun logout(token: String) {
        withContext(Dispatchers.IO) {
            if (cleanUrl.isBlank() || anonKey.isBlank()) return@withContext
            runCatching {
                exec(
                    Request.Builder()
                        .url("$cleanUrl/auth/v1/logout")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                )
            }
        }
    }

    override suspend fun sync(token: String, userId: String, batch: SyncBatchRequest): SyncBatchResponse =
        withContext(Dispatchers.IO) {
            requireConfigured()
            val now = System.currentTimeMillis()
            val encodedUid = URLEncoder.encode(userId, StandardCharsets.UTF_8.name())
            val uploadedNoteIds = batch.notes.map { it.id }.toSet()
            val uploadedFolderIds = batch.folders.map { it.id }.toSet()

            if (batch.notes.isNotEmpty()) {
                val rows = batch.notes.joinToString(",", "[", "]") { n ->
                    """{"id":${syncJson.encodeToString(n.id)},"user_id":${syncJson.encodeToString(userId)},"ciphertext":${syncJson.encodeToString(n.ciphertext)},"iv":${syncJson.encodeToString(n.iv)},"sync_version":${n.syncVersion},"is_deleted":${n.isDeleted},"updated_at":${n.updatedAt},"server_updated_at":$now}"""
                }
                exec(
                    Request.Builder()
                        .url("$cleanUrl/rest/v1/encrypted_notes?on_conflict=id,user_id")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .header("Prefer", "resolution=merge-duplicates")
                        .post(rows.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                )
            }
            if (batch.folders.isNotEmpty()) {
                val rows = batch.folders.joinToString(",", "[", "]") { f ->
                    """{"id":${syncJson.encodeToString(f.id)},"user_id":${syncJson.encodeToString(userId)},"ciphertext":${syncJson.encodeToString(f.ciphertext)},"iv":${syncJson.encodeToString(f.iv)},"sync_version":${f.syncVersion},"is_deleted":${f.isDeleted},"updated_at":${f.updatedAt},"server_updated_at":$now}"""
                }
                exec(
                    Request.Builder()
                        .url("$cleanUrl/rest/v1/encrypted_folders?on_conflict=id,user_id")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .header("Prefer", "resolution=merge-duplicates")
                        .post(rows.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                )
            }

            val notesRaw = exec(
                Request.Builder()
                    .url("$cleanUrl/rest/v1/encrypted_notes?user_id=eq.$encodedUid&server_updated_at=gt.${batch.since}&order=server_updated_at.asc&limit=500")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            )
            val foldersRaw = exec(
                Request.Builder()
                    .url("$cleanUrl/rest/v1/encrypted_folders?user_id=eq.$encodedUid&server_updated_at=gt.${batch.since}&order=server_updated_at.asc&limit=500")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            )

            // Filter out unmodified echoes of records we just pushed in this batch
            val fetchedNotes = parsePostgrestRows(notesRaw).filterNot {
                it.id in uploadedNoteIds && it.serverUpdatedAt == now
            }
            val fetchedFolders = parsePostgrestRows(foldersRaw).filterNot {
                it.id in uploadedFolderIds && it.serverUpdatedAt == now
            }

            SyncBatchResponse(
                serverTime = now,
                notes = fetchedNotes,
                folders = fetchedFolders,
                hasMore = false
            )
        }

    private fun parsePostgrestRows(raw: String): List<SyncEnvelopeDto> {
        val arr = syncJson.parseToJsonElement(raw).jsonArray
        return arr.mapNotNull { elem ->
            val o: JsonObject = elem.jsonObject
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val ct = o["ciphertext"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val iv = o["iv"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            SyncEnvelopeDto(
                id = id,
                ciphertext = ct,
                iv = iv,
                syncVersion = o["sync_version"]?.jsonPrimitive?.longOrNull ?: 1L,
                isDeleted = o["is_deleted"]?.jsonPrimitive?.booleanOrNull ?: false,
                updatedAt = o["updated_at"]?.jsonPrimitive?.longOrNull ?: 0L,
                serverUpdatedAt = o["server_updated_at"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }
    }

    private fun exec(request: Request): String {
        try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val parsed = runCatching { syncJson.decodeFromString<ErrorBody>(text) }.getOrNull()
                    val msg = parsed?.msg ?: parsed?.message ?: parsed?.error
                        ?: "Supabase request failed (code ${resp.code})."
                    throw SyncException(msg, resp.code)
                }
                return text
            }
        } catch (e: SyncException) {
            throw e
        } catch (_: IOException) {
            throw SyncException("Could not reach Supabase at $cleanUrl. Check your internet connection.")
        }
    }
}
