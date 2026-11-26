package com.example.admuter

import android.content.Context

enum class AdMode { MUTE_ONLY, SOUND_FILE, ALARM_SOUND, VOLUME_LEVEL }

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("admuter", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    var mode: AdMode
        get() = AdMode.values().firstOrNull { it.name == sp.getString("mode", null) } ?: AdMode.MUTE_ONLY
        set(v) = sp.edit().putString("mode", v.name).apply()

    var soundFileUri: String?
        get() = sp.getString("soundFileUri", null)
        set(v) = sp.edit().putString("soundFileUri", v).apply()

    var alarmUri: String?
        get() = sp.getString("alarmUri", null)
        set(v) = sp.edit().putString("alarmUri", v).apply()

    var adVolumePercent: Int
        get() = sp.getInt("adVolumePercent", 20)
        set(v) = sp.edit().putInt("adVolumePercent", v).apply()

    var playbackVolumePercent: Int
        get() = sp.getInt("playbackVolumePercent", 70)
        set(v) = sp.edit().putInt("playbackVolumePercent", v).apply()

    var restoreDelayMs: Int
        get() = sp.getInt("restoreDelayMs", 300)
        set(v) = sp.edit().putInt("restoreDelayMs", v).apply()

    var fadeInMs: Int
        get() = sp.getInt("fadeInMs", 1200)
        set(v) = sp.edit().putInt("fadeInMs", v).apply()

    var extraKeywords: String
        get() = sp.getString("extraKeywords", "") ?: ""
        set(v) = sp.edit().putString("extraKeywords", v).apply()

    var beepOnSkip: Boolean
        get() = sp.getBoolean("beepOnSkip", true)
        set(v) = sp.edit().putBoolean("beepOnSkip", v).apply()

    var skipKeywords: String
        get() = sp.getString("skipKeywords", "") ?: ""
        set(v) = sp.edit().putString("skipKeywords", v).apply()

    var debug: Boolean
        get() = sp.getBoolean("debug", false)
        set(v) = sp.edit().putBoolean("debug", v).apply()

    var savedMediaVolume: Int
        get() = sp.getInt("savedMediaVolume", -1)
        set(v) { sp.edit().putInt("savedMediaVolume", v).commit() }

    var songPositionMs: Int
        get() = sp.getInt("songPositionMs", 0)
        set(v) = sp.edit().putInt("songPositionMs", v).apply()

    var lastDetection: String?
        get() = sp.getString("lastDetection", null)
        set(v) = sp.edit().putString("lastDetection", v).apply()
}
