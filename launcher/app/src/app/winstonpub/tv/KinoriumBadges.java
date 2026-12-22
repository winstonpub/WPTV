package app.winstonpub.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.Html;
import android.util.LruCache;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Earned badges from the public Kinorium badges page. */
final class KinoriumBadges {
    static final class Badge {
        String title, description, date, image;
        boolean earned;
    }
    private static final Pattern ITEM = Pattern.compile("<li\\b([^>]*)>(.*?)</li>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE = Pattern.compile("https://images-s\\.kinorium\\.com/badges/[0-9]+/[0-9]+\\.png(?:\\?[A-Za-z0-9?=&_-]*)?");
    private static final Pattern ID = Pattern.compile("\\bbadge([0-9]+)\\b");
    private static final ExecutorService IO = NetworkJobs.POOL;
    private static final LruCache<String, Bitmap> ART = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private static final Set<String> pending = new HashSet<>();
    private static final java.util.Map<String, Long> failed = new java.util.HashMap<>();
    private KinoriumBadges() {}

    private static String span(String html, String name) {
        Matcher m = Pattern.compile("<span class=\"" + name + "\">(.*?)</span>", Pattern.DOTALL).matcher(html);
        return m.find() ? Html.fromHtml(m.group(1), Html.FROM_HTML_MODE_COMPACT).toString().trim() : "";
    }

    static JSONArray parse(String html) {
        JSONArray out = new JSONArray();
        int start = html.indexOf("<ul class=\"badgesList\"");
        int end = start < 0 ? -1 : html.indexOf("</ul>", start);
        if (end < 0) return out;
        Matcher items = ITEM.matcher(html.substring(start, end));
        while (items.find()) {
            String attrs = items.group(1), body = items.group(2);
            Matcher id = ID.matcher(attrs);
            if (!id.find()) continue;
            boolean earned = !attrs.contains("disabled");
            Matcher image = IMAGE.matcher(android.text.Html.fromHtml(attrs, Html.FROM_HTML_MODE_COMPACT).toString());
            String imageUrl = image.find() ? image.group() : "https://images-s.kinorium.com/badges/672/" + id.group(1) + ".png";
            String title = span(body, "title");
            if (title.isEmpty()) continue;
            try {
                out.put(new JSONObject().put("title", title).put("description", span(body, "description"))
                        .put("date", span(body, "date")).put("image", imageUrl).put("earned", earned));
            } catch (Exception ignored) {}
        }
        return out;
    }

    static void save(Context c, String nick, JSONArray rows) {
        c.getSharedPreferences("kinorium_picks", Context.MODE_PRIVATE).edit()
                .putString("badgesNick", nick).putString("badges", rows.toString()).apply();
    }

    static List<Badge> read(Context c) {
        List<Badge> out = new ArrayList<>();
        String nick = Prefs.kinoriumNick();
        if (nick.isEmpty()) return out;
        android.content.SharedPreferences store = c.getSharedPreferences("kinorium_picks", Context.MODE_PRIVATE);
        if (!nick.equals(store.getString("badgesNick", ""))) return out;
        try {
            JSONArray rows = new JSONArray(store.getString("badges", "[]"));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                Badge b = new Badge();
                b.title = row.getString("title"); b.description = row.optString("description");
                b.date = row.optString("date"); b.image = row.getString("image");
                b.earned = row.optBoolean("earned", true); out.add(b);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static Bitmap artwork(String url, Runnable ready) {
        synchronized (ART) {
            Bitmap b = ART.get(url);
            if (b != null) return b;
            Long at = failed.get(url);
            if (at != null && android.os.SystemClock.elapsedRealtime() - at < 300000) return null;
            if (!pending.add(url)) return null;
        }
        IO.execute(() -> {
            HttpURLConnection conn = null;
            try {
                if (!IMAGE.matcher(url).matches()) return;
                conn = (HttpURLConnection)new URL(url).openConnection();
                conn.setConnectTimeout(8000); conn.setReadTimeout(12000);
                try (InputStream in = conn.getInputStream()) {
                    BitmapFactory.Options opts = new BitmapFactory.Options(); opts.inSampleSize = 2;
                    Bitmap b = BitmapFactory.decodeStream(in, null, opts);
                    if (b != null) synchronized (ART) { ART.put(url, b); }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
                synchronized (ART) {
                    pending.remove(url);
                    if (ART.get(url) == null) failed.put(url, android.os.SystemClock.elapsedRealtime());
                }
                ready.run();
            }
        });
        return null;
    }
}
