package com.example.admuter

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

fun isAdServiceEnabled(context: Context): Boolean {
    val expected = ComponentName(context, AdDetectorService::class.java)
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
}

fun setAdMuterEnabled(context: Context, on: Boolean) {
    Prefs(context).enabled = on
    if (!on) AdAudioController.onAdEnded(context)
    ToggleTileService.requestUpdate(context)
}
