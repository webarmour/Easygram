/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.settings

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import org.telegram.easygram.telemetry.EasygramTelemetry
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig

/**
 * Global Easygram preferences store (backed by `mainconfig` SharedPreferences) with volatile caches
 * for flags read on UI draw paths.
 */
object EasygramPreferences {

    private const val PREFS_NAME = "mainconfig"

    const val DEFAULT_GALLERY_PACKAGE = "easygram_default_gallery_package"
    const val EMBEDDED_PHOTO_PICKER = "__embedded_photo_picker__"

    const val KEY_MATERIAL_EXPRESSIVE = "easygram_material3_expressive"
    private const val KEY_DEFAULTS_V2_INITIALIZED = "easygram_defaults_v2_initialized"
    const val KEY_GALLERY_CAMERA = "easygram_gallery_camera"
    const val KEY_HIDE_KEYBOARD_ON_SCROLL = "easygram_hide_keyboard_on_scroll"
    const val KEY_M3E_VOICE = "easygram_m3e_voice"
    const val KEY_DOWNLOAD_HAPTIC = "easygram_download_haptic"
    const val KEY_MINI_PLAYER_DETAILED_WAVE = "easygram_mini_player_detailed_wave"
    const val KEY_MINI_PLAYER_VOICE_DETAILED_WAVE = "easygram_mini_player_voice_detailed_wave"
    const val KEY_SEND_MEDIA_HD = "easygram_send_media_hd"
    const val KEY_DISABLE_STORIES = "easygram_disable_stories"
    const val KEY_DIAGNOSTICS_ENABLED = "easygram_diagnostics_enabled"

    const val KEY_TAB_CHATS = "easygram_tab_chats"
    const val KEY_TAB_CONTACTS = "easygram_tab_contacts"
    const val KEY_TAB_CALLS = "easygram_tab_calls"
    const val KEY_TAB_SETTINGS = "easygram_tab_settings"
    const val KEY_TAB_PROFILE = "easygram_tab_profile"
    const val KEY_TAB_NEWS = "easygram_tab_news"

    const val KEY_TAB_ORDER = "easygram_tab_order"
    const val KEY_HIDE_NAV_LABELS = "easygram_hide_nav_labels"
    const val DEFAULT_TAB_ORDER = "0,1,2,3,4,5"

    const val INDEX_CHATS = 0
    const val INDEX_CONTACTS = 1
    const val INDEX_CALLS = 2
    const val INDEX_SETTINGS = 3
    const val INDEX_PROFILE = 4
    const val INDEX_NEWS = 5
    const val MAX_TAB_INDEX = INDEX_NEWS

    const val KEY_PHOTO_MENU_ORDER = "easygram_photo_menu_order"
    const val DEFAULT_PHOTO_MENU_ORDER = "0,1,2,3,4,5,6,7"
    const val KEY_PHOTO_MENU_ENABLED_PREFIX = "easygram_photo_menu_enabled_"

    const val INDEX_PHOTO_MENU_SAVE = 0
    const val INDEX_PHOTO_MENU_SHOWALL = 1
    const val INDEX_PHOTO_MENU_SHOWINCHAT = 2
    const val INDEX_PHOTO_MENU_CREATE_STICKER = 3
    const val INDEX_PHOTO_MENU_REPLY = 4
    const val INDEX_PHOTO_MENU_COPY = 5
    const val INDEX_PHOTO_MENU_SHARE = 6
    const val INDEX_PHOTO_MENU_DELETE = 7

    private val DEFAULTS_LOCK = Any()

    @Volatile
    private var defaultsV2Initialized = false

    @Volatile
    private var materialExpressiveCached: Boolean? = null

    @Volatile
    private var galleryCameraCached: Boolean? = null

    @Volatile
    private var hideNavLabelsCached: Boolean? = null

    @Volatile
    private var hideKeyboardOnScrollCached: Boolean? = null

    @Volatile
    private var m3eVoiceCached: Boolean? = null

    @Volatile
    private var downloadHapticCached: Boolean? = null

    @Volatile
    private var miniPlayerDetailedWaveCached: Boolean? = null

    @Volatile
    private var miniPlayerVoiceDetailedWaveCached: Boolean? = null

    @Volatile
    private var diagnosticsEnabledCached: Boolean? = null

    internal data class DefaultsV2Decision(
        val galleryCameraValue: Boolean?,
        val hideNavLabelsValue: Boolean?
    )

    internal enum class TabToggleResult {
        ALLOWED,
        LOCKED_SETTINGS,
        MIN_ONE_REQUIRED
    }

    @JvmStatic
    fun mainConfig(): SharedPreferences {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
    }

    /** Material 3 Expressive look for the video seek bar and voice message waveform. Cached: read on every draw. */
    @JvmStatic
    fun isMaterialExpressiveEnabled(): Boolean {
        var cached = materialExpressiveCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return true
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_MATERIAL_EXPRESSIVE, true)
            materialExpressiveCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setMaterialExpressiveEnabled(enabled: Boolean) {
        materialExpressiveCached = enabled
        val context = ApplicationLoader.applicationContext ?: return
        context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            .edit().putBoolean(KEY_MATERIAL_EXPRESSIVE, enabled).apply()
    }

    /**
     * One-time initialization of easygram defaults that changed for new installs:
     * - Gallery camera: off by default for new installs, kept on for existing installs.
     * - Hide bottom navigation bar labels: on by default for new installs, kept off for existing installs.
     * Explicitly saved user choices are always preserved.
     */
    @JvmStatic
    fun initDefaultsIfNeeded() {
        if (defaultsV2Initialized) {
            return
        }
        val context = ApplicationLoader.applicationContext ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
        ensureDefaultsInitialized(context, prefs)
    }

    private fun ensureDefaultsInitialized(context: Context, prefs: SharedPreferences) {
        if (defaultsV2Initialized) {
            return
        }
        synchronized(DEFAULTS_LOCK) {
            if (defaultsV2Initialized) {
                return
            }
            if (prefs.getBoolean(KEY_DEFAULTS_V2_INITIALIZED, false)) {
                defaultsV2Initialized = true
                return
            }
            val existingInstall = isExistingInstall(context, prefs)
            val decision = resolveV2Defaults(
                isExistingInstall = existingInstall,
                hasGalleryCamera = prefs.contains(KEY_GALLERY_CAMERA),
                hasHideNavLabels = prefs.contains(KEY_HIDE_NAV_LABELS)
            )
            val editor = prefs.edit()
            if (decision.galleryCameraValue != null) {
                editor.putBoolean(KEY_GALLERY_CAMERA, decision.galleryCameraValue)
            }
            if (decision.hideNavLabelsValue != null) {
                editor.putBoolean(KEY_HIDE_NAV_LABELS, decision.hideNavLabelsValue)
            }
            editor.putBoolean(KEY_DEFAULTS_V2_INITIALIZED, true)
            editor.apply()
            galleryCameraCached = null
            hideNavLabelsCached = null
            defaultsV2Initialized = true
        }
    }

    private fun isExistingInstall(context: Context, mainConfig: SharedPreferences): Boolean {
        for (a in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            val name = if (a == 0) "userconfing" else "userconfig$a"
            val userPrefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            if (!userPrefs.getString("user", null).isNullOrEmpty()) {
                return true
            }
        }
        val all = mainConfig.all
        return !all.isNullOrEmpty()
    }

    /** Live camera cell at the start of the attach menu photo gallery; off removes the cell (and never opens the camera). */
    @JvmStatic
    fun isGalleryCameraEnabled(): Boolean {
        var cached = galleryCameraCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return false
            val prefs = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            ensureDefaultsInitialized(context, prefs)
            cached = prefs.getBoolean(KEY_GALLERY_CAMERA, false)
            galleryCameraCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setGalleryCameraEnabled(enabled: Boolean) {
        val context = ApplicationLoader.applicationContext ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
        ensureDefaultsInitialized(context, prefs)
        galleryCameraCached = enabled
        prefs.edit().putBoolean(KEY_GALLERY_CAMERA, enabled).apply()
    }

    /** Whether the live camera cell in the attach photo gallery is hidden (on by default). */
    @JvmStatic
    fun isHideGalleryCameraEnabled(): Boolean = !isGalleryCameraEnabled()

    @JvmStatic
    fun setHideGalleryCameraEnabled(hide: Boolean) = setGalleryCameraEnabled(!hide)

    /** Hide text labels on the bottom navigation bar. On by default for new installs, kept off for existing installs. */
    @JvmStatic
    fun isHideNavLabelsEnabled(): Boolean {
        var cached = hideNavLabelsCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return true
            val prefs = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            ensureDefaultsInitialized(context, prefs)
            cached = prefs.getBoolean(KEY_HIDE_NAV_LABELS, true)
            hideNavLabelsCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setHideNavLabelsEnabled(enabled: Boolean) {
        val context = ApplicationLoader.applicationContext ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
        ensureDefaultsInitialized(context, prefs)
        hideNavLabelsCached = enabled
        prefs.edit().putBoolean(KEY_HIDE_NAV_LABELS, enabled).apply()
    }

    /** Chat: scrolling up through the messages with the keyboard open closes the keyboard. */
    @JvmStatic
    fun isHideKeyboardOnScrollEnabled(): Boolean {
        var cached = hideKeyboardOnScrollCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return false
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_HIDE_KEYBOARD_ON_SCROLL, false)
            hideKeyboardOnScrollCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setHideKeyboardOnScrollEnabled(enabled: Boolean) {
        hideKeyboardOnScrollCached = enabled
        val context = ApplicationLoader.applicationContext ?: return
        context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            .edit().putBoolean(KEY_HIDE_KEYBOARD_ON_SCROLL, enabled).apply()
    }

    /** Anonymous crash reports and technical performance diagnostics (zero PII). Enabled by default. */
    @JvmStatic
    fun isDiagnosticsEnabled(): Boolean {
        var cached = diagnosticsEnabledCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return true
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_DIAGNOSTICS_ENABLED, true)
            diagnosticsEnabledCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setDiagnosticsEnabled(enabled: Boolean) {
        diagnosticsEnabledCached = enabled
        val context = ApplicationLoader.applicationContext
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .edit().putBoolean(KEY_DIAGNOSTICS_ENABLED, enabled).apply()
        }
        EasygramTelemetry.setEnabled(enabled)
    }

    /** M3E look of voice messages in chats (wave, play button); off keeps the stock voice messages while M3E is on. */
    @JvmStatic
    fun isM3eVoiceEnabled(): Boolean {
        if (!isMaterialExpressiveEnabled()) {
            return false
        }
        var cached = m3eVoiceCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return true
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_M3E_VOICE, true)
            m3eVoiceCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setM3eVoiceEnabled(enabled: Boolean) {
        m3eVoiceCached = enabled
        val context = ApplicationLoader.applicationContext ?: return
        context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            .edit().putBoolean(KEY_M3E_VOICE, enabled).apply()
    }

    /** M3E: a short haptic tap together with the bounce of the download button when a download finishes. */
    @JvmStatic
    fun isDownloadHapticEnabled(): Boolean {
        if (!isMaterialExpressiveEnabled()) {
            return false
        }
        var cached = downloadHapticCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return true
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_DOWNLOAD_HAPTIC, true)
            downloadHapticCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setDownloadHapticEnabled(enabled: Boolean) {
        downloadHapticCached = enabled
        val context = ApplicationLoader.applicationContext ?: return
        context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            .edit().putBoolean(KEY_DOWNLOAD_HAPTIC, enabled).apply()
    }

    /** M3E mini player (top bar): loudness waveform like in the chat / full player instead of the plain wave. */
    @JvmStatic
    fun isMiniPlayerDetailedWaveEnabled(): Boolean {
        if (!isMaterialExpressiveEnabled()) {
            return false
        }
        var cached = miniPlayerDetailedWaveCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return false
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_MINI_PLAYER_DETAILED_WAVE, false)
            miniPlayerDetailedWaveCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setMiniPlayerDetailedWaveEnabled(enabled: Boolean) {
        miniPlayerDetailedWaveCached = enabled
        val context = ApplicationLoader.applicationContext ?: return
        context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            .edit().putBoolean(KEY_MINI_PLAYER_DETAILED_WAVE, enabled).apply()
    }

    /** Same choice as [isMiniPlayerDetailedWaveEnabled], but for voice messages / round videos (set separately). */
    @JvmStatic
    fun isMiniPlayerVoiceDetailedWaveEnabled(): Boolean {
        if (!isMaterialExpressiveEnabled()) {
            return false
        }
        var cached = miniPlayerVoiceDetailedWaveCached
        if (cached == null) {
            val context = ApplicationLoader.applicationContext ?: return false
            cached = context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
                .getBoolean(KEY_MINI_PLAYER_VOICE_DETAILED_WAVE, false)
            miniPlayerVoiceDetailedWaveCached = cached
        }
        return cached
    }

    @JvmStatic
    fun setMiniPlayerVoiceDetailedWaveEnabled(enabled: Boolean) {
        miniPlayerVoiceDetailedWaveCached = enabled
        val context = ApplicationLoader.applicationContext ?: return
        context.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
            .edit().putBoolean(KEY_MINI_PLAYER_VOICE_DETAILED_WAVE, enabled).apply()
    }

    @JvmStatic
    fun isMiniPlayerDetailedWaveEnabled(voice: Boolean): Boolean {
        return if (voice) isMiniPlayerVoiceDetailedWaveEnabled() else isMiniPlayerDetailedWaveEnabled()
    }

    @JvmStatic
    fun setMiniPlayerDetailedWaveEnabled(voice: Boolean, enabled: Boolean) {
        if (voice) {
            setMiniPlayerVoiceDetailedWaveEnabled(enabled)
        } else {
            setMiniPlayerDetailedWaveEnabled(enabled)
        }
    }

    @JvmStatic
    fun isTabEnabled(index: Int, prefs: SharedPreferences, currentAccount: Int): Boolean {
        return when (index) {
            INDEX_CHATS -> prefs.getBoolean(KEY_TAB_CHATS, true)
            INDEX_CONTACTS -> prefs.getBoolean(KEY_TAB_CONTACTS, true)
            INDEX_CALLS -> prefs.getBoolean(KEY_TAB_CALLS, UserConfig.getInstance(currentAccount).showCallsTab)
            INDEX_SETTINGS -> true
            INDEX_PROFILE -> prefs.getBoolean(KEY_TAB_PROFILE, true)
            INDEX_NEWS -> prefs.getBoolean(KEY_TAB_NEWS, false)
            else -> true
        }
    }

    @JvmStatic
    fun getEnabledTabsCount(prefs: SharedPreferences, currentAccount: Int): Int {
        var count = 0
        for (i in 0..MAX_TAB_INDEX) {
            if (isTabEnabled(i, prefs, currentAccount)) count++
        }
        return count
    }

    @JvmStatic
    fun getTabOrder(prefs: SharedPreferences): MutableList<Int> {
        return parseOrder(prefs.getString(KEY_TAB_ORDER, DEFAULT_TAB_ORDER), MAX_TAB_INDEX)
    }

    @JvmStatic
    fun saveTabOrder(prefs: SharedPreferences, order: List<Int>) {
        prefs.edit().putString(KEY_TAB_ORDER, serializeOrder(order)).apply()
    }

    @JvmStatic
    fun isPhotoMenuItemEnabled(index: Int, prefs: SharedPreferences): Boolean {
        return prefs.getBoolean(KEY_PHOTO_MENU_ENABLED_PREFIX + index, true)
    }

    @JvmStatic
    fun setPhotoMenuItemEnabled(index: Int, enabled: Boolean, prefs: SharedPreferences) {
        prefs.edit().putBoolean(KEY_PHOTO_MENU_ENABLED_PREFIX + index, enabled).apply()
    }

    @JvmStatic
    fun getPhotoMenuOrder(prefs: SharedPreferences): MutableList<Int> {
        return parseOrder(prefs.getString(KEY_PHOTO_MENU_ORDER, DEFAULT_PHOTO_MENU_ORDER), INDEX_PHOTO_MENU_DELETE)
    }

    @JvmStatic
    fun savePhotoMenuOrder(prefs: SharedPreferences, order: List<Int>) {
        prefs.edit().putString(KEY_PHOTO_MENU_ORDER, serializeOrder(order)).apply()
    }

    @JvmStatic
    fun getPhotoMenuItemTitle(index: Int): String {
        return when (index) {
            INDEX_PHOTO_MENU_SAVE -> LocaleController.getString(R.string.SaveToGallery)
            INDEX_PHOTO_MENU_SHOWALL -> LocaleController.getString(R.string.ShowAllMedia)
            INDEX_PHOTO_MENU_SHOWINCHAT -> LocaleController.getString(R.string.ShowInChat)
            INDEX_PHOTO_MENU_CREATE_STICKER -> LocaleController.getString(R.string.CreateSticker)
            INDEX_PHOTO_MENU_REPLY -> LocaleController.getString(R.string.Reply)
            INDEX_PHOTO_MENU_COPY -> LocaleController.getString(R.string.Copy)
            INDEX_PHOTO_MENU_SHARE -> LocaleController.getString(R.string.ShareFile)
            INDEX_PHOTO_MENU_DELETE -> LocaleController.getString(R.string.Delete)
            else -> ""
        }
    }

    @JvmStatic
    fun getMenuIdForPhotoIndex(index: Int): Int {
        return when (index) {
            INDEX_PHOTO_MENU_SAVE -> 2 // gallery_menu_save
            INDEX_PHOTO_MENU_SHOWALL -> 3 // gallery_menu_showall
            INDEX_PHOTO_MENU_SHOWINCHAT -> 5 // gallery_menu_showinchat
            INDEX_PHOTO_MENU_CREATE_STICKER -> 25 // gallery_menu_create_sticker
            INDEX_PHOTO_MENU_REPLY -> 21 // gallery_menu_reply
            INDEX_PHOTO_MENU_COPY -> 27 // gallery_menu_copy
            INDEX_PHOTO_MENU_SHARE -> 9 // gallery_menu_share
            INDEX_PHOTO_MENU_DELETE -> 7 // gallery_menu_delete
            else -> -1
        }
    }

    internal fun resolveV2Defaults(
        isExistingInstall: Boolean,
        hasGalleryCamera: Boolean,
        hasHideNavLabels: Boolean
    ): DefaultsV2Decision {
        return DefaultsV2Decision(
            galleryCameraValue = if (hasGalleryCamera) null else isExistingInstall,
            hideNavLabelsValue = if (hasHideNavLabels) null else !isExistingInstall
        )
    }

    internal fun evaluateTabToggle(
        index: Int,
        currentlyEnabled: Boolean,
        enabledTabsCount: Int
    ): TabToggleResult {
        if (index == INDEX_SETTINGS) {
            return TabToggleResult.LOCKED_SETTINGS
        }
        if (currentlyEnabled && enabledTabsCount <= 1) {
            return TabToggleResult.MIN_ONE_REQUIRED
        }
        return TabToggleResult.ALLOWED
    }

    internal fun parseOrder(orderStr: String?, maxIndex: Int): MutableList<Int> {
        val order = ArrayList<Int>(maxIndex + 1)
        if (!orderStr.isNullOrEmpty()) {
            for (part in orderStr.split(",")) {
                val idx = part.trim().toIntOrNull()
                if (idx != null && idx in 0..maxIndex && idx !in order) {
                    order.add(idx)
                }
            }
        }
        for (i in 0..maxIndex) {
            if (i !in order) {
                order.add(i)
            }
        }
        return order
    }

    internal fun serializeOrder(order: List<Int>): String {
        return order.joinToString(",")
    }
}
