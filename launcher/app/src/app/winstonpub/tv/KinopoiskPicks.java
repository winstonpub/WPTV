package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONTokener;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Public Kinopoisk charts. No account credentials or app-private data are read. */
final class KinopoiskPicks {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Context context;
    private final SharedPreferences cache;
    private long checked;
    private boolean loading;

    KinopoiskPicks(Context context) {
        this.context = context.getApplicationContext();
        cache = context.getSharedPreferences("kinopoisk_public", Context.MODE_PRIVATE);
    }

    static boolean installed(Context c) {
        for (String pkg : new String[]{"ru.kinopoisk.tv", "ru.kinopoisk.yandex.tv"}) {
            try { c.getPackageManager().getPackageInfo(pkg, 0); return true; }
            catch (PackageManager.NameNotFoundException ignored) {}
        }
        return false;
    }

    List<Recs.Pick> now(boolean series) {
        List<Recs.Pick> out = new ArrayList<>();
        try {
            String saved = cache.getString(series ? "playable_tv_v1" : "playable_movie_v1", "");
            JSONArray a = saved.isEmpty()
                    ? new JSONObject(KinopoiskSeed.JSON).getJSONArray(series ? "tv" : "movie")
                    : new JSONArray(saved);
            int count = a.length(), limit = Prefs.cards();
            int start = count == 0 ? 0 : (int)((System.currentTimeMillis()/3600000L * limit) % count);
            for (int i=0; i<count && i<limit; i++) {
                JSONObject o = a.getJSONObject((start+i)%count);
                String hd = o.optString("hd");
                if (!hd.matches("[a-f0-9]{32}")) continue;
                Recs.Pick p = new Recs.Pick();
                p.id = o.getInt("id");
                p.kind = series ? "tv" : "movie";
                p.title = o.getString("title");
                p.backdrop = "kp-" + p.id + ".jpg";
                p.artUrl = "https://st.kp.yandex.net/images/film_big/" + p.id + ".jpg";
                p.publicUrl = "https://www.kinopoisk.ru/" + (series ? "series/" : "film/") + p.id + "/";
                p.launchUrl = "https://hd.kinopoisk.ru/film/" + hd + (series ? "?content_tab=series" : "");
                p.meta = "Кинопоиск · По подписке Плюс";
                p.rating=o.optDouble("rating",0);
                p.ratingSource=1;
                out.add(p);
            }
        } catch (Exception e) { AppLog.w("Kinopoisk cache: " + e.getMessage()); }
        return out;
    }

    // Only keep cards that contain a direct Kinopoisk cinema link.
    private static final String EXTRACT =
            "(function(){var out=[],seen={};document.querySelectorAll('a[href]').forEach(function(a){" +
            "var h=a.href.match(/^https:\\/\\/hd\\.kinopoisk\\.ru\\/film\\/([a-f0-9]{32})(?:[?/#]|$)/i);" +
            "if(!h||seen[h[1]])return;var n=a,link=null,img=null,m=null;" +
            "for(var i=0;i<6&&n;i++,n=n.parentElement){" +
            "link=n.querySelector('a[href*=\"www.kinopoisk.ru/film/\"],a[href*=\"www.kinopoisk.ru/series/\"]');" +
            "if(!link)continue;m=link.href.match(/^https:\\/\\/www\\.kinopoisk\\.ru\\/(film|series)\\/(\\d+)\\/?(?:[?#]|$)/);" +
            "img=n.querySelector('img');if(m&&img)break;}if(!m||!img)return;" +
            "var title=(img.alt||link.innerText||link.title||'').trim();if(!title||title.length>180)return;" +
            "var rv=n.querySelector('[itemprop=ratingValue]'),rating=rv?Number((rv.content||rv.textContent||'').trim().replace(',','.')):0;" +
            "seen[h[1]]=1;out.push({id:Number(m[2]),title:title,hd:h[1],type:m[1],rating:rating>0&&rating<=10?rating:0});});return JSON.stringify(out);})()";

    void refresh(Runnable changed) {
        if (!installed(context)) return;
        long now = SystemClock.elapsedRealtime();
        if (loading || checked != 0 && now - checked < 30*60000L) return;
        loading = true;
        checked = now;
        IO.execute(() -> loadPage(false, () -> loadPage(true, () -> {
            loading = false;
            changed.run();
        })));
    }
    void invalidate() { checked=0; }

    private void loadPage(boolean series, Runnable done) {
        MAIN.post(() -> {
            WebView web;
            try {
                KinoriumRenderedList.ensureWebViewDirectory();
                web = new WebView(context);
                web.getSettings().setJavaScriptEnabled(true);
                web.getSettings().setDomStorageEnabled(true);
                web.getSettings().setAllowFileAccess(false);
                web.getSettings().setAllowContentAccess(false);
                web.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        return r.isForMainFrame() && !("https".equals(r.getUrl().getScheme())
                                && "www.kinopoisk.ru".equals(r.getUrl().getHost()));
                    }
                });
                web.measure(android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY));
                web.layout(0,0,1280,720);
                web.loadUrl(series ? "https://www.kinopoisk.ru/lists/movies/?b=series&sort=votes&ss_subscription=basic-kinopoisk"
                        : "https://www.kinopoisk.ru/lists/movies/?b=films&sort=votes&ss_subscription=basic-kinopoisk");
            } catch (RuntimeException e) { AppLog.w("Kinopoisk WebView: " + e.getMessage()); done.run(); return; }
            final long start = SystemClock.elapsedRealtime();
            MAIN.postDelayed(new Runnable() {
                @Override public void run() {
                    if (SystemClock.elapsedRealtime() - start > 18000) {
                        web.stopLoading(); web.destroy();
                        AppLog.w("Kinopoisk public list unavailable");
                        done.run(); return;
                    }
                    web.evaluateJavascript(EXTRACT, value -> {
                        try {
                            Object decoded = new JSONTokener(value).nextValue();
                            JSONArray raw = new JSONArray(decoded instanceof String ? (String)decoded : "[]");
                            JSONArray valid = new JSONArray();
                            for (int i=0;i<raw.length();i++) {
                                JSONObject o = raw.getJSONObject(i);
                                if (o.optString("hd").matches("[a-f0-9]{32}") && o.optInt("id") > 0
                                        && !o.optString("title").isEmpty()
                                        && o.optString("type").equals(series ? "series" : "film")) valid.put(o);
                            }
                            if (valid.length() >= 3) {
                                cache.edit().putString(series ? "playable_tv_v1" : "playable_movie_v1", valid.toString()).apply();
                                web.stopLoading(); web.destroy(); done.run(); return;
                            }
                        } catch (Exception ignored) {}
                        MAIN.postDelayed(this, 1500);
                    });
                }
            }, 2500);
        });
    }
}
