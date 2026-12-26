package com.duckhunt.android

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private lateinit var retroView: GLRetroView
    private lateinit var statusText: TextView
    private lateinit var pauseButton: TextView
    private lateinit var pauseOverlay: TextView
    private var gamePaused = false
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

        // Dedicated pause control; it is separate from the Zapper touch area.
        pauseButton = TextView(this).apply {
            visibility = View.GONE
            text = "Ⅱ"
            textSize = 21f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Pausar jogo"
            background = GradientDrawable().apply {
                setColor(0xD9202020.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), 0x99FFFFFF.toInt())
            }
            setOnClickListener { toggleGamePause() }
        }
        root.addView(
            pauseButton,
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(12)
                marginEnd = dp(12)
            }
        )

        // Independent app-owned PAUSE layer. It stays above the frozen game frame.
        pauseOverlay = TextView(this).apply {
            text = "PAUSE"
            textSize = 30f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(30), dp(14), dp(30), dp(14))
            visibility = View.GONE
            isClickable = true
            isFocusable = false
            elevation = dp(12).toFloat()
            background = GradientDrawable().apply {
                setColor(0xE6000000.toInt())
                cornerRadius = dp(8).toFloat()
                setStroke(dp(2), 0xFFFFD54F.toInt())
            }
        }
        root.addView(
            pauseOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        setContentView(root)
        TouchOnlyInputRouter(
            retroView = retroView,
            isGamePaused = { gamePaused },
            onGameStarted = {
                pauseButton.visibility = View.VISIBLE
            }
        ).attach()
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

    /**
     * Pause is owned by the Android app, not by Duck Hunt's START button.
     * frameSpeed=0 prevents retro_run() from advancing while the core keeps
     * rendering its last completed frame. The app draws PAUSE above that frame.
     */
    private fun toggleGamePause() {
        setGamePaused(!gamePaused)
    }

    private fun setGamePaused(paused: Boolean) {
        if (gamePaused == paused) return
        gamePaused = paused

        // Apply native emulator settings on the GL thread, in the same queue
        // used for rendering and controller input.
        retroView.queueEvent {
            retroView.frameSpeed = if (paused) 0 else 1
            retroView.audioEnabled = !paused
        }

        pauseButton.text = if (paused) "▶" else "Ⅱ"
        pauseButton.contentDescription =
            if (paused) "Continuar jogo" else "Pausar jogo"
        pauseOverlay.visibility = if (paused) View.VISIBLE else View.GONE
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
        private const val RETRO_DEVICE_GAMEPAD = 0x201
        private const val RETRO_DEVICE_ZAPPER = 0x102
        private const val GAMEPAD_PORT = 0
    }
}

/**
 * Routes a finger directly to the Zapper on NES port 2.
 *
 * This listener deliberately consumes touches instead of using GLRetroView's
 * default handler, because that handler sends pointer input to port 1 (index 0).
 */
private class TouchOnlyInputRouter(
    private val retroView: GLRetroView,
    private val isGamePaused: () -> Boolean,
    private val onGameStarted: () -> Unit
) {
    private var initialStartSent = false
    private var fingerDown = false
    private var validMenuSelections = 0
    private var pauseButtonShown = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val revealPauseButton = Runnable {
        if (!pauseButtonShown && !isGamePaused() &&
            validMenuSelections >= MIN_MENU_SELECTIONS
        ) {
            pauseButtonShown = true
            onGameStarted()
        }
    }

    fun attach() {
        retroView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!initialStartSent) {
                        // Ignore taps in the black side/top bars. The opening
                        // START action is accepted only inside the actual 4:3 image.
                        if (mapToGameViewport(
                                view.width,
                                view.height,
                                event.x,
                                event.y
                            ) != null
                        ) {
                            initialStartSent = true
                            retroView.sendKeyEvent(
                                KeyEvent.ACTION_DOWN,
                                KeyEvent.KEYCODE_BUTTON_START,
                                GAMEPAD_PORT
                            )
                            retroView.sendKeyEvent(
                                KeyEvent.ACTION_UP,
                                KeyEvent.KEYCODE_BUTTON_START,
                                GAMEPAD_PORT
                            )
                        }
                    } else {
                        fingerDown = true
                        if (!isGamePaused()) {
                            val position = mapToGameViewport(
                                view.width,
                                view.height,
                                event.x,
                                event.y
                            )
                            if (position != null) {
                                sendZapperPosition(position)
                                registerMenuSelection()
                            } else {
                                releaseZapperPointer()
                            }
                        } else {
                            releaseZapperPointer()
                        }
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    if (fingerDown && initialStartSent) {
                        if (!isGamePaused()) {
                            val position = mapToGameViewport(
                                view.width,
                                view.height,
                                event.x,
                                event.y
                            )
                            if (position != null) {
                                sendZapperPosition(position)
                            } else {
                                // Crossing into a black bar releases the
                                // trigger immediately; it never clamps to an edge.
                                releaseZapperPointer()
                            }
                        } else {
                            releaseZapperPointer()
                        }
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    fingerDown = false
                    releaseZapperPointer()
                }
            }
            true
        }
    }

    /**
     * Duck Hunt has a mode-selection screen followed by a game/duck selection
     * screen. The first title-screen touch only advances the title. Keep the
     * pause control hidden while those selections are being made, then reveal
     * it after the game transition has had time to finish. A longer fallback
     * also supports modes that use only one selection.
     */
    private fun registerMenuSelection() {
        if (pauseButtonShown) return

        validMenuSelections += 1
        mainHandler.removeCallbacks(revealPauseButton)

        val delay = when {
            validMenuSelections >= MIN_MENU_SELECTIONS -> GAME_START_DELAY_MS
            else -> SINGLE_SELECTION_FALLBACK_MS
        }
        mainHandler.postDelayed(revealPauseButton, delay)
    }

    private fun sendZapperPosition(position: Pair<Float, Float>) {
        retroView.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_POINTER,
            position.first,
            position.second,
            ZAPPER_PORT
        )
    }

    private fun releaseZapperPointer() {
        // Negative coordinates release RETRO_DEVICE_ID_POINTER_PRESSED.
        retroView.sendMotionEvent(
            GLRetroView.MOTION_SOURCE_POINTER,
            -1f,
            -1f,
            ZAPPER_PORT
        )
    }

    /**
     * FCEUmm aspect is explicitly set to 4:3. Return null for any touch in
     * the black letterbox/pillarbox bars instead of clamping it to the game.
     */
    private fun mapToGameViewport(
        viewWidthPx: Int,
        viewHeightPx: Int,
        x: Float,
        y: Float
    ): Pair<Float, Float>? {
        if (viewWidthPx <= 0 || viewHeightPx <= 0) return null
        if (x < 0f || x > viewWidthPx.toFloat() ||
            y < 0f || y > viewHeightPx.toFloat()
        ) return null

        val viewWidth = viewWidthPx.toFloat()
        val viewHeight = viewHeightPx.toFloat()
        val viewAspect = viewWidth / viewHeight

        return if (viewAspect > GAME_ASPECT_RATIO) {
            val gameWidth = viewHeight * GAME_ASPECT_RATIO
            val left = (viewWidth - gameWidth) / 2f
            val right = left + gameWidth

            if (x < left || x > right) {
                null
            } else {
                val normalizedX = (x - left) / gameWidth
                val normalizedY = y / viewHeight
                normalizedX.coerceIn(0f, 1f) to normalizedY.coerceIn(0f, 1f)
            }
        } else {
            val gameHeight = viewWidth / GAME_ASPECT_RATIO
            val top = (viewHeight - gameHeight) / 2f
            val bottom = top + gameHeight

            if (y < top || y > bottom) {
                null
            } else {
                val normalizedX = x / viewWidth
                val normalizedY = (y - top) / gameHeight
                normalizedX.coerceIn(0f, 1f) to normalizedY.coerceIn(0f, 1f)
            }
        }
    }

    companion object {
        private const val GAMEPAD_PORT = 0
        private const val ZAPPER_PORT = 1
        private const val GAME_ASPECT_RATIO = 4f / 3f
        private const val MIN_MENU_SELECTIONS = 2
        private const val GAME_START_DELAY_MS = 2_800L
        private const val SINGLE_SELECTION_FALLBACK_MS = 8_000L
    }
}
