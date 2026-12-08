package com.example.snakegame;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

public class MainActivity extends Activity {

    private static final long HEARTBEAT_MS = 15000;

    private GameView gameView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Tells the server "this device is online" every 15 s while the app is on screen.
    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            int best = getSharedPreferences("snake", Context.MODE_PRIVATE).getInt("best", 0);
            ScoreClient.heartbeat(MainActivity.this, best);
            handler.postDelayed(this, HEARTBEAT_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        gameView = new GameView(this);
        setContentView(gameView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameView.resumeGame();
        handler.post(heartbeat);
    }

    @Override
    protected void onPause() {
        super.onPause();
        gameView.pauseGame();
        handler.removeCallbacks(heartbeat);
    }
}
