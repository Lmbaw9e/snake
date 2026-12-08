package com.example.snakegame;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Talks to the server in /backend. All calls run on their own thread and fail silently when offline. */
public class ScoreClient {

    public interface TopCallback {
        void onResult(int[] topScores);
    }

    private static final int TIMEOUT_MS = 4000;

    /** A random id created once per install; identifies this device on the server. */
    private static String deviceId(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("snake", Context.MODE_PRIVATE);
        String id = p.getString("deviceId", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            p.edit().putString("deviceId", id).apply();
        }
        return id;
    }

    private static String deviceName() {
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        if (model.toLowerCase().startsWith(maker.toLowerCase())) return model;
        return (maker + " " + model).trim();
    }

    private static JSONObject base(Context ctx) throws Exception {
        JSONObject o = new JSONObject();
        o.put("deviceId", deviceId(ctx));
        o.put("deviceName", deviceName());
        return o;
    }

    /** Tells the server this device is online. Call every ~15 s while the app is open. */
    public static void heartbeat(Context ctx, int bestScore) {
        final Context app = ctx.getApplicationContext();
        final int best = bestScore;
        new Thread(() -> {
            try {
                JSONObject body = base(app);
                body.put("bestScore", best);
                post("/heartbeat", body);
            } catch (Exception ignored) {
            }
        }).start();
    }

    /** Sends a finished game's score. */
    public static void submitScore(Context ctx, int score) {
        final Context app = ctx.getApplicationContext();
        final int s = score;
        new Thread(() -> {
            try {
                JSONObject body = base(app);
                body.put("score", s);
                post("/scores", body);
            } catch (Exception ignored) {
            }
        }).start();
    }

    /** Fetches the best scores; callback gets null if the server is unreachable. */
    public static void fetchTop(final TopCallback cb) {
        new Thread(() -> {
            int[] result = null;
            try {
                HttpURLConnection c = open("/scores/top");
                c.setRequestMethod("GET");
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                r.close();
                c.disconnect();
                JSONArray arr = new JSONArray(sb.toString());
                result = new int[arr.length()];
                for (int i = 0; i < arr.length(); i++) {
                    result[i] = arr.getJSONObject(i).getInt("score");
                }
            } catch (Exception ignored) {
            }
            cb.onResult(result);
        }).start();
    }

    private static void post(String path, JSONObject body) throws Exception {
        HttpURLConnection c = open(path);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        c.getResponseCode();
        c.disconnect();
    }

    private static HttpURLConnection open(String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(BuildConfig.BACKEND_URL + path).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        return c;
    }
}
