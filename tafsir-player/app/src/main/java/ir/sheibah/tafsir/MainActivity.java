package ir.sheibah.tafsir;

import android.app.Activity;
import android.app.AlertDialog;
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
        getWindow().setStatusBarColor(Ui.PRIMARY_DARK);
        getWindow().setNavigationBarColor(Ui.bg());
        getWindow().getDecorView().setSystemUiVisibility(Ui.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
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
        root.setBackgroundColor(Ui.bg());
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.PRIMARY);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        if (back) bar.addView(new Ui.Icon(this, Ui.Icon.BACK, -1, this::onBackPressed), dp(48), dp(48));
        LinearLayout titles = Ui.column(this);
        titles.setPadding(dp(10), 0, dp(10), 0);
        titles.addView(Ui.oneLine(Ui.text(this, title, 19, -1)));
        if (subtitle != null) titles.addView(Ui.oneLine(Ui.text(this, subtitle, 12, 0xCCFFFFFF)));
        bar.addView(titles, Ui.weight());
        if (menu != null) bar.addView(new Ui.Icon(this, Ui.Icon.MORE, -1, menu), dp(48), dp(48));
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(62)));
        setContentView(root);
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
        list.setClipToPadding(false);
        list.setPadding(dp(10), dp(4), dp(10), dp(8));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void say(String message) {
        if (status == null) return;
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void addMini(LinearLayout root) {
        mini = Ui.row(this);
        mini.setBackground(Ui.touch(this, Ui.card(), 0));
        mini.setElevation(dp(8));
        mini.setPadding(dp(14), dp(6), dp(8), dp(6));
        miniTitle = Ui.oneLine(Ui.text(this, "", 14, Ui.ink()));
        mini.addView(miniTitle, Ui.weight());
        mini.addView(new Ui.Icon(this, Ui.Icon.PREV, Ui.accent(), () -> send(PlayerService.PREV)), dp(44), dp(48));
        miniPlay = new Ui.Icon(this, Ui.Icon.PLAY, Ui.accent(), () -> send(PlayerService.TOGGLE));
        mini.addView(miniPlay, dp(52), dp(52));
        mini.addView(new Ui.Icon(this, Ui.Icon.NEXT, Ui.accent(), () -> send(PlayerService.NEXT)), dp(44), dp(48));
        mini.setOnClickListener(v -> openCurrent());
        mini.setVisibility(View.GONE);
        root.addView(mini, Ui.fill());
    }

    // ---------- home ----------

    private void home() {
        screen = under = HOME;
        LinearLayout root = frame("تفسیر تسنیم", "دروس تفسیر آیت‌الله جوادی آملی", false, this::homeMenu);

        LinearLayout tabs = Ui.row(this);
        tabs.setPadding(dp(10), dp(8), dp(10), dp(4));
        String[] names = {"سوره‌ها", "دانلودها", "نشان‌شده‌ها"};
        for (int i = 0; i < names.length; i++) {
            int n = i;
            LinearLayout.LayoutParams p = Ui.weight();
            p.setMargins(dp(3), 0, dp(3), 0);
            tabs.addView(Ui.chip(this, names[i], tab == i ? -1 : Ui.ink(), tab == i ? Ui.PRIMARY : Ui.card(),
                () -> { tab = n; home(); }), p);
        }
        root.addView(tabs, Ui.fill());

        Repo.Session last = repo.last();
        if (last != null && tab == 0) {
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.touch(this, Ui.PRIMARY_DARK, 14));
            card.setPadding(dp(16), dp(10), dp(16), dp(12));
            card.addView(Ui.text(this, "ادامهٔ شنیدن", 12, Ui.GOLD));
            card.addView(Ui.oneLine(Ui.text(this, Ui.fa(last.title), 15, -1)));
            card.setOnClickListener(v -> {
                surah = last.surah;
                play(last);
                player(last);
            });
            LinearLayout.LayoutParams p = Ui.fill();
            p.setMargins(dp(13), dp(6), dp(13), dp(2));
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
            search.setBackground(Ui.round(this, Ui.card(), 12));
            search.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout.LayoutParams p = Ui.fill();
            p.setMargins(dp(13), dp(6), dp(13), dp(2));
            root.addView(search, p);
            addList(root);
            SurahAdapter a = new SurahAdapter();
            adapter = a;
            a.filter(query);
            list.setAdapter(a);
            list.setOnItemClickListener((pa, v, i, id) -> surahScreen(a.shown.get(i)));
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
            card.setBackground(Ui.round(MainActivity.this, Ui.card(), 14));
            card.setPadding(dp(12), dp(11), dp(12), dp(11));
            TextView num = Ui.text(MainActivity.this, Ui.fa(s.number), 14, Ui.accent());
            num.setGravity(Gravity.CENTER);
            num.setBackground(Ui.round(MainActivity.this, Ui.bg(), 20));
            card.addView(num, dp(40), dp(40));
            LinearLayout col = Ui.column(MainActivity.this);
            col.setPadding(dp(12), 0, dp(12), 0);
            col.addView(Ui.text(MainActivity.this, "سورهٔ " + s.name, 17, Ui.ink()));
            if (!info.isEmpty()) col.addView(Ui.text(MainActivity.this, Ui.fa(info), 12, Ui.muted()));
            if (have != null && !have.isEmpty() && done > 0) col.addView(bar(done, have.size()), Ui.fill());
            card.addView(col, Ui.weight());
            return spaced(card);
        }
    }

    private View spaced(View card) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(3), dp(4), dp(3), dp(4));
        f.addView(card, -1, -2);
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
        menu(new String[]{"دریافت فهرست همهٔ سوره‌ها", Ui.dark ? "حالت روشن" : "حالت تاریک", "درباره"}, w -> {
            if (w == 0) indexAll();
            else if (w == 1) {
                repo.prefs.edit().putBoolean("dark", !Ui.dark).apply();
                recreate();
            } else {
                new AlertDialog.Builder(this).setTitle("درباره")
                    .setMessage("صوت و متن دروس از javadi.esra.ir خوانده می‌شود.\nسازنده: حسین شیبه — sheibah.ir")
                    .setPositiveButton("باشد", null).show();
            }
        });
    }

    // ---------- surah ----------

    private void surahScreen(int index) {
        surah = index;
        screen = under = SURAH;
        LinearLayout root = frame("سورهٔ " + repo.surahs.get(index).name, "جلسه‌های تفسیر", true, this::surahMenu);
        LinearLayout actions = Ui.row(this);
        actions.setPadding(dp(10), dp(8), dp(10), dp(2));
        LinearLayout.LayoutParams p = Ui.weight();
        p.setMargins(dp(3), 0, dp(3), 0);
        actions.addView(Ui.chip(this, "پخش پیوسته", -1, Ui.PRIMARY, this::playSurah), p);
        p = Ui.weight();
        p.setMargins(dp(3), 0, dp(3), 0);
        actions.addView(Ui.chip(this, "دانلود همهٔ سوره", Ui.ink(), Ui.card(),
            () -> confirm("همهٔ " + Ui.fa(rows.size()) + " جلسه دانلود شود؟", this::downloadAll)), p);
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
            @Override public View getView(int i, View old, ViewGroup parent) { return sessionRow(rows.get(i)); }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            surah = rows.get(i).surah;
            play(rows.get(i));
            player(rows.get(i));
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            sessionMenu(rows.get(i));
            return true;
        });
    }

    private void refreshRows() {
        states = repo.downloadStates();
        adapter.notifyDataSetChanged();
    }

    private View sessionRow(Repo.Session s) {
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
        card.setBackground(Ui.round(this, current ? (Ui.dark ? 0xFF1F3A34 : 0xFFDDF0EB) : Ui.card(), 14));
        card.setPadding(dp(14), dp(11), dp(14), dp(11));
        card.addView(Ui.text(this, Ui.fa(s.title), 15, done ? Ui.muted() : Ui.ink()));
        if (!info.isEmpty()) card.addView(Ui.text(this, info, 12, done ? Ui.accent() : Ui.muted()));
        if (!done && pos > 0 && dur > 0) card.addView(bar(pos, dur), Ui.fill());
        return spaced(card);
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
        chips.setPadding(dp(8), dp(8), dp(8), dp(4));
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
        lessonText.setPadding(dp(18), dp(14), dp(18), dp(24));
        lessonText.setBackground(Ui.round(this, Ui.card(), 14));
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(10), dp(4), dp(10), dp(8));
        box.addView(lessonText, -1, -2);
        scroll.addView(box);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout panel = Ui.column(this);
        panel.setBackgroundColor(Ui.card());
        panel.setElevation(dp(10));
        panel.setPadding(dp(8), dp(8), dp(8), dp(10));
        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(Ui.accent()));
        seek.setThumbTintList(ColorStateList.valueOf(Ui.accent()));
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
        bigPlay.setBackground(Ui.touch(this, Ui.PRIMARY, 36));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(72), dp(72));
        p.setMargins(dp(8), 0, dp(8), 0);
        keys.addView(bigPlay, p);
        keys.addView(skip("۳۰+", 30000), dp(58), dp(48));
        keys.addView(new Ui.Icon(this, Ui.Icon.NEXT, Ui.ink(), () -> send(PlayerService.NEXT)), dp(58), dp(64));
        panel.addView(keys, Ui.fill());
        LinearLayout tools = Ui.row(this);
        tools.setPadding(0, dp(8), 0, 0);
        tools.addView(skip("۱ دقیقه عقب", -60000), Ui.weight());
        tools.addView(step("−", -0.25f), dp(48), dp(40));
        speedChip = Ui.chip(this, "", Ui.accent(), Ui.card(), this::chooseSpeed);
        speedChip.setPadding(0, 0, 0, 0);
        tools.addView(speedChip, dp(84), dp(40));
        tools.addView(step("+", 0.25f), dp(48), dp(40));
        tools.addView(skip("۱ دقیقه جلو", 60000), Ui.weight());
        panel.addView(tools, Ui.fill());
        root.addView(panel, Ui.fill());

        updateChips();
        loadText(s);
        update();
    }

    private TextView addChip(LinearLayout row, Runnable action) {
        TextView t = Ui.chip(this, "", Ui.ink(), Ui.card(), action);
        t.setPadding(dp(4), dp(9), dp(4), dp(9));
        t.setTextSize(13);
        LinearLayout.LayoutParams p = Ui.weight();
        p.setMargins(dp(3), 0, dp(3), 0);
        row.addView(t, p);
        return t;
    }

    private TextView skip(String label, int ms) {
        TextView t = Ui.chip(this, label, Ui.ink(), Ui.card(), () -> {
            if (isShownPlaying()) PlayerService.self.seekBy(ms);
        });
        t.setPadding(0, dp(8), 0, dp(8));
        t.setTextSize(Math.abs(ms) == 60000 ? 13 : 16);
        return t;
    }

    private TextView step(String label, float by) {
        TextView t = Ui.chip(this, label, Ui.ink(), Ui.bg(), () ->
            setSpeed(Math.max(0.5f, Math.min(3f, repo.prefs.getFloat("speed", 1f) + by))));
        t.setPadding(0, 0, 0, 0);
        t.setTextSize(22);
        return t;
    }

    private void setSpeed(float value) {
        if (PlayerService.self != null) PlayerService.self.setSpeed(value);
        else repo.prefs.edit().putFloat("speed", value).apply();
        updateChips();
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
        new AlertDialog.Builder(this).setItems(items, (d, w) -> choice.pick(w)).show();
    }

    private void confirm(String question, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(question)
            .setPositiveButton("بله", (d, w) -> yes.run()).setNegativeButton("خیر", null).show();
    }

    private void share(String text) {
        startActivity(Intent.createChooser(
            new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "ارسال"));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
