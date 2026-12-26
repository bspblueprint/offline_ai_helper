package com.bspblueprint.aihelper.phone

import android.Manifest
import android.accounts.Account
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import android.provider.Settings
import android.util.Log
import com.bspblueprint.aihelper.phone.ClockTalk.Act
import com.bspblueprint.aihelper.phone.ClockTalk.Result
import java.util.Calendar
import java.util.TimeZone

/**
 * Puts tasks in the phone's calendar, with a reminder at their time. The calendar app reminds, not Thunai. A Google calendar syncs with the Google
 * account, like anything else in it. Being signed in to Google isn't enough for that: the Google Calendar app must share its data with other apps (a switch of its own), and the account must sync its calendar. So the answer says when they don't.
 */
class TaskCalendar(private val context: Context) {
    fun allowed() = NEEDED.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Adds [task] and reads it back. */
    fun add(task: Act.Task): Result {
        if (!allowed()) return Result.NotAllowed
        return try {
            val into = calendar() ?: return Result.NoApp
            val zone = TimeZone.getDefault()
            // a whole day is counted from midnight in UTC, wherever the phone is
            val start = if (task.timed) task.at else Calendar.getInstance(zone).apply { timeInMillis = task.at }.let { d -> Calendar.getInstance(UTC).apply { clear(); set(d.get(Calendar.YEAR), d.get(Calendar.MONTH), d.get(Calendar.DAY_OF_MONTH)) }.timeInMillis }
            val values = ContentValues().apply {
                put(Events.CALENDAR_ID, into.id)
                put(Events.TITLE, task.title); put(Events.DESCRIPTION, "Added by Thunai"); put(Events.DTSTART, start)
                put(Events.EVENT_TIMEZONE, if (task.timed) zone.id else "UTC"); put(Events.ALL_DAY, if (task.timed) 0 else 1); put(Events.HAS_ALARM, if (task.timed) 1 else 0)
                // an event that repeats has a length in place of an end
                if (task.days.isEmpty()) put(Events.DTEND, start + if (task.timed) HALF_HOUR else DAY)
                else { put(Events.DURATION, if (task.timed) "PT30M" else "P1D"); put(Events.RRULE, "FREQ=WEEKLY;BYDAY=" + task.days.sorted().joinToString(",") { DAYS[it - 1] }) }
            }
            val id = context.contentResolver.insert(Events.CONTENT_URI, values)?.let(ContentUris::parseId) ?: return Result.Refused
            if (task.timed) context.contentResolver.insert(Reminders.CONTENT_URI, ContentValues().apply { put(Reminders.EVENT_ID, id); put(Reminders.MINUTES, 0); put(Reminders.METHOD, Reminders.METHOD_ALERT) })
            val there = context.contentResolver.query(ContentUris.withAppendedId(Events.CONTENT_URI, id), arrayOf(Events.TITLE, Events.DTSTART), null, null, null)?.use { it.moveToFirst() && it.getString(0) == task.title && it.getLong(1) == start } == true
            Log.i("AiHelper", "calendar: synced ${into.synced}, there $there")
            if (!there) Result.Refused else if (!into.synced) Result.NotSynced else Result.Set
        } catch (e: Exception) { Log.w("AiHelper", "the calendar refused", e); Result.Refused }
    }

    /** Opens Android's page with the accounts and what they sync. */
    fun openSync(): Result = try { context.startActivity(Intent(Settings.ACTION_SYNC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Result.Taken } catch (e: Exception) { Log.w("AiHelper", "no sync settings", e); Result.Refused }

    fun openApp(): Result = try { context.startActivity(context.packageManager.getLaunchIntentForPackage("com.google.android.calendar")!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Result.Taken } catch (e: Exception) { Log.w("AiHelper", "no Google Calendar", e); Result.Refused }

    /** The main calendar of the Google account, not a shared one, and not one that can only be read, like the holidays. Never one that is only on this phone: the task would seem lost. */
    private fun calendar(): Into? {
        val all = mutableListOf<Pair<Int, Into>>()
        context.contentResolver.query(
            Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.IS_PRIMARY, Calendars.VISIBLE, Calendars.ACCOUNT_NAME, Calendars.OWNER_ACCOUNT, Calendars.SYNC_EVENTS),
            "${Calendars.ACCOUNT_TYPE} = 'com.google' AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ${Calendars.CAL_ACCESS_CONTRIBUTOR}", null, Calendars._ID,
        )?.use { c ->
            while (c.moveToNext()) {
                // some calendar apps don't fill in which one is the main one
                val main = c.getInt(1) == 1 || c.getString(3) != null && c.getString(3) == c.getString(4)
                val synced = c.getInt(5) == 1 && runCatching { ContentResolver.getMasterSyncAutomatically() && ContentResolver.getSyncAutomatically(Account(c.getString(3), "com.google"), CalendarContract.AUTHORITY) }.getOrDefault(true)
                all += ((if (main) 4 else 0) + (if (synced) 2 else 0) + (if (c.getInt(2) == 1) 1 else 0)) to Into(c.getLong(0), synced)
            }
        }
        return all.sortedWith(compareByDescending<Pair<Int, Into>> { it.first }.thenBy { it.second.id }).firstOrNull()?.second
    }

    private class Into(val id: Long, val synced: Boolean)

    companion object {
        val NEEDED = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        private val UTC = TimeZone.getTimeZone("UTC")
        private const val HALF_HOUR = 30 * 60_000L
        private const val DAY = 24 * 3_600_000L
        private val DAYS = listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA")
    }
}
