/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.core

/**
 * Which distribution channel this build is for. Set by the app module (ApplicationLoaderImpl) from its flavor:
 * the App Bundle (bundleAfat, BuildConfig.BUNDLE = true) always goes to Google Play, the APKs (afat) are published
 * on GitHub. Play builds must not update themselves and must not show the Telegram logo switch.
 */
object EasygramBuild {

    @JvmField
    @Volatile
    var playStore: Boolean = false

    /** true: Google Play build (AAB) - no self-updater, always the "easygram" title. */
    @JvmStatic
    fun isPlayStore(): Boolean = playStore
}
