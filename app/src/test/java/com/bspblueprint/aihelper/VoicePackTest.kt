package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.voice.DamagedPack
import com.bspblueprint.aihelper.voice.VoicePack
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class VoicePackTest {
    @get:Rule val tmp = TemporaryFolder()

    // small blocks (100 kB), so that a small pack has as many steps as a real one
    // laid out like the Whisper pack: big files that aren't needed before and after the ones that are
    private val content = linkedMapOf(
        "full-encoder.onnx" to Random(1).nextBytes(600_000),
        "decoder.onnx" to Random(2).nextBytes(400_000),
        "tokens.txt" to "the 0\nkernel 1\n".toByteArray(),
        "full-decoder.onnx" to Random(3).nextBytes(1_000_000),
    )
    private val archive: File by lazy {
        tmp.newFile("pack.tar.bz2").also { f ->
            TarArchiveOutputStream(BZip2CompressorOutputStream(f.outputStream(), 1)).use { tar ->
                content.forEach { (name, bytes) ->
                    tar.putArchiveEntry(TarArchiveEntry("pack/$name").apply { size = bytes.size.toLong() }); tar.write(bytes); tar.closeArchiveEntry()
                }
            }
        }
    }
    private val pack by lazy {
        VoicePack("t", "Test", "", archive.length(), archive.length() / 2, mapOf("decoder.onnx" to 400_000L, "tokens.txt" to content.getValue("tokens.txt").size.toLong()))
    }

    private fun check(dir: File) {
        assertTrue(pack.ready(dir))
        assertEquals(setOf("decoder.onnx", "tokens.txt"), dir.list()!!.toSet())
        pack.files.keys.forEach { assertArrayEquals(content[it], File(dir, it).readBytes()) }
    }

    @Test fun stopsAtTheLastFileItNeeds() {
        // the end of the pack is unreadable, which only shows if something reads that far
        java.io.RandomAccessFile(archive, "rw").use { it.seek(it.length() * 3 / 4); it.write(ByteArray(100_000)) }
        val dir = tmp.newFolder()
        pack.unpack(archive, dir)
        check(dir)
    }

    @Test fun progressMovesThroughFilesThatAreSkipped() {
        val seen = mutableListOf<Float>()
        pack.unpack(archive, tmp.newFolder()) { seen += it }
        assertEquals(seen.sorted(), seen)
        assertTrue(seen.distinct().count { it < 0.4f } >= 3) // still inside the first file, which isn't needed
        assertTrue(seen.last() <= 1f)
    }

    @Test fun aFileCutShortIsUnpackedAgainAndAFinishedOneIsKept() {
        val dir = tmp.newFolder()
        var n = 0
        assertThrows(IllegalStateException::class.java) { pack.unpack(archive, dir) { if (File(dir, "decoder.onnx").length() > 150_000 && n++ > 0) error("the app was closed") } }
        assertFalse(pack.ready(dir))
        assertEquals(setOf("decoder.onnx", "tokens.txt"), pack.missing(dir))
        File(dir, "tokens.txt").apply { writeBytes(content.getValue("tokens.txt")); setLastModified(1_000_000_000_000) }
        pack.unpack(archive, dir)
        check(dir)
        assertEquals(1_000_000_000_000, File(dir, "tokens.txt").lastModified())
    }

    @Test fun aDamagedDownloadSaysSo() {
        archive.writeBytes(archive.readBytes().copyOf(800_000))
        assertThrows(DamagedPack::class.java) { pack.unpack(archive, tmp.newFolder()) }
        archive.writeBytes(ByteArray(800_000))
        assertThrows(DamagedPack::class.java) { pack.unpack(archive, tmp.newFolder()) }
    }

    @Test fun aFileThatCantBeSavedIsNotCalledADamagedDownload() {
        val dir = tmp.newFolder()
        File(dir, "decoder.onnx").mkdirs() // can't be written as a file
        val e = assertThrows(java.io.IOException::class.java) { pack.unpack(archive, dir) }
        assertFalse(e is DamagedPack)
    }

    @Test fun everyVoiceHasASample() {
        val dir = listOf(File("src/main/assets/samples"), File("app/src/main/assets/samples")).first { it.isDirectory }
        com.bspblueprint.aihelper.voice.Voices.all.filter { it.pack != null }.forEach { assertTrue(it.id, File(dir, "${it.id}.ogg").length() in 5_000..40_000) }
    }
}
