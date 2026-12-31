package com.bench.soundboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File

class MainActivity : ComponentActivity() {

    private var service: SoundboardService? = null
    private lateinit var soundList: LinearLayout

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as SoundboardService.LocalBinder).service()
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null }
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "sound_${System.currentTimeMillis()}"
        val dest = File(soundsDir(), name)
        contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        addSoundButton(dest)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        startForegroundService(Intent(this, SoundboardService::class.java))
        bindService(Intent(this, SoundboardService::class.java), connection, Context.BIND_AUTO_CREATE)
        startService(Intent(this, OverlayService::class.java))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(32, 32, 32, 32)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        soundList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val header = TextView(this).apply {
            text = "Soundboard"
            setTextColor(Color.BLACK)
            textSize = 20f
            setPadding(0, 0, 0, 24)
        }
        val addButton = Button(this).apply {
            text = "Add sound"
            setTextColor(Color.BLACK)
            setOnClickListener { pickFile.launch(arrayOf("audio/*")) }
        }
        val stopButton = Button(this).apply {
            text = "Stop all"
            setTextColor(Color.BLACK)
            setOnClickListener { service?.stopAll() }
        }

        root.addView(header)
        root.addView(addButton)
        root.addView(stopButton)
        root.addView(soundList)
        setContentView(root)

        soundsDir().listFiles()?.forEach { addSoundButton(it) }
    }

    private fun soundsDir(): File = File(filesDir, "sounds").apply { mkdirs() }

    private fun addSoundButton(file: File) {
        soundList.addView(Button(this).apply {
            text = file.name
            setTextColor(Color.BLACK)
            setOnClickListener { service?.play(file.absolutePath) }
        })
    }
}
