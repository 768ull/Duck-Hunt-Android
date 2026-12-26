package com.duckhunt.android

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.launch
import java.io.File

/**
 * Runs the original Duck Hunt NES ROM inside the native LibretroDroid/FCEUmm
 * emulator. The game itself is never redrawn or reimplemented by this app.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var retroView: GLRetroView
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()

        val saveDirectory = File(filesDir, "saves").apply { mkdirs() }
        val romBytes = assets.open("Duck Hunt (World).nes").use { it.readBytes() }

        // Force the core to load from the installed native-library directory.
        // extractNativeLibs=true in the manifest guarantees this file is present.
        val nativeCore = File(applicationInfo.nativeLibraryDir, "libfceumm_libretro_android.so")
        val corePath = if (nativeCore.isFile) nativeCore.absolutePath
            else "libfceumm_libretro_android.so"

        Log.i(TAG, "Native core: $corePath (exists=${nativeCore.isFile}), ROM bytes=${romBytes.size}")

        val emulatorData = GLRetroViewData(this).apply {
            coreFilePath = corePath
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
                bottomMargin = dp(10)
            }
        )

        statusText = TextView(this).apply {
            text = "CARREGANDO DUCK HUNT ORIGINAL..."
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(0xE6202020.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), 0x66FFFFFF)
            }
        }
        root.addView(
            statusText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(12)
            }
        )

        setContentView(root)
        observeEmulator()

        // Do not intercept the game SurfaceView's touch handler.
        // GLRetroView already maps touchscreen coordinates to the NES Zapper,
        // taking the emulator's actual 4:3 viewport and letterboxing into account.
    }

    private fun observeEmulator() {
        lifecycleScope.launch {
            retroView.getGLRetroErrors().collect { errorCode ->
                Log.e(TAG, "LibretroDroid initialization/render error: $errorCode")
                statusText.text = when (errorCode) {
                    GLRetroView.ERROR_LOAD_LIBRARY ->
                        "ERRO: não foi possível carregar o núcleo FCEUmm."
                    GLRetroView.ERROR_LOAD_GAME ->
                        "ERRO: não foi possível carregar a ROM Duck Hunt."
                    GLRetroView.ERROR_GL_NOT_COMPATIBLE ->
                        "ERRO: OpenGL ES 3 não está disponível neste aparelho."
                    GLRetroView.ERROR_SERIALIZATION ->
                        "ERRO: falha de estado do emulador."
                    GLRetroView.ERROR_CHEAT ->
                        "ERRO: falha no sistema de códigos."
                    else ->
                        "ERRO AO INICIAR O EMULADOR (código $errorCode)."
                }
                statusText.visibility = View.VISIBLE
            }
        }

        lifecycleScope.launch {
            retroView.getGLRetroEvents().collect { event ->
                if (event == GLRetroView.GLRetroEvents.FrameRendered) {
                    statusText.visibility = View.GONE
                }
            }
        }
    }

    private fun buildControllerBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            alpha = 0.86f
            background = GradientDrawable().apply {
                setColor(0xD91A1A1A.toInt())
                cornerRadius = dp(16).toFloat()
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
            textSize = 10f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(0xFF353535.toInt())
                cornerRadius = dp(10).toFloat()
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
        if (parent.childCount > 0) params.marginStart = dp(5)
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

    companion object {
        private const val TAG = "DuckHuntAndroid"
    }
}
