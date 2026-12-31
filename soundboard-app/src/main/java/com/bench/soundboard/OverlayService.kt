package com.bench.soundboard

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var bubbleView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

    private fun showBubble() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(230, 255, 255, 255))
            setPadding(24, 24, 24, 24)
        }
        File(filesDir, "sounds").listFiles()?.forEach { file ->
            container.addView(Button(this).apply {
                text = file.name
                setTextColor(Color.BLACK)
                setOnClickListener { SoundboardServiceHolder.instance?.play(file.absolutePath) }
            })
        }
        if (container.childCount == 0) {
            container.addView(Button(this).apply {
                text = "☰"
                setTextColor(Color.BLACK)
                setOnClickListener { /* drag handle only, no sounds added yet */ }
            })
        }
        val scroll = ScrollView(this).apply { addView(container) }
        bubbleView = scroll

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 200
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        scroll.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x; initialY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(scroll, params)
                    true
                }
                else -> false
            }
        }

        windowManager.addView(scroll, params)
    }

    override fun onDestroy() {
        bubbleView?.let { windowManager.removeView(it) }
        super.onDestroy()
    }
}
