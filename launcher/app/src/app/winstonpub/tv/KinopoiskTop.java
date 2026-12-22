package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.util.ArrayList;
import java.util.List;

/** Public Kinopoisk top lists, with a small offline sample when the site is unavailable. */
final class KinopoiskTop {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int[][] IDS = {{326,435,448,325,329}, {464963,404900,502838}};
    private static final String[][] NAMES = {{"Побег из Шоушенка","Зеленая миля","Форрест Гамп","Крестный отец","Список Шиндлера"},
            {"Игра престолов","Во все тяжкие","Шерлок"}};
    private final Context context;
    private final SharedPreferences cache;
    private long checked;
    private boolean loading;
    KinopoiskTop(Context c) {
        context=c.getApplicationContext();
        cache=c.getSharedPreferences("kp_top",Context.MODE_PRIVATE);
    }
    List<Recs.Pick> now(boolean series) {
        List<Recs.Pick> all=new ArrayList<>(), out=new ArrayList<>();
        int type=series ? 1 : 0;
        try {
            JSONArray a=new JSONArray(cache.getString(series ? "series" : "films","[]"));
            for (int i=0;i<a.length();i++) {
                JSONObject o=a.getJSONObject(i);
                add(all,o.getInt("id"),o.getString("title"),series);
                Recs.Pick last=all.get(all.size()-1);
                last.rating=o.optDouble("rating",0);
                last.ratingSource=1;
            }
        } catch (Exception e) { AppLog.w("Kinopoisk top cache: "+e.getMessage()); }
        if (all.isEmpty() && !series) {
            try {
                JSONArray snapshot=new JSONArray(KinopoiskTopSeed.FILMS);
                for (int i=0;i<snapshot.length();i++) {
                    JSONObject o=snapshot.getJSONObject(i);
                    add(all,o.getInt("id"),o.getString("title"),false);
                }
            } catch (Exception e) { AppLog.w("Kinopoisk snapshot: "+e.getMessage()); }
        }
        if (all.isEmpty()) for (int i=0;i<IDS[type].length;i++) add(all,IDS[type][i],NAMES[type][i],series);
        int n=all.size(), limit=Prefs.cards();
        int start=n==0 ? 0 : (int)((System.currentTimeMillis()/3600000L*limit)%n);
        for (int i=0;i<n && i<limit;i++) out.add(all.get((start+i)%n));
        return out;
    }
    private static void add(List<Recs.Pick> out,int id,String title,boolean series) {
        Recs.Pick p=new Recs.Pick();
        p.id=id; p.title=title; p.kind=series ? "tv" : "movie";
        p.backdrop="kp-"+id+".jpg";
        p.artUrl="https://st.kp.yandex.net/images/film_big/"+id+".jpg";
        p.publicUrl="https://www.kinopoisk.ru/"+(series ? "series/" : "film/")+id+"/";
        p.meta="Кинопоиск · Топ 250";
        p.kpTop=true;
        out.add(p);
    }
    private static final String EXTRACT =
        "(function(){var out=[],seen={};document.querySelectorAll('a[href]').forEach(function(a){"+
        "var m=a.href.match(/^https:\\/\\/www\\.kinopoisk\\.ru\\/(?:film|series)\\/(\\d+)\\/?(?:[?#]|$)/);"+
        "if(!m||seen[m[1]])return;var t=(a.innerText||a.title||'').trim();"+
        "if(!t||t.length>120||t.indexOf('\\n')>=0||!/[А-Яа-яЁё]/.test(t))return;"+
        "var n=a.closest('[itemscope]'),r=n&&n.querySelector('[itemprop=ratingValue]');"+
        "var v=r?Number((r.content||r.textContent||'').trim().replace(',','.')):0;"+
        "seen[m[1]]=1;out.push({id:Number(m[1]),title:t,rating:v>0&&v<=10?v:0});});return JSON.stringify(out);})()";
    void refresh(Runnable changed) {
        if (!KinopoiskPicks.installed(context)) return;
        long now=SystemClock.elapsedRealtime();
        if (loading || checked!=0 && now-checked<1800000L) return;
        checked=now; loading=true;
        load(false,1,new JSONArray(), () -> load(true,1,new JSONArray(), () -> {
            loading=false; changed.run();
        }));
    }
    void invalidate() { checked=0; }
    private void load(boolean series,int page,JSONArray rows,Runnable done) {
        MAIN.post(() -> {
            WebView web;
            try {
                KinoriumRenderedList.ensureWebViewDirectory();
                web=new WebView(context);
                web.getSettings().setJavaScriptEnabled(true);
                web.getSettings().setDomStorageEnabled(true);
                web.getSettings().setAllowFileAccess(false);
                web.getSettings().setAllowContentAccess(false);
                web.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r) {
                        return r.isForMainFrame() && !("https".equals(r.getUrl().getScheme())
                                && "www.kinopoisk.ru".equals(r.getUrl().getHost()));
                    }
                });
                web.measure(android.view.View.MeasureSpec.makeMeasureSpec(1280,android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(720,android.view.View.MeasureSpec.EXACTLY));
                web.layout(0,0,1280,720);
                web.loadUrl("https://www.kinopoisk.ru/lists/movies/"+(series ? "series-top250/" : "top250/")
                        +"?page="+page);
            } catch (RuntimeException e) { done.run(); return; }
            long start=SystemClock.elapsedRealtime();
            MAIN.postDelayed(new Runnable() {
                @Override public void run() {
                    web.evaluateJavascript(EXTRACT,value -> {
                        JSONArray found=new JSONArray();
                        try {
                            Object decoded=new JSONTokener(value).nextValue();
                            if (decoded instanceof String) found=new JSONArray((String)decoded);
                        } catch (Exception ignored) {}
                        if (found.length()>=5) {
                            java.util.HashSet<Integer> ids=new java.util.HashSet<>();
                            for(int i=0;i<rows.length();i++) ids.add(rows.optJSONObject(i).optInt("id"));
                            for(int i=0;i<found.length() && rows.length()<250;i++) {
                                JSONObject o=found.optJSONObject(i);
                                if(o!=null && o.optInt("id")>0 && ids.add(o.optInt("id"))) rows.put(o);
                            }
                            web.stopLoading(); web.destroy();
                            if (page<5 && found.length()>=20) { load(series,page+1,rows,done); return; }
                            cache.edit().putString(series ? "series" : "films",rows.toString()).apply();
                            done.run(); return;
                        }
                        if (SystemClock.elapsedRealtime()-start<12000) MAIN.postDelayed(this,1500);
                        else { web.stopLoading(); web.destroy(); done.run(); }
                    });
                }
            },2000);
        });
    }
}
