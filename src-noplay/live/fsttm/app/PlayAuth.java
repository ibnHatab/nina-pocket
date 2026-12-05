package live.fsttm.app;

import android.content.Intent;
import org.json.JSONObject;

/** PlayAuth without Google Play services (the arm32 flavor, the legacy build): never available, so her Google setup
 *  signs in through the browser (the loopback flow). The arm64 flavor's is in src-play/. */
final class PlayAuth {
    PlayAuth(MainActivity a) {}

    /** The app's google.* actions: none here. */
    String act(String kind, JSONObject a) throws Exception {
        if ("google.available".equals(kind)) return "{\"status\":\"done\",\"available\":false,\"why\":\"no Google Play services in this build\"}";
        return "{\"status\":\"error\",\"code\":\"unavailable\",\"error\":\"no Google Play services in this build\"}";
    }

    boolean onActivityResult(int request, int result, Intent data) { return false; }
}
