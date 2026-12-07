package live.fsttm.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

// NearService: while a place is paired, a foreground service (connectedDevice) that
//  - advertises each place's code over Bluetooth LE (nina-live docs/design/near-phone.md): legacy, not connectable,
//    low power, medium TX, service data under the UUID below = the first 8 bytes of
//    HMAC-SHA256(key, "nina-near:1:" + place + ":" + window), window = Unix seconds / 300; started again at each
//    window's turn;
//  - keeps the app running, its notification saying which place; her spoken words go there while her screen is not
//    in front (her panel's events: reply_done).
public class NearService extends Service {
    static final String TAG = "fsttm", CHANNEL = "near";
    static final int ID = 8;
    static final ParcelUuid UUID = ParcelUuid.fromString("2d07c32c-f665-4345-aae8-1494b8abeaf2");
    static final long WINDOW = 300;
    static volatile String said; // for her card: "on", or why not

    final Handler h = new Handler();
    final List<AdvertiseCallback> ads = new ArrayList<>();
    Thread words;
    volatile boolean over;
    String places = "";

    static byte[] code(byte[] key, String place, long window) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        byte[] full = m.doFinal(("nina-near:1:" + place + ":" + window).getBytes("UTF-8"));
        return java.util.Arrays.copyOf(full, 8);
    }

    final Runnable turn = new Runnable() { public void run() { advertise(); } };

    void stopAds(BluetoothLeAdvertiser adv) {
        if (adv != null) for (AdvertiseCallback cb : ads) { try { adv.stopAdvertising(cb); } catch (Exception ignored) { } }
        ads.clear();
    }

    void advertise() {
        h.removeCallbacks(turn);
        if (over) return;
        long now = System.currentTimeMillis() / 1000;
        h.postDelayed(turn, ((now / WINDOW + 1) * WINDOW - now) * 1000 + 500); // the next window's turn
        BluetoothAdapter a = Near.adapter(this);
        BluetoothLeAdvertiser adv = a == null || !a.isEnabled() ? null : a.getBluetoothLeAdvertiser();
        try { stopAds(adv); } catch (SecurityException ignored) { ads.clear(); }
        if (adv == null || !Near.permitted(this) || !a.isMultipleAdvertisementSupported()) { said = null; return; } // Near.status says which
        AdvertiseSettings set = new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).setConnectable(false).setTimeout(0).build();
        for (final Map.Entry<String, byte[]> p : Near.places(this).entrySet()) {
            try {
                AdvertiseData d = new AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false)
                        .addServiceData(UUID, code(p.getValue(), p.getKey(), now / WINDOW)).build();
                AdvertiseCallback cb = new AdvertiseCallback() {
                    @Override public void onStartSuccess(AdvertiseSettings s) { said = "on"; }
                    @Override public void onStartFailure(int err) { said = "the phone refused to advertise (" + err + ")"; Log.w(TAG, "near: " + p.getKey() + ": advertise failed " + err); }
                };
                adv.startAdvertising(set, d, cb);
                ads.add(cb);
            } catch (Exception e) { said = "advertising: " + e.getClass().getSimpleName(); Log.w(TAG, "near: " + p.getKey() + ": " + e); }
        }
    }

    Notification note(String text) {
        Notification.Builder b = new Notification.Builder(this, CHANNEL);
        PendingIntent back = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        return b.setContentTitle(text == null ? "Nina" : "Nina said")
                .setContentText(text == null ? "This phone is the owner's at " + places : text)
                .setStyle(text == null ? null : new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.stat_notify_chat).setContentIntent(back).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        places = android.text.TextUtils.join(", ", Near.places(this).keySet());
        if (places.isEmpty()) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "The owner's phone, and her words", NotificationManager.IMPORTANCE_LOW));
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(ID, note(null));
        } catch (Exception e) { Log.w(TAG, "near: startForeground: " + e); stopSelf(); return START_NOT_STICKY; }
        Log.i(TAG, "near: the owner's phone at " + places);
        advertise();
        if (words == null) { words = new Thread(new Runnable() { public void run() { listen(); } }, "near-words"); words.start(); }
        return START_STICKY;
    }

    /** Her panel's events, for as long as the service runs: what she said goes to the notification while her screen is
     *  not in front; in front again, the notification is the plain one. */
    void listen() {
        boolean plain = true;
        while (!over) {
            String panel = MainActivity.dndPanel;
            if (panel == null) { nap(2000); continue; }
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(panel + "/api/events").openConnection();
                c.setConnectTimeout(3000); c.setReadTimeout(60000);
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                String line;
                while (!over && (line = r.readLine()) != null) {
                    if (MainActivity.front && !plain) { show(null); plain = true; }
                    if (!line.startsWith("data: {") || !line.contains("\"reply_done\"")) continue;
                    JSONObject e = new JSONObject(line.substring(6));
                    String text = e.optString("said", "").trim();
                    if (!"reply_done".equals(e.optString("ev")) || text.isEmpty() || MainActivity.front) continue;
                    show(text); plain = false;
                }
                c.disconnect();
            } catch (java.net.SocketTimeoutException quiet) { /* nothing said for a minute: again */
            } catch (Exception e) { nap(3000); }
        }
    }

    void show(String text) {
        try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(ID, note(text)); } catch (Exception e) { Log.w(TAG, "near: notify: " + e); }
    }

    static void nap(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    @Override public void onDestroy() {
        over = true; said = null;
        h.removeCallbacks(turn);
        try { BluetoothAdapter a = Near.adapter(this); stopAds(a == null ? null : a.getBluetoothLeAdvertiser()); } catch (Exception ignored) { }
        if (words != null) words.interrupt();
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "near: off");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
