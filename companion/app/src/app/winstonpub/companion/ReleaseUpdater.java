
package app.winstonpub.companion;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

final class ReleaseUpdater {
    static final String REPOSITORY = "winstonpub/WPTV"; // Set by tools/configure-releases.py before building.
    static final String ASSET = "WPTVCompanion.apk";
    private static boolean checking;
    private static final long INTERVAL = 12 * 60 * 60 * 1000L;
    static void check(Activity a, boolean manual) {
        if (!REPOSITORY.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            if (manual) message(a,"Репозиторий обновлений не настроен.");
            return;
        }
        android.content.SharedPreferences prefs=a.getSharedPreferences("release-check",0);
        long now=System.currentTimeMillis(), last=prefs.getLong("last",0);
        if (!manual && now>=last && now-last<INTERVAL) return;
        synchronized(ReleaseUpdater.class) { if(checking) return; checking=true; }
        new Thread(()->{
            String url=null, tag=null, error=null;
            try {
                JSONObject release=new JSONObject(read(new URL("https://api.github.com/repos/"+REPOSITORY+"/releases/latest")));
                tag=release.getString("tag_name");
                String installed=a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;
                if (newer(tag,installed)) {
                    JSONArray assets=release.getJSONArray("assets");
                    for(int i=0;i<assets.length();i++) {
                        JSONObject item=assets.getJSONObject(i);
                        if(ASSET.equals(item.optString("name"))) {
                            String candidate=item.getString("browser_download_url");
                            if(!candidate.startsWith("https://github.com/"+REPOSITORY+"/releases/download/"))
                                throw new IOException("Недопустимый адрес файла");
                            url=candidate; break;
                        }
                    }
                    if(url==null) throw new IOException("В релизе нет "+ASSET);
                }
                prefs.edit().putLong("last",System.currentTimeMillis()).apply();
            } catch(Exception e) { error="Не удалось проверить обновления: "+e.getMessage(); }
            final String result=url, version=tag, failure=error;
            synchronized(ReleaseUpdater.class) { checking=false; }
            a.runOnUiThread(()->{
                if(a.isFinishing() || a.isDestroyed()) return;
                if(failure!=null) { if(manual) message(a,failure); }
                else if(result!=null) new AlertDialog.Builder(a).setTitle("Обновление WPTV")
                    .setMessage("Доступна версия "+version+". Скачать и установить?")
                    .setNegativeButton("Позже",null).setPositiveButton("Скачать",(d,w)->download(a,result)).show();
                else if(manual) message(a,"Установлена актуальная версия.");
            });
        }).start();
    }
    private static boolean newer(String tag,String installed) {
        if(tag==null || installed==null) return false;
        String t=tag.startsWith("v")?tag.substring(1):tag;
        if(!t.matches("[0-9]+(\\.[0-9]+)*") || !installed.matches("[0-9]+(\\.[0-9]+)*")) return false;
        String[] x=t.split("\\."), y=installed.split("\\.");
        for(int i=0;i<Math.max(x.length,y.length);i++) {
            java.math.BigInteger n=new java.math.BigInteger(i<x.length?x[i]:"0");
            java.math.BigInteger m=new java.math.BigInteger(i<y.length?y[i]:"0");
            int c=n.compareTo(m); if(c!=0) return c>0;
        }
        return false;
    }
    private static HttpURLConnection connect(URL url) throws IOException {
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent","WPTV-Release-Updater");
        return c;
    }
    private static String read(URL url) throws IOException {
        HttpURLConnection c=connect(url);
        try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            copy(in,out,4*1024*1024); return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }
    private static void copy(InputStream in,OutputStream out,long limit) throws IOException {
        byte[] b=new byte[16384]; long total=0; int n;
        while((n=in.read(b))!=-1) { total+=n; if(total>limit) throw new IOException("Файл слишком большой"); out.write(b,0,n); }
    }
    private static void download(Activity a,String url) {
        ProgressDialog dialog=new ProgressDialog(a);
        dialog.setMessage("Загрузка обновления…"); dialog.setCancelable(false); dialog.show();
        new Thread(()->{
            File dir=new File(a.getCacheDir(),"release"), file=new File(dir,"update.apk");
            String error=null;
            try {
                if(!dir.exists() && !dir.mkdirs()) throw new IOException("Нет доступа к кэшу");
                HttpURLConnection c=connect(new URL(url));
                try(InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(file)) {
                    copy(in,out,200L*1024*1024);
                } finally { c.disconnect(); }
                verify(a,file);
            } catch(Exception e) { error=e.getMessage(); }
            final String failure=error;
            a.runOnUiThread(()->{
                if(a.isFinishing() || a.isDestroyed()) return;
                if(dialog.isShowing()) dialog.dismiss();
                if(failure!=null) { file.delete(); message(a,"Обновление отклонено: "+failure); return; }
                install(a);
            });
        }).start();
    }
    @SuppressWarnings("deprecation")
    private static void verify(Context c,File file) throws Exception {
        PackageManager pm=c.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo installed=pm.getPackageInfo(c.getPackageName(),flags);
        PackageInfo incoming=pm.getPackageArchiveInfo(file.getAbsolutePath(),flags);
        if(incoming==null || !c.getPackageName().equals(incoming.packageName))
            throw new IOException("Другой пакет");
        long oldCode=Build.VERSION.SDK_INT>=28?installed.getLongVersionCode():installed.versionCode;
        long newCode=Build.VERSION.SDK_INT>=28?incoming.getLongVersionCode():incoming.versionCode;
        if(newCode<=oldCode) throw new IOException("Версия не новее установленной");
        Signature[] a=Build.VERSION.SDK_INT>=28?installed.signingInfo.getApkContentsSigners():installed.signatures;
        Signature[] b=Build.VERSION.SDK_INT>=28?incoming.signingInfo.getApkContentsSigners():incoming.signatures;
        if(a==null || b==null || !new HashSet<>(Arrays.asList(a)).equals(new HashSet<>(Arrays.asList(b))))
            throw new IOException("Подпись APK отличается");
    }
    static void install(Activity a) {
        if(!a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Разрешение установки")
                .setMessage("Разрешите установку из WPTV в системных настройках, затем повторите проверку.")
                .setNegativeButton("Отмена",null).setPositiveButton("Настройки",(d,w)->{
                    try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+a.getPackageName()))); } catch(Exception ignored) {}
                }).show(); return;
        }
        try {
            Uri uri=Uri.parse("content://"+a.getPackageName()+".release/update.apk");
            a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch(Exception e) { message(a,"Системный установщик недоступен."); }
    }
    private static void message(Activity a,String s) {
        if(!a.isFinishing() && !a.isDestroyed()) new AlertDialog.Builder(a).setMessage(s).setPositiveButton("ОК",null).show();
    }
}
