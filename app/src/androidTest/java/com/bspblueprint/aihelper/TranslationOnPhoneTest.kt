package com.bspblueprint.aihelper

import android.app.Application
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Llm
import com.bspblueprint.aihelper.llm.Models
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Translations to Tamil with the real model. Found on a Realme X: "The meeting is at 10 AM tomorrow." came back in English. */
@RunWith(AndroidJUnit4::class)
class TranslationOnPhoneTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

    @After fun asBefore() { Models.all.forEach { Llm.unload(it.slot) }; Store(app).useWeb = true }

    @Test fun itTranslatesToTamil() {
        TheModel.inPlace(app)
        Store(app).apply { speak = false; currentChat = null; useWeb = false; bigModel = null }
        lateinit var h: Hub
        InstrumentationRegistry.getInstrumentation().runOnMainSync { h = Hub(app) }
        val end = System.currentTimeMillis() + 200_000; while (!h.canSelfTest) { assertTrue("loading", System.currentTimeMillis() < end); Thread.sleep(50) }
        Translations.check(h) { Log.i("AiHelperTest", it) }
    }
}

/** The same for both engines. */
object Translations {
    private fun tamil(s: String) = s.any { it in '\u0B80'..'\u0BFF' }
    private fun q(ask: String, newChat: Boolean = true) = SelfTest.Question("translation", ask, "", newChat = newChat) { true }

    fun check(h: Hub, log: (String) -> Unit) = runBlocking {
        suspend fun ask(what: String, newChat: Boolean = true) = h.testOneNow(q(what, newChat)).also { log("translation: '$what' -> ${it.text.replace("\n", " / ")} (first word %.1f s) voice ${it.voice}".format(it.firstWord)) }
        // the three of the self-test, the first one several times: each answer takes a new chance
        for (t in SelfTest.QUESTIONS.filter { it.group == "English to Tamil" }.let { l -> List(4) { l[0] } + l.drop(1) }) {
            val a = h.testOneNow(t); log("translation: '${t.ask}' -> ${a.text.replace("\n", " / ")}")
            assertTrue("${t.ask}: ${a.text}", tamil(a.text)); assertFalse("${t.ask}: ${a.text}", a.text.any { it in 'a'..'z' })
        }
        for (t in listOf("Translate this to Tamil: Our business meeting is at five", "How do I say good morning in Tamil?")) assertTrue(tamil(ask(t).text))
        assertTrue("what was said before", tamil(ask("Translate that to Tamil", newChat = false).text))

        // when it repeats the English all the same, it is asked once more, and the English is neither shown nor said
        h.wrongFirst = "The meeting is at 10 AM tomorrow."
        val again = ask("Translate to Tamil: The meeting is at 10 AM tomorrow.")
        assertTrue(again.text, tamil(again.text)); assertFalse(again.text, "The meeting is" in again.text); assertFalse("${again.voice}", again.voice.any { "The meeting is" in it })
        assertTrue("the chat goes on from what the model has read", tamil(ask("Now translate to Tamil: Thank you", newChat = false).text))

        // everything else stays
        val hindi = ask("Translate to Hindi: Thank you for your help.").text
        assertTrue(hindi, hindi.any { it in '\u0900'..'\u097F' }); assertFalse(hindi, tamil(hindi))
        val english = ask("What is the capital of France? One word.").text
        assertTrue(english, "Paris" in english); assertFalse(english, tamil(english))
    }
}
