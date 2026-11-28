/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.storage

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import org.telegram.easygram.archive.MessageArchiveStorage
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme

/**
 * Easygram storage cleanup helpers and dialogs extracted from [org.telegram.ui.CacheControlActivity].
 */
object EasygramStorageCleaner {

    data class CategoryCleanupSpec(
        val selection: BooleanArray,
        val messageResId: Int,
    )

    @JvmStatic
    fun showPackageStorageAction(
        fragment: BaseFragment,
        currentAccount: Int,
        category: PackageStorageUsage.Category?,
        usage: PackageStorageUsage?,
        onClearDatabase: Runnable,
        onClearCache: Utilities.Callback2<BooleanArray, Boolean>,
        onRefreshPackageStorage: Runnable,
    ) {
        val parentActivity = fragment.parentActivity ?: return
        if (category == null || !category.canClear()) {
            return
        }
        if (category == PackageStorageUsage.Category.ARCHIVED_MEDIA) {
            showClearMessageArchiveDialog(fragment, currentAccount, usage, onRefreshPackageStorage)
            return
        }
        if (category == PackageStorageUsage.Category.MESSAGE_DATABASES) {
            onClearDatabase.run()
            return
        }
        val spec = buildCategoryCleanupSpec(category) ?: return
        fragment.showDialog(
            AlertDialog.Builder(parentActivity)
                .setTitle(LocaleController.getString(category.label))
                .setMessage(LocaleController.getString(spec.messageResId))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .setPositiveButton(LocaleController.getString(R.string.CacheClear)) { _, _ ->
                    onClearCache.run(spec.selection, false)
                }
                .create(),
        )
    }

    @JvmStatic
    fun showClearMessageArchiveDialog(
        fragment: BaseFragment,
        currentAccount: Int,
        usage: PackageStorageUsage?,
        onRefreshPackageStorage: Runnable,
    ) {
        val parentActivity = fragment.parentActivity ?: return
        val builder = AlertDialog.Builder(parentActivity)
        builder.setTitle(LocaleController.getString(R.string.ClearMessageArchive))
        builder.setMessage(formatArchiveCleanupMessage(parentActivity, currentAccount, usage))
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null)
        builder.setPositiveButton(LocaleController.getString(R.string.CacheClear)) { _, _ ->
            val activity = fragment.parentActivity ?: return@setPositiveButton
            val archiveProgress = AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER)
            archiveProgress.setCanCancel(false)
            archiveProgress.showDelayed(500)
            val onComplete = Utilities.Callback<Boolean> { success ->
                archiveProgress.dismiss()
                val activeActivity = fragment.parentActivity ?: return@Callback
                onRefreshPackageStorage.run()
                if (!success) {
                    val error = AlertDialog.Builder(activeActivity)
                    error.setMessage(LocaleController.getString(R.string.ErrorOccurred))
                    error.setPositiveButton(LocaleController.getString(R.string.OK), null)
                    fragment.showDialog(error.create())
                }
            }
            MessageArchiveStorage.getInstance(currentAccount).clearMessageArchive(onComplete)
        }
        val dialog = builder.create()
        fragment.showDialog(dialog)
        val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        if (button is TextView) {
            button.setTextColor(Theme.getColor(Theme.key_text_RedBold))
        }
    }

    @JvmStatic
    fun formatArchiveCleanupMessage(
        context: Context,
        currentAccount: Int,
        usage: PackageStorageUsage?,
    ): CharSequence {
        val baseMessage = LocaleController.getString(R.string.ClearMessageArchiveConfirm)
        if (usage == null) {
            return baseMessage
        }
        return buildArchiveCleanupMessage(
            baseMessage = baseMessage,
            currentAccount = currentAccount,
            maxAccounts = UserConfig.MAX_ACCOUNT_COUNT,
            archivedMediaByAccount = usage.archivedMediaByAccount,
            unassignedArchiveMedia = usage.unassignedArchiveMedia,
            isValidAccount = { account -> UserConfig.isValidAccount(account) },
            accountLabel = { account ->
                val user = UserConfig.getInstance(account).currentUser
                if (user == null) {
                    LocaleController.formatString("ArchiveAccountSlot", R.string.ArchiveAccountSlot, account + 1)
                } else {
                    UserObject.getUserName(user)
                }
            },
            formatCurrentAccountLabel = { label ->
                LocaleController.formatString("ArchiveCurrentAccount", R.string.ArchiveCurrentAccount, label)
            },
            unassignedLabel = LocaleController.getString(R.string.ArchiveUnassignedFiles),
            formatSize = { size -> Formatter.formatFileSize(context, size) },
        )
    }

    @JvmStatic
    fun formatColoredPackageLabel(
        text: String,
        category: PackageStorageUsage.Category?,
        resourcesProvider: Theme.ResourcesProvider?,
    ): CharSequence {
        if (category == null) {
            return text
        }
        val coloredLabel = SpannableString("●  $text")
        coloredLabel.setSpan(
            ForegroundColorSpan(Theme.getColor(category.colorKey(), resourcesProvider)),
            0,
            1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        return coloredLabel
    }

    @JvmStatic
    fun computeSectionPercent(itemSize: Long, displayedStorageTotal: Long): Int {
        return if (displayedStorageTotal == 0L) {
            0
        } else {
            Math.round(100.0 * itemSize / displayedStorageTotal).toInt()
        }
    }

    @JvmStatic
    fun computeClearDirCount(selection: BooleanArray, includePublicMedia: Boolean): Int {
        val publicWeight = if (includePublicMedia) 2 else 1
        return (if (selection[0]) publicWeight else 0) +
            (if (selection[1]) publicWeight else 0) +
            (if (selection[2]) 2 else 0) +
            (if (selection[3]) 2 else 0) +
            (if (selection[4]) 1 else 0) +
            (if (selection[5]) 2 else 0) +
            (if (selection[6]) 1 else 0) +
            (if (selection[7]) 1 else 0) +
            (if (selection[8]) 1 else 0) +
            (if (selection[9]) 1 else 0)
    }

    internal fun buildCategoryCleanupSpec(category: PackageStorageUsage.Category): CategoryCleanupSpec? {
        val selection = BooleanArray(10)
        val messageResId = when (category) {
            PackageStorageUsage.Category.MEDIA -> {
                selection.fill(true, 0, 6)
                R.string.StorageUsageInfo
            }
            PackageStorageUsage.Category.CACHE -> {
                selection.fill(true, 6, 9)
                R.string.PackageStorageClearCacheConfirm
            }
            PackageStorageUsage.Category.LOGS -> {
                selection[9] = true
                R.string.PackageStorageClearLogsConfirm
            }
            else -> return null
        }
        return CategoryCleanupSpec(selection, messageResId)
    }

    internal fun buildArchiveCleanupMessage(
        baseMessage: String,
        currentAccount: Int,
        maxAccounts: Int,
        archivedMediaByAccount: LongArray,
        unassignedArchiveMedia: Long,
        isValidAccount: (Int) -> Boolean,
        accountLabel: (Int) -> String,
        formatCurrentAccountLabel: (String) -> String,
        unassignedLabel: String,
        formatSize: (Long) -> String,
    ): String {
        val message = StringBuilder(baseMessage)
        message.append("\n")
        for (account in 0 until maxAccounts) {
            val size = archivedMediaByAccount[account]
            if (account == currentAccount || size > 0L || isValidAccount(account)) {
                var label = accountLabel(account)
                if (account == currentAccount) {
                    label = formatCurrentAccountLabel(label)
                }
                message.append("\n").append(label).append(" — ").append(formatSize(size))
            }
        }
        if (unassignedArchiveMedia > 0L) {
            message.append("\n").append(unassignedLabel).append(" — ").append(formatSize(unassignedArchiveMedia))
        }
        return message.toString()
    }
}
