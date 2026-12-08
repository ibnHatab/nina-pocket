package live.fsttm.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

// OnlineService: her app kept running for as long as one of her messaging channels is linked (the maintainer's Pixel,
// 2026-12-08: WhatsApp linked, and Android froze her within seconds of leaving her screen: the connection cut, her
// cards "not linked", nothing received until she was opened again). The Go side (nina-live wasmplug.StayRunning,
// a plugin's host "stay running WHY", through the app's act "app.online") turns it on while a channel is linked, and
// off at its unlink. A foreground service of type remoteMessaging (Android 14+; dataSync before), with a quiet
// notification "Nina is online", and no wake lock of its own: Android keeps a foreground service's process and its
// network; the phone sleeps as it would.
public class OnlineService extends Service {
    static final String TAG = "fsttm", CHANNEL = "online";
    static final int ID = 8;

    /** on: the service started (why: the notification's line, e.g. "WhatsApp"); off: stopped. Never throws. */
    static void online(Context c, boolean on, String why) {
        Context app = c.getApplicationContext();
        try {
            if (on) {
                Intent i = new Intent(app, OnlineService.class).putExtra("why", why);
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
            } else {
                app.stopService(new Intent(app, OnlineService.class));
            }
        } catch (Exception e) { // Android 12+: no foreground service started from behind (her next start asks again)
            Log.w(TAG, "online: the foreground service: " + e);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String why = intent != null ? intent.getStringExtra("why") : null;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Her messages", NotificationManager.IMPORTANCE_MIN));
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        int pf = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent back = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), pf);
        Notification n = b.setContentTitle("Nina is online")
                .setContentText(why == null || why.isEmpty() ? "her messages" : "on " + why)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentIntent(back).setOngoing(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
            else if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, n);
            Log.i(TAG, "online: kept running: " + why);
        } catch (Exception e) {
            Log.w(TAG, "online: startForeground: " + e);
            stopSelf();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        Log.i(TAG, "online: no longer kept running");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
