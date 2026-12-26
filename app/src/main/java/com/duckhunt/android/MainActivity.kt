package com.duckhunt.android

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import java.io.File

/**
 * Runs the original Duck Hunt NES ROM inside the native LibretroDroid/FCEUmm
 * emulator. The game itself is never redrawn or reimplemented by this app.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var retroView: GLRetroView
    private var pointerActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()

        val saveDirectory = File(filesDir, "saves").apply { mkdirs() }
        val romBytes = assets.open("Duck Hunt (World).nes").use { it.readBytes() }

        val emulatorData = GLRetroViewData(this).apply {
            // The native FCEUmm core is compiled by GitHub Actions into jniLibs.
            coreFilePath = "libfceumm_libretro_android.so"
            gameFileBytes = romBytes
            systemDirectory = filesDir.absolutePath
            savesDirectory = saveDirectory.absolutePath
            variables = arrayOf(
                Variable(
                    key = "fceumm_zapper_mode",
                    value = "touchscreen",
                    description = "Use the screen as the original NES Zapper"
                ),
                Variable(
                    key = "fceumm_show_crosshair",
                    value = "enabled",
                    description = "Show the Zapper aiming reticle"
                )
            )
            viewportAlignment = com.swordfish.libretrodroid.ViewportAlignment.CENTER
            preferLowLatencyAudio = true
        }

        retroView = GLRetroView(this, emulatorData).apply {
            keepScreenOn = true
            isFocusable = true
            isFocusableInTouchMode = true
        }
        lifecycle.addObserver(retroView)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        root.addView(
            retroView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            buildControllerBar(),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(22)
            }
        )
        setContentView(root)

        // Intercept only touches on the game image. Finger position becomes
        // the Zapper pointer; lifting the finger releases the trigger.
        retroView.setOnTouchListener { _, event ->
            handleZapperTouch(event)
            true
        }
    }

    private fun handleZapperTouch(event: MotionEvent) {
        val isPressed = event.actionMasked == MotionEvent.ACTION_DOWN ||
            event.actionMasked == MotionEvent.ACTION_MOVE ||
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN

        val width = retroView.width.toFloat()
        val height = retroView.height.toFloat()
        if (width <= 0f || height <= 0f) return

        // Duck Hunt is a 4:3 NES picture. The portrait screen keeps that
        // original aspect ratio and letterboxes the picture vertically.
        val gameWidth = minOf(width, height * (4f / 3f))
        val gameHeight = gameWidth * (3f / 4f)
        val gameLeft = (width - gameWidth) / 2f
        val gameTop = (height - gameHeight) / 2f
        val insidePicture = event.x >= gameLeft &&
            event.x <= gameLeft + gameWidth &&
            event.y >= gameTop &&
            event.y <= gameTop + gameHeight

        val active = isPressed && insidePicture
        val pointerX = if (active) ((event.x - gameLeft) / gameWidth).coerceIn(0f, 1f) else -1f
        val pointerY = if (active) ((event.y - gameTop) / gameHeight).coerceIn(0f, 1f) else -1f

        // Duck Hunt can expose the Zapper on either libretro controller port,
        // depending on the core's automatic port detection. Mirroring the same
        // pointer to both ports keeps the original ROM's light-gun behavior.
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_POINTER, pointerX, pointerY, 0)
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_POINTER, pointerX, pointerY, 1)
        pointerActive = active

        if (event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseZapper()
        }
    }

    private fun releaseZapper() {
        if (!::retroView.isInitialized) return
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_POINTER, -1f, -1f, 0)
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_POINTER, -1f, -1f, 1)
        pointerActive = false
    }

    private fun buildControllerBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = GradientDrawable().apply {
                setColor(0xD91A1A1A.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0x66FFFFFF)
            }
        }

        addControllerButton(bar, "SELECT", KeyEvent.KEYCODE_BUTTON_SELECT)
        addControllerButton(bar, "B", KeyEvent.KEYCODE_BUTTON_B)
        addControllerButton(bar, "A", KeyEvent.KEYCODE_BUTTON_A)
        addControllerButton(bar, "START", KeyEvent.KEYCODE_BUTTON_START)
        return bar
    }

    private fun addControllerButton(parent: LinearLayout, label: String, keyCode: Int) {
        val button = TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(11), dp(12), dp(11))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(0xFF353535.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xFF777777.toInt())
            }
            contentDescription = label
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        retroView.sendKeyEvent(KeyEvent.ACTION_DOWN, keyCode)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        retroView.sendKeyEvent(KeyEvent.ACTION_UP, keyCode)
                        true
                    }
                    else -> true
                }
            }
        }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        if (parent.childCount > 0) params.marginStart = dp(6)
        parent.addView(button, params)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun applyImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    override fun onPause() {
        if (::retroView.isInitialized && pointerActive) releaseZapper()
        super.onPause()
    }
}
