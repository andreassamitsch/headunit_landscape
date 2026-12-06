package com.metrolist.android.utils

import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import com.metrolist.android.BuildConfig
import com.metrolist.android.R

fun Context.isAndroidTv(): Boolean {
    val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTelevisionMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    if (!BuildConfig.IS_DUDU7_PREVIEW) return isTelevisionMode || hasLeanback

    // FYT devices can report Leanback or television mode. Only a genuine TV
    // should take the TV focus path; do not infer TV from key events.
    val hasAutomotive = packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
    if (!isTelevisionMode || !hasLeanback || hasAutomotive) return false
    val hasFytServices = listOf("com.syu.ms", "com.syu.ss", "com.syu.music").any { packageName ->
        try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            // Unknown device: keep the normal input path.
            true
        }
    }
    return shouldEnableDudu7TvMode(isTelevisionMode, hasLeanback, hasAutomotive, hasFytServices)
}

internal fun shouldEnableDudu7TvMode(
    isTelevisionMode: Boolean,
    hasLeanback: Boolean,
    hasAutomotive: Boolean,
    hasFytServices: Boolean,
): Boolean = isTelevisionMode && hasLeanback && !hasAutomotive && !hasFytServices

internal fun isAndroidAutomotive(
    hasAutomotiveFeature: Boolean,
    currentModeType: Int?,
): Boolean = hasAutomotiveFeature || currentModeType == Configuration.UI_MODE_TYPE_CAR

fun Context.isAndroidAutomotive(): Boolean {
    val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return isAndroidAutomotive(
        hasAutomotiveFeature = packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE),
        currentModeType = uiModeManager?.currentModeType,
    )
}

fun Context.startActivitySafely(intent: Intent): Boolean = launchActivitySafely { startActivity(intent) }

fun <I> ActivityResultLauncher<I>.launchSafely(
    context: Context,
    input: I,
) {
    context.launchActivitySafely { launch(input) }
}

private inline fun Context.launchActivitySafely(launch: () -> Unit): Boolean {
    try {
        launch()
        return true
    } catch (_: ActivityNotFoundException) {
    } catch (_: SecurityException) {
    }
    Toast.makeText(this, R.string.external_activity_unavailable, Toast.LENGTH_LONG).show()
    return false
}
