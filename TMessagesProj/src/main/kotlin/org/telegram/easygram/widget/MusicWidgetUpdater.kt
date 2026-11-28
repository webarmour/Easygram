/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextUtils
import android.view.View
import android.widget.RemoteViews
import org.telegram.easygram.m3e.AudioWaveformGenerator
import org.telegram.easygram.m3e.M3ExpressiveTrack
import org.telegram.easygram.m3e.M3PlayPauseIcon
import org.telegram.easygram.m3e.MusicBeatTracker
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MusicPlayerReceiver
import org.telegram.messenger.MusicPlayerService
import org.telegram.messenger.MusicPlayerWidgetLargeProvider
import org.telegram.messenger.MusicPlayerWidgetProvider
import org.telegram.messenger.R
import org.telegram.ui.LaunchActivity
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Drives the home-screen music widget ([MusicPlayerWidgetProvider]).
 *
 * Launchers render widgets through RemoteViews, so nothing animates by itself there. While music plays (and
 * the screen is on) this pushes pre-rendered frames ~25x per second. To keep that cheap the frames are
 * single-channel ALPHA_8 masks tinted by the ImageViews (4x less data than colour bitmaps): the wave in two
 * layers (played part + thumb, rest of the track) and the play button in two layers (container, icon); the
 * button is only re-sent when it actually changed. Cover, texts, tints and click intents are sent only when
 * the track / state / size changes. Paused or screen off: 1 Hz state check; no widget placed: stops.
 */
class MusicWidgetUpdater private constructor() {

    private val handler = Handler(Looper.getMainLooper())
    private val track = M3ExpressiveTrack()
    private val playIcon = M3PlayPauseIcon()
    private val renderer = MusicWidgetRenderer()
    private var running = false
    private var forceFull = true

    private var lastMessageKey = Long.MIN_VALUE
    private var lastPlaying = false
    private var lastHadLevels = false
    private var lastNight = false
    private var lastButtonState = -1f
    private var lastProgress = -1f
    private var displayedProgress = 0f
    private var progressAnimFrom = 0f
    private var progressAnimTo = 0f
    private var progressAnimStart = 0L
    private var animKey = Long.MIN_VALUE

    private var coverBitmap: Bitmap? = null
    private var coverSeed = 0 // dominant/vibrant colour of the cover, 0 = none
    private var coverReceiver: ImageReceiver? = null
    private var coverForKey = Long.MIN_VALUE

    // Cover motion state
    private var coverPulse = 0f
    private var coverBass = 0f
    private var coverEnergy = 0f
    private var vinylShown = false
    private var vinylAngle = 0f
    private var vinylLastFrame = 0L
    private val motionStart = SystemClock.elapsedRealtime()

    init {
        track.setReactToBeat(true)
    }

    /** Starts (or keeps) the update loop and forces a full refresh (state / size may have changed). */
    fun start() {
        AndroidUtilities.runOnUIThread {
            forceFull = true
            if (!running) {
                running = true
                handler.post(tick)
            }
        }
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            val next = try {
                update()
            } catch (e: Throwable) {
                FileLog.e(e)
                IDLE_MS
            }
            if (next < 0) {
                running = false
                return
            }
            handler.postDelayed(this, next)
        }
    }

    private fun update(): Long {
        val context = ApplicationLoader.applicationContext
        val manager = AppWidgetManager.getInstance(context)
        val small = manager.getAppWidgetIds(ComponentName(context, MusicPlayerWidgetProvider::class.java))
        val large = manager.getAppWidgetIds(ComponentName(context, MusicPlayerWidgetLargeProvider::class.java))
        val smallLen = small?.size ?: 0
        val largeLen = large?.size ?: 0
        val ids = IntArray(smallLen + largeLen)
        if (small != null) System.arraycopy(small, 0, ids, 0, smallLen)
        if (large != null) System.arraycopy(large, 0, ids, smallLen, largeLen)
        if (ids.isEmpty()) {
            return -1L
        }

        val mc = MediaController.getInstance()
        var message = mc.playingMessageObject
        // songs only: voice messages / round videos never show up in the widget (it stays in the empty state)
        if (message != null && !message.isMusic) {
            message = null
        }
        val hasMessage = message != null
        val playing = hasMessage && !mc.isMessagePaused
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        var levels: FloatArray? = null
        if (message != null && message.isMusic) {
            levels = AudioWaveformGenerator.get(message)
            if (levels == null) AudioWaveformGenerator.request(message, null)
        }

        val key = if (message != null) {
            (message.currentAccount.toLong() shl 56) xor (message.dialogId * 1000003L) xor message.id.toLong()
        } else {
            0L
        }
        if (key != coverForKey) {
            coverForKey = key
            loadCover(message)
        }
        val full = forceFull || key != lastMessageKey || playing != lastPlaying ||
            (levels != null) != lastHadLevels || night != lastNight
        if (key != lastMessageKey) {
            playIcon.setPause(playing, false)
        }
        forceFull = false
        lastMessageKey = key
        lastPlaying = playing
        lastHadLevels = levels != null
        lastNight = night

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val interactive = pm == null || pm.isInteractive
        val targetProgress = message?.audioProgress ?: 0f
        val progressChanged = abs(targetProgress - lastProgress) > 0.0005f
        // seeks / track jumps glide the thumb over ~350 ms (ease-out) instead of teleporting it
        if (key != animKey || lastProgress < 0f) {
            animKey = key
            progressAnimFrom = targetProgress
            progressAnimTo = targetProgress
            progressAnimStart = 0L
        } else if (abs(targetProgress - progressAnimTo) > 0.015f) {
            progressAnimFrom = displayedProgress
            progressAnimStart = SystemClock.elapsedRealtime()
        }
        progressAnimTo = targetProgress
        lastProgress = targetProgress
        var progress = targetProgress
        var progressAnimating = false
        if (progressAnimStart != 0L) {
            val t = (SystemClock.elapsedRealtime() - progressAnimStart) / 350f
            if (t >= 1f) {
                progressAnimStart = 0L
            } else {
                val inv = 1f - t
                val eased = 1f - inv * inv * inv
                // keep following the (moving) target while gliding
                progress = progressAnimFrom + (targetProgress - progressAnimFrom) * eased
                progressAnimating = true
            }
        }
        displayedProgress = progress

        // keep sending frames while the play<->pause morph (or the wave settling) is still animating, otherwise
        // only its first frame would reach the launcher and the icon would freeze
        playIcon.setPause(playing, true)
        val iconAnimating = playIcon.update()
        var settling = iconAnimating || progressAnimating || track.beatPulse > 0.01f ||
            coverPulse > 0.01f || coverBass > 0.01f || coverEnergy > 0.01f // cover easing back to rest
        if (!full && !progressChanged && (!interactive || (!playing && !settling))) {
            return IDLE_MS
        }
        track.update(playing, levels)
        var pulse = 0f
        var bassTremble = 0f
        var energy = 0f
        if (playing) {
            val tracker = MusicBeatTracker.getInstance()
            tracker.markInterest()
            pulse = tracker.pulse
            bassTremble = tracker.bassTremble
            energy = tracker.energy
        }
        // smoothed so the cover doesn't flicker between frames, and settles back to rest when paused
        coverPulse += (pulse - coverPulse) * (if (pulse > coverPulse) 0.7f else 0.35f)
        coverBass += (bassTremble - coverBass) * 0.35f
        coverEnergy += (energy - coverEnergy) * 0.2f
        settling = settling || coverPulse > 0.01f || coverBass > 0.01f || coverEnergy > 0.01f
        // re-send the button only when it visibly changed (beat bump or morph)
        val buttonState = playIcon.morph * 10f + (pulse * 40f).roundToInt() / 40f
        val sendButton = full || iconAnimating || abs(buttonState - lastButtonState) > 0.001f
        lastButtonState = buttonState

        val colors = if (full) MusicWidgetColors.fromContext(context, night, coverSeed) else null
        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val widthDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val heightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
            val compact = MusicWidgetRenderer.isCompactLayout(heightDp)
            val layout = if (compact) R.layout.widget_music_player_compact else R.layout.widget_music_player
            val waveWidthDp = MusicWidgetRenderer.computeWaveWidthDp(widthDp, compact)
            val waveHeightDp = if (compact) 28 else 32
            val playDp = if (compact) 48 else 64

            val views = RemoteViews(context.packageName, layout)
            val wave = renderer.renderWave(track, waveWidthDp, waveHeightDp, progress, levels)
            views.setImageViewBitmap(R.id.widget_music_wave, wave.first)
            views.setImageViewBitmap(R.id.widget_music_wave_rest, wave.second)
            applyCoverMotion(views)
            if (sendButton) {
                val play = renderer.renderPlay(playIcon, playDp, pulse)
                views.setImageViewBitmap(R.id.widget_music_play_bg, play.first)
                views.setImageViewBitmap(R.id.widget_music_play_icon, play.second)
            }
            if (full && colors != null) {
                fillStatic(context, views, message, hasMessage, playing, colors, compact, heightDp)
                manager.updateAppWidget(id, views)
            } else {
                manager.partiallyUpdateAppWidget(id, views)
            }
        }
        return if (interactive && (playing || iconAnimating || settling)) FRAME_MS else IDLE_MS
    }

    private fun fillStatic(
        context: Context,
        views: RemoteViews,
        message: MessageObject?,
        hasMessage: Boolean,
        playing: Boolean,
        colors: MusicWidgetColors,
        compact: Boolean,
        heightDp: Int,
    ) {
        val title: String?
        val author: String?
        if (hasMessage && message != null) {
            title = message.musicTitle
            author = message.musicAuthor
        } else {
            title = LocaleController.getString(R.string.EasygramWidgetNothingPlaying)
            author = null // empty state: only "Nothing is playing", no second line
        }
        views.setTextViewText(R.id.widget_music_title, if (TextUtils.isEmpty(title)) "—" else title)
        views.setTextViewText(R.id.widget_music_author, author ?: "")
        views.setViewVisibility(R.id.widget_music_author, if (hasMessage) View.VISIBLE else View.GONE)
        // empty state: no progress bar (and no seek zones) either
        views.setViewVisibility(R.id.widget_music_wave_container, if (hasMessage) View.VISIBLE else View.GONE)
        views.setTextColor(R.id.widget_music_title, colors.text)
        views.setTextColor(R.id.widget_music_author, colors.textSecondary)
        val coverPx = MusicWidgetRenderer.computeCoverSizePx(compact, heightDp)
        val bitmap = coverBitmap
        views.setImageViewBitmap(R.id.widget_music_cover, renderer.renderCover(bitmap, colors, coverPx))
        vinylShown = bitmap == null || bitmap.isRecycled
        // tints of the alpha masks
        views.setInt(R.id.widget_music_wave, "setColorFilter", colors.accent)
        views.setInt(R.id.widget_music_wave_rest, "setColorFilter", colors.track)
        views.setInt(R.id.widget_music_play_bg, "setColorFilter", colors.accent)
        views.setInt(R.id.widget_music_play_icon, "setColorFilter", colors.onAccent)
        views.setInt(R.id.widget_music_prev, "setColorFilter", colors.text)
        views.setInt(R.id.widget_music_next, "setColorFilter", colors.text)
        if (Build.VERSION.SDK_INT >= 31) {
            // widget surface and button chips take the cover's colours
            views.setColorStateList(R.id.widget_music_root, "setBackgroundTintList", ColorStateList.valueOf(colors.surface))
            views.setColorStateList(R.id.widget_music_prev, "setBackgroundTintList", ColorStateList.valueOf(colors.container))
            views.setColorStateList(R.id.widget_music_next, "setBackgroundTintList", ColorStateList.valueOf(colors.container))
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val receiver = ComponentName(context, MusicPlayerReceiver::class.java)
        val open = Intent(context, LaunchActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val openApp = PendingIntent.getActivity(context, 104, open, flags)
        // without a song (nothing / a voice message playing) the controls must not drive the voice playlist
        views.setOnClickPendingIntent(
            R.id.widget_music_prev,
            if (hasMessage) {
                PendingIntent.getBroadcast(
                    context,
                    101,
                    Intent(MusicPlayerService.NOTIFY_PREVIOUS).setComponent(receiver),
                    flags,
                )
            } else {
                openApp
            },
        )
        views.setOnClickPendingIntent(
            R.id.widget_music_next,
            if (hasMessage) {
                PendingIntent.getBroadcast(
                    context,
                    102,
                    Intent(MusicPlayerService.NOTIFY_NEXT).setComponent(receiver),
                    flags,
                )
            } else {
                openApp
            },
        )
        views.setOnClickPendingIntent(
            R.id.widget_music_play,
            if (hasMessage) {
                PendingIntent.getBroadcast(
                    context,
                    103,
                    Intent(if (playing) MusicPlayerService.NOTIFY_PAUSE else MusicPlayerService.NOTIFY_PLAY)
                        .setComponent(receiver),
                    flags,
                )
            } else {
                openApp
            },
        )
        views.setOnClickPendingIntent(R.id.widget_music_cover, openApp)
        views.setOnClickPendingIntent(R.id.widget_music_texts, openApp)

        // seek: static invisible zones over the wave (widget_music_seek_zones.xml), each seeks to its centre
        for (i in 0 until SEEK_ZONES) {
            val seek = Intent(ACTION_SEEK)
                .setComponent(receiver)
                .putExtra(EXTRA_PROGRESS, MusicWidgetRenderer.computeSeekProgress(i, SEEK_ZONES))
            views.setOnClickPendingIntent(
                SEEK_ZONE_IDS[i],
                if (hasMessage) PendingIntent.getBroadcast(context, 200 + i, seek, flags) else openApp,
            )
        }
    }

    /**
     * The cover reacts to the audio without re-sending its bitmap: View scale / translation / rotation are
     * remotable on Android 12+, so each frame only carries a few floats.
     *  - kick / snare / clap: a quick swell (up to ~7 %)
     *  - heavy bass: a fine shake (1-2 dp) with a slight tilt
     *  - loudness: gentle breathing
     */
    private fun applyCoverMotion(views: RemoteViews) {
        if (Build.VERSION.SDK_INT < 31) {
            return
        }
        val t = (SystemClock.elapsedRealtime() - motionStart) / 1000f
        val scale = 1f + 0.07f * coverPulse + 0.025f * coverEnergy
        // incommensurate frequencies so the shake doesn't read as a regular wobble
        val shakePx = AndroidUtilities.dp(1.6f) * coverBass
        val tx = shakePx * (sin(t * 2 * PI * 13.1) * 0.7 + sin(t * 2 * PI * 7.3) * 0.3).toFloat()
        val ty = shakePx * (cos(t * 2 * PI * 11.7) * 0.7 + sin(t * 2 * PI * 5.9) * 0.3).toFloat()
        var rot = 1.2f * coverBass * sin(t * 2 * PI * 9.4).toFloat()
        // the vinyl placeholder spins at 33 1/3 rpm while music plays
        val now = SystemClock.elapsedRealtime()
        if (vinylShown && lastPlaying) {
            val dt = if (vinylLastFrame == 0L) 0L else min(200L, now - vinylLastFrame)
            vinylAngle = (vinylAngle + dt * 0.2f) % 360f
        }
        vinylLastFrame = now
        if (vinylShown) rot += vinylAngle
        views.setFloat(R.id.widget_music_cover, "setScaleX", scale)
        views.setFloat(R.id.widget_music_cover, "setScaleY", scale)
        views.setFloat(R.id.widget_music_cover, "setTranslationX", tx)
        views.setFloat(R.id.widget_music_cover, "setTranslationY", ty)
        views.setFloat(R.id.widget_music_cover, "setRotation", rot)
    }

    /**
     * Same sources as the chat bubble / player notification: embedded tags, else the document thumbnail the
     * server attaches to the audio file (biggest available), else the iTunes-style artwork URL. Thumbnails
     * load asynchronously through an ImageReceiver; the widget refreshes when it arrives.
     */
    private fun loadCover(message: MessageObject?) {
        coverBitmap = null
        coverSeed = 0
        var receiver = coverReceiver
        if (receiver == null) {
            receiver = ImageReceiver(null)
            receiver.setDelegate { r, set, thumb, _ ->
                if (set && !thumb) {
                    val b = r.bitmap
                    if (b != null && !b.isRecycled) {
                        // copy: the receiver's bitmap can be recycled when it is reused
                        val copied = b.copy(Bitmap.Config.ARGB_8888, false)
                        coverBitmap = copied
                        coverSeed = MusicWidgetRenderer.seedFrom(copied)
                        forceFull = true
                    }
                }
            }
            coverReceiver = receiver
        }
        receiver.setImageBitmap(null as Bitmap?)
        if (message == null) {
            return
        }
        try {
            val info = MediaController.getInstance().audioInfo
            val embeddedCover = info?.cover
            if (embeddedCover != null) {
                coverBitmap = embeddedCover
                coverSeed = MusicWidgetRenderer.seedFrom(embeddedCover)
                return
            }
            val document = message.document
            if (document != null && MessageObject.isDocumentHasThumb(document)) {
                val big = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 1000, true, null, true)
                val small = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 90, true, null, false)
                if (big != null) {
                    receiver.setImage(
                        ImageLocation.getForDocument(big, document),
                        "400_400",
                        if (small != null && small != big) ImageLocation.getForDocument(small, document) else null,
                        "400_400",
                        null,
                        0,
                        null,
                        message,
                        1,
                    )
                    return
                }
            }
            val url = message.getArtworkUrl(false)
            if (!TextUtils.isEmpty(url)) {
                receiver.setImage(url, "400_400", null, null, 0)
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    companion object {
        @Volatile
        private var instance: MusicWidgetUpdater? = null

        @JvmStatic
        fun getInstance(): MusicWidgetUpdater = instance ?: synchronized(this) {
            instance ?: MusicWidgetUpdater().also { instance = it }
        }

        const val ACTION_SEEK: String = "io.github.webarmour.easygram.widget.seek"
        const val EXTRA_PROGRESS: String = "progress"

        private val SEEK_ZONE_IDS = intArrayOf(
            R.id.widget_music_seek_0,
            R.id.widget_music_seek_1,
            R.id.widget_music_seek_2,
            R.id.widget_music_seek_3,
            R.id.widget_music_seek_4,
            R.id.widget_music_seek_5,
            R.id.widget_music_seek_6,
            R.id.widget_music_seek_7,
            R.id.widget_music_seek_8,
            R.id.widget_music_seek_9,
            R.id.widget_music_seek_10,
            R.id.widget_music_seek_11,
            R.id.widget_music_seek_12,
            R.id.widget_music_seek_13,
            R.id.widget_music_seek_14,
            R.id.widget_music_seek_15,
            R.id.widget_music_seek_16,
            R.id.widget_music_seek_17,
            R.id.widget_music_seek_18,
            R.id.widget_music_seek_19,
            R.id.widget_music_seek_20,
            R.id.widget_music_seek_21,
            R.id.widget_music_seek_22,
            R.id.widget_music_seek_23,
        )
        private val SEEK_ZONES = SEEK_ZONE_IDS.size // tap zones over the wave (RemoteViews has no tap coordinates)

        private const val FRAME_MS = 40L // ~25 fps while playing
        private const val IDLE_MS = 1000L
    }
}
