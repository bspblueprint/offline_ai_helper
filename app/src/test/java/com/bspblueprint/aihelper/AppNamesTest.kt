package com.bspblueprint.aihelper

import com.bspblueprint.aihelper.phone.AppName
import com.bspblueprint.aihelper.phone.AppNames
import com.bspblueprint.aihelper.phone.AppNames.Found
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNamesTest {
    private val apps = listOf("YouTube", "YT Music", "WhatsApp", "WA Business", "Google Maps", "Gmail", "Chrome", "Google Play Store", "Camera", "Settings", "Photos", "Google Pay", "Phone", "Clock", "Instagram", "Google", "Messages", "Files", "Amazon", "Amazon Prime Video", "Termux")
        .map { AppName(it, "x." + it.lowercase().replace(" ", "")) }

    private fun opens(said: String): String? = AppNames.request(said)?.let { (AppNames.find(it.name, apps) as? Found.One)?.app?.label }

    @Test fun opensWhatIsAsked() {
        mapOf(
            "open YouTube" to "YouTube", "Open You Tube." to "YouTube", "Please open WhatsApp" to "WhatsApp", "can you open the camera app for me" to "Camera", "Launch Gmail" to "Gmail",
            "open maps" to "Google Maps", "open my gallery" to "Photos", "YouTube open pannu" to "YouTube", "whatsapp open pannunga" to "WhatsApp", "hey, please open settings now" to "Settings",
            "open play store" to "Google Play Store", "open amazon" to "Amazon", "start Termux" to "Termux", "open gpay da" to "Google Pay", "I want to open Instagram" to "Instagram", "open insta" to "Instagram",
        ).forEach { (said, app) -> assertEquals(said, app, opens(said)) }
    }

    @Test fun leavesQuestionsToTheModel() {
        listOf(
            "How do I open a serial port in C?", "open the device tree file and explain it", "What does open() return?", "open failed: permission denied", "Start the kernel build", "run dmesg", "Why did the driver not start?",
            "start a new recipe", "Open source licences, explain", "open YouTube and play a song", "go to the next step",
        ).forEach { assertNull(it, opens(it)) }
    }

    @Test fun asksWhenItIsNotSure() {
        assertEquals(listOf("YouTube"), (AppNames.find("you tub", apps) as Found.Ask).apps.map { it.label })
        val two = apps + AppName("Camera", "other.camera")
        assertEquals(2, (AppNames.find("camera", two) as Found.Ask).apps.size)
        assertEquals(Found.None, AppNames.find("log", apps))
        assertEquals(Found.None, AppNames.find("terminal", apps))
        assertTrue(AppNames.request("open the banking app")!!.sure)
    }

    @Test fun understandsTheAnswer() {
        val asked = listOf(AppName("Google Maps", "a"), AppName("Maps Go", "b"))
        assertEquals("b", AppNames.answer("the second one", asked)?.id)
        assertEquals("a", AppNames.answer("Google Maps.", asked)?.id)
        assertNull(AppNames.answer("What is the time?", asked))
        assertEquals("a", AppNames.answer("Yes please", asked.take(1))?.id)
        assertNull(AppNames.answer("no", asked.take(1)))
    }
}
