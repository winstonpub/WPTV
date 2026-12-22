package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/** Public charts: Apple movie rankings and TVmaze's upcoming web shows. No credentials required. */
final class PublicPicks {
    private final SharedPreferences cache;
    private final KinoriumPicks kinorium;
    private volatile List<Recs.Pick> items = Collections.emptyList();
    private volatile boolean fetching;
    private long checkedAt;

    PublicPicks(Context context) {
        kinorium = new KinoriumPicks(context);
        cache = context.getSharedPreferences("public_picks", Context.MODE_PRIVATE);
        try {
            items = parseCache(new JSONArray(cache.getString("items", "[]")));
        } catch (Exception ignored) {}
    }

    private static String label(JSONObject o, String key) {
        JSONObject v = o.optJSONObject(key);
        return v == null ? "" : v.optString("label", "");
    }

    private static List<Recs.Pick> parseCache(JSONArray a) throws Exception {
        List<Recs.Pick> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Recs.Pick p = new Recs.Pick();
            p.id = o.getInt("id");
            p.kind = o.getString("kind");
            p.title = o.getString("title");
            p.backdrop = o.getString("backdrop");
            p.artUrl = o.getString("art");
            p.publicUrl = o.getString("url");
            p.meta = o.getString("meta");
            out.add(p);
        }
        return out;
    }

    List<Recs.Pick> now(String kind) {
        if (!Prefs.kinoriumNick().isEmpty()) return kinorium.now(kind);
        List<Recs.Pick> out = new ArrayList<>(), movies = new ArrayList<>(), shows = new ArrayList<>();
        for (Recs.Pick p : items) {
            if ("movie".equals(p.kind)) movies.add(p);
            else if ("tv".equals(p.kind)) shows.add(p);
        }
        long hour = System.currentTimeMillis() / 3600000L;
        int limit = Prefs.cards();
        if (kind != null) {
            List<Recs.Pick> source = "movie".equals(kind) ? movies : shows;
            for (int i = 0; i < source.size() && out.size() < limit; i++)
                out.add(source.get((int) ((hour * limit + i) % source.size())));
        } else {
            for (int i = 0; i < limit; i++) {
                List<Recs.Pick> source = i % 2 == 0 ? movies : shows;
                if (source.isEmpty()) source = i % 2 == 0 ? shows : movies;
                if (source.isEmpty()) break;
                Recs.Pick p = source.get((int) ((hour * limit + i / 2) % source.size()));
                if (!out.contains(p)) out.add(p);
            }
        }
        return out;
    }

    void refresh(Executor io, Runnable changed) {
        if (!Prefs.kinoriumNick().isEmpty()) {
            kinorium.refresh(io, changed);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (fetching || checkedAt != 0 && now - checkedAt < 30 * 60 * 1000L) return;
        fetching = true;
        checkedAt = now;
        io.execute(() -> {
            JSONArray fresh = new JSONArray();
            List<Recs.Pick> old = items;
            try {
                try { movies(fresh); } catch (Exception e) { AppLog.w("Apple charts: " + e.getMessage()); }
                try { shows(fresh); } catch (Exception e) { AppLog.w("TVmaze charts: " + e.getMessage()); }
                // Retain a previous category if its provider is temporarily unavailable.
                Set<String> kinds = new HashSet<>();
                for (int i = 0; i < fresh.length(); i++) kinds.add(fresh.getJSONObject(i).getString("kind"));
                for (Recs.Pick p : old) if (!kinds.contains(p.kind)) fresh.put(new JSONObject()
                        .put("id", p.id).put("kind", p.kind).put("title", p.title)
                        .put("backdrop", p.backdrop).put("art", p.artUrl)
                        .put("url", p.publicUrl).put("meta", p.meta));
                if (fresh.length() > 0) {
                    items = parseCache(fresh);
                    cache.edit().putString("items", fresh.toString()).apply();
                    changed.run();
                }
            } catch (Exception e) {
                AppLog.w("public picks: " + e.getMessage());
            } finally { fetching = false; }
        });
    }
    void retryKinorium() { kinorium.retry(); }
    void invalidate() { checkedAt=0; kinorium.retry(); }

    private static void movies(JSONArray out) throws Exception {
        JSONObject feed = get("https://itunes.apple.com/ru/rss/topmovies/limit=25/json").getJSONObject("feed");
        JSONArray entries = feed.optJSONArray("entry");
        for (int i = 0; entries != null && i < entries.length(); i++) {
            JSONObject e = entries.getJSONObject(i);
            JSONObject id = e.optJSONObject("id");
            JSONArray images = e.optJSONArray("im:image");
            String title = label(e, "im:name");
            if (id == null || images == null || images.length() == 0 || title.isEmpty()) continue;
            JSONObject attrs = id.optJSONObject("attributes");
            int n = attrs == null ? 0 : attrs.optInt("im:id");
            String art = images.getJSONObject(images.length() - 1).optString("label")
                    .replaceAll("[0-9]+x[0-9]+bb", "600x900bb");
            String url = id.optString("label");
            if (n <= 0 || !safe(art) || !safe(url)) continue;
            out.put(new JSONObject().put("id", n).put("kind", "movie").put("title", title)
                    .put("backdrop", "apple-" + n + ".jpg").put("art", art)
                    .put("url", url).put("meta", "Apple TV"));
        }
    }

    private static void shows(JSONArray out) throws Exception {
        JSONArray episodes = getArray("https://api.tvmaze.com/schedule/web");
        List<JSONObject> shows = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < episodes.length(); i++) {
            JSONObject embedded = episodes.getJSONObject(i).optJSONObject("_embedded");
            JSONObject show = embedded == null ? null : embedded.optJSONObject("show");
            if (show != null && ("Scripted".equals(show.optString("type")) || "Animation".equals(show.optString("type")))
                    && show.optJSONObject("image") != null && seen.add(show.optInt("id"))) shows.add(show);
        }
        Collections.sort(shows, (a, b) -> {
            int lang = Integer.compare(languageRank(b), languageRank(a));
            return lang != 0 ? lang : Integer.compare(b.optInt("weight"), a.optInt("weight"));
        });
        for (int i = 0; i < shows.size() && i < 25; i++) {
            JSONObject s = shows.get(i);
            int id = s.getInt("id");
            String art = s.getJSONObject("image").optString("original");
            String url = s.optString("url");
            if (!safe(art) || !safe(url)) continue;
            out.put(new JSONObject().put("id", id).put("kind", "tv").put("title", s.getString("name"))
                    .put("backdrop", "tvmaze-" + id + ".jpg").put("art", art)
                    .put("url", url).put("meta", "TVmaze"));
        }
    }

    private static int languageRank(JSONObject show) {
        String lang = show.optString("language");
        return "Russian".equals(lang) ? 2 : "English".equals(lang) ? 1 : 0;
    }

    private static boolean safe(String url) { return url.startsWith("https://"); }

    private static String request(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "WinstonPubTV/1.0");
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }

    private static JSONObject get(String address) throws Exception { return new JSONObject(request(address)); }
    private static JSONArray getArray(String address) throws Exception { return new JSONArray(request(address)); }
}
