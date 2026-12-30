package app.tabu.daily;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Date;
import org.json.JSONException;
import org.json.JSONObject;

/** The full-screen alarm, shown over the lock screen. */
public class RingActivity extends Activity {
    private static final int NIGHT = 0xff141b3c, SUN = 0xfff2a65a, SOFT = 0xff2b3563;
    private static RingActivity open;

    static void refresh() {
        RingActivity ring = open;
        if (ring != null) ring.runOnUiThread(ring::draw);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        open = this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setNavigationBarColor(NIGHT);
        draw();
    }

    @Override
    protected void onResume() { super.onResume(); draw(); }

    @Override
    protected void onDestroy() { if (open == this) open = null; super.onDestroy(); }

    private void draw() {
        JSONObject alert = Alerts.ringing(this);
        if (alert == null) { finish(); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(NIGHT);
        box.setPadding(px(28), px(28), px(28), px(28));
        text(box, DateFormat.getTimeFormat(this).format(new Date()), 22, 0xffb9c2e6);
        text(box, alert.optString("title"), 38, Color.WHITE);
        text(box, alert.optString("note"), 19, 0xffffd9b3);
        button(box, alert, alert.optString("done"), Alerts.DONE, SUN, NIGHT);
        button(box, alert, "In 10 minutes", Alerts.LATER, SOFT, Color.WHITE);
        button(box, alert, "Dismiss", Alerts.DISMISS, SOFT, Color.WHITE);
        setContentView(box);
    }

    private void text(LinearLayout box, String words, int size, int color) {
        if (words.isEmpty()) return;
        TextView view = new TextView(this);
        view.setText(words);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        view.setPadding(0, 0, 0, px(14));
        box.addView(view);
    }

    private void button(LinearLayout box, JSONObject alert, String words, String action, int back, int front) {
        Button view = new Button(this);
        view.setText(words);
        view.setAllCaps(false);
        view.setTextSize(20);
        view.setTextColor(front);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(back);
        shape.setCornerRadius(px(16));
        view.setBackground(shape);
        view.setOnClickListener(v -> {
            try {
                Alerts.act(this, action, alert);
            } catch (JSONException e) {
                Log.e("Tabu", "button failed", e);
            }
        });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(64));
        size.topMargin = px(14);
        box.addView(view, size);
    }

    private int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }

    /** Leaving this screen or pressing a volume key stops the sound; the alert stays in the notifications. */
    private void silence() {
        try {
            Alerts.silence(this);
        } catch (JSONException e) {
            Log.e("Tabu", "silence failed", e);
        }
    }

    @Override
    public void onBackPressed() { silence(); }

    @Override
    protected void onUserLeaveHint() { silence(); }

    @Override
    public boolean onKeyDown(int key, KeyEvent event) {
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return super.onKeyDown(key, event);
        silence();
        return true;
    }
}
