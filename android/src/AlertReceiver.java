package app.tabu.daily;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import org.json.JSONException;
import org.json.JSONObject;

/** Gets the phone's alarm, the alert buttons, and restarts or clock changes. */
public class AlertReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            String alert = intent.getStringExtra("alert");
            if (alert != null) Alerts.act(context, intent.getAction(), new JSONObject(alert));
            else Alerts.wake(context);
        } catch (JSONException e) {
            Log.e("Tabu", "alert failed", e);
        }
    }
}
