package com.example.snakegame;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayDeque;
import java.util.Random;

/**
 * The whole game: a snake on a grid. Swipe to steer, eat the apple to grow by one segment.
 * Hitting a wall or yourself ends the game; tap to restart.
 */
public class GameView extends View {

    private static final int COLS = 20;
    private static final long START_DELAY_MS = 170;
    private static final long MIN_DELAY_MS = 70;
    private static final float SWIPE_MIN_PX = 40f;

    private enum Dir { UP, DOWN, LEFT, RIGHT }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final SharedPreferences prefs;

    // Grid layout (computed in onSizeChanged)
    private int rows;
    private float cell;
    private float offsetX, offsetY;

    // Game state
    private final ArrayDeque<int[]> snake = new ArrayDeque<>(); // head = first element
    private Dir dir, pendingDir;
    private int appleX, appleY;
    private int score, best;
    private boolean gameOver;
    private boolean running;
    private long delay = START_DELAY_MS;
    private int[] serverTop; // top scores from backend (may be null)

    private float downX, downY;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            step();
            invalidate();
            if (!gameOver) handler.postDelayed(this, delay);
        }
    };

    public GameView(Context context) {
        super(context);
        prefs = context.getSharedPreferences("snake", Context.MODE_PRIVATE);
        best = prefs.getInt("best", 0);
        setBackgroundColor(Color.rgb(18, 24, 20));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float topBar = h * 0.09f; // room for the score text
        cell = (float) w / COLS;
        rows = Math.max(10, (int) ((h - topBar) / cell));
        offsetX = 0;
        offsetY = topBar + ((h - topBar) - rows * cell) / 2f;
        newGame();
    }

    // ---------- lifecycle ----------

    public void resumeGame() {
        if (rows == 0 || gameOver) return;
        running = true;
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, delay);
    }

    public void pauseGame() {
        running = false;
        handler.removeCallbacks(tick);
    }

    // ---------- game logic ----------

    private void newGame() {
        snake.clear();
        int cx = COLS / 2, cy = rows / 2;
        snake.addLast(new int[]{cx, cy});
        snake.addLast(new int[]{cx - 1, cy});
        snake.addLast(new int[]{cx - 2, cy});
        dir = pendingDir = Dir.RIGHT;
        score = 0;
        delay = START_DELAY_MS;
        gameOver = false;
        placeApple();
        running = true;
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, delay);
        invalidate();
    }

    private void placeApple() {
        while (true) {
            int x = random.nextInt(COLS), y = random.nextInt(rows);
            if (!onSnake(x, y)) {
                appleX = x;
                appleY = y;
                return;
            }
        }
    }

    private boolean onSnake(int x, int y) {
        for (int[] p : snake) if (p[0] == x && p[1] == y) return true;
        return false;
    }

    private void step() {
        dir = pendingDir;
        int[] head = snake.peekFirst();
        int nx = head[0], ny = head[1];
        switch (dir) {
            case UP:    ny--; break;
            case DOWN:  ny++; break;
            case LEFT:  nx--; break;
            case RIGHT: nx++; break;
        }

        boolean eating = (nx == appleX && ny == appleY);

        // The tail cell is free this tick unless we are growing.
        int[] tail = snake.peekLast();
        boolean hitSelf = onSnake(nx, ny) && !(!eating && tail[0] == nx && tail[1] == ny);
        if (nx < 0 || ny < 0 || nx >= COLS || ny >= rows || hitSelf) {
            endGame();
            return;
        }

        snake.addFirst(new int[]{nx, ny});
        if (eating) {
            // Don't remove the tail: the snake grows by one segment.
            score++;
            if (delay > MIN_DELAY_MS) delay -= 4;
            if (snake.size() >= COLS * rows) { // board full: you win
                endGame();
                return;
            }
            placeApple();
        } else {
            snake.removeLast();
        }
    }

    private void endGame() {
        gameOver = true;
        running = false;
        if (score > best) {
            best = score;
            prefs.edit().putInt("best", best).apply();
        }
        ScoreClient.submitScore(getContext(), score);
        ScoreClient.fetchTop(top -> {
            serverTop = top;
            postInvalidate();
        });
    }

    // ---------- input ----------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                return true;
            case MotionEvent.ACTION_UP:
                if (gameOver) {
                    newGame();
                    return true;
                }
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (Math.abs(dx) < SWIPE_MIN_PX && Math.abs(dy) < SWIPE_MIN_PX) return true;
                if (Math.abs(dx) > Math.abs(dy)) {
                    if (dx > 0 && dir != Dir.LEFT) pendingDir = Dir.RIGHT;
                    else if (dx < 0 && dir != Dir.RIGHT) pendingDir = Dir.LEFT;
                } else {
                    if (dy > 0 && dir != Dir.UP) pendingDir = Dir.DOWN;
                    else if (dy < 0 && dir != Dir.DOWN) pendingDir = Dir.UP;
                }
                return true;
        }
        return super.onTouchEvent(e);
    }

    // ---------- drawing ----------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (rows == 0) return;

        // Board
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(28, 38, 31));
        canvas.drawRect(offsetX, offsetY, offsetX + COLS * cell, offsetY + rows * cell, paint);

        // Apple
        paint.setColor(Color.rgb(220, 50, 47));
        float ax = offsetX + appleX * cell, ay = offsetY + appleY * cell;
        canvas.drawCircle(ax + cell / 2, ay + cell / 2, cell * 0.38f, paint);
        paint.setColor(Color.rgb(90, 160, 60));
        canvas.drawRect(ax + cell * 0.47f, ay + cell * 0.08f, ax + cell * 0.55f, ay + cell * 0.25f, paint);

        // Snake
        boolean first = true;
        for (int[] p : snake) {
            paint.setColor(first ? Color.rgb(140, 230, 90) : Color.rgb(80, 190, 70));
            float x = offsetX + p[0] * cell, y = offsetY + p[1] * cell;
            rect.set(x + 1.5f, y + 1.5f, x + cell - 1.5f, y + cell - 1.5f);
            canvas.drawRoundRect(rect, cell * 0.28f, cell * 0.28f, paint);
            if (first) {
                paint.setColor(Color.BLACK);
                canvas.drawCircle(x + cell * 0.32f, y + cell * 0.35f, cell * 0.07f, paint);
                canvas.drawCircle(x + cell * 0.68f, y + cell * 0.35f, cell * 0.07f, paint);
            }
            first = false;
        }

        // HUD
        paint.setColor(Color.WHITE);
        paint.setTextSize(cell * 1.1f);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("Score: " + score, cell * 0.5f, offsetY - cell * 0.5f, paint);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("Best: " + best, getWidth() - cell * 0.5f, offsetY - cell * 0.5f, paint);

        // Game over overlay
        if (gameOver) {
            paint.setColor(Color.argb(170, 0, 0, 0));
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(cell * 2.2f);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            canvas.drawText("Game Over", cx, cy - cell * 2, paint);
            paint.setTextSize(cell * 1.2f);
            canvas.drawText("Score: " + score, cx, cy, paint);
            if (serverTop != null && serverTop.length > 0) {
                StringBuilder sb = new StringBuilder("Server top: ");
                for (int i = 0; i < serverTop.length && i < 5; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(serverTop[i]);
                }
                canvas.drawText(sb.toString(), cx, cy + cell * 1.6f, paint);
            }
            canvas.drawText("Tap to play again", cx, cy + cell * 3.4f, paint);
        }
    }
}
