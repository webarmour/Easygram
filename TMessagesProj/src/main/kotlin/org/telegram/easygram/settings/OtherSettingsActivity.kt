/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.HeaderCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import java.util.Collections

/** Easygram settings for optional app integrations, stories, navigation, and photo viewer menu. */
class OtherSettingsActivity : BaseFragment() {

    private var listView: RecyclerListView? = null
    private var adapter: ListAdapter? = null
    private var itemTouchHelper: ItemTouchHelper? = null

    private var headerRow = 0
    private var galleryRow = 0
    private var galleryInfoRow = 0
    private var sendMediaHdRow = 0
    private var sendMediaHdInfoRow = 0
    private var galleryCameraRow = 0
    private var galleryCameraInfoRow = 0
    private var hideKeyboardOnScrollRow = 0
    private var hideKeyboardOnScrollInfoRow = 0
    private var disableStoriesRow = 0
    private var storiesInfoRow = 0
    private var navHeaderRow = 0
    private var navLabelsRow = 0
    private var navStartRow = 0
    private var navEndRow = 0
    private var navInfoRow = 0
    private var photoMenuHeaderRow = 0
    private var photoMenuStartRow = 0
    private var photoMenuEndRow = 0
    private var photoMenuInfoRow = 0
    private var diagnosticsHeaderRow = 0
    private var diagnosticsEnabledRow = 0
    private var diagnosticsInfoRow = 0
    private var rowCount = 0

    private val navItems = ArrayList<Int>()
    private val photoMenuItems = ArrayList<Int>()

    private fun preferences(): SharedPreferences = EasygramPreferences.mainConfig()

    private fun getSelectedGalleryLabel(): String {
        val packageName = preferences().getString(EasygramPreferences.DEFAULT_GALLERY_PACKAGE, null)
            ?: return LocaleController.getString(R.string.EasygramBuiltInGallery)
        if (EasygramPreferences.EMBEDDED_PHOTO_PICKER == packageName) {
            return LocaleController.getString(R.string.EasygramEmbeddedPhotoPicker)
        }
        return try {
            val pm = parentActivity?.packageManager
                ?: return LocaleController.getString(R.string.EasygramBuiltInGallery)
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            LocaleController.getString(R.string.EasygramBuiltInGallery)
        }
    }

    private fun updateRows() {
        rowCount = 0
        headerRow = rowCount++
        galleryRow = rowCount++
        galleryInfoRow = rowCount++
        sendMediaHdRow = rowCount++
        sendMediaHdInfoRow = rowCount++
        galleryCameraRow = rowCount++
        galleryCameraInfoRow = rowCount++
        hideKeyboardOnScrollRow = rowCount++
        hideKeyboardOnScrollInfoRow = rowCount++
        disableStoriesRow = rowCount++
        storiesInfoRow = rowCount++
        navHeaderRow = rowCount++
        navLabelsRow = rowCount++
        navStartRow = rowCount
        rowCount += navItems.size
        navEndRow = rowCount
        navInfoRow = rowCount++
        photoMenuHeaderRow = rowCount++
        photoMenuStartRow = rowCount
        rowCount += photoMenuItems.size
        photoMenuEndRow = rowCount
        photoMenuInfoRow = rowCount++
        diagnosticsHeaderRow = rowCount++
        diagnosticsEnabledRow = rowCount++
        diagnosticsInfoRow = rowCount++
    }

    override fun onFragmentCreate(): Boolean {
        navItems.clear()
        navItems.addAll(EasygramPreferences.getTabOrder(preferences()))
        photoMenuItems.clear()
        photoMenuItems.addAll(EasygramPreferences.getPhotoMenuOrder(preferences()))
        updateRows()
        return super.onFragmentCreate()
    }

    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(LocaleController.getString(R.string.EasygramOther))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val root = FrameLayout(context)
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))

        val recyclerView = RecyclerListView(context)
        recyclerView.layoutManager = LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)
        val listAdapter = ListAdapter(context)
        recyclerView.adapter = listAdapter
        recyclerView.isVerticalScrollBarEnabled = false
        root.addView(recyclerView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        listView = recyclerView
        adapter = listAdapter

        val touchHelper = ItemTouchHelper(
            ReorderTouchHelperCallback(
                listView = recyclerView,
                draggableViewTypes = DRAGGABLE_VIEW_TYPES,
                onMoveItem = ::handleReorderMove
            )
        )
        touchHelper.attachToRecyclerView(recyclerView)
        itemTouchHelper = touchHelper

        recyclerView.setOnItemClickListener { view, position ->
            when {
                position == galleryRow -> showGalleryChooser()
                position == sendMediaHdRow -> {
                    val current = preferences().getBoolean(EasygramPreferences.KEY_SEND_MEDIA_HD, SharedConfig.photoHighQualityDefault)
                    val next = !current
                    preferences().edit().putBoolean(EasygramPreferences.KEY_SEND_MEDIA_HD, next).apply()
                    SharedConfig.photoHighQualityDefault = next
                    preferences().edit().putBoolean("photoHighQualityDefault", next).apply()
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                }
                position == galleryCameraRow -> {
                    val next = !EasygramPreferences.isHideGalleryCameraEnabled()
                    EasygramPreferences.setHideGalleryCameraEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                }
                position == hideKeyboardOnScrollRow -> {
                    val next = !EasygramPreferences.isHideKeyboardOnScrollEnabled()
                    EasygramPreferences.setHideKeyboardOnScrollEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                }
                position == disableStoriesRow -> {
                    val current = preferences().getBoolean(EasygramPreferences.KEY_DISABLE_STORIES, false)
                    val next = !current
                    preferences().edit().putBoolean(EasygramPreferences.KEY_DISABLE_STORIES, next).apply()
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.storiesUpdated)
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.storiesEnabledUpdate)
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.mainTabsLayoutChanged)
                }
                position == navLabelsRow -> {
                    val next = !EasygramPreferences.isHideNavLabelsEnabled()
                    EasygramPreferences.setHideNavLabelsEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.mainTabsLayoutChanged)
                }
                position in navStartRow until navEndRow -> {
                    val index = navItems[position - navStartRow]
                    if (view is ReorderCheckCell) {
                        toggleTab(index, view)
                    }
                }
                position in photoMenuStartRow until photoMenuEndRow -> {
                    val index = photoMenuItems[position - photoMenuStartRow]
                    if (view is ReorderCheckCell) {
                        val current = EasygramPreferences.isPhotoMenuItemEnabled(index, preferences())
                        val next = !current
                        EasygramPreferences.setPhotoMenuItemEnabled(index, next, preferences())
                        view.setChecked(next)
                    }
                }
                position == diagnosticsEnabledRow -> {
                    val next = !EasygramPreferences.isDiagnosticsEnabled()
                    EasygramPreferences.setDiagnosticsEnabled(next)
                    if (view is TextCheckCell) {
                        view.isChecked = next
                    }
                }
            }
        }

        fragmentView = root
        return root
    }

    private fun handleReorderMove(viewType: Int, fromPos: Int, toPos: Int): Boolean {
        if (viewType == VIEW_TYPE_NAV_REORDER &&
            fromPos in navStartRow until navEndRow &&
            toPos in navStartRow until navEndRow
        ) {
            val fromIdx = fromPos - navStartRow
            val toIdx = toPos - navStartRow
            Collections.swap(navItems, fromIdx, toIdx)
            EasygramPreferences.saveTabOrder(preferences(), navItems)
            adapter?.notifyItemMoved(fromPos, toPos)
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.mainTabsLayoutChanged)
            return true
        } else if (viewType == VIEW_TYPE_PHOTO_MENU_REORDER &&
            fromPos in photoMenuStartRow until photoMenuEndRow &&
            toPos in photoMenuStartRow until photoMenuEndRow
        ) {
            val fromIdx = fromPos - photoMenuStartRow
            val toIdx = toPos - photoMenuStartRow
            Collections.swap(photoMenuItems, fromIdx, toIdx)
            EasygramPreferences.savePhotoMenuOrder(preferences(), photoMenuItems)
            adapter?.notifyItemMoved(fromPos, toPos)
            return true
        }
        return false
    }

    private fun toggleTab(index: Int, cell: ReorderCheckCell) {
        val prefs = preferences()
        val current = EasygramPreferences.isTabEnabled(index, prefs, currentAccount)
        val enabledCount = EasygramPreferences.getEnabledTabsCount(prefs, currentAccount)
        when (EasygramPreferences.evaluateTabToggle(index, current, enabledCount)) {
            EasygramPreferences.TabToggleResult.LOCKED_SETTINGS -> return
            EasygramPreferences.TabToggleResult.MIN_ONE_REQUIRED -> {
                BulletinFactory.of(this).createSimpleBulletin(
                    R.drawable.msg_info,
                    LocaleController.getString(R.string.EasygramNavMinError)
                ).show()
                return
            }
            EasygramPreferences.TabToggleResult.ALLOWED -> Unit
        }
        val next = !current
        val editor = prefs.edit()
        when (index) {
            EasygramPreferences.INDEX_CHATS -> editor.putBoolean(EasygramPreferences.KEY_TAB_CHATS, next)
            EasygramPreferences.INDEX_CONTACTS -> editor.putBoolean(EasygramPreferences.KEY_TAB_CONTACTS, next)
            EasygramPreferences.INDEX_CALLS -> {
                editor.putBoolean(EasygramPreferences.KEY_TAB_CALLS, next)
                UserConfig.getInstance(currentAccount).setShowCallsTab(next)
            }
            EasygramPreferences.INDEX_PROFILE -> editor.putBoolean(EasygramPreferences.KEY_TAB_PROFILE, next)
            EasygramPreferences.INDEX_NEWS -> editor.putBoolean(EasygramPreferences.KEY_TAB_NEWS, next)
        }
        editor.apply()
        cell.setChecked(next)
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.mainTabsLayoutChanged)
    }

    private fun showGalleryChooser() {
        val activity = parentActivity ?: return
        val packageManager = activity.packageManager
        val uniqueApps = LinkedHashMap<String, ResolveInfo>()
        val mediaTypes = arrayOf("image/*", "video/*", "*/*")
        for (mediaType in mediaTypes) {
            val queryIntent = Intent(Intent.ACTION_GET_CONTENT).apply { type = mediaType }
            val resolved = packageManager.queryIntentActivities(queryIntent, PackageManager.MATCH_DEFAULT_ONLY)
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName
                if (pkg != null && !uniqueApps.containsKey(pkg)) {
                    uniqueApps[pkg] = info
                }
            }
        }
        val apps = ArrayList(uniqueApps.values)
        apps.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.loadLabel(packageManager).toString() })

        val labels = Array<CharSequence>(apps.size + 2) { i ->
            when (i) {
                0 -> LocaleController.getString(R.string.EasygramBuiltInGallery)
                1 -> LocaleController.getString(R.string.EasygramEmbeddedPhotoPicker)
                else -> apps[i - 2].loadLabel(packageManager).toString()
            }
        }

        val builder = AlertDialog.Builder(activity)
        builder.setTitle(LocaleController.getString(R.string.EasygramDefaultGallery))
        builder.setItems(labels) { _, index ->
            val editor = preferences().edit()
            when (index) {
                0 -> editor.remove(EasygramPreferences.DEFAULT_GALLERY_PACKAGE)
                1 -> editor.putString(EasygramPreferences.DEFAULT_GALLERY_PACKAGE, EasygramPreferences.EMBEDDED_PHOTO_PICKER)
                else -> editor.putString(EasygramPreferences.DEFAULT_GALLERY_PACKAGE, apps[index - 2].activityInfo.packageName)
            }
            editor.apply()
            adapter?.notifyItemChanged(galleryRow)
        }
        builder.show()
    }

    private inner class ListAdapter(private val mContext: Context) : RecyclerListView.SelectionAdapter() {

        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean {
            val type = holder.itemViewType
            return type == VIEW_TYPE_SETTINGS || type == VIEW_TYPE_CHECK ||
                type == VIEW_TYPE_NAV_REORDER || type == VIEW_TYPE_PHOTO_MENU_REORDER
        }

        override fun getItemCount(): Int = rowCount

        override fun getItemViewType(position: Int): Int {
            if (position == headerRow || position == navHeaderRow ||
                position == photoMenuHeaderRow || position == diagnosticsHeaderRow
            ) {
                return VIEW_TYPE_HEADER
            }
            if (position == galleryRow) {
                return VIEW_TYPE_SETTINGS
            }
            if (position == galleryInfoRow || position == sendMediaHdInfoRow || position == galleryCameraInfoRow ||
                position == hideKeyboardOnScrollInfoRow || position == storiesInfoRow ||
                position == navInfoRow || position == photoMenuInfoRow || position == diagnosticsInfoRow
            ) {
                return VIEW_TYPE_INFO
            }
            if (position == sendMediaHdRow || position == galleryCameraRow ||
                position == hideKeyboardOnScrollRow || position == disableStoriesRow ||
                position == navLabelsRow || position == diagnosticsEnabledRow
            ) {
                return VIEW_TYPE_CHECK
            }
            if (position in navStartRow until navEndRow) {
                return VIEW_TYPE_NAV_REORDER
            }
            if (position in photoMenuStartRow until photoMenuEndRow) {
                return VIEW_TYPE_PHOTO_MENU_REORDER
            }
            return VIEW_TYPE_HEADER
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view: View = when (viewType) {
                VIEW_TYPE_HEADER -> HeaderCell(mContext).apply {
                    setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
                }
                VIEW_TYPE_SETTINGS -> TextSettingsCell(mContext).apply {
                    setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
                }
                VIEW_TYPE_INFO -> TextInfoPrivacyCell(mContext)
                VIEW_TYPE_CHECK -> TextCheckCell(mContext).apply {
                    setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
                }
                VIEW_TYPE_NAV_REORDER, VIEW_TYPE_PHOTO_MENU_REORDER -> ReorderCheckCell(mContext).apply {
                    setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
                }
                else -> ReorderCheckCell(mContext).apply {
                    setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
                }
            }
            return RecyclerListView.Holder(view)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder.itemViewType) {
                VIEW_TYPE_HEADER -> {
                    val headerCell = holder.itemView as HeaderCell
                    when (position) {
                        headerRow -> headerCell.setText(LocaleController.getString(R.string.EasygramOther))
                        navHeaderRow -> headerCell.setText(LocaleController.getString(R.string.EasygramNavigationBar))
                        photoMenuHeaderRow -> headerCell.setText(LocaleController.getString(R.string.EasygramPhotoMenu))
                        diagnosticsHeaderRow -> headerCell.setText(LocaleController.getString(R.string.EasygramDiagnosticsHeader))
                    }
                }
                VIEW_TYPE_SETTINGS -> {
                    val textCell = holder.itemView as TextSettingsCell
                    textCell.setTextAndValue(
                        LocaleController.getString(R.string.EasygramDefaultGallery),
                        getSelectedGalleryLabel(),
                        false
                    )
                }
                VIEW_TYPE_INFO -> {
                    val infoCell = holder.itemView as TextInfoPrivacyCell
                    when (position) {
                        galleryInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramDefaultGalleryInfo))
                        sendMediaHdInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramSendMediaHdInfo))
                        galleryCameraInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramGalleryCameraInfo))
                        hideKeyboardOnScrollInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramHideKeyboardOnScrollInfo))
                        storiesInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramDisableStoriesInfo))
                        navInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramNavigationBarInfo))
                        photoMenuInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramPhotoMenuInfo))
                        diagnosticsInfoRow -> infoCell.setText(LocaleController.getString(R.string.EasygramDiagnosticsInfo))
                    }
                }
                VIEW_TYPE_CHECK -> {
                    val checkCell = holder.itemView as TextCheckCell
                    when (position) {
                        sendMediaHdRow -> {
                            val sendMediaHd = preferences().getBoolean(
                                EasygramPreferences.KEY_SEND_MEDIA_HD,
                                SharedConfig.photoHighQualityDefault
                            )
                            checkCell.setTextAndCheck(
                                LocaleController.getString(R.string.EasygramSendMediaHd),
                                sendMediaHd,
                                false
                            )
                        }
                        galleryCameraRow -> checkCell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramGalleryCamera),
                            EasygramPreferences.isHideGalleryCameraEnabled(),
                            false
                        )
                        hideKeyboardOnScrollRow -> checkCell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramHideKeyboardOnScroll),
                            EasygramPreferences.isHideKeyboardOnScrollEnabled(),
                            false
                        )
                        disableStoriesRow -> {
                            val disabledStories = preferences().getBoolean(EasygramPreferences.KEY_DISABLE_STORIES, false)
                            checkCell.setTextAndCheck(
                                LocaleController.getString(R.string.EasygramDisableStories),
                                disabledStories,
                                false
                            )
                        }
                        navLabelsRow -> checkCell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramHideNavLabels),
                            EasygramPreferences.isHideNavLabelsEnabled(),
                            true
                        )
                        diagnosticsEnabledRow -> checkCell.setTextAndCheck(
                            LocaleController.getString(R.string.EasygramDiagnosticsEnabled),
                            EasygramPreferences.isDiagnosticsEnabled(),
                            false
                        )
                    }
                }
                VIEW_TYPE_NAV_REORDER -> {
                    val checkCell = holder.itemView as ReorderCheckCell
                    val index = navItems[position - navStartRow]
                    val title = when (index) {
                        EasygramPreferences.INDEX_CHATS -> LocaleController.getString(R.string.MainTabsChats)
                        EasygramPreferences.INDEX_CONTACTS -> LocaleController.getString(R.string.MainTabsContacts)
                        EasygramPreferences.INDEX_CALLS -> LocaleController.getString(R.string.MainTabsCalls)
                        EasygramPreferences.INDEX_SETTINGS -> LocaleController.getString(R.string.Settings)
                        EasygramPreferences.INDEX_NEWS -> LocaleController.getString(R.string.NewsTitle)
                        else -> LocaleController.getString(R.string.MainTabsProfile)
                    }
                    val checked = EasygramPreferences.isTabEnabled(index, preferences(), currentAccount)
                    checkCell.setItem(title, checked, position != navEndRow - 1)
                    checkCell.setCheckEnabled(index != EasygramPreferences.INDEX_SETTINGS)
                    checkCell.moveImageView.setOnTouchListener { _, event ->
                        if (event.action == MotionEvent.ACTION_DOWN) {
                            itemTouchHelper?.startDrag(holder)
                        }
                        false
                    }
                }
                VIEW_TYPE_PHOTO_MENU_REORDER -> {
                    val checkCell = holder.itemView as ReorderCheckCell
                    val photoIndex = photoMenuItems[position - photoMenuStartRow]
                    val photoTitle = EasygramPreferences.getPhotoMenuItemTitle(photoIndex)
                    val photoChecked = EasygramPreferences.isPhotoMenuItemEnabled(photoIndex, preferences())
                    checkCell.setItem(photoTitle, photoChecked, position != photoMenuEndRow - 1)
                    checkCell.setCheckEnabled(true)
                    checkCell.moveImageView.setOnTouchListener { _, event ->
                        if (event.action == MotionEvent.ACTION_DOWN) {
                            itemTouchHelper?.startDrag(holder)
                        }
                        false
                    }
                }
            }
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_SETTINGS = 1
        private const val VIEW_TYPE_INFO = 2
        private const val VIEW_TYPE_CHECK = 3
        private const val VIEW_TYPE_NAV_REORDER = 4
        private const val VIEW_TYPE_PHOTO_MENU_REORDER = 5
        private val DRAGGABLE_VIEW_TYPES = setOf(VIEW_TYPE_NAV_REORDER, VIEW_TYPE_PHOTO_MENU_REORDER)
    }
}
