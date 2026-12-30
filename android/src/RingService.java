package app.tabu.daily;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import org.json.JSONException;
import org.json.JSONObject;

/** Keeps the alarm sounding while the app is closed. It always follows the first alert in the ringing list. */
public class RingService extends Service {
    private static RingService running;
    private static final long LONGEST_MS = 10 * 60_000;
    private String playing;
    private PowerManager.WakeLock awake; // without it the phone can fall asleep in the pause between two repeats

    /** Call after the ringing list changes. Returns false if the phone does not let the sound start. */
    static boolean follow(Context context) {
        if (running != null) { running.update(); return true; }
        if (Alerts.ringing(context) == null) return true;
        try {
            context.startForegroundService(new Intent(context, RingService.class));
            return true;
        } catch (RuntimeException e) {
            Log.w("Tabu", "alarm service not allowed", e);
            return false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        synchronized (Alerts.class) {
            running = this;
            // Android requires a notification even if the alert was stopped a moment ago.
            if (Alerts.ringing(this) == null) startForeground(1, Alerts.emptyNotification(this));
            update();
        }
        return START_NOT_STICKY;
    }

    private void update() {
        JSONObject alert = Alerts.ringing(this);
        if (alert == null) { end(); return; }
        // "until" changes each time an alert starts, so the same alert ringing again also restarts the sound
        String key = alert.optString("id") + alert.optLong("until");
        if (key.equals(playing)) return;
        try {
            Notification notification = Alerts.ringingNotification(this, alert);
            if (playing != null) stopForeground(STOP_FOREGROUND_DETACH);
            startForeground(Alerts.number(alert.getString("id")), notification);
        } catch (JSONException e) {
            Log.e("Tabu", "alarm failed", e);
        }
        playing = key;
        if (awake == null) awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tabu:alarm");
        awake.setReferenceCounted(false);
        awake.acquire(LONGEST_MS);
        Voices.stopRecording();
        Voices.play(this, alert.optString("voice"), true);
        AudioAttributes alarm = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
        getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[] {0, 600, 900}, 0), alarm);
    }

    private void end() {
        running = null;
        Voices.stopPlaying();
        if (awake != null) awake.release();
        getSystemService(Vibrator.class).cancel();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (running == this) end();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
