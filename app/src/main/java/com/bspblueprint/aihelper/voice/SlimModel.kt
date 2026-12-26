package com.bspblueprint.aihelper.voice

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Writes a small file next to a big ONNX model that has everything but the big weights, and says where those stand in the big file ("external data" in
 * ONNX). ONNX Runtime then reads them straight from there, without a copy in the app's own memory: Android can take such pages back at any time and read
 * them again, as it does with any file. The Tamil model so needs about 150 MB while it listens in place of 810 MB, see "Tamil" in the README.
 *
 * An ONNX file is a protobuf message. Only three of its levels are looked at: model > graph (7) > initializer (5) > raw_data (9).
 */
object SlimModel {
    /** Smaller weights are copied. */
    private const val BIG = 1 shl 16

    private class Field(val number: Int, val start: Int, val from: Int, val to: Int)

    /** Makes [slim] for [model]; both must be in the same folder. The big file isn't changed. Throws when it isn't what was expected. */
    fun write(model: File, slim: File) {
        require(model.parentFile == slim.parentFile)
        val b = RandomAccessFile(model, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
        val part = File(slim.path + ".part")
        part.outputStream().buffered().use { out ->
            fields(b, 0, b.limit()) { f ->
                if (f.number != 7) out.write(bytes(b, f.start, f.to))
                else {
                    val graph = ByteArrayOutputStream()
                    fields(b, f.from, f.to) { g -> graph.write((if (g.number == 5) pointer(b, g, model.name) else null) ?: bytes(b, g.start, g.to)) }
                    out.write(message(7, graph.toByteArray()))
                }
            }
        }
        if (!part.renameTo(slim)) throw IOException("${slim.name} couldn't be written")
    }

    /** The weight [f] without its numbers, but with the place where they stand. Null when it is small, or kept in another form. */
    private fun pointer(b: ByteBuffer, f: Field, name: String): ByteArray? {
        val all = mutableListOf<Field>(); fields(b, f.from, f.to) { all += it }
        val raw = all.singleOrNull { it.number == 9 }?.takeIf { it.to - it.from >= BIG } ?: return null
        val t = ByteArrayOutputStream()
        // 13 and 14 say where the numbers are: they are written anew
        all.filter { it.number != 9 && it.number != 13 && it.number != 14 }.forEach { t.write(bytes(b, it.start, it.to)) }
        for ((k, v) in listOf("location" to name, "offset" to "${raw.from}", "length" to "${raw.to - raw.from}")) t.write(message(13, message(1, k.toByteArray()) + message(2, v.toByteArray())))
        t.write(number(14 shl 3)); t.write(1)
        return message(5, t.toByteArray())
    }

    private fun fields(b: ByteBuffer, from: Int, to: Int, each: (Field) -> Unit) {
        var i = from
        fun number(): Long { var r = 0L; var shift = 0; while (true) { val c = b.get(i++).toInt(); r = r or ((c and 127).toLong() shl shift); shift += 7; if (c >= 0) return r; if (shift > 63) throw IOException("not an ONNX file") } }
        while (i < to) {
            val start = i; val tag = number().toInt()
            val size = when (tag and 7) { 0 -> { number(); 0L } 1 -> 8L; 2 -> number(); 5 -> 4L; else -> throw IOException("not an ONNX file") }
            if (size < 0 || size > to - i) throw IOException("not an ONNX file")
            each(Field(tag ushr 3, start, i, i + size.toInt()))
            i += size.toInt()
        }
    }

    private fun bytes(b: ByteBuffer, from: Int, to: Int) = ByteArray(to - from).also { b.duplicate().apply { position(from) }.get(it) }
    private fun number(n: Int): ByteArray { val o = ByteArrayOutputStream(); var v = n; while (v > 127) { o.write(v and 127 or 128); v = v ushr 7 }; o.write(v); return o.toByteArray() }
    private fun message(field: Int, content: ByteArray) = number(field shl 3 or 2) + number(content.size) + content
}
