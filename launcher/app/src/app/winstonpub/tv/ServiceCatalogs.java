package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** Public storefronts. Okko uses the TV's published app recommendations when available. */
final class ServiceCatalogs {
    static final String[] IDS={"okko","wink","premier","start","kion"};
    static final String[] NAMES={"Okko","Wink","PREMIER","START","КИОН"};
    private static final String[][] URLS={{},
            {"https://wink.ru/movies","https://wink.ru/series"},
            {"https://premier.one/movies","https://premier.one/series"},
            {"https://start.ru/movies","https://start.ru/series"},
            {"https://kion.ru/film","https://kion.ru/serial"}};
    private static final ExecutorService IO=Executors.newFixedThreadPool(3);
    private final Context context;
    private final SharedPreferences cache;
    private JSONObject seed=new JSONObject();
    private long checked;
    ServiceCatalogs(Context c) {
        context=c.getApplicationContext();
        cache=c.getSharedPreferences("service_catalogs",Context.MODE_PRIVATE);
        try(InputStream in=c.getAssets().open("service-catalogs.json")){seed=new JSONObject(read(in));}
        catch(Exception e){AppLog.w("Service catalog seed: "+e.getMessage());}
    }
    static boolean supports(String kind){return kind!=null && kind.startsWith("service_");}
    static String packageForUrl(String url){
        if(url.startsWith("https://wink.ru/"))return "ru.rt.video.app.tv";
        if(url.startsWith("https://premier.one/"))return "gpm.tnt_premier";
        if(url.startsWith("https://start.ru/"))return "ru.start.androidtv";
        if(url.startsWith("https://kion.ru/"))return "ru.mts.mtstv";
        if(url.startsWith("https://okko.tv/"))return "ru.more.play";
        return null;
    }
    List<Recs.Pick> now(String kind){
        String key=kind.substring(8);
        if(key.equals("okko"))return WatchNext.forPackage(context,"ru.more.play");
        ArrayList<Recs.Pick> out=new ArrayList<>();
        try {
            String saved=cache.getString(key,"");
            JSONArray a=saved.isEmpty()?seed.optJSONArray(key):new JSONArray(saved);
            if(a==null)return out;
            HashSet<String> seen=new HashSet<>();
            for(int i=0;i<a.length() && out.size()<Prefs.cards();i++){
                JSONObject o=a.getJSONObject(i);
                String url=o.optString("url"),art=o.optString("art"),title=o.optString("title");
                if(!url.startsWith("https://") || !art.startsWith("https://") || title.isEmpty() || !seen.add(url))continue;
                CRC32 crc=new CRC32();crc.update(url.getBytes(StandardCharsets.UTF_8));
                Recs.Pick p=new Recs.Pick();p.id=(int)(crc.getValue()&0x7fffffff);
                p.title=title;p.kind=key.endsWith("series")?"tv":"movie";
                p.artUrl=art;p.publicUrl=url;p.backdrop="service-"+p.id+".jpg";p.premiere=true;
                p.meta=key.substring(0,key.indexOf('_'));p.rating=o.optDouble("rating",0);
                if(p.rating>0)p.ratingSource=1;
                out.add(p);
            }
        }catch(Exception e){AppLog.w("Service list: "+e.getMessage());}
        return out;
    }
    synchronized void invalidate(){checked=0;}
    synchronized void refresh(Runnable changed){
        long now=SystemClock.elapsedRealtime();
        if(checked!=0 && now-checked<1800000L)return;
        checked=now;
        for(int s=1;s<IDS.length;s++)for(int m=0;m<2;m++){
            final int source=s,mode=m;
            IO.execute(()->{
                try {
                    String body=request(URLS[source][mode]);
                    JSONArray rows=parse(body,source,mode);
                    if(rows.length()>=5){
                        String key=IDS[source]+(mode==0?"_movies":"_series");
                        String value=rows.toString();
                        if(!value.equals(cache.getString(key,""))){
                            cache.edit().putString(key,value).apply();changed.run();
                        }
                    }
                }catch(Exception e){AppLog.w("Service "+IDS[source]+": "+e.getMessage());}
            });
        }
    }
    private static JSONArray parse(String body,int source,int mode)throws Exception{
        JSONArray out=new JSONArray();HashSet<String> seen=new HashSet<>();
        if(source==1){
            Matcher m=Pattern.compile("\"media_item\"\\s*:\\s*\\{").matcher(body);
            while(m.find() && out.length()<60){
                try{
                    int start=m.end()-1;
                    JSONObject o=new JSONObject(new JSONTokener(body.substring(start,Math.min(body.length(),start+24000))));
                    if(!(mode==0?"film":"series").equals(o.optString("type")))continue;
                    String slug=o.optString("slug"),art=o.optString("visit_card");
                    if(art.startsWith("/"))art="https://images.restream-media.net"+art;
                    JSONObject ratings=o.optJSONObject("ratings");
                    add(out,seen,o.optString("name"),art,"https://wink.ru/"+(mode==0?"movies":"series")+"/"+slug,
                            ratings==null?0:ratings.optDouble("kinopoisk",0));
                }catch(Exception ignored){}
            }
        }else if(source==2){
            Matcher a=Pattern.compile("(?is)<a\\b[^>]*href=\"(/show/[^\"]+)\"[^>]*>(.*?)</a>").matcher(body);
            Pattern image=Pattern.compile("(?is)<img\\b[^>]*alt=\"([^\"]+)\"[^>]*src=\"([^\"]+)\"");
            while(a.find() && out.length()<60){
                Matcher im=image.matcher(a.group(2));
                while(im.find()){
                    if(im.group(2).contains("/cardimage/")){
                        add(out,seen,im.group(1),im.group(2),"https://premier.one"+a.group(1),0);
                        break;
                    }
                }
            }
        }else{
            String id=source==3?"__NEXT_DATA__":"kion-state";
            Matcher script=Pattern.compile("(?s)id=\""+id+"\"[^>]*>(.*?)</script>").matcher(body);
            if(script.find())walk(new JSONObject(script.group(1)),source,mode,out,seen);
        }
        return out;
    }
    private static void walk(Object x,int source,int mode,JSONArray out,HashSet<String> seen)throws Exception{
        if(out.length()>=60)return;
        if(x instanceof JSONObject){
            JSONObject o=(JSONObject)x;
            if(source==3 && (mode==0?"Movie":"Series").equals(o.optString("cls"))){
                JSONObject art=o.optJSONObject("vertical");String url=o.optString("url");
                if(art!=null && url.startsWith("/web/"))
                    add(out,seen,o.optString("title"),"https://api.start.ru"+art.optString("image_15x"),
                            "https://start.ru"+url,o.optDouble("rating_start",0));
            }else if(source==4 && (mode==0?"MOVIE":"SERIES").equals(o.optString("type"))){
                JSONObject link=o.optJSONObject("link"),ratings=o.optJSONObject("ratings");
                if(link!=null){
                    String slug=link.optString(mode==0?"movieSlug":"seriesSlug");
                    if(!slug.isEmpty())add(out,seen,o.optString("title"),o.optString("imageUrl"),
                            "https://kion.ru/"+(mode==0?"film":"serial")+"/"+slug,ratings==null?0:ratings.optDouble("kinopoisk",0));
                }
            }
            java.util.Iterator<String> keys=o.keys();
            while(keys.hasNext() && out.length()<60)walk(o.opt(keys.next()),source,mode,out,seen);
        }else if(x instanceof JSONArray){
            JSONArray a=(JSONArray)x;for(int i=0;i<a.length() && out.length()<60;i++)walk(a.opt(i),source,mode,out,seen);
        }
    }
    private static void add(JSONArray out,HashSet<String> seen,String title,String art,String url,double rating)throws Exception{
        if(title==null || title.isEmpty() || art==null || !art.startsWith("https://") || url.endsWith("/") || !seen.add(url))return;
        out.put(new JSONObject().put("title",KinoriumProfile.decode(title)).put("art",KinoriumProfile.decode(art))
                .put("url",url).put("rating",Double.isFinite(rating)?rating:0));
    }
    private static String request(String address)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(10000);c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Android TV) WPTV");
        try(InputStream in=c.getInputStream()){return read(in);}finally{c.disconnect();}
    }
    private static String read(InputStream in)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;
        while((n=in.read(b))!=-1){if(out.size()+n>6*1024*1024)throw new java.io.IOException("Page too large");out.write(b,0,n);}
        return out.toString("UTF-8");
    }
}
