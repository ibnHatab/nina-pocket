package live.fsttm.app;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;
import java.util.TreeMap;

// Near: this phone paired with a place's Nina is that place's owner while it is near her (the maintainer,
// 2026-12-07; nina-live docs/design/near-phone.md). Pairing: the place's QR code or its text,
// nina-pair:1:<place>:<key> (place [a-z0-9-]{1,32}, key 16 bytes, base64url without padding), kept in the app's
// private preferences, never logged or shown again. Paired, BackgroundService advertises the place's rotating code and
// keeps the app running. arm64 only (build.gradle's flavors; arm32 has src-nonear/'s empty one).
final class Near {
    static final String TAG = "fsttm", PREFS = "near";
    static final int ASK = 3; // MainActivity.onRequestPermissionsResult

    static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** The paired places and their keys. */
    static Map<String, byte[]> places(Context c) {
        Map<String, byte[]> out = new TreeMap<>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (!e.getKey().startsWith("place.") || !(e.getValue() instanceof String)) continue;
            try { out.put(e.getKey().substring(6), Base64.decode((String) e.getValue(), Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP)); }
            catch (IllegalArgumentException bad) { /* not a key: left out */ }
        }
        return out;
    }

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    static boolean permitted(Context c) {
        return Build.VERSION.SDK_INT < 31 || c.checkSelfPermission("android.permission.BLUETOOTH_ADVERTISE") == PackageManager.PERMISSION_GRANTED;
    }

    /** For her card: {available, places: [..], state: "off" | "on" | why it is not}. No key is in it. */
    static String status(Context c) {
        try {
            JSONObject o = new JSONObject().put("available", true).put("background", background(c))
                    .put("listen", listen(c)).put("listening", listening(c)).put("wake_word", BackgroundService.wakeWord).put("places", new JSONArray(places(c).keySet()));
            BluetoothAdapter a = adapter(c);
            String state = places(c).isEmpty() ? "off"
                    : a == null ? "this phone has no Bluetooth"
                    : !permitted(c) ? "Nina is not allowed to use Bluetooth: allow \"Nearby devices\" for her in the phone's settings"
                    : !a.isEnabled() ? "Bluetooth is off"
                    : !a.isMultipleAdvertisementSupported() ? "this phone cannot advertise over Bluetooth"
                    : BackgroundService.said != null ? BackgroundService.said : "starting";
            return o.put("state", state).toString();
        } catch (Exception e) { return "{\"available\":true,\"state\":\"" + e.getClass().getSimpleName() + "\"}"; }
    }

    /** pair: the QR's text kept; "" when done, else why not. */
    static String pair(Activity act, String text) {
        String[] p = text == null ? new String[0] : text.trim().split(":");
        if (p.length != 4 || !"nina-pair".equals(p[0])) return "this is not a Nina pairing code";
        if (!"1".equals(p[1])) return "this pairing code is of a newer kind: update Nina Pocket";
        if (!p[2].matches("[a-z0-9-]{1,32}")) return "the place's name in this code is not one";
        byte[] key;
        try { key = Base64.decode(p[3], Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }
        catch (IllegalArgumentException bad) { return "the key in this code is not one"; }
        if (key.length != 16) return "the key in this code is not one";
        prefs(act).edit().putString("place." + p[2], p[3]).putBoolean("background", true).commit(); // paired: she runs in the background, to be heard there
        Log.i(TAG, "near: paired with " + p[2]);
        if (granted(act)) start(act);
        return "";
    }

    static void unpair(Context c, String place) {
        prefs(c).edit().remove("place." + place).commit();
        Log.i(TAG, "near: " + place + " forgotten");
        start(c);
    }

    /** granted: may she advertise (and, Android 13+, show the notification)? Asked once when not. */
    static boolean granted(Activity act) {
        java.util.List<String> ask = new java.util.ArrayList<>();
        if (!permitted(act)) ask.add("android.permission.BLUETOOTH_ADVERTISE");
        if (Build.VERSION.SDK_INT >= 33 && act.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            ask.add("android.permission.POST_NOTIFICATIONS");
        if (ask.isEmpty()) return true;
        boolean ble = !permitted(act);
        if (prefs(act).getBoolean("asked", false) && !ble) return true; // the notification refused once: not asked again
        prefs(act).edit().putBoolean("asked", true).commit();
        act.requestPermissions(ask.toArray(new String[0]), ASK);
        return !ble;
    }

    /** background: running in the background is asked for (her Android card's first switch): the service keeps her
     *  going behind other apps (her words as a notification, this phone the owner's at a paired place); off, Android
     *  may suspend her there. Until it was ever switched: on where a place is paired. */
    static boolean background(Context c) { return prefs(c).getBoolean("background", !places(c).isEmpty()); }
    static void background(Context c, boolean on) { prefs(c).edit().putBoolean("background", on).commit(); start(c); }
    /** listen: listening in the background is asked for (the second switch; it needs the first): her wake word reaches
     *  her behind other apps. Until it was ever switched: as "background" was when that one switch meant both. */
    static boolean listen(Context c) { SharedPreferences p = prefs(c); return p.getBoolean("listen", p.getBoolean("background", false)); }
    static void listen(Context c, boolean on) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean("listen", on);
        if (on) e.putBoolean("background", true);
        e.commit(); start(c);
    }
    /** heard: her mic is on and her screen is hers (MainActivity: in front, or the screen gone off with her in front).
     *  The service then runs with the microphone type, Android 9+ silencing the mic of an app whose screen went off
     *  (the emulator, Android 16: silenced 20 s after): her mic switched on is her listening, the screen on or off (the
     *  maintainer, 2026-12-12). Started while she is in front (Android 14+ allows a microphone service only then). */
    static volatile boolean heard;
    static void heard(Context c, boolean on) {
        if (heard == on) return;
        heard = on;
        start(c);
    }

    /** listening: the mic may stay on with her screen not in front: both asked for, the service on, her wake word in use. */
    static boolean listening(Context c) { return background(c) && listen(c) && BackgroundService.running && BackgroundService.wakeWord; }

    /** start: the service on when running in the background is asked for, off when not; started
     *  again when what it does changed. */
    static void start(Context c) {
        Context app = c.getApplicationContext();
        try {
            if (!background(app) && !heard) { app.stopService(new Intent(app, BackgroundService.class)); return; }
            app.startForegroundService(new Intent(app, BackgroundService.class));
        } catch (Exception e) { Log.w(TAG, "background: the service: " + e); } // Android 12+: not from behind; at her next opening
    }

    /** scan: the place's QR read by the build's scanner (QRScan: Google's in the Play build, the phone's scanner app in
     *  the open one), then paired. */
    static void scan(final Activity act) {
        QRScan.scan(act, new QRScan.Done() {
            public void scanned(String text, String why) { ((MainActivity) act).nearDone(text != null ? pair(act, text) : why); }
        });
    }
}
