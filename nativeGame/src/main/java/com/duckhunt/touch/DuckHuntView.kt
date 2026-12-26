package com.duckhunt.touch

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import java.util.Random
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Clean-room native implementation. Game drawing, movement, collision,
 * rounds, touch aiming and one-tap shooting run directly in Android.
 * No ROM, emulator, JNI or Libretro component is loaded.
 */
class DuckHuntView(context: Context) : View(context) {
    private enum class Screen { TITLE, PLAYING, ROUND_RESULT, GAME_OVER }
    private enum class Mode(val label: String, val targetCount: Int, val clay: Boolean) {
        A("GAME A   1 DUCK", 1, false),
        B("GAME B   2 DUCKS", 2, false),
        C("GAME C   CLAY SHOOTING", 2, true)
    }
    private data class Target(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var alive: Boolean = true, val clay: Boolean = false, var phase: Float = 0f
    )

    private val random = Random()
    private val targets = mutableListOf<Target>()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val panel = RectF()

    private var screen = Screen.TITLE
    private var selectedMode = Mode.A
    private var mode = Mode.A
    private var paused = false
    private var score = 0
    private var highScore = 0
    private var roundNumber = 1
    private var waveNumber = 0
    private var hitCount = 0
    private var requiredHits = 6
    private var shotsLeft = 3
    private var aimX = W / 2f
    private var aimY = H / 2f
    private var aimVisible = false
    private var shotFlashUntil = 0L
    private var nextShotAt = 0L
    private var nextWaveAt = 0L
    private var lastFrameAt = 0L
    private var message = ""
    private var messageUntil = 0L
    private var menuAxisDirection = 0
    private var triggerHeld = false
    private var viewScale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    private val frameLoop = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (lastFrameAt == 0L) lastFrameAt = now
            val dt = ((now - lastFrameAt) / 1000f).coerceIn(0f, 0.05f)
            lastFrameAt = now
            if (screen == Screen.PLAYING && !paused) updateGame(dt, now)
            invalidate()
            postOnAnimation(this)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrameAt = SystemClock.uptimeMillis()
        postOnAnimation(frameLoop)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameLoop)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        if (width <= 0 || height <= 0) return
        viewScale = min(width / W, height / H)
        offsetX = (width - W * viewScale) / 2f
        offsetY = (height - H * viewScale) / 2f
        val save = canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(viewScale, viewScale)
        drawLandscape(canvas)
        when (screen) {
            Screen.TITLE -> drawTitle(canvas)
            Screen.PLAYING -> drawGame(canvas)
            Screen.ROUND_RESULT -> drawRoundResult(canvas)
            Screen.GAME_OVER -> drawGameOver(canvas)
        }
        canvas.restoreToCount(save)
    }

    private fun drawLandscape(c: Canvas) {
        c.drawColor(Color.rgb(28, 162, 220))
        fill.color = Color.rgb(55, 187, 235)
        c.drawRect(0f, 0f, W, 148f, fill)
        fill.color = 0x22FFFFFF
        c.drawCircle(40f, 36f, 20f, fill)
        fill.color = Color.rgb(185, 237, 248)
        c.drawRect(25f, 33f, 55f, 39f, fill)
        c.drawRect(34f, 23f, 46f, 48f, fill)
        c.drawRect(183f, 39f, 216f, 45f, fill)
        c.drawRect(192f, 29f, 208f, 52f, fill)
        fill.color = Color.rgb(45, 145, 77)
        c.drawOval(-36f, 112f, 130f, 179f, fill)
        c.drawOval(86f, 112f, 210f, 180f, fill)
        c.drawOval(170f, 119f, 294f, 182f, fill)
        fill.color = Color.rgb(28, 110, 61)
        c.drawRect(0f, 151f, W, H, fill)
        fill.color = Color.rgb(59, 165, 72)
        c.drawRect(0f, 149f, W, 156f, fill)
        fill.color = Color.rgb(125, 195, 76)
        var x = 4f
        while (x < W) {
            c.drawRect(x, 147f - (x.toInt() % 4), x + 3f, 157f, fill)
            x += 13f
        }
    }

    private fun drawTitle(c: Canvas) {
        shadowText(c, "DUCK", 128f, 46f, 36f, Color.rgb(0, 239, 213))
        shadowText(c, "HUNT", 128f, 79f, 36f, Color.rgb(0, 239, 213))
        fill.color = Color.rgb(255, 157, 52)
        c.drawRect(36f, 54f, 220f, 56f, fill)
        val choices = Mode.values()
        for (i in choices.indices) {
            val y = 111f + i * 20f
            if (choices[i] == selectedMode) {
                fill.color = Color.WHITE
                c.drawRect(30f, y - 10f, 38f, y - 3f, fill)
            }
            text(c, choices[i].label, 133f, y, 9.5f, Color.rgb(255, 177, 65))
        }
        text(c, "TOQUE EM UMA OPCAO PARA JOGAR", 128f, 177f, 7f, Color.WHITE)
        text(c, "DUCK HUNT TOUCH", 128f, 189f, 6f, Color.rgb(185, 232, 242))
    }

    private fun drawGame(c: Canvas) {
        drawHud(c)
        targets.filter { it.alive }.forEach { if (it.clay) drawClay(c, it) else drawDuck(c, it) }
        drawAim(c)
        if (paused) {
            panel.set(44f, 66f, 212f, 129f)
            fill.color = 0xE6000000.toInt()
            c.drawRoundRect(panel, 5f, 5f, fill)
            text(c, "PAUSE", 128f, 93f, 23f, Color.WHITE)
            text(c, "TOQUE PARA CONTINUAR", 128f, 112f, 7f, Color.rgb(255, 185, 74))
        } else if (SystemClock.uptimeMillis() < messageUntil) {
            text(c, message, 128f, 39f, 8f, Color.WHITE)
        }
    }

    private fun drawHud(c: Canvas) {
        fill.color = 0xD9000000.toInt()
        c.drawRect(0f, 0f, W, 25f, fill)
        text(c, "SCORE", 27f, 9f, 6f, Color.rgb(255, 211, 78))
        text(c, score.toString().padStart(6, '0'), 32f, 20f, 9f, Color.WHITE)
        text(c, "ROUND " + roundNumber + "   WAVE " + waveNumber + "/10", 126f, 14f, 8f, Color.WHITE)
        text(c, "SHOTS " + shotsLeft, 194f, 15f, 8f, Color.rgb(255, 211, 78))
        panel.set(228f, 3f, 253f, 22f)
        fill.color = 0xD9000000.toInt()
        c.drawRoundRect(panel, 5f, 5f, fill)
        text(c, if (paused) "▶" else "Ⅱ", 240f, 17f, 12f, Color.WHITE)
    }

    private fun drawDuck(c: Canvas, t: Target) {
        c.save()
        c.translate(t.x, t.y)
        c.scale(if (t.vx >= 0f) 1f else -1f, 1f)
        val wing = sin(t.phase * 11f) * 3f
        fill.color = Color.rgb(25, 44, 34)
        c.drawRect(-10f, -4f, 7f, 7f, fill)
        c.drawRect(-6f, -9f, 6f, 2f, fill)
        c.drawRect(2f, -13f, 10f, -3f, fill)
        fill.color = Color.rgb(96, 64, 35)
        c.drawRect(-9f, -3f, 5f, 6f, fill)
        fill.color = Color.rgb(148, 101, 52)
        c.drawRect(-4f, -8f, 5f, 3f, fill)
        fill.color = Color.rgb(235, 224, 189)
        c.drawRect(-1f, -7f + wing, 4f, 1f + wing, fill)
        fill.color = Color.WHITE
        c.drawRect(5f, -10f, 8f, -6f, fill)
        fill.color = Color.BLACK
        c.drawRect(6f, -9f, 7f, -7f, fill)
        fill.color = Color.rgb(255, 164, 37)
        c.drawRect(9f, -5f, 14f, -2f, fill)
        c.restore()
    }

    private fun drawClay(c: Canvas, t: Target) {
        c.save()
        c.translate(t.x, t.y)
        c.rotate(t.phase * 90f)
        fill.color = Color.rgb(255, 107, 28)
        c.drawCircle(0f, 0f, 8f, fill)
        fill.color = Color.rgb(255, 207, 60)
        c.drawCircle(-2f, -2f, 3f, fill)
        stroke.color = Color.rgb(130, 47, 22)
        stroke.strokeWidth = 1.5f
        c.drawLine(-6f, 5f, 6f, -5f, stroke)
        c.restore()
    }

    private fun drawAim(c: Canvas) {
        if (!aimVisible) return
        stroke.color = Color.BLACK
        stroke.strokeWidth = 3f
        c.drawCircle(aimX, aimY, 10f, stroke)
        stroke.color = Color.WHITE
        stroke.strokeWidth = 1.5f
        c.drawCircle(aimX, aimY, 10f, stroke)
        c.drawLine(aimX - 16f, aimY, aimX - 5f, aimY, stroke)
        c.drawLine(aimX + 5f, aimY, aimX + 16f, aimY, stroke)
        c.drawLine(aimX, aimY - 16f, aimX, aimY - 5f, stroke)
        c.drawLine(aimX, aimY + 5f, aimX, aimY + 16f, stroke)
        if (SystemClock.uptimeMillis() < shotFlashUntil) {
            fill.color = 0x77FFF176
            c.drawCircle(aimX, aimY, 16f, fill)
        }
    }

    private fun drawDog(c: Canvas, happy: Boolean) {
        val x = 128f
        val y = 164f
        fill.color = Color.rgb(49, 38, 28)
        c.drawRect(x - 16f, y - 12f, x + 15f, y + 8f, fill)
        fill.color = Color.rgb(181, 120, 54)
        c.drawRect(x - 13f, y - 9f, x + 11f, y + 5f, fill)
        c.drawRect(x + 7f, y - 17f, x + 19f, y - 4f, fill)
        fill.color = Color.rgb(64, 42, 30)
        c.drawRect(x + 14f, y - 19f, x + 22f, y - 7f, fill)
        fill.color = Color.WHITE
        c.drawRect(x + 13f, y - 15f, x + 16f, y - 12f, fill)
        fill.color = Color.BLACK
        c.drawRect(x + 14f, y - 14f, x + 15f, y - 13f, fill)
        text(c, if (happy) "GOOD DOG!" else "TRY AGAIN!", 128f, 190f, 7f, Color.WHITE)
    }

    private fun drawRoundResult(c: Canvas) {
        drawHud(c)
        drawDog(c, true)
        panel.set(26f, 54f, 230f, 142f)
        fill.color = 0xE6000000.toInt()
        c.drawRoundRect(panel, 6f, 6f, fill)
        text(c, "ROUND CLEAR!", 128f, 79f, 17f, Color.rgb(255, 208, 76))
        text(c, "HITS: " + hitCount + "/" + (10 * mode.targetCount), 128f, 101f, 10f, Color.WHITE)
        text(c, "SCORE: " + score, 128f, 118f, 9f, Color.WHITE)
        text(c, "TOQUE PARA PROXIMA RODADA", 128f, 135f, 7f, Color.rgb(100, 230, 200))
    }

    private fun drawGameOver(c: Canvas) {
        drawHud(c)
        drawDog(c, false)
        panel.set(34f, 58f, 222f, 141f)
        fill.color = 0xE6000000.toInt()
        c.drawRoundRect(panel, 6f, 6f, fill)
        text(c, "GAME OVER", 128f, 83f, 19f, Color.rgb(255, 109, 66))
        text(c, "HITS: " + hitCount, 128f, 104f, 10f, Color.WHITE)
        text(c, "HIGH SCORE: " + highScore, 128f, 120f, 8f, Color.rgb(255, 208, 76))
        text(c, "TOQUE PARA MENU", 128f, 136f, 7f, Color.WHITE)
    }

    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int) {
        textPaint.textSize = size
        textPaint.color = color
        textPaint.setShadowLayer(1.2f, 1f, 1f, Color.BLACK)
        c.drawText(value, x, y, textPaint)
        textPaint.clearShadowLayer()
    }

    private fun shadowText(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int) {
        text(c, value, x + 2f, y + 2f, size, Color.BLACK)
        text(c, value, x, y, size, color)
    }

    private fun updateGame(dt: Float, now: Long) {
        if (nextWaveAt > 0L && now >= nextWaveAt) {
            nextWaveAt = 0L
            createWave()
        }
        targets.filter { it.alive }.forEach { t ->
            t.x += t.vx * dt
            t.y += t.vy * dt
            t.phase += dt
            if (t.y < 41f || t.y > 144f) t.vy *= -1f
            if (t.x < -18f || t.x > W + 18f) t.alive = false
        }
        if (targets.none { it.alive } && nextWaveAt == 0L) completeWave(now)
    }

    private fun startGame(newMode: Mode) {
        mode = newMode
        screen = Screen.PLAYING
        paused = false
        score = 0
        hitCount = 0
        roundNumber = 1
        waveNumber = 0
        requiredHits = 6 * mode.targetCount
        createWave()
    }

    private fun createWave() {
        if (waveNumber >= 10) {
            endRound()
            return
        }
        waveNumber += 1
        shotsLeft = 3
        targets.clear()
        repeat(mode.targetCount) {
            val direction = if (random.nextBoolean()) 1f else -1f
            val startX = if (direction > 0f) -12f else W + 12f
            val speed = if (mode.clay) 53f + random.nextFloat() * 18f else 36f + random.nextFloat() * 17f
            targets.add(Target(
                startX,
                58f + random.nextFloat() * 70f,
                direction * speed,
                (random.nextFloat() - 0.5f) * 45f,
                clay = mode.clay,
                phase = random.nextFloat() * 6f
            ))
        }
        message = if (mode.clay) "SHOOT THE CLAY TARGETS!" else "GET READY!"
        messageUntil = SystemClock.uptimeMillis() + 850L
    }

    private fun completeWave(now: Long) {
        if (waveNumber >= 10) endRound()
        else {
            message = "WAVE " + waveNumber + " CLEAR"
            messageUntil = now + 700L
            nextWaveAt = now + 720L
        }
    }

    private fun endRound() {
        paused = false
        highScore = maxOf(highScore, score)
        screen = if (hitCount >= requiredHits) Screen.ROUND_RESULT else Screen.GAME_OVER
    }

    private fun continueRound() {
        roundNumber += 1
        waveNumber = 0
        hitCount = 0
        requiredHits = 6 * mode.targetCount
        nextWaveAt = 0L
        screen = Screen.PLAYING
        createWave()
    }

    private fun shoot(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (screen != Screen.PLAYING || paused || now < nextShotAt) return
        nextShotAt = now + 140L
        shotsLeft = maxOf(0, shotsLeft - 1)
        shotFlashUntil = now + 110L
        val target = targets.filter { it.alive }.minByOrNull {
            val dx = it.x - x
            val dy = it.y - y
            dx * dx + dy * dy
        }
        if (target != null) {
            val dx = target.x - x
            val dy = target.y - y
            val tolerance = if (target.clay) 10f else 14f
            if (sqrt(dx * dx + dy * dy) <= tolerance) {
                target.alive = false
                hitCount += 1
                score += if (mode.clay) 500 else 100
                message = "DIRECT HIT!"
                messageUntil = now + 450L
            }
        }
        if (shotsLeft <= 0) targets.forEach { it.alive = false }
        if (targets.none { it.alive }) completeWave(now)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = ((event.x - offsetX) / viewScale).coerceIn(0f, W)
        val y = ((event.y - offsetY) / viewScale).coerceIn(0f, H)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                aimX = x
                aimY = y
                aimVisible = screen == Screen.PLAYING && !paused
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    when (screen) {
                        Screen.TITLE -> {
                            selectedMode = when (y) {
                                in 99f..119f -> Mode.A
                                in 120f..139f -> Mode.B
                                in 140f..160f -> Mode.C
                                else -> selectedMode
                            }
                            startGame(selectedMode)
                        }
                        Screen.PLAYING -> {
                            if (x >= 225f && y <= 27f) paused = !paused
                            else if (paused) paused = false
                            else shoot(x, y)
                        }
                        Screen.ROUND_RESULT -> continueRound()
                        Screen.GAME_OVER -> returnToTitle()
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                invalidate()
                return true
            }
        }
        return true
    }

    fun handleControllerKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0
        when (screen) {
            Screen.TITLE -> when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (first) selectedMode = Mode.values()[(selectedMode.ordinal + 2) % 3]
                    invalidate()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (first) selectedMode = Mode.values()[(selectedMode.ordinal + 1) % 3]
                    invalidate()
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_START,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (first) startGame(selectedMode)
                    return true
                }
            }
            Screen.PLAYING -> when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_START -> {
                    if (first) paused = !paused
                    invalidate()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> { if (first && !paused) aimY = (aimY - 6f).coerceAtLeast(28f); invalidate(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (first && !paused) aimY = (aimY + 6f).coerceAtMost(160f); invalidate(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (first && !paused) aimX = (aimX - 6f).coerceAtLeast(0f); invalidate(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (first && !paused) aimX = (aimX + 6f).coerceAtMost(W); invalidate(); return true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
                KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2 -> {
                    if (down && first) shoot(aimX, aimY)
                    return true
                }
            }
            Screen.ROUND_RESULT -> { if (first) continueRound(); return true }
            Screen.GAME_OVER -> { if (first) returnToTitle(); return true }
        }
        return false
    }

    fun handleControllerMotion(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_MOVE) return false
        if (screen == Screen.TITLE) {
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val axisY = if (abs(hatY) > 0.55f) hatY else event.getAxisValue(MotionEvent.AXIS_Y)
            val direction = if (axisY > 0.55f) 1 else if (axisY < -0.55f) -1 else 0
            if (direction != 0 && direction != menuAxisDirection) {
                selectedMode = Mode.values()[(selectedMode.ordinal + if (direction > 0) 1 else 2) % 3]
            }
            menuAxisDirection = direction
            invalidate()
            return true
        }
        if (screen != Screen.PLAYING) return false
        if (paused) return true

        val lx = event.getAxisValue(MotionEvent.AXIS_X)
        val ly = event.getAxisValue(MotionEvent.AXIS_Y)
        val rx = event.getAxisValue(MotionEvent.AXIS_RX)
        val ry = event.getAxisValue(MotionEvent.AXIS_RY)
        val xAxis = if (abs(lx) > 0.18f) lx else rx
        val yAxis = if (abs(ly) > 0.18f) ly else ry
        if (abs(xAxis) > 0.18f) aimX = ((xAxis + 1f) * W / 2f).coerceIn(0f, W)
        if (abs(yAxis) > 0.18f) aimY = (30f + (yAxis + 1f) * 58f).coerceIn(30f, 146f)
        aimVisible = true

        val trigger = maxOf(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_GAS),
            event.getAxisValue(MotionEvent.AXIS_BRAKE)
        )
        if (trigger >= 0.6f && !triggerHeld) {
            triggerHeld = true
            shoot(aimX, aimY)
        } else if (trigger <= 0.3f) triggerHeld = false
        invalidate()
        return true
    }

    private fun returnToTitle() {
        screen = Screen.TITLE
        paused = false
        targets.clear()
        selectedMode = mode
        invalidate()
    }

    companion object {
        private const val W = 256f
        private const val H = 192f
    }
}
