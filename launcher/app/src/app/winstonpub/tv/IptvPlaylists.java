package app.winstonpub.tv;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class IptvPlaylists {
    static JSONArray list(Context c) {
        try (InputStream in = c.getAssets().open("iptv-sources.json");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new JSONArray(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) { return new JSONArray(); }
    }
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("iptv_playlists", Context.MODE_PRIVATE);
    }
    static int selected(Context c) { return prefs(c).getInt("selected", 1); }
    static String player(Context c) {
        for (String p : new String[]{"app.tiviate", "ar.tvplayer.tv"}) {
            try { c.getPackageManager().getPackageInfo(p, 0); return p; }
            catch (Exception ignored) {}
        }
        return null;
    }
    static void copy(Context c, JSONObject item) {
        if (item == null) return;
        ClipboardManager cb = (ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cb != null) {
            cb.setPrimaryClip(ClipData.newPlainText(item.optString("name"), item.optString("url")));
            Toast.makeText(c, "Ссылка скопирована", Toast.LENGTH_SHORT).show();
        }
    }
    static void apply(Activity a, int index) {
        JSONObject item = list(a).optJSONObject(index);
        if (item == null) return;
        prefs(a).edit().putInt("selected", index).apply();
        String p = player(a);
        if (p == null) {
            Toast.makeText(a, "Плейлист выбран. Установите Tiviate или TiviMate.", Toast.LENGTH_LONG).show();
            return;
        }
        Uri url = Uri.parse(item.optString("url"));
        // Only send a playlist if the installed player explicitly registers a matching handler.
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(url, "application/vnd.apple.mpegurl").setPackage(p);
        try {
            if (view.resolveActivity(a.getPackageManager()) != null) {
                a.startActivity(view);
                return;
            }
        } catch (Exception ignored) {}
        copy(a, item);
        Intent launch = a.getPackageManager().getLeanbackLaunchIntentForPackage(p);
        if (launch == null) launch = a.getPackageManager().getLaunchIntentForPackage(p);
        Toast.makeText(a, "Ссылка скопирована. Вставьте её в плеере при добавлении плейлиста.", Toast.LENGTH_LONG).show();
        if (launch != null) {
            try { a.startActivity(launch); } catch (Exception ignored) {}
        }
    }
    static void firstRun(Activity a) {
        a.getWindow().getDecorView().postDelayed(() -> {
            if (a.isFinishing() || !a.hasWindowFocus()) return;
            String p = player(a);
            if (p == null || prefs(a).getBoolean("started_" + p, false)) return;
            // Mark before opening the player so returning Home cannot trigger it again.
            if (prefs(a).edit().putBoolean("started_" + p, true).commit()) apply(a, selected(a));
        }, 1200);
    }
    private IptvPlaylists() {}
}
