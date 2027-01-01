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
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.SeekBar
import android.widget.ScrollView
import com.decopa.filerion.core.AudioPreviewPolicy
import com.decopa.filerion.core.MediaPreparationGate
import com.decopa.filerion.core.SubtitlePreview
import java.util.Locale

/** One foreground-only local media session. No URI, network or background service. */
internal class ForegroundAudioDialog(
    private val activity: Activity, name: String, private val video: Boolean, private val valid: () -> Boolean,
    protectSurface: Boolean,
    private val timeline: SubtitlePreview.Timeline? = null, subtitleName: String? = null,
    private val closed: (AlertDialog) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = requireNotNull(activity.getSystemService(AudioManager::class.java))
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(if (video) AudioAttributes.CONTENT_TYPE_MOVIE else AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val status = TextView(activity).apply { isSaveEnabled = false }
    private val position = TextView(activity).apply { isSaveEnabled = false }
    private val subtitle = TextView(activity).apply {
        isSaveEnabled = false
        autoLinkMask = 0
        linksClickable = false
        gravity = android.view.Gravity.CENTER
        maxLines = 6
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private var lastSubtitle = ""
    private var completed = false
    private fun showCue(value: String) {
        if (lastSubtitle != value) { lastSubtitle = value; subtitle.text = value }
    }
    private val play = Button(activity).apply { setText(R.string.audio_play); isEnabled = false }
    private val back = Button(activity).apply { setText(R.string.audio_back); isEnabled = false }
    private val forward = Button(activity).apply { setText(R.string.audio_forward); isEnabled = false }
    private val surface = if (video) SurfaceView(activity).apply { setSecure(protectSurface) } else null
    private val preparation = MediaPreparationGate(video)
    private var dragging = false
    private var hasAudio = false
    private val scrub = SeekBar(activity).apply {
        isSaveEnabled = false
        isEnabled = false
        contentDescription = activity.getString(R.string.media_seek_position)
    }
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
            if (hasAudio && intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!valid() || !dialog.isShowing) { dialog.dismiss(); release(); return }
            if ((!prepared || seeking) && SystemClock.elapsedRealtime() >= deadline) { fail(); return }
            if (prepared) {
                try {
                    val current = p.currentPosition
                    if (!dragging && !seeking) {
                        scrub.progress = current.coerceIn(0,duration)
                        showPosition(current)
                    }
                    if (timeline != null) showCue(if (seeking || completed) "" else timeline.textAt(current.toLong()))
                } catch (_: RuntimeException) { fail(); return }
            }
            handler.postDelayed(this,if (timeline != null && playing) 200L else 500L)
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
            addView(TextView(activity).apply { setText(if (video) R.string.video_preview_notice else R.string.audio_preview_notice) })
            surface?.let { view ->
                val height = (200*resources.displayMetrics.density).toInt()
                addView(FrameLayout(activity).apply {
                    addView(view,FrameLayout.LayoutParams(-1,-1,android.view.Gravity.CENTER))
                },LinearLayout.LayoutParams(-1,height))
            }
            if (timeline != null) {
                addView(TextView(activity).apply {
                    text = activity.getString(R.string.video_srt_selected,subtitleName.orEmpty(),
                        if (timeline.encoding == SubtitlePreview.Encoding.UTF8) "UTF-8" else "Windows-1254")
                    isSaveEnabled = false
                })
                addView(subtitle)
            }
            addView(status)
            addView(position)
            addView(scrub,LinearLayout.LayoutParams(-1,-2))
            addView(play)
            addView(back)
            addView(forward)
        }
        dialog = AlertDialog.Builder(activity).setTitle(if (video) R.string.video_preview_title else R.string.audio_preview_title)
            .setView(ScrollView(activity).apply { addView(content) }).setPositiveButton(android.R.string.ok,null).create()
        dialog.setOnDismissListener { release(); closed(dialog) }
        surface?.holder?.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                preparation.surfaceAvailable(holder.surface.isValid)
                if (!preparation.surfaceReady) { fail(); return }
                beginPreparation()
            }
            override fun surfaceChanged(holder: SurfaceHolder,format: Int,width: Int,height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                preparation.surfaceAvailable(false)
                if (player != null) { release(); dialog.dismiss() }
            }
        })
        play.setOnClickListener { if (playing) pause() else start() }
        back.setOnClickListener { seek(false) }
        forward.setOnClickListener { seek(true) }
        scrub.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                if (prepared && !seeking && valid()) dragging = true
            }
            override fun onProgressChanged(bar: SeekBar,value: Int,fromUser: Boolean) {
                if (!fromUser || !prepared || seeking) return
                if (dragging) showPosition(value)
                else seekToPosition(value) // keyboard/accessibility: one in-flight request
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                if (!dragging) return
                dragging = false
                seekToPosition(bar.progress)
            }
        })
    }

    @Suppress("DEPRECATION")
    fun show(source: ParcelFileDescriptor) {
        try {
            source.use { fd ->
                dialog.show()
                if (!valid()) { dialog.dismiss(); return }
                status.setText(if (video) R.string.video_preparing else R.string.audio_preparing)
                val p = MediaPlayer().also { player = it }
                p.setAudioAttributes(attributes)
                if (video) p.setOnVideoSizeChangedListener { current,width,height ->
                    if (player === current) {
                        // A transient zero-size callback before preparation is not
                        // a valid dimension observation; validate actual prepared dimensions.
                        if (!prepared && width == 0 && height == 0) return@setOnVideoSizeChangedListener
                        if (!AudioPreviewPolicy.validVideoSize(width,height)) fail()
                        else fitVideo(width,height)
                    }
                }
                p.setOnPreparedListener { ready ->
                    if (player !== ready) return@setOnPreparedListener
                    if (!valid()) { dialog.dismiss(); return@setOnPreparedListener }
                    try {
                        val tracks = ready.trackInfo
                        duration = ready.duration
                        val audioTracks = tracks.count { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO }
                        val videoTracks = tracks.count { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO }
                        val supported = if (video) AudioPreviewPolicy.validVideoTracks(duration,tracks.size,
                            audioTracks,videoTracks,ready.videoWidth,ready.videoHeight)
                            else AudioPreviewPolicy.validTracks(duration,tracks.size,audioTracks,videoTracks)
                        if (!supported) {
                            fail(); return@setOnPreparedListener
                        }
                        if (video && !preparation.surfaceReady) { fail(); return@setOnPreparedListener }
                        if (video) fitVideo(ready.videoWidth,ready.videoHeight)
                        hasAudio = audioTracks > 0
                        scrub.max = duration
                        scrub.keyProgressIncrement = minOf(AudioPreviewPolicy.SEEK_STEP_MS,duration)
                        scrub.progress = 0
                        showPosition(0)
                        prepared = true
                        status.setText(R.string.audio_ready)
                        controls()
                    } catch (_: RuntimeException) { fail() }
                }
                p.setOnErrorListener { failed,_,_ -> if (player === failed) fail(); true }
                p.setOnCompletionListener { done ->
                    if (player === done) { playing = false; completed = true; showCue(""); abandon(); controls(); status.setText(R.string.audio_ready) }
                }
                p.setOnSeekCompleteListener { done ->
                    if (player === done) { seeking = false; completed = false; controls() }
                }
                val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                if (Build.VERSION.SDK_INT >= 33)
                    activity.registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED)
                else activity.registerReceiver(noisy,filter)
                registered = true
                p.setDataSource(fd.fileDescriptor)
                deadline = SystemClock.elapsedRealtime()+20000L
                preparation.sourceAttached()
                beginPreparation()
                if (player === p) handler.post(tick)
            }
        } catch (_: Exception) { fail() }
    }
    private fun beginPreparation() {
        val p = player ?: return
        if (!valid() || !dialog.isShowing) { dialog.dismiss(); release(); return }
        if (!preparation.takeStart()) return
        try {
            if (video) {
                val holder = surface?.holder ?: throw IllegalStateException("Missing video surface")
                if (!holder.surface.isValid) throw IllegalStateException("Invalid video surface")
                p.setDisplay(holder)
            }
            p.prepareAsync()
        } catch (_: RuntimeException) { fail() }
    }

    private fun showPosition(value: Int) {
        val label = activity.getString(R.string.audio_position,clock(value),clock(duration))
        if (position.text.toString() != label) position.text = label
    }

    private fun fitVideo(width: Int,height: Int) {
        val view = surface ?: return
        val frame = view.parent as? FrameLayout ?: return
        frame.post {
            if (player == null || !AudioPreviewPolicy.validVideoSize(width,height) || frame.width <= 0 || frame.height <= 0)
                return@post
            val scale = minOf(frame.width.toDouble()/width,frame.height.toDouble()/height)
            view.layoutParams = FrameLayout.LayoutParams(maxOf(1,(width*scale).toInt()),
                maxOf(1,(height*scale).toInt()),android.view.Gravity.CENTER)
        }
    }
    private fun controls() {
        play.isEnabled = prepared && !seeking && (!video || preparation.surfaceReady)
        scrub.isEnabled = prepared && !seeking && (!video || preparation.surfaceReady)
        play.setText(if (playing) R.string.audio_pause else R.string.audio_play)
        back.isEnabled = prepared && !seeking
        forward.isEnabled = prepared && !seeking
    }
    private fun start() {
        val p = player ?: return
        if (!valid()) { dialog.dismiss(); return }
        if (!prepared || seeking || playing || (video && !preparation.surfaceReady)) return
        try {
            if (hasAudio) {
                focused = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                if (!focused) { status.setText(R.string.audio_focus_unavailable); return }
            }
            p.start()
            completed = false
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
        if (!prepared || seeking || dragging) return
        try { seekToPosition(AudioPreviewPolicy.seek(p.currentPosition,duration,next)) }
        catch (_: RuntimeException) { fail() }
    }

    private fun seekToPosition(value: Int) {
        val p = player ?: return
        if (!valid()) { dialog.dismiss(); return }
        if (!prepared || seeking || (video && !preparation.surfaceReady)) return
        try {
            val target = value.coerceIn(0,duration)
            seeking = true
            showCue("")
            scrub.progress = target
            showPosition(target)
            deadline = SystemClock.elapsedRealtime()+8000L
            controls()
            p.seekTo(target.toLong(),MediaPlayer.SEEK_CLOSEST)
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
        status.setText(if (video) R.string.video_preview_unavailable else R.string.audio_preview_unavailable)
        if (!dialog.isShowing) closed(dialog)
    }
    private fun release() {
        handler.removeCallbacksAndMessages(null)
        preparation.close()
        dragging = false
        hasAudio = false
        prepared = false
        playing = false
        seeking = false
        completed = false
        showCue("")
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
