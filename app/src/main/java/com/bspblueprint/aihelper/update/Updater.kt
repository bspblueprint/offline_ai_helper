package com.bspblueprint.aihelper.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bspblueprint.aihelper.BuildConfig
import com.bspblueprint.aihelper.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A version that can be downloaded. [number] is its build number, the last part of its name. */
data class Release(val number: Int, val name: String, val url: String, val size: Long, val sha256: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Newest : UpdateState
    data class Found(val release: Release) : UpdateState
    data class Getting(val release: Release, val percent: Int) : UpdateState
    data class Asking(val release: Release) : UpdateState
    data class Problem(val message: String, val release: Release? = null) : UpdateState
}

/**
 * Finds a newer version among this project's public releases on GitHub, downloads it, and hands it to Android, which asks before it installs.
 * It sends nothing about the phone or its owner.
 */
class Updater(private val context: Context, private val scope: CoroutineScope, private val store: Store) {
    var state by mutableStateOf<UpdateState>(UpdateState.Idle); private set
    private var job: Job? = null

    /** At most once a day, and silent when there is nothing new or no internet. */
    /** An update that the app found by itself comes first in the settings. One that was asked for there stays where it was asked for. */
    var first = false

    fun checkQuietly() {
        val now = System.currentTimeMillis()
        if (BuildConfig.TRIAL || !store.updateCheck || job?.isActive == true || now - store.updateCheckedAt in 0..DAY) return
        job = scope.launch { runCatching { newest() }.onSuccess { r -> store.updateCheckedAt = now; if (r.number > BuildConfig.VERSION_CODE) { state = UpdateState.Found(r); first = true } } }
    }

    fun check() = start {
        first = false
        state = UpdateState.Checking
        val r = newest()
        store.updateCheckedAt = System.currentTimeMillis()
        state = if (r.number > BuildConfig.VERSION_CODE) UpdateState.Found(r) else UpdateState.Newest
    }

    fun allowed() = context.packageManager.canRequestPackageInstalls()
    fun allowIntent() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    fun install(r: Release) = start(r) {
        state = UpdateState.Getting(r, 0)
        val file = withContext(Dispatchers.IO) { download(r) { p -> scope.launch { if (state is UpdateState.Getting) state = UpdateState.Getting(r, p) } } }
        withContext(Dispatchers.IO) { inspect(file) }?.let { state = UpdateState.Problem(it, r); return@start }
        state = UpdateState.Asking(r)
        withContext(Dispatchers.IO) { hand(file) }
    }

    private fun start(r: Release? = null, block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try { block() } catch (e: IOException) { Log.w("AiHelper", "no answer from GitHub", e); state = UpdateState.Problem("Couldn’t reach GitHub. Check the internet and try again.", r) } catch (e: org.json.JSONException) { state = UpdateState.Problem("GitHub’s answer couldn’t be read. Try again later.", r) }
        }
    }

    fun result(ok: Boolean, message: String) {
        val r = (state as? UpdateState.Asking)?.release
        state = if (ok) UpdateState.Newest else UpdateState.Problem(message, r)
    }

    private suspend fun newest(): Release = withContext(Dispatchers.IO) {
        val c = open("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            when (c.responseCode) {
                200 -> parse(c.inputStream.bufferedReader().readText())
                403, 429 -> fromPage() // phones on one mobile network share an address, and GitHub counts them together
                else -> throw IOException("GitHub answered ${c.responseCode}")
            }
        } finally { c.disconnect() }
    }

    /** The newest version by where the project's "latest release" page leads. It isn't limited, but tells neither size nor checksum. */
    private fun fromPage(): Release {
        val c = open("https://github.com/${BuildConfig.REPO}/releases/latest")
        c.instanceFollowRedirects = false
        try { return parsePage(c.getHeaderField("Location") ?: throw IOException("GitHub answered ${c.responseCode}")) } finally { c.disconnect() }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 20_000
        setRequestProperty("User-Agent", "Thunai-app")
    }

    private suspend fun download(r: Release, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "update.apk")
        val c = open(r.url)
        try {
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            val size = if (r.size > 0) r.size else c.contentLengthLong
            val hash = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var shown = 0
            file.outputStream().use { out ->
                c.inputStream.use { input ->
                    val part = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(part)
                        if (n < 0) break
                        out.write(part, 0, n); hash.update(part, 0, n); done += n
                        val p = (done * 100 / size.coerceAtLeast(1)).toInt().coerceAtMost(100)
                        if (p != shown) { shown = p; progress(p) }
                    }
                }
            }
            if ((size > 0 && done != size) || (r.sha256 != null && hash.digest().joinToString("") { "%02x".format(it) } != r.sha256)) { file.delete(); throw IOException("incomplete download") }
            file
        } finally { c.disconnect() }
    }

    /** Null if Android will accept the file as an update of this app, or why not. */
    private fun inspect(file: File): String? {
        val pm = context.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val new = pm.getPackageArchiveInfo(file.path, flag)
        if (new == null || new.packageName != context.packageName) return "The downloaded file isn’t this app. Try again."
        // some phones don't read the signer of a file; Android checks it again when it installs
        val theirs = signers(new)
        if (theirs.isNotEmpty() && theirs != signers(pm.getPackageInfo(context.packageName, flag)))
            return "This version was signed with a different key, so Android can’t install it over this one. Uninstall the app once, then install the new version from GitHub. That removes its chats, notes and downloaded models."
        return null
    }

    private fun signers(p: PackageInfo): Set<String> =
        ((if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") p.signatures) ?: emptyArray()).map { it.toCharsString() }.toSet()

    private fun hand(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("aihelper", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val back = PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(back.intentSender)
        }
        file.delete()
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        /** The open app’s updater, for the installer's answer. */
        @Volatile var current: Updater? = null

        /** From an address like https://github.com/owner/project/releases/tag/v1.0.40, whose file is always named the same way. */
        fun parsePage(location: String): Release {
            val tag = Regex("/releases/tag/(v\\d+\\.\\d+\\.\\d+)$").find(location)?.groupValues?.get(1) ?: throw IOException("no version in the address")
            val name = tag.removePrefix("v")
            return Release(name.substringAfterLast('.').toInt(), name, "https://github.com/${BuildConfig.REPO}/releases/download/$tag/Thunai-$name.apk", 0, null)
        }

        fun parse(json: String): Release {
            val o = JSONObject(json)
            val tag = o.getString("tag_name")
            val files = o.getJSONArray("assets")
            val apk = (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") } ?: throw IOException("no APK in $tag")
            val number = tag.substringAfterLast('.').toIntOrNull() ?: throw IOException("unknown version $tag")
            return Release(number, tag.removePrefix("v"), apk.getString("browser_download_url"), apk.getLong("size"), apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        }
    }
}

/** Android's answers while it installs. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.current?.result(true, "")
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.current?.result(false, "Not installed. You can try again any time.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Updater.current?.result(false, "Android can’t install it over this version. Uninstall the app once, then install the new version from GitHub.")
            else -> Updater.current?.result(false, "Android couldn’t install it: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "no reason given"}")
        }
    }
}
