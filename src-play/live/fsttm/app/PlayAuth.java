package live.fsttm.app;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
import android.os.Bundle;
import android.util.Log;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.CommonStatusCodes;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import live.fsttm.nina.Nina;

/**
 * PROTOTYPE: Google's sign-in through Google Play services (the arm64 flavor): Android's own account sheet and
 * consent, Nina's Android OAuth client (Google matches it by the package and the signing certificate: no client id
 * or secret here). The Go side asks through the app's actions and is answered through Nina.googleAuthorized:
 *
 *   google.available {}                                 → {"status":"done","available":true|false,"why":"…"}
 *   google.authorize {"id","scopes":[…],"interactive","account"}
 *                                                       → {"status":"started"} at once (or an error), then
 *       Nina.googleAuthorized(id, {"status":"done","access_token","scopes":[…],"account","expires_in"?})
 *                              or (id, {"status":"error","code":"unavailable|consent_required|canceled|failed","error"})
 *   google.clear {"token"}                              → {"status":"done"}: Play services forgets that access token,
 *       so the next google.authorize gets a new one (an expired or refused token)
 *
 * The account (the Pixel, build 58: the account picked on Google's sheet was not the one whose token came back, and
 * no address came with it): an interactive sign-in without an account first shows Android's own account chooser (its
 * "Add account" too), and authorizes the account chosen there (setAccount), never Play services' default one; the
 * answer's "account" is that address. A silent one is always for the account given.
 *
 * An access token only: no refresh token (that needs a server auth code and a Web client's secret). Once the person
 * consented, google.authorize with interactive false answers without any screen: the Go side asks again when its
 * token is near its end. The token is never logged.
 */
final class PlayAuth {
    static final String TAG = "fsttm-google";
    static final int REQUEST = 0x6007; // the consent screen's activity result
    static String pending; // the authorization waiting on the consent screen (one at a time; survives a new Activity)
    static final int PICK = 0x6008; // Android's account chooser's activity result
    static String picking; static JSONArray pickScopes; // the authorization waiting on the account chooser
    static final java.util.Map<String, String> accounts = new java.util.HashMap<String, String>(); // id → the account asked

    final MainActivity activity;

    PlayAuth(MainActivity a) { activity = a; }

    int availability() { return GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity); }

    String act(String kind, JSONObject a) throws Exception {
        switch (kind) {
            case "google.available": {
                int c = availability();
                JSONObject o = new JSONObject().put("status", "done").put("available", c == ConnectionResult.SUCCESS);
                if (c != ConnectionResult.SUCCESS) o.put("why", GoogleApiAvailability.getInstance().getErrorString(c));
                return o.toString();
            }
            case "google.authorize":
                return authorize(a.getString("id"), a.getJSONArray("scopes"), a.optBoolean("interactive", true), a.optString("account", ""));
            case "google.clear": { // off the UI thread (the Go side's): waits for Play services
                Tasks.await(Identity.getAuthorizationClient(activity.getApplicationContext())
                        .clearToken(ClearTokenRequest.builder().setToken(a.getString("token")).build()), 10, TimeUnit.SECONDS);
                return "{\"status\":\"done\"}";
            }
            default:
                return error("failed", "no such action: " + kind).toString();
        }
    }

    String authorize(final String id, JSONArray want, final boolean interactive, String account) throws Exception {
        int c = availability();
        if (c != ConnectionResult.SUCCESS)
            return error("unavailable", "Google Play services: " + GoogleApiAvailability.getInstance().getErrorString(c)).toString();
        List<Scope> scopes = new ArrayList<Scope>();
        for (int i = 0; i < want.length(); i++) scopes.add(new Scope(want.getString(i)));
        if (scopes.isEmpty()) return error("failed", "no scopes asked").toString();
        if (account.isEmpty()) {
            if (!interactive) return error("consent_required", "no account given for a silent authorization").toString();
            pick(id, want); // the person chooses the account first: Android's chooser
            return "{\"status\":\"started\"}";
        }
        synchronized (PlayAuth.class) { accounts.put(id, account); }
        AuthorizationRequest.Builder b = AuthorizationRequest.builder().setRequestedScopes(scopes)
                .setAccount(new Account(account, "com.google")); // that account's token, never another's
        Log.i(TAG, "authorize " + id + ": " + scopes.size() + " scopes" + (interactive ? "" : ", silently"));
        Identity.getAuthorizationClient(activity).authorize(b.build())
                .addOnSuccessListener(r -> authorized(id, r, interactive))
                .addOnFailureListener(e -> done(id, failure(e)));
        return "{\"status\":\"started\"}";
    }

    // pick: Android's account chooser (every Google account on the device, and "Add account"); its answer goes on
    // with that account (onActivityResult)
    void pick(final String id, final JSONArray want) {
        synchronized (PlayAuth.class) {
            if (picking != null) done(picking, error("canceled", "a newer sign-in replaced it"));
            picking = id; pickScopes = want;
        }
        activity.runOnUiThread(new Runnable() { public void run() {
            try {
                Intent i = AccountManager.newChooseAccountIntent(null, null, new String[]{"com.google"}, null, null, null, null);
                activity.startActivityForResult(i, PICK);
                Log.i(TAG, "authorize " + id + ": the account chooser");
            } catch (RuntimeException e) {
                synchronized (PlayAuth.class) { if (id.equals(picking)) picking = null; }
                done(id, error("failed", "Android's account chooser did not open: " + e));
            }
        }});
    }

    // authorized: Play services' answer; a consent the person has not given yet is a screen of Google's (interactive)
    void authorized(String id, AuthorizationResult r, boolean interactive) {
        if (!r.hasResolution()) { done(id, granted(id, r)); return; }
        if (!interactive) { done(id, error("consent_required", "Google asks the person's consent on the screen")); return; }
        synchronized (PlayAuth.class) {
            if (pending != null) done(pending, error("canceled", "a newer sign-in replaced it"));
            pending = id;
        }
        try {
            activity.startIntentSenderForResult(r.getPendingIntent().getIntentSender(), REQUEST, null, 0, 0, 0);
        } catch (IntentSender.SendIntentException | RuntimeException e) {
            synchronized (PlayAuth.class) { if (id.equals(pending)) pending = null; }
            done(id, error("failed", "Google's consent screen did not open: " + e));
        }
    }

    /** The consent screen's result (MainActivity.onActivityResult). */
    boolean onActivityResult(int request, int result, Intent data) {
        if (request == PICK) {
            String id; JSONArray want;
            synchronized (PlayAuth.class) { id = picking; want = pickScopes; picking = null; pickScopes = null; }
            if (id == null) return true;
            String name = data == null ? null : data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
            if (result != Activity.RESULT_OK || name == null || name.isEmpty()) { done(id, error("canceled", "no account chosen")); return true; }
            try {
                String r = authorize(id, want, true, name);
                if (r.contains("\"status\":\"error\"")) done(id, new JSONObject(r));
            } catch (Exception e) {
                done(id, error("failed", e.toString()));
            }
            return true;
        }
        if (request != REQUEST) return false;
        String id;
        synchronized (PlayAuth.class) { id = pending; pending = null; }
        if (id == null) return true;
        if (data == null) { done(id, error("canceled", "the consent screen was closed")); return true; }
        // not OK with a result: Google's refusal, not the person's (the maintainer's Pixel, 2026-12-09: a debug build's
        // key not registered for Nina's Android client, UNREGISTERED_ON_API_CONSOLE): read as the failure it is, so her
        // setup takes the browser's sign-in instead of stopping as if the person had closed the screen
        try {
            AuthorizationResult r = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data);
            if (result != Activity.RESULT_OK) { done(id, error("canceled", "the consent screen was closed")); return true; }
            done(id, granted(id, r));
        } catch (ApiException e) {
            done(id, failure(e));
        }
        return true;
    }

    JSONObject granted(AuthorizationResult r) { return granted(null, r); }

    JSONObject granted(String id, AuthorizationResult r) {
        try {
            if (r.getAccessToken() == null) return error("failed", "Google gave no access token");
            JSONObject o = new JSONObject().put("status", "done").put("access_token", r.getAccessToken())
                    .put("scopes", new JSONArray(r.getGrantedScopes()));
            String asked;
            synchronized (PlayAuth.class) { asked = id == null ? null : accounts.remove(id); }
            if (asked != null) o.put("account", asked); // the account authorized (setAccount); the Go side checks the token's
            GoogleSignInAccount g = r.toGoogleSignInAccount(); // the account's address: with the email scope
            if (g != null && g.getEmail() != null) o.put("account", g.getEmail());
            Bundle p = r.getTokenResponseParams();
            if (p != null && p.get("expires_in") != null) o.put("expires_in", String.valueOf(p.get("expires_in")));
            return o;
        } catch (Exception e) {
            return error("failed", e.toString());
        }
    }

    JSONObject failure(Exception e) {
        if (e instanceof ApiException) {
            int s = ((ApiException) e).getStatusCode();
            if (s == CommonStatusCodes.CANCELED) return error("canceled", "Google: canceled");
            return error("failed", "Google: " + CommonStatusCodes.getStatusCodeString(s) + " (" + s + "): " + e.getMessage());
        }
        return error("failed", e.toString());
    }

    static JSONObject error(String code, String msg) {
        try { return new JSONObject().put("status", "error").put("code", code).put("error", msg); }
        catch (Exception impossible) { return new JSONObject(); }
    }

    // done: the answer to the Go side (Nina's package), never with the token in the log
    static void done(String id, JSONObject result) {
        synchronized (PlayAuth.class) { accounts.remove(id); }
        Log.i(TAG, "authorize " + id + ": " + result.optString("status") + (result.has("code") ? " " + result.optString("code") + ": " + result.optString("error") : ""));
        try { Nina.googleAuthorized(id, result.toString()); } catch (Throwable t) { Log.w(TAG, "googleAuthorized", t); }
    }
}
