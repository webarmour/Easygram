/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import java.util.Collections

/**
 * Built-in v1 catalog and engine-compatible model file names.
 */
object EasygramAsrModels {

    const val LANG_RU = "ru"
    const val LANG_EN = "en"

    /** Not a language: the spoken language identification model, used to pick the RU / EN model by the voice. */
    const val LANG_ID = "lid"

    const val TIER_LITE = 0
    const val TIER_OPTIMAL = 1
    const val TIER_MAX = 2

    /** Which sherpa-onnx recognizer runs the model. */
    const val ENGINE_NEMO_CTC = 0
    const val ENGINE_TONE_CTC = 1
    const val ENGINE_MOONSHINE_V2 = 2
    const val ENGINE_NEMO_TRANSDUCER = 3
    const val ENGINE_WHISPER_LID = 4

    const val LID_MODEL_ID = "lid-whisper-tiny"

    const val MIRROR_TAG = "asr-models-v1"
    const val MIRROR = "https://github.com/webarmour/Easygram/releases/download/$MIRROR_TAG/"

    class ModelFile(
        @JvmField val name: String,
        @JvmField val size: Long,
        @JvmField val sha256: String,
        vararg urls: String,
    ) {
        @JvmField
        val urls: Array<String> = Array(urls.size) { urls[it] }
    }

    class Model(
        @JvmField val id: String,
        @JvmField val lang: String,
        @JvmField val tier: Int,
        @JvmField val engine: Int,
        /** Short model name shown in settings, e.g. "GigaAM v3". */
        @JvmField val title: String,
        @JvmField val punctuation: Boolean,
        @JvmField val license: String,
        vararg files: ModelFile,
    ) {
        @JvmField
        val files: Array<ModelFile> = Array(files.size) { files[it] }

        fun totalSize(): Long {
            var sum = 0L
            for (f in files) {
                sum += f.size
            }
            return sum
        }

        fun file(name: String): ModelFile? {
            for (f in files) {
                if (f.name == name) {
                    return f
                }
            }
            return null
        }
    }

    private fun mirrored(model: String, name: String, size: Long, sha256: String): ModelFile {
        return ModelFile(name, size, sha256, "$MIRROR$model--$name")
    }

    private val ALL: List<Model> = Collections.unmodifiableList(
        listOf(
            // Russian ----------------------------------------------------------------------------------------------
            Model(
                "ru-t-one", LANG_RU, TIER_LITE, ENGINE_TONE_CTC, "T-one", false, "Apache-2.0",
                mirrored("ru-t-one", "model.onnx", 144193702L, "5ded080e2a6c86ecc11bcb0902d77524eb3e8b0844cb0c0754347f5aafb4dabc"),
                mirrored("ru-t-one", "tokens.txt", 202L, "27f7b3ba2096c572375fba1a6b29af1f80d86e08a329940612908112695f97e0"),
            ),
            Model(
                "ru-gigaam-v3", LANG_RU, TIER_OPTIMAL, ENGINE_NEMO_CTC, "GigaAM v3", true, "MIT",
                mirrored("ru-gigaam-v3", "model.int8.onnx", 224893661L, "d5fea8df94263c285e54b21e5774b707c707192d3bdbeffd7b1eb07fb6743b35"),
                mirrored("ru-gigaam-v3", "tokens.txt", 2007L, "142de7570b3de5b3035ce111a89c228e80e6085273731d944093ddf24fa539cd"),
            ),

            // English ----------------------------------------------------------------------------------------------
            // Moonshine v2 (2026-02-27) exists upstream only as a .tar.bz2, so these files come from the mirror alone.
            Model(
                "en-moonshine-tiny", LANG_EN, TIER_LITE, ENGINE_MOONSHINE_V2, "Moonshine Tiny", true, "MIT",
                mirrored("en-moonshine-tiny", "encoder_model.ort", 13281600L, "94e90a4654fc45cdfedb77c4c08e1739f48862998e58fada384b25118134f221"),
                mirrored("en-moonshine-tiny", "decoder_model_merged.ort", 30412256L, "cf524c4862d36e9e5ab032eddc73637efd822d70e868ac575cf1a46e1e4708a0"),
                mirrored("en-moonshine-tiny", "tokens.txt", 549350L, "2870d843e14c1e187bf1913a521562a63b53933814bd7f2145120468f494a049"),
            ),
            Model(
                "en-moonshine-base", LANG_EN, TIER_OPTIMAL, ENGINE_MOONSHINE_V2, "Moonshine Base", true, "MIT",
                mirrored("en-moonshine-base", "encoder_model.ort", 31326816L, "7c66495948d0d08ec1af454cd4b5514862ae6511e94712a60e6d83eaec8dc8cf"),
                mirrored("en-moonshine-base", "decoder_model_merged.ort", 109424400L, "d9d7b333af34bc552580576ddcf248a1c6c839e0d3b43b09afb9376ed009899d"),
                mirrored("en-moonshine-base", "tokens.txt", 549350L, "2870d843e14c1e187bf1913a521562a63b53933814bd7f2145120468f494a049"),
            ),
            Model(
                "en-parakeet-v2", LANG_EN, TIER_MAX, ENGINE_NEMO_TRANSDUCER, "Parakeet TDT 0.6B v2", true, "CC-BY-4.0",
                mirrored("en-parakeet-v2", "encoder.int8.onnx", 652282309L, "92a10bd9c23936ea0566c29f963bc57c2a5df4261b6a8921c39abea66557ca8b"),
                mirrored("en-parakeet-v2", "decoder.int8.onnx", 7257753L, "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41"),
                mirrored("en-parakeet-v2", "joiner.int8.onnx", 1739080L, "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428"),
                mirrored("en-parakeet-v2", "tokens.txt", 9384L, "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d"),
            ),

            // Spoken language identification ------------------------------------------------------------------------
            Model(
                LID_MODEL_ID, LANG_ID, TIER_LITE, ENGINE_WHISPER_LID, "Whisper tiny", false, "MIT",
                mirrored("lid-whisper-tiny", "tiny-encoder.int8.onnx", 12937772L, "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434"),
                mirrored("lid-whisper-tiny", "tiny-decoder.int8.onnx", 89855401L, "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925"),
            ),
        ),
    )

    @JvmStatic
    fun all(): List<Model> = ALL

    @JvmStatic
    fun forLang(lang: String): List<Model> {
        val out = ArrayList<Model>()
        for (m in ALL) {
            if (m.lang == lang) {
                out.add(m)
            }
        }
        return out
    }

    @JvmStatic
    fun byId(id: String?): Model? {
        if (id == null) {
            return null
        }
        for (m in ALL) {
            if (m.id == id) {
                return m
            }
        }
        return null
    }
}
