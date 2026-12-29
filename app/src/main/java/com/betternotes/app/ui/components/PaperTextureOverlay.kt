package com.betternotes.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.random.Random

/**
 * Cached procedural cotton-paper grain & fine organic fiber tile.
 * Generated once deterministically (256x256 seamless tile) so scrolling stays 60–120fps with zero asset bloat.
 */
private object PaperTextureTileCache {
    @Volatile
    private var lightTile: androidx.compose.ui.graphics.ImageBitmap? = null

    @Volatile
    private var darkTile: androidx.compose.ui.graphics.ImageBitmap? = null

    fun tileFor(isDark: Boolean): androidx.compose.ui.graphics.ImageBitmap {
        if (isDark) {
            darkTile?.let { return it }
            return buildTile(isDark = true).also { darkTile = it }
        } else {
            lightTile?.let { return it }
            return buildTile(isDark = false).also { lightTile = it }
        }
    }

    private fun buildTile(isDark: Boolean): androidx.compose.ui.graphics.ImageBitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val rng = Random(if (isDark) 42071 else 13379)

        // Subtle fine mineral & pulp speckle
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

        // Delicate cotton paper micro-fibers (wrapped across tile edges for seamless tiling)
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

            // Draw with wraparound offsets so edges tile invisibly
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
 * Intensity ranges from 0f (completely off) to 1f (rich handmade paper tooth).
 */
@Composable
fun PaperTextureOverlay(
    enabled: Boolean,
    intensity: Float,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled || intensity <= 0.01f) return

    val brush = remember(isDark) {
        val tile = PaperTextureTileCache.tileFor(isDark)
        ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
    }

    // Scale opacity tastefully so even at 100% it remains calm and effortless to read
    val resolvedAlpha = (intensity.coerceIn(0f, 1f) * if (isDark) 0.55f else 0.92f)

    Canvas(modifier = modifier) {
        drawRect(brush = brush, alpha = resolvedAlpha)
    }
}
