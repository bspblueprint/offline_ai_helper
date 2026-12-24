package com.bspblueprint.aihelper.route

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** What a request is about. The order is that of the file. */
enum class Kind { App, Phone, Web, Notes, Chat, Hard }

/** The router's opinion: [chance] is how likely it finds [kind], from 0 to 1. */
data class Guess(val kind: Kind, val chance: Float) {
    /** From here on it was right in 100% of the typed and 99% of the spoken test sentences. Below it, the ordinary chat model takes over. */
    val sure get() = chance >= 0.6f
    fun surely(vararg k: Kind) = sure && kind in k
}

/**
 * Decides in about a millisecond, before any language model runs, what a request is. It is a logistic regression over pieces of words, made by
 * tools/router/train.py, which must cut sentences up in the same way as [pieces].
 */
class Router(file: InputStream) {
    private val buckets: Int
    private val kinds: Int
    private val weight: FloatArray
    private val rarity: FloatArray
    private val start: FloatArray

    init {
        DataInputStream(file.buffered()).use { f ->
            fun bytes(n: Int) = ByteBuffer.wrap(ByteArray(n).also { f.readFully(it) }).order(ByteOrder.LITTLE_ENDIAN)
            val head = bytes(20)
            check(head.int == 0x31525452) { "not a router file" }
            buckets = head.int; kinds = head.int
            check(kinds == Kind.entries.size)
            val rarityStep = head.float; val weightStep = head.float
            val s = bytes(4 * kinds); start = FloatArray(kinds) { s.float }
            val r = bytes(buckets); rarity = FloatArray(buckets) { (r.get().toInt() and 255) * rarityStep }
            val w = bytes(buckets * kinds); weight = FloatArray(buckets * kinds) { w.get() * weightStep }
        }
    }

    fun guess(text: String): Guess {
        val sum = start.copyOf()
        for (part in pieces(text)) {
            val counts = HashMap<Int, Int>()
            part.forEach { counts.merge(it, 1, Int::plus) }
            val values = counts.mapValues { (b, n) -> (1 + ln(n.toDouble())) * rarity[b] }
            val size = sqrt(values.values.sumOf { it * it }).takeIf { it > 0 } ?: continue
            for ((b, v) in values) for (k in 0 until kinds) sum[k] += (v / size * weight[k * buckets + b]).toFloat()
        }
        val top = sum.max()
        val all = sum.map { exp((it - top).toDouble()) }
        val best = sum.indices.maxBy { sum[it] }
        return Guess(Kind.entries[best], (all[best] / all.sum()).toFloat())
    }

    /** Pieces of 2 to 5 letters, and the words with the pairs of them, as places in the table. */
    private fun pieces(text: String): List<List<Int>> {
        val words = plain(text).split(' ').filter { it.isNotEmpty() }
        val letters = words.flatMap { w0 -> val w = " $w0 "; (2..5).flatMap { n -> (0..w.length - n).map { bucket("c" + w.substring(it, it + n)) } } }
        return listOf(letters, words.map { bucket("w$it") } + words.zipWithNext { a, b -> bucket("w$a $b") })
    }

    private fun bucket(s: String): Int {
        var h = 0x811c9dc5.toInt()
        for (c in s) h = (h xor c.code) * 0x01000193
        return ((h xor (h ushr 15)).toLong() and 0xffffffffL).rem(buckets).toInt()
    }

    private fun plain(s: String) = s.lowercase(java.util.Locale.ROOT).replace("'", "").map { if (it in 'a'..'z' || it in '0'..'9') it else ' ' }.joinToString("")
}
