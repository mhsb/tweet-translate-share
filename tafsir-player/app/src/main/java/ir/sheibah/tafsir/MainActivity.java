package ir.sheibah.tafsir;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Html;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int HOME = 0, SURAH = 1, PLAYER = 2;

    private Repo repo;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private ExecutorService bulk = Executors.newSingleThreadExecutor();

    // where we are
    private int screen = HOME, under = HOME, tab = 0, surah = 0;
    private String query = "";
    private Repo.Session shown;          // lesson on the player screen
    private int generation;              // drops results for a screen we left
    private volatile boolean cancelBulk;

    // views of the current screen
    private ListView list;
    private TextView status;
    private final List<Repo.Session> rows = new ArrayList<>();
    private Map<String, Integer> states;
    private BaseAdapter adapter;
    private LinearLayout mini;
    private TextView miniTitle, elapsed, total, lessonText, speedChip, sleepChip, favChip, dlChip;
    private Ui.Icon miniPlay, bigPlay;
    private SeekBar seek;
    private boolean seeking;
    private int frames;
    private String followed;             // url the player last reported
    private FrameLayout stage, content;
    private long shownAt;                // rows animate in only right after a screen opens
    private String lastScreen = "";

    private final Runnable tick = new Runnable() {
        private int count;
        @Override public void run() {
            update();
            if (++count % 6 == 0 && adapter != null && screen != PLAYER) refreshRows();
            ui.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle b) {
        repo = Repo.get(this);
        Ui.dark = repo.prefs.getBoolean("dark", false);
        setTheme(Ui.dark ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(b);
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        stage = new FrameLayout(this);
        stage.addView(new Ui.Backdrop(this), -1, -1);
        content = new FrameLayout(this);
        stage.addView(content, -1, -1);
        setContentView(stage);
        bars();
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        } else if (Build.VERSION.SDK_INT < 29) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, 1);
        }
        if (b != null) {
            surah = b.getInt("surah");
            tab = b.getInt("tab");
        }
        home();
        if (getIntent().getBooleanExtra("player", false)) openCurrent();
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        b.putInt("surah", surah);
        b.putInt("tab", tab);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("player", false)) openCurrent();
    }

    @Override protected void onResume() {
        super.onResume();
        if (adapter != null) refreshRows();
        ui.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    @Override protected void onDestroy() {
        cancelBulk = true;
        io.shutdownNow();
        bulk.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (screen == PLAYER && under == SURAH) surahScreen(surah);
        else if (screen != HOME) home();
        else moveTaskToBack(true);
    }

    // ---------- frame ----------

    private void bars() {
        getWindow().setStatusBarColor(Ui.bgTop());
        getWindow().setNavigationBarColor(Ui.bgBottom());
        int flags = Ui.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (!Ui.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    /** Day/night switch: the old look stays on top and dissolves into the new one. */
    private void toggleTheme() {
        ImageView old = null;
        if (stage.getWidth() > 0) {
            Bitmap shot = Bitmap.createBitmap(stage.getWidth(), stage.getHeight(), Bitmap.Config.ARGB_8888);
            stage.draw(new Canvas(shot));
            old = new ImageView(this);
            old.setImageBitmap(shot);
        }
        Ui.dark = !Ui.dark;
        repo.prefs.edit().putBoolean("dark", Ui.dark).apply();
        setTheme(Ui.dark ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);
        bars();
        stage.getChildAt(0).invalidate();
        if (screen == PLAYER) player(shown);
        else if (screen == SURAH) surahScreen(surah);
        else home();
        if (old != null) {
            ImageView over = old;
            stage.addView(over, -1, -1);
            over.animate().alpha(0).setDuration(520).withEndAction(() -> stage.removeView(over)).start();
        }
    }

    private LinearLayout frame(String title, String subtitle, boolean back, Runnable menu) {
        generation++;
        adapter = null;
        list = null;
        status = null;
        mini = null;
        bigPlay = null;
        seek = null;
        lessonText = null;

        LinearLayout root = Ui.column(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = Ui.row(this);
        header.setBackground(Ui.glass(this, Ui.PANE, 24));
        header.setPadding(dp(9), dp(9), dp(9), dp(9));
        if (back) header.addView(new Ui.Icon(this, Ui.Icon.BACK, Ui.ink(), this::onBackPressed), dp(44), dp(48));
        LinearLayout titles = Ui.column(this);
        titles.setPadding(dp(10), 0, dp(10), 0);
        titles.addView(Ui.oneLine(Ui.text(this, title, 19, Ui.ink())));
        if (subtitle != null) titles.addView(Ui.oneLine(Ui.text(this, subtitle, 12, Ui.muted())));
        header.addView(titles, Ui.weight());
        header.addView(new Ui.Icon(this, Ui.dark ? Ui.Icon.SUN : Ui.Icon.MOON, Ui.dark ? Ui.GOLD : Ui.accent(),
            this::toggleTheme), dp(44), dp(48));
        if (menu != null) header.addView(new Ui.Icon(this, Ui.Icon.MORE, Ui.ink(), menu), dp(40), dp(48));
        LinearLayout.LayoutParams p = Ui.fill();
        p.setMargins(dp(6), dp(4), dp(6), 0);
        root.addView(header, p);

        content.removeAllViews();
        content.addView(root, -1, -1);
        String key = screen + "/" + surah + "/" + tab;
        if (!key.equals(lastScreen)) {
            lastScreen = key;
            shownAt = SystemClock.uptimeMillis();
            Ui.enter(root, 0, 22);
        }
        return root;
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private void addList(LinearLayout root) {
        status = Ui.text(this, "", 14, Ui.muted());
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16), dp(10), dp(16), dp(10));
        status.setVisibility(View.GONE);
        root.addView(status, Ui.fill());
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0));
        list.setVerticalScrollBarEnabled(false);
        list.setPadding(dp(6), dp(2), dp(6), dp(2));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void say(String message) {
        if (status == null) return;
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void addMini(LinearLayout root) {
        mini = Ui.row(this);
        mini.setBackground(Ui.touch(this, Ui.PANE, 30));
        mini.setPadding(dp(20), dp(9), dp(11), dp(9));
        miniTitle = Ui.oneLine(Ui.text(this, "", 14, Ui.ink()));
        mini.addView(miniTitle, Ui.weight());
        mini.addView(new Ui.Icon(this, Ui.Icon.PREV, Ui.accent(), () -> send(PlayerService.PREV)), dp(44), dp(48));
        miniPlay = new Ui.Icon(this, Ui.Icon.PLAY, Ui.accent(), () -> send(PlayerService.TOGGLE));
        mini.addView(miniPlay, dp(52), dp(52));
        mini.addView(new Ui.Icon(this, Ui.Icon.NEXT, Ui.accent(), () -> send(PlayerService.NEXT)), dp(44), dp(48));
        mini.setOnClickListener(v -> openCurrent());
        mini.setVisibility(View.GONE);
        LinearLayout.LayoutParams p = Ui.fill();
        p.setMargins(dp(6), 0, dp(6), dp(4));
        root.addView(mini, p);
    }

    // ---------- home ----------

    private void home() {
        screen = under = HOME;
        LinearLayout root = frame("تفسیر تسنیم", "دروس تفسیر آیت‌الله جوادی آملی", false, this::homeMenu);

        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(dp(8), dp(4), dp(8), 0);
        String[] names = {"سوره‌ها", "دانلودها", "نشان‌شده‌ها"};
        for (int i = 0; i < names.length; i++) {
            int n = i;
            LinearLayout.LayoutParams p = Ui.weight();
            tabs.addView(Ui.chip(this, names[i], tab == i ? -1 : Ui.ink(), tab == i ? Ui.SOLID : Ui.PANE,
                () -> { tab = n; home(); }), p);
        }
        root.addView(tabs, Ui.fill());

        Repo.Session last = repo.last();
        if (last != null && tab == 0) {
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.touch(this, Ui.SOLID, 22));
            card.setPadding(dp(21), dp(17), dp(21), dp(19));
            Ui.springy(card);
            card.addView(Ui.text(this, "ادامهٔ شنیدن", 12, Ui.GOLD));
            card.addView(Ui.oneLine(Ui.text(this, Ui.fa(last.title), 15, -1)));
            card.setOnClickListener(v -> {
                surah = last.surah;
                play(last);
                player(last);
            });
            LinearLayout.LayoutParams p = Ui.fill();
            p.setMargins(dp(8), 0, dp(8), 0);
            root.addView(card, p);
        }

        if (tab == 0) {
            EditText search = new EditText(this);
            search.setHint("جست‌وجوی سوره (نام یا شماره)");
            search.setSingleLine(true);
            search.setTextSize(15);
            search.setTextColor(Ui.ink());
            search.setHintTextColor(Ui.muted());
            search.setText(query);
            search.setBackground(Ui.glass(this, Ui.PANE, 22));
            search.setPadding(dp(21), dp(15), dp(21), dp(15));
            LinearLayout.LayoutParams p = Ui.fill();
            p.setMargins(dp(8), 0, dp(8), 0);
            root.addView(search, p);
            addList(root);
            SurahAdapter a = new SurahAdapter();
            adapter = a;
            a.filter(query);
            list.setAdapter(a);
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a1, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a1, int b, int c) {
                    query = s.toString();
                    a.filter(query);
                }
                @Override public void afterTextChanged(Editable s) { }
            });
        } else {
            addList(root);
            rows.clear();
            rows.addAll(repo.collection(tab == 1 ? "dl" : "fav"));
            sessionList();
            if (rows.isEmpty()) say(tab == 1 ? "هنوز چیزی دانلود نکرده‌اید." : "هنوز جلسه‌ای را نشان نکرده‌اید.");
        }
        addMini(root);
        update();
    }

    private final class SurahAdapter extends BaseAdapter {
        final List<Integer> shown = new ArrayList<>();

        void filter(String q) {
            String n = normal(q);
            shown.clear();
            for (int i = 0; i < repo.surahs.size(); i++) {
                Repo.Surah s = repo.surahs.get(i);
                if (n.isEmpty() || normal(s.name).contains(n) || String.valueOf(s.number).equals(n)) shown.add(i);
            }
            notifyDataSetChanged();
        }

        private String normal(String s) {
            StringBuilder b = new StringBuilder();
            for (char c : s.trim().toCharArray()) {
                if (c >= '۰' && c <= '۹') c = (char) ('0' + c - '۰');
                else if (c == 'ي') c = 'ی';
                else if (c == 'ك') c = 'ک';
                b.append(c);
            }
            return b.toString();
        }

        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int position, View old, ViewGroup parent) {
            int index = shown.get(position);
            Repo.Surah s = repo.surahs.get(index);
            List<Repo.Session> have = repo.cached(index);
            int done = repo.doneCount(index);
            String info = have == null ? (done > 0 ? done + " جلسه شنیده‌شده" : "")
                : done + " از " + have.size() + " جلسه شنیده شده";

            LinearLayout card = Ui.row(MainActivity.this);
            card.setBackground(Ui.touch(MainActivity.this, Ui.PANE, 20));
            card.setPadding(dp(17), dp(16), dp(17), dp(16));
            TextView num = Ui.text(MainActivity.this, Ui.fa(s.number), 14, -1);
            num.setGravity(Gravity.CENTER);
            GradientDrawable badge = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF2BC4A6, Ui.PRIMARY_DARK});
            badge.setCornerRadius(dp(15));
            num.setBackground(badge);
            card.addView(num, dp(42), dp(42));
            LinearLayout col = Ui.column(MainActivity.this);
            col.setPadding(dp(12), 0, dp(12), 0);
            col.addView(Ui.text(MainActivity.this, "سورهٔ " + s.name, 17, Ui.ink()));
            if (!info.isEmpty()) col.addView(Ui.text(MainActivity.this, Ui.fa(info), 12, Ui.muted()));
            if (have != null && !have.isEmpty() && done > 0) col.addView(bar(done, have.size()), Ui.fill());
            card.addView(col, Ui.weight());
            card.setOnClickListener(v -> surahScreen(index));
            Ui.springy(card);
            return spaced(card, position);
        }
    }

    private View spaced(View card, int position) {
        FrameLayout f = new FrameLayout(this);
        f.addView(card, -1, -2);
        long age = SystemClock.uptimeMillis() - shownAt;
        if (age < 450 && position < 10) Ui.enter(card, 70 + position * 45, 28);
        return f;
    }

    private ProgressBar bar(int value, int max) {
        ProgressBar p = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(max);
        p.setProgress(value);
        p.setProgressTintList(ColorStateList.valueOf(Ui.accent()));
        return p;
    }

    private void homeMenu() {
        menu(new String[]{"دریافت فهرست همهٔ سوره‌ها", "درباره"}, w -> {
            if (w == 0) indexAll();
            else {
                sheet("صوت و متن دروس از javadi.esra.ir خوانده می‌شود.\nسازنده: حسین شیبه — sheibah.ir",
                    new String[]{"باشد"}, x -> { });
            }
        });
    }

    // ---------- surah ----------

    private void surahScreen(int index) {
        surah = index;
        screen = under = SURAH;
        LinearLayout root = frame("سورهٔ " + repo.surahs.get(index).name, "جلسه‌های تفسیر", true, this::surahMenu);
        LinearLayout actions = Ui.row(this);
        actions.setPadding(dp(8), dp(4), dp(8), 0);
        actions.addView(Ui.chip(this, "پخش پیوسته", -1, Ui.SOLID, this::playSurah), Ui.weight());
        actions.addView(Ui.chip(this, "دانلود همهٔ سوره", Ui.ink(), Ui.PANE,
            () -> confirm("همهٔ " + Ui.fa(rows.size()) + " جلسه دانلود شود؟", this::downloadAll)), Ui.weight());
        root.addView(actions, Ui.fill());
        addList(root);
        addMini(root);
        rows.clear();
        sessionList();
        List<Repo.Session> have = repo.cached(index);
        if (have != null) {
            rows.addAll(have);
            adapter.notifyDataSetChanged();
            if (rows.isEmpty()) say("برای این سوره جلسه‌ای در سایت نیست.");
            int at = 0;
            while (at < rows.size() && repo.done(rows.get(at).url)) at++;
            if (at > 2 && at < rows.size()) list.setSelection(at - 1);
        } else {
            load(false);
        }
        update();
    }

    private void load(boolean refresh) {
        int mine = generation, index = surah;
        say("در حال دریافت فهرست جلسه‌ها…");
        io.execute(() -> {
            try {
                List<Repo.Session> got = repo.sessions(index, refresh, n -> ui.post(() -> {
                    if (mine == generation) say("دریافت شد: " + Ui.fa(n) + " جلسه…");
                }));
                ui.post(() -> {
                    if (mine != generation) return;
                    rows.clear();
                    rows.addAll(got);
                    refreshRows();
                    say(got.isEmpty() ? "برای این سوره جلسه‌ای در سایت نیست." : "");
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (mine == generation) {
                        say("دریافت نشد: " + e.getMessage() + "\nبرای تلاش دوباره اینجا بزنید.");
                        status.setOnClickListener(v -> load(refresh));
                    }
                });
            }
        });
    }

    private void sessionList() {
        states = repo.downloadStates();
        adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) { return sessionRow(rows.get(i), i); }
        };
        list.setAdapter(adapter);
    }

    private void refreshRows() {
        states = repo.downloadStates();
        adapter.notifyDataSetChanged();
    }

    private View sessionRow(Repo.Session s, int position) {
        PlayerService ps = PlayerService.self;
        boolean current = ps != null && ps.current != null && ps.current.url.equals(s.url);
        boolean done = repo.done(s.url);
        int pos = repo.position(s.url), dur = repo.duration(s.url);
        Integer dl = states.get(s.url);
        String info = done ? "✓ شنیده شد" : pos > 0 && dur > 0 ? Ui.time(pos) + " از " + Ui.time(dur) : "";
        if (dl != null) {
            String d = dl == DownloadManager.STATUS_SUCCESSFUL ? "⬇ دانلود شده"
                : dl == DownloadManager.STATUS_FAILED ? "دانلود ناموفق" : "در حال دانلود…";
            info = info.isEmpty() ? d : info + "  •  " + d;
        }
        if (repo.favorite(s.url)) info = "★ " + info;

        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.touch(this, current ? Ui.ACTIVE : Ui.PANE, 20));
        card.setPadding(dp(19), dp(16), dp(19), dp(16));
        card.setOnClickListener(v -> {
            surah = s.surah;
            play(s);
            player(s);
        });
        card.setOnLongClickListener(v -> {
            sessionMenu(s);
            return true;
        });
        Ui.springy(card);
        card.addView(Ui.text(this, Ui.fa(s.title), 15, done ? Ui.muted() : Ui.ink()));
        if (!info.isEmpty()) card.addView(Ui.text(this, info, 12, done ? Ui.accent() : Ui.muted()));
        if (!done && pos > 0 && dur > 0) card.addView(bar(pos, dur), Ui.fill());
        return spaced(card, position);
    }

    private void sessionMenu(Repo.Session s) {
        boolean done = repo.done(s.url), fav = repo.favorite(s.url), dl = states.containsKey(s.url);
        menu(new String[]{dl ? "حذف فایل دانلودشده" : "دانلود", fav ? "حذف نشان" : "نشان کردن",
            done ? "علامت «نشنیده»" : "علامت «شنیده‌شده»", "فرستادن لینک صوت (ADM و…)", "اشتراک لینک صفحه"}, w -> {
            if (w == 0) {
                if (dl) {
                    repo.deleteDownload(s);
                    refreshRows();
                } else download(s);
            } else if (w == 1) {
                repo.setFavorite(s, !fav);
                refreshRows();
            } else if (w == 2) {
                repo.markDone(s, !done);
                refreshRows();
            } else if (w == 3) {
                io.execute(() -> {
                    try {
                        String audio = repo.lesson(s.url).audio;
                        ui.post(() -> share(audio));
                    } catch (Exception e) {
                        ui.post(() -> toast("خطا: " + e.getMessage()));
                    }
                });
            } else share(s.url);
        });
    }

    private void surahMenu() {
        menu(new String[]{"به‌روزرسانی فهرست", "کپی لینک صوت همهٔ سوره (برای ADM)", "توقف کارهای گروهی"}, w -> {
            if (w == 0) load(true);
            else if (w == 1) copyLinks();
            else stopBulk();
        });
    }

    private void playSurah() {
        if (rows.isEmpty()) return;
        Repo.Session next = rows.get(0);
        for (Repo.Session s : rows) {
            if (!repo.done(s.url)) {
                next = s;
                break;
            }
        }
        play(next);
        player(next);
    }

    // ---------- bulk jobs ----------

    private interface Job {
        String run(Repo.Session s) throws Exception;
    }

    /** Runs a job over sessions one by one, reporting in the status line. */
    private void bulk(String label, List<Repo.Session> items, Job job, java.util.function.Consumer<String> end) {
        cancelBulk = false;
        bulk.execute(() -> {
            StringBuilder result = new StringBuilder();
            int done = 0, failed = 0;
            for (Repo.Session s : items) {
                if (cancelBulk) break;
                try {
                    String r = job.run(s);
                    if (r != null) result.append(r).append('\n');
                    done++;
                } catch (Exception e) {
                    failed++;
                }
                String m = label + ": " + Ui.fa(done) + " از " + Ui.fa(items.size())
                    + (failed > 0 ? " (ناموفق " + Ui.fa(failed) + ")" : "");
                ui.post(() -> say(m));
            }
            ui.post(() -> {
                if (end != null) end.accept(result.toString());
                if (adapter != null && screen == SURAH) refreshRows();
            });
        });
    }

    private void stopBulk() {
        cancelBulk = true;
        say("");
    }

    private void downloadAll() {
        bulk("افزودن به دانلود", new ArrayList<>(rows), s -> {
            repo.download(s);
            return null;
        }, x -> toast("به صف دانلود اضافه شد"));
    }

    private void copyLinks() {
        bulk("خواندن لینک‌ها", new ArrayList<>(rows), s -> repo.lesson(s.url).audio, links -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("links", links));
            toast("لینک‌ها کپی شد");
        });
    }

    private void indexAll() {
        cancelBulk = false;
        toast("دریافت فهرست شروع شد؛ برنامه را باز نگه دارید");
        bulk.execute(() -> {
            int failed = 0;
            for (int i = 0; i < repo.surahs.size() && !cancelBulk; i++) {
                try {
                    repo.sessions(i, false, null);
                } catch (Exception e) {
                    failed++;
                }
                String m = "فهرست سوره‌ها: " + Ui.fa(i + 1) + " از ۱۱۴" + (failed > 0 ? " (ناموفق " + Ui.fa(failed) + ")" : "");
                ui.post(() -> {
                    say(m);
                    if (screen == HOME && adapter != null) adapter.notifyDataSetChanged();
                });
            }
        });
    }

    private void download(Repo.Session s) {
        toast("در حال افزودن به دانلود…");
        io.execute(() -> {
            try {
                repo.download(s);
                ui.post(() -> {
                    toast("دانلود شروع شد");
                    if (adapter != null) refreshRows();
                    if (screen == PLAYER) updateChips();
                });
            } catch (Exception e) {
                ui.post(() -> toast("دانلود نشد: " + e.getMessage()));
            }
        });
    }

    // ---------- player ----------

    private void openCurrent() {
        PlayerService ps = PlayerService.self;
        if (ps == null || ps.current == null) return;
        surah = ps.current.surah;
        player(ps.current);
    }

    private void player(Repo.Session s) {
        shown = s;
        screen = PLAYER;
        LinearLayout root = frame("سورهٔ " + repo.surahs.get(s.surah).name, Ui.fa(s.title), true, this::textMenu);

        LinearLayout chips = Ui.row(this);
        chips.setPadding(dp(6), dp(2), dp(6), 0);
        sleepChip = addChip(chips, this::chooseSleep);
        favChip = addChip(chips, () -> {
            repo.setFavorite(shown, !repo.favorite(shown.url));
            updateChips();
        });
        dlChip = addChip(chips, () -> {
            if (repo.downloadStates().containsKey(shown.url)) {
                confirm("فایل دانلودشده حذف شود؟", () -> {
                    repo.deleteDownload(shown);
                    updateChips();
                });
            } else download(shown);
        });
        root.addView(chips, Ui.fill());

        ScrollView scroll = new ScrollView(this);
        lessonText = Ui.text(this, "", repo.prefs.getInt("size", 17), Ui.ink());
        lessonText.setLineSpacing(0, 1.45f);
        lessonText.setTextIsSelectable(true);
        lessonText.setPadding(dp(18), dp(14), dp(18), dp(20));
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.glass(this, Ui.PANE, 24));
        box.setPadding(dp(7), dp(7), dp(7), dp(7));
        scroll.addView(lessonText, -1, -2);
        box.addView(scroll, -1, -1);
        root.addView(box, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout panel = Ui.column(this);
        panel.setBackground(Ui.glass(this, Ui.PANE, 32));
        panel.setPadding(dp(11), dp(15), dp(11), dp(13));
        seek = new SeekBar(this);
        Ui.style(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (user) elapsed.setText(Ui.time(p));
            }
            @Override public void onStartTrackingTouch(SeekBar b) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar b) {
                seeking = false;
                if (isShownPlaying()) PlayerService.self.seekTo(b.getProgress());
            }
        });
        panel.addView(seek, Ui.fill());
        LinearLayout times = Ui.row(this);
        times.setPadding(dp(14), 0, dp(14), 0);
        elapsed = Ui.text(this, "", 12, Ui.muted());
        total = Ui.text(this, "", 12, Ui.muted());
        total.setGravity(Gravity.END);
        times.addView(elapsed, Ui.weight());
        times.addView(total, Ui.weight());
        panel.addView(times, Ui.fill());

        LinearLayout keys = Ui.row(this);
        keys.setGravity(Gravity.CENTER);
        keys.addView(new Ui.Icon(this, Ui.Icon.PREV, Ui.ink(), () -> send(PlayerService.PREV)), dp(58), dp(64));
        keys.addView(skip("۱۵−", -15000), dp(58), dp(48));
        bigPlay = new Ui.Icon(this, Ui.Icon.PLAY, -1, () -> {
            if (isShownPlaying()) send(PlayerService.TOGGLE);
            else play(shown);
        });
        bigPlay.setBackground(Ui.touch(this, Ui.SOLID, 50));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(100), dp(100));
        p.setMargins(dp(2), 0, dp(2), 0);
        keys.addView(bigPlay, p);
        keys.addView(skip("۳۰+", 30000), dp(58), dp(48));
        keys.addView(new Ui.Icon(this, Ui.Icon.NEXT, Ui.ink(), () -> send(PlayerService.NEXT)), dp(58), dp(64));
        panel.addView(keys, Ui.fill());
        LinearLayout tools = Ui.row(this);
        tools.setPadding(0, dp(2), 0, 0);
        tools.addView(skip("۱ دقیقه عقب", -60000), Ui.weight());
        tools.addView(step("−", -0.25f), dp(50), dp(50));
        speedChip = Ui.chip(this, "", Ui.accent(), Ui.ACTIVE, this::chooseSpeed);
        speedChip.setPadding(0, 0, 0, 0);
        flat(speedChip);
        speedChip.setTextSize(18);
        tools.addView(speedChip, dp(80), dp(50));
        tools.addView(step("+", 0.25f), dp(50), dp(50));
        tools.addView(skip("۱ دقیقه جلو", 60000), Ui.weight());
        panel.addView(tools, Ui.fill());
        LinearLayout.LayoutParams pp = Ui.fill();
        pp.setMargins(dp(4), 0, dp(4), dp(4));
        root.addView(panel, pp);
        if (SystemClock.uptimeMillis() - shownAt < 450) Ui.enter(panel, 120, 90);

        updateChips();
        loadText(s);
        update();
    }

    private TextView addChip(LinearLayout row, Runnable action) {
        TextView t = Ui.chip(this, "", Ui.ink(), Ui.PANE, action);
        t.setPadding(dp(8), dp(13), dp(8), dp(13));
        t.setTextSize(13);
        row.addView(t, Ui.weight());
        return t;
    }

    private TextView skip(String label, int ms) {
        TextView t = Ui.chip(this, label, Ui.ink(), Ui.PANE, () -> {
            if (isShownPlaying()) PlayerService.self.seekBy(ms);
        });
        flat(t);
        t.setPadding(0, dp(8), 0, dp(8));
        t.setTextSize(Math.abs(ms) == 60000 ? 13 : 16);
        return t;
    }

    private TextView step(String label, float by) {
        TextView t = Ui.chip(this, label, Ui.ink(), Ui.PANE, () ->
            setSpeed(Math.max(0.5f, Math.min(3f, repo.prefs.getFloat("speed", 1f) + by))));
        flat(t);
        t.setPadding(0, 0, 0, 0);
        t.setTextSize(22);
        return t;
    }

    private void setSpeed(float value) {
        if (PlayerService.self != null) PlayerService.self.setSpeed(value);
        else repo.prefs.edit().putFloat("speed", value).apply();
        updateChips();
    }

    private void flat(View v) {
        android.util.TypedValue value = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true);
        v.setBackgroundResource(value.resourceId);
    }

    private void updateChips() {
        if (screen != PLAYER) return;
        PlayerService ps = PlayerService.self;
        float speed = repo.prefs.getFloat("speed", 1f);
        speedChip.setText(Ui.fa(speed == (int) speed ? String.valueOf((int) speed) : String.valueOf(speed)) + "×");
        sleepChip.setText(ps != null && ps.sleepAtEnd ? "خواب: آخر جلسه"
            : ps != null && ps.sleepAt > 0
            ? "خواب: " + Ui.fa((ps.sleepAt - System.currentTimeMillis()) / 60000 + 1) + "′" : "تایمر خواب");
        favChip.setText(repo.favorite(shown.url) ? "★ نشان‌شده" : "☆ نشان");
        Integer state = repo.downloadStates().get(shown.url);
        dlChip.setText(state == null ? "⬇ دانلود" : state == DownloadManager.STATUS_SUCCESSFUL ? "✓ دانلود شده"
            : state == DownloadManager.STATUS_FAILED ? "تلاش دوباره" : "در حال دانلود");
    }

    private void loadText(Repo.Session s) {
        int mine = generation;
        lessonText.setText("در حال دریافت متن جلسه…");
        io.execute(() -> {
            try {
                String html = repo.lesson(s.url).text;
                CharSequence text = html.isEmpty() ? "برای این جلسه متنی در سایت نیست."
                    : Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY);
                ui.post(() -> {
                    if (mine == generation) lessonText.setText(text);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (mine != generation) return;
                    lessonText.setTextIsSelectable(false);
                    lessonText.setText("متن دریافت نشد: " + e.getMessage() + "\nبرای تلاش دوباره اینجا بزنید.");
                    lessonText.setOnClickListener(v -> player(s));
                });
            }
        });
    }

    private void textMenu() {
        menu(new String[]{"قلم بزرگ‌تر", "قلم کوچک‌تر", "کپی متن جلسه", "اشتراک لینک صفحه"}, w -> {
            int size = repo.prefs.getInt("size", 17);
            if (w < 2) {
                size = Math.max(13, Math.min(30, size + (w == 0 ? 2 : -2)));
                repo.prefs.edit().putInt("size", size).apply();
                lessonText.setTextSize(size);
            } else if (w == 2) {
                getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("text", lessonText.getText().toString()));
                toast("متن کپی شد");
            } else share(shown.url);
        });
    }

    private void chooseSpeed() {
        float[] values = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f};
        menu(new String[]{"۰٫۵", "۰٫۷۵", "۱", "۱٫۲۵", "۱٫۵", "۱٫۷۵", "۲", "۲٫۵", "۳"}, w -> setSpeed(values[w]));
    }

    private void chooseSleep() {
        PlayerService ps = PlayerService.self;
        if (ps == null) {
            toast("اول پخش را شروع کنید");
            return;
        }
        int[] minutes = {0, 15, 30, 45, 60};
        menu(new String[]{"خاموش", "۱۵ دقیقه", "۳۰ دقیقه", "۴۵ دقیقه", "۶۰ دقیقه", "پایان همین جلسه"}, w -> {
            ps.sleepAtEnd = w == 5;
            ps.sleepAt = w > 0 && w < 5 ? System.currentTimeMillis() + minutes[w] * 60000L : 0;
            updateChips();
        });
    }

    // ---------- playback glue ----------

    private boolean isShownPlaying() {
        PlayerService ps = PlayerService.self;
        return ps != null && ps.current != null && shown != null && ps.current.url.equals(shown.url);
    }

    private void play(Repo.Session s) {
        start(new Intent(this, PlayerService.class).setAction(PlayerService.PLAY)
            .putExtra("url", s.url).putExtra("title", s.title).putExtra("surah", s.surah));
    }

    private void send(String action) {
        if (PlayerService.self != null) start(new Intent(this, PlayerService.class).setAction(action));
    }

    private void start(Intent i) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    private void update() {
        PlayerService ps = PlayerService.self;
        boolean has = ps != null && ps.current != null;
        // follow the player when it moves to another session by itself
        if (has && !ps.current.url.equals(followed)) {
            boolean wasShown = screen == PLAYER && shown != null && shown.url.equals(followed);
            followed = ps.current.url;
            if (wasShown) {
                surah = ps.current.surah;
                player(ps.current);
                return;
            }
            if (adapter != null) adapter.notifyDataSetChanged();
        }
        if (mini != null) {
            if (has && mini.getVisibility() != View.VISIBLE) Ui.enter(mini, 0, 70);
            mini.setVisibility(has ? View.VISIBLE : View.GONE);
            if (has) {
                miniTitle.setText(ps.loading ? "در حال بارگیری…" : Ui.fa(ps.current.title));
                miniPlay.kind(ps.playing() ? Ui.Icon.PAUSE : Ui.Icon.PLAY);
            }
        }
        if (screen == PLAYER && bigPlay != null) {
            boolean mine = isShownPlaying();
            int pos = mine && ps.ready ? ps.position() : repo.position(shown.url);
            int dur = mine && ps.ready ? ps.duration() : repo.duration(shown.url);
            bigPlay.kind(mine && ps.playing() ? Ui.Icon.PAUSE : Ui.Icon.PLAY);
            bigPlay.pulsing(mine && ps.playing());
            seek.setMax(Math.max(dur, 1));
            if (!seeking) {
                seek.setProgress(pos);
                elapsed.setText(mine && ps.loading ? "در حال بارگیری…" : Ui.time(pos));
            }
            total.setText(Ui.time(dur));
            if (++frames % 4 == 0) updateChips();
        }
    }

    // ---------- small helpers ----------

    private interface Choice {
        void pick(int which);
    }

    private void menu(String[] items, Choice choice) {
        sheet(null, items, choice);
    }

    private void confirm(String question, Runnable yes) {
        sheet(question, new String[]{"بله", "خیر"}, w -> {
            if (w == 0) yes.run();
        });
    }

    private void sheet(String title, String[] items, Choice choice) {
        Dialog d = new Dialog(this, Ui.dark ? android.R.style.Theme_Material_Dialog
            : android.R.style.Theme_Material_Light_Dialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = Ui.column(this);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable back = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            Ui.dark ? new int[]{0xF21B302C, 0xF20F1C22} : new int[]{0xF2FFFFFF, 0xF2EAF5F1});
        back.setCornerRadius(dp(28));
        back.setStroke(dp(1), Ui.dark ? 0x40FFFFFF : 0xFFFFFFFF);
        box.setBackground(back);
        box.setPadding(dp(10), dp(12), dp(10), dp(12));
        if (title != null) {
            TextView t = Ui.text(this, title, 16, Ui.ink());
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(14), dp(10), dp(14), dp(14));
            box.addView(t, Ui.fill());
        }
        for (int i = 0; i < items.length; i++) {
            int which = i;
            TextView t = Ui.chip(this, items[i], Ui.ink(), Ui.PANE, () -> {
                d.dismiss();
                choice.pick(which);
            });
            box.addView(t, Ui.fill());
            Ui.enter(t, 60 + i * 35, 18);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        d.setContentView(scroll);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(.35f);
        if (Build.VERSION.SDK_INT >= 31) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            w.getAttributes().setBlurBehindRadius(dp(18));
        }
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.y = dp(10);
        w.setAttributes(lp);
        d.show();
        w.setLayout(getResources().getDisplayMetrics().widthPixels - dp(20), -2);
        Ui.enter(scroll, 0, 60);
    }

    private void share(String text) {
        startActivity(Intent.createChooser(
            new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "ارسال"));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
