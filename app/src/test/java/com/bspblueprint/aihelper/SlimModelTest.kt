package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.voice.SlimModel
import com.bspblueprint.aihelper.voice.TamilRoom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SlimModelTest {
    @get:Rule val tmp = TemporaryFolder()

    // a protobuf message by hand: numbers below 128 take one byte
    private fun size(n: Int): ByteArray = if (n < 128) byteArrayOf(n.toByte()) else byteArrayOf((n and 127 or 128).toByte()) + size(n ushr 7)
    private fun part(field: Int, content: ByteArray) = byteArrayOf((field shl 3 or 2).toByte()) + size(content.size) + content
    private fun part(field: Int, text: String) = part(field, text.toByteArray())
    private fun number(field: Int, n: Int) = byteArrayOf((field shl 3).toByte()) + size(n)
    private fun weight(name: String, raw: ByteArray) = number(1, raw.size) + number(2, 3) + part(8, name) + part(9, raw)

    @Test fun bigWeightsStayInTheirFile() {
        val big = ByteArray(70_000) { (it * 7).toByte() }; val small = ByteArray(300) { it.toByte() }
        val node = part(1, part(1, "x") + part(4, "MatMulInteger")); val end = part(2, part(1, "ai.onnx") + number(2, 17))
        val model = tmp.newFile("encoder.onnx").apply { writeBytes(number(1, 8) + part(7, node + part(5, weight("small", small)) + part(5, weight("big", big)) + part(2, "graph")) + end) }
        val before = model.readBytes(); val slim = File(tmp.root, "slim.onnx")
        SlimModel.write(model, slim)
        assertArrayEquals("the model itself isn't changed", before, model.readBytes())
        val at = before.indices.first { i -> i + big.size <= before.size && before[i] == big[0] && before[i + 1] == big[1] && before.copyOfRange(i, i + big.size).contentEquals(big) }
        val pointer = number(1, big.size) + number(2, 3) + part(8, "big") + listOf("location" to "encoder.onnx", "offset" to "$at", "length" to "${big.size}").map { (k, v) -> part(13, part(1, k) + part(2, v)) }.reduce(ByteArray::plus) + number(14, 1)
        assertArrayEquals(number(1, 8) + part(7, node + part(5, weight("small", small)) + part(5, pointer) + part(2, "graph")) + end, slim.readBytes())
        assertEquals("nothing else is left", setOf("encoder.onnx", "slim.onnx"), tmp.root.list()!!.toSet())
    }

    @Test fun anotherFileIsNotTakenForAModel() {
        val f = tmp.newFile("a.onnx").apply { writeText("<html>This page isn't a model at all</html>") }
        assertThrows(Exception::class.java) { SlimModel.write(f, File(tmp.root, "b.onnx")) }
        assertFalse(File(tmp.root, "b.onnx").exists())
    }

    @Test fun tamilTakesTheRoomThereIs() {
        val low = 226_000_000L; val plenty = 1_200_000_000L
        assertEquals(TamilRoom.Quick, TamilRoom.of(2_000_000_000, low, plenty)); assertEquals(TamilRoom.Quick, TamilRoom.of(1_200_000_000, low, plenty))
        // where it was turned down before
        assertEquals(TamilRoom.Small, TamilRoom.of(1_199_000_000, low, plenty)); assertEquals(TamilRoom.Small, TamilRoom.of(700_000_000, low, plenty))
        assertNull(TamilRoom.of(500_000_000, low, plenty)); assertNull("Android is short of memory itself", TamilRoom.of(700_000_000, 450_000_000, plenty))
    }
}
