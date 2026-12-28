package ir.sheibah.tafsir;

import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.widget.Toast;

public class PlayerService extends Service {
    static PlayerService self;
    static final String PLAY = "play", TOGGLE = "toggle", NEXT = "next", PREV = "prev", STOP = "stop";

    private MediaPlayer mp;
    private boolean ready;
    private int index = -1;
    private float speed = 1f;
    private AudioFocusRequest focus;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        self = this;
        Store.load(this);
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "پخش", NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        String a = in == null ? null : in.getAction();
        show();
        if (PLAY.equals(a)) play(in.getIntExtra("index", 0));
        else if (TOGGLE.equals(a)) toggle();
        else if (NEXT.equals(a)) play(index + 1);
        else if (PREV.equals(a)) play(index - 1);
        else if (STOP.equals(a)) stopSelf();
        return START_NOT_STICKY;
    }

    private void play(int i) {
        if (i < 0 || i >= Store.items.size()) return;
        remember();
        release();
        index = i;
        Store.Item it = Store.items.get(i);
        Uri uri = null;
        if (it.downloadId >= 0) {
            uri = getSystemService(DownloadManager.class).getUriForDownloadedFile(it.downloadId);
        }
        if (uri == null) uri = Uri.parse(it.url);
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(this, uri);
            mp.setOnPreparedListener(p -> {
                ready = true;
                int pos = Store.prefs(this).getInt("pos:" + it.url, 0);
                if (pos > 0 && pos < p.getDuration() - 5000) p.seekTo(pos);
                start();
            });
            mp.setOnCompletionListener(p -> {
                Store.prefs(this).edit().remove("pos:" + it.url).apply();
                ready = false;
                play(index + 1);
            });
            mp.setOnErrorListener((p, what, extra) -> {
                Toast.makeText(this, "پخش این فایل ممکن نشد", Toast.LENGTH_LONG).show();
                ready = false;
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            Toast.makeText(this, "خطا: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        show();
    }

    private void start() {
        if (!ready) return;
        AudioManager am = getSystemService(AudioManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            if (focus == null) {
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setOnAudioFocusChangeListener(c -> { if (c < 0) pause(); }).build();
            }
            am.requestAudioFocus(focus);
        }
        mp.start();
        try { mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(speed)); } catch (Exception ignored) { }
        show();
    }

    private void pause() {
        if (ready && mp.isPlaying()) mp.pause();
        remember();
        show();
    }

    void toggle() {
        if (!ready) return;
        if (mp.isPlaying()) pause(); else start();
    }

    void seekBy(int ms) {
        if (ready) mp.seekTo(Math.max(0, Math.min(mp.getDuration(), mp.getCurrentPosition() + ms)));
    }

    float nextSpeed() {
        speed = speed >= 2f ? 0.75f : speed + 0.25f;
        if (ready && mp.isPlaying()) start();
        return speed;
    }

    String status() {
        if (index < 0 || index >= Store.items.size()) return "";
        String t = Store.items.get(index).title;
        if (!ready) return "در حال بارگیری… " + t;
        return time(mp.getCurrentPosition()) + " / " + time(mp.getDuration()) + "  " + t;
    }

    private static String time(int ms) {
        int s = ms / 1000;
        return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void remember() {
        if (ready && index >= 0 && index < Store.items.size()) {
            Store.prefs(this).edit()
                .putInt("pos:" + Store.items.get(index).url, mp.getCurrentPosition()).apply();
        }
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, a.hashCode(),
            new Intent(this, PlayerService.class).setAction(a), PendingIntent.FLAG_IMMUTABLE);
    }

    private void show() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, "play") : new Notification.Builder(this);
        String title = index >= 0 && index < Store.items.size() ? Store.items.get(index).title : "تفسیر";
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .addAction(new Notification.Action.Builder(null, "قبلی", action(PREV)).build())
            .addAction(new Notification.Action.Builder(null, "پخش/مکث", action(TOGGLE)).build())
            .addAction(new Notification.Action.Builder(null, "بعدی", action(NEXT)).build())
            .setDeleteIntent(action(STOP));
        startForeground(1, b.build());
    }

    private void release() {
        ready = false;
        if (mp != null) { mp.release(); mp = null; }
    }

    @Override public void onDestroy() {
        remember();
        release();
        self = null;
    }
}
