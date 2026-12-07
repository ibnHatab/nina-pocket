package live.fsttm.app;

import android.app.Activity;
import android.content.Intent;

/** QRScan (the Play build): a QR code read by Google's code scanner (its own screen, no camera permission of ours). */
final class QRScan {
    interface Done { void scanned(String text, String why); }

    static void scan(Activity act, final Done done) {
        try {
            com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(act,
                    new com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build())
                    .startScan()
                    .addOnSuccessListener(new com.google.android.gms.tasks.OnSuccessListener<com.google.mlkit.vision.barcode.common.Barcode>() {
                        public void onSuccess(com.google.mlkit.vision.barcode.common.Barcode b) { done.scanned(b.getRawValue(), null); }
                    })
                    .addOnCanceledListener(new com.google.android.gms.tasks.OnCanceledListener() {
                        public void onCanceled() { done.scanned(null, "not scanned"); }
                    })
                    .addOnFailureListener(new com.google.android.gms.tasks.OnFailureListener() {
                        public void onFailure(Exception e) { done.scanned(null, "the scanner did not open (" + e.getMessage() + "): paste the code's text instead"); }
                    });
        } catch (Throwable e) { done.scanned(null, "no scanner on this phone: paste the code's text instead"); }
    }

    /** onResult: Google's scanner answers by its listeners, never here. */
    static boolean onResult(int request, int result, Intent data) { return false; }
}
