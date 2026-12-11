package live.fsttm.app;

import android.app.Activity;
import android.content.Context;

// Near, left out (arm32: the Fire 7 and other small devices; build.gradle's flavors): no pairing with a place, no
// Bluetooth, no background service, no listening in the background. Her card does not offer it (status: available false). The whole of it: src-near/.
final class Near {
    static String status(Context c) { return "{\"available\":false}"; }
    static String pair(Activity a, String text) { return "not in this build"; }
    static void scan(Activity a) { }
    static void unpair(Context c, String place) { }
    static void start(Context c) { }
    static void granted(Activity a) { }
    static boolean background(Context c) { return false; }
    static void background(Context c, boolean on) { }
    static void listen(Context c, boolean on) { }
    static boolean listening(Context c) { return false; }
    static void heard(Context c, boolean on) { } // Android 7: the mic of a screen gone off is not silenced
}
