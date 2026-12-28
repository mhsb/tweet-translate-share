package ir.sheibah.tafsir;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.URLUtil;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final String HOME =
        "https://javadi.esra.ir/%D8%A2%D8%B1%D8%B4%DB%8C%D9%88-%D8%AF%D8%B1%D9%88%D8%B3-%D8%AA%D9%81%D8%B3%DB%8C%D8%B1";
    private static final int MAX_PAGES = 8000;

    // Returns audio links (f), lesson links (s), paging links (p) and surah lists (c).
    private static final String SCAN =
        "(function(){var f=[],s=[],p=[],c=[],h=document.querySelector('h1,h2'),"
        + "page=((h&&h.innerText)||document.title).trim();"
        + "function isAudio(u){return /\\.(mp3|m4a|ogg|wma|aac)(\\?|\\/|$)/i.test(u)"
        + "||(/\\/documents\\//.test(u)&&!/\\.(jpe?g|png|gif|webp|svg|pdf|docx?|css|js)/i.test(u)&&!/imageThumbnail|img_id/.test(u));}"
        + "document.querySelectorAll('a,audio,source,video,[data-src],[data-url],[data-mp3]').forEach(function(e){"
        + "var raw=e.getAttribute('href')||e.getAttribute('src')||e.getAttribute('data-src')"
        + "||e.getAttribute('data-url')||e.getAttribute('data-mp3');if(!raw)return;"
        + "var u;try{u=new URL(raw,location.href).href;}catch(x){return;}if(u.indexOf('http')!==0)return;"
        + "if(isAudio(u)){var n=e,t='';for(var i=0;i<6&&n;i++){var m=(n.innerText||'').match(/[^\\n]*جلسه[^\\n]*/g);"
        + "if(m&&m.length===1){t=m[0].trim();break;}n=n.parentElement;}f.push({u:u,t:t||page});return;}"
        + "if(u.indexOf(location.origin)!==0)return;u=u.split('#')[0];var x=e.innerText||'';"
        + "if(/[?&_](cur|delta)=|_cur=|_delta=/.test(u))p.push(u);"
        + "else if(/جلسه/.test(x))s.push(u);"
        + "else if(/سوره/.test(x))c.push(u);});"
        + "return JSON.stringify({f:f,s:s,p:p,c:c});})()";

    // Lists what a page really contains, to diagnose pages where no audio is found.
    private static final String REPORT =
        "(function(){var r=[location.href];document.querySelectorAll('a,audio,source,video,iframe,embed,[data-src],[data-url]')"
        + ".forEach(function(e){var u=e.getAttribute('href')||e.getAttribute('src')||e.getAttribute('data-src')||e.getAttribute('data-url')||'';"
        + "if(e.tagName!=='A'||/documents|mp3|audio|sound|voice|download|player|file|دانلود|صوت/i.test(u+' '+(e.innerText||'')))"
        + "r.push(e.tagName+' '+u+' '+(e.innerText||'').trim().slice(0,40));});return r.slice(0,120).join('\\n');})()";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();
    private final List<String> rows = new ArrayList<>();
    private WebView web;
    private ListView list;
    private ArrayAdapter<String> adapter;
    private TextView status, now;
    private Button crawlButton;
    private boolean crawling, paused, wholeArchive;
    private final Set<String> lessons = new HashSet<>();
    private int visited, failed;
    private String current;

    private final Runnable scanTask = () -> scan(crawling);
    private final Runnable timeout = () -> { if (crawling) { failed++; step(); } };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            now.setText(PlayerService.self == null ? "" : PlayerService.self.status());
            ui.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.load(this);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        } else if (Build.VERSION.SDK_INT < 29) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, 1);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout tabs = row(root);
        button(tabs, "سایت", () -> showList(false));
        button(tabs, "فهرست", () -> showList(true));
        crawlButton = button(tabs, "جمع‌آوری", () -> toggleCrawl(false));
        button(tabs, "بیشتر", this::menu);

        status = new TextView(this);
        status.setPadding(16, 8, 16, 8);
        root.addView(status);

        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                ui.removeCallbacks(scanTask);
                ui.postDelayed(scanTask, 2000);
            }
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.matches("(?i).*\\.(mp3|m4a|ogg|wma|aac)(\\?.*|/.*)?$")) {
                    ui.post(() -> { if (Store.add(u, v.getTitle() == null ? u : v.getTitle()) != null) changed(); });
                }
                return null;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame() && !crawling) status.setText("صفحه باز نشد: " + e.getDescription());
            }
        });
        web.setDownloadListener((url, ua, disposition, mime, length) -> {
            if (Store.add(url, URLUtil.guessFileName(url, disposition, mime)) != null) changed();
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> send(PlayerService.PLAY, i));
        list.setOnItemLongClickListener((p, v, i, id) -> { itemMenu(Store.items.get(i)); return true; });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        now = new TextView(this);
        now.setPadding(16, 8, 16, 8);
        now.setMaxLines(2);
        root.addView(now);

        LinearLayout controls = row(root);
        button(controls, "قبلی", () -> send(PlayerService.PREV, 0));
        button(controls, "‎-15", () -> { if (PlayerService.self != null) PlayerService.self.seekBy(-15000); });
        button(controls, "⏯", () -> send(PlayerService.TOGGLE, 0));
        button(controls, "‎+15", () -> { if (PlayerService.self != null) PlayerService.self.seekBy(15000); });
        button(controls, "بعدی", () -> send(PlayerService.NEXT, 0));
        button(controls, "سرعت", () -> {
            if (PlayerService.self != null) toast("سرعت " + PlayerService.self.nextSpeed());
        });

        setContentView(root);
        showList(false);
        refresh();
        web.loadUrl(HOME);
        ui.post(tick);
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        parent.addView(r);
        return r;
    }

    private Button button(LinearLayout row, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(v -> action.run());
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }

    private void showList(boolean show) {
        list.setVisibility(show ? View.VISIBLE : View.GONE);
        web.setVisibility(show ? View.GONE : View.VISIBLE);
    }

    private void refresh() {
        rows.clear();
        for (Store.Item it : Store.items) rows.add((it.downloadId >= 0 ? "⬇ " : "") + it.title);
        adapter.notifyDataSetChanged();
        status.setText(Store.items.size() + " فایل"
            + (crawling ? "، " + visited + " صفحه دیده شد، " + queue.size() + " در صف، " + failed + " ناموفق" : ""));
    }

    private void changed() {
        Store.save(this);
        refresh();
    }

    // ---------- collecting ----------

    private void scan(boolean follow) {
        web.evaluateJavascript(SCAN, value -> {
            try {
                JSONObject o = new JSONObject((String) new JSONTokener(value).nextValue());
                JSONArray f = o.getJSONArray("f");
                for (int i = 0; i < f.length(); i++) {
                    JSONObject x = f.getJSONObject(i);
                    Store.add(x.getString("u"), x.getString("t"));
                }
                // A lesson page is a leaf: do not wander to its neighbours.
                if (follow && crawling && !lessons.contains(current)) {
                    enqueue(o.getJSONArray("p"), false);
                    if (wholeArchive) enqueue(o.getJSONArray("c"), false);
                    enqueue(o.getJSONArray("s"), true); // lessons go first
                }
            } catch (Exception ignored) { }
            changed();
            if (follow && crawling) step();
        });
    }

    private void enqueue(JSONArray links, boolean lesson) throws org.json.JSONException {
        List<String> fresh = new ArrayList<>();
        for (int i = 0; i < links.length(); i++) {
            String u = links.getString(i);
            if (seen.size() < MAX_PAGES && seen.add(u)) fresh.add(u);
        }
        if (lesson) {
            lessons.addAll(fresh);
            for (int i = fresh.size() - 1; i >= 0; i--) queue.addFirst(fresh.get(i));
        } else {
            queue.addAll(fresh);
        }
    }

    private void step() {
        ui.removeCallbacks(timeout);
        ui.removeCallbacks(scanTask);
        String next = queue.poll();
        if (next == null) {
            stopCrawl(false);
            toast("تمام شد");
            return;
        }
        visited++;
        current = next;
        web.loadUrl(next);
        ui.postDelayed(timeout, 45000);
    }

    private void toggleCrawl(boolean all) {
        if (crawling) {
            stopCrawl(true);
            return;
        }
        crawling = true;
        crawlButton.setText("توقف");
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (paused) {
            paused = false;
            step();
        } else {
            queue.clear();
            seen.clear();
            lessons.clear();
            wholeArchive = all;
            visited = failed = 0;
            current = web.getUrl();
            seen.add(current);
            scan(true);
        }
    }

    private void stopCrawl(boolean keepQueue) {
        crawling = false;
        paused = keepQueue && !queue.isEmpty();
        ui.removeCallbacks(timeout);
        crawlButton.setText(paused ? "ادامه" : "جمع‌آوری");
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refresh();
    }

    // ---------- download / export ----------

    private void menu() {
        String[] m = {"دانلود همه در همین برنامه", "کپی همهٔ لینک‌ها (برای ADM)",
            "ارسال فهرست لینک‌ها", "پاک کردن فهرست",
            "جمع‌آوری کل آرشیو (چند ساعت)", "گزارش این صفحه (رفع اشکال)"};
        new AlertDialog.Builder(this).setItems(m, (d, w) -> {
            if (w == 0) {
                int n = 0;
                for (Store.Item it : Store.items) if (it.downloadId < 0 && download(it)) n++;
                changed();
                toast(n + " فایل در صف دانلود");
            } else if (w == 1) {
                getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("links", allLinks()));
                toast("کپی شد");
            } else if (w == 2) {
                share(allLinks(), null);
            } else if (w == 3) {
                Store.clear(this);
                refresh();
            } else if (w == 4) {
                if (!crawling) { paused = false; toggleCrawl(true); }
            } else {
                web.evaluateJavascript(REPORT, value -> {
                    try {
                        String text = (String) new JSONTokener(value).nextValue();
                        getSystemService(ClipboardManager.class)
                            .setPrimaryClip(ClipData.newPlainText("report", text));
                        share(text, null);
                    } catch (Exception e) {
                        toast("گزارش ساخته نشد");
                    }
                });
            }
        }).show();
    }

    private void itemMenu(Store.Item it) {
        String[] m = {"دانلود", "فرستادن به ADM"};
        new AlertDialog.Builder(this).setTitle(it.title).setItems(m, (d, w) -> {
            if (w == 0) {
                if (download(it)) changed();
            } else {
                String adm = installed("com.dv.adm.pay") ? "com.dv.adm.pay"
                    : installed("com.dv.adm") ? "com.dv.adm" : null;
                share(it.url, adm);
            }
        }).show();
    }

    private boolean installed(String pkg) {
        return getPackageManager().getLaunchIntentForPackage(pkg) != null
            || new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(pkg)
                .resolveActivity(getPackageManager()) != null;
    }

    private void share(String text, String pkg) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(pkg != null ? i.setPackage(pkg) : Intent.createChooser(i, "ارسال"));
        } catch (Exception e) {
            toast("ارسال نشد؛ لینک‌ها را کپی کنید");
        }
    }

    private String allLinks() {
        StringBuilder s = new StringBuilder();
        for (Store.Item it : Store.items) s.append(it.url).append('\n');
        return s.toString();
    }

    private boolean download(Store.Item it) {
        try {
            String clean = it.title.replaceAll("[\\\\/:*?\"<>|\\n\\r]", " ").trim();
            if (clean.length() > 60) clean = clean.substring(0, 60);
            String name = clean + " " + Integer.toHexString(it.url.hashCode()) + ".mp3";
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(it.url))
                .setTitle(it.title)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Tafsir/" + name);
            it.downloadId = getSystemService(DownloadManager.class).enqueue(r);
            return true;
        } catch (Exception e) {
            toast("دانلود نشد: " + e.getMessage());
            return false;
        }
    }

    // ---------- misc ----------

    private void send(String action, int index) {
        Intent i = new Intent(this, PlayerService.class).setAction(action).putExtra("index", index);
        if (!PlayerService.PLAY.equals(action) && PlayerService.self == null) return;
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override public void onBackPressed() {
        if (web.getVisibility() == View.VISIBLE && web.canGoBack() && !crawling) web.goBack();
        else moveTaskToBack(true);
    }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        web.destroy();
        super.onDestroy();
    }
}
