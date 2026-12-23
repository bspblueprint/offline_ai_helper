package com.bspblueprint.aihelper

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.bspblueprint.aihelper.ui.AppScreen

class AiApp : Application() {
    lateinit var hub: Hub; private set
    override fun onCreate() { super.onCreate(); hub = Hub(this) }
}

class MainActivity : ComponentActivity() {
    private val hub get() = (application as AiApp).hub

    private val pickNotes = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> hub.addNotes(uris) }
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) hub.listen() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppScreen(
                hub,
                onPickNotes = { pickNotes.launch(arrayOf("text/*", "application/pdf", "application/octet-stream", "application/x-sh", "application/json", "application/xml")) },
                onMic = {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) hub.listen()
                    else askMic.launch(Manifest.permission.RECORD_AUDIO)
                },
            )
        }
    }

    override fun onResume() { super.onResume(); hub.updater.checkQuietly() }
}
