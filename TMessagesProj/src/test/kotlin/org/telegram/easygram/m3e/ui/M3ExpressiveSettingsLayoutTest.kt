/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.m3e.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class M3ExpressiveSettingsLayoutTest {

    @Test
    fun rowLayout_disabledShowsOnlyOverviewRows() {
        val rows = M3ExpressiveSettingsActivity.RowLayout.build(m3eEnabled = false)
        assertEquals(5, rows.rowCount)
        assertEquals(0, rows.enableRow)
        assertEquals(1, rows.overviewHeaderRow)
        assertEquals(2, rows.overviewRow)
        assertEquals(3, rows.loadersPreviewRow)
        assertEquals(4, rows.enableInfoRow)
        assertEquals(-1, rows.voiceHeaderRow)
        assertEquals(-1, rows.hapticInfoRow)

        assertEquals(M3ExpressiveSettingsActivity.TYPE_CHECK, rows.viewTypeFor(rows.enableRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_HEADER, rows.viewTypeFor(rows.overviewHeaderRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_OVERVIEW, rows.viewTypeFor(rows.overviewRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_LOADERS, rows.viewTypeFor(rows.loadersPreviewRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_INFO, rows.viewTypeFor(rows.enableInfoRow))
    }

    @Test
    fun rowLayout_enabledIncludesAllTuningSectionsInOrder() {
        val rows = M3ExpressiveSettingsActivity.RowLayout.build(m3eEnabled = true)
        assertEquals(18, rows.rowCount)
        assertEquals(5, rows.voiceHeaderRow)
        assertEquals(6, rows.voicePreviewRow)
        assertEquals(7, rows.voiceRow)
        assertEquals(8, rows.voiceShadowRow)
        assertEquals(9, rows.miniHeaderRow)
        assertEquals(10, rows.miniDetailedRow)
        assertEquals(11, rows.miniPreviewRow)
        assertEquals(12, rows.miniVoiceDetailedRow)
        assertEquals(13, rows.miniVoicePreviewRow)
        assertEquals(14, rows.miniShadowRow)
        assertEquals(15, rows.downloadHeaderRow)
        assertEquals(16, rows.hapticRow)
        assertEquals(17, rows.hapticInfoRow)

        assertEquals(M3ExpressiveSettingsActivity.TYPE_VOICE, rows.viewTypeFor(rows.voicePreviewRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_MINI_WAVES, rows.viewTypeFor(rows.miniPreviewRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_MINI_VOICE_WAVES, rows.viewTypeFor(rows.miniVoicePreviewRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_SHADOW, rows.viewTypeFor(rows.voiceShadowRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_SHADOW, rows.viewTypeFor(rows.miniShadowRow))
        assertEquals(M3ExpressiveSettingsActivity.TYPE_INFO, rows.viewTypeFor(rows.hapticInfoRow))
    }
}
