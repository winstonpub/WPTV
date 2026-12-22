package app.winstonpub.tv;

import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/** Controls only a ByeByeDPI session started for YouTube by this launcher. */
final class YoutubeSession {
    static final String DPI="io.github.romanvht.byedpi";
    private static final String TOGGLE=DPI+".activities.ToggleActivity";
    private static boolean owned, launched;
    static boolean active(Context c) {
        ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm==null) return false;
        for (Network n:cm.getAllNetworks()) {
            NetworkCapabilities caps=cm.getNetworkCapabilities(n);
            if (caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }
    static boolean supported(Context c) {
        try {
            PackageInfo p=c.getPackageManager().getPackageInfo(DPI,0);
            return p.versionCode>=1830;
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }
    static void command(Context c,boolean start) {
        Intent i=new Intent().setComponent(new ComponentName(DPI,TOGGLE))
                .putExtra(start ? "only_start" : "only_stop",true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        c.startActivity(i);
    }
    static void markLaunched(boolean startedHere) { owned=startedHere; launched=true; }
    static void returned(Context c) {
        if (!launched) return;
        launched=false;
        if (owned) {
            owned=false;
            try { if (supported(c)) command(c,false); }
            catch (RuntimeException e) { AppLog.w("ByeByeDPI stop: "+e.getClass().getSimpleName()); }
        }
    }
}
