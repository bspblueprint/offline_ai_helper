package com.bspblueprint.aihelper

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.bspblueprint.aihelper.phone.TaskCalendar
import com.bspblueprint.aihelper.ui.AppScreen

class AiApp : Application() {
    lateinit var hub: Hub; private set
    override fun onCreate() { super.onCreate(); if (!GpuTrial.isHere() && !WayTrial.isHere()) hub = Hub(this) }
}

class MainActivity : ComponentActivity() {
    private val hub get() = (application as AiApp).hub

    private val pickNotes = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> hub.addNotes(uris) }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { hub.addPhoto(it) }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { hub.addShot(it) }
    private var afterMic: (() -> Unit)? = null
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) afterMic?.invoke(); afterMic = null }

    private var afterCalendar: ((Boolean) -> Unit)? = null
    private val askCalendar = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ok -> afterCalendar?.invoke(ok.isNotEmpty() && ok.values.all { it }); afterCalendar = null }

    private fun withMic(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else { afterMic = action; askMic.launch(Manifest.permission.RECORD_AUDIO) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hub.askForCalendar = { then -> afterCalendar?.invoke(false); afterCalendar = then; askCalendar.launch(TaskCalendar.NEEDED) }
        setContent {
            AppScreen(
                hub,
                onPickNotes = { pickNotes.launch(arrayOf("text/*", "application/pdf", "application/octet-stream", "application/x-sh", "application/json", "application/xml")) },
                onMic = { withMic { hub.listen() } },
                onCall = { withMic { hub.startCall() } },
                onGallery = { if (hub.mayAddPhoto()) pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                // a phone without a camera app
                onCamera = { if (hub.mayAddPhoto()) runCatching { takePhoto.launch(hub.photos.forCamera()) } },
            )
        }
    }

    // a question that is still open can't be answered any more
    override fun onDestroy() { hub.askForCalendar = null; afterCalendar?.invoke(false); afterCalendar = null; super.onDestroy() }
    override fun onStart() { super.onStart(); hub.shown(true) }
    override fun onStop() { hub.shown(false); super.onStop() }
    override fun onResume() { super.onResume(); hub.updater.checkQuietly(); hub.keepDownloading() }
}
