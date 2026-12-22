package app.winstonpub.tv;
import android.content.*;
import org.json.*;
import java.util.*;
/** Profiles contain validated launcher preferences only. Credentials and system permissions are excluded. */
final class FamilyProfiles {
    private static SharedPreferences store(Context c) { return c.getSharedPreferences("family_profiles",0); }
    static JSONObject all(Context c) {
        try { return new JSONObject(store(c).getString("profiles","{}")); } catch(Exception e) { return new JSONObject(); }
    }
    static String active(Context c) { return store(c).getString("active","Основной"); }
    private static JSONObject snapshot() throws Exception {
        JSONObject out=new JSONObject();
        Map<String,?> values=Prefs.store().getAll();
        List<String> keys=new ArrayList<>(BackupRules.managed()); keys.addAll(BackupRules.city()); keys.addAll(Arrays.asList("homeBackgroundMode","phoneWallpaper","homeWallhaven","saverBackground","saverPhoto"));
        for(String k:keys) {
            Object v=values.get(k);
            if(v instanceof Set) out.put(k,new JSONArray((Set<?>)v));
            else if(v instanceof String || v instanceof Integer || v instanceof Boolean) out.put(k,v);
        }
        return out;
    }
    static synchronized void save(Context c) {
        try {
            JSONObject all=all(c); all.put(active(c),snapshot());
            store(c).edit().putString("profiles",all.toString()).commit();
        } catch(Exception ignored) {}
    }
    static synchronized boolean create(Context c,String name) {
        name=name.trim();
        if(name.isEmpty() || name.length()>32 || all(c).has(name)) return false;
        save(c);
        try {
            JSONObject a=all(c); a.put(name,snapshot()); store(c).edit().putString("profiles",a.toString()).commit();
            return select(c,name);
        } catch(Exception e) { return false; }
    }
    static synchronized boolean select(Context c,String name) {
        if(name.equals(active(c))) return true;
        save(c);
        JSONObject snap=all(c).optJSONObject(name);
        if(snap==null) return false;
        try {
            SharedPreferences.Editor ed=Prefs.store().edit();
            List<String> keys=new ArrayList<>(BackupRules.managed()); keys.addAll(BackupRules.city()); keys.addAll(Arrays.asList("homeBackgroundMode","phoneWallpaper","homeWallhaven","saverBackground","saverPhoto"));
            for(String k:keys) {
                ed.remove(k);
                if(!snap.has(k)) continue;
                Object v=snap.opt(k);
                if(v instanceof Boolean) ed.putBoolean(k,(Boolean)v);
                else if(v instanceof Integer) ed.putInt(k,(Integer)v);
                else if(v instanceof String) ed.putString(k,(String)v);
                else if(v instanceof JSONArray && k.equals("watchOff")) {
                    Set<String> set=new HashSet<>(); JSONArray arr=(JSONArray)v;
                    for(int i=0;i<arr.length();i++) set.add(arr.optString(i)); ed.putStringSet(k,set);
                }
            }
            if(!ed.commit()) return false;
            store(c).edit().putString("active",name).commit(); Prefs.changed(); return true;
        } catch(Exception e) { return false; }
    }
    static void delete(Context c,String name) {
        if(name.equals(active(c)) || name.equals("Основной")) return;
        try { JSONObject a=all(c); a.remove(name); store(c).edit().putString("profiles",a.toString()).apply(); } catch(Exception ignored) {}
    }
}