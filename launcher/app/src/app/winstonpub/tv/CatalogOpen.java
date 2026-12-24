package app.winstonpub.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

final class CatalogOpen {
    static void open(Activity activity,String url,String title) {
        boolean ivi=url.startsWith("https://www.ivi.ru/watch/");
        String service=ServiceCatalogs.packageForUrl(url);
        String[] packages=service!=null ? new String[]{service} : ivi ? new String[]{"ru.ivi.client","ru.ivi.client.tv"}
                : new String[]{"com.apple.atve.androidtv.appletv","com.apple.atve.sony.appletv"};
        for(String pkg:packages) {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).setPackage(pkg));
                return;
            } catch(ActivityNotFoundException | SecurityException ignored) {}
        }
        AlpacSearch.open(activity,title);
    }
}
