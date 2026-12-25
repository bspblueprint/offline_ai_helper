package com.bspblueprint.aihelper.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RobotTest {
    /** Every face the robot shows in the first [seconds] of a mood. */
    private fun faces(mood: Mood, seconds: Int) = (0 until seconds * 1000L step Moves.step(mood)).map { Moves.face(mood, it, 0.5f) }
    private fun changesASecond(mood: Mood) = faces(mood, 60).zipWithNext().count { (a, b) -> a != b } / 60f

    @Test fun itStandsStillMostOfTheTime() {
        // each change is one drawing; a screen that moves all the time takes 60
        assertTrue("idle ${changesASecond(Mood.Idle)}", changesASecond(Mood.Idle) < 1.5f)
        assertTrue("attentive ${changesASecond(Mood.Attentive)}", changesASecond(Mood.Attentive) < 1.5f)
        assertTrue("thinking ${changesASecond(Mood.Thinking)}", changesASecond(Mood.Thinking) < 4f)
        assertTrue("speaking ${changesASecond(Mood.Speaking)}", changesASecond(Mood.Speaking) < 10f)
    }

    @Test fun everyMoodLooksDifferent() {
        val idle = faces(Mood.Idle, 12); val attentive = faces(Mood.Attentive, 12); val thinking = faces(Mood.Thinking, 12); val speaking = faces(Mood.Speaking, 12)
        listOf(idle, attentive, thinking, speaking).forEach { f -> assertTrue("it blinks", f.any { it.open == 0f } && f.count { it.open == 1f } > f.size * 0.8) }
        assertTrue("the mouth moves only when it speaks", (idle + attentive + thinking).all { it.mouth == 0f } && speaking.map { it.mouth }.distinct().size > 6)
        assertTrue("the ears go out when it listens", attentive.all { it.ears == 1f } && (idle + thinking + speaking).all { it.ears == 0f })
        assertEquals("the dots light up in turn", setOf(0, 1, 2), thinking.map { it.dots }.toSet())
    }

    @Test fun aChangeOfMoodHasNoJump() {
        val from = Moves.face(Mood.Idle, 0); val to = Moves.face(Mood.Attentive, 0)
        assertEquals(to.tilt / 2, from.towards(to, 0.5f).tilt, 0.001f)
        assertEquals(to, from.towards(to, 1f))
    }

    @Test fun aVoiceIsToldFromTheRoom() {
        fun heard(room: Float, voice: Float): Pair<Boolean, Boolean> {
            val l = Loudness(); var t = 0L; var quiet = false
            repeat(300) { t += 100; if (l.speaks(room, t) && it > 150) quiet = true }
            t += 100
            return quiet to l.speaks(voice, t)
        }
        assertEquals("a silent room", false to true, heard(0.002f, 0.03f))
        assertEquals("a fan", false to true, heard(0.02f, 0.12f))
        val l = Loudness()
        assertTrue(l.speaks(0.1f, 1000)); assertTrue("a short pause", l.speaks(0.001f, 1500)); assertFalse("silence", l.speaks(0.001f, 1800))
    }
}
