package app.winstonpub.tv;

import android.content.Context;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Public film metadata, cached independently of the catalog that supplied the card. */
final class FilmDetails {
    private static final ExecutorService IO=NetworkJobs.POOL;
    private static final Set<String> pending=new HashSet<>();
    private static android.content.SharedPreferences cache;
    static synchronized JSONObject get(Recs.Pick p,View view) {
        if(p==null || p.videoId!=null) return null;
        if(cache==null) cache=view.getContext().getApplicationContext().getSharedPreferences("film_details",Context.MODE_PRIVATE);
        String key=CatalogLibrary.key(p);
        if(cache.getLong(key+":until",0)>System.currentTimeMillis()) {
            try { return new JSONObject(cache.getString(key,"{}")); } catch(Exception e) { return null; }
        }
        if(pending.size()>=80 || !pending.add(key)) return null;
        WeakReference<View> target=new WeakReference<>(view);
        IO.execute(()->{
            JSONObject result=new JSONObject();
            try {
                JSONObject entity=FilmRatings.entityFor(p);
                JSONObject claims=entity==null ? null : entity.optJSONObject("claims");
                if(claims!=null) {
                    String date=value(claims.optJSONArray("P577"));
                    if(date.isEmpty()) date=value(claims.optJSONArray("P580"));
                    if(date.matches("[+-][0-9]{4}.*")) result.put("year",Integer.parseInt(date.substring(1,5)));
                    JSONObject duration=data(claims.optJSONArray("P2047"));
                    if(duration!=null && duration.optJSONObject("value")!=null) {
                        JSONObject v=duration.getJSONObject("value");
                        double n=Double.parseDouble(v.optString("amount").replace("+",""));
                        String unit=v.optString("unit");
                        if(unit.endsWith("/Q25235")) n*=60;
                        else if(unit.endsWith("/Q11574")) n/=60;
                        else if(!unit.endsWith("/Q7727")) n=0;
                        if(n>0 && n<10000) result.put("minutes",(int)Math.round(n));
                    }
                    JSONArray genres=claims.optJSONArray("P136");
                    ArrayList<String> ids=new ArrayList<>();
                    for(int i=0;genres!=null && i<genres.length() && ids.size()<8;i++) {
                        JSONObject d=data(genres,i);
                        JSONObject v=d==null ? null : d.optJSONObject("value");
                        if(v!=null && v.optString("id").matches("Q[0-9]+")) ids.add(v.optString("id"));
                    }
                    if(!ids.isEmpty()) {
                        JSONObject labels=new JSONObject(FilmRatings.read("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json"
                                +"&props=labels&languages=ru%7Cen&languagefallback=1&ids="+android.net.Uri.encode(android.text.TextUtils.join("|",ids))))
                                .getJSONObject("entities");
                        JSONArray names=new JSONArray();
                        for(String id:ids) {
                            JSONObject labelsFor=labels.getJSONObject(id).optJSONObject("labels");
                            if(labelsFor==null) continue;
                            JSONObject label=labelsFor.optJSONObject("ru");
                            if(label==null) label=labelsFor.optJSONObject("en");
                            if(label!=null) names.put(label.optString("value"));
                        }
                        result.put("genres",names);
                    }
                }
            } catch(Exception e) { AppLog.w("Film details: "+e.getClass().getSimpleName()); }
            finally {
                synchronized(FilmDetails.class) {
                    cache.edit().putString(key,result.toString()).putLong(key+":until",
                            System.currentTimeMillis()+(result.length()>0 ? 86400000L : 3600000L)).apply();
                    pending.remove(key);
                }
                View v=target.get(); if(v instanceof HomeView) ((HomeView)v).catalogDataReady();
                else if(v instanceof CatalogToolsActivity.ToolsView) ((CatalogToolsActivity.ToolsView)v).dataReady();
                else if(v!=null) v.postInvalidate();
            }
        });
        return null;
    }
    private static JSONObject data(JSONArray a,int i) {
        JSONObject s=a==null ? null : a.optJSONObject(i);
        JSONObject m=s==null ? null : s.optJSONObject("mainsnak");
        return m==null ? null : m.optJSONObject("datavalue");
    }
    private static JSONObject data(JSONArray a) { return data(a,0); }
    private static String value(JSONArray a) {
        JSONObject d=data(a); JSONObject v=d==null ? null : d.optJSONObject("value");
        return v==null ? "" : v.optString("time");
    }
    static String description(JSONObject d) {
        if(d==null) return "";
        ArrayList<String> parts=new ArrayList<>();
        JSONArray genres=d.optJSONArray("genres");
        for(int i=0;genres!=null && i<Math.min(3,genres.length());i++) parts.add(genres.optString(i));
        if(d.optInt("minutes")>0) parts.add(d.optInt("minutes")+" мин");
        return android.text.TextUtils.join(" · ",parts);
    }
    private FilmDetails() {}
}
