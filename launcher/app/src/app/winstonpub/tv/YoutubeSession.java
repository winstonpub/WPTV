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
    private static final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable sample;
    private static final java.util.concurrent.ExecutorService reader=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicBoolean reading=new java.util.concurrent.atomic.AtomicBoolean();
    static void captureOnReturn(Context c){
        Context app=c.getApplicationContext();
        if(!reading.compareAndSet(false,true))return;
        reader.execute(()->{try{WatchNext.captureYoutube(app);}finally{reading.set(false);}});
    }
    static void observe(Context c){
        if(sample!=null)handler.removeCallbacks(sample);
        Context app=c.getApplicationContext();
        if(!NowPlaying.allowed(app))return;
        sample=new Runnable(){
            public void run(){
                if(!launched || sample!=this)return;
                captureOnReturn(app);
                handler.postDelayed(this,4000);
            }
        };
        handler.postDelayed(sample,3000);
    }
    static void markLaunched(boolean startedHere) { owned=startedHere; launched=true; }
    static void returned(Context c) {
        if (!launched) return;
        launched=false; if(sample!=null){handler.removeCallbacks(sample);sample=null;}
        if (owned) {
            owned=false;
            try { if (supported(c)) command(c,false); }
            catch (RuntimeException e) { AppLog.w("ByeByeDPI stop: "+e.getClass().getSimpleName()); }
        }
    }
}
