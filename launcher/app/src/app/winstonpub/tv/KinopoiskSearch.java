package app.winstonpub.tv;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Uses the installed TV app's exported Android search suggestions, when available. */
final class KinopoiskSearch {
    private static final String PKG = "ru.kinopoisk.tv";
    private static final Uri SEARCH = Uri.parse("content://ru.kinopoisk.tv.search.kinopoisk.tv/search_suggest_query");
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void open(Activity activity, String title) {
        IO.execute(() -> {
            String result = null;
            try (Cursor c = activity.getContentResolver().query(SEARCH, null, null, new String[] {title}, null)) {
                if (c != null) {
                    int name = c.getColumnIndex("suggest_text_1");
                    int data = c.getColumnIndex("suggest_intent_data");
                    int secondary = c.getColumnIndex("suggest_text_2");
                    if (name >= 0 && data >= 0) while (c.moveToNext()) {
                        String candidate = c.getString(name);
                        String target = Recs.plain(title);
                        String main = candidate == null ? "" : Recs.plain(candidate);
                        String extra = secondary < 0 || c.getString(secondary) == null ? "" : Recs.plain(c.getString(secondary));
                        if (!target.isEmpty() && (main.equals(target) || extra.equals(target) || main.matches(java.util.regex.Pattern.quote(target) + " (?:19|20)[0-9]{2}"))) {
                            String candidateLink=c.getString(data);
                            if(candidateLink==null || !candidateLink.matches("https://hd\\.kinopoisk\\.ru/film/[a-f0-9]{32}(\\?content_tab=series)?")) continue;
                            if(result!=null && !result.equals(candidateLink)) { result=null; break; }
                            result=candidateLink;
                        }
                    }
                }
            } catch (RuntimeException e) {
                AppLog.w("Kinopoisk search unavailable: " + e.getClass().getSimpleName());
            }
            final String link = result;
            MAIN.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (link != null) {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(PKG));
                        return;
                    } catch (RuntimeException ignored) {}
                }
                AlpacSearch.open(activity, title);
            });
        });
    }
}
