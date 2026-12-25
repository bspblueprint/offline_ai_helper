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
import com.bspblueprint.aihelper.ui.AppScreen
import java.io.File

class AiApp : Application() {
    lateinit var hub: Hub; private set
    // the processes that try something out, whose names have a colon, must not start the rest of the app
    override fun onCreate() { super.onCreate(); if (':' !in runCatching { File("/proc/self/cmdline").readText() }.getOrDefault("")) hub = Hub(this) }
}

class MainActivity : ComponentActivity() {
    private val hub get() = (application as AiApp).hub

    private val pickNotes = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> hub.addNotes(uris) }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { hub.addPhoto(it) }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { hub.addShot(it) }
    private var afterMic: (() -> Unit)? = null
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) afterMic?.invoke(); afterMic = null }

    private fun withMic(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else { afterMic = action; askMic.launch(Manifest.permission.RECORD_AUDIO) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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

    override fun onStart() { super.onStart(); hub.shown(true) }
    override fun onStop() { hub.shown(false); super.onStop() }
    override fun onResume() { super.onResume(); hub.updater.checkQuietly(); hub.keepDownloading() }
}
