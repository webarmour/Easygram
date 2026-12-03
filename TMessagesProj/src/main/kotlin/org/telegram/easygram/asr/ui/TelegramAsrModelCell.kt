/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.easygram.asr.EasygramAsrModelManager
import org.telegram.easygram.m3e.M3ExpressiveLoader
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadioButton
import org.telegram.ui.Dictation.DictationAsr
import org.telegram.ui.Dictation.DictationController
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * One official Telegram on-device speech recognition model ([DictationAsr.Model]) displayed inside
 * Easygram's Voice transcription and Dictation settings screens.
 */
class TelegramAsrModelCell(context: Context) : FrameLayout(context) {

    fun interface Delegate {
        fun onAction(model: DictationAsr.Model, state: Int)
    }

    private val radio: RadioButton
    private val title: TextView
    private val subtitle: TextView
    private val button: AsrDownloadButton
    private var model: DictationAsr.Model? = null
    private var divider = false
    private var state = -1
    private var targetProgress = 0f
    private var shownProgress = 0f
    private var lineAlpha = 0f
    private var lastFrame = 0L
    private var delegate: Delegate? = null
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePath = Path()

    init {
        radio = RadioButton(context).apply {
            setSize(dp(20f))
            setColor(Theme.getColor(Theme.key_radioBackground), Theme.getColor(Theme.key_radioBackgroundChecked))
        }
        addView(
            radio,
            LayoutHelper.createFrame(
                22,
                22f,
                (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL,
                20f,
                0f,
                20f,
                0f,
            ),
        )

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        title = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        subtitle = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
        addView(
            texts,
            LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT.toFloat(),
                Gravity.CENTER_VERTICAL,
                if (LocaleController.isRTL) 72f else 64f,
                12f,
                if (LocaleController.isRTL) 64f else 72f,
                14f,
            ),
        )

        button = AsrDownloadButton(context).apply {
            setOnClickListener {
                val currentModel = model
                if (currentModel != null) {
                    delegate?.onAction(currentModel, state)
                }
            }
        }
        addView(
            button,
            LayoutHelper.createFrame(
                48,
                48f,
                (if (LocaleController.isRTL) Gravity.LEFT else Gravity.RIGHT) or Gravity.CENTER_VERTICAL,
                12f,
                0f,
                12f,
                0f,
            ),
        )

        linePaint.style = Paint.Style.STROKE
        linePaint.strokeCap = Paint.Cap.ROUND
        linePaint.strokeWidth = dp(3f).toFloat()
        setWillNotDraw(false)
    }

    fun setDelegate(delegate: Delegate?) {
        this.delegate = delegate
    }

    fun getModel(): DictationAsr.Model? = model

    fun set(model: DictationAsr.Model, divider: Boolean, animated: Boolean, selected: Boolean) {
        val sameModel = this.model?.name == model.name
        this.model = model
        this.divider = divider
        val newState = resolveState(model)
        targetProgress = if (newState == EasygramAsrModelManager.STATE_DOWNLOADING) {
            DictationAsr.progress(model).coerceIn(0f, 1f)
        } else {
            0f
        }
        val shouldAnimate = animated && sameModel && state != -1
        if (!shouldAnimate) {
            shownProgress = targetProgress
            lineAlpha = if (AsrDownloadButton.isLoadingState(newState)) 1f else 0f
        }
        button.setState(newState, shouldAnimate)
        state = newState
        radio.visibility = VISIBLE
        radio.setChecked(selected, shouldAnimate)

        title.text = formatTitle(model)

        val bytes = model.bytes
        val size = if (bytes > 0L) AndroidUtilities.formatFileSize(bytes) else ""
        val status = when (state) {
            EasygramAsrModelManager.STATE_UPDATE -> {
                if (size.isNotEmpty()) {
                    "${LocaleController.getString(R.string.EasygramAsrUpdateAvailable)} · $size"
                } else {
                    LocaleController.getString(R.string.EasygramAsrUpdateAvailable)
                }
            }
            EasygramAsrModelManager.STATE_READY -> {
                LocaleController.formatString(R.string.EasygramAsrDownloaded, size)
            }
            EasygramAsrModelManager.STATE_DOWNLOADING -> {
                LocaleController.formatString(
                    R.string.EasygramAsrDownloading,
                    (targetProgress * 100f).toInt().coerceIn(0, 100),
                    AndroidUtilities.formatFileSize((bytes * targetProgress).toLong()),
                    size,
                )
            }
            else -> {
                LocaleController.formatString(R.string.EasygramAsrNotDownloaded, size)
            }
        }
        subtitle.text = status
        subtitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2))
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        if (measuredHeight < dp(68f)) {
            setMeasuredDimension(measuredWidth, dp(68f))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 16f else min(48L, now - lastFrame).toFloat()
        lastFrame = now
        shownProgress += (targetProgress - shownProgress) * min(1f, dt / 120f)
        val lineTarget = if (AsrDownloadButton.isLoadingState(state)) 1f else 0f
        lineAlpha += sign(lineTarget - lineAlpha) * min(abs(lineTarget - lineAlpha), dt / 220f)
        var animating = abs(targetProgress - shownProgress) > 0.001f || lineAlpha != lineTarget

        if (lineAlpha > 0f) {
            val left = dp(if (LocaleController.isRTL) 72f else 64f).toFloat()
            val right = width - dp(if (LocaleController.isRTL) 64f else 72f).toFloat()
            val y = height - dp(7f).toFloat()
            val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
            val ease = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(lineAlpha)
            canvas.save()
            canvas.scale(1f, ease, 0f, y)
            val active = Theme.multAlpha(accent, ease)
            val track = Theme.multAlpha(accent, .22f * ease)
            if (LocaleController.isRTL) {
                canvas.scale(-1f, 1f, (left + right) / 2f, y)
            }
            if (M3ExpressiveLoader.enabled()) {
                M3ExpressiveLoader.drawWavyLinear(canvas, linePath, left, right, y, shownProgress, linePaint, active, track, dp(2.2f).toFloat())
            } else {
                linePaint.color = track
                canvas.drawLine(left, y, right, y, linePaint)
                linePaint.color = active
                if (shownProgress > 0f) {
                    canvas.drawLine(left, y, left + (right - left) * shownProgress, y, linePaint)
                }
            }
            canvas.restore()
            animating = true
        } else if (divider) {
            canvas.drawLine(
                if (LocaleController.isRTL) 0f else dp(64f).toFloat(),
                (height - 1).toFloat(),
                width - (if (LocaleController.isRTL) dp(64f).toFloat() else 0f),
                (height - 1).toFloat(),
                Theme.dividerPaint,
            )
        }
        button.setProgress(shownProgress)
        if (animating) {
            invalidate()
        } else {
            lastFrame = 0L
        }
    }

    companion object {
        @JvmStatic
        fun resolveState(model: DictationAsr.Model): Int = when {
            DictationAsr.isDownloading(model) -> EasygramAsrModelManager.STATE_DOWNLOADING
            DictationAsr.hasUpdate(model) -> EasygramAsrModelManager.STATE_UPDATE
            DictationAsr.isDownloaded(model) -> EasygramAsrModelManager.STATE_READY
            else -> EasygramAsrModelManager.STATE_NONE
        }

        @JvmStatic
        fun formatTitle(model: DictationAsr.Model): String {
            val langs = model.langs
            if (langs.isNullOrEmpty()) {
                return model.name
            }
            val sb = StringBuilder()
            for (lang in langs) {
                if (sb.isNotEmpty()) {
                    sb.append(", ")
                }
                sb.append(DictationController.languageName(lang))
            }
            return if (sb.isNotEmpty()) sb.toString() else model.name
        }
    }
}
