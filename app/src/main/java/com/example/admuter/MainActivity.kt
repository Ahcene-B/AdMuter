package com.example.admuter

import android.annotation.SuppressLint
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var tvStatus: TextView
    private lateinit var swEnabled: SwitchCompat
    private lateinit var sectionFile: View
    private lateinit var sectionAlarm: View
    private lateinit var sectionVolume: View
    private lateinit var sectionPlayback: View
    private lateinit var tvFile: TextView
    private lateinit var tvAlarm: TextView
    private lateinit var tvAdVolume: TextView
    private lateinit var tvPlayback: TextView
    private lateinit var tvRestoreDelay: TextView
    private lateinit var tvFadeIn: TextView
    private lateinit var btnBattery: Button
    private lateinit var btnTest: Button

    private val modeButtons = mapOf(
        AdMode.MUTE_ONLY to R.id.rbMute,
        AdMode.SOUND_FILE to R.id.rbFile,
        AdMode.ALARM_SOUND to R.id.rbAlarm,
        AdMode.VOLUME_LEVEL to R.id.rbVolume,
    )

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            prefs.soundFileUri = uri.toString()
            prefs.songPositionMs = 0
            refresh()
        }
    }

    private val pickAlarm = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            prefs.alarmUri = uri?.toString()
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        tvStatus = findViewById(R.id.tvStatus)
        swEnabled = findViewById(R.id.swEnabled)
        sectionFile = findViewById(R.id.sectionFile)
        sectionAlarm = findViewById(R.id.sectionAlarm)
        sectionVolume = findViewById(R.id.sectionVolume)
        sectionPlayback = findViewById(R.id.sectionPlayback)
        tvFile = findViewById(R.id.tvFile)
        tvAlarm = findViewById(R.id.tvAlarm)
        tvAdVolume = findViewById(R.id.tvAdVolume)
        tvPlayback = findViewById(R.id.tvPlayback)
        tvRestoreDelay = findViewById(R.id.tvRestoreDelay)
        tvFadeIn = findViewById(R.id.tvFadeIn)
        btnBattery = findViewById(R.id.btnBattery)
        btnTest = findViewById(R.id.btnTest)

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btnBattery.setOnClickListener { requestNoBatteryOptimization() }
        findViewById<Button>(R.id.btnAddTile).setOnClickListener { requestAddTile() }

        swEnabled.isChecked = prefs.enabled
        swEnabled.setOnCheckedChangeListener { _, checked ->
            if (checked != prefs.enabled) setAdMuterEnabled(this, checked)
            refresh()
        }

        findViewById<RadioGroup>(R.id.rgMode).apply {
            check(modeButtons.getValue(prefs.mode))
            setOnCheckedChangeListener { _, id ->
                modeButtons.entries.firstOrNull { it.value == id }?.let { prefs.mode = it.key }
                refresh()
            }
        }

        findViewById<Button>(R.id.btnPickFile).setOnClickListener { pickFile.launch(arrayOf("audio/*")) }
        findViewById<Button>(R.id.btnPickAlarm).setOnClickListener { launchAlarmPicker() }

        findViewById<SeekBar>(R.id.seekAdVolume).apply {
            progress = prefs.adVolumePercent
            setOnSeekBarChangeListener(onSeek {
                prefs.adVolumePercent = it
                refresh()
            })
        }

        findViewById<SeekBar>(R.id.seekPlayback).apply {
            progress = prefs.playbackVolumePercent
            setOnSeekBarChangeListener(onSeek {
                prefs.playbackVolumePercent = it
                AdAudioController.setPlaybackVolume(it)
                refresh()
            })
        }

        findViewById<SeekBar>(R.id.seekRestoreDelay).apply {
            progress = prefs.restoreDelayMs / 100
            setOnSeekBarChangeListener(onSeek {
                prefs.restoreDelayMs = it * 100
                refresh()
            })
        }

        findViewById<SeekBar>(R.id.seekFadeIn).apply {
            progress = prefs.fadeInMs / 100
            setOnSeekBarChangeListener(onSeek {
                prefs.fadeInMs = it * 100
                refresh()
            })
        }

        findViewById<CheckBox>(R.id.cbBeep).apply {
            isChecked = prefs.beepOnSkip
            setOnCheckedChangeListener { _, checked ->
                prefs.beepOnSkip = checked
                if (checked) AdAudioController.beep()
            }
        }

        val etKeywords = findViewById<EditText>(R.id.etKeywords)
        val etSkipKeywords = findViewById<EditText>(R.id.etSkipKeywords)
        etKeywords.setText(prefs.extraKeywords)
        etSkipKeywords.setText(prefs.skipKeywords)
        findViewById<Button>(R.id.btnSaveKeywords).setOnClickListener {
            prefs.extraKeywords = etKeywords.text.toString()
            prefs.skipKeywords = etSkipKeywords.text.toString()
            Toast.makeText(this, "Keywords saved", Toast.LENGTH_SHORT).show()
        }

        findViewById<CheckBox>(R.id.cbDebug).apply {
            isChecked = prefs.debug
            setOnCheckedChangeListener { _, checked -> prefs.debug = checked }
        }

        btnTest.setOnClickListener {
            if (AdAudioController.isActive) {
                AdAudioController.onAdEnded(this)
            } else {
                if (!prefs.enabled) {
                    Toast.makeText(this, "Turn Ad Muter on first", Toast.LENGTH_SHORT).show()
                }
                AdAudioController.onAdStarted(this)
            }
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val am = getSystemService(AudioManager::class.java)
        val mode = prefs.mode
        val playsSound = mode == AdMode.SOUND_FILE || mode == AdMode.ALARM_SOUND
        val unrestricted = isIgnoringBatteryOptimizations()

        if (swEnabled.isChecked != prefs.enabled) swEnabled.isChecked = prefs.enabled

        val lines = mutableListOf<String>()
        lines += if (isAdServiceEnabled(this)) "✅ Ad detection is ON"
        else "⚠️ Ad detection is OFF. Tap the button below and turn on “Ad Muter”."
        if (!prefs.enabled) lines += "⏸️ Ad Muter is switched off"
        if (!unrestricted) lines += "⚠️ Battery optimization may stop Ad Muter in the background."
        if (playsSound && am.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
            lines += "⚠️ Your alarm volume is 0, so you won’t hear the sound. Turn up the alarm slider."
        }
        if (mode == AdMode.SOUND_FILE && prefs.soundFileUri == null) {
            lines += "⚠️ No sound file chosen yet (it will just mute)"
        }
        prefs.lastDetection?.let { lines += "Last ad detected: $it" }
        tvStatus.text = lines.joinToString("\n")

        btnBattery.visibility = visibleIf(!unrestricted)
        sectionFile.visibility = visibleIf(mode == AdMode.SOUND_FILE)
        sectionAlarm.visibility = visibleIf(mode == AdMode.ALARM_SOUND)
        sectionVolume.visibility = visibleIf(mode == AdMode.VOLUME_LEVEL)
        sectionPlayback.visibility = visibleIf(playsSound)

        tvFile.text = prefs.soundFileUri?.let { displayName(Uri.parse(it)) } ?: "No file chosen"
        tvAlarm.text = prefs.alarmUri?.let { uri ->
            runCatching { RingtoneManager.getRingtone(this, Uri.parse(uri))?.getTitle(this) }.getOrNull()
        } ?: "Phone’s default alarm sound"

        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val step = Math.round(max * prefs.adVolumePercent / 100f)
        tvAdVolume.text = "YouTube volume during ads: ${prefs.adVolumePercent}% (step $step of $max)"
        tvPlayback.text = "Sound volume: ${prefs.playbackVolumePercent}%"
        tvRestoreDelay.text = "Wait after the ad ends: ${seconds(prefs.restoreDelayMs)}"
        tvFadeIn.text = "YouTube sound fade-in: ${seconds(prefs.fadeInMs)}"

        btnTest.text = if (AdAudioController.isActive) "■ Stop test" else "▶ Test: pretend an ad is playing"
    }

    private fun seconds(ms: Int) = if (ms == 0) "none" else String.format("%.1f s", ms / 1000f)

    private fun isIgnoringBatteryOptimizations(): Boolean =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    @SuppressLint("BatteryLife")
    private fun requestNoBatteryOptimization() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        runCatching { startActivity(direct) }.onFailure {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun requestAddTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(this, ToggleTileService::class.java),
                getString(R.string.app_name),
                Icon.createWithResource(this, R.drawable.ic_tile),
                mainExecutor
            ) { result ->
                if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                    Toast.makeText(this, "The button is already in quick settings", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            Toast.makeText(
                this,
                "Pull down quick settings, tap the pencil (edit) and drag “Ad Muter” into place.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun launchAlarmPicker() {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Sound during ads")
            prefs.alarmUri?.let { putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it)) }
        }
        pickAlarm.launch(intent)
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: uri.toString()

    private fun visibleIf(show: Boolean) = if (show) View.VISIBLE else View.GONE

    private fun onSeek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (fromUser) onChange(progress)
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }
}
