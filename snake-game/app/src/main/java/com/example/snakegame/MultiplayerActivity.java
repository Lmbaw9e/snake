package com.example.snakegame;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** Online multiplayer screen: all snakes share one board that lives on the server. */
public class MultiplayerActivity extends Activity {

    private BoardView board;
    private WebSocket socket;
    private OkHttpClient client;
    private volatile boolean leaving = false;
    private volatile JSONObject state;
    private volatile String connection = "Connecting...";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        board = new BoardView(this);
        setContentView(board);
    }

    @Override
    protected void onStart() {
        super.onStart();
        leaving = false;
        connect();
    }

    @Override
    protected void onStop() {
        super.onStop();
        leaving = true;
        if (socket != null) socket.close(1000, "bye");
        socket = null;
    }

    private void connect() {
        connection = "Connecting...";
        state = null;
        board.postInvalidate();
        if (client == null) client = new OkHttpClient();
        String url = BuildConfig.BACKEND_URL.replaceFirst("^http", "ws") + "/play";
        Request req = new Request.Builder().url(url)
                .header("ngrok-skip-browser-warning", "true").build();
        socket = client.newWebSocket(req, new WebSocketListener() {
            @Override public void onOpen(WebSocket ws, Response r) {
                try {
                    ws.send(new JSONObject().put("t", "join").put("name", Build.MODEL).toString());
                } catch (Exception ignored) { }
            }
            @Override public void onMessage(WebSocket ws, String text) {
                try {
                    JSONObject o = new JSONObject(text);
                    if ("state".equals(o.optString("t"))) { state = o; board.postInvalidate(); }
                } catch (Exception ignored) { }
            }
            @Override public void onClosed(WebSocket ws, int code, String reason) { lost(); }
            @Override public void onFailure(WebSocket ws, Throwable t, Response r) { lost(); }
        });
    }

    private void lost() {
        if (leaving) return;
        state = null;
        connection = "Cannot reach server (room full or server offline). Tap to retry.";
        board.postInvalidate();
    }

    private void sendDir(String d) {
        WebSocket s = socket;
        if (s == null) return;
        try { s.send(new JSONObject().put("t", "dir").put("d", d).toString()); } catch (Exception ignored) { }
    }

    private class BoardView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float downX, downY;

        BoardView(Context c) { super(c); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY();
                    if (state == null && !leaving) { if (socket != null) socket.cancel(); connect(); }
                    return true;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    float dx = e.getX() - downX, dy = e.getY() - downY;
                    if (Math.max(Math.abs(dx), Math.abs(dy)) > 40) {
                        if (Math.abs(dx) > Math.abs(dy)) sendDir(dx > 0 ? "R" : "L");
                        else sendDir(dy > 0 ? "D" : "U");
                        downX = e.getX(); downY = e.getY(); // allow chained swipes
                    }
                    return true;
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Color.parseColor("#101418"));
            JSONObject s = state;
            p.setTextAlign(Paint.Align.CENTER);
            if (s == null) {
                p.setColor(Color.WHITE); p.setTextSize(42);
                c.drawText(connection, getWidth() / 2f, getHeight() / 2f, p);
                return;
            }
            try {
                int gw = s.getInt("w"), gh = s.getInt("h");
                float top = 190, cell = Math.min(getWidth() / (float) gw, (getHeight() - top - 20) / gh);
                float left = (getWidth() - cell * gw) / 2f;

                p.setColor(Color.parseColor("#1B2128"));
                c.drawRect(left, top, left + cell * gw, top + cell * gh, p);

                p.setColor(Color.parseColor("#F44336"));
                JSONArray apples = s.getJSONArray("apples");
                for (int i = 0; i < apples.length(); i++) {
                    JSONArray a = apples.getJSONArray(i);
                    c.drawCircle(left + (a.getInt(0) + .5f) * cell, top + (a.getInt(1) + .5f) * cell, cell * .4f, p);
                }

                int you = s.getInt("you");
                JSONArray snakes = s.getJSONArray("snakes");
                float rowY = 60;
                p.setTextSize(30);
                for (int i = 0; i < snakes.length(); i++) {
                    JSONObject sn = snakes.getJSONObject(i);
                    int col = Color.parseColor(sn.getString("color"));
                    boolean alive = sn.getBoolean("alive") || !sn.getBoolean("playing");
                    p.setColor(alive ? col : Color.GRAY);
                    JSONArray body = sn.getJSONArray("body");
                    for (int k = 0; k < body.length(); k++) {
                        JSONArray seg = body.getJSONArray(k);
                        float x = left + seg.getInt(0) * cell, y = top + seg.getInt(1) * cell;
                        c.drawRoundRect(x + 1, y + 1, x + cell - 1, y + cell - 1, 6, 6, p);
                    }
                    // scoreboard: two columns
                    p.setTextAlign(Paint.Align.LEFT);
                    String label = (sn.getInt("id") == you ? "> " : "") + sn.getString("name") + ": " + sn.getInt("score") + "  (wins " + sn.optInt("wins") + ")";
                    c.drawText(label, 20 + (i % 2) * (getWidth() / 2f), rowY + (i / 2) * 44, p);
                    p.setTextAlign(Paint.Align.CENTER);
                }

                String status = s.getString("status");
                int cd = s.optInt("countdown");
                String msg = s.getString("message");
                if (status.equals("countdown") && cd > 0) msg = msg + "  " + cd;
                if (!status.equals("playing")) {
                    p.setColor(Color.argb(200, 0, 0, 0));
                    c.drawRect(0, getHeight() / 2f - 80, getWidth(), getHeight() / 2f + 60, p);
                    p.setColor(Color.WHITE); p.setTextSize(52);
                    c.drawText(msg, getWidth() / 2f, getHeight() / 2f, p);
                }
            } catch (Exception ignored) { }
        }
    }
}
