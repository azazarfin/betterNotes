package com.betternotes.app.domain.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.betternotes.app.domain.model.NoteBlock
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Downloads remote web images referenced in pasted AI notes or Markdown files
 * and caches them locally inside app-private storage so notes remain fast and
 * readable offline even if upstream CDN URLs later expire.
 */
class WebImageDownloader(private val context: Context) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val cacheDir: File
        get() = File(context.filesDir, "web_images").apply { mkdirs() }

    fun findCachedFile(url: String): File? {
        val hash = sha256Prefix(url)
        val dir = cacheDir
        for (ext in SUPPORTED_EXTS) {
            val candidate = File(dir, "$hash.$ext")
            if (candidate.exists() && candidate.length() > 0L) {
                return candidate
            }
        }
        return null
    }

    suspend fun downloadToLocalFile(url: String): Result<String> = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) &&
            !trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return@withContext Result.failure(IllegalArgumentException("Unsupported image link"))
        }

        findCachedFile(trimmed)?.let { cached ->
            return@withContext Result.success(cached.absolutePath)
        }

        runCatching {
            val request = Request.Builder()
                .url(trimmed)
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            val bytes = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Could not load image (HTTP ${response.code})")
                }
                val body = response.body ?: error("Empty image response")
                readBytesWithLimit(body.byteStream(), MAX_IMAGE_BYTES)
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                error("Link did not return a readable image")
            }

            val mime = bounds.outMimeType.orEmpty().lowercase()
            val hash = sha256Prefix(trimmed)
            val dir = cacheDir

            val needsResize = maxOf(bounds.outWidth, bounds.outHeight) > MAX_EDGE_PX ||
                bytes.size > RECOMPRESS_THRESHOLD_BYTES

            if (!needsResize) {
                val ext = when {
                    mime.contains("png") -> "png"
                    mime.contains("webp") -> "webp"
                    else -> "jpg"
                }
                val target = File(dir, "$hash.$ext")
                writeAtomically(target, bytes)
                target.absolutePath
            } else {
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
                }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                    ?: error("Could not decode image")
                try {
                    val preservePng = mime.contains("png") && decoded.hasAlpha()
                    val ext = if (preservePng) "png" else "jpg"
                    val format = if (preservePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    val quality = if (preservePng) 100 else 86
                    val out = ByteArrayOutputStream()
                    decoded.compress(format, quality, out)
                    val target = File(dir, "$hash.$ext")
                    writeAtomically(target, out.toByteArray())
                    target.absolutePath
                } finally {
                    decoded.recycle()
                }
            }
        }
    }

    suspend fun downloadMissingImages(
        blocks: List<NoteBlock>,
        maxConcurrency: Int = 4,
        onImageLoaded: (blockId: String, localPath: String) -> Unit,
        onImageFailed: (blockId: String, errorMessage: String) -> Unit
    ) = coroutineScope {
        val pending = blocks.filterIsInstance<NoteBlock.Image>().filter { img ->
            img.isWebImage && (img.localPath.isBlank() || !File(img.localPath).exists())
        }
        if (pending.isEmpty()) return@coroutineScope

        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 6))
        val inFlightByUrl = mutableMapOf<String, Deferred<Result<String>>>()

        val jobs = pending.map { img ->
            val url = img.remoteUrl.trim()
            val deferred = inFlightByUrl.getOrPut(url) {
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        downloadToLocalFile(url)
                    }
                }
            }
            async(Dispatchers.Main.immediate) {
                val result = deferred.await()
                result.onSuccess { localPath ->
                    onImageLoaded(img.id, localPath)
                }.onFailure { err ->
                    onImageFailed(img.id, err.message ?: "Couldn't load image")
                }
            }
        }
        jobs.awaitAll()
    }

    private fun readBytesWithLimit(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(16 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                error("Image is too large to download")
            }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun writeAtomically(target: File, data: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(target)) {
            target.writeBytes(data)
            tmp.delete()
        }
    }

    private fun computeSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (maxOf(w, h) > maxEdge * 2) {
            sample *= 2
            w /= 2
            h /= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun sha256Prefix(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
        private const val MAX_EDGE_PX = 1600
        private const val RECOMPRESS_THRESHOLD_BYTES = 900 * 1024
        private val SUPPORTED_EXTS = listOf("jpg", "png", "webp")
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) BetterNotes/1.0 Mobile Safari/537.36"
    }
}
