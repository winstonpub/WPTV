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
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Public Russian YouTube music chart via Chartex, and videos opened from WPTV. */
final class YoutubePicks {
    private static final String PAGE="https://chartex.com/charts/youtube-music-videos/daily/russia";
    private static final Pattern CHUNK=Pattern.compile("(?s)self\\.__next_f\\.push\\((\\[.*?\\])\\)</script>");
    private static final Pattern START=Pattern.compile("\\{\"song_primary_key\":");
    private static final Pattern NAME=Pattern.compile("\"song_name\":(\"(?:\\\\.|[^\"\\\\])*\")");
    private static final Pattern ARTIST=Pattern.compile("\"song_artists\":(\"(?:\\\\.|[^\"\\\\])*\")");
    private static final Pattern VIDEO=Pattern.compile("\"video_id\":\"([A-Za-z0-9_-]{11})\"");
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Context context;
    private final SharedPreferences prefs;
    private long checked;
    YoutubePicks(Context c) {
        context=c.getApplicationContext();
        prefs=context.getSharedPreferences("youtube_picks",Context.MODE_PRIVATE);
    }
    List<Recs.Pick> now(String kind) {
        boolean recent="recent".equals(kind);
        List<Recs.Pick> out=new ArrayList<>();
        try {
            String saved=prefs.getString(recent ? "recent" : kind,"");
            if (saved.isEmpty() && "ru".equals(kind)) saved=prefs.getString("chart","");
            JSONArray a;
            if (saved.isEmpty() && "ru".equals(kind)) {
                try (InputStream in=context.getAssets().open("youtube.json")) { a=new JSONArray(read(in)); }
            } else a=saved.isEmpty() ? new JSONArray() : new JSONArray(saved);
            for (int i=0;i<a.length() && out.size()<Prefs.cards();i++) {
                JSONObject o=a.getJSONObject(i);
                String id=o.optString("video");
                String search=o.optString("search","");
                if (!id.matches("[A-Za-z0-9_-]{11}") && search.isEmpty()) continue;
                Recs.Pick p=new Recs.Pick();
                p.id=(id+search).hashCode(); p.videoId=id.isEmpty()?null:id;
                p.youtubeSearch=search.isEmpty()?null:search; p.title=o.getString("title");
                
                p.kind="video"; p.premiere=true; p.backdrop="youtube-"+id+".jpg";
                p.artUrl=o.optString("art","https://i.ytimg.com/vi/"+id+"/hqdefault.jpg");
                p.meta=recent ? "YouTube · Недавно открытые" : "YouTube · "+o.optString("artist");
                out.add(p);
            }
        } catch (Exception e) { AppLog.w("YouTube list: "+e.getMessage()); }
        return out;
    }
    static void opened(Context c,String id,String title) {
        if (id==null || !id.matches("[A-Za-z0-9_-]{11}")) return;
        SharedPreferences p=c.getSharedPreferences("youtube_picks",Context.MODE_PRIVATE);
        try {
            JSONArray old=new JSONArray(p.getString("recent","[]")), next=new JSONArray();
            next.put(new JSONObject().put("video",id).put("title",title));
            for (int i=0;i<old.length() && next.length()<50;i++)
                if (!id.equals(old.getJSONObject(i).optString("video"))) next.put(old.getJSONObject(i));
            p.edit().putString("recent",next.toString()).apply();
        } catch (Exception ignored) {}
    }
    private static String fetch(String url) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Android TV) WPTV");
        try (InputStream in=c.getInputStream()) { return read(in); }
        finally { c.disconnect(); }
    }
    private static JSONObject obj(String id,String title,String artist) throws Exception {
        return new JSONObject().put("video",id).put("title",title).put("artist",artist);
    }
    // YouTube Charts' public web client. The endpoint may change independently of WPTV.
    private static JSONArray chart(String region,boolean videos) throws Exception {
        Matcher publicKey=Pattern.compile("AIza[0-9A-Za-z_-]{35}").matcher(fetch("https://music.youtube.com/"));
        if (!publicKey.find()) throw new java.io.IOException("YouTube web client unavailable");
        String key=publicKey.group();
        JSONObject client=new JSONObject().put("clientName","WEB_MUSIC_ANALYTICS")
            .put("clientVersion","0.2").put("gl",region.isEmpty()?"US":region)
            .put("hl","en").put("theme","MUSIC");
        JSONObject context=new JSONObject().put("capabilities",new JSONObject()).put("client",client)
            .put("request",new JSONObject().put("internalExperimentFlags",new JSONArray()));
        String chartId=videos?"daily:0:0":"weekly:0:0";
        if (!region.isEmpty()) chartId+=":"+region;
        JSONObject body=new JSONObject().put("browseId","FEmusic_analytics_charts_home").put("context",context)
            .put("query","chart_params_type="+(videos?"DAY":"WEEK")+
                "&perspective=CHART&flags=viral_video_chart&selected_chart="+(videos?"VIDEOS":"TRACKS")+
                "&chart_params_id="+chartId);
        HttpURLConnection c=(HttpURLConnection)new URL("https://charts.youtube.com/youtubei/v1/browse?alt=json&key="+key).openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true); c.setConnectTimeout(8000); c.setReadTimeout(12000);
        c.setRequestProperty("Content-Type","application/json");
        c.setRequestProperty("User-Agent","Mozilla/5.0");
        try {
            try (java.io.OutputStream out=c.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            JSONObject root;
            try (InputStream in=c.getInputStream()) { root=new JSONObject(read(in)); }
            JSONArray out=new JSONArray();
            collectChart(root,out);
            return out;
        } finally { c.disconnect(); }
    }
    // Apple Music publishes keyless country charts. Combine several markets for an international list.
    private static JSONArray appleChart(String region,boolean clips) throws Exception {
        String[] markets=region.isEmpty()?new String[]{"us","gb","br","in","jp"}:new String[]{region.toLowerCase(java.util.Locale.US)};
        java.util.LinkedHashMap<String,JSONObject> songs=new java.util.LinkedHashMap<>();
        java.util.HashMap<String,Integer> scores=new java.util.HashMap<>();
        for (String market:markets) {
            try {
                JSONObject root=new JSONObject(fetch("https://rss.applemarketingtools.com/api/v2/"+market+"/music/most-played/25/songs.json"));
                JSONArray rows=root.getJSONObject("feed").getJSONArray("results");
                for (int n=0;n<rows.length();n++) {
                    JSONObject row=rows.getJSONObject(n);
                    String title=row.optString("name"), artist=row.optString("artistName");
                    if (title.isEmpty() || artist.isEmpty()) continue;
                    String key=(title+" "+artist).toLowerCase(java.util.Locale.ROOT);
                    if (!songs.containsKey(key)) songs.put(key,new JSONObject()
                        .put("title",title).put("artist",artist+" · Apple Music")
                        .put("search",artist+" "+title+(clips?" official music video":""))
                        .put("art",row.optString("artworkUrl100").replace("100x100","600x600")));
                    scores.put(key,scores.getOrDefault(key,0)+25-n);
                }
            } catch(Exception e) { AppLog.w("Apple Music chart "+market+": "+e.getClass().getSimpleName()); }
        }
        List<String> keys=new ArrayList<>(songs.keySet());
        java.util.Collections.sort(keys,(a,b)->Integer.compare(scores.get(b),scores.get(a)));
        JSONArray out=new JSONArray();
        for (String key:keys) { if (out.length()>=20) break; out.put(songs.get(key)); }
        return out;
    }    private static void collectChart(Object node,JSONArray out) throws Exception {
        if (out.length()>=20) return;
        if (node instanceof JSONObject) {
            JSONObject o=(JSONObject)node;
            String id=o.optString("encryptedVideoId",o.optString("id"));
            String title=o.optString("title",o.optString("name"));
            if (id.matches("[A-Za-z0-9_-]{11}") && !title.isEmpty()) {
                String artist="";
                JSONArray artists=o.optJSONArray("artists");
                if (artists!=null && artists.optJSONObject(0)!=null) artist=artists.optJSONObject(0).optString("name");
                boolean duplicate=false;
                for (int i=0;i<out.length();i++) if (id.equals(out.getJSONObject(i).optString("video"))) duplicate=true;
                if (!duplicate) out.put(obj(id,title,artist));
                return;
            }
            java.util.Iterator<String> keys=o.keys();
            while(keys.hasNext()) collectChart(o.opt(keys.next()),out);
        } else if (node instanceof JSONArray) {
            JSONArray a=(JSONArray)node;
            for(int i=0;i<a.length();i++) collectChart(a.opt(i),out);
        }
    }
    private void save(String kind,JSONArray a,Runnable changed) {
        if (a.length()==0) return;
        String value=a.toString();
        if (!value.equals(prefs.getString(kind,""))) {
            prefs.edit().putString(kind,value).apply();
            changed.run();
        }
    }
    synchronized void refresh(Runnable changed) {
        long now=SystemClock.elapsedRealtime();
        if (checked!=0 && now-checked<1800000L) return;
        checked=now;
        IO.execute(() -> {
            String[] kinds={"global","foreign","ru","clips"};
            String[] regions={"","US","RU",""};
            for (int i=0;i<kinds.length;i++) {
                try {
                    JSONArray result=chart(regions[i],i==3);
                    if (result.length()>0) { save(kinds[i],result,changed); continue; }
                } catch(Exception e) { AppLog.w("YouTube chart "+kinds[i]+": "+e.getClass().getSimpleName()); }
                try { save(kinds[i],appleChart(regions[i],i==3),changed); }
                catch(Exception e) { AppLog.w("Music chart fallback: "+e.getClass().getSimpleName()); }
            }
        });
    }    synchronized void invalidate() { checked=0; }
    static JSONArray parse(String html) throws Exception {
        StringBuilder all=new StringBuilder();
        Matcher chunks=CHUNK.matcher(html);
        while (chunks.find()) all.append(new JSONArray(chunks.group(1)).optString(1));
        String text=all.toString();
        Matcher starts=START.matcher(text);
        List<Integer> positions=new ArrayList<>();
        while (starts.find()) positions.add(starts.start());
        JSONArray out=new JSONArray(); HashSet<String> seen=new HashSet<>();
        for (int i=0;i<positions.size() && out.length()<20;i++) {
            String part=text.substring(positions.get(i),i+1<positions.size()?positions.get(i+1):text.length());
            Matcher n=NAME.matcher(part), a=ARTIST.matcher(part), v=VIDEO.matcher(part);
            if (!n.find() || !a.find() || !v.find() || !seen.add(v.group(1))) continue;
            out.put(new JSONObject().put("video",v.group(1))
                    .put("title",new JSONArray("["+n.group(1)+"]").getString(0))
                    .put("artist",new JSONArray("["+a.group(1)+"]").getString(0)));
        }
        return out;
    }
    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] b=new byte[8192]; int n;
        while ((n=in.read(b))!=-1) {
            if (out.size()+n>5*1024*1024) throw new java.io.IOException("Page too large");
            out.write(b,0,n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
