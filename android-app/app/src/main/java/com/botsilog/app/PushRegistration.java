package com.botsilog.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/** Registers this installation for Staff push only after Staff login.
 *  Firebase Messaging 26 uses a Firebase Installation ID (FID); the
 *  legacy token callback is retained only as a compatibility fallback. */
public final class PushRegistration {
    private static final String PREFS = "botsilog";
    private PushRegistration() {}

    public static void requestRegistration(Context context) {
        try {
            FirebaseMessaging.getInstance().register()
                    .addOnFailureListener(e -> {
                        // Registration is retried on next Staff entry/login.
                    });
        } catch (Exception ignored) {
            // Firebase is not configured until google-services.json is added.
        }
    }

    public static void savePending(Context context, String registrationId, String type) {
        if (registrationId == null || registrationId.isEmpty()) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("fcm_registration_id", registrationId)
                .putString("fcm_registration_type", type)
                .apply();
        syncIfStaff(context);
    }

    public static void syncIfStaff(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String accessToken = prefs.getString("access_token", null);
        String registrationId = prefs.getString("fcm_registration_id", null);
        String type = prefs.getString("fcm_registration_type", "fid");
        if (accessToken == null || registrationId == null) return;
        boolean soundOn = prefs.getBoolean("sound_on", true);
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                JSONObject body = new JSONObject()
                        .put("registration_id", registrationId)
                        .put("registration_type", type)
                        .put("platform", "android")
                        .put("sound_on", soundOn)
                        .put("enabled", true)
                        .put("app_version", appVersion(context))
                        .put("device_model", Build.MANUFACTURER + " " + Build.MODEL)
                        .put("last_seen_at", java.time.Instant.now().toString());
                request(context, "POST",
                        "/rest/v1/botsilog_push_registrations?on_conflict=registration_id",
                        accessToken, body.toString(),
                        "resolution=merge-duplicates,return=minimal");
            } catch (Exception ignored) {}
        });
    }

    /** Call before clearing access_token in MainActivity.logout(). */
    public static void disableBeforeLogout(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String accessToken = prefs.getString("access_token", null);
        String registrationId = prefs.getString("fcm_registration_id", null);
        if (accessToken == null || registrationId == null) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                String encoded = java.net.URLEncoder.encode(registrationId, "UTF-8");
                request(context, "DELETE",
                        "/rest/v1/botsilog_push_registrations?registration_id=eq." + encoded,
                        accessToken, null, "return=minimal");
            } catch (Exception ignored) {}
        });
    }

    private static String appVersion(Context context) {
        try { return context.getPackageManager()
                .getPackageInfo(context.getPackageName(), 0).versionName; }
        catch (Exception e) { return ""; }
    }

    private static void request(Context context, String method, String path,
                                String accessToken, String json, String prefer)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(
                MainActivity.SUPABASE_URL + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("apikey", MainActivity.ANON_KEY);
        conn.setRequestProperty("Authorization", "Bearer " + accessToken);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Prefer", prefer);
        if (json != null) {
            conn.setDoOutput(true);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
        }
        conn.getResponseCode();
        conn.disconnect();
    }
}
