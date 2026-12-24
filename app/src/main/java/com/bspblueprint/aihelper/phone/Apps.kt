package com.bspblueprint.aihelper.phone

import android.content.Context
import android.content.Intent
import android.os.Build
import android.content.pm.PackageManager
import android.util.Log

/** The apps on this phone that can be opened. The list stays on the phone. */
class Apps(private val context: Context) {
    fun all(): List<AppName> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) else pm.queryIntentActivities(intent, 0)
        return found.map { AppName(it.loadLabel(pm).toString(), it.activityInfo.packageName) }.filter { it.id != context.packageName }
    }

    /** Opens the app, as a tap on its icon does. False if Android didn't. */
    fun open(app: AppName): Boolean = try {
        context.startActivity(context.packageManager.getLaunchIntentForPackage(app.id)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: Exception) { Log.w("AiHelper", "can't open ${app.id}", e); false }
}
