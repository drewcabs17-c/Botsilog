package com.botsilog.app;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

public class BotsilogMessagingService extends FirebaseMessagingService {
    @Override public void onRegistered(String installationId) {
        PushRegistration.savePending(this, installationId, "fid");
    }

    /** Deprecated compatibility path; FID/onRegistered is preferred. */
    @Override @SuppressWarnings("deprecation")
    public void onNewToken(String token) {
        PushRegistration.savePending(this, token, "token");
    }

    @Override public void onUnregistered(String installationId) {
        // The server also disables registrations FCM reports as invalid.
    }

    @Override public void onMessageReceived(RemoteMessage message) {
        Map<String, String> data = message.getData();
        if ("new_order".equals(data.get("type"))) {
            PushNotifications.showNewOrder(this, data);
        }
    }
}
