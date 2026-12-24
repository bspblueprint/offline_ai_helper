package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.voice.Phonemes
import com.bspblueprint.aihelper.voice.SpokenText
import com.bspblueprint.aihelper.voice.Voices
import com.bspblueprint.aihelper.voice.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** How written words become the sounds that Piper's voices are made from, with the word list the app ships. */
class PhonemesTest {
    private val file = File("src/main/assets/words.bin")
    private val words = Words(file.inputStream())
    private val p = Phonemes(words)

    /** The sounds in the voices' own tokens.txt, which is the same for all of them. */
    private val known = " !\"#$'(),-.0123456789:;?X^_abcdefghijklmnopqrstuvwxyzæçðøħŋœǀǁǂǃɐɑɒɓɔɕɖɗɘəɚɛɜɞɟɠɡɢɣɤɥɦɧɨɪɫɬɭɮɯɰɱɲɳɴɵɶɸɹɺɻɽɾʀʁʂʃʄʈʉʊʋʌʍʎʏʐʑʒʔʕʘʙʛʜʝʟʡʢʲˈˌːˑ˞βθχᵻⱱ".toSet()

    @Test fun findsEveryWordOfTheList() {
        var n = 0
        GZIPInputStream(file.inputStream()).bufferedReader().forEachLine { line ->
            val (w, s) = line.split('\t')
            if (n++ % 50 == 0) assertEquals(s, words[w]) // a sample; every line is checked for its sounds
            assertTrue("$w has a sound the voices don't know: $s", s.all { it in known })
        }
        assertTrue(n > 150_000)
        listOf("", "zzzzzz", "kernelx", "A", "~").forEach { assertNull(it, words[it]) }
    }

    @Test fun saysAPlainSentence() {
        assertEquals("ðə kˈɜːnəl dɹˈaɪvə kʊd nˌɒt fˈaɪnd ðə klˈɒk, sˌəʊ ðə pɹˈəʊb fˈeɪld.", p.sentence("The kernel driver could not find the clock, so the probe failed."))
    }

    @Test fun wordsRunIntoEachOther() {
        assertEquals("fəɹ ɐ mˈɪnɪt", p.sentence("for a minute"))
        assertEquals("ðɪ ˈɛɹə", p.sentence("the error"))
        assertEquals("ðɪ ˈɛɹə, and", p.sentence("the error, and"))
    }

    /** The old voice left these words out without a word about it. */
    @Test fun noWordIsLeftOut() {
        assertEquals("dɪvˈaɪsɪz", p.sentence("devices"))
        assertEquals("kˈɒnfɪɡ", p.sentence("config"))
        assertEquals("fˈaɪlsˌɪstəm", p.sentence("filesystem"))
        assertEquals("ˌaɪtuːsˈiː", p.sentence("I2C"))
        assertEquals("jˌuːˌɛsbˈiː", p.sentence("USB"))
        assertEquals("ˌɛliːdˈiː lˈɛd", p.sentence("LED led"))
        val text = "Remounting unmapped workqueues, hotplugging at 3.3V; /dev/i2c-1 0x48 RK3399 Vikram xyzzy GPIOs qwrt U-Boot ArmBoard."
        val said = p.sentence(text)
        assertTrue(said, said.all { it in known })
        assertEquals(said, 30, said.split(' ').size)
        for (w in listOf("a", "I", "B", "7", "x86", "0", "007", "don't", "device's", "Yavin", "ss", "eee", "e", "123456789")) assertTrue(w, p.sentence(w).isNotBlank())
        assertEquals("", p.sentence("-- !! ..."))
    }

    @Test fun numbersAndUnits() {
        assertEquals("Set it to 3.3 volts at 400 kilohertz.", SpokenText.sentences("Set it to 3.3V at 400 kHz.") { true }.single())
        assertEquals("Type 5 A works for example at 50 percent.", SpokenText.sentences("Type 5 A works e.g. at 50%.") { true }.single())
        assertEquals("θɹˈiː pˈɔɪnt θɹˈiː vˈəʊlts", p.sentence("3.3 volts"))
    }

    @Test fun theVoicesCanBeToldApart() {
        assertEquals(Voices.all.size, Voices.all.map { it.id }.toSet().size)
        val packs = Voices.all.mapNotNull { it.pack }.distinct()
        assertEquals(packs.size, packs.map { it.key }.toSet().size)
        Voices.piper.forEach { v -> assertTrue(v.model, v.pack!!.url.endsWith("vits-piper-${v.model.removeSuffix(".onnx")}.tar.bz2")) }
        assertEquals(Voices.DEFAULT, Voices.byId("gone"))
    }

    /** Kathleen and Danny never learned the British o of "log": with it they say "lick". */
    @Test fun americanVoicesGetAmericanSounds() {
        val us = File("src/main/assets/words-us.bin")
        GZIPInputStream(us.inputStream()).bufferedReader().forEachLine { l -> val s = l.substringAfter('\t'); assertTrue(l, s.all { it in known } && 'ɒ' !in s && "əʊ" !in s && 'g' !in s) }
        val a = Phonemes(Words(us.inputStream()), american = true)
        assertEquals("lˈɔːɡ", a.sentence("log"))
        assertEquals("bˈoːɹd", a.sentence("board"))
        val s = a.sentence("The U-Boot log of the devtmpfs zorgon is on COM4, or in nonvolatile memory near you.")
        assertTrue(s, 'ɒ' !in s && "əʊ" !in s && Regex("a(?![ɪʊ])").find(s) == null)
        assertTrue("lˈɒɡ" in p.sentence("log"))
    }
}
