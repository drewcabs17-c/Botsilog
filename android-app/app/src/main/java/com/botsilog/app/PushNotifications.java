package com.botsilog.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;

import java.util.Map;

/** Shared by FCM and the existing 15-second Staff polling fallback.
 *  One dedupe ledger prevents the same order alerting twice. */
public final class PushNotifications {
    public static final String CHANNEL_MARIMBA = "new_orders_marimba_v2";
    public static final String CHANNEL_SILENT = "new_orders_silent";
    private static final String PREFS = "botsilog";
    private static final String KEY_NOTIFIED = "notified_order_ids_json";
    private static final int MAX_REMEMBERED = 100;

    private PushNotifications() {}

    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        // Fresh channel id (v4.2): the old channel's settings may be stuck
        // silent on Drew's OPPO/ColorOS; channel sound is immutable once
        // created, so a new id is the only reliable fix. Delete the old one.
        try { nm.deleteNotificationChannel("new_orders_marimba"); } catch (Exception ignored) {}
        NotificationChannel marimba = new NotificationChannel(
                CHANNEL_MARIMBA, "New orders", NotificationManager.IMPORTANCE_HIGH);
        marimba.setDescription("Botsilog new-order alerts (Happy Marimba Pop)");
        marimba.setSound(Uri.parse("android.resource://" + context.getPackageName()
                + "/" + R.raw.happy_marimba_pop_ogg), attrs);
        marimba.enableVibration(true);
        marimba.setVibrationPattern(new long[]{0, 150, 80, 150});
        nm.createNotificationChannel(marimba);

        NotificationChannel silent = new NotificationChannel(
                CHANNEL_SILENT, "New orders (silent)",
                NotificationManager.IMPORTANCE_DEFAULT);
        silent.setDescription("Botsilog new-order alerts when sound is off in Staff");
        silent.setSound(null, null);
        silent.enableVibration(false);
        nm.createNotificationChannel(silent);
    }

    /** Returns true only for the first alert for an order on this device. */
    public static synchronized boolean claimOrder(Context context, String orderId) {
        if (orderId == null || orderId.isEmpty()) return true;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray old = new JSONArray(prefs.getString(KEY_NOTIFIED, "[]"));
            JSONArray kept = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                String id = old.optString(i);
                if (orderId.equals(id)) return false;
                if (!id.isEmpty()) kept.put(id);
            }
            kept.put(orderId);
            while (kept.length() > MAX_REMEMBERED) kept.remove(0);
            prefs.edit().putString(KEY_NOTIFIED, kept.toString()).apply();
        } catch (Exception ignored) {
            // A corrupt dedupe ledger must never suppress a real order.
        }
        return true;
    }

    public static void showNewOrder(Context context, Map<String, String> data) {
        // Let a running MainActivity refresh its Staff pending badge.
        try {
            Intent ping = new Intent("com.botsilog.app.NEW_ORDER");
            ping.setPackage(context.getPackageName());
            context.sendBroadcast(ping);
        } catch (Exception ignored) {}
        String orderId = value(data, "order_id");
        if (!claimOrder(context, orderId)) return;
        ensureChannels(context);
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                "android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        boolean soundOn = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean("sound_on", true);
        String orderNumber = value(data, "order_number");
        String customer = value(data, "customer_name");
        String total = value(data, "total_display");
        String more = value(data, "more_count");
        String text = orderNumber + " — " + customer + (total.isEmpty() ? "" : " · " + total)
                + (more.isEmpty() ? "" : " (+" + more + " more)");

        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra("open_staff", true);
        intent.putExtra("order_id", orderId);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                context, 1002, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, soundOn ? CHANNEL_MARIMBA : CHANNEL_SILENT)
                : new Notification.Builder(context);
        if (Build.VERSION.SDK_INT >= 26)
            builder.setBadgeIconType(Notification.BADGE_ICON_SMALL);
        builder.setSmallIcon(R.drawable.botsilog_logo)
                .setContentTitle("Botsilog — new order! 🍳")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setNumber(notificationCount(data));
        if (Build.VERSION.SDK_INT < 26) {
            builder.setPriority(Notification.PRIORITY_HIGH);
            if (soundOn) builder.setSound(Uri.parse("android.resource://"
                    + context.getPackageName() + "/" + R.raw.happy_marimba_pop_ogg));
        }
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            int id = orderId.isEmpty() ? 2001 : 2000 + Math.abs(orderId.hashCode() % 100000);
            nm.notify(id, builder.build());
        }
    }

    private static int notificationCount(Map<String, String> data) {
        try {
            int pending = Integer.parseInt(value(data, "pending_count"));
            if (pending > 0) return pending;
        } catch (Exception ignored) {}
        try { return 1 + Integer.parseInt(value(data, "more_count")); }
        catch (Exception ignored) { return 1; }
    }

    private static String value(Map<String, String> data, String key) {
        String v = data == null ? null : data.get(key);
        return v == null ? "" : v;
    }
}
