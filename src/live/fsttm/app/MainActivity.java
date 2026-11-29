package live.fsttm.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.provider.AlarmClock;
import org.json.JSONObject;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import live.fsttm.mobile.Mobile;
import live.fsttm.mobile.Device;
import live.fsttm.mobile.Speaker;

/** The voice's page in a WebView; the mic goes to Go while the app is in front, Go's PCM to the speaker. */
public class MainActivity extends Activity implements Speaker, Device {
    static final String TAG = "fsttm";
    static final int RATE = 16000;
    static final int VOICE_RATE = 24000;
    WebView web;
    volatile boolean listening;
    Thread mic;
    AudioTrack voice; // her speech, streamed
    android.speech.tts.TextToSpeech tts; boolean ttsReady; // the device's own voice: her setup's narration (no Gemini key yet)
    SharedPreferences prefs; // the person's mic and voice switches (her card's buttons), kept across restarts
    volatile boolean micOn = true, voiceOn = true;

    /** Her card's mic and voice buttons, in the page as window.NinaApp. */
    public class NinaApp {
        // say: a line in the device's own voice (Android's text-to-speech): her guided setup's narration, which a
        // first setup cannot give her Gemini voice (no key yet); a new line cuts the last. hush: stops it.
        @JavascriptInterface public boolean say(final String text) {
            if (!ttsReady || text == null || text.trim().isEmpty()) return false;
            runOnUiThread(new Runnable() { public void run() {
                tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "nina-setup");
            }});
            return true;
        }
        @JavascriptInterface public void hush() { if (tts != null) tts.stop(); }
        // open: a web page in the system browser (Google's sign-in: its redirect comes back to her panel on
        // 127.0.0.1); only http and https
        @JavascriptInterface public void open(final String url) {
            if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return;
            runOnUiThread(new Runnable() { public void run() {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (Exception e) { Log.w("fsttm", "open: " + e); }
            }});
        }
        @JavascriptInterface public boolean get(String name) {
            if ("radio".equals(name)) return radio != null; // playing or buffering: her card shows a stop button
            return "mic".equals(name) ? micOn : "voice".equals(name) && voiceOn;
        }
        @JavascriptInterface public void set(final String name, final boolean on) {
            runOnUiThread(new Runnable() { public void run() {
                if ("mic".equals(name)) {
                    micOn = on;
                    if (on) startMic(); else { listening = false; Mobile.listen(false); }
                } else if ("radio".equals(name)) {
                    if (!on) stopRadio("her card");
                    return; // not a saved switch
                } else if ("voice".equals(name)) {
                    voiceOn = on;
                    if (!on) cut();
                }
                prefs.edit().putBoolean(name, on).commit(); // at once: a kill right after a tap lost an apply()
            }});
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        startTTS();
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        prefs = getSharedPreferences("switches", MODE_PRIVATE);
        micOn = prefs.getBoolean("mic", true);
        voiceOn = prefs.getBoolean("voice", true);
        web.addJavascriptInterface(new NinaApp(), "NinaApp");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                Log.w(TAG, "the WebView's renderer is gone: a new WebView");
                runOnUiThread(new Runnable() { public void run() { recreate(); }});
                return true; // handled: the app lives on
            }
        });
        WebView.setWebContentsDebuggingEnabled(true); // chrome://inspect over adb (proof stage)
        web.setWebChromeClient(new WebChromeClient() { // the page's console in logcat (tag fsttm-web)
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i("fsttm-web", m.message() + " (" + m.sourceId() + ":" + m.lineNumber() + ")");
                return true;
            }
        });
        setContentView(web);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON // she is on screen while in front
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED     // her tablet: over a swipe lock screen
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        int vmin = AudioTrack.getMinBufferSize(VOICE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        // her voice as a call's voice (2026-11-29, the Pixel: the mic heard her, garbled, as the person's words): the
        // platform's echo canceller subtracts what plays on the call path; a short buffer, so her end is her end
        voice = new AudioTrack(new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(VOICE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
                Math.max(vmin * 2, VOICE_RATE / 5), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
        voice.play();
        Mobile.setDevice(this);
        web.loadData("<body style='background:#14100e;color:#e9ddd3;font:18px sans-serif;display:flex;align-items:center;justify-content:center;height:90vh'>Preparing Nina…</body>", "text/html", "utf-8");
        new Thread(new Runnable() { public void run() {
            installAssets(); // her files from the APK, on the first start and after an update
            runOnUiThread(new Runnable() { public void run() { startGo(); }});
        }}, "assets").start();
    }

    void startGo() {
        final String start;
        try {
            start = Mobile.start(getFilesDir().getPath(), java.util.TimeZone.getDefault().getID(), this);
        } catch (Exception e) {
            Log.e(TAG, "start", e);
            web.loadData("<h3>Go side did not start: " + e + "</h3>", "text/html", "utf-8");
            return;
        }
        // straight to her screen once she runs; the start page (her keys, the reason) only when she cannot
        final android.os.Handler h = new android.os.Handler(getMainLooper());
        h.post(new Runnable() { public void run() {
            if (web == null) return; // this Activity is over
            String s = Mobile.status();
            if ("running".equals(s)) web.loadUrl(Mobile.panel());
            else if (s.startsWith("error") || s.equals("stopped") || s.equals("no persona")) web.loadUrl(start);
            else h.postDelayed(this, 300);
        }});
    }

    /** The APK's assets (catalog, nina, nina-ui: her rules, character, config and face) copied into the
     *  app's files when this build's are not there yet; the keys (.config) are never touched. */
    static final Object ASSETS = new Object(); // one install of her files at a time (two Activities created at once had raced)
    void installAssets() {
        synchronized (ASSETS) { installAssetsLocked(); }
    }
    void installAssetsLocked() {
        try {
            long stamp = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            SharedPreferences sp = getSharedPreferences("assets", MODE_PRIVATE);
            if (sp.getLong("stamp", 0) == stamp) return;
            for (String top : new String[]{"catalog", "nina", "nina-ui", "plugins"}) {
                // copied beside it, then swapped in: the folder is never missing while Nina may read it
                java.io.File dst = new java.io.File(getFilesDir(), top), tmp = new java.io.File(getFilesDir(), top + ".new"),
                        old = new java.io.File(getFilesDir(), top + ".old");
                deleteTree(tmp); deleteTree(old);
                copyAsset(top, tmp);
                if (dst.exists() && !dst.renameTo(old)) throw new java.io.IOException("cannot move " + dst + " aside");
                if (!tmp.renameTo(dst)) throw new java.io.IOException("cannot put " + tmp + " in place");
                deleteTree(old);
            }
            sp.edit().putLong("stamp", stamp).commit();
            Log.i(TAG, "assets installed");
        } catch (Exception e) {
            Log.e(TAG, "assets", e);
        }
    }

    void copyAsset(String path, java.io.File dst) throws java.io.IOException {
        String[] kids = getAssets().list(path);
        if (kids != null && kids.length > 0) { // a directory
            dst.mkdirs();
            for (String k : kids) copyAsset(path + "/" + k, new java.io.File(dst, k));
            return;
        }
        java.io.InputStream in;
        try { in = getAssets().open(path); } catch (java.io.IOException empty) { dst.mkdirs(); return; } // an empty directory
        java.io.OutputStream out = new java.io.FileOutputStream(dst);
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        in.close();
        out.close();
    }

    static void deleteTree(java.io.File f) {
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) deleteTree(k);
        f.delete();
    }

    @Override protected void onResume() {
        super.onResume();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        startMic();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) startMic();
    }

    @Override protected void onPause() {
        super.onPause();
        listening = false; // the mic is off whenever she is not in front
        Mobile.listen(false);
    }

    void startMic() {
        if (listening || !micOn) return;
        listening = true;
        Mobile.listen(true);
        mic = new Thread(new Runnable() { public void run() {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            // VOICE_COMMUNICATION: the platform's echo cancelling and noise suppression
            AudioRecord ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
            callMode(true);
            // the echo canceller and noise suppressor on this recording, where the device has them (the source asks for
            // them; some devices only apply them when attached)
            android.media.audiofx.AcousticEchoCanceler aec = null;
            android.media.audiofx.NoiseSuppressor ns = null;
            try {
                if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                    aec = android.media.audiofx.AcousticEchoCanceler.create(ar.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
                if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                    ns = android.media.audiofx.NoiseSuppressor.create(ar.getAudioSessionId());
                    if (ns != null) ns.setEnabled(true);
                }
            } catch (Exception e) { Log.w(TAG, "echo canceller", e); }
            Log.i(TAG, "mic: echo canceller " + (aec != null && aec.getEnabled() ? "on" : "none") + ", noise suppressor " + (ns != null && ns.getEnabled() ? "on" : "none"));
            byte[] buf = new byte[RATE / 50 * 2]; // 20 ms
            ar.startRecording();
            while (listening) {
                int n = ar.read(buf, 0, buf.length);
                if (n > 0) Mobile.mic(n == buf.length ? buf : java.util.Arrays.copyOf(buf, n));
            }
            ar.stop();
            if (aec != null) aec.release();
            if (ns != null) ns.release();
            ar.release();
            callMode(false);
        }}, "mic");
        mic.start();
    }

    /** callMode: while the mic is on, the device in a call's mode with its speaker, so its echo canceller works on her voice. */
    void callMode(boolean on) {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            am.setMode(on ? AudioManager.MODE_IN_COMMUNICATION : AudioManager.MODE_NORMAL);
            am.setSpeakerphoneOn(on);
        } catch (Exception e) { Log.w(TAG, "call mode", e); }
    }

    /** Speaker: Go's PCM (s16le mono, 16 kHz) to an AudioTrack. */
    @Override public void play(byte[] pcm) {
        AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(pcm.length, 4096), AudioTrack.MODE_STATIC);
        t.write(pcm, 0, pcm.length);
        t.play();
        try { Thread.sleep(pcm.length * 1000L / (RATE * 2) + 100); } catch (InterruptedException ignored) {}
        t.release();
    }

    /** Speaker: her voice as it streams (s16le mono, 24 kHz); Go paces it in real time. */
    @Override public void voice(byte[] pcm) {
        if (!voiceOn || voice == null) return; // switched off on her card, or this Activity is over
        duck();
        try { voice.write(pcm, 0, pcm.length); } catch (IllegalStateException released) { /* the Activity ended meanwhile */ }
    }

    /** Speaker: she was interrupted: what the track holds is dropped. */
    @Override public void cut() {
        if (voice == null) return;
        try { voice.pause(); voice.flush(); voice.play(); } catch (IllegalStateException released) { /* the Activity ended meanwhile */ }
    }

    // ---- Device: the actions the persona may ask for (a fixed list: no other intent) ----

    MediaPlayer radio;
    int radioGen; // each play or stop: a stream that becomes ready after a newer one is dropped
    float radioVolume = 0.6f;
    long duckedUntil;
    static final float DUCK = 0.25f; // the radio under her voice

    @Override public String act(String kind, String args) {
        try {
            final JSONObject a = new JSONObject(args == null || args.isEmpty() ? "{}" : args);
            switch (kind) {
                case "radio.play": {
                    final String url = a.getString("url");
                    if (a.has("volume")) radioVolume = (float) a.getDouble("volume");
                    runOnUiThread(new Runnable() { public void run() { playRadio(url); }});
                    return ok("starting");
                }
                case "radio.stop":
                    runOnUiThread(new Runnable() { public void run() { stopRadio("radio.stop (her tool)"); }});
                    return ok("stopped");
                case "radio.volume":
                    radioVolume = (float) Math.max(0, Math.min(1, a.getDouble("volume")));
                    runOnUiThread(new Runnable() { public void run() { if (radio != null) radio.setVolume(radioVolume, radioVolume); }});
                    return ok("volume");
                case "intent.open": // the Android plugin's intents tool (nina-live mobile/android.go): only opens things
                    return openIntent(a);
                case "alarm.set": {
                    Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                            .putExtra(AlarmClock.EXTRA_HOUR, a.getInt("hour"))
                            .putExtra(AlarmClock.EXTRA_MINUTES, a.getInt("minute"))
                            .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Nina"))
                            .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                    return launch(i, "alarm set");
                }
                case "timer.set": {
                    Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                            .putExtra(AlarmClock.EXTRA_LENGTH, a.getInt("seconds"))
                            .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Nina"))
                            .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                    return launch(i, "timer set");
                }
                case "alarms.show":
                    return launch(new Intent(AlarmClock.ACTION_SHOW_ALARMS), "shown");
                case "app.restart": { // her setup wrote what she reads at her start: the app starts again (Restarter, from the front)
                    final Intent i = new Intent(getApplicationContext(), Restarter.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("pid", android.os.Process.myPid());
                    Log.i("fsttm", "restarting: through the restarter");
                    runOnUiThread(new Runnable() { public void run() { startActivity(i); } });
                    return "{\"status\":\"done\"}";
                }
                default:
                    return err("no such action: " + kind);
            }
        } catch (Exception e) {
            return err(e.toString());
        }
    }

    // openIntent: one of the Android plugin's intents as an Android intent that only opens something: the person
    // finishes the act in the app that opens (a number dialled, not called; a message composed, not sent).
    String openIntent(JSONObject a) throws Exception {
        String kind = a.optString("intent");
        android.net.Uri u;
        Intent i;
        switch (kind) {
            case "open_url": {
                String url = a.optString("url").trim();
                if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
                return opened(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)), "the page " + url);
            }
            case "web_search": {
                String q = a.optString("query");
                i = new Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q);
                String r = opened(i, "a web search for " + q);
                if (!r.contains("\"error\"")) return r;
                return opened(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/search?q=" + android.net.Uri.encode(q))), "a web search for " + q);
            }
            case "dial":
                return opened(new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + android.net.Uri.encode(a.optString("number")))), "the dialer with " + a.optString("number"));
            case "sms":
                i = new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:" + android.net.Uri.encode(a.optString("number")))).putExtra("sms_body", a.optString("text"));
                return opened(i, "a text message to " + a.optString("number") + ", ready to send");
            case "email":
                u = android.net.Uri.parse("mailto:" + android.net.Uri.encode(a.optString("to")) + "?subject=" + android.net.Uri.encode(a.optString("subject")) + "&body=" + android.net.Uri.encode(a.optString("text")));
                return opened(new Intent(Intent.ACTION_SENDTO, u), "an email to " + a.optString("to") + ", ready to send");
            case "map":
                return opened(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(a.optString("query")))), "the map at " + a.optString("query"));
            case "navigate": {
                String d = a.optString("destination");
                String r = opened(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("google.navigation:q=" + android.net.Uri.encode(d))), "directions to " + d);
                if (!r.contains("\"error\"")) return r;
                return opened(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(d))), "the map at " + d);
            }
            case "share":
                i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.optString("text"));
                return opened(Intent.createChooser(i, "Share"), "the share sheet");
            case "open_app": {
                String want = a.optString("name").trim().toLowerCase(java.util.Locale.ROOT);
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                android.content.pm.PackageManager pm = getPackageManager();
                for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(main, 0)) {
                    String label = String.valueOf(r.loadLabel(pm));
                    if (!want.isEmpty() && label.toLowerCase(java.util.Locale.ROOT).contains(want)) {
                        Intent l = pm.getLaunchIntentForPackage(r.activityInfo.packageName);
                        if (l != null) return opened(l, label);
                    }
                }
                return err("no app named " + a.optString("name") + " on this device");
            }
            case "play_search":
                i = new Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(android.app.SearchManager.QUERY, a.optString("query"));
                return opened(i, "music for " + a.optString("query"));
            case "clock_alarm":
                i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hour")).putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minute"))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Nina"));
                return opened(i, String.format(java.util.Locale.ROOT, "the Clock app's alarm for %02d:%02d", a.optInt("hour"), a.optInt("minute")));
            case "clock_timer":
                i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, (int) Math.round(a.optDouble("minutes", 0) * 60))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "Nina"));
                return opened(i, "the Clock app's timer");
            case "show_alarms":
                return opened(new Intent(AlarmClock.ACTION_SHOW_ALARMS), "the alarms");
            case "settings": {
                String w = a.optString("which");
                String act = "wifi".equals(w) ? android.provider.Settings.ACTION_WIFI_SETTINGS
                        : "bluetooth".equals(w) ? android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
                        : "sound".equals(w) ? android.provider.Settings.ACTION_SOUND_SETTINGS
                        : "display".equals(w) ? android.provider.Settings.ACTION_DISPLAY_SETTINGS
                        : "apps".equals(w) ? android.provider.Settings.ACTION_APPLICATION_SETTINGS
                        : "battery".equals(w) ? Intent.ACTION_POWER_USAGE_SUMMARY : android.provider.Settings.ACTION_SETTINGS;
                return opened(new Intent(act), "the " + (w.isEmpty() ? "" : w + " ") + "settings");
            }
            default:
                return err("no such intent: " + kind);
        }
    }

    // opened: the intent started (no app handles it: said so); the result names what opened
    String opened(final Intent i, final String what) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final String[] failed = {null};
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        runOnUiThread(new Runnable() { public void run() {
            try { startActivity(i); } catch (Exception e) { failed[0] = e.toString(); } // no app handles it: said, not a crash
            done.countDown();
        }});
        try { done.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { /* the answer as it stands */ }
        if (failed[0] != null) {
            Log.w(TAG, "intent " + what + ": " + failed[0]);
            return err("no app on this device opens " + what);
        }
        return "{\"status\":\"done\",\"opened\":" + JSONObject.quote(what) + "}";
    }

    String launch(Intent i, String what) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (i.resolveActivity(getPackageManager()) == null) return err("no app on this device does that");
        startActivity(i);
        return ok(what);
    }

    void playRadio(String url) {
        stopRadio("a new station");
        final int gen = ++radioGen;
        radio = new MediaPlayer();
        try {
            radio.setAudioAttributes(new android.media.AudioAttributes.Builder() // music (not the deprecated stream type)
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build());
            radio.setDataSource(url);
            radio.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) {
                    if (gen != radioGen || mp != radio) { try { mp.release(); } catch (Exception ignored) {} return; } // stopped while buffering
                    mp.setVolume(radioVolume, radioVolume); mp.start(); radioStarted = true; Log.i(TAG, "radio playing"); }});
            radio.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer mp, int what, int extra) { Log.w(TAG, "radio error " + what + "/" + extra); stopRadio("player error " + what + "/" + extra); return true; }});
            radio.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "radio", e);
            stopRadio("could not open " + e);
        }
    }

    boolean radioStarted; // prepared and started: stop() is legal only then (a stop while it loads: error -38 on the Pixel)

    void stopRadio(String why) {
        radioGen++;
        if (radio != null) {
            Log.i(TAG, "radio stop: " + why + (radioStarted ? "" : " (while loading)"));
            if (radioStarted) try { radio.stop(); } catch (Exception ignored) {}
            try { radio.release(); } catch (Exception ignored) {}
            radio = null;
        }
        radioStarted = false;
    }

    /** Her voice over the radio: the radio down while she speaks, up 800 ms after her last word. */
    void duck() {
        final MediaPlayer r = radio;
        if (r == null) return;
        boolean was = System.currentTimeMillis() < duckedUntil;
        duckedUntil = System.currentTimeMillis() + 800;
        if (was) return;
        try { r.setVolume(radioVolume * DUCK, radioVolume * DUCK); } catch (Exception ignored) {}
        final android.os.Handler h = new android.os.Handler(getMainLooper());
        h.postDelayed(new Runnable() { public void run() {
            if (System.currentTimeMillis() < duckedUntil) { h.postDelayed(this, 200); return; }
            if (radio == r) try { r.setVolume(radioVolume, radioVolume); } catch (Exception ignored) {}
        }}, 900);
    }

    static String ok(String status) { return "{\"status\":\"" + status + "\"}"; }
    static String err(String msg) { return JSONObject.quote(msg).isEmpty() ? "{}" : "{\"status\":\"error\",\"error\":" + JSONObject.quote(msg) + "}"; }

    void startTTS() {
        tts = new android.speech.tts.TextToSpeech(getApplicationContext(), new android.speech.tts.TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                if (status != android.speech.tts.TextToSpeech.SUCCESS) { Log.w("fsttm", "tts: not available (" + status + ")"); return; }
                int r = tts.setLanguage(java.util.Locale.US);
                ttsReady = r != android.speech.tts.TextToSpeech.LANG_MISSING_DATA && r != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED;
                Log.i("fsttm", "tts: " + (ttsReady ? "ready" : "no English voice"));
            }
        });
    }

    @Override protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; ttsReady = false; }
        // the Activity only: Nina (the Go side) runs as long as the process; a new Activity finds her
        // running and opens her screen (each new one had started her again, the old WebViews kept)
        listening = false;
        Mobile.listen(false);
        stopRadio("the Activity ended");
        AudioTrack v = voice; voice = null; if (v != null) v.release();
        if (web != null) { ((android.view.ViewGroup) web.getParent()).removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }
}
