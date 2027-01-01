package com.decopa.filerion

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.decopa.filerion.core.AudioPreviewPolicy
import java.util.Locale

/** One foreground-only local audio session. No URI, network or background service. */
internal class ForegroundAudioDialog(
    private val activity: Activity, name: String, private val valid: () -> Boolean,
    private val closed: (AlertDialog) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = requireNotNull(activity.getSystemService(AudioManager::class.java))
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val status = TextView(activity).apply { isSaveEnabled = false }
    private val position = TextView(activity).apply { isSaveEnabled = false }
    private val play = Button(activity).apply { setText(R.string.audio_play); isEnabled = false }
    private val back = Button(activity).apply { setText(R.string.audio_back); isEnabled = false }
    private val forward = Button(activity).apply { setText(R.string.audio_forward); isEnabled = false }
    val dialog: AlertDialog
    private var player: MediaPlayer? = null
    private var prepared = false
    private var playing = false
    private var seeking = false
    private var focused = false
    private var registered = false
    private var duration = 0
    private var deadline = 0L
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change ->
            if (change < 0 && focused) pause()
        },handler).build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!valid() || !dialog.isShowing) { dialog.dismiss(); release(); return }
            if ((!prepared || seeking) && SystemClock.elapsedRealtime() >= deadline) { fail(); return }
            if (prepared) {
                try {
                    position.text = activity.getString(R.string.audio_position,clock(p.currentPosition),clock(duration))
                } catch (_: RuntimeException) { fail(); return }
            }
            handler.postDelayed(this,500)
        }
    }
    init {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16*resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
            addView(TextView(activity).apply {
                text = name
                isSaveEnabled = false
            })
            addView(TextView(activity).apply { setText(R.string.audio_preview_notice) })
            addView(status)
            addView(position)
            addView(play)
            addView(back)
            addView(forward)
        }
        dialog = AlertDialog.Builder(activity).setTitle(R.string.audio_preview_title)
            .setView(content).setPositiveButton(android.R.string.ok,null).create()
        dialog.setOnDismissListener { release(); closed(dialog) }
        play.setOnClickListener { if (playing) pause() else start() }
        back.setOnClickListener { seek(false) }
        forward.setOnClickListener { seek(true) }
    }

    @Suppress("DEPRECATION")
    fun show(source: ParcelFileDescriptor) {
        try {
            source.use { fd ->
                dialog.show()
                if (!valid()) { dialog.dismiss(); return }
                status.setText(R.string.audio_preparing)
                val p = MediaPlayer().also { player = it }
                p.setAudioAttributes(attributes)
                p.setOnPreparedListener { ready ->
                    if (player !== ready) return@setOnPreparedListener
                    if (!valid()) { dialog.dismiss(); return@setOnPreparedListener }
                    try {
                        val tracks = ready.trackInfo
                        duration = ready.duration
                        if (!AudioPreviewPolicy.validTracks(duration,tracks.size,
                            tracks.count { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO },
                            tracks.count { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO })) {
                            fail(); return@setOnPreparedListener
                        }
                        prepared = true
                        status.setText(R.string.audio_ready)
                        controls()
                    } catch (_: RuntimeException) { fail() }
                }
                p.setOnErrorListener { failed,_,_ -> if (player === failed) fail(); true }
                p.setOnCompletionListener { done ->
                    if (player === done) { playing = false; abandon(); controls(); status.setText(R.string.audio_ready) }
                }
                p.setOnSeekCompleteListener { done ->
                    if (player === done) { seeking = false; controls() }
                }
                val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                if (Build.VERSION.SDK_INT >= 33)
                    activity.registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED)
                else activity.registerReceiver(noisy,filter)
                registered = true
                p.setDataSource(fd.fileDescriptor)
                deadline = SystemClock.elapsedRealtime()+20000L
                p.prepareAsync()
                handler.post(tick)
            }
        } catch (_: Exception) { fail() }
    }
    private fun controls() {
        play.isEnabled = prepared && !seeking
        play.setText(if (playing) R.string.audio_pause else R.string.audio_play)
        back.isEnabled = prepared && !seeking
        forward.isEnabled = prepared && !seeking
    }
    private fun start() {
        val p = player ?: return
        if (!valid()) { dialog.dismiss(); return }
        if (!prepared || seeking || playing) return
        try {
            focused = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focused) { status.setText(R.string.audio_focus_unavailable); return }
            p.start()
            playing = true
            status.setText(R.string.audio_playing)
            controls()
        } catch (_: RuntimeException) { fail() }
    }
    private fun pause() {
        try {
            if (playing) player?.pause()
            playing = false
            abandon()
            if (prepared) status.setText(R.string.audio_ready)
            controls()
        } catch (_: RuntimeException) { fail() }
    }
    private fun seek(next: Boolean) {
        val p = player ?: return
        if (!valid()) { dialog.dismiss(); return }
        if (!prepared || seeking) return
        try {
            seeking = true
            deadline = SystemClock.elapsedRealtime()+8000L
            controls()
            p.seekTo(AudioPreviewPolicy.seek(p.currentPosition,duration,next).toLong(),MediaPlayer.SEEK_CLOSEST)
        } catch (_: RuntimeException) { fail() }
    }
    private fun abandon() {
        if (focused) {
            focused = false
            runCatching { audio.abandonAudioFocusRequest(focus) }
        }
    }
    private fun fail() {
        release()
        status.setText(R.string.audio_preview_unavailable)
        if (!dialog.isShowing) closed(dialog)
    }
    private fun release() {
        handler.removeCallbacksAndMessages(null)
        prepared = false
        playing = false
        seeking = false
        val p = player
        player = null
        if (p != null) runCatching { p.release() }
        abandon()
        if (registered) {
            registered = false
            runCatching { activity.unregisterReceiver(noisy) }
        }
        controls()
    }
    private fun clock(ms: Int): String {
        val seconds = ms.coerceAtLeast(0)/1000
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
    }
}
