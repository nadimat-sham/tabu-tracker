package app.tabu.daily;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.File;
import java.io.IOException;

/** Records the person's own voice, and plays it (or the phone's alarm sound) at alarm volume. */
final class Voices {
    private static final int LONGEST_MS = 60_000, PAUSE_MS = 900;
    private static MediaRecorder recorder;
    private static MediaPlayer player;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private Voices() { }

    private static File file(Context context, String id) {
        if (!id.matches("[a-z0-9]+")) throw new IllegalArgumentException("bad voice id");
        File folder = new File(context.getFilesDir(), "voices");
        folder.mkdirs();
        return new File(folder, id + ".m4a");
    }

    @SuppressWarnings("deprecation") // the newer constructor needs Android 12
    static synchronized boolean record(Context context, String id) {
        stopPlaying();
        stopRecording();
        MediaRecorder next = new MediaRecorder();
        try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC);
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            next.setAudioSamplingRate(44_100);
            next.setAudioEncodingBitRate(96_000);
            next.setMaxDuration(LONGEST_MS);
            next.setOutputFile(file(context, id).getPath());
            next.prepare();
            next.start();
            recorder = next;
            return true;
        } catch (IOException | RuntimeException e) {
            Log.e("Tabu", "cannot record", e);
            next.release();
            delete(context, id);
            return false;
        }
    }

    static synchronized void stopRecording() {
        if (recorder == null) return;
        try {
            recorder.stop();
        } catch (RuntimeException e) {
            Log.w("Tabu", "recording was too short", e); // the file is then unusable, which works() finds
        }
        recorder.release();
        recorder = null;
    }

    static boolean works(Context context, String id) {
        MediaPlayer test = new MediaPlayer();
        try {
            test.setDataSource(file(context, id).getPath());
            test.prepare();
            return test.getDuration() > 300;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            test.release();
        }
    }

    static void delete(Context context, String id) { file(context, id).delete(); }

    /** Play a recording, or the phone's alarm sound when id is empty or the recording is gone. */
    static synchronized boolean play(Context context, String id, boolean repeat) {
        stopPlaying();
        if (!id.isEmpty() && start(context, Uri.fromFile(file(context, id)), repeat)) return true;
        for (int type : new int[] {RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION}) {
            Uri sound = RingtoneManager.getActualDefaultRingtoneUri(context, type);
            if (sound != null && start(context, sound, repeat)) return true;
        }
        return false;
    }

    private static boolean start(Context context, Uri sound, boolean repeat) {
        MediaPlayer next = new MediaPlayer();
        try {
            next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            next.setDataSource(context, sound);
            next.prepare();
            next.setOnCompletionListener(done -> { if (repeat) HANDLER.postDelayed(() -> again(done), PAUSE_MS); });
            next.start();
            player = next;
            return true;
        } catch (IOException | RuntimeException e) {
            Log.w("Tabu", "cannot play " + sound, e);
            next.release();
            return false;
        }
    }

    private static synchronized void again(MediaPlayer done) { if (player == done) done.start(); }

    static synchronized void stopPlaying() {
        if (player == null) return;
        player.release();
        player = null;
    }
}
