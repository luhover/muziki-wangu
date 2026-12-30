package com.muzikiwangu.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Inaweka arifa wakati wimbo unacheza ili Android isiifunge app. */
public class PlayService extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(
                new NotificationChannel("play", "Muziki", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        String title = intent == null ? "" : intent.getStringExtra("title");
        Notification n = new Notification.Builder(this, "play")
                .setSmallIcon(R.drawable.icon)
                .setContentTitle("Muziki Wangu")
                .setContentText(title)
                .setContentIntent(open)
                .build();
        startForeground(1, n);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
