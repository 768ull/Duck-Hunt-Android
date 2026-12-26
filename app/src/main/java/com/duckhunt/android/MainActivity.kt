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
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * Runs the original Duck Hunt NES ROM inside the native LibretroDroid/FCEUmm
 * emulator. All gameplay input is touchscreen-only; no virtual gamepad is drawn.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var retroView: TouchOnlyRetroView
    private lateinit var statusText: TextView
    private var controllersConfigured = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()

        val saveDirectory = File(filesDir, "saves").apply { mkdirs() }
        val romFile = installRomToInternalStorage()

        // FCEUmm declares need_fullpath=true, so pass a real readable ROM path.
        val nativeCore = File(applicationInfo.nativeLibraryDir, "libfceumm_libretro_android.so")
        val corePath = if (nativeCore.isFile) nativeCore.absolutePath
            else "libfceumm_libretro_android.so"

        Log.i(
            TAG,
            "Native core: $corePath (exists=${nativeCore.isFile}), " +
                "ROM path=${romFile.absolutePath}, exists=${romFile.isFile}, " +
                "readable=${romFile.canRead()}, bytes=${romFile.length()}"
        )

        val emulatorData = GLRetroViewData(this).apply {
            coreFilePath = corePath
            gameFilePath = romFile.absolutePath
            gameFileBytes = null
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
                ),
                Variable(
                    key = "fceumm_aspect",
                    value = "4:3",
                    description = "Use the original television display ratio"
                )
            )
            viewportAlignment = com.swordfish.libretrodroid.ViewportAlignment.CENTER
            preferLowLatencyAudio = true
        }

        retroView = TouchOnlyRetroView(this, emulatorData).apply {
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

        // This is only an error/status message. No virtual controls are displayed.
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
    }

    /**
     * Copies the bundled ROM to an ordinary readable file. FCEUmm requests
     * need_fullpath=true, so loading the bundled bytes directly is not valid.
     */
    private fun installRomToInternalStorage(): File {
        val romDirectory = File(filesDir, "roms")
        if (!romDirectory.exists() && !romDirectory.mkdirs()) {
            throw IOException("Não foi possível criar a pasta interna da ROM.")
        }

        val romFile = File(romDirectory, ROM_FILE_NAME)
        assets.open(ROM_ASSET_NAME).use { input ->
            romFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        if (!romFile.isFile || !romFile.canRead() || romFile.length() < 16L) {
            throw IOException("O arquivo interno do Duck Hunt está incompleto ou ilegível.")
        }

        val header = romFile.inputStream().use { input ->
            ByteArray(4).also { bytes ->
                if (input.read(bytes) != bytes.size) {
                    throw IOException("Não foi possível validar o cabeçalho da ROM.")
                }
            }
        }
        val validINesHeader = byteArrayOf(
            'N'.code.toByte(),
            'E'.code.toByte(),
            'S'.code.toByte(),
            0x1A
        )
        if (!header.contentEquals(validINesHeader)) {
            throw IOException("O arquivo do Duck Hunt não possui um cabeçalho NES válido.")
        }

        return romFile
    }

    private fun observeEmulator() {
        lifecycleScope.launch {
            retroView.getGLRetroErrors().collect { errorCode ->
                Log.e(TAG, "LibretroDroid initialization/render error: $errorCode")
                statusText.text = when (errorCode) {
                    GLRetroView.ERROR_LOAD_LIBRARY ->
                        "NÃO FOI POSSÍVEL INICIAR O NÚCLEO DO EMULADOR."
                    GLRetroView.ERROR_LOAD_GAME ->
                        "O EMULADOR NÃO CONSEGUIU INICIAR O JOGO. (código $errorCode)"
                    GLRetroView.ERROR_GL_NOT_COMPATIBLE ->
                        "O APARELHO NÃO DISPONIBILIZA O OPENGL NECESSÁRIO."
                    GLRetroView.ERROR_SERIALIZATION ->
                        "FALHA AO RESTAURAR O ESTADO DO EMULADOR."
                    GLRetroView.ERROR_CHEAT ->
                        "FALHA NO SISTEMA DE CÓDIGOS."
                    else ->
                        "NÃO FOI POSSÍVEL INICIAR O EMULADOR. (código $errorCode)"
                }
                statusText.visibility = View.VISIBLE
            }
        }

        lifecycleScope.launch {
            retroView.getGLRetroEvents().collect { event ->
                if (event == GLRetroView.GLRetroEvents.FrameRendered) {
                    statusText.visibility = View.GONE
                    configureDuckHuntInputsOnce()
                }
            }
        }
    }

    /**
     * Duck Hunt's NES Zapper is connected to controller port 2 (port index 1).
     * LibretroDroid's built-in touch handler sends pointer data to port 1
     * (index 0), which is the wrong port for this game. Configure the standard
     * controller on port 1 and the Zapper on port 2 explicitly.
     */
    private fun configureDuckHuntInputsOnce() {
        if (controllersConfigured) return
        controllersConfigured = true
        retroView.queueEvent {
            retroView.setControllerType(0, RETRO_DEVICE_GAMEPAD)
            retroView.setControllerType(1, RETRO_DEVICE_ZAPPER)
            Log.i(TAG, "Duck Hunt input configured: gamepad on port 1, Zapper on port 2")
        }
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
        private const val ROM_ASSET_NAME = "Duck Hunt (World).nes"
        private const val ROM_FILE_NAME = "Duck Hunt (World).nes"

        // libretro.h: RETRO_DEVICE_SUBCLASS(JOYPAD, 1) and
        // RETRO_DEVICE_SUBCLASS(MOUSE, 0), respectively.
        private const val RETRO_DEVICE_GAMEPAD = 0x101
        private const val RETRO_DEVICE_ZAPPER = 0x102
    }
}

/**
 * Routes a finger directly to the Zapper on NES port 2.
 * Any tap also presses START, so the title/menu can be entered without
 * showing an on-screen controller. During gameplay START is ignored by Duck Hunt;
 * the same tap remains the Zapper shot at the finger's location.
 */
private class TouchOnlyRetroView(
    context: android.content.Context,
    data: GLRetroViewData
) : GLRetroView(context, data) {

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event == null) return true

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sendStartKey(KeyEvent.ACTION_DOWN)
                sendZapperPointer(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                sendZapperPointer(event.x, event.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                releaseZapperPointer()
                sendStartKey(KeyEvent.ACTION_UP)
            }
        }
        return true
    }

    private fun sendStartKey(action: Int) {
        sendKeyEvent(action, KeyEvent.KEYCODE_BUTTON_START, 0)
    }

    private fun sendZapperPointer(x: Float, y: Float) {
        if (width <= 0 || height <= 0) return
        val position = mapToGameViewport(x, y)
        sendMotionEvent(
            GLRetroView.MOTION_SOURCE_POINTER,
            position.first,
            position.second,
            ZAPPER_PORT
        )
    }

    private fun releaseZapperPointer() {
        // A negative coordinate releases RETRO_DEVICE_ID_POINTER_PRESSED.
        sendMotionEvent(
            GLRetroView.MOTION_SOURCE_POINTER,
            -1f,
            -1f,
            ZAPPER_PORT
        )
    }

    /**
     * FCEUmm aspect is explicitly set to 4:3 above. Map the finger to that
     * centered viewport and clamp letterbox taps to the nearest screen edge.
     */
    private fun mapToGameViewport(x: Float, y: Float): Pair<Float, Float> {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        val gameAspect = GAME_ASPECT_RATIO
        val viewAspect = viewWidth / viewHeight

        return if (viewAspect > gameAspect) {
            val gameWidth = viewHeight * gameAspect
            val left = (viewWidth - gameWidth) / 2f
            val normalizedX = ((x - left) / gameWidth).coerceIn(0f, 1f)
            val normalizedY = (y / viewHeight).coerceIn(0f, 1f)
            normalizedX to normalizedY
        } else {
            val gameHeight = viewWidth / gameAspect
            val top = (viewHeight - gameHeight) / 2f
            val normalizedX = (x / viewWidth).coerceIn(0f, 1f)
            val normalizedY = ((y - top) / gameHeight).coerceIn(0f, 1f)
            normalizedX to normalizedY
        }
    }

    companion object {
        private const val ZAPPER_PORT = 1
        private const val GAME_ASPECT_RATIO = 4f / 3f
    }
}
