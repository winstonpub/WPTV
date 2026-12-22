package app.winstonpub.tv;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Official release sources. Checking reads metadata only; APKs are fetched on request. */
final class AppCatalog {
    static final class Entry {
        final String name,pkg,description,source,pattern,kind;
        Entry(String n,String p,String d,String s,String a,String k) {
            name=n; pkg=p; description=d; source=s; pattern=a; kind=k;
        }
    }
    static final Entry[] ALL={
        new Entry("Alpaca TV","cc.alcopa.tv","Онлайн-кинотеатр · Android TV","https://dev.alcopa.cc/clients","","alpaca"),
        new Entry("RuStore TV","ru.vk.store.tv","Магазин приложений для телевизора","https://www.rustore.ru/tv","","rustore"),
        github("ByeByeDPI","io.github.romanvht.byedpi","Сетевое подключение · универсальный APK","romanvht/ByeByeDPI","ByeByeDPI-.*-universal-release\\.apk"),
        new Entry("VLC","org.videolan.vlc","Видеоплеер","https://www.videolan.org/vlc/download-android.html","","vlc"),
        github("Nova Video Player","org.courville.nova","Видеоплеер и медиатека","Nova-video-player/aos-AVP",".*-universal-release\\.apk"),
        new Entry("VK Видео","com.vk.tv","Видеосервис","https://vkvideo.ru/landings/tv_instructions/android_tv.html","","vk"),
        new Entry("Rutube","ru.rutube.app","Видеосервис","https://rutube.ru/androidtv/latest/","","direct"),
        github("Aerial Views","com.neilturner.aerialviews","Видеозаставки","theothernt/AerialViews","aerial-views-.*\\.apk"),
        github("Tiviate","app.tiviate","IPTV · M3U и XMLTV","Amitk2108/tiviate","Tiviate\\.apk"),
        github("Moonlight","com.limelight","Трансляция игр с компьютера","moonlight-stream/moonlight-android","app-nonRoot-release\\.apk"),
        new Entry("Steam Link","com.valvesoftware.steamlink","Трансляция игр с компьютера","https://media.steampowered.com/steamlink/android/latest/steamlink-android.apk","","direct"),
        github("SmartTube","org.smarttube.stable","Клиент YouTube для ТВ","yuliskov/SmartTube","SmartTube_stable_.*_universal\\.apk"),
        new Entry("SmartTwitchTV","com.fgl27.twitch","Клиент Twitch для ТВ","https://api.github.com/repos/fgl27/SmartTwitchTV/releases/latest","SmartTV_twitch_.*\\.apk","githubUnknown"),
        github("M3U Android","com.m3u.tv","IPTV · M3U и программа передач","realOxy/M3UAndroid",".*_universal\\.apk"),
        github("Material Files","me.zhanghai.android.files","Файловый менеджер","zhanghai/MaterialFiles","app-release-universal\\.apk"),
        new Entry("Kodi","org.xbmc.kodi","Медиацентр","https://mirrors.kodi.tv/releases/android/","","kodi"),
        github("LocalSend","org.localsend.localsend_app","Передача файлов","localsend/localsend","LocalSend-.*-android-(arm32v7|arm64v8|x64)\\.apk")
    };
    private static Entry github(String n,String p,String d,String repo,String pattern) {
        return new Entry(n,p,d,"https://api.github.com/repos/"+repo+"/releases/latest",pattern,"github");
    }
    static final class Release {
        final String version,url,digest;
        Release(String v,String u,String d) { version=v; url=u; digest=d; }
    }
    static PackageInfo installed(Context c,Entry e) {
        try { return c.getPackageManager().getPackageInfo(e.pkg,0); }
        catch (PackageManager.NameNotFoundException ex) { return null; }
    }
    static HttpURLConnection connect(String url) throws Exception {
        if (!url.startsWith("https://")) throw new Exception("Требуется HTTPS");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setRequestProperty("User-Agent","WPTV");
        int code=c.getResponseCode();
        if (code!=200) { c.disconnect(); throw new Exception("HTTP "+code); }
        if (!c.getURL().getProtocol().equals("https")) { c.disconnect(); throw new Exception("Небезопасное перенаправление"); }
        return c;
    }
    static String page(String url) throws Exception {
        HttpURLConnection c=connect(url);
        try (InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] b=new byte[8192]; int n;
            while ((n=in.read(b))!=-1) { if (out.size()+n>4000000) throw new Exception("Ответ слишком большой"); out.write(b,0,n); }
            return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }
    static Release check(Entry e) throws Exception {
        if (e.kind.equals("sourceOnly")) throw new Exception("Автор пока не опубликовал APK в GitHub Releases");
        if (e.kind.equals("direct")) return new Release(null,e.source,"");
        String s=page(e.source);
        if (e.kind.equals("kodi")) {
            String abi=java.util.Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a")?"arm64-v8a":
                java.util.Arrays.asList(Build.SUPPORTED_ABIS).contains("armeabi-v7a")?"arm":
                "x86";
            String base="https://mirrors.kodi.tv/releases/android/"+abi+"/";
            String index=page(base);
            String fileAbi=abi.equals("arm")?"armeabi-v7a":abi;
            if(abi.equals("x86") && !java.util.Arrays.asList(Build.SUPPORTED_ABIS).contains("x86"))
                throw new Exception("Нет совместимой сборки Kodi");
            Matcher m=Pattern.compile("kodi-([0-9]+(?:\\.[0-9]+)+)-[A-Za-z]+-"+Pattern.quote(fileAbi)+"\\.apk").matcher(index);
            if(!m.find()) throw new Exception("Стабильный APK Kodi не найден");
            return new Release(m.group(1),base+m.group(),"");
        }        if (e.kind.equals("vlc")) {
            String abi=java.util.Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a")?"arm64-v8a":
                java.util.Arrays.asList(Build.SUPPORTED_ABIS).contains("armeabi-v7a")?"armeabi-v7a":
                "x86";
            Matcher m=Pattern.compile("//get\\.videolan\\.org/vlc-android/([0-9.]+)/VLC-Android-[0-9.]+-"+abi+"\\.apk").matcher(s);
            if (!m.find()) throw new Exception("Сборка для архитектуры ТВ не найдена");
            return new Release(m.group(1),"https:"+m.group(),"");
        }
        if (e.kind.equals("vk")) {
            Matcher m=Pattern.compile("(?:https://vkvideo\\.ru)?/landings/tv_instructions/vktv-application-[0-9]+\\.apk").matcher(s);
            if (!m.find()) throw new Exception("APK для ТВ не найден");
            String url=m.group();
            return new Release(null,url.startsWith("https://")?url:"https://vkvideo.ru"+url,"");
        }
        if (e.kind.equals("retro")) {
            Matcher m=Pattern.compile("https://buildbot\\.libretro\\.com/stable/([0-9.]+)/android/RetroArch_ra32\\.apk").matcher(s);
            if (!m.find()) throw new Exception("Стабильный APK не найден");
            return new Release(m.group(1),m.group(),"");
        }
        if (e.kind.equals("alpaca")) {
            Matcher m=Pattern.compile("Скачать\\s+v([0-9]+(?:\\.[0-9]+)+)").matcher(s);
            if (!m.find() || !s.contains("https://dev.alcopa.cc/clients/android")) throw new Exception("Версия не найдена");
            return new Release(m.group(1),"https://dev.alcopa.cc/clients/android","");
        }
        if (e.kind.equals("rustore")) {
            Matcher m=Pattern.compile("https://static\\.rustore\\.ru/rustore-releases/stable/RuStore-tv-([0-9.]+)\\.apk").matcher(s);
            if (!m.find()) throw new Exception("Версия не найдена");
            return new Release(m.group(1),m.group(),"");
        }
        JSONObject r=new JSONObject(s); JSONArray assets=r.getJSONArray("assets");
        String prefix=e.source.replace("https://api.github.com/repos/","https://github.com/").replace("/releases/latest","/releases/download/");
        for (int i=0;i<assets.length();i++) {
            JSONObject a=assets.getJSONObject(i);
            String name=a.optString("name");
            if (!name.matches(e.pattern)) continue;
            if (e.pkg.equals("org.localsend.localsend_app") && !localSendAbi(name)) continue;
            String url=a.getString("browser_download_url"), digest=a.optString("digest","");
            if (!url.toLowerCase(java.util.Locale.US).startsWith(prefix.toLowerCase(java.util.Locale.US))) throw new Exception("Неизвестный источник");
            return new Release(e.kind.equals("githubUnknown")?null:r.getString("tag_name"),url,digest);
        }
        throw new Exception("Подходящий APK не найден");
    }
    private static boolean localSendAbi(String name) {
        for (String abi:Build.SUPPORTED_ABIS) {
            String suffix=abi.equals("arm64-v8a")?"arm64v8":abi.equals("armeabi-v7a")?"arm32v7":abi.equals("x86_64")?"x64":"";
            if (!suffix.isEmpty()) return name.endsWith("-android-"+suffix+".apk");
        }
        return false;
    }
    private static String numeric(String s) {
        if (s==null) return "";
        Matcher m=Pattern.compile("[0-9]+(?:\\.[0-9]+)*").matcher(s);
        return m.find()?m.group():"";
    }
    static int compare(String a,String b) {
        String[] x=numeric(a).split("\\."), y=numeric(b).split("\\.");
        for (int i=0;i<Math.max(x.length,y.length);i++) {
            long l=number(x,i), r=number(y,i);
            if (l!=r) return Long.compare(l,r);
        }
        return 0;
    }
    private static long number(String[] a,int i) {
        try { return i<a.length?Long.parseLong(a[i]):0; } catch (NumberFormatException e) { return 0; }
    }
    static File file(Context c) { return new File(c.getFilesDir(),"catalog-install.apk"); }
    @SuppressWarnings("deprecation")
    static final class NoUpdate extends Exception {}
    static String download(Context c,Entry e,Release r) throws Exception {
        File part=new File(c.getFilesDir(),"catalog-download.part");
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            HttpURLConnection conn=connect(r.url);
            try (InputStream in=conn.getInputStream(); FileOutputStream out=new FileOutputStream(part)) {
                byte[] b=new byte[32768]; int n; long total=0;
                while ((n=in.read(b))!=-1) {
                    total+=n; if (total>250L*1024*1024) throw new Exception("APK слишком большой");
                    hash.update(b,0,n); out.write(b,0,n);
                }
            } finally { conn.disconnect(); }
            if (r.digest.startsWith("sha256:")) {
                StringBuilder hex=new StringBuilder();
                for (byte b:hash.digest()) hex.append(String.format(java.util.Locale.US,"%02x",b&255));
                if (!r.digest.substring(7).equalsIgnoreCase(hex.toString())) throw new Exception("Контрольная сумма не совпадает");
            }
            PackageManager pm=c.getPackageManager();
            int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
            PackageInfo archive=pm.getPackageArchiveInfo(part.getPath(),flags);
            if (archive==null || !e.pkg.equals(archive.packageName)) throw new Exception("APK другого приложения");
            if (e.pkg.equals("io.github.romanvht.byedpi")) {
                android.content.pm.Signature[] signatures=Build.VERSION.SDK_INT>=28
                    ? archive.signingInfo.getApkContentsSigners() : archive.signatures;
                if (signatures==null || signatures.length!=1) throw new Exception("Нет подписи ByeByeDPI");
                StringBuilder hex=new StringBuilder();
                for (byte b:MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()))
                    hex.append(String.format(java.util.Locale.US,"%02x",b&255));
                if (!hex.toString().equals("77451075acea406406475d74d459883a49a64051faf32e42f718f3f9777a8dfb"))
                    throw new Exception("Подпись ByeByeDPI не совпадает");
            }
            PackageInfo old=installed(c,e);
            if (old!=null) {
                PackageInfo signed=pm.getPackageInfo(e.pkg,flags);
                android.content.pm.Signature[] a=Build.VERSION.SDK_INT>=28?archive.signingInfo.getApkContentsSigners():archive.signatures;
                android.content.pm.Signature[] b=Build.VERSION.SDK_INT>=28?signed.signingInfo.getApkContentsSigners():signed.signatures;
                if (!java.util.Arrays.equals(a,b)) throw new Exception("Подпись отличается от установленной");
                if (archive.versionCode<=old.versionCode) throw new NoUpdate();
            }
            File dest=file(c);
            if (dest.exists() && !dest.delete()) throw new Exception("Не удалось сохранить APK");
            if (!part.renameTo(dest)) throw new Exception("Не удалось сохранить APK");
            return archive.versionName;
        } finally { if (part.exists()) part.delete(); }
    }
}
