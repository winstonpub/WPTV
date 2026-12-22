package app.winstonpub.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import org.json.JSONObject;

/** This edition is installed manually with its own signing key. */
final class Updates {
    private Updates() {}
    static final int JOB = 2900;
    static final String ACTION = "app.winstonpub.tv.UPDATE_STATUS";
    static void schedule(Context c) {}
    static void tellOnce(Activity a) {}
    static void cleanUp(Context c) {}
    static void status(Context c, Intent i) {}
    static boolean check(Context c) { return false; }
    static void install(Context c) {}
    static JSONObject state(Context c) { return new JSONObject(); }
    static boolean busy(JSONObject o) { return false; }
    static boolean ready(JSONObject o, String installed) { return false; }
    static String summary(JSONObject o, String installed) { return "Manual installation"; }
    static String installedVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }
}
