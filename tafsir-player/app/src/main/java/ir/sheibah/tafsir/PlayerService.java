package ir.sheibah.tafsir;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;
import java.util.List;

public class PlayerService extends Service {
    static PlayerService self;
    static final String PLAY = "play", TOGGLE = "toggle", NEXT = "next", PREV = "prev", STOP = "stop";

    Repo.Session current;
    boolean ready, loading;
    float speed;
    long sleepAt;          // uptime millis, 0 = off
    boolean sleepAtEnd;

    private Repo repo;
    private MediaPlayer mp;
    private MediaSession media;
    private AudioFocusRequest focus;
    private boolean resumeOnFocus;
    private int request;   // ignores late network answers
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (playing()) remember();
            if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                sleepAt = 0;
                pause();
            }
            ui.postDelayed(this, 5000);
        }
    };

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(); }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        self = this;
        repo = Repo.get(this);
        speed = repo.prefs.getFloat("speed", 1f);
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "پخش", NotificationManager.IMPORTANCE_LOW));
        }
        media = new MediaSession(this, "tafsir");
        media.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { step(1); }
            @Override public void onSkipToPrevious() { step(-1); }
            @Override public void onSeekTo(long pos) { seekTo((int) pos); }
            @Override public void onFastForward() { seekBy(30000); }
            @Override public void onRewind() { seekBy(-15000); }
        });
        media.setActive(true);
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        ui.postDelayed(tick, 5000);
    }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        String a = in == null ? null : in.getAction();
        show();
        if (PLAY.equals(a)) {
            Repo.Session s = new Repo.Session();
            s.url = in.getStringExtra("url");
            s.title = in.getStringExtra("title");
            s.surah = in.getIntExtra("surah", 0);
            if (current != null && current.url.equals(s.url) && ready) resume();
            else play(s);
        } else if (TOGGLE.equals(a)) toggle();
        else if (NEXT.equals(a)) step(1);
        else if (PREV.equals(a)) step(-1);
        else if (STOP.equals(a)) stopSelf();
        if (current == null) stopSelf();
        return START_NOT_STICKY;
    }

    private void play(Repo.Session s) {
        remember();
        release();
        current = s;
        loading = true;
        repo.savePosition(s, repo.position(s.url), repo.duration(s.url));
        show();
        int mine = ++request;
        new Thread(() -> {
            try {
                Uri local = repo.localAudio(s.url);
                Uri uri = local;
                if (uri == null) {
                    String audio = repo.lesson(s.url).audio;
                    if (audio.isEmpty()) throw new Exception("این جلسه فایل صوتی ندارد");
                    uri = Uri.parse(audio);
                }
                Uri found = uri;
                ui.post(() -> { if (mine == request && self == this) open(s, found); });
            } catch (Exception e) {
                ui.post(() -> { if (mine == request && self == this) fail("خطا: " + e.getMessage()); });
            }
        }).start();
    }

    private void open(Repo.Session s, Uri uri) {
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(this, uri);
            mp.setOnPreparedListener(p -> {
                ready = true;
                loading = false;
                int pos = repo.position(s.url);
                if (pos > 0 && pos < p.getDuration() - 5000) p.seekTo(pos);
                resume();
            });
            mp.setOnCompletionListener(p -> {
                repo.markDone(s, true);
                ready = false;
                if (sleepAtEnd) {
                    sleepAtEnd = false;
                    stopSelf();
                } else {
                    step(1);
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                fail("پخش این فایل ممکن نشد؛ اینترنت را بررسی کنید");
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            fail("خطا: " + e.getMessage());
        }
    }

    private void fail(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        release();
        show();
    }

    /** Previous or next session; continues into the neighbouring surah. */
    private void step(int by) {
        if (current == null) return;
        Repo.Session from = current;
        int mine = ++request;
        new Thread(() -> {
            try {
                int surah = from.surah;
                List<Repo.Session> list = repo.sessions(surah, false, null);
                int i = 0;
                while (i < list.size() && !list.get(i).url.equals(from.url)) i++;
                i += by;
                while (i < 0 || i >= list.size()) {
                    surah += by;
                    if (surah < 0 || surah >= repo.surahs.size()) return;
                    list = repo.sessions(surah, false, null);
                    i = by > 0 ? 0 : list.size() - 1;
                }
                Repo.Session s = list.get(i);
                ui.post(() -> { if (mine == request && self == this) play(s); });
            } catch (Exception e) {
                ui.post(() -> { if (mine == request && self == this) fail("جلسهٔ بعد بارگیری نشد"); });
            }
        }).start();
    }

    boolean playing() {
        return ready && mp.isPlaying();
    }

    int position() { return ready ? mp.getCurrentPosition() : 0; }
    int duration() { return ready ? mp.getDuration() : 0; }

    void resume() {
        if (!ready) return;
        AudioManager am = getSystemService(AudioManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            if (focus == null) {
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(c -> {
                        if (c == AudioManager.AUDIOFOCUS_GAIN) {
                            if (resumeOnFocus) resume();
                        } else {
                            boolean was = playing() || resumeOnFocus;
                            pause();
                            resumeOnFocus = was && c != AudioManager.AUDIOFOCUS_LOSS;
                        }
                    }).build();
            }
            am.requestAudioFocus(focus);
        }
        resumeOnFocus = false;
        mp.start();
        applySpeed();
        show();
    }

    void pause() {
        resumeOnFocus = false;
        if (playing()) mp.pause();
        remember();
        show();
    }

    void toggle() {
        if (playing()) pause();
        else if (ready) resume();
        else if (!loading && current != null) play(current);
    }

    void seekTo(int ms) {
        if (!ready) return;
        mp.seekTo(Math.max(0, Math.min(mp.getDuration(), ms)));
        show();
    }

    void seekBy(int ms) {
        seekTo(position() + ms);
    }

    void setSpeed(float value) {
        speed = value;
        repo.prefs.edit().putFloat("speed", value).apply();
        if (playing()) applySpeed();
        show();
    }

    private void applySpeed() {
        try {
            mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(speed));
        } catch (Exception ignored) { }
    }

    private void remember() {
        if (ready && current != null && !repo.done(current.url)) {
            repo.savePosition(current, mp.getCurrentPosition(), mp.getDuration());
        }
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, a.hashCode(),
            new Intent(this, PlayerService.class).setAction(a), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action button(int icon, String title, String a) {
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon),
            title, action(a)).build();
    }

    private void show() {
        boolean playing = playing();
        String title = current == null ? "تفسیر" : current.title;
        String surah = current == null ? "" : "سورهٔ " + repo.surahs.get(current.surah).name;
        media.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, surah)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration()).build());
        media.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_SEEK_TO)
            .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), speed)
            .build());
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, "play") : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(surah)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).putExtra("player", true),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(button(android.R.drawable.ic_media_previous, "قبلی", PREV))
            .addAction(button(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                "پخش/مکث", TOGGLE))
            .addAction(button(android.R.drawable.ic_media_next, "بعدی", NEXT))
            .addAction(button(android.R.drawable.ic_menu_close_clear_cancel, "بستن", STOP))
            .setStyle(new Notification.MediaStyle().setMediaSession(media.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2));
        startForeground(1, b.build());
    }

    private void release() {
        ready = false;
        loading = false;
        if (mp != null) {
            mp.release();
            mp = null;
        }
    }

    @Override public void onDestroy() {
        remember();
        release();
        media.release();
        unregisterReceiver(noisy);
        ui.removeCallbacksAndMessages(null);
        self = null;
    }
}
