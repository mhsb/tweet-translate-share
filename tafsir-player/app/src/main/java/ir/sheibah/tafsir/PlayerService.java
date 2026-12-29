package ir.sheibah.tafsir;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser.MediaItem;
import android.service.media.MediaBrowserService;
import android.os.Bundle;
import android.view.KeyEvent;
import java.util.ArrayList;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;
import java.util.List;

public class PlayerService extends MediaBrowserService {
    static PlayerService self;
    static final String PLAY = "play", TOGGLE = "toggle", NEXT = "next", PREV = "prev", STOP = "stop",
        BACK = "back15", FORWARD = "fwd30", SPEED = "speed", KEEP = "keep";
    private static final float[] SPEEDS = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f};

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

    @Override public void onCreate() {
        super.onCreate();
        self = this;
        repo = Repo.get(this);
        speed = repo.prefs.getFloat("speed", 1f);
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("play", "پخش", NotificationManager.IMPORTANCE_LOW));
        }
        media = new MediaSession(this, "tafsir");
        media.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { playOrResume(); }
            @Override public void onStop() { stop(); }
            @Override public void onPlayFromMediaId(String id, Bundle extras) { playId(id); }
            @Override public void onPlayFromSearch(String query, Bundle extras) { search(query); }
            @Override public void onCustomAction(String a, Bundle extras) { command(a); }
            @Override public boolean onMediaButtonEvent(Intent i) {
                KeyEvent k = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (k != null && k.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                    if (k.getAction() == KeyEvent.ACTION_DOWN) step(-1);
                    return true;
                }
                return super.onMediaButtonEvent(i);
            }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { step(1); }
            @Override public void onSkipToPrevious() { step(-1); }
            @Override public void onSeekTo(long pos) { seekTo((int) pos); }
            @Override public void onFastForward() { seekBy(30000); }
            @Override public void onRewind() { seekBy(-15000); }
        });
        media.setActive(true);
        setSessionToken(media.getSessionToken());
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        IntentFilter car = new IntentFilter("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(carChanged, car, Context.RECEIVER_EXPORTED);
        else registerReceiver(carChanged, car);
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
        } else if (a != null) command(a);
        if (current == null) stop();
        return START_NOT_STICKY;
    }

    private void command(String a) {
        if (TOGGLE.equals(a)) toggle();
        else if (NEXT.equals(a)) step(1);
        else if (PREV.equals(a)) step(-1);
        else if (BACK.equals(a)) seekBy(-15000);
        else if (FORWARD.equals(a)) seekBy(30000);
        else if (SPEED.equals(a)) {
            int i = 0;
            while (i < SPEEDS.length && SPEEDS[i] <= speed + 0.01f) i++;
            setSpeed(SPEEDS[i % SPEEDS.length]);
        } else if (STOP.equals(a)) stop();
    }

    /** Also used while a car or the system still holds a connection to the service. */
    private void stop() {
        request++;
        remember();
        release();
        current = null;
        sleepAt = 0;
        sleepAtEnd = false;
        media.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
                | PlaybackState.ACTION_PLAY_FROM_SEARCH)
            .setState(PlaybackState.STATE_STOPPED, 0, 1f).build());
        stopForeground(true);
        stopSelf();
    }

    private void playOrResume() {
        if (ready) resume();
        else if (loading) return;
        else if (current != null) play(current);
        else if (repo.last() != null) play(repo.last());
    }

    private void play(Repo.Session s) {
        remember();
        release();
        current = s;
        loading = true;
        // a car only binds to the service; starting it keeps playback alive afterwards
        try {
            Intent keep = new Intent(this, PlayerService.class).setAction(KEEP);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(keep); else startService(keep);
        } catch (Exception ignored) { }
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
                    stop();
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

    static String speedIcon(float speed) {
        return String.format(java.util.Locale.US, "speed_%03d", Math.round(speed * 4) * 25);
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

    /** Same check androidx.car.app's CarConnection makes. */
    private boolean carConnected() {
        try (android.database.Cursor c = getContentResolver().query(
                Uri.parse("content://androidx.car.app.connection"),
                new String[]{"CarConnectionState"}, null, null, null)) {
            return c != null && c.moveToFirst() && c.getInt(0) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    private final BroadcastReceiver carChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (current != null) show();
        }
    };

    private void show() {
        boolean playing = playing();
        String title = current == null ? "تفسیر" : current.title;
        String surah = current == null ? "" : "سورهٔ " + repo.surahs.get(current.surah).name;
        media.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, surah)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration()).build());
        int speedIcon = getResources().getIdentifier(speedIcon(speed), "drawable", getPackageName());
        // No SKIP_TO_PREVIOUS: Android 13+ then gives that slot to our own buttons (back, forward, speed).
        boolean car = carConnected();
        PlaybackState.Builder state = new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP
                | (car ? PlaybackState.ACTION_SKIP_TO_PREVIOUS : 0)
                | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH)
            .addCustomAction(BACK, "۱۵ ثانیه عقب", R.drawable.back15)
            .addCustomAction(FORWARD, "۳۰ ثانیه جلو", R.drawable.fwd30)
            .addCustomAction(SPEED, "سرعت " + speed, speedIcon)
            .setState(playing ? PlaybackState.STATE_PLAYING
                : loading ? PlaybackState.STATE_BUFFERING : PlaybackState.STATE_PAUSED, position(), speed);
        if (!car) state.addCustomAction(PREV, "جلسهٔ قبل", android.R.drawable.ic_media_previous);
        media.setPlaybackState(state.build());
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, "play") : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(surah)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).putExtra("player", true),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(button(R.drawable.back15, "۱۵ ثانیه عقب", BACK))
            .addAction(button(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                "پخش/مکث", TOGGLE))
            .addAction(button(R.drawable.fwd30, "۳۰ ثانیه جلو", FORWARD))
            .addAction(button(speedIcon, "سرعت", SPEED))
            .addAction(button(android.R.drawable.ic_media_next, "بعدی", NEXT))
            .setDeleteIntent(action(STOP))
            .setStyle(new Notification.MediaStyle().setMediaSession(media.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2));
        try {
            startForeground(1, b.build());
        } catch (Exception e) {
            getSystemService(NotificationManager.class).notify(1, b.build());
        }
    }

    private void release() {
        ready = false;
        loading = false;
        if (mp != null) {
            mp.release();
            mp = null;
        }
    }

    // ---------- Android Auto ----------

    private static final int CHUNK = 50, SURAH_CHUNK = 19;

    @Override public BrowserRoot onGetRoot(String client, int uid, Bundle hints) {
        return new BrowserRoot("root", null);
    }

    @Override public void onLoadChildren(String id, Result<List<MediaItem>> result) {
        result.detach();
        new Thread(() -> {
            List<MediaItem> out = new ArrayList<>();
            try {
                children(id, out);
            } catch (Exception e) {
                out.clear();
                out.add(folder(id, "دریافت نشد؛ دوباره امتحان کنید"));
            }
            result.sendResult(out);
        }).start();
    }

    private void children(String id, List<MediaItem> out) throws Exception {
        if (id.equals("root")) {
            out.add(folder("cont", "ادامه"));
            out.add(folder("surahs", "سوره‌ها"));
            out.add(folder("dl", "دانلودها"));
            out.add(folder("fav", "نشان‌ها"));
        } else if (id.equals("cont")) {
            if (repo.last() != null) out.add(item(repo.last()));
        } else if (id.equals("dl") || id.equals("fav")) {
            for (Repo.Session s : repo.collection(id)) out.add(item(s));
        } else if (id.equals("surahs")) {
            for (int i = 0; i < repo.surahs.size(); i += SURAH_CHUNK) {
                int end = Math.min(i + SURAH_CHUNK, repo.surahs.size()) - 1;
                out.add(folder("g:" + i, Ui.fa(i + 1) + " تا " + Ui.fa(end + 1) + " (" + repo.surahs.get(i).name
                    + " … " + repo.surahs.get(end).name + ")"));
            }
        } else if (id.startsWith("g:")) {
            int from = Integer.parseInt(id.substring(2));
            for (int i = from; i < Math.min(from + SURAH_CHUNK, repo.surahs.size()); i++) {
                out.add(folder("s:" + i, Ui.fa(i + 1) + ". " + repo.surahs.get(i).name));
            }
        } else if (id.startsWith("s:")) {
            int surah = Integer.parseInt(id.substring(2));
            List<Repo.Session> list = repo.sessions(surah, false, null);
            if (list.size() <= CHUNK) {
                for (Repo.Session s : list) out.add(item(s));
                return;
            }
            for (int i = 0; i < list.size(); i += CHUNK) {
                out.add(folder("r:" + surah + ":" + i,
                    "جلسهٔ " + Ui.fa(i + 1) + " تا " + Ui.fa(Math.min(i + CHUNK, list.size()))));
            }
        } else if (id.startsWith("r:")) {
            String[] p = id.split(":");
            List<Repo.Session> list = repo.sessions(Integer.parseInt(p[1]), false, null);
            int from = Integer.parseInt(p[2]);
            for (int i = from; i < Math.min(from + CHUNK, list.size()); i++) out.add(item(list.get(i)));
        }
    }

    private static MediaItem folder(String id, String title) {
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).build(),
            MediaItem.FLAG_BROWSABLE);
    }

    private MediaItem item(Repo.Session s) {
        String note = repo.done(s.url) ? "✓ شنیده شد"
            : repo.position(s.url) > 0 ? "ادامه از " + Ui.time(repo.position(s.url))
            : "سورهٔ " + repo.surahs.get(s.surah).name;
        return new MediaItem(new MediaDescription.Builder().setMediaId("p:" + s.surah + "|" + s.url)
            .setTitle(Ui.fa(s.title)).setSubtitle(note).build(), MediaItem.FLAG_PLAYABLE);
    }

    private void playId(String id) {
        int bar = id.indexOf('|');
        if (!id.startsWith("p:") || bar < 0) return;
        int surah = Integer.parseInt(id.substring(2, bar));
        String url = id.substring(bar + 1);
        List<Repo.Session> list = repo.cached(surah);
        if (list == null) return;
        for (Repo.Session s : list) {
            if (s.url.equals(url)) {
                play(s);
                return;
            }
        }
    }

    /** Voice request, e.g. "سوره بقره". */
    private void search(String query) {
        String q = query == null ? "" : query.replace('ي', 'ی').replace('ك', 'ک');
        int found = -1;
        for (int i = 0; i < repo.surahs.size(); i++) {
            String name = repo.surahs.get(i).name.replace('ي', 'ی').replace('ك', 'ک');
            if (q.contains(name) && (found < 0 || name.length() > repo.surahs.get(found).name.length())) found = i;
        }
        if (found < 0) {
            playOrResume();
            return;
        }
        int surah = found, mine = ++request;
        new Thread(() -> {
            try {
                List<Repo.Session> list = repo.sessions(surah, false, null);
                if (list.isEmpty()) return;
                Repo.Session next = list.get(0);
                for (Repo.Session s : list) {
                    if (!repo.done(s.url)) {
                        next = s;
                        break;
                    }
                }
                Repo.Session chosen = next;
                ui.post(() -> { if (mine == request && self == this) play(chosen); });
            } catch (Exception ignored) { }
        }).start();
    }

    @Override public void onDestroy() {
        remember();
        release();
        media.release();
        unregisterReceiver(noisy);
        unregisterReceiver(carChanged);
        ui.removeCallbacksAndMessages(null);
        self = null;
    }
}
