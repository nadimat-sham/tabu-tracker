package app.tabu.daily;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONException;

/** Shows the app's single page, keeps its saved data on the phone, and passes its alerts to Alerts. */
public class MainActivity extends Activity {
    private static final String PAGE = "file:///android_asset/index.html";
    private static MainActivity open;
    private WebView web;

    /** Tell the page that something changed outside it. */
    static void poke() {
        MainActivity main = open;
        if (main != null) main.runOnUiThread(() -> main.web.evaluateJavascript("window.tabu && tabu.refresh()", null));
    }

    /** What the page can call as window.phone. */
    class Phone {
        private final Context context = getApplicationContext();
        private final SharedPreferences saved = getSharedPreferences("saved", MODE_PRIVATE);

        @JavascriptInterface
        public String load() { return saved.getString("tabu", null); }

        @JavascriptInterface
        public boolean save(String value) { return saved.edit().putString("tabu", value).commit(); }

        @JavascriptInterface
        public void setAlerts(String json) throws JSONException { Alerts.replaceAll(context, json); }

        @JavascriptInterface
        public void clearAlert(String id) throws JSONException { Alerts.clear(context, id); }

        @JavascriptInterface
        public String takeInbox() { return Alerts.takeInbox(context); }

        /** "" when alerts can work, or what is blocked: "notifications", "exact" or "screen". */
        @JavascriptInterface
        public String blocked() {
            if (!Alerts.manager(context).areNotificationsEnabled()) return "notifications";
            if (!Alerts.canBeExact(context)) return "exact";
            return Build.VERSION.SDK_INT >= 34 && !Alerts.manager(context).canUseFullScreenIntent() ? "screen" : "";
        }

        @JavascriptInterface
        public boolean mayRecord() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

        @JavascriptInterface
        public void askToRecord() { runOnUiThread(MainActivity.this::askForMicrophone); }

        @JavascriptInterface
        public boolean record(String id) { return Voices.record(context, id); }

        /** Returns whether there is a recording that can be played. */
        @JavascriptInterface
        public boolean stopRecording(String id) { Voices.stopRecording(); return Voices.works(context, id); }

        @JavascriptInterface
        public void play(String id) { Voices.play(context, id, false); }

        @JavascriptInterface
        public void stopPlaying() { if (Alerts.ringing(context) == null) Voices.stopPlaying(); }

        @JavascriptInterface
        public void deleteVoice(String id) { Voices.delete(context, id); }

        @JavascriptInterface
        public void allow() { runOnUiThread(() -> askFor(blocked())); }
    }

    private void askForMicrophone() {
        String permission = Manifest.permission.RECORD_AUDIO;
        SharedPreferences asked = getSharedPreferences("asked", MODE_PRIVATE);
        if (!asked.getBoolean("microphone", false) || shouldShowRequestPermissionRationale(permission)) {
            asked.edit().putBoolean("microphone", true).apply();
            requestPermissions(new String[] {permission}, 2);
        } else {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private void askFor(String blocked) {
        String permission = Manifest.permission.POST_NOTIFICATIONS;
        Uri app = Uri.parse("package:" + getPackageName());
        if (blocked.equals("notifications")) {
            SharedPreferences asked = getSharedPreferences("asked", MODE_PRIVATE);
            // Android shows its question only until it has been refused twice; after that only the settings page helps.
            if (Build.VERSION.SDK_INT >= 33 && (!asked.getBoolean("yes", false) || shouldShowRequestPermissionRationale(permission))) {
                asked.edit().putBoolean("yes", true).apply();
                requestPermissions(new String[] {permission}, 1);
            } else {
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        } else if (blocked.equals("exact")) {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app));
        } else if (blocked.equals("screen")) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app));
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) { poke(); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        open = this;
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setTextZoom(100);
        web.addJavascriptInterface(new Phone(), "phone");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !PAGE.equals(request.getUrl().toString()); // never leave the app's own page
            }
        });
        setContentView(web);
        web.loadUrl(PAGE);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("tabu.back()", handled -> { if (!"true".equals(handled)) moveTaskToBack(true); });
    }

    @Override
    protected void onPause() {
        Voices.stopRecording();
        if (Alerts.ringing(this) == null) Voices.stopPlaying();
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        try {
            Alerts.silence(this); // opening the app stops the sound
        } catch (JSONException e) {
            Log.e("Tabu", "silence failed", e);
        }
        poke();
    }

    @Override
    protected void onDestroy() { if (open == this) open = null; web.destroy(); super.onDestroy(); }
}
