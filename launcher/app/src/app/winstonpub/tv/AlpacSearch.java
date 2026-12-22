package app.winstonpub.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.widget.Toast;

/** Opens Alpac TV's own search screen with the card title. */
final class AlpacSearch {
    private static final String PACKAGE = "cc.alcopa.tv";

    private AlpacSearch() {}

    static void open(Activity activity, String title) {
        if (title == null || title.trim().isEmpty()) return;
        Intent search = new Intent(Intent.ACTION_SEARCH)
                .setComponent(new ComponentName(PACKAGE, PACKAGE + ".SearchActivity"))
                .putExtra("query", title);
        try {
            activity.startActivity(search);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, "Альпак ТВ не установлен или его поиск недоступен", Toast.LENGTH_LONG).show();
        }
    }
}
