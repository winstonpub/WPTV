package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class CatalogLibrary {
    static final String[] KINDS={"movie","tv","premiere_world","premiere_ru","premiere_online",
            "kp_top_movie","kp_top_tv","kp_movie","kp_tv","kp_anime",
            "catalog_ivi_movies","catalog_ivi_series","catalog_ivi_new_movies","catalog_ivi_new_series",
            "catalog_ivi_popular","catalog_ivi_comedy","catalog_ivi_drama","catalog_ivi_thriller",
            "catalog_ivi_action","catalog_ivi_detective","catalog_ivi_horror","catalog_ivi_scifi",
            "catalog_apple_top_movies","catalog_apple_top_series","catalog_apple_new","catalog_apple_popular",
            "catalog_apple_scifi","catalog_apple_documentary","catalog_apple_adventure","catalog_apple_series",
            "catalog_apple_drama","catalog_apple_comedy","catalog_apple_thriller","catalog_apple_crime"};
    static final String[] SORTS={"Исходный порядок","По рейтингу","По году","По названию"};
    static final String[] GENRES={"Все жанры","драма","комедия","боевик","триллер","детектив","ужасы",
            "научная фантастика","приключения","фэнтези","документальный фильм","криминальный фильм"};
    private static SharedPreferences prefs() { return Prefs.store(); }
    static String key(Recs.Pick p) {
        return p.publicUrl!=null ? p.publicUrl : p.videoId!=null ? "video:"+p.videoId
                : p.kind+":"+(p.title==null ? "" : p.title);
    }
    static boolean active() {
        return prefs().getInt("catalogSort",0)!=0 || prefs().getInt("yearFrom",0)>0
                || prefs().getInt("yearTo",0)>0 || prefs().getInt("minRating",0)>0
                || prefs().getInt("genreFilter",0)>0 || !hidden().isEmpty();
    }
    private static Set<String> hidden() { return new HashSet<>(prefs().getStringSet("catalogHidden",new HashSet<>())); }
    static void hide(Recs.Pick p,boolean hide) {
        Set<String> s=hidden(); if(hide) s.add(key(p)); else s.remove(key(p));
        prefs().edit().putStringSet("catalogHidden",s).apply(); Prefs.changed();
    }
    static void clearHidden() { prefs().edit().remove("catalogHidden").apply(); Prefs.changed(); }
    static void filters(int from,int to,int rating,int genre,int sort) {
        prefs().edit().putInt("yearFrom",from).putInt("yearTo",to).putInt("minRating",rating)
                .putInt("genreFilter",genre).putInt("catalogSort",sort).apply(); Prefs.changed();
    }
    static int value(String key) { return prefs().getInt(key,0); }
    static List<Recs.Pick> filter(List<Recs.Pick> input,View view) {
        if(!active()) return input;
        int from=value("yearFrom"),to=value("yearTo"),min=value("minRating"),genre=value("genreFilter"),sort=value("catalogSort");
        Set<String> hidden=hidden();
        ArrayList<Recs.Pick> out=new ArrayList<>();
        HashMap<String,Integer> years=new HashMap<>();
        HashMap<String,Double> scores=new HashMap<>();
        int source=Prefs.ratingSource();
        for(Recs.Pick p:input) {
            if(hidden.contains(key(p))) continue;
            if("provider".equals(p.kind)){out.add(p);continue;}
            JSONObject d=(from>0 || to>0 || genre>0 || sort==2) ? FilmDetails.get(p,view) : null;
            int year=d==null ? 0 : d.optInt("year",0);
            if((from>0 && year<from) || (to>0 && (year==0 || year>to))) continue;
            if(genre>0 && !genreMatches(d,genre)) continue;
            double rating=(min>0 || sort==1) ? FilmRatings.get(p,source,view) : 0;
            if(min>0 && rating<min) continue;
            years.put(key(p),year); scores.put(key(p),rating); out.add(p);
        }
        if(sort==1) out.sort((a,b)->Double.compare(scores.get(key(b)),scores.get(key(a))));
        if(sort==2) out.sort((a,b)->Integer.compare(years.get(key(b)),years.get(key(a))));
        if(sort==3) out.sort((a,b)->a.title.compareToIgnoreCase(b.title));
        return out;
    }
    private static boolean genreMatches(JSONObject d,int genre) {
        JSONArray a=d==null ? null : d.optJSONArray("genres");
        for(int i=0;a!=null && i<a.length();i++) {
            String s=a.optString(i).toLowerCase(Locale.ROOT);
            if(s.contains(GENRES[genre].toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }
    static void save(Recs.Pick p,boolean add) {
        org.json.JSONArray old=savedJson(), next=new JSONArray();
        try {
            for(int i=0;i<old.length();i++) {
                JSONObject o=old.getJSONObject(i);
                if(!key(p).equals(o.optString("key"))) next.put(o);
            }
            if(add) next.put(new JSONObject().put("key",key(p)).put("title",p.title).put("kind",p.kind)
                    .put("url",p.publicUrl).put("backdrop",p.backdrop).put("launch",p.launchUrl)
                    .put("video",p.videoId).put("kpTop",p.kpTop).put("id",p.id));
            prefs().edit().putString("catalogSaved",next.toString()).apply(); Prefs.changed();
        } catch(Exception ignored) {}
    }
    private static JSONArray savedJson() {
        try { return new JSONArray(prefs().getString("catalogSaved","[]")); }
        catch(Exception e) { return new JSONArray(); }
    }
    static List<Recs.Pick> saved() {
        ArrayList<Recs.Pick> out=new ArrayList<>(); JSONArray a=savedJson();
        try {
            for(int i=0;i<a.length();i++) {
                JSONObject o=a.getJSONObject(i); Recs.Pick p=new Recs.Pick();
                p.title=o.optString("title"); p.kind=o.optString("kind"); p.id=o.optInt("id");
                p.publicUrl=o.has("url") && !o.isNull("url") ? o.optString("url") : null;
                p.backdrop=o.optString("backdrop"); p.launchUrl=o.isNull("launch") ? null : o.optString("launch");
                p.videoId=o.isNull("video") ? null : o.optString("video"); p.kpTop=o.optBoolean("kpTop");
                out.add(p);
            }
        } catch(Exception ignored) {}
        return out;
    }
    static boolean saved(Recs.Pick p) {
        for(Recs.Pick x:saved()) if(key(x).equals(key(p))) return true;
        return false;
    }
    static List<Recs.Pick> search(Recs recs,String query) {
        ArrayList<Recs.Pick> out=new ArrayList<>(); Set<String> seen=new HashSet<>();
        String q=query.trim().toLowerCase(Locale.ROOT);
        for(String kind:KINDS) for(Recs.Pick p:recs.now(kind)) {
            if(p.videoId!=null || p.title==null || !p.title.toLowerCase(Locale.ROOT).contains(q)) continue;
            if(seen.add(key(p))) out.add(p);
        }
        return out;
    }
    static void open(android.app.Activity a,Recs.Pick p) {
        if ("provider".equals(p.kind) && p.link!=null) {
            try {
                android.content.Intent i=android.content.Intent.parseUri(p.link,android.content.Intent.URI_INTENT_SCHEME);
                i.setComponent(null); i.setSelector(null); i.setPackage(p.pkg);
                a.startActivity(i);
            } catch(Exception e) { android.widget.Toast.makeText(a,"Приложение не открыло карточку",0).show(); }
        } else if(p.youtubeSearch!=null) YoutubeGate.openSearch(a,p.youtubeSearch);
        else if(p.videoId!=null) YoutubeGate.open(a,p.videoId,p.title);
        else if(p.launchUrl!=null && p.launchUrl.startsWith("https://hd.kinopoisk.ru/film/")) KinopoiskOpen.open(a,p.launchUrl,p.title);
        else if(p.kpTop) KinopoiskSearch.open(a,p.title);
        else if(p.launchUrl!=null && p.launchUrl.contains("ivi.ru")) CatalogOpen.open(a,p.launchUrl,p.title);
        else if(p.publicUrl!=null && (p.publicUrl.startsWith("https://www.ivi.ru/")
                || p.publicUrl.startsWith("https://tv.apple.com/ru/")
                || ServiceCatalogs.packageForUrl(p.publicUrl)!=null)) CatalogOpen.open(a,p.publicUrl,p.title);
        else AlpacSearch.open(a,p.title);
    }
    private CatalogLibrary() {}
}
