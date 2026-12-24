package app.winstonpub.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

/** Starts ByeByeDPI, waits for the VPN, then opens YouTube. */
public final class YoutubeGate extends Activity {
    private static final String[] YOUTUBE={"com.google.android.youtube.tv","com.amazon.firetv.youtube"};
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean waiting, requested, launched, manual;
    private long deadline;
    private AlertDialog dialog;
    static boolean isYoutube(String pkg) {
        return "com.google.android.youtube.tv".equals(pkg) || "com.amazon.firetv.youtube".equals(pkg);
    }
    static boolean isSmartTube(String pkg) {
        return "org.smarttube.stable".equals(pkg) || "org.smarttube.beta".equals(pkg);
    }
    static void openSmart(android.content.Context activity,String pkg) {
        Intent i=new Intent(activity,YoutubeGate.class).putExtra("target",pkg);
        if (!(activity instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(i);
    }
    static void open(Activity activity,String id,String title) {
        activity.startActivity(new Intent(activity,YoutubeGate.class).putExtra("video",id).putExtra("title",title));
    }
    static void openSearch(Activity activity,String query) {
        activity.startActivity(new Intent(activity,YoutubeGate.class).putExtra("search",query));
    }
    @Override public void onResume() {
        super.onResume();
        if (launched) {
            YoutubeSession.returned(this); finish(); return;
        }
        if (waiting || dialog!=null && dialog.isShowing()) return;
        if (YoutubeSession.active(this)) { launch(requested || manual); return; }
        if (manual) {
            manual=false;
            explain("VPN не подключён. В ByeByeDPI выберите режим VPN и разрешите подключение Android.");
            return;
        }
        if (!YoutubeSession.supported(this)) {
            explain("Для автоматического запуска установите ByeByeDPI 1.8.3 или новее в настройках WPTV.");
            return;
        }
        try {
            requested=true; waiting=true; deadline=SystemClock.uptimeMillis()+12000;
            YoutubeSession.command(this,true);
            handler.postDelayed(poll,500);
        } catch (RuntimeException e) {
            waiting=false; requested=false; explain("Не удалось запустить ByeByeDPI.");
        }
    }
    private final Runnable poll=new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (YoutubeSession.active(YoutubeGate.this)) {
                waiting=false; launch(requested); return;
            }
            if (SystemClock.uptimeMillis()>=deadline) {
                waiting=false; requested=false;
                explain("Для первого подключения Android может запросить разрешение. Откройте ByeByeDPI, выберите режим VPN и подтвердите подключение.");
            } else handler.postDelayed(this,500);
        }
    };
    private void explain(String message) {
        if (dialog!=null && dialog.isShowing()) return;
        dialog=new AlertDialog.Builder(this).setTitle("ByeByeDPI").setMessage(message)
                .setPositiveButton("Открыть ByeByeDPI",(d,w) -> {
                    Intent i=getPackageManager().getLeanbackLaunchIntentForPackage(YoutubeSession.DPI);
                    if (i==null) i=getPackageManager().getLaunchIntentForPackage(YoutubeSession.DPI);
                    if (i==null) { Toast.makeText(this,"ByeByeDPI не установлен",Toast.LENGTH_LONG).show(); finish(); }
                    else { manual=true; startActivity(i); }
                }).setNegativeButton("Отмена",(d,w) -> finish())
                .setOnCancelListener(d -> finish()).show();
    }
    private void launch(boolean startedHere) {
        String id=getIntent().getStringExtra("video"), title=getIntent().getStringExtra("title");
        String target=getIntent().getStringExtra("target");

        String search=getIntent().getStringExtra("search");
        String[] packages=isSmartTube(target)?new String[]{target}:YOUTUBE;
        for (String pkg:packages) {
            try {
                Intent i;
                if (search!=null && !search.isEmpty())
                    i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/results").buildUpon().appendQueryParameter("search_query",search).build()).setPackage(pkg);
                else if (id!=null && id.matches("[A-Za-z0-9_-]{11}"))
                    i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/watch?v="+id)).setPackage(pkg);
                else {
                    i=getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
                    if (i==null) i=getPackageManager().getLaunchIntentForPackage(pkg);
                    if (i==null) continue;
                }
                launched=true;
                YoutubeSession.markLaunched(startedHere);
                startActivity(i);
                if(target==null)YoutubeSession.observe(this);
                if (id!=null && target==null) YoutubePicks.opened(this,id,title==null ? id : title);
                return;
            } catch (RuntimeException ignored) {
                launched=false; YoutubeSession.returned(this);
            }
        }
        Toast.makeText(this,"Приложение не установлено или недоступно",Toast.LENGTH_LONG).show();
        finish();
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(poll);
        if (dialog!=null) dialog.dismiss();
        super.onDestroy();
    }
}
