package com.metrolist.music.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaButtonReceiver
import com.metrolist.android.utils.isDudu7FytDevice
import com.metrolist.music.radio.fyt.FytPhysicalRadio

/** Same FM-first routing as 13.7.83, without initializing hardware from a broadcast. */
class Dudu7MediaButtonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
        if (context.isDudu7FytDevice() && Dudu7FmSessionBoundary.canPowerOn() &&
            FytPhysicalRadio.state.value.isActive && PhysicalFmMediaKeyBridge.handleMediaButton(intent)) {
            MediaKeyDiagnostics.record(context, "ROUTE", "receiver -> direct FM favourite")
            return
        }
        MediaButtonReceiver().onReceive(context, intent)
    }
}
