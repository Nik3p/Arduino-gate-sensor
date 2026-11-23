package com.example.gate_sensor;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

public final class GateNotifications {

    public static final String CHANNEL_ID = "gate_events";
    private static final int NOTIFICATION_ID = 1001;

    private GateNotifications() {
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,"Gate events",NotificationManager.IMPORTANCE_HIGH);

        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager!=null) {
            manager.createNotificationChannel(channel);
        }
    }

    public static void show(Context context, String state) {
        // TODO — leave empty for now
    }
}