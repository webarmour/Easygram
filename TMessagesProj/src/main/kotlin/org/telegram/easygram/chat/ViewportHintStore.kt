/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.MessagesController
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.Cells.ProfileSearchCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.LaunchActivity
import kotlin.math.abs

object ViewportHintStore {

    const val DWELL_MS: Long = 3_000L
    const val WINDOW_MS: Long = 24L * 60L * 60L * 1000L

    private const val PREFS_NAME = "ui_viewport_cache"
    internal const val DRIFT_TOLERANCE_MS = 60_000L

    internal interface EntryStorage {
        fun loadAll(): Map<String, Any?>?
        fun putLong(key: String, value: Long)
        fun remove(key: String)
        fun removeAll(keys: Collection<String>)
    }

    internal class TimedEntryMap(
        private val storage: EntryStorage,
        private val windowMs: Long = WINDOW_MS,
        private val driftToleranceMs: Long = DRIFT_TOLERANCE_MS
    ) {
        private val lock = Any()
        private var cache: HashMap<String, Long>? = null

        private fun ensureCacheLocked(now: Long): HashMap<String, Long> {
            cache?.let { return it }
            val loaded = HashMap<String, Long>()
            val all = storage.loadAll()
            if (all != null) {
                var expiredKeys: ArrayList<String>? = null
                for ((key, value) in all) {
                    val expiresAt = value as? Long ?: continue
                    if (expiresAt > now) {
                        loaded[key] = expiresAt
                    } else {
                        if (expiredKeys == null) {
                            expiredKeys = ArrayList()
                        }
                        expiredKeys.add(key)
                    }
                }
                if (expiredKeys != null) {
                    storage.removeAll(expiredKeys)
                }
            }
            cache = loaded
            return loaded
        }

        fun isActive(key: String, now: Long): Boolean {
            synchronized(lock) {
                val map = ensureCacheLocked(now)
                val expiresAt = map[key] ?: return false
                if (now >= expiresAt) {
                    map.remove(key)
                    storage.remove(key)
                    return false
                }
                if (expiresAt - now > windowMs + driftToleranceMs) {
                    val clamped = now + windowMs
                    map[key] = clamped
                    storage.putLong(key, clamped)
                }
                return true
            }
        }

        fun mark(key: String, now: Long) {
            val expiresAt = now + windowMs
            synchronized(lock) {
                val map = ensureCacheLocked(now)
                map[key] = expiresAt
                storage.putLong(key, expiresAt)
            }
        }
    }

    private fun prefs(): SharedPreferences? {
        val context = ApplicationLoader.applicationContext ?: return null
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val entries = TimedEntryMap(object : EntryStorage {
        override fun loadAll(): Map<String, Any?>? = prefs()?.all

        override fun putLong(key: String, value: Long) {
            prefs()?.edit()?.putLong(key, value)?.apply()
        }

        override fun remove(key: String) {
            prefs()?.edit()?.remove(key)?.apply()
        }

        override fun removeAll(keys: Collection<String>) {
            val preferences = prefs() ?: return
            val editor = preferences.edit()
            for (key in keys) {
                editor.remove(key)
            }
            editor.apply()
        }
    })

    internal fun scopeKey(account: Int, scopeId: Long): String = "d_${account}_${scopeId}"

    internal fun queryKey(account: Int): String = "s_${account}"

    @JvmStatic
    fun hasScopeTag(account: Int, scopeId: Long): Boolean {
        return entries.isActive(scopeKey(account, scopeId), System.currentTimeMillis())
    }

    @JvmStatic
    fun markScopeTag(account: Int, scopeId: Long) {
        entries.mark(scopeKey(account, scopeId), System.currentTimeMillis())
    }

    @JvmStatic
    fun hasQueryTag(account: Int): Boolean {
        return entries.isActive(queryKey(account), System.currentTimeMillis())
    }

    @JvmStatic
    fun markQueryTag(account: Int) {
        entries.mark(queryKey(account), System.currentTimeMillis())
    }

    @JvmStatic
    fun matchesItemView(view: View?): Boolean {
        if (view is ChatMessageCell) {
            val msg = view.messageObject
            return msg != null && msg.isSponsored()
        }
        if (view is ProfileSearchCell) {
            return view.hasMetaTag()
        }
        return false
    }

    @JvmStatic
    fun pruneAdapterItems(account: Int, scopeId: Long, adapter: RecyclerView.Adapter<*>?) {
        markScopeTag(account, scopeId)
        MessagesController.getInstance(account).clearDialogExtras(scopeId)
        val chatAdapter = adapter as? ChatActivity.ChatActivityAdapter ?: return
        val messages = chatAdapter.messages ?: return
        var removedAny = false
        for (i in messages.size - 1 downTo 0) {
            val msg = messages[i]
            if (msg != null && msg.isSponsored()) {
                messages.removeAt(i)
                removedAny = true
                if (!chatAdapter.isFiltered && !chatAdapter.isFrozen) {
                    chatAdapter.notifyItemRemoved(chatAdapter.messagesStartRow + i)
                }
            }
        }
        if (removedAny && (chatAdapter.isFiltered || chatAdapter.isFrozen)) {
            chatAdapter.notifyDataSetChanged()
        }
    }

    @JvmStatic
    fun refreshActiveList(account: Int, scopeId: Long) {
        val lastFragment = LaunchActivity.getSafeLastFragment()
        if (lastFragment is ChatActivity && lastFragment.currentAccount == account && lastFragment.dialogId == scopeId) {
            val listView = lastFragment.chatListView
            if (listView != null) {
                pruneAdapterItems(account, scopeId, listView.adapter)
            }
        }
    }

    class TouchDwellMonitor(
        context: Context,
        private val cancelCallback: CancelCallback,
        private val onTriggered: Runnable
    ) {
        fun interface CancelCallback {
            fun cancelGesture(cancelEvent: MotionEvent)
        }

        private val touchSlop: Float = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var downX = 0f
        private var downY = 0f
        private var tracking = false
        private var swallowing = false
        private var dispatchingCancel = false

        private val dwellRunnable = Runnable {
            if (!tracking) {
                return@Runnable
            }
            tracking = false
            swallowing = true
            val now = SystemClock.uptimeMillis()
            val cancelEvent = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            dispatchingCancel = true
            try {
                cancelCallback.cancelGesture(cancelEvent)
            } finally {
                dispatchingCancel = false
                cancelEvent.recycle()
            }
            onTriggered.run()
        }

        fun onTouchEvent(ev: MotionEvent, canStart: Boolean): Boolean {
            if (dispatchingCancel) {
                return false
            }
            val action = ev.actionMasked
            if (swallowing) {
                if (action == MotionEvent.ACTION_DOWN) {
                    swallowing = false
                } else {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        swallowing = false
                    }
                    return true
                }
            }
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    cancel()
                    if (canStart) {
                        downX = ev.rawX
                        downY = ev.rawY
                        tracking = true
                        AndroidUtilities.runOnUIThread(dwellRunnable, DWELL_MS)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    cancel()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (tracking) {
                        if (ev.pointerCount > 1 ||
                            abs(ev.rawX - downX) > touchSlop ||
                            abs(ev.rawY - downY) > touchSlop
                        ) {
                            cancel()
                        }
                    }
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    cancel()
                }
            }
            return false
        }

        fun cancel() {
            tracking = false
            AndroidUtilities.cancelRunOnUIThread(dwellRunnable)
        }

        fun reset() {
            cancel()
            swallowing = false
        }
    }
}
