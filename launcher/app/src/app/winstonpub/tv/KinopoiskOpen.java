package app.winstonpub.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

final class KinopoiskOpen {
    static void open(Activity activity, String address, String title) {
        if (address == null || !address.matches("https://hd\\.kinopoisk\\.ru/film/[a-f0-9]{32}(\\?content_tab=series)?")) {
            AlpacSearch.open(activity,title); return;
        }
        {
            for (String pkg : new String[]{"ru.kinopoisk.tv", "ru.kinopoisk.yandex.tv"}) {
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)).setPackage(pkg));
                    return;
                } catch (ActivityNotFoundException | SecurityException ignored) {}
            }
        }
        AlpacSearch.open(activity,title);
    }
    static void open(Activity activity, String address) {
        if (address == null || !address.matches("https://hd\\.kinopoisk\\.ru/film/[a-f0-9]{32}(\\?content_tab=series)?")) return;
        for (String pkg : new String[]{"ru.kinopoisk.tv", "ru.kinopoisk.yandex.tv"}) {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(address)).setPackage(pkg);
            try {
                activity.startActivity(intent);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {}
        }
        Toast.makeText(activity, "Кинопоиск не смог открыть эту карточку", Toast.LENGTH_LONG).show();
    }
}
