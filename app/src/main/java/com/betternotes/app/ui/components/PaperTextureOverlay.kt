package com.betternotes.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Cached procedural cotton-paper grain & fine organic fiber tile.
 * Built asynchronously off the Main thread once per theme mode (256x256 seamless tile)
 * so first note open stays jank-free and scrolling stays 60–120fps.
 */
private object PaperTextureTileCache {
    @Volatile
    private var lightTile: ImageBitmap? = null

    @Volatile
    private var darkTile: ImageBitmap? = null

    fun cachedTileFor(isDark: Boolean): ImageBitmap? = if (isDark) darkTile else lightTile

    suspend fun getOrBuildTile(isDark: Boolean): ImageBitmap {
        cachedTileFor(isDark)?.let { return it }
        return withContext(Dispatchers.Default) {
            cachedTileFor(isDark)?.let { return@withContext it }
            buildTile(isDark).also { built ->
                if (isDark) darkTile = built else lightTile = built
            }
        }
    }

    private fun buildTile(isDark: Boolean): ImageBitmap {
        val size = 256
        val bmp = createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val rng = Random(if (isDark) 42071 else 13379)

        val warmDarkRgb = if (isDark) Triple(235, 220, 198) else Triple(118, 92, 62)
        val warmLightRgb = if (isDark) Triple(16, 13, 10) else Triple(255, 250, 240)

        for (i in pixels.indices) {
            val v = rng.nextFloat()
            pixels[i] = when {
                v < 0.28f -> {
                    val alpha = ((0.28f - v) * 90f).toInt().coerceIn(4, 24)
                    AndroidColor.argb(alpha, warmDarkRgb.first, warmDarkRgb.second, warmDarkRgb.third)
                }
                v > 0.78f -> {
                    val alpha = ((v - 0.78f) * 85f).toInt().coerceIn(4, 20)
                    AndroidColor.argb(alpha, warmLightRgb.first, warmLightRgb.second, warmLightRgb.third)
                }
                else -> AndroidColor.TRANSPARENT
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)

        val canvas = AndroidCanvas(bmp)
        val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        val fiberCount = 110
        for (f in 0 until fiberCount) {
            val x = rng.nextFloat() * size
            val y = rng.nextFloat() * size
            val length = 6f + rng.nextFloat() * 18f
            val angle = rng.nextFloat() * Math.PI * 2.0
            val dx = (kotlin.math.cos(angle) * length).toFloat()
            val dy = (kotlin.math.sin(angle) * length).toFloat()

            val isHighlightFiber = rng.nextFloat() > 0.65f
            val alpha = if (isDark) {
                if (isHighlightFiber) 12 else 18
            } else {
                if (isHighlightFiber) 22 else 18
            }
            val rgb = if (isHighlightFiber) warmLightRgb else warmDarkRgb
            fiberPaint.color = AndroidColor.argb(alpha, rgb.first, rgb.second, rgb.third)
            fiberPaint.strokeWidth = 0.6f + rng.nextFloat() * 0.7f

            for (ox in -1..1) {
                for (oy in -1..1) {
                    val sx = x + ox * size
                    val sy = y + oy * size
                    if (sx + length >= 0 && sx - length <= size && sy + length >= 0 && sy - length <= size) {
                        canvas.drawLine(sx, sy, sx + dx, sy + dy, fiberPaint)
                    }
                }
            }
        }

        return bmp.asImageBitmap()
    }
}

/**
 * Renders a subtle, tactile paper texture overlay behind the note reading canvas.
 */
@Composable
fun PaperTextureOverlay(
    enabled: Boolean,
    intensity: Float,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled || intensity <= 0.01f) return

    val tile by produceState(initialValue = PaperTextureTileCache.cachedTileFor(isDark), key1 = isDark) {
        if (value == null) {
            value = PaperTextureTileCache.getOrBuildTile(isDark)
        }
    }
    val readyTile = tile ?: return

    val brush = remember(readyTile) {
        ShaderBrush(ImageShader(readyTile, TileMode.Repeated, TileMode.Repeated))
    }

    val resolvedAlpha = (intensity.coerceIn(0f, 1f) * if (isDark) 0.55f else 0.92f)

    Canvas(modifier = modifier) {
        drawRect(brush = brush, alpha = resolvedAlpha)
    }
}
