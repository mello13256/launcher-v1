package com.hexa.launcher.widgets

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.core.graphics.scale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A small, pre-blurred copy of what is behind the home screen. Widgets draw the matching crop of it
 * behind themselves, scaled up, which gives a frosted-glass look on every Android version without
 * blurring anything per frame.
 */
object Backdrop {

    /** Width of the working copy: small enough to blur in a few ms. */
    private const val WIDTH = 160

    /**
     * The system wallpaper, when Android lets the launcher read it (it usually does not from
     * Android 13 on, and then widgets fall back to tinted glass).
     */
    suspend fun systemWallpaper(context: Context, io: CoroutineDispatcher): Bitmap? = withContext(io) {
        try {
            val d: Drawable = WallpaperManager.getInstance(context).drawable ?: return@withContext null
            render(d)
        } catch (e: Throwable) {
            null
        }
    }

    private fun render(d: Drawable): Bitmap? {
        val iw = d.intrinsicWidth
        val ih = d.intrinsicHeight
        if (iw <= 0 || ih <= 0) return null
        val h = (WIDTH * ih.toFloat() / iw).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(WIDTH, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, WIDTH, h)
        d.draw(Canvas(bmp))
        return bmp
    }

    /** Downscales [source] and blurs it with a radius of [radiusPx] screen pixels. */
    suspend fun blurred(source: Bitmap, screenWidth: Int, radiusPx: Float, io: CoroutineDispatcher): Bitmap = withContext(io) {
        val small = if (source.width > WIDTH) source.scale(WIDTH, max(1, (WIDTH * source.height.toFloat() / source.width).roundToInt())) else source.copy(Bitmap.Config.ARGB_8888, true)
        val r = (radiusPx * small.width / max(1, screenWidth)).roundToInt().coerceIn(1, 24)
        boxBlur(small, r)
        small
    }

    /** Three box-blur passes approximate a Gaussian blur. */
    private fun boxBlur(bmp: Bitmap, radius: Int) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        repeat(3) {
            pass(px, tmp, w, h, radius, horizontal = true)
            pass(tmp, px, w, h, radius, horizontal = false)
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val div = 2 * r + 1
        for (line in 0 until lines) {
            var a = 0; var rr = 0; var g = 0; var b = 0
            fun idx(i: Int) = if (horizontal) line * w + i.coerceIn(0, len - 1) else i.coerceIn(0, len - 1) * w + line
            for (i in -r..r) {
                val c = src[idx(i)]
                a += c ushr 24; rr += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (b / div)
                val out = src[idx(i - r)]
                val inn = src[idx(i + r + 1)]
                a += (inn ushr 24) - (out ushr 24)
                rr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }
}
