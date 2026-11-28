/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EasygramAsrModelsCatalogSettingsTest {

    @Test
    fun models_catalogLookupAndTotalSizesAreConsistent() {
        val all = EasygramAsrModels.all()
        assertEquals(6, all.size)
        assertEquals(2, EasygramAsrModels.forLang(EasygramAsrModels.LANG_RU).size)
        assertEquals(3, EasygramAsrModels.forLang(EasygramAsrModels.LANG_EN).size)
        assertEquals(1, EasygramAsrModels.forLang(EasygramAsrModels.LANG_ID).size)

        val giga = EasygramAsrModels.byId("ru-gigaam-v3")
        assertNotNull(giga)
        assertEquals(224893661L + 2007L, giga!!.totalSize())
        assertNotNull(giga.file("model.int8.onnx"))
        assertNull(giga.file("missing.onnx"))
        assertNull(EasygramAsrModels.byId(null))
        assertNull(EasygramAsrModels.byId("unknown"))
    }

    @Test
    fun catalog_resolveUpdatesUrlsAndRejectsMalformedTagsOrHashes() {
        val model = EasygramAsrModels.byId("ru-t-one")!!
        val validSha1 = "a".repeat(64)
        val validSha2 = "b".repeat(64)
        val validJson = """
            {
              "tag": "asr-models-v2",
              "models": {
                "ru-t-one": {
                  "model.onnx": {"size": 1000, "sha256": "$validSha1"},
                  "tokens.txt": {"size": 50, "sha256": "$validSha2"}
                }
              }
            }
        """.trimIndent()

        val resolved = EasygramAsrCatalog.resolve(model, validJson)
        assertEquals(1050L, resolved.totalSize())
        assertEquals(
            "https://github.com/webarmour/Easygram/releases/download/asr-models-v2/ru-t-one--model.onnx",
            resolved.file("model.onnx")!!.urls[0],
        )
        // Second call returns cached instance
        assertSame(resolved, EasygramAsrCatalog.resolve(model, validJson))

        // Empty or invalid tag / hash falls back to built-in model
        assertSame(model, EasygramAsrCatalog.resolve(model, ""))
        val badTagJson = validJson.replace("asr-models-v2", "evil-tag")
        assertSame(model, EasygramAsrCatalog.resolve(model, badTagJson))
        val badHashJson = validJson.replace(validSha1, "NOT_HEX")
        assertSame(model, EasygramAsrCatalog.resolve(model, badHashJson))
    }

    @Test
    fun settings_selectionDefaultsThreadsAndWeakDeviceSpecs() {
        assertEquals(
            "ru-t-one",
            EasygramAsrSettings.resolveSelectedModelId(null, EasygramAsrModels.LANG_RU, weakDevice = true),
        )
        assertEquals(
            "ru-gigaam-v3",
            EasygramAsrSettings.resolveSelectedModelId(null, EasygramAsrModels.LANG_RU, weakDevice = false),
        )
        assertEquals(
            "en-parakeet-v2",
            EasygramAsrSettings.resolveSelectedModelId("en-parakeet-v2", EasygramAsrModels.LANG_EN, weakDevice = true),
        )
        assertEquals(
            "en-moonshine-base",
            EasygramAsrSettings.resolveSelectedModelId("removed-id", EasygramAsrModels.LANG_EN, weakDevice = false),
        )

        assertEquals(EasygramAsrSettings.PERF_BALANCED, EasygramAsrSettings.defaultPerformance(weakDevice = true))
        assertEquals(EasygramAsrSettings.PERF_FAST, EasygramAsrSettings.defaultPerformance(weakDevice = false))

        assertEquals(4, EasygramAsrSettings.computeThreads(8, EasygramAsrSettings.PERF_FAST))
        assertEquals(2, EasygramAsrSettings.computeThreads(2, EasygramAsrSettings.PERF_FAST))
        assertEquals(2, EasygramAsrSettings.computeThreads(8, EasygramAsrSettings.PERF_BALANCED))
        assertEquals(1, EasygramAsrSettings.computeThreads(8, EasygramAsrSettings.PERF_GENTLE))
        assertEquals(1, EasygramAsrSettings.computeThreads(0, EasygramAsrSettings.PERF_FAST))

        assertTrue(EasygramAsrSettings.isWeakDeviceSpecs(has64BitAbi = false, totalMemBytes = 8L * 1024 * 1024 * 1024))
        assertTrue(EasygramAsrSettings.isWeakDeviceSpecs(has64BitAbi = true, totalMemBytes = 3_000L * 1024 * 1024))
        assertFalse(EasygramAsrSettings.isWeakDeviceSpecs(has64BitAbi = true, totalMemBytes = 4_096L * 1024 * 1024))
    }
}
