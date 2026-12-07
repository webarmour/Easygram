/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.easygram.settings.AccountOrderHelper
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ActionBar.ThemeBind
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper

/**
 * Reorderable account list shown inside [org.telegram.ui.MainTabsActivity]'s Profile long-press popup
 * when more than one account is logged in. Users can long-press any account row or drag its handle
 * to reorder accounts, mirroring Easygram's reorderable settings lists.
 */
@SuppressLint("ViewConstructor")
class ReorderableAccountListView(
    context: Context,
    initialAccounts: List<Int>,
    private val currentAccount: Int,
    private val themeResourcesProvider: Theme.ResourcesProvider?,
    private val onSelectAccount: AccountClickListener
) : RecyclerView(context) {

    fun interface AccountClickListener {
        fun onAccountClick(account: Int)
    }

    private val accounts = ArrayList<Int>(initialAccounts)
    private val accountAdapter = AccountAdapter()
    private val touchHelper: ItemTouchHelper

    init {
        layoutManager = object : LinearLayoutManager(context, VERTICAL, false) {
            override fun canScrollVertically(): Boolean = false
            override fun canScrollHorizontally(): Boolean = false
        }
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isNestedScrollingEnabled = false
        clipToPadding = false
        clipChildren = false
        adapter = accountAdapter

        touchHelper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun isLongPressDragEnabled(): Boolean = true

            override fun isItemViewSwipeEnabled(): Boolean = false

            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int = makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)

            override fun onMove(
                recyclerView: RecyclerView,
                source: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val fromPos = source.adapterPosition
                val toPos = target.adapterPosition
                if (fromPos !in accounts.indices || toPos !in accounts.indices || fromPos == toPos) {
                    return false
                }
                val moved = accounts.removeAt(fromPos)
                accounts.add(toPos, moved)
                accountAdapter.notifyItemMoved(fromPos, toPos)
                AccountOrderHelper.applyOrder(accounts)
                try {
                    val haptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                    } else {
                        HapticFeedbackConstants.CLOCK_TICK
                    }
                    performHapticFeedback(haptic, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
                } catch (_: Exception) {
                }
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            }

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    viewHolder?.itemView?.let { item ->
                        item.cancelPendingInputEvents()
                        item.isPressed = false
                        item.animate().cancel()
                        item.animate().scaleX(1.02f).scaleY(1.02f).setDuration(140).start()
                        item.elevation = dp(4f).toFloat()
                        item.setBackgroundColor(getThemedColor(Theme.key_actionBarDefaultSubmenuBackground))
                    }
                    try {
                        performHapticFeedback(
                            HapticFeedbackConstants.LONG_PRESS,
                            HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                        )
                    } catch (_: Exception) {
                    }
                }
                super.onSelectedChanged(viewHolder, actionState)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                parent?.requestDisallowInterceptTouchEvent(false)
                val item = viewHolder.itemView
                item.isPressed = false
                item.animate().cancel()
                item.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                item.elevation = 0f
                if (item is AccountRowView) {
                    item.applySelectorBackground()
                }
            }
        })
        touchHelper.attachToRecyclerView(this)
    }

    private fun getThemedColor(key: Int): Int = Theme.getColor(key, themeResourcesProvider)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val exactHeight = accounts.size * dp(ROW_HEIGHT_DP.toFloat())
        super.onMeasure(
            widthSpec,
            MeasureSpec.makeMeasureSpec(exactHeight, MeasureSpec.EXACTLY)
        )
    }

    private inner class AccountViewHolder(val row: AccountRowView) : RecyclerView.ViewHolder(row)

    private inner class AccountAdapter : RecyclerView.Adapter<AccountViewHolder>() {
        override fun getItemCount(): Int = accounts.size

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(viewGroup: ViewGroup, viewType: Int): AccountViewHolder {
            val row = AccountRowView(viewGroup.context)
            row.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ROW_HEIGHT_DP.toFloat())
            )
            val holder = AccountViewHolder(row)
            row.setOnClickListener {
                val adapterPos = holder.adapterPosition
                if (adapterPos in accounts.indices) {
                    onSelectAccount.onAccountClick(accounts[adapterPos])
                }
            }
            row.moveHandle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    if (holder.adapterPosition != NO_POSITION) {
                        this@ReorderableAccountListView.parent?.requestDisallowInterceptTouchEvent(true)
                        touchHelper.startDrag(holder)
                    }
                    true
                } else {
                    false
                }
            }
            return holder
        }

        override fun onBindViewHolder(holder: AccountViewHolder, position: Int) {
            val account = accounts[position]
            holder.row.bind(account, account == currentAccount)
        }
    }

    private inner class AccountRowView(context: Context) : LinearLayout(context) {
        private var isSelectedAccount = false
        private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val avatarContainer: FrameLayout
        private val avatarView: BackupImageView
        private val avatarDrawable = AvatarDrawable()
        private val nameView: TextView
        val moveHandle: ImageView

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            applySelectorBackground()

            avatarContainer = object : FrameLayout(context) {
                override fun dispatchDraw(canvas: Canvas) {
                    if (isSelectedAccount) {
                        selectedPaint.style = Paint.Style.STROKE
                        selectedPaint.strokeWidth = dp(1.33f).toFloat()
                        selectedPaint.color = getThemedColor(Theme.key_featuredStickers_addButton)
                        canvas.drawCircle(width / 2f, height / 2f, dp(16f).toFloat(), selectedPaint)
                    }
                    super.dispatchDraw(canvas)
                }
            }
            avatarView = BackupImageView(context).apply {
                setRoundRadius(dp(16f))
            }
            avatarContainer.addView(avatarView, LayoutHelper.createFrame(32, 32, Gravity.CENTER))

            nameView = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                ThemeBind.textColor(this, Theme.key_dialogTextBlack, themeResourcesProvider)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                gravity = (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL
            }

            moveHandle = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageResource(R.drawable.list_reorder)
                colorFilter = PorterDuffColorFilter(
                    getThemedColor(Theme.key_stickers_menu),
                    PorterDuff.Mode.MULTIPLY
                )
                isFocusable = false
            }

            if (LocaleController.isRTL) {
                addView(moveHandle, LayoutHelper.createLinear(40, ROW_HEIGHT_DP, Gravity.CENTER_VERTICAL, 4, 0, 0, 0))
                addView(nameView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 4, 0, 13, 0))
                addView(avatarContainer, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 0, 0, 12, 0))
            } else {
                addView(avatarContainer, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 12, 0, 0, 0))
                addView(nameView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 13, 0, 4, 0))
                addView(moveHandle, LayoutHelper.createLinear(40, ROW_HEIGHT_DP, Gravity.CENTER_VERTICAL, 0, 0, 4, 0))
            }
        }

        fun applySelectorBackground() {
            ThemeBind.selectorBackground(
                this,
                Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 0, 0),
                null,
                ThemeBind.of(Theme.key_listSelector),
                themeResourcesProvider
            )
        }

        fun bind(account: Int, selected: Boolean) {
            isSelectedAccount = selected
            val user = UserConfig.getInstance(account).currentUser
            avatarDrawable.setInfo(user)
            val avatarScale = if (selected) 0.833f else 1f
            avatarView.scaleX = avatarScale
            avatarView.scaleY = avatarScale
            avatarView.imageReceiver.setCurrentAccount(account)
            avatarView.setForUserOrChat(user, avatarDrawable)
            nameView.text = UserObject.getUserName(user)
            avatarContainer.invalidate()
        }
    }

    companion object {
        const val ROW_HEIGHT_DP = 48
        const val POPUP_WIDTH_DP = 248
    }
}
