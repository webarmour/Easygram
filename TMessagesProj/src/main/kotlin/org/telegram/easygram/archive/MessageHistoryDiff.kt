/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.archive

import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan

/**
 * Word-level diff between two versions of a message text, rendered git-style:
 * added fragments get a green highlight, removed fragments are red, struck through and faded.
 */
object MessageHistoryDiff {

    // Above this many DP cells the middle part is shown as a whole "removed + added" block.
    internal const val MAX_LCS_CELLS = 1_500_000

    private const val OP_EQUAL = 0
    private const val OP_REMOVED = 1
    private const val OP_ADDED = 2

    internal enum class DiffOp {
        EQUAL,
        REMOVED,
        ADDED
    }

    internal data class DiffChunk(
        val op: DiffOp,
        val text: String
    )

    @JvmStatic
    fun build(oldText: String?, newText: String?, addedColor: Int, removedColor: Int): CharSequence {
        val chunks = diffChunks(oldText, newText)
        val sb = SpannableStringBuilder()
        val addedBg = Color.argb(0x40, Color.red(addedColor), Color.green(addedColor), Color.blue(addedColor))
        val removedBg = Color.argb(0x26, Color.red(removedColor), Color.green(removedColor), Color.blue(removedColor))
        val removedFg = Color.argb(0xB3, Color.red(removedColor), Color.green(removedColor), Color.blue(removedColor))

        for (chunk in chunks) {
            val start = sb.length
            sb.append(chunk.text)
            val end = sb.length
            when (chunk.op) {
                DiffOp.ADDED -> {
                    sb.setSpan(BackgroundColorSpan(addedBg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(addedColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                DiffOp.REMOVED -> {
                    sb.setSpan(BackgroundColorSpan(removedBg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(ForegroundColorSpan(removedFg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                DiffOp.EQUAL -> Unit
            }
        }
        return sb
    }

    internal fun diffChunks(
        oldText: String?,
        newText: String?,
        maxLcsCells: Int = MAX_LCS_CELLS
    ): List<DiffChunk> {
        val oldStr = oldText ?: ""
        val newStr = newText ?: ""

        val a = tokenize(oldStr)
        val b = tokenize(newStr)

        var prefix = 0
        while (prefix < a.size && prefix < b.size && a[prefix] == b[prefix]) {
            prefix++
        }
        var suffix = 0
        while (suffix < a.size - prefix && suffix < b.size - prefix &&
            a[a.size - 1 - suffix] == b[b.size - 1 - suffix]
        ) {
            suffix++
        }

        val ops = ArrayList<IntArray>() // {op, tokenIndex}
        for (i in 0 until prefix) {
            ops.add(intArrayOf(OP_EQUAL, i))
        }
        diffMiddle(a, b, prefix, a.size - suffix, prefix, b.size - suffix, ops, maxLcsCells)
        for (i in a.size - suffix until a.size) {
            ops.add(intArrayOf(OP_EQUAL, i))
        }

        val chunks = ArrayList<DiffChunk>()
        var i = 0
        while (i < ops.size) {
            val op = ops[i][0]
            val chunk = StringBuilder()
            while (i < ops.size && ops[i][0] == op) {
                val idx = ops[i][1]
                chunk.append(if (op == OP_ADDED) b[idx] else a[idx])
                i++
            }
            val diffOp = when (op) {
                OP_ADDED -> DiffOp.ADDED
                OP_REMOVED -> DiffOp.REMOVED
                else -> DiffOp.EQUAL
            }
            chunks.add(DiffChunk(diffOp, chunk.toString()))
        }
        return chunks
    }

    private fun diffMiddle(
        a: ArrayList<String>,
        b: ArrayList<String>,
        aStart: Int,
        aEnd: Int,
        bStart: Int,
        bEnd: Int,
        ops: ArrayList<IntArray>,
        maxLcsCells: Int
    ) {
        val n = aEnd - aStart
        val m = bEnd - bStart
        if ((n + 1).toLong() * (m + 1).toLong() > maxLcsCells.toLong()) {
            for (i in aStart until aEnd) ops.add(intArrayOf(OP_REMOVED, i))
            for (j in bStart until bEnd) ops.add(intArrayOf(OP_ADDED, j))
            return
        }
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                if (a[aStart + i] == b[bStart + j]) {
                    lcs[i][j] = lcs[i + 1][j + 1] + 1
                } else {
                    lcs[i][j] = maxOf(lcs[i + 1][j], lcs[i][j + 1])
                }
            }
        }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            if (a[aStart + i] == b[bStart + j]) {
                ops.add(intArrayOf(OP_EQUAL, aStart + i))
                i++
                j++
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                ops.add(intArrayOf(OP_REMOVED, aStart + i))
                i++
            } else {
                ops.add(intArrayOf(OP_ADDED, bStart + j))
                j++
            }
        }
        while (i < n) ops.add(intArrayOf(OP_REMOVED, aStart + i++))
        while (j < m) ops.add(intArrayOf(OP_ADDED, bStart + j++))
    }

    /** Splits text into runs of letters/digits, runs of whitespace, and single other code points. */
    internal fun tokenize(text: String): ArrayList<String> {
        val tokens = ArrayList<String>()
        val len = text.length
        var i = 0
        while (i < len) {
            val cp = text.codePointAt(i)
            val start = i
            val type = tokenType(cp)
            i += Character.charCount(cp)
            if (type != 2) {
                while (i < len) {
                    val next = text.codePointAt(i)
                    if (tokenType(next) != type) break
                    i += Character.charCount(next)
                }
            }
            tokens.add(text.substring(start, i))
        }
        return tokens
    }

    private fun tokenType(cp: Int): Int {
        if (Character.isLetterOrDigit(cp) || cp == '_'.code) return 0
        if (Character.isWhitespace(cp)) return 1
        return 2
    }
}
