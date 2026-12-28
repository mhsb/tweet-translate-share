package ir.sheibah.tafsir;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Persisted list of collected sessions. Used from the main thread only. */
final class Store {
    static final class Item {
        String url, title;
        long downloadId = -1;
    }

    static final List<Item> items = new ArrayList<>();
    private static final Set<String> urls = new HashSet<>();
    private static boolean loaded;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("tafsir", Context.MODE_PRIVATE);
    }

    static void load(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            JSONArray a = new JSONArray(prefs(c).getString("items", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = add(o.getString("u"), o.getString("t"));
                if (it != null) it.downloadId = o.optLong("d", -1);
            }
        } catch (Exception ignored) { }
    }

    static Item add(String url, String title) {
        if (!urls.add(url)) return null;
        Item it = new Item();
        it.url = url;
        it.title = title;
        items.add(it);
        return it;
    }

    static void clear(Context c) {
        items.clear();
        urls.clear();
        save(c);
    }

    static void save(Context c) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : items) {
                a.put(new JSONObject().put("u", it.url).put("t", it.title).put("d", it.downloadId));
            }
        } catch (Exception ignored) { }
        prefs(c).edit().putString("items", a.toString()).apply();
    }
}
