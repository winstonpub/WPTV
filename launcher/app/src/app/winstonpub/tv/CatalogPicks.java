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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** Russian public storefronts, with localized offline snapshots. */
final class CatalogPicks {
    private static final String[] KEYS={"ivi_movies","ivi_series","ivi_new_movies","ivi_new_series","ivi_popular","ivi_comedy",
            "ivi_drama","ivi_thriller","ivi_action","ivi_detective","ivi_horror","ivi_scifi",
            "apple_top_movies","apple_top_series","apple_new","apple_popular","apple_scifi","apple_documentary",
            "apple_adventure","apple_series","apple_drama","apple_comedy","apple_thriller","apple_crime"};
    private static final String[] LABELS={"Иви · Фильмы","Иви · Сериалы","Иви · Новые фильмы","Иви · Новые сериалы","Иви · Популярные","Иви · Комедии",
            "Иви · Драмы","Иви · Триллеры","Иви · Боевики","Иви · Детективы","Иви · Ужасы","Иви · Фантастика",
            "Apple TV · Топ фильмов","Apple TV · Топ сериалов","Apple TV · Новые релизы","Apple TV · Популярное",
            "Apple TV · Фантастика","Apple TV · Документальное","Apple TV · Приключения","Apple TV · Сериалы",
            "Apple TV · Драмы","Apple TV · Комедии","Apple TV · Триллеры","Apple TV · Криминал"};
    private static final String[] IVI_URLS={"https://www.ivi.ru/movies","https://www.ivi.ru/series",
            "https://www.ivi.ru/collections/new-movies","https://www.ivi.ru/new/series-new",
            "https://www.ivi.ru/collections/popular-movies","https://www.ivi.ru/movies/comedy",
            "https://www.ivi.ru/movies/drama","https://www.ivi.ru/movies/thriller","https://www.ivi.ru/movies/boeviki",
            "https://www.ivi.ru/movies/detective","https://www.ivi.ru/movies/horror","https://www.ivi.ru/movies/fantastika"};
    private static final String[] APPLE_ROOMS={"650b3154-accd-4b87-9f89-6bde117cee31",
            "645ac94d-2a19-439b-8a72-c8588eb16067","690d34b6-2288-4c14-a4bd-8c8b2073b1e5",
            "690d376a-3d01-4c9f-825e-79e3f8ba78ea","6452b08d-74b7-469c-8398-16932e421e67",
            "6452ad5e-06aa-4fcf-9411-ea551f0bf88a","690cf573-8799-46cd-afb2-5e05e157044f",
            "690cf4c6-9eb0-458d-bf61-9e834befe4fb"};
    private static final Pattern ANCHOR=Pattern.compile("(?is)<a\\b[^>]*>.*?</a>");
    private static final Pattern IMG=Pattern.compile("(?is)<img\\b[^>]*>");
    private static final Pattern IVI_ART=Pattern.compile("(https://thumbs\\.dfs\\.ivi\\.ru/[^ ,]+?\\.(?:jpeg|jpg|png))/",Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADING=Pattern.compile("(?is)<h[1-3]\\b[^>]*>(.*?)</h[1-3]>");
    private static final Pattern APPLE_LINK=Pattern.compile("(?is)<a\\b[^>]*href=\"([^\"]+)\"[^>]*data-testid=\"lockup\"");
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final SharedPreferences cache;
    private final JSONObject seed;
    private long checked;
    CatalogPicks(Context c) {
        cache=c.getSharedPreferences("public_catalogs_v2",Context.MODE_PRIVATE);
        JSONObject data=new JSONObject();
        try (InputStream in=c.getAssets().open("catalogs-v2.json")) { data=new JSONObject(read(in)); }
        catch (Exception e) { AppLog.w("Catalog snapshot: "+e.getMessage()); }
        seed=data;
    }
    List<Recs.Pick> now(String kind) {
        int type=-1;
        for (int i=0;i<KEYS.length;i++) if (("catalog_"+KEYS[i]).equals(kind)) type=i;
        List<Recs.Pick> out=new ArrayList<>();
        if (type<0) return out;
        HashSet<Integer> seen=new HashSet<>();
        try {
            JSONArray initial=seed.optJSONArray(KEYS[type]);
            String saved=cache.getString(KEYS[type],"");
            JSONArray live=saved.isEmpty() ? initial : new JSONArray(saved);
            for (int i=0;initial!=null && live!=null && i<live.length()+initial.length() && out.size()<Prefs.cards();i++) {
                JSONObject o=i<live.length() ? live.getJSONObject(i) : initial.getJSONObject(i-live.length());
                int id=o.getInt("id");
                if (!seen.add(id)) continue;
                Recs.Pick p=new Recs.Pick();
                p.id=id; p.title=o.getString("title");
                p.kind=(type==1 || type==3 || o.optString("url").contains("/show/")) ? "tv" : "movie";
                p.backdrop="catalog-"+id+".jpg"; p.artUrl=o.getString("art");
                p.publicUrl=o.getString("url"); p.premiere=true; p.meta=LABELS[type];
                out.add(p);
            }
        } catch (Exception e) { AppLog.w("Catalog list: "+e.getMessage()); }
        return out;
    }
    synchronized void refresh(Runnable changed) {
        long now=SystemClock.elapsedRealtime();
        if (checked!=0 && now-checked<1800000L) return;
        checked=now;
        IO.execute(() -> {
            for (int i=0;i<IVI_URLS.length;i++) {
                try { save(KEYS[i],ivi(request(IVI_URLS[i])),changed); }
                catch (Exception e) { AppLog.w("Catalog "+KEYS[i]+": "+e.getMessage()); }
            }
            try {
                String body=request("https://tv.apple.com/ru");
                JSONObject sections=apple(body);
                for (int i=12;i<16;i++) {
                    JSONArray rows=sections.optJSONArray(KEYS[i]);
                    if (rows!=null) save(KEYS[i],rows,changed);
                }
            } catch (Exception e) { AppLog.w("Apple TV catalog: "+e.getMessage()); }
            for(int i=0;i<APPLE_ROOMS.length;i++) {
                try {
                    String body=request("https://tv.apple.com/ru/room/x/edt.item."+APPLE_ROOMS[i]);
                    save(KEYS[16+i],appleRoom(body),changed);
                } catch(Exception e) { AppLog.w("Apple TV "+KEYS[16+i]+": "+e.getMessage()); }
            }
        });
    }
    synchronized void invalidate() { checked=0; }
    private void save(String key,JSONArray rows,Runnable changed) {
        if (rows.length()>=5) { cache.edit().putString(key,rows.toString()).apply(); changed.run(); }
    }
    private static JSONObject row(String title,String art,String url) throws Exception {
        url=url.split("\\?")[0];
        CRC32 crc=new CRC32(); crc.update(url.getBytes(StandardCharsets.UTF_8));
        return new JSONObject().put("id",(int)(crc.getValue()&0x7fffffffL)).put("title",title).put("art",art).put("url",url);
    }
    private static JSONArray ivi(String body) throws Exception {
        JSONArray out=new JSONArray(); HashSet<String> seen=new HashSet<>();
        Matcher anchors=ANCHOR.matcher(body);
        while (anchors.find()) {
            String tag=anchors.group(); int end=tag.indexOf('>');
            if (end<0) continue;
            Map<String,String> a=KinoriumProfile.attributes(tag.substring(0,end+1));
            String href=a.getOrDefault("href","");
            if (!href.startsWith("/watch/") || !a.getOrDefault("class","").contains("nbl-slimPosterBlock") || !seen.add(href)) continue;
            Matcher images=IMG.matcher(tag);
            while (images.find()) {
                Map<String,String> img=KinoriumProfile.attributes(images.group());
                String title=KinoriumProfile.decode(img.getOrDefault("alt",""));
                Matcher art=IVI_ART.matcher(KinoriumProfile.decode(img.getOrDefault("srcset","")));
                if (!title.isEmpty() && art.find()) {
                    out.put(row(title,art.group(1)+"/392x600/?q=85","https://www.ivi.ru"+href)); break;
                }
            }
        }
        return out;
    }
    private static void appleIndex(Object x,Map<String,JSONObject> index) {
        if (x instanceof JSONObject) {
            JSONObject o=(JSONObject)x, action=o.optJSONObject("contextAction"), art=o.optJSONObject("artwork");
            String type=o.optString("type"), title=o.optString("title");
            if (("Movie".equals(type)||"Show".equals(type)) && !title.isEmpty() && action!=null && art!=null) {
                String url=action.optString("url").split("\\?")[0], template=art.optString("template");
                if (url.startsWith("https://tv.apple.com/ru/") && template.startsWith("https://"))
                    index.put(url.substring(url.lastIndexOf('/')+1),new JSONObjectSafe(title,template,url).value);
            }
            java.util.Iterator<String> keys=o.keys();
            while(keys.hasNext()) appleIndex(o.opt(keys.next()),index);
        } else if (x instanceof JSONArray) {
            JSONArray a=(JSONArray)x; for(int i=0;i<a.length();i++) appleIndex(a.opt(i),index);
        }
    }
    private static final class JSONObjectSafe {
        final JSONObject value=new JSONObject();
        JSONObjectSafe(String title,String art,String url) {
            try { value.put("title",title).put("art",art).put("url",url); } catch(Exception ignored) {}
        }
    }
    private static JSONObject apple(String body) throws Exception {
        JSONObject sections=new JSONObject();
        Matcher script=Pattern.compile("(?s)<script[^>]*id=\"serialized-server-data\"[^>]*>(.*?)</script>").matcher(body);
        if (!script.find()) return sections;
        Map<String,JSONObject> index=new HashMap<>();
        appleIndex(new JSONObject(script.group(1)),index);
        Matcher headings=HEADING.matcher(body);
        List<Integer> starts=new ArrayList<>(), ends=new ArrayList<>(); List<String> names=new ArrayList<>();
        while(headings.find()) {
            starts.add(headings.start()); ends.add(headings.end());
            names.add(android.text.Html.fromHtml(headings.group(1),0).toString().replace('\u00a0',' ').trim());
        }
        for(int i=0;i+1<names.size();i++) {
            String name=names.get(i), key=null;
            if (name.equals("Топ-10 фильмов")) key="apple_top_movies";
            else if (name.equals("Топ-10 сериалов")) key="apple_top_series";
            else if (name.equals("Новые релизы")) key="apple_new";
            else if (name.equals("Самое популярное")) key="apple_popular";
            if(key==null) continue;
            Matcher links=APPLE_LINK.matcher(body.substring(ends.get(i),starts.get(i+1)));
            JSONArray rows=new JSONArray(); HashSet<String> seen=new HashSet<>();
            while(links.find()) {
                String url=KinoriumProfile.decode(links.group(1)).split("\\?")[0];
                String id=url.substring(url.lastIndexOf('/')+1);
                JSONObject item=index.get(id);
                if(item==null || !seen.add(id)) continue;
                String art=item.getString("art").replace("{w}","450").replace("{h}","675").replace("{f}","jpg");
                rows.put(row(item.getString("title"),art,url));
            }
            sections.put(key,rows);
        }
        return sections;
    }
    private static JSONArray appleRoom(String body) throws Exception {
        JSONArray rows=new JSONArray();
        Matcher script=Pattern.compile("(?s)<script[^>]*id=\"serialized-server-data\"[^>]*>(.*?)</script>").matcher(body);
        if(!script.find()) return rows;
        Map<String,JSONObject> index=new HashMap<>();
        appleIndex(new JSONObject(script.group(1)),index);
        Matcher links=APPLE_LINK.matcher(body); HashSet<String> seen=new HashSet<>();
        while(links.find()) {
            String url=KinoriumProfile.decode(links.group(1)).split("\\?")[0];
            String id=url.substring(url.lastIndexOf('/')+1);
            JSONObject item=index.get(id);
            if(item==null || !seen.add(id)) continue;
            String art=item.getString("art").replace("{w}","450").replace("{h}","675").replace("{f}","jpg");
            rows.put(row(item.getString("title"),art,url));
        }
        return rows;
    }
    private static String request(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Android TV) WPTV");
        try (InputStream in=c.getInputStream()) { return read(in); }
        finally { c.disconnect(); }
    }
    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] b=new byte[8192]; int n;
        while ((n=in.read(b))!=-1) {
            if (out.size()+n>6*1024*1024) throw new java.io.IOException("Page too large");
            out.write(b,0,n);
        }
        return out.toString("UTF-8");
    }
}

