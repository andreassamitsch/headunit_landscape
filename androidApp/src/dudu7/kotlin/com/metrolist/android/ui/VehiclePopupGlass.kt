package com.metrolist.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import timber.log.Timber

/** Scope is the Android Dudu7 scaffold only, never the shared upstream theme. */
internal data class VehiclePopupGlass(val host: Window?, val blurDp: Int, val tint: Color)
internal val LocalVehiclePopupGlass = staticCompositionLocalOf<VehiclePopupGlass?> { null }

internal fun Context.vehicleHostWindow(): Window? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current.window
        val next = current.baseContext
        if (next === current) break
        current = next
    }
    return (current as? Activity)?.window
}

private data class HostSnapshot(val image: ImageBitmap, val origin: Offset, val size: IntSize)

/**
 * PixelCopy reads the activity's own surface, not the separate dialog/popup
 * window. Keep this transient and bounded; no screen recording or disk I/O.
 * One snapshot per opening/radius; rendering never waits for the copy.
 */
private suspend fun captureHost(window: Window, radiusPx: Float): HostSnapshot? {
    val decor = window.decorView
    val width = decor.width
    val height = decor.height
    if (width <= 0 || height <= 0) return null
    val location = IntArray(2)
    decor.getLocationOnScreen(location)
    val ratio = minOf(1f, 640f / maxOf(width, height))
    val w = (width * ratio).roundToInt().coerceAtLeast(1)
    val h = (height * ratio).roundToInt().coerceAtLeast(1)
    val source = withTimeoutOrNull(1500L) {
        suspendCancellableCoroutine<Bitmap?> { continuation ->
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(window, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS && continuation.isActive) {
                        continuation.resume(bitmap) { _, value, _ -> value?.recycle() }
                    } else {
                        bitmap.recycle()
                        if (continuation.isActive) continuation.resume(null)
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (e: Exception) {
                bitmap.recycle()
                Timber.w(e, "Dudu7 popup snapshot unavailable")
                if (continuation.isActive) continuation.resume(null)
            }
        }
    } ?: return null
    return try {
        withContext(Dispatchers.Default) {
            val pixels = IntArray(w * h)
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            val radius = (radiusPx * ratio / 1.7f).roundToInt().coerceIn(1, 128)
            val softened = blurVehicleArgb(pixels, w, h, radius) { ensureActive() }
            HostSnapshot(Bitmap.createBitmap(softened, w, h, Bitmap.Config.ARGB_8888).asImageBitmap(),
                Offset(location[0].toFloat(), location[1].toFloat()), IntSize(width, height))
        }
    } finally { source.recycle() }
}

@Composable
internal fun popupBackdrop(glass: VehiclePopupGlass, shape: Shape): Modifier {
    val density = LocalDensity.current.density
    val snapshot by produceState<HostSnapshot?>(null, glass.host, glass.blurDp, density) {
        value = null
        try {
            glass.host?.let { value = captureHost(it, glass.blurDp * density) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not render Dudu7 popup blur")
        }
        if (value != null) {
            android.util.Log.d("Dudu7PopupGlass", "Snapshot ready; blurDp=" + glass.blurDp)
        } else {
            android.util.Log.w("Dudu7PopupGlass", "Snapshot unavailable; readable fallback")
        }
    }
    val drawn = remember(snapshot) { java.util.concurrent.atomic.AtomicBoolean(false) }
    var position by remember { mutableStateOf(Offset.Unspecified) }
    return Modifier.onGloballyPositioned { position = it.positionOnScreen() }
        .clip(shape).drawBehind {
            val sample = snapshot
            if (sample != null && position != Offset.Unspecified && position.x.isFinite() && position.y.isFinite()) {
                drawImage(sample.image, dstOffset = IntOffset(
                    (sample.origin.x - position.x).roundToInt(),
                    (sample.origin.y - position.y).roundToInt()),
                    dstSize = sample.size, filterQuality = FilterQuality.Medium)
                // Keep foreground legible over light covers/controls.
                // Preserve a contrast floor even when the user selects zero tint.
                // The lightest possible backdrop is limited to 40% sRGB before the dark tint.
                drawRect(Color.Black.copy(alpha = 0.60f + 0.02f * glass.tint.alpha))
                drawRect(glass.tint)
                if (drawn.compareAndSet(false, true)) {
                    android.util.Log.d("Dudu7PopupGlass", "Backdrop drawn; blurDp=" + glass.blurDp)
                }
            } else {
                // PixelCopy failure is not a successful blur. Readable fallback.
                drawRect(glass.tint.copy(alpha = maxOf(0.9f, glass.tint.alpha)))
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VehicleGlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    dismissButton: @Composable (() -> Unit)? = null,
) {
    val glass = LocalVehiclePopupGlass.current
    val shape = RoundedCornerShape(28.dp)
    if (glass == null || glass.blurDp <= 0) {
        AlertDialog(onDismissRequest = onDismissRequest, confirmButton = confirmButton,
            dismissButton = dismissButton, title = title, text = text)
        return
    }
    val backdrop = popupBackdrop(glass, shape)
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        title = title, text = text,
        modifier = backdrop, shape = shape,
        containerColor = Color.Transparent,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        tonalElevation = 0.dp,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VehicleGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = LocalVehiclePopupGlass.current
    val shape = RoundedCornerShape(4.dp)
    if (!expanded || glass == null || glass.blurDp <= 0) {
        DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, content = content)
        return
    }
    val backdrop = popupBackdrop(glass, shape)
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest,
        modifier = backdrop, shape = shape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        content = content,
    )
}
