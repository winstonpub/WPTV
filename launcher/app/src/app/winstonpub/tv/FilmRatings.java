package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves the selected community rating without blocking the TV drawing thread. */
final class FilmRatings {
    private static final ExecutorService IO=NetworkJobs.POOL;
    private static final Set<String> pending=new HashSet<>();
    private static SharedPreferences cache;
    private static final Pattern KP=Pattern.compile("https?://(?:www\\.)?kinopoisk\\.ru/(?:film|series)/(\\d+)");
    private static final Pattern KR=Pattern.compile("https?://(?:ru\\.)?kinorium\\.com/(\\d+)");
    private static final Pattern KP_SCORE=Pattern.compile("<kp_rating\\b[^>]*>\\s*([0-9.]+)\\s*</kp_rating>",Pattern.CASE_INSENSITIVE);
    private static final Pattern KR_SCORE=Pattern.compile("<div\\b[^>]*class=[\"'][^\"']*\\bkr-rating\\b[^\"']*[\"'][^>]*>\\s*([0-9]+(?:[.,][0-9]+)?)\\s*</div>",Pattern.CASE_INSENSITIVE);

    private static int tvmazeId(Recs.Pick p) {
        if(p.backdrop!=null && p.backdrop.matches("tvmaze-[0-9]+\\.jpg")) {
            try { return Integer.parseInt(p.backdrop.substring(7,p.backdrop.length()-4)); }
            catch(NumberFormatException ignored) {}
        }
        return 0;
    }

    private static double tvmazeScore(JSONObject show) {
        JSONObject rating=show.optJSONObject("rating");
        double score=rating==null ? 0 : rating.optDouble("average",0);
        return score>0 && score<=10 ? score : 0;
    }

    // Search only when an external ID cannot be resolved. Reject ambiguous names.
    private static double tvmazeByTitle(String title) throws Exception {
        if(title==null || title.trim().isEmpty() || title.length()>160) return 0;
        JSONArray results=new JSONArray(read("https://api.tvmaze.com/search/shows?q="+URLEncoder.encode(title,"UTF-8")));
        JSONObject match=null;
        for(int i=0;i<results.length();i++) {
            JSONObject show=results.getJSONObject(i).optJSONObject("show");
            if(show==null || !title.trim().equalsIgnoreCase(show.optString("name").trim())) continue;
            if(match!=null && match.optInt("id")!=show.optInt("id")) return 0;
            match=show;
        }
        return match==null ? 0 : tvmazeScore(match);
    }

    static synchronized void rememberKinorium(Context context,int id,double score) {
        if(id<=0 || !(score>0 && score<=10)) return;
        if(cache==null) cache=context.getApplicationContext().getSharedPreferences("film_ratings_v2",Context.MODE_PRIVATE);
        String key="4|kr:"+id;
        if(Math.abs(cache.getFloat(key+":score",0)-score)<0.001
                && cache.getLong(key+":until",0)>System.currentTimeMillis()) return;
        cache.edit().putFloat(key+":score",(float)score)
                .putLong(key+":until",System.currentTimeMillis()+86400000L).apply();
    }

    static synchronized double get(Recs.Pick p,int source,View view) {
        if(p==null || p.videoId!=null || (source!=1 && source!=4 && source!=5)) return 0;
        if(source==5 && "movie".equals(p.kind)) return 0;
        if(p.ratingSource==source && p.rating>0 && p.rating<=10) return p.rating;
        if(cache==null) cache=view.getContext().getApplicationContext().getSharedPreferences("film_ratings_v2",Context.MODE_PRIVATE);
        String kp=id(KP,p.publicUrl), kr=id(KR,p.publicUrl);
        if(kp.isEmpty() && p.backdrop!=null && p.backdrop.matches("kp-\\d+\\.jpg"))
            kp=p.backdrop.substring(3,p.backdrop.length()-4);
        if(kr.isEmpty() && p.backdrop!=null && p.backdrop.matches("kinorium-\\d+\\.jpg"))
            kr=p.backdrop.substring(9,p.backdrop.length()-4);
        int mazeId=tvmazeId(p);
        String key=(source==5 ? "5v2" : Integer.toString(source))+"|"+(source==5 && mazeId>0 ? "maze:"+mazeId : !kp.isEmpty() ? "kp:"+kp : !kr.isEmpty() ? "kr:"+kr
                : p.kind+":"+(p.title==null ? "" : p.title));
        long now=System.currentTimeMillis();
        if(cache.getLong(key+":until",0)>now) return cache.getFloat(key+":score",0);
        if(pending.size()>=60 || !pending.add(key)) return 0;
        final String knownKp=kp, knownKr=kr, title=p.title, kind=p.kind;
        WeakReference<View> target=new WeakReference<>(view);
        IO.execute(() -> {
            double score=0;
            try {
                String wanted=source==1 ? knownKp : source==4 ? knownKr : "";
                if(source==5 && mazeId>0) {
                    score=tvmazeScore(new JSONObject(read("https://api.tvmaze.com/shows/"+mazeId)));
                } else {
                if(wanted.isEmpty()) {
                    try { wanted=resolve(source,knownKp,knownKr,title,kind); }
                    catch(Exception e) { if(source!=5) throw e; }
                }
                if(source==5) {
                    if(wanted.matches("tt[0-9]+")) {
                        try { score=tvmazeScore(new JSONObject(read("https://api.tvmaze.com/lookup/shows?imdb="+wanted))); }
                        catch(Exception e) { AppLog.w("TVmaze ID lookup: "+e.getClass().getSimpleName()); score=tvmazeByTitle(title); }
                    } else score=tvmazeByTitle(title);
                } else if(wanted.matches("\\d+") && source!=5) {
                    if(source==4) synchronized(FilmRatings.class) {
                        String known="4|kr:"+wanted;
                        if(cache.getLong(known+":until",0)>System.currentTimeMillis())
                            score=cache.getFloat(known+":score",0);
                    }
                    if(score==0) {
                    String page=read(source==1 ? "https://rating.kinopoisk.ru/"+wanted+".xml"
                            : "https://ru.kinorium.com/"+wanted+"/");
                    Matcher m=(source==1 ? KP_SCORE : KR_SCORE).matcher(page);
                    if(m.find()) {
                        double n=Double.parseDouble(m.group(1).replace(',','.'));
                        if(n>0 && n<=10) score=n;
                    }
                    }
                }
                }
            } catch(Exception e) { AppLog.w("Rating lookup: "+e.getClass().getSimpleName()); }
            finally {
                synchronized(FilmRatings.class) {
                    cache.edit().putFloat(key+":score",(float)score)
                            .putLong(key+":until",System.currentTimeMillis()+(score>0 ? 86400000L : 3600000L)).apply();
                    pending.remove(key);
                }
                View v=target.get();
                if(v instanceof HomeView) ((HomeView)v).catalogDataReady();
                else if(v instanceof CatalogToolsActivity.ToolsView) ((CatalogToolsActivity.ToolsView)v).dataReady();
                else if(v!=null) v.postInvalidate();
                // Keep requests to the public services modest.
                android.os.SystemClock.sleep(700);
            }
        });
        return 0;
    }

    static synchronized String status(Recs.Pick p,int source,View view) {
        double score=get(p,source,view);
        if(score>0) return String.format(java.util.Locale.forLanguageTag("ru"),"%.1f",score);
        if(source==5 && "movie".equals(p.kind)) return "Только сериалы";
        String kp=id(KP,p.publicUrl), kr=id(KR,p.publicUrl);
        if(kp.isEmpty() && p.backdrop!=null && p.backdrop.matches("kp-\\d+\\.jpg"))
            kp=p.backdrop.substring(3,p.backdrop.length()-4);
        if(kr.isEmpty() && p.backdrop!=null && p.backdrop.matches("kinorium-\\d+\\.jpg"))
            kr=p.backdrop.substring(9,p.backdrop.length()-4);
        int mazeId=tvmazeId(p);
        String key=(source==5 ? "5v2" : Integer.toString(source))+"|"+(source==5 && mazeId>0 ? "maze:"+mazeId : !kp.isEmpty() ? "kp:"+kp : !kr.isEmpty() ? "kr:"+kr
                : p.kind+":"+(p.title==null ? "" : p.title));
        return pending.contains(key) ? "Загрузка…" : "Нет оценки, источник недоступен или фильм не сопоставлен";
    }

    private static String id(Pattern p,String url) {
        if(url==null) return "";
        Matcher m=p.matcher(url); return m.find() ? m.group(1) : "";
    }

    private static String resolve(int source,String kp,String kr,String title,String kind) throws Exception {
        String condition;
        if(!kp.isEmpty()) condition="?item wdt:P2603 "+JSONObject.quote(kp)+" .";
        else if(!kr.isEmpty()) condition="?item wdt:P8847 "+JSONObject.quote(kr)+" .";
        else return resolveTitle(source,title,kind);
        String prop=source==1 ? "P2603" : source==4 ? "P8847" : "P345";
        String q="SELECT DISTINCT ?item ?id WHERE { "+condition+" ?item wdt:"+prop+" ?id . } LIMIT 3";
        JSONObject data=new JSONObject(read("https://query.wikidata.org/sparql?format=json&query="
                +URLEncoder.encode(q,"UTF-8")));
        JSONArray rows=data.getJSONObject("results").getJSONArray("bindings");
        // An ambiguous title must never acquire another film's rating.
        if(rows.length()!=1) return "";
        return rows.getJSONObject(0).getJSONObject("id").getString("value");
    }

    private static String resolveTitle(int source,String title,String kind) throws Exception {
        JSONObject entity=findTitleEntity(title,kind);
        if(entity==null) return "";
        return claimValue(entity.getJSONObject("claims").optJSONArray(source==1 ? "P2603" : source==4 ? "P8847" : "P345"));
    }

    static JSONObject entityFor(Recs.Pick p) throws Exception {
        String kp=id(KP,p.publicUrl), kr=id(KR,p.publicUrl);
        if(kp.isEmpty() && p.backdrop!=null && p.backdrop.matches("kp-\\d+\\.jpg"))
            kp=p.backdrop.substring(3,p.backdrop.length()-4);
        if(kr.isEmpty() && p.backdrop!=null && p.backdrop.matches("kinorium-\\d+\\.jpg"))
            kr=p.backdrop.substring(9,p.backdrop.length()-4);
        if(kp.isEmpty() && kr.isEmpty()) return findTitleEntity(p.title,p.kind);
        String condition=!kp.isEmpty() ? "?item wdt:P2603 "+JSONObject.quote(kp)
                : "?item wdt:P8847 "+JSONObject.quote(kr);
        JSONObject data=new JSONObject(read("https://query.wikidata.org/sparql?format=json&query="
                +URLEncoder.encode("SELECT DISTINCT ?item WHERE { "+condition+" } LIMIT 2","UTF-8")));
        JSONArray rows=data.getJSONObject("results").getJSONArray("bindings");
        if(rows.length()!=1) return null;
        String id=rows.getJSONObject(0).getJSONObject("item").getString("value");
        id=id.substring(id.lastIndexOf('/')+1);
        if(!id.matches("Q[0-9]+")) return null;
        return new JSONObject(read("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json"
                +"&props=claims%7Clabels&languages=ru%7Cen&ids="+id)).getJSONObject("entities").optJSONObject(id);
    }

    static JSONObject findTitleEntity(String title,String kind) throws Exception {
        if(title==null || title.trim().isEmpty() || title.length()>160) return null;
        String base="https://www.wikidata.org/w/api.php?";
        JSONObject search=new JSONObject(read(base+"action=wbsearchentities&format=json&language=ru&limit=12&search="
                +URLEncoder.encode(title.trim(),"UTF-8")));
        JSONArray found=search.optJSONArray("search");
        if(found==null || found.length()==0) {
            search=new JSONObject(read(base+"action=wbsearchentities&format=json&language=en&limit=12&search="
                    +URLEncoder.encode(title.trim(),"UTF-8")));
            found=search.optJSONArray("search");
        }
        if(found==null || found.length()==0) return null;
        StringBuilder ids=new StringBuilder();
        for(int i=0;i<found.length();i++) {
            String id=found.getJSONObject(i).optString("id");
            if(id.matches("Q[0-9]+")) { if(ids.length()>0) ids.append('|'); ids.append(id); }
        }
        if(ids.length()==0) return null;
        JSONObject entities=new JSONObject(read(base+"action=wbgetentities&format=json&props=claims%7Clabels%7Caliases&languages=ru%7Cen&ids="
                +URLEncoder.encode(ids.toString(),"UTF-8"))).getJSONObject("entities");
        String match="";
        java.util.Iterator<String> keys=entities.keys();
        while(keys.hasNext()) {
            JSONObject entity=entities.getJSONObject(keys.next());
            if(!hasName(entity,title)) continue;
            JSONObject claims=entity.optJSONObject("claims");
            if(claims==null || !matchesType(claims.optJSONArray("P31"),kind)) continue;
            // Count all matching works, even those without the requested ID.
            if(!match.isEmpty()) return null;
            match=entity.optString("id");
        }
        return match.isEmpty() ? null : entities.getJSONObject(match);
    }

    private static boolean hasName(JSONObject entity,String title) {
        String wanted=title.trim().toLowerCase(java.util.Locale.ROOT);
        JSONObject labels=entity.optJSONObject("labels"), aliases=entity.optJSONObject("aliases");
        for(String lang:new String[]{"ru","en"}) {
            JSONObject label=labels==null ? null : labels.optJSONObject(lang);
            if(label!=null && wanted.equals(label.optString("value").trim().toLowerCase(java.util.Locale.ROOT))) return true;
            JSONArray list=aliases==null ? null : aliases.optJSONArray(lang);
            for(int i=0;list!=null && i<list.length();i++)
                if(wanted.equals(list.optJSONObject(i).optString("value").trim().toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }
    private static boolean matchesType(JSONArray values,String kind) {
        if(values==null) return false;
        for(int i=0;i<values.length();i++) {
            JSONObject snak=values.optJSONObject(i).optJSONObject("mainsnak");
            JSONObject data=snak==null ? null : snak.optJSONObject("datavalue");
            JSONObject val=data==null ? null : data.optJSONObject("value");
            String id=val==null ? "" : val.optString("id");
            if(!"tv".equals(kind) && ("Q11424".equals(id) || "Q24869".equals(id))) return true;
            if(!"movie".equals(kind) && ("Q5398426".equals(id) || "Q15416".equals(id) || "Q526877".equals(id))) return true;
        }
        return false;
    }
    private static String claimValue(JSONArray values) {
        if(values==null || values.length()==0) return "";
        JSONObject snak=values.optJSONObject(0).optJSONObject("mainsnak");
        JSONObject data=snak==null ? null : snak.optJSONObject("datavalue");
        return data==null ? "" : data.optString("value","");
    }

    static String read(String address) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(7000); c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent","WPTV/2.66 (Android TV public ratings)");
        try {
            if(c.getResponseCode()!=200) throw new java.io.IOException("HTTP "+c.getResponseCode());
            try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] b=new byte[8192]; int n;
                while((n=in.read(b))!=-1) {
                    if(out.size()+n>3*1024*1024) throw new java.io.IOException("Response too large");
                    out.write(b,0,n);
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally { c.disconnect(); }
    }
    private FilmRatings() {}
}
