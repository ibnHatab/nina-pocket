package live.fsttm.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;

/** QRScan (the open build: no Google Play services): a QR code read by the phone's own scanner app through the common
 *  scan intent (Binary Eye, SecScanQR and other open scanners answer it); none installed: the text is pasted instead. */
final class QRScan {
    interface Done { void scanned(String text, String why); }

    static final int REQUEST = 4711;
    static Done pending;

    static void scan(Activity act, Done done) {
        Intent i = new Intent("com.google.zxing.client.android.SCAN");
        i.putExtra("SCAN_FORMATS", "QR_CODE");
        i.putExtra("SCAN_MODE", "QR_CODE_MODE");
        try {
            pending = done;
            act.startActivityForResult(i, REQUEST);
        } catch (ActivityNotFoundException e) {
            pending = null;
            done.scanned(null, "no QR scanner app on this phone (Binary Eye, for one): paste the code's text instead");
        }
    }

    /** onResult: the scanner app's answer (true: it was its). */
    static boolean onResult(int request, int result, Intent data) {
        if (request != REQUEST) return false;
        Done done = pending;
        pending = null;
        if (done == null) return true;
        String text = result == Activity.RESULT_OK && data != null ? data.getStringExtra("SCAN_RESULT") : null;
        done.scanned(text, text == null ? "not scanned" : null);
        return true;
    }
}
