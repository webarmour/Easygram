/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import org.telegram.messenger.ApplicationLoader
import kotlin.math.max
import kotlin.math.min

/** Preferences of on-device voice transcription (Settings → Voice transcription). */
object EasygramAsrSettings {

    const val LANG_AUTO = 0
    const val LANG_RU = 1
    const val LANG_EN = 2

    /** Stored values (kept for old settings): 0 balanced, 1 fast, 2 gentle. */
    const val PERF_BALANCED = 0
    const val PERF_FAST = 1
    const val PERF_GENTLE = 2

    private const val KEY_ENABLED = "easygram_asr_enabled"
    private const val KEY_MODEL_PREFIX = "easygram_asr_model_"
    private const val KEY_TELEGRAM_MODEL = "easygram_asr_tg_model"
    private const val KEY_LANG_MODE = "easygram_asr_lang_mode"
    private const val KEY_PERF = "easygram_asr_perf"
    private const val KEY_WIFI_ONLY = "easygram_asr_wifi_only"
    private const val KEY_REVEAL_HAPTIC = "easygram_asr_reveal_haptic"

    private const val WEAK_DEVICE_RAM_THRESHOLD_BYTES = 3_800L * 1024L * 1024L

    private fun prefs(): SharedPreferences {
        return ApplicationLoader.applicationContext.getSharedPreferences("mainconfig", Context.MODE_PRIVATE)
    }

    /** Local transcription is used whenever a downloaded model fits the message (also for Premium users). */
    @JvmStatic
    fun isEnabled(): Boolean = prefs().getBoolean(KEY_ENABLED, true)

    @JvmStatic
    fun setEnabled(enabled: Boolean) {
        prefs().edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** The model chosen for a language; defaults to the lite one on weak devices and the optimal one otherwise. */
    @JvmStatic
    fun getSelectedModelId(lang: String): String {
        val savedId = prefs().getString(KEY_MODEL_PREFIX + lang, null)
        return resolveSelectedModelId(savedId, lang, isWeakDevice())
    }

    @JvmStatic
    fun resolveSelectedModelId(savedId: String?, lang: String, weakDevice: Boolean): String {
        if (savedId != null && EasygramAsrModels.byId(savedId) != null) {
            return savedId
        }
        val tier = if (weakDevice) EasygramAsrModels.TIER_LITE else EasygramAsrModels.TIER_OPTIMAL
        val forLang = EasygramAsrModels.forLang(lang)
        for (m in forLang) {
            if (m.tier == tier) {
                return m.id
            }
        }
        return forLang[0].id
    }

    @JvmStatic
    fun setSelectedModelId(lang: String, id: String) {
        prefs().edit()
            .putString(KEY_MODEL_PREFIX + lang, id)
            .remove(KEY_TELEGRAM_MODEL)
            .apply()
    }

    /** Name of the selected official Telegram ASR model for voice transcription, or null when using Easygram models. */
    @JvmStatic
    fun getSelectedTelegramModelName(): String? = prefs().getString(KEY_TELEGRAM_MODEL, null)

    @JvmStatic
    fun setSelectedTelegramModelName(name: String?) {
        val editor = prefs().edit()
        if (name.isNullOrEmpty()) {
            editor.remove(KEY_TELEGRAM_MODEL)
        } else {
            editor.putString(KEY_TELEGRAM_MODEL, name)
        }
        editor.apply()
    }

    @JvmStatic
    fun isUsingTelegramModel(): Boolean = !getSelectedTelegramModelName().isNullOrEmpty()

    @JvmStatic
    fun getLangMode(): Int = prefs().getInt(KEY_LANG_MODE, LANG_AUTO)

    @JvmStatic
    fun setLangMode(mode: Int) {
        prefs().edit().putInt(KEY_LANG_MODE, mode).apply()
    }

    @JvmStatic
    fun getPerformance(): Int = prefs().getInt(KEY_PERF, defaultPerformance(isWeakDevice()))

    @JvmStatic
    fun defaultPerformance(weakDevice: Boolean): Int {
        return if (weakDevice) PERF_BALANCED else PERF_FAST
    }

    @JvmStatic
    fun setPerformance(perf: Int) {
        prefs().edit().putInt(KEY_PERF, perf).apply()
    }

    @JvmStatic
    fun getThreads(): Int {
        return computeThreads(Runtime.getRuntime().availableProcessors(), getPerformance())
    }

    @JvmStatic
    fun computeThreads(availableProcessors: Int, performance: Int): Int {
        val cores = max(1, availableProcessors)
        val target = when (performance) {
            PERF_FAST -> 4
            PERF_GENTLE -> 1
            else -> 2
        }
        return min(cores, target)
    }

    /**
     * Gentle mode: one thread, shorter segments and a pause after each one (half of its decode time), so the CPU
     * is never kept busy for long: the text takes longer, its quality is the same.
     */
    @JvmStatic
    fun isGentle(): Boolean = getPerformance() == PERF_GENTLE

    @JvmStatic
    fun isWifiOnly(): Boolean = prefs().getBoolean(KEY_WIFI_ONLY, true)

    @JvmStatic
    fun setWifiOnly(wifiOnly: Boolean) {
        prefs().edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply()
    }

    /** Light haptic ticks while a transcription appears letter by letter, a stronger one when it is complete. */
    @JvmStatic
    fun isRevealHaptic(): Boolean = prefs().getBoolean(KEY_REVEAL_HAPTIC, true)

    @JvmStatic
    fun setRevealHaptic(enabled: Boolean) {
        prefs().edit().putBoolean(KEY_REVEAL_HAPTIC, enabled).apply()
    }

    @Volatile
    private var weakDevice: Boolean? = null

    /** 32-bit only or under 4 GB of RAM: optimal models may be slow there. */
    @JvmStatic
    fun isWeakDevice(): Boolean {
        var cached = weakDevice
        if (cached == null) {
            val has64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
            var totalMem = Long.MAX_VALUE
            try {
                val am = ApplicationLoader.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                totalMem = info.totalMem
            } catch (_: Exception) {
            }
            cached = isWeakDeviceSpecs(has64Bit, totalMem)
            weakDevice = cached
        }
        return cached
    }

    @JvmStatic
    fun isWeakDeviceSpecs(has64BitAbi: Boolean, totalMemBytes: Long): Boolean {
        return !has64BitAbi || totalMemBytes < WEAK_DEVICE_RAM_THRESHOLD_BYTES
    }
}
