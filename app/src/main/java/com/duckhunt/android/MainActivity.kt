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
import android.widget.LinearLayout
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
    private lateinit var inputRouter: TouchOnlyInputRouter
    private lateinit var menuControls: LinearLayout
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
                    value = "disabled",
                    description = "Hide the Zapper aiming reticle until gameplay starts"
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


        // Compact NES-style menu controls in the left black pillarbox.
        // The D-pad only changes the arrow; START is a separate confirmation.
        menuControls = LinearLayout(this).apply {
            visibility = View.GONE
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = GradientDrawable().apply {
                setColor(0xD9000000.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xAA8C541F.toInt())
            }
            elevation = dp(10).toFloat()
        }

        fun makeMenuControl(
            label: String,
            description: String,
            accentColor: Int,
            fontSizeSp: Float
        ): TextView = TextView(this).apply {
            text = label
            this.textSize = fontSizeSp
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(accentColor)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = description
            background = GradientDrawable().apply {
                setColor(0xE61A120B.toInt())
                cornerRadius = dp(9).toFloat()
                setStroke(dp(2), accentColor)
            }
            setOnTouchListener { view, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    view.alpha = 0.62f
                } else if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    view.alpha = 1f
                }
                false
            }
        }

        val moveUpButton = makeMenuControl(
            "▲",
            "Mover seleção para cima",
            0xFFFFB347.toInt(),
            23f
        )
        val confirmButton = makeMenuControl(
            "START",
            "Iniciar opção selecionada",
            0xFF00D8CB.toInt(),
            12f
        )
        val moveDownButton = makeMenuControl(
            "▼",
            "Mover seleção para baixo",
            0xFFFFB347.toInt(),
            23f
        )

        menuControls.addView(
            moveUpButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42)
            ).apply { bottomMargin = dp(6) }
        )
        menuControls.addView(
            confirmButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(36)
            ).apply { bottomMargin = dp(6) }
        )
        menuControls.addView(
            moveDownButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(42)
            )
        )

        root.addView(
            menuControls,
            FrameLayout.LayoutParams(
                dp(60),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL
            ).apply {
                marginStart = dp(30)
            }
        )

        // Fit the controls into the real left pillarbox on different screens.
        menuControls.post {
            val sideSpace = ((root.width - root.height * (4f / 3f)) / 2f)
                .toInt()
                .coerceAtLeast(dp(52))
            val panelWidth = minOf(dp(60), sideSpace - dp(16))
                .coerceAtLeast(dp(42))
            val params = menuControls.layoutParams as FrameLayout.LayoutParams
            params.width = panelWidth
            params.marginStart = (sideSpace - panelWidth - dp(8)).coerceAtLeast(dp(8))
            menuControls.layoutParams = params
        }

        inputRouter = TouchOnlyInputRouter(
            retroView = retroView,
            isGamePaused = { gamePaused },
            onGameStarted = {
                menuControls.visibility = View.GONE
                // Reveal the FCEUmm crosshair only after entering gameplay.
                retroView.queueEvent {
                    retroView.updateVariables(
                        Variable(
                            key = "fceumm_show_crosshair",
                            value = "enabled",
                            description = "Show the Zapper aiming reticle during gameplay"
                        )
                    )
                }
                pauseButton.visibility = View.VISIBLE
            }
        )

        moveUpButton.setOnClickListener { inputRouter.moveSelection(-1) }
        moveDownButton.setOnClickListener { inputRouter.moveSelection(+1) }
        confirmButton.setOnClickListener { inputRouter.confirmSelection() }

        setContentView(root)
        inputRouter.attach()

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
                    if (::inputRouter.isInitialized) {
                        inputRouter.onFrameRendered()
                    }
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

        // Keep the menu arrows hidden until the gamepad port is configured
        // on the emulator thread. This prevents the first tap from being lost
        // while the first rendered frame is still initializing input devices.
        retroView.queueEvent {
            retroView.setControllerType(0, RETRO_DEVICE_GAMEPAD)
            retroView.setControllerType(1, RETRO_DEVICE_ZAPPER)
            Log.i(TAG, "Duck Hunt input configured: gamepad on port 1, Zapper on port 2")

            runOnUiThread {
                if (::menuControls.isInitialized && !gamePaused) {
                    menuControls.visibility = View.VISIBLE
                }
            }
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
    private enum class InputMode {
        TITLE_MENU,
        GAMEPLAY
    }

    private var inputMode = InputMode.TITLE_MENU
    private var selectedMenuOption = 0
    private var pendingSelectPulses = 0
    private var selectPulseRunning = false
    private enum class StartPulseState {
        IDLE,
        WAITING_FOR_PRESS_FRAMES,
        WAITING_FOR_RELEASE_FRAME
    }

    private var startRequested = false
    private var gameStartRequested = false
    private var fingerDown = false
    private var startPulseState = StartPulseState.IDLE
    private var renderedFramesForStart = 0

    private val mainHandler = Handler(Looper.getMainLooper())
    private val startTimeoutRunnable = Runnable {
        if (startPulseState != StartPulseState.IDLE) {
            // Release START and leave the menu available for another attempt.
            retroView.sendKeyEvent(
                KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_BUTTON_START,
                GAMEPAD_PORT
            )
            startPulseState = StartPulseState.IDLE
            renderedFramesForStart = 0
            gameStartRequested = false
            startRequested = false
        }
    }

    fun attach() {
        retroView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fingerDown = true
                    if (inputMode == InputMode.TITLE_MENU) {
                        // Menu selection is controlled only by the visible
                        // ▲ / ▼ / START buttons, never by touching the game.
                        releaseZapperPointer()
                    } else {
                        val position = mapToGameViewport(
                            view.width,
                            view.height,
                            event.x,
                            event.y
                        )
                        if (!isGamePaused() && position != null) {
                            sendZapperPosition(position)
                        } else {
                            releaseZapperPointer()
                        }
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    if (fingerDown && inputMode == InputMode.GAMEPLAY) {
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
                                // Leaving the 4:3 image releases the trigger.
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
     * The on-screen arrows move the original menu cursor one item at a time.
     * FCEUmm's NES menu exposes SELECT as a forward cycle: down needs one
     * SELECT pulse; up wraps through the remaining two choices (two pulses).
     */
    fun moveSelection(direction: Int) {
        if (inputMode != InputMode.TITLE_MENU ||
            gameStartRequested || startRequested || direction == 0
        ) {
            return
        }

        val step = if (direction > 0) 1 else -1
        selectedMenuOption =
            (selectedMenuOption + step + MENU_OPTION_COUNT) % MENU_OPTION_COUNT

        pendingSelectPulses += if (step > 0) 1 else MENU_OPTION_COUNT - 1
        processNextSelectPulse()
    }

    /**
     * START is deliberately a separate button so changing the arrow never
     * launches a stage by accident.
     */
    fun confirmSelection() {
        if (inputMode != InputMode.TITLE_MENU || gameStartRequested || startRequested) {
            return
        }

        startRequested = true
        maybeStartSelectedGame()
    }

    private fun processNextSelectPulse() {
        if (selectPulseRunning ||
            inputMode != InputMode.TITLE_MENU ||
            gameStartRequested
        ) {
            return
        }

        if (pendingSelectPulses <= 0) {
            maybeStartSelectedGame()
            return
        }

        selectPulseRunning = true
        retroView.sendKeyEvent(
            KeyEvent.ACTION_DOWN,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            GAMEPAD_PORT
        )

        // Keep SELECT active for several frames so one tap reliably registers once.
        mainHandler.postDelayed({
            retroView.sendKeyEvent(
                KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_BUTTON_SELECT,
                GAMEPAD_PORT
            )
            pendingSelectPulses -= 1
            selectPulseRunning = false

            if (pendingSelectPulses > 0) {
                mainHandler.postDelayed(
                    { processNextSelectPulse() },
                    SELECT_REPEAT_GAP_MS
                )
            } else {
                maybeStartSelectedGame()
            }
        }, SELECT_HOLD_MS)
    }

    private fun maybeStartSelectedGame() {
        if (!startRequested || selectPulseRunning || pendingSelectPulses > 0 ||
            gameStartRequested || inputMode != InputMode.TITLE_MENU
        ) {
            return
        }

        beginSelectedGame()
    }

    private fun beginSelectedGame() {
        if (gameStartRequested || inputMode != InputMode.TITLE_MENU) return

        gameStartRequested = true
        startRequested = false
        startPulseState = StartPulseState.WAITING_FOR_PRESS_FRAMES
        renderedFramesForStart = 0
        releaseZapperPointer()

        // Send START once, then keep it held until the NES core has actually
        // completed two emulation frames with the button down.
        retroView.sendKeyEvent(
            KeyEvent.ACTION_DOWN,
            KeyEvent.KEYCODE_BUTTON_START,
            GAMEPAD_PORT
        )

        // If rendering stalls, release the key and leave the menu operable.
        mainHandler.removeCallbacks(startTimeoutRunnable)
        mainHandler.postDelayed(startTimeoutRunnable, START_CONFIRM_TIMEOUT_MS)
    }

    /**
     * Called for every completed Libretro frame. START is not considered
     * successful until the core has run with it held, then run one frame
     * after release. This prevents the first-launch input race.
     */
    fun onFrameRendered() {
        when (startPulseState) {
            StartPulseState.IDLE -> Unit

            StartPulseState.WAITING_FOR_PRESS_FRAMES -> {
                renderedFramesForStart += 1
                if (renderedFramesForStart >= REQUIRED_START_PRESS_FRAMES) {
                    startPulseState = StartPulseState.WAITING_FOR_RELEASE_FRAME
                    renderedFramesForStart = 0
                    retroView.sendKeyEvent(
                        KeyEvent.ACTION_UP,
                        KeyEvent.KEYCODE_BUTTON_START,
                        GAMEPAD_PORT
                    )
                }
            }

            StartPulseState.WAITING_FOR_RELEASE_FRAME -> {
                renderedFramesForStart += 1
                if (renderedFramesForStart >= REQUIRED_START_RELEASE_FRAMES) {
                    mainHandler.removeCallbacks(startTimeoutRunnable)
                    startPulseState = StartPulseState.IDLE
                    renderedFramesForStart = 0
                    inputMode = InputMode.GAMEPLAY
                    fingerDown = false
                    onGameStarted()
                }
            }
        }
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
     * FCEUmm aspect is 4:3. Return null for all black side/top bars instead
     * of clamping a touch to the edge of the game.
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
        private const val MENU_OPTION_COUNT = 3
        private const val SELECT_HOLD_MS = 160L
        private const val SELECT_REPEAT_GAP_MS = 100L
        private const val REQUIRED_START_PRESS_FRAMES = 2
        private const val REQUIRED_START_RELEASE_FRAMES = 1
        private const val START_CONFIRM_TIMEOUT_MS = 2_500L
    }
}
