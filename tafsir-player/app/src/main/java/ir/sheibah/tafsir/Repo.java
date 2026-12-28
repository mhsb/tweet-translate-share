package ir.sheibah.tafsir;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Surah list, cached sessions and lessons, progress, bookmarks and downloads. */
final class Repo {
    static final class Surah {
        String id, name;
        int number;
    }

    static final class Session {
        String url, title;
        int surah;
    }

    static final class Lesson {
        String audio, text;
    }

    private static final String HOME =
        "https://javadi.esra.ir/%D8%A2%D8%B1%D8%B4%DB%8C%D9%88-%D8%AF%D8%B1%D9%88%D8%B3-%D8%AA%D9%81%D8%B3%DB%8C%D8%B1";

    private static Repo instance;
    static synchronized Repo get(Context c) {
        if (instance == null) instance = new Repo(c.getApplicationContext());
        return instance;
    }

    final Context app;
    final SharedPreferences prefs;
    final List<Surah> surahs = new ArrayList<>();
    private final Map<Integer, List<Session>> cache = new HashMap<>();

    private Repo(Context c) {
        app = c;
        prefs = c.getSharedPreferences("tafsir2", Context.MODE_PRIVATE);
        try (InputStream in = c.getAssets().open("surahs.json")) {
            JSONArray a = new JSONArray(readAll(in));
            for (int i = 0; i < a.length(); i++) {
                Surah s = new Surah();
                s.id = a.getJSONArray(i).getString(0);
                String n = a.getJSONArray(i).getString(1);
                s.number = Integer.parseInt(n.substring(0, 3));
                s.name = n.substring(3).replace("سوره مبارکه", "").replace("سوره مباركه", "").trim();
                surahs.add(s);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- files and network ----------

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String fetch(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(40000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TafsirPlayer");
        c.setRequestProperty("Accept-Language", "fa");
        try {
            if (c.getResponseCode() != 200) throw new IOException("پاسخ سایت: " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                return readAll(in);
            }
        } finally {
            c.disconnect();
        }
    }

    private File file(String name) {
        return new File(app.getFilesDir(), name);
    }

    private String load(String name) {
        try (InputStream in = new FileInputStream(file(name))) {
            return readAll(in);
        } catch (IOException e) {
            return null;
        }
    }

    private void write(String name, String data) {
        File tmp = file(name + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        tmp.renameTo(file(name));
    }

    // ---------- sessions and lessons ----------

    /** Sessions already on the phone, or null. */
    synchronized List<Session> cached(int surah) {
        List<Session> list = cache.get(surah);
        if (list != null) return list;
        String data = load("s" + surah + ".json");
        if (data == null) return null;
        try {
            JSONArray a = new JSONArray(data);
            list = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                Session s = new Session();
                s.url = a.getJSONObject(i).getString("u");
                s.title = a.getJSONObject(i).getString("t");
                s.surah = surah;
                list.add(s);
            }
            cache.put(surah, list);
            return list;
        } catch (Exception e) {
            return null;
        }
    }

    interface Progress {
        void onProgress(int done);
    }

    /** Background thread only. Walks all result pages of one surah. */
    List<Session> sessions(int surah, boolean refresh, Progress progress) throws Exception {
        if (!refresh) {
            List<Session> have = cached(surah);
            if (have != null) return have;
        }
        String id = surahs.get(surah).id;
        String url = HOME + "/-/categories/" + id + "?p_r_p_resetCur=true&p_r_p_categoryId=" + id;
        Map<String, Session> all = new java.util.LinkedHashMap<>();
        for (int page = 0; url != null && page < 40; page++) {
            String html = fetch(url);
            int before = all.size();
            for (Parser.Link l : Parser.lessons(html, url)) {
                Session s = new Session();
                s.url = l.url;
                s.title = l.title;
                s.surah = surah;
                all.put(s.url, s);
            }
            if (page == 0 && all.isEmpty() && !html.contains(id)) throw new IOException("صفحهٔ سوره شناخته نشد");
            if (all.size() == before) break;
            if (progress != null) progress.onProgress(all.size());
            url = Parser.nextPage(html, url);
        }
        List<Session> list = new ArrayList<>(all.values());
        JSONArray a = new JSONArray();
        for (Session s : list) a.put(new JSONObject().put("u", s.url).put("t", s.title));
        synchronized (this) {
            write("s" + surah + ".json", a.toString());
            cache.put(surah, list);
        }
        return list;
    }

    private static String key(String url) {
        return "l" + Integer.toHexString(url.hashCode()) + url.length() + ".json";
    }

    Lesson cachedLesson(String url) {
        String data = load(key(url));
        if (data == null) return null;
        try {
            JSONObject o = new JSONObject(data);
            Lesson l = new Lesson();
            l.audio = o.optString("a", "");
            l.text = o.optString("x", "");
            return l;
        } catch (Exception e) {
            return null;
        }
    }

    /** Background thread only. */
    Lesson lesson(String url) throws Exception {
        Lesson l = cachedLesson(url);
        if (l != null) return l;
        String html = fetch(url);
        l = new Lesson();
        String audio = Parser.audio(html, url);
        l.audio = audio == null ? "" : audio;
        l.text = Parser.text(html);
        if (l.audio.isEmpty() && l.text.isEmpty()) throw new IOException("در صفحهٔ جلسه صوت یا متنی پیدا نشد");
        write(key(url), new JSONObject().put("a", l.audio).put("x", l.text).toString());
        return l;
    }

    // ---------- progress and bookmarks ----------

    int position(String url) { return prefs.getInt("pos:" + url, 0); }
    int duration(String url) { return prefs.getInt("dur:" + url, 0); }
    boolean done(String url) { return prefs.getBoolean("done:" + url, false); }

    void savePosition(Session s, int pos, int dur) {
        SharedPreferences.Editor e = prefs.edit().putInt("pos:" + s.url, pos).putInt("dur:" + s.url, dur)
            .putString("last", json(s).toString());
        if (dur > 0 && pos > dur * 0.95 && !done(s.url)) markDone(s, true);
        e.apply();
    }

    void markDone(Session s, boolean value) {
        if (value == done(s.url)) return;
        int n = Math.max(0, doneCount(s.surah) + (value ? 1 : -1));
        SharedPreferences.Editor e = prefs.edit().putInt("count:" + s.surah, n);
        if (value) e.putBoolean("done:" + s.url, true).remove("pos:" + s.url);
        else e.remove("done:" + s.url).remove("pos:" + s.url);
        e.apply();
    }

    int doneCount(int surah) { return prefs.getInt("count:" + surah, 0); }

    private static JSONObject json(Session s) {
        JSONObject o = new JSONObject();
        try {
            o.put("u", s.url).put("t", s.title).put("s", s.surah);
        } catch (Exception ignored) { }
        return o;
    }

    private static Session session(JSONObject o) {
        Session s = new Session();
        s.url = o.optString("u");
        s.title = o.optString("t");
        s.surah = o.optInt("s");
        return s;
    }

    Session last() {
        try {
            return session(new JSONObject(prefs.getString("last", "")));
        } catch (Exception e) {
            return null;
        }
    }

    /** "fav" and "dl" collections: url -> session. */
    synchronized List<Session> collection(String name) {
        List<Session> out = new ArrayList<>();
        try {
            JSONObject all = new JSONObject(prefs.getString(name, "{}"));
            java.util.Iterator<String> it = all.keys();
            while (it.hasNext()) out.add(session(all.getJSONObject(it.next())));
        } catch (Exception ignored) { }
        out.sort((a, b) -> a.surah != b.surah ? a.surah - b.surah : number(a.title) - number(b.title));
        return out;
    }

    private static int number(String title) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("جلسه\\s*(\\d+)").matcher(title);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private synchronized void put(String name, Session s, boolean present) {
        try {
            JSONObject all = new JSONObject(prefs.getString(name, "{}"));
            if (present) all.put(s.url, json(s)); else all.remove(s.url);
            prefs.edit().putString(name, all.toString()).apply();
        } catch (Exception ignored) { }
    }

    boolean favorite(String url) {
        try {
            return new JSONObject(prefs.getString("fav", "{}")).has(url);
        } catch (Exception e) {
            return false;
        }
    }

    void setFavorite(Session s, boolean value) { put("fav", s, value); }

    // ---------- downloads ----------

    private DownloadManager dm() {
        return app.getSystemService(DownloadManager.class);
    }

    /** url -> DownloadManager status, for everything this app has queued. */
    Map<String, Integer> downloadStates() {
        Map<Long, String> ids = new HashMap<>();
        for (Session s : collection("dl")) {
            long id = prefs.getLong("id:" + s.url, -1);
            if (id >= 0) ids.put(id, s.url);
        }
        Map<String, Integer> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        try (Cursor c = dm().query(new DownloadManager.Query())) {
            while (c != null && c.moveToNext()) {
                String url = ids.get(c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)));
                if (url != null) out.put(url, c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)));
            }
        }
        return out;
    }

    Uri localAudio(String url) {
        long id = prefs.getLong("id:" + url, -1);
        return id < 0 ? null : dm().getUriForDownloadedFile(id);
    }

    /** Background thread only. */
    void download(Session s) throws Exception {
        Integer state = downloadStates().get(s.url);
        if (state != null && state != DownloadManager.STATUS_FAILED) return;
        String audio = lesson(s.url).audio;
        if (audio.isEmpty()) throw new IOException("این جلسه فایل صوتی ندارد");
        String file = audio.substring(audio.lastIndexOf('/') + 1);
        String dir = String.format(java.util.Locale.US, "Tafsir/%03d/", surahs.get(s.surah).number);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(audio))
            .setTitle(s.title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, dir + file);
        long id = dm().enqueue(r);
        prefs.edit().putLong("id:" + s.url, id).apply();
        put("dl", s, true);
    }

    void deleteDownload(Session s) {
        long id = prefs.getLong("id:" + s.url, -1);
        if (id >= 0) dm().remove(id);
        prefs.edit().remove("id:" + s.url).apply();
        put("dl", s, false);
    }
}
