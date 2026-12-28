/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.updater

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.noties.markwon.Markwon
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.ButtonWithCounterView

/** Release notes shown before downloading an Easygram update. */
internal class EasygramUpdateSheet(
    context: Context,
    version: String,
    notes: String?,
    downloaded: Boolean,
    update: Runnable
) : BottomSheet(context, false) {

    init {
        setCanDismissWithSwipe(false)

        val isDark = Theme.isCurrentThemeDark()
        val bgColor = Theme.getColor(Theme.key_dialogBackground, resourcesProvider)
        val primaryTextColor = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider)
        setBackgroundColor(bgColor)
        fixNavigationBar(bgColor)

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL

        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // Keep both actions visible even with long GitHub release notes.
                var maxHeight = AndroidUtilities.displaySize.y / 2
                if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                    maxHeight = minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
                }
                super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                )
            }
        }
        scroll.isFillViewport = false
        val details = LinearLayout(context)
        details.orientation = LinearLayout.VERTICAL
        details.setPadding(AndroidUtilities.dp(23f), 0, AndroidUtilities.dp(23f), AndroidUtilities.dp(16f))
        scroll.addView(details)
        content.addView(
            scroll,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
        )

        val logo = ImageView(context)
        logo.setImageResource(
            if (isDark) R.mipmap.ic_easygram_bloom_blue_dark_round
            else R.mipmap.ic_easygram_bloom_blue_light_round
        )
        logo.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        details.addView(
            logo,
            LayoutHelper.createLinear(96, 96, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 12)
        )

        val title = text(context, 20, primaryTextColor)
        title.typeface = AndroidUtilities.bold()
        title.gravity = Gravity.CENTER
        title.text = "${context.getString(R.string.AppName)} $version"
        details.addView(
            title,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
        )

        val changelog = text(context, 14, primaryTextColor)
        changelog.setLinkTextColor(Theme.getColor(Theme.key_dialogTextLink, resourcesProvider))
        changelog.movementMethod = AndroidUtilities.LinkMovementMethodMy()
        val body = if (notes.isNullOrBlank()) {
            context.getString(R.string.EasygramReleaseNotesEmpty)
        } else {
            notes
        }
        // Reuse the project's Markdown renderer: headings, lists, emphasis and links.
        Markwon.create(context).setMarkdown(changelog, body)
        details.addView(
            changelog,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 20f, 0f, 0f)
        )

        val download = ButtonWithCounterView(context, true, resourcesProvider).apply {
            setRound()
            setText(
                LocaleController.getString(
                    if (downloaded) R.string.AppUpdateNow else R.string.AppUpdateDownloadNow
                ),
                false
            )
            setOnClickListener {
                dismiss()
                update.run()
            }
        }
        content.addView(
            download,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 20f, 12f, 20f, 0f)
        )

        val later = ButtonWithCounterView(context, false, resourcesProvider).apply {
            setRound()
            setText(LocaleController.getString(R.string.AppUpdateRemindMeLater), false)
            setOnClickListener { dismiss() }
        }
        content.addView(
            later,
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 20f, 8f, 20f, 12f)
        )
        setCustomView(content)
    }

    private fun text(context: Context, size: Int, textColor: Int): TextView =
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
            setTextColor(textColor)
        }
}
