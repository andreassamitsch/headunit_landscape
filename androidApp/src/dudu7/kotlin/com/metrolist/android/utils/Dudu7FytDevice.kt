package com.metrolist.android.utils

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** FYT firmware services are the positive device signal; TV UI flags alone are not. */
internal fun Context.isDudu7FytDevice(): Boolean {
    if (Build.VERSION.SDK_INT < 26 || isAndroidTv()) return false
    return listOf("com.syu.ms", "com.syu.ss").any { packageName ->
        runCatching {
            @Suppress("DEPRECATION")
            val info = packageManager.getApplicationInfo(packageName, 0)
            (info.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        }.getOrDefault(false)
    }
}
