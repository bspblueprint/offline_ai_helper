package com.bspblueprint.aihelper

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.Application
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.phone.TaskCalendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Real alarms, timers and tasks in the test phone's Clock app and calendar, asked for as in the chat. No model is needed. */
@RunWith(AndroidJUnit4::class)
class ClockOnPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private val clockApp by lazy { app.packageManager.queryIntentActivities(Intent(AlarmClock.ACTION_SET_ALARM), 0).map { it.activityInfo.packageName }.also { log("clock apps: $it") }.first() }

    private fun log(s: String) { Log.i("AiHelperTest", s) }
    private fun shell(c: String) = ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(c)).bufferedReader().use { it.readText() }
    private fun next(): Calendar? = app.getSystemService(AlarmManager::class.java).nextAlarmClock?.let { Calendar.getInstance().apply { timeInMillis = it.triggerTime } }
    private fun said(at: Long) = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(at))

    private fun front() = shell("dumpsys activity activities").lines().firstOrNull { "ResumedActivity" in it }.orEmpty()
    /** Thunai, which is still open, comes to the front again. */
    private fun back() {
        shell("am start -W -n ${app.packageName}/${MainActivity::class.java.name}")
        val end = SystemClock.elapsedRealtime() + 15_000; while (app.packageName !in front()) { assertTrue(front(), SystemClock.elapsedRealtime() < end); Thread.sleep(200) }
        Thread.sleep(500)
    }

    private fun ask(h: Hub, q: String, meanwhile: () -> Unit = {}): String {
        val n = h.messages.size; val began = SystemClock.elapsedRealtime()
        inst.runOnMainSync { h.send(q) }
        meanwhile()
        while (h.messages.size < n + 2) { assertTrue("no answer to $q", SystemClock.elapsedRealtime() - began < 30_000); Thread.sleep(20) }
        return h.messages.last().text.also { log("clock: '$q' -> $it (${SystemClock.elapsedRealtime() - began} ms)") }
    }

    @After fun noAlarmsLeft() { shell("pm clear $clockApp"); shell("settings delete system time_12_24"); shell("content delete --uri content://com.android.calendar/events"); shell("content delete --uri content://com.android.calendar/calendars") }

    @Test fun setsAlarmsAndTimers() {
        shell("pm clear $clockApp"); shell("settings put system time_12_24 12")
        inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val h = (app as AiApp).hub
        inst.runOnMainSync { h.newChat() }
        fun ask(q: String) = ask(h, q)
        assertEquals("no alarm to begin with", null, next())

        // two hours from now, as a person would say it
        val soon = Calendar.getInstance().apply { add(Calendar.MINUTE, 120); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val answer = ask("Set an alarm for ${said(soon.timeInMillis)} to call mom")
        assertTrue(answer, answer.startsWith("Alarm \u201ccall mom\u201d set for ${said(soon.timeInMillis)} to"))
        assertEquals("Android's own next alarm", soon.time, next()?.time)

        // a later one is hidden behind it, and Thunai doesn't claim to have seen it
        val later = said(soon.timeInMillis + 3 * 3_600_000L)
        ask("Set an alarm for $later").let { assertTrue(it, it.startsWith("I gave the Clock app an alarm for $later")) }
        // both are really there: without the first, the second is next
        log("clock: alarms: " + shell("dumpsys alarm").lines().filter { clockApp in it && "ALARM" in it.uppercase() }.take(6).joinToString(" | ") { it.trim().take(160) })

        // an earlier one, in Tamil, after a question
        val first = Calendar.getInstance().apply { add(Calendar.MINUTE, 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val hour = (first.get(Calendar.HOUR_OF_DAY) + 11) % 12 + 1
        ask("$hour:${"%02d".format(first.get(Calendar.MINUTE))} மணிக்கு அலாரம் வை").let { assertTrue(it, it.endsWith("மணியா?")) }
        ask(if (first.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM").let { assertTrue(it, it.endsWith("மணிக்கு அலாரம் வைத்துவிட்டேன்.")) }
        assertEquals(first.time, next()?.time)

        assertEquals("Timer started for 10 minutes.", ask("Set a timer for 10 minutes"))
        Thread.sleep(1500)
        // the running timer shows as a notification, or as an alarm of the Clock app's own
        fun seen(what: String) = shell("dumpsys $what").lines().filter { "deskclock" in it && "timer" in it.lowercase() }.also { l -> log("clock: timer in $what: " + l.take(5).joinToString(" | ") { it.trim().take(220) }) }
        assertTrue("the Clock app runs the timer", listOf("notification --noredact", "alarm", "activity services").map(::seen).any { it.isNotEmpty() })

        // the Clock app stays behind Thunai, so that a live chat goes on
        front().let { log("clock: at the front: ${it.trim()}"); assertTrue(it, app.packageName in it) }

        assertEquals("6 in the morning or 6 in the evening?", ask("set an alarm for 6"))
        assertEquals("Okay, I haven't set anything.", ask("cancel"))
        // Android opens nothing for an app that isn't on the screen, and doesn't say so
        inst.runOnMainSync { h.shown(false) }
        ask("Set a timer for 5 minutes").let { assertTrue(it, "nothing is set" in it) }
        inst.runOnMainSync { h.shown(true); h.newChat() }
    }

    /** Presses a button of Android's own question. */
    private fun press(id: String, text: String) {
        val ui = inst.uiAutomation
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        val end = SystemClock.elapsedRealtime() + 20_000
        while (SystemClock.elapsedRealtime() < end) {
            val root = ui.rootInActiveWindow
            val button = root?.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/$id")?.firstOrNull() ?: root?.findAccessibilityNodeInfosByText(text)?.firstOrNull { it.isClickable && it.packageName != app.packageName }
            if (button != null && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            Thread.sleep(200)
        }
        throw AssertionError("Android didn't ask")
    }

    private fun calendar(name: String, type: String, owner: String = name, access: Int = Calendars.CAL_ACCESS_OWNER): Long = ContentUris.parseId(app.contentResolver.insert(
        Calendars.CONTENT_URI.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true").appendQueryParameter(Calendars.ACCOUNT_NAME, name).appendQueryParameter(Calendars.ACCOUNT_TYPE, type).build(),
        ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, name); put(Calendars.ACCOUNT_TYPE, type); put(Calendars.NAME, owner); put(Calendars.CALENDAR_DISPLAY_NAME, owner); put(Calendars.CALENDAR_COLOR, 0xFF3B6FD8.toInt())
            put(Calendars.CALENDAR_ACCESS_LEVEL, access); put(Calendars.OWNER_ACCOUNT, owner); put(Calendars.VISIBLE, 1); put(Calendars.SYNC_EVENTS, 1)
        },
    )!!)

    /** The phone has no Google account, so its Google calendar here is a stand-in that nothing syncs. */
    @Test fun addsTasksToTheCalendar() {
        shell("settings put system time_12_24 12")
        inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val h = (app as AiApp).hub
        inst.runOnMainSync { h.newChat() }
        // Android asks the first time, and a no is taken as a no
        if (TaskCalendar.NEEDED.any { app.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            ask(h, "Remind me to call the bank tomorrow at 5 PM") { press("permission_deny_button", "Don\u2019t allow") }.let { assertTrue(it, it.startsWith("I can add it only if you allow the calendar")) }
            Thread.sleep(500)
            ask(h, "Remind me to call the bank tomorrow at 5 PM") { press("permission_allow_button", "Allow") }.let { assertTrue(it, "nothing is added" in it) }
        }
        // a calendar that is only on the phone doesn't count: Karuna's phone had no Google calendar, and the task would have seemed lost
        calendar("Phone", CalendarContract.ACCOUNT_TYPE_LOCAL)
        ask(h, "Remind me to call the bank tomorrow at 5 PM").let { assertTrue(it, "no Google calendar on this phone, so nothing is added" in it) }
        // the test phone may not have Google's app
        val there = app.packageManager.getLaunchIntentForPackage("com.google.android.calendar") != null
        ask(h, "Yes").let { assertTrue(it, it.startsWith(if (there) "Opening Google Calendar." else "I couldn't open the Google Calendar app")) }
        if (there) { Thread.sleep(2000); back() }
        assertEquals("nothing was added", 0, app.contentResolver.query(Events.CONTENT_URI, arrayOf(Events._ID), null, null, null)!!.use { it.count })

        // five Google calendars, as on Karuna's phone: holidays and birthdays can only be read, two are shared, one is the account's own
        val me = "someone@example.com"
        calendar(me, "com.google", "holidays", Calendars.CAL_ACCESS_READ); calendar(me, "com.google", "birthdays", Calendars.CAL_ACCESS_READ); calendar(me, "com.google", "family"); calendar(me, "com.google", "team", Calendars.CAL_ACCESS_EDITOR)
        val google = calendar(me, "com.google")
        val at = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 17); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        ask(h, "Remind me to call the bank tomorrow at 5 PM").let { assertTrue(it, it.startsWith("Added to the Google calendar on this phone: \u201cCall the bank\u201d, 5:00 PM tomorrow, ") && "sync is off" in it) }
        ask(h, "yes").let { assertTrue(it, it.startsWith("Opening the sync settings.")) }
        Thread.sleep(2500); front().let { log("calendar: after yes at the front: ${it.trim()}"); assertTrue(it, "settings" in it.lowercase()) }
        back()
        ask(h, "Add a task to buy milk tomorrow")
        ask(h, "Remind me every weekday at 9 AM to drink water").let { assertTrue(it, "9:00 AM every weekday" in it) }
        ask(h, "நாளை காலை 9 மணிக்கு பால் வாங்க நினைவூட்டு").let { assertTrue(it, "“பால் வாங்க”" in it) }

        val events = mutableMapOf<String, List<String?>>()
        app.contentResolver.query(Events.CONTENT_URI, arrayOf(Events.TITLE, Events.CALENDAR_ID, Events.DTSTART, Events.ALL_DAY, Events.RRULE, Events._ID), "${Events.DELETED} = 0", null, null)!!.use { c -> while (c.moveToNext()) events[c.getString(0)] = (1..5).map { c.getString(it) } }
        log("calendar: $events")
        assertEquals(listOf("$google", "$at", "0", null), events.getValue("Call the bank").take(4))
        assertEquals("$google", events.getValue("Buy milk")[0]); assertEquals("1", events.getValue("Buy milk")[2]); assertEquals(0L, events.getValue("Buy milk")[1]!!.toLong() % 86_400_000)
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", events.getValue("Drink water")[3]); assertTrue("பால் வாங்க" in events)
        app.contentResolver.query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES, Reminders.METHOD), "${Reminders.EVENT_ID} = ?", arrayOf(events.getValue("Call the bank")[4]), null)!!.use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)); assertEquals(Reminders.METHOD_ALERT, c.getInt(1)) }
        inst.runOnMainSync { h.newChat() }
    }
}
