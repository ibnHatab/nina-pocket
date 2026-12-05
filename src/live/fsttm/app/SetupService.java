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
import android.os.PowerManager;
import android.util.Log;

// SetupService: her app kept running while her setup works out of its sight (PROTOTYPE s-5621d2ba; the maintainer,
// 2026-12-05: on the Pixel the app froze when Chrome came to the front, and the tasks project's call was aborted).
// The Go side (nina-google-plugin binding.SetBusy, through the app's act "app.busy") turns it on for her Google sign-in
// in the browser and for the step that makes her projects and keys, and off after. On: a foreground service with
// a notification "Nina is setting up" and a partial wake lock (at most 20 minutes). Off: both released.
public class SetupService extends Service {
    static final String TAG = "fsttm", CHANNEL = "setup";
    static final int ID = 7;
    static final long WAKE_MS = 20 * 60 * 1000L;
    static PowerManager.WakeLock wake; // also held without the service, when Android refuses to start it from behind

    /** on: the service started (why: the notification's line); off: stopped. Never throws. */
    static void busy(Context c, boolean on, String why) {
        Context app = c.getApplicationContext();
        try {
            if (on) {
                hold(app);
                Intent i = new Intent(app, SetupService.class).putExtra("why", why);
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
            } else {
                app.stopService(new Intent(app, SetupService.class));
                release();
            }
        } catch (Exception e) { // Android 12+: no foreground service started from behind; the wake lock alone then
            Log.w(TAG, "setup: the foreground service: " + e);
        }
    }

    static synchronized void hold(Context app) {
        if (wake == null) {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nina:setup");
            wake.setReferenceCounted(false);
        }
        wake.acquire(WAKE_MS);
    }

    static synchronized void release() {
        if (wake != null && wake.isHeld()) wake.release();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String why = intent != null ? intent.getStringExtra("why") : null;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Her setup", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        int pf = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent back = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), pf);
        Notification n = b.setContentTitle("Nina is setting up")
                .setContentText(why == null || why.isEmpty() ? "her setup" : why)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentIntent(back).setOngoing(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, n);
            Log.i(TAG, "setup: kept running: " + why);
        } catch (Exception e) {
            Log.w(TAG, "setup: startForeground: " + e);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        Log.i(TAG, "setup: no longer kept running");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
