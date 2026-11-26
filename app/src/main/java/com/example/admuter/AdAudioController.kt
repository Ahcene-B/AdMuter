package com.example.admuter

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import kotlin.math.roundToInt

object AdAudioController {
    private const val TAG = "AdMuter"
    private const val MIN_SONG_FADE_MS = 250L
    private const val SONG_FADE_STEPS = 20
    private const val BEEP_VOLUME = 80
    private const val BEEP_MS = 150

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var playerPrepared = false
    private var playerIsSoundFile = false
    private var playbackVolume = 1f
    private var ramp: Runnable? = null

    var isActive = false
        private set

    fun onAdStarted(context: Context) {
        if (isActive) return
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.enabled) return
        isActive = true
        cancelRamp()

        val am = ctx.getSystemService(AudioManager::class.java)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (prefs.savedMediaVolume < 0) prefs.savedMediaVolume = current
        val original = prefs.savedMediaVolume

        when (prefs.mode) {
            AdMode.MUTE_ONLY -> setMediaVolume(am, 0)

            AdMode.VOLUME_LEVEL -> {
                val target = percentToIndex(am, prefs.adVolumePercent)
                setMediaVolume(am, minOf(target, original))
            }

            AdMode.SOUND_FILE -> {
                setMediaVolume(am, 0)
                prefs.soundFileUri?.let {
                    startPlayer(ctx, Uri.parse(it), prefs.songPositionMs, prefs, isSoundFile = true)
                }
            }

            AdMode.ALARM_SOUND -> {
                setMediaVolume(am, 0)
                val uri = prefs.alarmUri?.let(Uri::parse)
                    ?: RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
                    ?: Settings.System.DEFAULT_ALARM_ALERT_URI
                startPlayer(ctx, uri, 0, prefs, isSoundFile = false)
            }
        }
    }

    fun onAdEnded(context: Context) {
        if (!isActive) return
        isActive = false
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        val fadeMs = prefs.fadeInMs.toLong()
        stopPlayer(prefs, fadeMs.coerceAtLeast(MIN_SONG_FADE_MS))
        fadeInMedia(ctx.getSystemService(AudioManager::class.java), prefs, fadeMs)
    }

    fun recoverIfNeeded(context: Context) {
        if (isActive) return
        cancelRamp()
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        val saved = prefs.savedMediaVolume
        if (saved < 0) return
        setMediaVolume(ctx.getSystemService(AudioManager::class.java), saved)
        prefs.savedMediaVolume = -1
    }

    fun beep() {
        val tg = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, BEEP_VOLUME) }.getOrNull() ?: return
        tg.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_MS)
        handler.postDelayed({ tg.release() }, BEEP_MS + 200L)
    }

    fun setPlaybackVolume(percent: Int) {
        playbackVolume = percent / 100f
        if (playerPrepared) runCatching { player?.setVolume(playbackVolume, playbackVolume) }
    }

    private fun fadeInMedia(am: AudioManager, prefs: Prefs, fadeMs: Long) {
        cancelRamp()
        val target = prefs.savedMediaVolume
        if (target < 0) return
        var level = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val steps = target - level
        if (steps <= 0 || fadeMs <= 0) {
            setMediaVolume(am, target)
            prefs.savedMediaVolume = -1
            return
        }
        val interval = (fadeMs / steps).coerceAtLeast(15L)
        val r = object : Runnable {
            override fun run() {
                if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != level) {
                    ramp = null
                    prefs.savedMediaVolume = -1
                    return
                }
                level++
                setMediaVolume(am, level)
                if (level >= target) {
                    ramp = null
                    prefs.savedMediaVolume = -1
                } else {
                    handler.postDelayed(this, interval)
                }
            }
        }
        ramp = r
        handler.postDelayed(r, interval)
    }

    private fun cancelRamp() {
        ramp?.let { handler.removeCallbacks(it) }
        ramp = null
    }

    private fun setMediaVolume(am: AudioManager, index: Int) {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, index.coerceIn(0, max), 0)
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to change media volume", e)
        }
    }

    private fun percentToIndex(am: AudioManager, percent: Int): Int =
        (am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * percent / 100f).roundToInt()

    private fun startPlayer(ctx: Context, uri: Uri, startAtMs: Int, prefs: Prefs, isSoundFile: Boolean) {
        releasePlayerNow()
        playbackVolume = prefs.playbackVolumePercent / 100f
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(ctx, uri)
            mp.isLooping = true
            mp.setOnPreparedListener { p ->
                if (player !== p) return@setOnPreparedListener
                playerPrepared = true
                p.setVolume(playbackVolume, playbackVolume)
                if (startAtMs > 0 && startAtMs < p.duration) p.seekTo(startAtMs)
                p.start()
            }
            mp.setOnErrorListener { p, what, extra ->
                Log.w(TAG, "Playback error what=$what extra=$extra")
                if (player === p) releasePlayerNow() else p.release()
                true
            }
            player = mp
            playerIsSoundFile = isSoundFile
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "Could not play $uri", e)
            mp.release()
            player = null
            playerPrepared = false
        }
    }

    private fun stopPlayer(prefs: Prefs, fadeMs: Long) {
        val mp = player ?: return
        val wasPrepared = playerPrepared
        player = null
        playerPrepared = false
        if (!wasPrepared) {
            mp.release()
            return
        }
        if (playerIsSoundFile) {
            prefs.songPositionMs = runCatching { mp.currentPosition }.getOrDefault(0)
        }
        fadeOutAndRelease(mp, fadeMs)
    }

    private fun fadeOutAndRelease(mp: MediaPlayer, fadeMs: Long) {
        val startVolume = playbackVolume
        val interval = fadeMs / SONG_FADE_STEPS
        var step = 0
        handler.post(object : Runnable {
            override fun run() {
                step++
                val v = startVolume * (1f - step.toFloat() / SONG_FADE_STEPS)
                runCatching { mp.setVolume(v, v) }
                if (step < SONG_FADE_STEPS) {
                    handler.postDelayed(this, interval)
                } else {
                    runCatching { mp.stop() }
                    mp.release()
                }
            }
        })
    }

    private fun releasePlayerNow() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        playerPrepared = false
    }
}
