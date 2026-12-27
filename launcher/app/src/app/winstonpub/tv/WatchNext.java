package app.winstonpub.tv;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What you were watching in your apps, from Android TV's own lists (TvContract, needs READ_TV_LISTINGS): the system
 * Watch Next list, where Prime Video, Disney+, HBO Max, Plex and others note what you left half-way, and the home
 * screen channels some apps publish under the name "Continue Watching" instead (Stremio). Each app's published
 * order is reversed, with up to ten distinct titles per app. Plex's own in-progress list can also be included.
 */
final class WatchNext {
    private WatchNext() {}
    static volatile boolean hasAlpaca;
    static List<Recs.Pick> recommendations(Context c, String kind) {
        String pkg = "kp_recs".equals(kind) ? "ru.kinopoisk.tv" :
            "youtube_recs".equals(kind) ? "com.google.android.youtube.tv" : "cc.alcopa.tv";
        return forPackage(c,pkg);
    }
    static List<Recs.Pick> forPackage(Context c,String pkg) {
        List<Recs.Pick> out = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        try (Cursor channels = cr.query(TvContract.Channels.CONTENT_URI,
                new String[]{"_id","package_name","display_name"},null,null,null)) {
             while (channels != null && channels.moveToNext()) {
                if (!pkg.equals(channels.getString(1))) continue;
                try (Cursor rows = cr.query(TvContract.buildPreviewProgramsUriForChannel(channels.getLong(0)),
                        new String[]{"_id","title","poster_art_uri","thumbnail_uri","intent_uri"},null,null,"weight DESC")) {
                    while (rows != null && rows.moveToNext() && out.size()<30) {
                        Recs.Pick p=new Recs.Pick();
                        p.id=rows.getInt(0); p.title=rows.getString(1); p.artUrl=rows.getString(2);
                        if(p.artUrl==null) p.artUrl=rows.getString(3);
                        p.link=rows.getString(4); p.pkg=pkg; p.kind="provider";
                        p.meta=channels.getString(2); p.premiere=true; p.backdrop=pkg+"-"+p.id+"-"+java.util.Objects.hashCode(p.artUrl)+".jpg";
                        if(p.title!=null && p.link!=null) out.add(p);
                    }
                }
            }
        } catch(RuntimeException e) { AppLog.w("TV recommendations: "+e); }
        return out;
    }

    static final String PERMISSION = "android.permission.READ_TV_LISTINGS";
    /** Declared by apps that write the TV's lists (apps can also write their own rows and Watch Next without it). */
    private static final String WRITE_EPG = "com.android.providers.tv.permission.WRITE_EPG_DATA";
    static final int PER_APP = 10;
    /** Channel names that mean "continue watching" (apps name their own channel). */
    private static final Set<String> CHANNEL_NAMES = new HashSet<>(java.util.Arrays.asList(
            "continue watching", "продолжить просмотр", "продолжить смотреть", "смотреть дальше",
            "продолжить", "история просмотров", "история", "seguir viendo", "continuar viendo", "continuar assistindo", "continue assistindo",
            // An app's own watch history (SmartTube's "History"): no progress there, the app resumes by itself.
            "history"));

    static final class Item {
        String pkg, title, episode;     // episode: "S2 E5" (in the TV's language) or the episode's title, or null
        String app;                     // the app's name, for the card's details line
        long duration, position, engaged;
        String intent;
        boolean youtubeSearch;
        Recs.Pick ratingPick;
        final Uri pictureUri;
        final String pictureKey, bannerKey;
        private final String picture;

        Item(String pkg, String poster, String thumbnail) {
            this.pkg = pkg;
            picture = thumbnail != null ? thumbnail : poster;
            Uri uri = picture == null ? null : Uri.parse(picture);
            pictureUri = uri != null && ("content".equalsIgnoreCase(uri.getScheme())
                    || "android.resource".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme())) ? uri : null;
            pictureKey = pictureUri == null ? null : picture;
            bannerKey = "banner:" + pkg;
        }

        /**
         * From Plex (Plex.java): the picture is Plex's (a server path or Plex's https artwork), "" for the banner.
         * `server` scopes its key: a path on one server isn't the same picture on another account's.
         */
        static Item plex(String image, String server) {
            return new Item(image, server);
        }

        private Item(String image, String server) {
            pkg = Plex.PKG;
            picture = image.isEmpty() ? null : image;
            pictureUri = null;
            pictureKey = image.isEmpty() ? null : Plex.PICTURE + server + "|" + image;
            bannerKey = "banner:" + pkg;
        }

        /** The picture for a 16:9 card: the thumbnail (usually 16:9) before the poster. */
        String picture() {
            return picture;
        }

        /** 0 to 1, or -1 when there is no position worth showing (not started, or no length). */
        float progress() {
            if (duration <= 0 || position < 1000 || position >= duration) return -1;
            return (float) position / duration;
        }
    }

    /** How a hidden item is remembered: its app and title (apps can't be asked to drop another app's entry). */
    static String hideKey(Item it) {
        return it.pkg + "|" + it.title;
    }

    /** When each app was last opened from WPTV (Recent.note), for the rows of its channel. */
    private static final String OPENED = "watch_opened";

    static void noteOpened(Context c, String pkg) {
        c.getSharedPreferences(OPENED, Context.MODE_PRIVATE).edit().putLong(pkg, System.currentTimeMillis()).apply();
    }

    private static long opened(Context c, String pkg) {
        return pkg == null ? 0 : c.getSharedPreferences(OPENED, Context.MODE_PRIVATE).getLong(pkg, 0);
    }

    // Use only an actual unfinished session from the YouTube app. Opening a clip is not proof of playback.
    private static final String YOUTUBE_HISTORY="youtube_progress_v1";
    private static final String YOUTUBE_PACKAGE="com.google.android.youtube.tv";
    private static synchronized void rememberYoutube(Context c,Item item,boolean finished) {
        android.content.SharedPreferences prefs=c.getSharedPreferences(YOUTUBE_HISTORY,Context.MODE_PRIVATE);
        org.json.JSONArray old;
        try {old=new org.json.JSONArray(prefs.getString("items","[]"));}catch(Exception e){old=new org.json.JSONArray();}
        String key=item.intent!=null?item.intent:item.title;
        if(!finished && old.length()>0) {
            org.json.JSONObject latest=old.optJSONObject(0);
            if(latest!=null && key.equals(latest.optString("key"))
                    && item.engaged-latest.optLong("engaged")<15000
                    && Math.abs(item.position-latest.optLong("position"))<15000)return;
        }
        org.json.JSONArray next=new org.json.JSONArray();
        if(!finished) {
            org.json.JSONObject row=new org.json.JSONObject();
            try {
                row.put("key",key);row.put("title",item.title);row.put("intent",item.intent);
                row.put("picture",item.picture());row.put("duration",item.duration);
                row.put("position",item.position);row.put("engaged",item.engaged);
                next.put(row);
            } catch(org.json.JSONException ignored){return;}
        }
        for(int i=0;i<old.length() && next.length()<PER_APP;i++){
            org.json.JSONObject row=old.optJSONObject(i);
            if(row!=null && !key.equals(row.optString("key")))next.put(row);
        }
        prefs.edit().putString("items",next.toString()).apply();
    }
    private static List<Item> savedYoutube(Context c) {
        List<Item> out=new ArrayList<>();
        try {
            org.json.JSONArray rows=new org.json.JSONArray(c.getSharedPreferences(YOUTUBE_HISTORY,Context.MODE_PRIVATE).getString("items","[]"));
            for(int i=0;i<rows.length() && out.size()<PER_APP;i++){
                org.json.JSONObject row=rows.optJSONObject(i);
                if(row==null || row.optString("title").isEmpty())continue;
                String intent=row.optString("intent","");
                String picture=row.optString("picture","");
                Item item=new Item(YOUTUBE_PACKAGE,null,picture.isEmpty()?null:picture);
                item.title=row.optString("title");item.intent=intent.isEmpty()?null:intent;
                item.youtubeSearch=item.intent==null;
                if(item.youtubeSearch)item.episode="Поиск по названию";
                item.duration=row.optLong("duration");item.position=row.optLong("position");
                item.engaged=row.optLong("engaged");
                if(item.progress()>0)out.add(item);
            }
        } catch(org.json.JSONException ignored){}
        return out;
    }
    static void captureYoutube(Context c) {
        String pkg="com.google.android.youtube.tv";

        try {
            android.media.session.MediaSessionManager manager=c.getSystemService(android.media.session.MediaSessionManager.class);
            if(manager==null)return;
            for(android.media.session.MediaController controller:manager.getActiveSessions(NowPlaying.component(c))){
                if(!pkg.equals(controller.getPackageName()))continue;
                android.media.MediaMetadata meta=controller.getMetadata();
                android.media.session.PlaybackState state=controller.getPlaybackState();
                if(meta==null || state==null || (state.getState()!=android.media.session.PlaybackState.STATE_PAUSED
                        && state.getState()!=android.media.session.PlaybackState.STATE_PLAYING)) continue;
                long duration=meta.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION);
                long pos=state.getPosition();
                if(duration<30000 || pos<0)continue;
                if(state.getState()==android.media.session.PlaybackState.STATE_PLAYING && state.getLastPositionUpdateTime()>0)
                    pos+=Math.max(0,android.os.SystemClock.elapsedRealtime()-state.getLastPositionUpdateTime())*state.getPlaybackSpeed();
                android.media.MediaDescription description=meta.getDescription();
                if(description==null)continue;
                String id=description.getMediaId();
                Uri uri=description.getMediaUri();
                if(uri!=null && uri.isHierarchical() && uri.getQueryParameter("v")!=null)id=uri.getQueryParameter("v");
                if(description.getTitle()==null)continue;
                if(pos>=duration-2000){
                    Item finished=new Item(pkg,null,null);
                    finished.title=description.getTitle().toString();
                    if(id!=null && id.matches("[A-Za-z0-9_-]{11}"))finished.intent="https://www.youtube.com/watch?v="+id;
                    rememberYoutube(c,finished,true);
                    continue;
                }
                if(pos<3000)continue;
                boolean direct=id!=null && id.matches("[A-Za-z0-9_-]{11}");
                Item item=new Item(pkg,null,direct?"https://i.ytimg.com/vi/"+id+"/hqdefault.jpg":null);
                item.title=description.getTitle().toString();
                item.duration=duration; item.position=pos; item.engaged=System.currentTimeMillis();
                if(direct)item.intent="https://www.youtube.com/watch?v="+id; else {item.episode="Поиск по названию"; item.youtubeSearch=true;}
                rememberYoutube(c,item,false); return;
            }
        } catch(SecurityException ignored) {
            // Notification access is optional and is never enabled here.
        } catch(RuntimeException e) { AppLog.w("YouTube session unavailable"); }
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Read providers off the main thread, reversing each service's published order. */
    static List<Item> load(Context c) {
        Plex.Lists plex = Plex.lists(c);   // signed in to Plex, with or without the TV's lists
        if (!allowed(c) && plex.watching.isEmpty() && !NowPlaying.allowed(c)) return Collections.emptyList();
        List<Item> all = new ArrayList<>();
        if (allowed(c)) {
            ContentResolver cr = c.getContentResolver();
            all.addAll(read(cr, TvContract.WatchNextPrograms.CONTENT_URI));
            for (long channel : continueChannels(cr, c.getPackageName())) {
                // A channel's rows have no engagement time: the newest (highest weight) takes the time the app was
                // last opened from here, the next ones a millisecond less each, so they sort among the other apps'.
                List<Item> rows = read(cr, TvContract.buildPreviewProgramsUriForChannel(channel));
                for (int i = 0; i < rows.size(); i++) {
                    Item it = rows.get(i);
                    long opened = opened(c, it.pkg);
                    if (it.engaged <= 0 && opened > 0) it.engaged = opened - i;
                }
                all.addAll(rows);
            }
        }
        if(NowPlaying.allowed(c)){
            Set<String> present=new HashSet<>();
            for(Item item:all)if(YOUTUBE_PACKAGE.equals(item.pkg))
                present.add(item.intent!=null?item.intent:item.title);
            for(Item saved:savedYoutube(c)){
                String key=saved.intent!=null?saved.intent:saved.title;
                if(present.add(key))all.add(saved);
            }
        }
        Set<String> off = Prefs.watchOff(), hidden = Prefs.watchHidden();
        if (!plex.watching.isEmpty()) {
            // Plex's own list replaces what Plex shares on the TV (Google TV), which would only repeat it. Until it has
            // something (signed out, the first fetch, no server), the TV's Plex rows stay.
            for (java.util.Iterator<Item> i = all.iterator(); i.hasNext(); ) if (Plex.PKG.equals(i.next().pkg)) i.remove();
            // Mixed in with the other apps' titles by when each was last watched, as theirs are.
            all.addAll(plex.watching);
        }
        for (java.util.Iterator<Item> i = all.iterator(); i.hasNext(); ) {
            Item it = i.next();
            if (off.contains(it.pkg) || hidden.contains(hideKey(it))) i.remove();
        }
        // Keep each provider's order before sorting the slots used to mix services together.
        Map<String, java.util.ArrayDeque<Item>> reversed = new HashMap<>();
        Map<String, Set<String>> titles = new HashMap<>();
        for (int i = all.size() - 1; i >= 0; i--) {
            Item it = all.get(i);
            java.util.ArrayDeque<Item> queue = reversed.get(it.pkg);
            if (queue == null) {
                queue = new java.util.ArrayDeque<>();
                reversed.put(it.pkg, queue);
                titles.put(it.pkg, new HashSet<>());
            }
            String title = it.title.trim().toLowerCase(Locale.ROOT);
            if (queue.size() < PER_APP && titles.get(it.pkg).add(title)) queue.addLast(it);
        }
        Collections.sort(all, (a, b) -> Long.compare(b.engaged, a.engaged));
        List<Item> out = new ArrayList<>();
        Map<String, String> appNames = new HashMap<>();
        for (Item slot : all) {
            java.util.ArrayDeque<Item> queue = reversed.get(slot.pkg);
            if (queue == null || queue.isEmpty()) continue;
            Item it = queue.removeFirst();
            if (!appNames.containsKey(it.pkg)) appNames.put(it.pkg, appName(c, it.pkg));
            it.app = appNames.get(it.pkg);
            out.add(it);
        }
        return out;
    }

    /**
     * The apps that can feed Continue Watching (Settings, off the main thread): those allowed to write Android TV's
     * lists, plus any publishing right now. As {package, name}, sorted by name, without WPTV.
     */
    static List<String[]> sources(Context c) {
        Set<String> pkgs = new HashSet<>();
        PackageManager pm = c.getPackageManager();
        try {
            for (android.content.pm.PackageInfo p : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
                if (p.requestedPermissions == null) continue;
                for (String perm : p.requestedPermissions) {
                    if (WRITE_EPG.equals(perm)) { pkgs.add(p.packageName); break; }
                }
            }
        } catch (RuntimeException e) {
            AppLog.w("continue watching apps: " + e.getMessage());
        }
        if (allowed(c)) {
            ContentResolver cr = c.getContentResolver();
            packages(cr, TvContract.WatchNextPrograms.CONTENT_URI, TvContract.WatchNextPrograms.COLUMN_PACKAGE_NAME, null, pkgs);
            // Home screen rows (not the tuner's channels): apps write these, and Watch Next, without any permission.
            packages(cr, TvContract.Channels.CONTENT_URI, TvContract.Channels.COLUMN_PACKAGE_NAME, TvContract.Channels.COLUMN_TYPE, pkgs);
        }
        if (Plex.available()) pkgs.add(Plex.PKG);   // its row signs in to Plex too
        pkgs.remove(c.getPackageName());
        // Only apps you can open from the TV: leaves out system pieces (Shell) and home screens (other launchers),
        // which ask for the permission but have nothing to resume.
        Set<String> homes = new HashSet<>();
        for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(
                new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)) {
            homes.add(ri.activityInfo.packageName);
        }
        List<String[]> out = new ArrayList<>();
        // Plex stays while signed in, even uninstalled: its row is where the account is signed out.
        boolean plexAccount = Plex.signedIn(c);
        for (String p : pkgs) {
            boolean keep = plexAccount && Plex.PKG.equals(p);
            if (!keep && (homes.contains(p) || HomeApps.launchIntent(pm, p) == null)) continue;
            String name = keep && appName(c, p).isEmpty() ? "Plex" : appName(c, p);
            out.add(new String[] {p, name.isEmpty() ? p : name});
        }
        Collections.sort(out, (a, b) -> a[1].toLowerCase(Locale.ROOT).compareTo(b[1].toLowerCase(Locale.ROOT)));
        return out;
    }

    /** The packages in a TvContract table (only preview channels when typeColumn is given). */
    private static void packages(ContentResolver cr, Uri uri, String column, String typeColumn, Set<String> out) {
        String[] projection = typeColumn == null ? new String[] {column} : new String[] {column, typeColumn};
        try (Cursor cur = cr.query(uri, projection, null, null, null)) {
            if (cur == null) return;
            while (cur.moveToNext()) {
                if (typeColumn != null && !TvContract.Channels.TYPE_PREVIEW.equals(cur.getString(1))) continue;
                String p = cur.isNull(0) ? null : cur.getString(0);
                if (p != null) out.add(p);
            }
        } catch (RuntimeException e) {
            AppLog.w("continue watching apps " + uri + ": " + e.getMessage());
        }
    }

    private static String appName(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private static boolean isContinueName(String name){
        String n=name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
        for(String label:CHANNEL_NAMES) if(n.equals(label)||n.startsWith(label+" ")||n.endsWith(" "+label))return true;
        return false;
    }
    private static List<Long> continueChannels(ContentResolver cr, String self) {
        List<Long> ids = new ArrayList<>();
        try (Cursor cur = cr.query(TvContract.Channels.CONTENT_URI,
                new String[] {TvContract.Channels._ID, TvContract.Channels.COLUMN_DISPLAY_NAME,
                        TvContract.Channels.COLUMN_PACKAGE_NAME}, null, null, null)) {
            if (cur == null) return ids;
            int id = cur.getColumnIndex(TvContract.Channels._ID);
            int name = cur.getColumnIndex(TvContract.Channels.COLUMN_DISPLAY_NAME);
            int pkg = cur.getColumnIndex(TvContract.Channels.COLUMN_PACKAGE_NAME);
            while (cur.moveToNext()) {
                String n = name < 0 ? null : cur.getString(name), p = pkg < 0 ? null : cur.getString(pkg);
                if (n != null && isContinueName(n) && !self.equals(p)) {
                    ids.add(cur.getLong(id));
                }
            }
        } catch (RuntimeException e) {
            AppLog.w("continue watching channels: " + e.getMessage());
        }
        return ids;
    }

    private static List<Item> read(ContentResolver cr, Uri uri) {
        List<Item> out = new ArrayList<>();
        List<String> projection = new ArrayList<>(java.util.Arrays.asList(
                TvContract.WatchNextPrograms.COLUMN_BROWSABLE,
                TvContract.WatchNextPrograms.COLUMN_TITLE,
                TvContract.WatchNextPrograms.COLUMN_PACKAGE_NAME,
                TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
                TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
                TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE,
                TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS,
                TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
                TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI,
                TvContract.WatchNextPrograms.COLUMN_THUMBNAIL_URI,
                TvContract.WatchNextPrograms.COLUMN_INTENT_URI));
        // Preview programs have no engagement time or Watch Next type.
        if (TvContract.WatchNextPrograms.CONTENT_URI.equals(uri)) {
            projection.add(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS);
            projection.add(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE);
        }
        // A channel's rows newest first: apps give the newest the highest weight (SmartTube's History does).
        String order = TvContract.WatchNextPrograms.CONTENT_URI.equals(uri) ? null
                : TvContract.PreviewPrograms.COLUMN_WEIGHT + " DESC";
        try (Cursor cur = cr.query(uri, projection.toArray(new String[0]), null, null, order)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {

                if ("0".equals(text(cur, TvContract.WatchNextPrograms.COLUMN_BROWSABLE))) continue;
                // Saved for later, not something you're in the middle of.
                if (number(cur, TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE)
                        == TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST) continue;
                String title = text(cur, TvContract.WatchNextPrograms.COLUMN_TITLE);
                String pkg = text(cur, TvContract.WatchNextPrograms.COLUMN_PACKAGE_NAME);
                if (title == null || pkg == null) continue;
                Item it = new Item(pkg, text(cur, TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI),
                        text(cur, TvContract.WatchNextPrograms.COLUMN_THUMBNAIL_URI));
                it.title = title;
                String season = text(cur, TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER);
                String episode = text(cur, TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER);
                // Season and episode as each language writes them: "S2 E5", "T2 E5" (temporada), "St. 2 F. 5".
                it.episode = season != null && episode != null
                        ? Ui.trf("S{season} E{episode}", "season", season, "episode", episode)
                        : text(cur, TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE);
                if (it.episode != null && (it.episode.isEmpty() || it.title.contains(it.episode))) it.episode = null;
                it.duration = number(cur, TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS);
                it.position = number(cur, TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS);
                it.engaged = number(cur, TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS);
                it.intent = text(cur, TvContract.WatchNextPrograms.COLUMN_INTENT_URI);
                out.add(it);
            }
        } catch (RuntimeException e) {   // a provider that refuses (no permission on some firmware) means nothing to show
            AppLog.w("continue watching " + uri + ": " + e.getMessage());
        }
        return out;
    }

    private static String text(Cursor c, String column) {
        int i = c.getColumnIndex(column);
        return i < 0 || c.isNull(i) ? null : c.getString(i);
    }

    private static long number(Cursor c, String column) {
        int i = c.getColumnIndex(column);
        return i < 0 || c.isNull(i) ? 0 : c.getLong(i);
    }
}
