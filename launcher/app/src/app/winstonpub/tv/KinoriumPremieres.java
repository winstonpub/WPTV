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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Public Russian Kinorium premiere lists. Saved pages provide an offline starting point. */
final class KinoriumPremieres {
    private static final String[] KEYS={"world","russia","online"};
    private static final String[] PATHS={"worldwide","cinema","online"};
    private static final String[] LABELS={"В кино · Мир","В кино · Россия","Онлайн"};
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final Pattern TAG=Pattern.compile("<[^>]*\\bdata-movieid\\s*=[^>]+>",Pattern.CASE_INSENSITIVE);
    private final Context context;
    private final SharedPreferences cache;
    private long checked;
    private boolean loading;

    KinoriumPremieres(Context c) {
        context=c.getApplicationContext();
        cache=c.getSharedPreferences("kinorium_premieres",Context.MODE_PRIVATE);
    }
    List<Recs.Pick> now(String kind) {
        int type="premiere_world".equals(kind) ? 0 : "premiere_ru".equals(kind) ? 1 : 2;
        List<Recs.Pick> all=new ArrayList<>(), out=new ArrayList<>();
        try {
            JSONArray a;
            String saved=cache.getString(KEYS[type],"");
            if (saved.isEmpty()) a=new JSONObject(PremieresSeed.JSON).getJSONArray(KEYS[type]);
            else a=new JSONArray(saved);
            JSONArray seed=new JSONObject(PremieresSeed.JSON).getJSONArray(KEYS[type]);
            java.util.Set<Integer> seen=new java.util.HashSet<>();
            for (int i=0;i<a.length()+seed.length();i++) {
                JSONObject o=i<a.length() ? a.getJSONObject(i) : seed.getJSONObject(i-a.length());
                int id=o.getInt("id");
                if (!seen.add(id)) continue;
                Recs.Pick p=new Recs.Pick();
                p.id=o.getInt("id"); p.title=o.getString("title"); p.kind="movie"; p.premiere=true;
                p.backdrop="premiere-"+p.id+".jpg";
                p.artUrl="https://ru-images-s.kinorium.com/movie/600/"+p.id+".jpg";
                p.publicUrl="https://ru.kinorium.com/"+p.id+"/";
                p.meta="Кинориум · Премьеры · "+LABELS[type];
                p.rating=o.optDouble("rating",0);
                p.ratingSource=4;
                FilmRatings.rememberKinorium(context,p.id,p.rating);
                all.add(p);
            }
        } catch (Exception e) { AppLog.w("Premiere list: "+e.getMessage()); }
        int n=all.size(), limit=Prefs.cards();
        int start=n==0 ? 0 : (int)((System.currentTimeMillis()/3600000L*limit)%n);
        for (int i=0;i<n && i<limit;i++) out.add(all.get((start+i)%n));
        return out;
    }
    synchronized void refresh(Runnable changed) {
        long now=SystemClock.elapsedRealtime();
        if (loading || checked!=0 && now-checked<1800000L) return;
        checked=now; loading=true;
        IO.execute(() -> {
            try {
                for (int i=0;i<KEYS.length;i++) {
                    String address="https://ru.kinorium.com/movies/"+PATHS[i]+"/";
                    try {
                        JSONArray rows;
                        try { rows=parse(request(address)); }
                        catch (Exception e) { rows=new JSONArray(); }
                        if (rows.length()<5) rows=parse(KinoriumRenderedList.read(context,address));
                        if (rows.length()>=5) {
                            cache.edit().putString(KEYS[i],rows.toString()).apply();
                            changed.run();
                        }
                    } catch (Exception e) { AppLog.w("Premieres "+KEYS[i]+": "+e.getMessage()); }
                }
            } finally { synchronized (KinoriumPremieres.this) { loading=false; } }
        });
    }
    synchronized void invalidate() { checked=0; }
    static JSONArray parse(String html) throws Exception {
        Map<Integer,String> found=new LinkedHashMap<>();
        Map<Integer,Double> ratings=KinoriumRatings.parse(html);
        Matcher m=TAG.matcher(html);
        while (m.find()) {
            Map<String,String> attrs=KinoriumProfile.attributes(m.group());
            try {
                int id=Integer.parseInt(attrs.get("data-movieid"));
                String title=KinoriumProfile.decode(attrs.getOrDefault("data-moviename",""));
                if (id>0 && !title.isEmpty()) found.putIfAbsent(id,title);
            } catch (RuntimeException ignored) {}
        }
        JSONArray result=new JSONArray();
        for (Map.Entry<Integer,String> row:found.entrySet())
            result.put(new JSONObject().put("id",row.getKey()).put("title",row.getValue())
                    .put("rating",ratings.getOrDefault(row.getKey(),0.0)));
        return result;
    }
    private static String request(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(18000);
        c.setRequestProperty("User-Agent","WPTV/2.45");
        c.setRequestProperty("Accept","text/html");
        try (InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[8192]; int n;
            while ((n=in.read(buf))!=-1) {
                if (out.size()+n>5*1024*1024) throw new java.io.IOException("Страница слишком большая");
                out.write(buf,0,n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally { c.disconnect(); }
    }
}
