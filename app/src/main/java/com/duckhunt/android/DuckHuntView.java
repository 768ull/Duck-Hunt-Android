package com.duckhunt.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.Random;

public final class DuckHuntView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    private enum Screen {
        TITLE, PLAYING, ROUND_COMPLETE
    }

    private static final int DUCKS_PER_ROUND = 10;
    private static final float WORLD_WIDTH = 360f;

    private final SurfaceHolder surfaceHolder;
    private final Paint paint = new Paint();
    private final Random random = new Random();
    private final Object gameLock = new Object();

    private volatile boolean running;
    private Thread renderThread;
    private ToneGenerator tones;

    private Screen screen = Screen.TITLE;
    private float worldHeight = 640f;
    private float duckX;
    private float duckY;
    private float duckVelocityX;
    private float duckVelocityY;
    private float wingPhase;
    private float cloudOffset;
    private int round = 1;
    private int totalScore;
    private int roundHits;
    private int ducksCompleted;
    private int shotsAtCurrentDuck;
    private long nextDuckAt;
    private long messageUntil;
    private String message = "";
    private float lastShotX = -100f;
    private float lastShotY = -100f;
    private long shotFlashUntil;

    public DuckHuntView(Context context) {
        super(context);
        surfaceHolder = getHolder();
        surfaceHolder.addCallback(this);
        setFocusable(true);
        paint.setAntiAlias(false);
        paint.setFilterBitmap(false);

        try {
            tones = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
        } catch (RuntimeException ignored) {
            tones = null;
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        startLoop();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        synchronized (gameLock) {
            worldHeight = height / (width / WORLD_WIDTH);
            if (screen == Screen.PLAYING && ducksCompleted < DUCKS_PER_ROUND && nextDuckAt == 0L) {
                spawnDuckLocked();
            }
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopLoop();
    }

    public void resumeGame() {
        if (surfaceHolder.getSurface() != null && surfaceHolder.getSurface().isValid()) {
            startLoop();
        }
    }

    public void pauseGame() {
        stopLoop();
    }

    public void release() {
        stopLoop();
        if (tones != null) {
            tones.release();
            tones = null;
        }
    }

    private synchronized void startLoop() {
        if (running || !surfaceHolder.getSurface().isValid()) {
            return;
        }
        running = true;
        renderThread = new Thread(this, "DuckHunt-Renderer");
        renderThread.start();
    }

    private synchronized void stopLoop() {
        running = false;
        if (renderThread != null) {
            try {
                renderThread.join(700L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            renderThread = null;
        }
    }

    @Override
    public void run() {
        long previous = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            float deltaSeconds = Math.min((now - previous) / 1_000_000_000f, 0.05f);
            previous = now;

            synchronized (gameLock) {
                updateLocked(deltaSeconds, System.currentTimeMillis());
            }

            Canvas canvas = null;
            try {
                canvas = surfaceHolder.lockCanvas();
                if (canvas != null) {
                    drawFrame(canvas);
                }
            } catch (RuntimeException ignored) {
                // The surface can disappear while Android is changing windows.
            } finally {
                if (canvas != null) {
                    try {
                        surfaceHolder.unlockCanvasAndPost(canvas);
                    } catch (RuntimeException ignored) {
                        // The surface was already destroyed.
                    }
                }
            }

            try {
                Thread.sleep(16L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void updateLocked(float deltaSeconds, long now) {
        cloudOffset += deltaSeconds * 12f;
        wingPhase += deltaSeconds * 12f;

        if (screen != Screen.PLAYING) {
            return;
        }

        if (duckX < -500f) {
            return;
        }

        if (duckX != 0f || duckY != 0f) {
            duckX += duckVelocityX * deltaSeconds;
            duckY += duckVelocityY * deltaSeconds;

            float leftLimit = 28f;
            float rightLimit = WORLD_WIDTH - 28f;
            float topLimit = 122f;
            float bottomLimit = worldHeight - 205f;

            if (duckX < leftLimit) {
                duckX = leftLimit;
                duckVelocityX = Math.abs(duckVelocityX);
            } else if (duckX > rightLimit) {
                duckX = rightLimit;
                duckVelocityX = -Math.abs(duckVelocityX);
            }

            if (duckY < topLimit) {
                duckY = topLimit;
                duckVelocityY = Math.abs(duckVelocityY);
            } else if (duckY > bottomLimit) {
                duckY = bottomLimit;
                duckVelocityY = -Math.abs(duckVelocityY);
            }
        } else if (now >= nextDuckAt && ducksCompleted < DUCKS_PER_ROUND) {
            spawnDuckLocked();
        }

        if (ducksCompleted >= DUCKS_PER_ROUND && duckX == 0f && duckY == 0f) {
            screen = Screen.ROUND_COMPLETE;
            message = roundHits >= 6 ? "EXCELENTE CACADA!" : "FIM DA RODADA!";
            messageUntil = now + 1800L;
        }
    }

    private void spawnDuckLocked() {
        float maxY = Math.max(210f, worldHeight - 220f);
        duckX = 55f + random.nextFloat() * 250f;
        duckY = 145f + random.nextFloat() * Math.max(30f, maxY - 145f);
        float speed = 105f + random.nextFloat() * 65f + (round - 1) * 8f;
        duckVelocityX = random.nextBoolean() ? speed : -speed;
        duckVelocityY = (random.nextFloat() - 0.5f) * 90f;
        shotsAtCurrentDuck = 0;
        nextDuckAt = 0L;
    }

    private void resolveDuckLocked(boolean hit, long now) {
        if (hit) {
            totalScore += 1000;
            roundHits++;
            message = "ACERTO! +1000";
            playTone(ToneGenerator.TONE_PROP_ACK, 100);
        } else {
            message = "O PATO ESCAPOU!";
            playTone(ToneGenerator.TONE_PROP_NACK, 130);
        }

        messageUntil = now + 650L;
        ducksCompleted++;
        duckX = 0f;
        duckY = 0f;
        nextDuckAt = now + 650L;
    }

    private void playTone(int tone, int durationMs) {
        if (tones != null) {
            try {
                tones.startTone(tone, durationMs);
            } catch (RuntimeException ignored) {
                // Audio is optional; gameplay continues without it.
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            float scale = getWidth() / WORLD_WIDTH;
            float touchX = event.getX() / Math.max(0.01f, scale);
            float touchY = event.getY() / Math.max(0.01f, scale);

            synchronized (gameLock) {
                long now = System.currentTimeMillis();
                if (screen == Screen.TITLE) {
                    screen = Screen.PLAYING;
                    roundHits = 0;
                    ducksCompleted = 0;
                    spawnDuckLocked();
                } else if (screen == Screen.ROUND_COMPLETE) {
                    round++;
                    roundHits = 0;
                    ducksCompleted = 0;
                    shotsAtCurrentDuck = 0;
                    screen = Screen.PLAYING;
                    spawnDuckLocked();
                } else {
                    lastShotX = touchX;
                    lastShotY = touchY;
                    shotFlashUntil = now + 120L;
                    playTone(ToneGenerator.TONE_PROP_BEEP, 55);

                    if (duckX != 0f && duckY != 0f
                            && Math.abs(touchX - duckX) <= 25f
                            && Math.abs(touchY - duckY) <= 23f) {
                        resolveDuckLocked(true, now);
                    } else if (duckX != 0f && duckY != 0f) {
                        shotsAtCurrentDuck++;
                        if (shotsAtCurrentDuck >= 3) {
                            resolveDuckLocked(false, now);
                        }
                    }
                }
            }
            return true;
        }
        return event.getAction() == MotionEvent.ACTION_UP
                || event.getAction() == MotionEvent.ACTION_CANCEL;
    }

    private void drawFrame(Canvas canvas) {
        synchronized (gameLock) {
            float scale = canvas.getWidth() / WORLD_WIDTH;
            worldHeight = canvas.getHeight() / Math.max(0.01f, scale);

            canvas.drawColor(Color.rgb(16, 24, 32));
            canvas.save();
            canvas.scale(scale, scale);
            drawBackground(canvas);
            drawHud(canvas);

            if (screen == Screen.TITLE) {
                drawTitleScreen(canvas);
            } else if (screen == Screen.PLAYING) {
                if (duckX != 0f && duckY != 0f) {
                    drawDuck(canvas, duckX, duckY, duckVelocityX < 0f);
                } else {
                    drawWaitingDog(canvas);
                }
                drawShotFlash(canvas);
                drawFeedback(canvas);
            } else {
                drawRoundComplete(canvas);
            }

            canvas.restore();
        }
    }

    private void drawBackground(Canvas canvas) {
        float h = worldHeight;
        float groundY = h - 105f;

        paint.setColor(Color.rgb(111, 182, 231));
        canvas.drawRect(0, 0, WORLD_WIDTH, h, paint);

        paint.setColor(Color.rgb(255, 221, 120));
        canvas.drawCircle(305f, 130f, 24f, paint);

        drawCloud(canvas, 45f + (cloudOffset % 420f), 135f);
        drawCloud(canvas, 250f - (cloudOffset * 0.55f % 420f), 205f);

        Path hill = new Path();
        hill.moveTo(0f, groundY - 84f);
        hill.lineTo(75f, groundY - 142f);
        hill.lineTo(145f, groundY - 96f);
        hill.lineTo(225f, groundY - 156f);
        hill.lineTo(360f, groundY - 92f);
        hill.lineTo(360f, groundY + 8f);
        hill.lineTo(0f, groundY + 8f);
        hill.close();
        paint.setColor(Color.rgb(93, 155, 91));
        canvas.drawPath(hill, paint);

        paint.setColor(Color.rgb(61, 132, 57));
        canvas.drawRect(0f, groundY, WORLD_WIDTH, h, paint);

        paint.setColor(Color.rgb(43, 105, 48));
        canvas.drawRect(0f, groundY, WORLD_WIDTH, groundY + 9f, paint);

        paint.setColor(Color.rgb(139, 196, 82));
        for (int i = 0; i < 48; i++) {
            float x = (i * 37f) % WORLD_WIDTH;
            float y = groundY + 18f + ((i * 19f) % 70f);
            canvas.drawRect(x, y, x + 2f, y + 8f, paint);
        }

        drawBush(canvas, 26f, groundY - 7f);
        drawBush(canvas, 325f, groundY - 4f);
    }

    private void drawCloud(Canvas canvas, float x, float y) {
        paint.setColor(Color.rgb(238, 247, 250));
        canvas.drawRect(x, y, x + 52f, y + 15f, paint);
        canvas.drawRect(x + 11f, y - 9f, x + 36f, y + 16f, paint);
        canvas.drawRect(x + 29f, y - 5f, x + 47f, y + 15f, paint);
    }

    private void drawBush(Canvas canvas, float x, float y) {
        paint.setColor(Color.rgb(37, 100, 46));
        canvas.drawRect(x, y, x + 30f, y + 14f, paint);
        canvas.drawRect(x + 7f, y - 8f, x + 25f, y + 2f, paint);
        paint.setColor(Color.rgb(74, 145, 55));
        canvas.drawRect(x + 4f, y + 2f, x + 13f, y + 7f, paint);
    }

    private void drawHud(Canvas canvas) {
        paint.setColor(Color.rgb(16, 39, 45));
        canvas.drawRect(0f, 0f, WORLD_WIDTH, 86f, paint);

        paint.setColor(Color.rgb(255, 213, 84));
        paint.setTextSize(21f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        canvas.drawText("DUCK HUNT", 180f, 29f, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(11f);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("PONTOS  " + totalScore, 14f, 54f, paint);
        canvas.drawText("RODADA  " + round, 14f, 73f, paint);

        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("PATOS  " + Math.min(ducksCompleted + 1, DUCKS_PER_ROUND)
                + "/" + DUCKS_PER_ROUND, 346f, 54f, paint);
        canvas.drawText("TIROS  " + (duckX == 0f ? 0 : shotsAtCurrentDuck) + "/3",
                346f, 73f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawDuck(Canvas canvas, float x, float y, boolean faceLeft) {
        canvas.save();
        if (faceLeft) {
            canvas.scale(-1f, 1f, x, y);
        }

        paint.setColor(Color.rgb(28, 57, 43));
        canvas.drawRect(x - 20f, y - 1f, x - 13f, y + 8f, paint);
        paint.setColor(Color.rgb(34, 82, 51));
        canvas.drawRect(x - 15f, y - 7f, x + 9f, y + 9f, paint);
        paint.setColor(Color.rgb(55, 112, 63));
        canvas.drawRect(x + 2f, y - 15f, x + 14f, y - 3f, paint);
        canvas.drawRect(x - 8f, y - 12f, x + 5f, y - 5f, paint);

        if (((int) wingPhase & 1) == 0) {
            paint.setColor(Color.rgb(30, 69, 47));
            canvas.drawRect(x - 12f, y - 18f, x + 5f, y - 7f, paint);
            paint.setColor(Color.rgb(97, 145, 73));
            canvas.drawRect(x - 8f, y - 15f, x + 1f, y - 9f, paint);
        } else {
            paint.setColor(Color.rgb(30, 69, 47));
            canvas.drawRect(x - 12f, y + 4f, x + 5f, y + 15f, paint);
            paint.setColor(Color.rgb(97, 145, 73));
            canvas.drawRect(x - 8f, y + 6f, x + 1f, y + 12f, paint);
        }

        paint.setColor(Color.rgb(242, 174, 53));
        canvas.drawRect(x + 13f, y - 10f, x + 23f, y - 6f, paint);
        paint.setColor(Color.WHITE);
        canvas.drawRect(x + 10f, y - 13f, x + 14f, y - 9f, paint);
        paint.setColor(Color.rgb(20, 28, 24));
        canvas.drawRect(x + 12f, y - 12f, x + 14f, y - 10f, paint);
        paint.setColor(Color.rgb(225, 219, 171));
        canvas.drawRect(x - 8f, y + 8f, x + 4f, y + 11f, paint);

        canvas.restore();
    }

    private void drawWaitingDog(Canvas canvas) {
        float y = worldHeight - 150f;
        paint.setColor(Color.rgb(145, 83, 43));
        canvas.drawRect(151f, y, 207f, y + 35f, paint);
        canvas.drawRect(145f, y - 12f, 160f, y + 17f, paint);
        canvas.drawRect(198f, y - 12f, 213f, y + 17f, paint);
        paint.setColor(Color.rgb(235, 190, 126));
        canvas.drawRect(165f, y + 7f, 194f, y + 23f, paint);
        paint.setColor(Color.WHITE);
        canvas.drawRect(171f, y + 5f, 176f, y + 10f, paint);
        canvas.drawRect(185f, y + 5f, 190f, y + 10f, paint);
        paint.setColor(Color.rgb(30, 30, 30));
        canvas.drawRect(173f, y + 7f, 175f, y + 9f, paint);
        canvas.drawRect(187f, y + 7f, 189f, y + 9f, paint);
    }

    private void drawShotFlash(Canvas canvas) {
        if (System.currentTimeMillis() > shotFlashUntil) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(lastShotX, lastShotY, 13f, paint);
        canvas.drawLine(lastShotX - 19f, lastShotY, lastShotX - 7f, lastShotY, paint);
        canvas.drawLine(lastShotX + 7f, lastShotY, lastShotX + 19f, lastShotY, paint);
        canvas.drawLine(lastShotX, lastShotY - 19f, lastShotX, lastShotY - 7f, paint);
        canvas.drawLine(lastShotX, lastShotY + 7f, lastShotX, lastShotY + 19f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawFeedback(Canvas canvas) {
        if (message.isEmpty() || System.currentTimeMillis() > messageUntil) {
            return;
        }
        paint.setColor(Color.rgb(16, 39, 45));
        canvas.drawRect(60f, 103f, 300f, 137f, paint);
        paint.setColor(Color.rgb(255, 226, 130));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(15f);
        paint.setFakeBoldText(true);
        canvas.drawText(message, 180f, 126f, paint);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawTitleScreen(Canvas canvas) {
        float centerY = worldHeight * 0.49f;
        paint.setColor(0xCC10272D);
        canvas.drawRoundRect(new RectF(24f, centerY - 112f, 336f, centerY + 122f),
                10f, 10f, paint);

        paint.setColor(Color.rgb(255, 213, 84));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(29f);
        paint.setFakeBoldText(true);
        canvas.drawText("DUCK HUNT", 180f, centerY - 55f, paint);

        drawDuck(canvas, 180f, centerY - 6f, false);

        paint.setColor(Color.WHITE);
        paint.setTextSize(13f);
        paint.setFakeBoldText(false);
        canvas.drawText("TOQUE NO PATO PARA ATIRAR", 180f, centerY + 48f, paint);

        paint.setColor(Color.rgb(255, 213, 84));
        paint.setTextSize(15f);
        paint.setFakeBoldText(true);
        canvas.drawText("TOQUE PARA COMECAR", 180f, centerY + 91f, paint);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawRoundComplete(Canvas canvas) {
        float centerY = worldHeight * 0.48f;
        paint.setColor(0xE610272D);
        canvas.drawRoundRect(new RectF(22f, centerY - 104f, 338f, centerY + 111f),
                10f, 10f, paint);

        paint.setColor(Color.rgb(255, 213, 84));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(22f);
        paint.setFakeBoldText(true);
        canvas.drawText("RODADA " + round, 180f, centerY - 55f, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(14f);
        paint.setFakeBoldText(false);
        canvas.drawText("PATOS ACERTADOS: " + roundHits + "/10", 180f, centerY - 15f, paint);
        canvas.drawText("PONTUACAO: " + totalScore, 180f, centerY + 12f, paint);

        paint.setColor(Color.rgb(255, 213, 84));
        paint.setTextSize(14f);
        paint.setFakeBoldText(true);
        canvas.drawText("TOQUE PARA PROXIMA RODADA", 180f, centerY + 67f, paint);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
    }
}
