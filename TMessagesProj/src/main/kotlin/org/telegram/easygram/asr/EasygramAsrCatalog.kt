/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.asr

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Release index published after all versioned assets are available. */
object EasygramAsrCatalog {

    private const val MAX_CACHE_ENTRIES = 24
    private const val MAX_CATALOG_BYTES = 65536
    private val RELEASE_TAG_REGEX = Regex("asr-models-v[0-9]+")
    private val SHA256_REGEX = Regex("[0-9a-f]{64}")

    // At most the current catalog and one installed snapshot per model are in use.
    private val models = object : LinkedHashMap<String, EasygramAsrModels.Model>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EasygramAsrModels.Model>): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    @JvmStatic
    @Throws(Exception::class)
    fun fetch(): String? {
        val conn = URL(EasygramAsrModels.MIRROR + "catalog.json").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            if (conn.responseCode == 404) return null // original v1 release
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    if (out.size() + n > MAX_CATALOG_BYTES) {
                        throw IOException("Oversized ASR catalog")
                    }
                    out.write(buf, 0, n)
                }
                val index = JSONObject(out.toString("UTF-8"))
                for (m in EasygramAsrModels.all()) {
                    parse(m, index)
                }
                return index.toString()
            }
        } finally {
            conn.disconnect()
        }
    }

    @JvmStatic
    fun resolve(model: EasygramAsrModels.Model, json: String): EasygramAsrModels.Model {
        if (json.isEmpty()) return model
        val key = model.id + json
        synchronized(models) {
            models[key]?.let { return it }
        }
        return try {
            val resolved = parse(model, JSONObject(json))
            synchronized(models) {
                models[key] = resolved
            }
            resolved
        } catch (_: Exception) {
            model
        }
    }

    @JvmStatic
    @Throws(Exception::class)
    fun parse(m: EasygramAsrModels.Model, index: JSONObject): EasygramAsrModels.Model {
        val tag = index.getString("tag")
        if (!RELEASE_TAG_REGEX.matches(tag)) {
            throw IOException("Invalid model release")
        }
        val entries = index.getJSONObject("models").getJSONObject(m.id)
        val files = Array(m.files.size) { i ->
            val name = m.files[i].name
            val entry = entries.getJSONObject(name)
            val size = entry.getLong("size")
            val hash = entry.getString("sha256")
            if (size <= 0L || size > Int.MAX_VALUE || !SHA256_REGEX.matches(hash)) {
                throw IOException("Invalid model file")
            }
            EasygramAsrModels.ModelFile(
                name,
                size,
                hash,
                "https://github.com/webarmour/Easygram/releases/download/$tag/${m.id}--$name",
            )
        }
        return EasygramAsrModels.Model(m.id, m.lang, m.tier, m.engine, m.title, m.punctuation, m.license, *files)
    }
}
