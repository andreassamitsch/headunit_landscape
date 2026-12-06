package com.metrolist.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.roundToInt

internal data class VehicleBackdropBitmaps(val background: ImageBitmap, val glass: ImageBitmap)

/**
 * Software blur on small artwork bitmaps: Android RenderEffect/Modifier.blur
 * is not available on all FYT head units. The cover and foreground are never blurred.
 * Decode only on artwork changes, recalculate off the UI thread on settings/size changes.
 */
@Composable
internal fun rememberVehicleBackdrop(
    artwork: String?, root: IntSize, density: Float, backgroundDp: Int, glassDp: Int,
): VehicleBackdropBitmaps? {
    val context = LocalContext.current
    val original by produceState<Bitmap?>(null, artwork, context) {
        if (artwork.isNullOrBlank()) {
            value = null
            return@produceState
        }
        try {
            val result = SingletonImageLoader.get(context).execute(
                ImageRequest.Builder(context).data(artwork).size(384, 384).allowHardware(false).build(),
            ) as? SuccessResult
            value = result?.image?.toBitmap()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Timber.w(e, "Vehicle backdrop decode failed"); value = null }
    }
    val images by produceState<VehicleBackdropBitmaps?>(null, original, root, density, backgroundDp, glassDp) {
        val bitmap = original
        if (bitmap == null || root.width <= 0 || root.height <= 0) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            val width = bitmap.width
            val height = bitmap.height
            val source = IntArray(width * height)
            bitmap.getPixels(source, 0, width, 0, 0, width, height)
            val scale = maxOf(root.width.toFloat() / width, root.height.toFloat() / height)
            fun radius(dp: Int): Int = if (dp <= 0) 0 else (dp * density / scale / 1.7f).roundToInt().coerceIn(1, 128)
            val bg = blurVehicleArgb(source, width, height, radius(backgroundDp)) { ensureActive() }
            val glass = if (glassDp <= 0) bg else blurVehicleArgb(bg, width, height, radius(glassDp)) { ensureActive() }
            fun image(pixels: IntArray) = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
            val background = image(bg)
            VehicleBackdropBitmaps(background, if (glass === bg) background else image(glass))
        }
    }
    return images
}

/** Three separable box passes approximate a Gaussian at O(pixel count), independent of radius. */
internal fun blurVehicleArgb(source: IntArray, width: Int, height: Int, radius: Int, check: () -> Unit = {}): IntArray {
    require(width > 0 && height > 0 && source.size == width * height)
    if (radius <= 0) return source
    val r = radius.coerceAtMost(128)
    val divisor = 2 * r + 1
    val a = source.copyOf()
    val b = IntArray(source.size)
    fun pass(input: IntArray, output: IntArray, horizontal: Boolean) {
        val length = if (horizontal) width else height
        val lines = if (horizontal) height else width
        val stride = if (horizontal) 1 else width
        for (line in 0 until lines) {
            if (line % 32 == 0) check()
            val base = if (horizontal) line * width else line
            fun sample(index: Int) = input[base + index.coerceIn(0, length - 1) * stride]
            var alpha = 0; var red = 0; var green = 0; var blue = 0
            fun add(pixel: Int, sign: Int) {
                alpha += (pixel ushr 24) * sign
                red += ((pixel ushr 16) and 255) * sign
                green += ((pixel ushr 8) and 255) * sign
                blue += (pixel and 255) * sign
            }
            for (i in -r..r) add(sample(i), 1)
            for (i in 0 until length) {
                output[base + i * stride] = ((alpha / divisor) shl 24) or ((red / divisor) shl 16) or
                    ((green / divisor) shl 8) or (blue / divisor)
                add(sample(i - r), -1)
                add(sample(i + r + 1), 1)
            }
        }
    }
    repeat(3) { pass(a, b, true); pass(b, a, false) }
    return a
}

/** Both canvases sample the same full-screen crop; the right pane adds only its own blur/tint. */
@Composable
internal fun VehicleBackdropCanvas(
    bitmap: ImageBitmap?, rootSize: IntSize, origin: Offset, base: Color, scrim: Int, modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        drawRect(base)
        val rootWidth = rootSize.width.toFloat().takeIf { it > 0 } ?: size.width
        val rootHeight = rootSize.height.toFloat().takeIf { it > 0 } ?: size.height
        clipRect {
            if (bitmap != null) {
                val scale = maxOf(rootWidth / bitmap.width, rootHeight / bitmap.height)
                val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                drawImage(bitmap, dstOffset = IntOffset(
                    ((rootWidth - width) / 2f - origin.x).roundToInt(),
                    ((rootHeight - height) / 2f - origin.y).roundToInt(),
                ), dstSize = IntSize(width, height), filterQuality = FilterQuality.Medium)
            }
            val bottom = 0.48f + scrim.coerceIn(0, 100) / 100f * 0.44f
            drawRect(Brush.verticalGradient(
                colorStops = arrayOf(0f to Color.Black.copy(alpha = 0.48f),
                    0.55f to Color.Black.copy(alpha = 0.50f), 1f to Color.Black.copy(alpha = bottom)),
                startY = -origin.y, endY = rootHeight - origin.y,
            ))
        }
    }
}
