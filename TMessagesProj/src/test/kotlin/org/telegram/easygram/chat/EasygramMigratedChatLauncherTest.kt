/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramMigratedChatLauncherTest {

    @Test
    fun legacy32BitMigratedGroupIdsFitInSignedInt() {
        assertTrue(EasygramMigratedChatLauncher.fitsInSignedInt(-123_456_789L))
        assertTrue(EasygramMigratedChatLauncher.fitsInSignedInt(Int.MIN_VALUE.toLong()))
        assertTrue(EasygramMigratedChatLauncher.fitsInSignedInt(Int.MAX_VALUE.toLong()))
    }

    @Test
    fun modern64BitMigratedGroupIdsDoNotFitInSignedInt() {
        assertFalse(EasygramMigratedChatLauncher.fitsInSignedInt(Int.MIN_VALUE.toLong() - 1L))
        assertFalse(EasygramMigratedChatLauncher.fitsInSignedInt(-4_500_000_000L))
        assertFalse(EasygramMigratedChatLauncher.fitsInSignedInt(Int.MAX_VALUE.toLong() + 1L))
    }
}
