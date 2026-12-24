package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/** Reads the profile and watchlist pages if Kinorium publishes them to ordinary unauthenticated clients. */
final class KinoriumPicks {
    private static final String SITE = "https://ru.kinorium.com";
    private static final String ART = "https://ru-images-s.kinorium.com/movie/600/";
    private static final long REFRESH_MS = 30 * 60 * 1000L;
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private final SharedPreferences cache;
    private final Context context;
    private String checkedNick = "";
    private long checkedAt;
    private boolean fetching;

    KinoriumPicks(Context context) {
        this.context = context.getApplicationContext();
        cache = context.getSharedPreferences("kinorium_picks", Context.MODE_PRIVATE);
    }
    static String status(Context context) {
        SharedPreferences store = context.getSharedPreferences("kinorium_picks", Context.MODE_PRIVATE);
        String nick = Prefs.kinoriumNick();
        return nick.equals(store.getString("statusNick", "")) ? store.getString("status", "Ожидание синхронизации") : "Ожидание синхронизации";
    }

    List<Recs.Pick> now(String kind) {
        List<Recs.Pick> picks = new ArrayList<>();
        String nick = Prefs.kinoriumNick();
        if (nick.isEmpty() || !nick.equals(cache.getString("nick", ""))) return picks;
        try {
            JSONArray rows = new JSONArray(cache.getString("items", "[]"));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                boolean serial = row.optBoolean("serial");
                String type = serial ? "tv" : "movie";
                if (kind != null && !kind.equals(type)) continue;
                Recs.Pick p = new Recs.Pick();
                p.id = row.getInt("id");
                p.kind = type;
                p.title = row.getString("title");
                p.backdrop = "kinorium-" + p.id + ".jpg";
                p.artUrl = ART + p.id + ".jpg";
                p.publicUrl = SITE + "/" + p.id + "/";
                p.meta = "Кинориум · Буду смотреть";
                p.rating = row.optDouble("rating", 0);
                p.ratingSource = 4;
                FilmRatings.rememberKinorium(context,p.id,p.rating);
                picks.add(p);
            }
        } catch (Exception e) { AppLog.w("Kinorium cache: " + e.getMessage()); }
        if (picks.size() <= Prefs.cards()) return picks;
        List<Recs.Pick> selected = new ArrayList<>();
        int first = (int)((System.currentTimeMillis() / 3600000L * Prefs.cards()) % picks.size());
        for (int i = 0; i < Prefs.cards(); i++) selected.add(picks.get((first + i) % picks.size()));
        return selected;
    }

    synchronized void refresh(Executor io, Runnable changed) {
        String nick = Prefs.kinoriumNick();
        if (nick.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        if (fetching || nick.equals(checkedNick) && checkedAt != 0 && now - checkedAt < REFRESH_MS) return;
        checkedNick = nick;
        checkedAt = now;
        fetching = true;
        cache.edit().putString("statusNick", nick).putString("status", "Синхронизация…").apply();
        io.execute(() -> {
            try {
                String address = SITE + "/user/" + nick + "/";
                KinoriumProfile.Lists profile;
                String profileHtml="";
                try { profileHtml=request(address); profile = KinoriumProfile.parse(profileHtml, false); }
                catch (IOException e) { profile = new KinoriumProfile.Lists(); }
                if (profile.userId.isEmpty()) {
                    profileHtml=KinoriumRenderedList.read(context, address, true);
                    profile = KinoriumProfile.parse(profileHtml, false);
                    AppLog.w("Kinorium rendered profile: resolved=" + !profile.userId.isEmpty());
                }
                if (profile.userId.isEmpty()) throw new IOException("Профиль не найден. Попробуйте ссылку или ID");
                if (nick.equals(Prefs.kinoriumNick())) cache.edit().putString("profileId_"+nick,profile.userId).apply();
                java.util.regex.Matcher total=java.util.regex.Pattern.compile("filmCount[^>]*>.{0,300}?class=.value.>([0-9 ]+)<",java.util.regex.Pattern.DOTALL).matcher(profileHtml);
                if(total.find())cache.edit().putString("watched_"+nick,total.group(1).trim()).apply();
                boolean avatarReady=KinoriumAvatar.update(context,nick,address,profileHtml);
                if (!avatarReady || !KinoriumAvatar.hasName(context,nick)) {
                    try {
                        String rendered=KinoriumRenderedList.read(context,address,true);
                        KinoriumAvatar.update(context,nick,address,rendered,!avatarReady);
                    } catch (IOException e) { AppLog.w("Kinorium avatar: "+e.getMessage()); }
                }
                try {
                    String badgeAddress = SITE + "/user/" + profile.userId + "/badges/";
                    String badgeHtml;
                    try { badgeHtml = request(badgeAddress); } catch (IOException e) { badgeHtml = ""; }
                    if (!badgeHtml.contains("<ul class=\"badgesList\""))
                        badgeHtml = KinoriumRenderedList.badges(context, badgeAddress);
                    if (badgeHtml.contains("<ul class=\"badgesList\"")) {
                        JSONArray badges = KinoriumBadges.parse(badgeHtml);
                        if (nick.equals(Prefs.kinoriumNick())) KinoriumBadges.save(context, nick, badges);
                        AppLog.w("Kinorium earned badges: " + badges.length());
                    }
                } catch (IOException e) { AppLog.w("Kinorium badges: " + e.getMessage()); }
                AppLog.w("Kinorium profile: count=" + profile.watchlistCount + ", cards=" + profile.observedCards
                        + ", future=" + profile.future.size() + ", private=" + profile.watchlistPrivate);
                boolean complete = false;
                try {
                    String listAddress = SITE + "/user/" + profile.userId + "/watchlist/";
                    String html;
                    try { html = request(listAddress); }
                    catch (IOException e) { html = KinoriumRenderedList.read(context, listAddress); }
                    KinoriumProfile.Lists list = KinoriumProfile.parse(html, true);
                    if (!profile.userId.equals(list.userId)) throw new IOException("Список недоступен");
                    AppLog.w("Kinorium list: count=" + list.watchlistCount + ", cards=" + list.observedCards
                            + ", future=" + list.future.size() + ", private=" + list.watchlistPrivate);
                    if (profile.watchlistPrivate || list.watchlistPrivate) throw new IOException("Список «Буду смотреть» закрыт");
                    if (list.future.isEmpty() && profile.watchlistCount > 0) {
                        list = KinoriumProfile.parse(KinoriumRenderedList.read(context, listAddress), true);
                        AppLog.w("Kinorium rendered list: cards=" + list.observedCards + ", future=" + list.future.size());
                        if (!profile.userId.equals(list.userId)) throw new IOException("Список недоступен");
                    }
                    if (list.future.isEmpty() && (profile.watchlistCount != 0 || !profile.future.isEmpty()))
                        throw new IOException("Список не распознан или не виден без входа");
                    boolean allPages = true;
                    int lastPage = Math.min(20, list.lastPage);
                    for (int page = 2; page <= lastPage; page++) {
                        try {
                            String pageAddress = listAddress + "?page=" + page;
                            String pageHtml;
                            try { pageHtml = request(pageAddress); }
                            catch (IOException e) { pageHtml = KinoriumRenderedList.read(context, pageAddress); }
                            KinoriumProfile.Lists next = KinoriumProfile.parse(pageHtml, true);
                            if (next.future.isEmpty()) next = KinoriumProfile.parse(KinoriumRenderedList.read(context, pageAddress), true);
                            if (!profile.userId.equals(next.userId) || next.future.isEmpty()) { allPages = false; break; }
                            list.future.putAll(next.future);
                            list.watched.addAll(next.watched);
                        } catch (IOException e) {
                            allPages = false;
                            AppLog.w("Kinorium page " + page + ": " + e.getMessage());
                            break;
                        }
                    }
                    profile.future.clear();
                    profile.future.putAll(list.future);
                    profile.watched.addAll(list.watched);
                    complete = allPages && list.lastPage <= 20 && (profile.watchlistCount == 0 || profile.watchlistCount > 0 && list.future.size() >= profile.watchlistCount);
                } catch (IOException e) {
                    AppLog.w("Kinorium watchlist: " + e.getMessage());
                }
                profile.future.keySet().removeAll(profile.watched);
                if (!complete && profile.future.isEmpty())
                    throw new IOException(profile.watchlistPrivate ? "Список «Буду смотреть» закрыт" : "Публичный список не получен");
                JSONArray rows = new JSONArray();
                for (KinoriumProfile.Movie movie : profile.future.values()) rows.put(new JSONObject()
                        .put("id", movie.id).put("title", movie.title).put("serial", movie.serial)
                        .put("rating", movie.rating));
                if (nick.equals(Prefs.kinoriumNick())) {
                    cache.edit().putString("nick", nick).putString("items", rows.toString())
                            .putString("statusNick", nick)
                            .putString("status", (complete ? "В списке: " : "Часть списка: ") + rows.length()).apply();
                    changed.run();
                }
            } catch (Exception e) {
                if (nick.equals(Prefs.kinoriumNick())) cache.edit().putString("statusNick", nick)
                        .putString("status", e instanceof IOException ? e.getMessage() : "Ошибка синхронизации").apply();
                AppLog.w("Kinorium: " + e.getMessage());
            } finally {
                synchronized (KinoriumPicks.this) { fetching = false; }
                changed.run();
            }
        });
    }

    synchronized void retry() { checkedAt = 0; }

    private static String request(String address) throws IOException {
        HttpURLConnection conn = (HttpURLConnection)new URL(address).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", "WPTV/2.6");
        conn.setRequestProperty("Accept", "text/html");
        try {
            int response = conn.getResponseCode();
            AppLog.w("Kinorium HTTP " + response + " " + conn.getURL().getPath());
            if (response != 200) throw new IOException("Кинориум: HTTP " + response);
            try (InputStream input = conn.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (output.size() + n > MAX_BYTES) throw new IOException("Страница слишком большая");
                    output.write(buffer, 0, n);
                }
                String html = new String(output.toByteArray(), StandardCharsets.UTF_8);
                if (html.contains("<title>Checking browser</title>") || html.contains("JavaScript is required to continue"))
                    throw new IOException("Кинориум требует проверку браузера");
                return html;
            }
        } finally { conn.disconnect(); }
    }
}
