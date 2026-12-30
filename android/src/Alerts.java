package app.tabu.daily;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Rings the alerts, also when the app is closed.
 *
 * The page sends the full list of coming alerts. One alert is
 * {id, title, note, done (button text), day "2026-12-31", time "05:45", loud, repeat, voice, usual}.
 * voice is the recording to play ("" = the phone's alarm sound); usual is the one to go back to after Done or Dismiss.
 * repeat is
 *   "daily": every day; Dismiss skips the next day
 *   "until": every day until Done or Dismiss (used after a missed prayer)
 *   "once":  one time (a to-do)
 * What the person presses is kept in an inbox, which the page reads when it opens.
 */
final class Alerts {
    static final String WAKE = "wake", DONE = "done", LATER = "later", DISMISS = "dismiss", SWIPED = "swiped";
    private static final String LIST = "list", RINGING = "ringing", INBOX = "inbox";
    private static final String RING_CHANNEL = "ring", LOUD_CHANNEL = "loud", SOFT_CHANNEL = "soft", SILENT_CHANNEL = "silent";
    private static final long MINUTE = 60_000, RING_FOR = 2 * MINUTE, SNOOZE = 10 * MINUTE;
    /** A daily alert found this late (the phone was off) is skipped; a one-time alert always shows. */
    private static final long TOO_LATE = 60 * MINUTE;

    private Alerts() { }

    // ---- called by the page ----

    static synchronized void replaceAll(Context context, String json) throws JSONException {
        wake(context); // anything due this very moment must ring before the list is replaced
        JSONArray next = new JSONArray(json), old = read(context, LIST);
        for (int i = 0; i < old.length(); i++) if (old.getJSONObject(i).optBoolean("snoozed")) next.put(old.getJSONObject(i));
        write(context, LIST, next);
        schedule(context);
    }

    /** The item was ticked in the app: stop its ringing and its "later" alert. */
    static synchronized void clear(Context context, String id) throws JSONException {
        stop(context, id);
        write(context, LIST, without(read(context, LIST), id, true));
        schedule(context);
        RingActivity.refresh();
    }

    static synchronized String takeInbox(Context context) {
        String inbox = read(context, INBOX).toString();
        write(context, INBOX, new JSONArray());
        return inbox;
    }

    // ---- called by the phone ----

    /** Show every alert that is due, plan its next day, and silence what has rung long enough. */
    static synchronized void wake(Context context) throws JSONException {
        long now = System.currentTimeMillis();
        JSONArray list = read(context, LIST), keep = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject alert = list.getJSONObject(i);
            long late = now - when(alert);
            if (late < 0) { keep.put(alert); continue; }
            boolean once = "once".equals(alert.getString("repeat"));
            if (once || late < TOO_LATE) show(context, alert);
            if (once) continue;
            JSONObject next = new JSONObject(alert.toString());
            while (when(next) <= now) next.put("day", addDays(next.getString("day"), 1));
            keep.put(next);
        }
        write(context, LIST, keep);
        JSONArray ringing = read(context, RINGING);
        boolean over = false;
        for (int i = 0; i < ringing.length(); i++) over |= ringing.getJSONObject(i).getLong("until") <= now;
        if (over) silence(context);
        schedule(context);
    }

    /** A button on the alert was pressed. */
    static synchronized void act(Context context, String action, JSONObject alert) throws JSONException {
        String id = alert.getString("id"), day = alert.optString("forDay", alert.getString("day"));
        stop(context, id);
        if (!SWIPED.equals(action)) {
            JSONArray list = without(read(context, LIST), id, true), keep = new JSONArray();
            for (int i = 0; i < list.length(); i++) {
                JSONObject other = list.getJSONObject(i);
                if (id.equals(other.getString("id")) && !LATER.equals(action)) {
                    if ("until".equals(other.getString("repeat"))) continue;
                    other.put("note", "").put("voice", other.optString("usual"));
                    if (DISMISS.equals(action) && other.getString("day").equals(addDays(day, 1))) other.put("day", addDays(day, 2));
                }
                keep.put(other);
            }
            if (LATER.equals(action)) {
                Date at = new Date(System.currentTimeMillis() + SNOOZE);
                keep.put(new JSONObject(alert.toString()).put("snoozed", true).put("repeat", "once").put("forDay", day)
                        .put("day", format("yyyy-MM-dd").format(at)).put("time", format("HH:mm").format(at)));
            } else {
                write(context, INBOX, read(context, INBOX).put(new JSONObject().put("id", id).put("action", action).put("day", day)));
            }
            write(context, LIST, keep);
        }
        schedule(context);
        RingActivity.refresh();
        MainActivity.poke();
    }

    /** Stop the sound but leave the alerts in the notification list, with their buttons. */
    static synchronized void silence(Context context) throws JSONException {
        JSONArray ringing = read(context, RINGING);
        if (ringing.length() == 0) return;
        write(context, RINGING, new JSONArray());
        RingService.follow(context);
        for (int i = 0; i < ringing.length(); i++) {
            JSONObject alert = ringing.getJSONObject(i);
            cancel(context, alert.getString("id"));
            post(context, alert, SILENT_CHANNEL);
        }
        schedule(context);
        RingActivity.refresh();
    }

    /** The alert that is ringing now, or null. */
    static synchronized JSONObject ringing(Context context) { return read(context, RINGING).optJSONObject(0); }

    // ---- used by RingService ----

    static int number(String id) { return id.hashCode() | 2; } // never 0, which Android does not accept

    static Notification ringingNotification(Context context, JSONObject alert) throws JSONException {
        return build(context, alert, RING_CHANNEL);
    }

    static Notification emptyNotification(Context context) {
        makeChannels(context);
        return new Notification.Builder(context, SILENT_CHANNEL).setSmallIcon(R.drawable.bell).build();
    }

    // ---- inside ----

    private static void cancel(Context context, String id) {
        manager(context).cancel(id, 1);
        manager(context).cancel(number(id));
    }

    private static void stop(Context context, String id) throws JSONException {
        write(context, RINGING, without(read(context, RINGING), id, false));
        RingService.follow(context);
        cancel(context, id);
    }

    private static void show(Context context, JSONObject alert) throws JSONException {
        cancel(context, alert.getString("id")); // an older one that nobody answered
        boolean loud = alert.optBoolean("loud");
        if (loud) {
            JSONArray ringing = without(read(context, RINGING), alert.getString("id"), false);
            write(context, RINGING, ringing.put(new JSONObject(alert.toString()).put("until", System.currentTimeMillis() + RING_FOR)));
        }
        if (!loud) { post(context, alert, SOFT_CHANNEL); return; }
        boolean first = ringing(context).getString("id").equals(alert.getString("id"));
        // If the phone refuses our own player, a repeating notification with the phone's alarm sound still rings.
        if (!RingService.follow(context)) post(context, alert, LOUD_CHANNEL);
        else if (!first) manager(context).notify(number(alert.getString("id")), build(context, alert, RING_CHANNEL));
    }

    private static void post(Context context, JSONObject alert, String channel) throws JSONException {
        manager(context).notify(alert.getString("id"), 1, build(context, alert, channel));
    }

    private static Notification build(Context context, JSONObject alert, String channel) throws JSONException {
        makeChannels(context);
        String note = alert.optString("note");
        PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.bell).setColor(context.getColor(R.color.night))
                .setContentTitle(alert.getString("title")).setContentText(note).setStyle(new Notification.BigTextStyle().bigText(note))
                .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open).setDeleteIntent(button(context, SWIPED, alert))
                .addAction(new Notification.Action.Builder(null, alert.getString("done"), button(context, DONE, alert)).build())
                .addAction(new Notification.Action.Builder(null, "In 10 min", button(context, LATER, alert)).build())
                .addAction(new Notification.Action.Builder(null, "Dismiss", button(context, DISMISS, alert)).build());
        boolean loud = LOUD_CHANNEL.equals(channel);
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (loud || RING_CHANNEL.equals(channel)) {
            Intent full = new Intent(context, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            builder.setFullScreenIntent(PendingIntent.getActivity(context, 1, full, PendingIntent.FLAG_IMMUTABLE), true);
        }
        Notification notification = builder.build();
        if (loud) notification.flags |= Notification.FLAG_INSISTENT; // repeat the sound until a button is pressed
        return notification;
    }

    private static PendingIntent button(Context context, String action, JSONObject alert) throws JSONException {
        Intent intent = new Intent(context, AlertReceiver.class).setAction(action)
                .setData(Uri.fromParts("tabu", alert.getString("id"), action)).putExtra("alert", alert.toString());
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void makeChannels(Context context) {
        Uri alarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        NotificationChannel ring = new NotificationChannel(RING_CHANNEL, "Alarm", NotificationManager.IMPORTANCE_HIGH);
        ring.setSound(null, null); // RingService plays the sound
        NotificationChannel loud = new NotificationChannel(LOUD_CHANNEL, "Alarm (backup)", NotificationManager.IMPORTANCE_HIGH);
        loud.setSound(alarm, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        loud.enableVibration(true);
        loud.setVibrationPattern(new long[] {0, 600, 400, 600, 400});
        NotificationChannel soft = new NotificationChannel(SOFT_CHANNEL, "Short sound", NotificationManager.IMPORTANCE_HIGH);
        soft.enableVibration(true);
        NotificationChannel silent = new NotificationChannel(SILENT_CHANNEL, "Alarm that has stopped ringing", NotificationManager.IMPORTANCE_LOW);
        for (NotificationChannel channel : new NotificationChannel[] {ring, loud, soft, silent}) manager(context).createNotificationChannel(channel);
    }

    /** One phone alarm is enough: it is always set for the next thing to do. */
    private static void schedule(Context context) throws JSONException {
        long next = Long.MAX_VALUE;
        JSONArray list = read(context, LIST), ringing = read(context, RINGING);
        for (int i = 0; i < list.length(); i++) next = Math.min(next, when(list.getJSONObject(i)));
        for (int i = 0; i < ringing.length(); i++) next = Math.min(next, ringing.getJSONObject(i).getLong("until"));
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent wake = PendingIntent.getBroadcast(context, 0, new Intent(context, AlertReceiver.class).setAction(WAKE), PendingIntent.FLAG_IMMUTABLE);
        if (next == Long.MAX_VALUE) { alarms.cancel(wake); return; }
        if (canBeExact(context)) {
            PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(next, open), wake);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, wake);
        }
    }

    static boolean canBeExact(Context context) {
        return Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static NotificationManager manager(Context context) { return context.getSystemService(NotificationManager.class); }

    private static JSONArray without(JSONArray list, String id, boolean snoozedOnly) throws JSONException {
        JSONArray keep = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject alert = list.getJSONObject(i);
            if (!id.equals(alert.getString("id")) || (snoozedOnly && !alert.optBoolean("snoozed"))) keep.put(alert);
        }
        return keep;
    }

    private static SimpleDateFormat format(String pattern) { return new SimpleDateFormat(pattern, Locale.US); }

    private static long when(JSONObject alert) throws JSONException {
        try {
            return format("yyyy-MM-dd HH:mm").parse(alert.getString("day") + " " + alert.getString("time")).getTime();
        } catch (ParseException e) {
            throw new JSONException("bad time: " + alert);
        }
    }

    private static String addDays(String day, int days) throws JSONException {
        try {
            Calendar calendar = Calendar.getInstance();
            calendar.setTime(format("yyyy-MM-dd").parse(day));
            calendar.add(Calendar.DATE, days);
            return format("yyyy-MM-dd").format(calendar.getTime());
        } catch (ParseException e) {
            throw new JSONException("bad day: " + day);
        }
    }

    private static SharedPreferences saved(Context context) { return context.getSharedPreferences("alerts", Context.MODE_PRIVATE); }

    private static JSONArray read(Context context, String key) {
        try {
            return new JSONArray(saved(context).getString(key, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void write(Context context, String key, JSONArray value) { saved(context).edit().putString(key, value.toString()).commit(); }
}
