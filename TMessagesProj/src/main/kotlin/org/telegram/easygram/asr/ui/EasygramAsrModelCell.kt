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
import org.telegram.easygram.asr.EasygramAsrModels
import org.telegram.easygram.asr.EasygramAsrSettings
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.easygram.m3e.M3ExpressiveLoader
import org.telegram.ui.Components.RadioButton
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * One speech recognition model in Settings → Local AI → Voice transcription: choice, name, status and an
 * M3 Expressive download button (shape-morphing loader while queued, a growing scalloped shape while it
 * downloads, a bouncing check when it is ready, then the delete button), with a wavy progress line below.
 */
class EasygramAsrModelCell(context: Context) : FrameLayout(context) {

    fun interface Delegate {
        fun onAction(model: EasygramAsrModels.Model, state: Int)
    }

    private val radio: RadioButton
    private val title: TextView
    private val subtitle: TextView
    private val button: AsrDownloadButton
    private var model: EasygramAsrModels.Model? = null
    private var divider = false
    private var state = -1
    private var targetProgress = 0f
    private var shownProgress = 0f
    private var lineAlpha = 0f // wavy line visibility, animated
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

    fun getModel(): EasygramAsrModels.Model? = model

    fun set(model: EasygramAsrModels.Model, divider: Boolean, animated: Boolean, selected: Boolean) {
        val sameModel = this.model === model
        this.model = model
        this.divider = divider
        val newState = EasygramAsrModelManager.getState(model)
        targetProgress = EasygramAsrModelManager.getProgress(model)
        val shouldAnimate = animated && sameModel && state != -1
        if (!shouldAnimate) {
            shownProgress = targetProgress
            lineAlpha = if (AsrDownloadButton.isLoadingState(newState)) 1f else 0f
        }
        button.setState(newState, shouldAnimate)
        state = newState
        val lid = EasygramAsrModels.LANG_ID == model.lang
        radio.visibility = if (lid) INVISIBLE else VISIBLE // nothing to choose: it is used whenever it is downloaded
        radio.setChecked(!lid && selected, shouldAnimate)

        if (lid) {
            title.text = model.title
        } else {
            val tierRes = when (model.tier) {
                EasygramAsrModels.TIER_LITE -> R.string.EasygramAsrTierLite
                EasygramAsrModels.TIER_OPTIMAL -> R.string.EasygramAsrTierOptimal
                else -> R.string.EasygramAsrTierMax
            }
            val tier = LocaleController.getString(tierRes)
            title.text = "$tier · ${model.title}"
        }

        val bytes = EasygramAsrModelManager.downloadSize(model)
        val size = AndroidUtilities.formatFileSize(bytes)
        var status: String
        var error = false
        when (state) {
            EasygramAsrModelManager.STATE_UPDATE -> {
                status = "${LocaleController.getString(R.string.EasygramAsrUpdateAvailable)} · $size"
            }
            EasygramAsrModelManager.STATE_READY -> {
                status = LocaleController.formatString(R.string.EasygramAsrDownloaded, size)
            }
            EasygramAsrModelManager.STATE_DOWNLOADING -> {
                status = LocaleController.formatString(
                    R.string.EasygramAsrDownloading,
                    (targetProgress * 100).toInt(),
                    AndroidUtilities.formatFileSize((bytes * targetProgress).toLong()),
                    size,
                )
            }
            EasygramAsrModelManager.STATE_QUEUED -> {
                status = LocaleController.formatString(R.string.EasygramAsrQueued, size)
            }
            else -> {
                val e = EasygramAsrModelManager.getLastError(model)
                error = e != EasygramAsrModelManager.ERROR_NONE
                status = when (e) {
                    EasygramAsrModelManager.ERROR_NETWORK -> LocaleController.getString(R.string.EasygramAsrErrorNetwork)
                    EasygramAsrModelManager.ERROR_NO_SPACE -> LocaleController.getString(R.string.EasygramAsrErrorNoSpace)
                    EasygramAsrModelManager.ERROR_CHECKSUM -> LocaleController.getString(R.string.EasygramAsrErrorChecksum)
                    EasygramAsrModelManager.ERROR_WIFI_REQUIRED -> LocaleController.getString(R.string.EasygramAsrErrorWifiRequired)
                    else -> LocaleController.formatString(R.string.EasygramAsrNotDownloaded, size)
                }
            }
        }
        if (state == EasygramAsrModelManager.STATE_UPDATE) {
            val lastError = EasygramAsrModelManager.getLastError(model)
            if (lastError != EasygramAsrModelManager.ERROR_NONE) {
                error = true
                val message = when (lastError) {
                    EasygramAsrModelManager.ERROR_NO_SPACE -> R.string.EasygramAsrErrorNoSpace
                    EasygramAsrModelManager.ERROR_CHECKSUM -> R.string.EasygramAsrErrorChecksum
                    EasygramAsrModelManager.ERROR_WIFI_REQUIRED -> R.string.EasygramAsrErrorWifiRequired
                    else -> R.string.EasygramAsrErrorNetwork
                }
                status += " · ${LocaleController.getString(message)}"
            }
        }
        val sb = StringBuilder(status)
        if (!error && !AsrDownloadButton.isLoadingState(state)) {
            if (model.punctuation) {
                sb.append(" · ").append(LocaleController.getString(R.string.EasygramAsrPunctuation))
            }
            if (model.tier != EasygramAsrModels.TIER_LITE && EasygramAsrSettings.isWeakDevice()) {
                sb.append(" · ").append(LocaleController.getString(R.string.EasygramAsrSlow))
            }
        }
        subtitle.text = sb
        subtitle.setTextColor(Theme.getColor(if (error) Theme.key_text_RedRegular else Theme.key_windowBackgroundWhiteGrayText2))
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
        // smooth progress (downloads report in steps) and fade the line in / out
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
            canvas.scale(1f, ease, 0f, y) // the line unfolds vertically, like the M3 indicator entering
            val active = Theme.multAlpha(accent, ease)
            val track = Theme.multAlpha(accent, .22f * ease)
            val progress = if (state == EasygramAsrModelManager.STATE_QUEUED) 0f else shownProgress
            if (LocaleController.isRTL) {
                canvas.scale(-1f, 1f, (left + right) / 2f, y)
            }
            if (M3ExpressiveLoader.enabled()) {
                M3ExpressiveLoader.drawWavyLinear(canvas, linePath, left, right, y, progress, linePaint, active, track, dp(2.2f).toFloat())
            } else {
                linePaint.color = track
                canvas.drawLine(left, y, right, y, linePaint)
                linePaint.color = active
                if (progress > 0f) {
                    canvas.drawLine(left, y, left + (right - left) * progress, y, linePaint)
                }
            }
            canvas.restore()
            animating = true // the wave travels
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
}
