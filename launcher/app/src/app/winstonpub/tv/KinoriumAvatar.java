package app.winstonpub.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.Html;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class KinoriumAvatar {
    private static final Pattern IMG=Pattern.compile("<img\\b[^>]*>",Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME=Pattern.compile("<h1\\b[^>]*class=[\"'][^\"']*\\busername\\b[^\"']*[\"'][^>]*>(.*?)</h1>",Pattern.CASE_INSENSITIVE|Pattern.DOTALL);
    private static File file(Context c,String nick) {
        return new File(c.getFilesDir(),"kinorium-avatar-"+nick+".png");
    }
    static long stamp(Context c) {
        String nick=Prefs.kinoriumNick();
        return nick.isEmpty() ? 0 : file(c,nick).lastModified();
    }
    static Bitmap read(Context c) {
        String nick=Prefs.kinoriumNick();
        return nick.isEmpty() ? null : BitmapFactory.decodeFile(file(c,nick).getPath());
    }
    static String name(Context c) {
        String nick=Prefs.kinoriumNick();
        String name=c.getSharedPreferences("kinorium_picks",Context.MODE_PRIVATE).getString("avatarName_"+nick,"").trim();
        return name.isEmpty() ? "Загрузка имени…" : name;
    }
    static boolean hasName(Context c,String nick) {
        return c.getSharedPreferences("kinorium_picks",Context.MODE_PRIVATE).getBoolean("avatarNameVerified_"+nick,false);
    }
    static String profileId(Context c) {
        String key=Prefs.kinoriumNick();
        return key.matches("[0-9]+") ? key : c.getSharedPreferences("kinorium_picks",Context.MODE_PRIVATE)
                .getString("profileId_"+key,"");
    }
    private static boolean allowed(URL url) {
        String host=url.getHost().toLowerCase(java.util.Locale.ROOT);
        return "https".equals(url.getProtocol()) && (host.equals("kinorium.com") || host.endsWith(".kinorium.com"))
                && url.getUserInfo()==null;
    }
    /** Called on the profile synchronization worker. */
    static boolean update(Context c,String nick,String address,String html) {
        return update(c,nick,address,html,true);
    }
    static boolean update(Context c,String nick,String address,String html,boolean downloadImage) {
        if (!nick.equals(Prefs.kinoriumNick())) return false;
        String profileName="";
        Matcher synthetic=Pattern.compile("<span\\b[^>]*data-wptv-profile-name=[^>]*>",Pattern.CASE_INSENSITIVE).matcher(html);
        if (synthetic.find()) profileName=KinoriumProfile.attributes(synthetic.group()).getOrDefault("data-wptv-profile-name","");
        if (profileName.isEmpty()) {
            Matcher name=NAME.matcher(html);
            if (name.find()) profileName=Html.fromHtml(name.group(1),Html.FROM_HTML_MODE_COMPACT).toString().trim();
        }
        if (!profileName.isEmpty() && profileName.length()<=80
                && !profileName.equalsIgnoreCase("Лента друзей")) {
            android.content.SharedPreferences.Editor edit=c.getSharedPreferences("kinorium_picks",Context.MODE_PRIVATE)
                    .edit().putString("avatarName_"+nick,profileName);
            if (synthetic.reset().find()) edit.putBoolean("avatarNameVerified_"+nick,true);
            edit.apply();
            AppLog.w("Kinorium profile name: saved");
        }
        if (!downloadImage) return true;
        Matcher images=IMG.matcher(html);
        while (images.find()) {
            Map<String,String> attrs=KinoriumProfile.attributes(images.group());
            String classes=attrs.getOrDefault("class","");
            if (!java.util.Arrays.asList(classes.split("\\s+")).contains("avatar")
                    || !(java.util.Arrays.asList(classes.split("\\s+")).contains("photo")
                    || attrs.containsKey("data-wptv-avatar"))) continue;
            HttpURLConnection conn=null;
            try {
                URL url=new URL(new URL(address),Html.fromHtml(attrs.getOrDefault("src",""),Html.FROM_HTML_MODE_COMPACT).toString());
                if (!allowed(url)) { AppLog.w("Kinorium avatar: unsupported image host"); continue; }
                for (int redirects=0;redirects<4;redirects++) {
                    if (!allowed(url)) return false;
                    conn=(HttpURLConnection)url.openConnection();
                    conn.setInstanceFollowRedirects(false);
                    conn.setConnectTimeout(10000); conn.setReadTimeout(15000);
                    conn.setRequestProperty("User-Agent","WPTV/2.85");
                    int code=conn.getResponseCode();
                    if (code==200) break;
                    String location=conn.getHeaderField("Location");
                    conn.disconnect(); conn=null;
                    if (code<300 || code>=400 || location==null) {
                        AppLog.w("Kinorium avatar: HTTP "+code); return false;
                    }
                    url=new URL(url,location);
                }
                if (conn==null) return false;
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try (InputStream in=conn.getInputStream()) {
                    byte[] buf=new byte[8192]; int n;
                    while ((n=in.read(buf))!=-1) {
                        if (bytes.size()+n>5*1024*1024) return false;
                        bytes.write(buf,0,n);
                    }
                }
                byte[] data=bytes.toByteArray();
                BitmapFactory.Options opts=new BitmapFactory.Options(); opts.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(data,0,data.length,opts);
                if (opts.outWidth<=0 || opts.outHeight<=0) { AppLog.w("Kinorium avatar: invalid image"); return false; }
                opts.inSampleSize=1;
                while (opts.outWidth/opts.inSampleSize>512 || opts.outHeight/opts.inSampleSize>512) opts.inSampleSize*=2;
                opts.inJustDecodeBounds=false;
                Bitmap bmp=BitmapFactory.decodeByteArray(data,0,data.length,opts);
                if (bmp==null || !nick.equals(Prefs.kinoriumNick())) return false;
                File dest=file(c,nick), temp=new File(dest.getPath()+".tmp");
                try (FileOutputStream out=new FileOutputStream(temp)) {
                    if (!bmp.compress(Bitmap.CompressFormat.PNG,100,out)) return false;
                }
                if (temp.renameTo(dest)) {
                    dest.setLastModified(System.currentTimeMillis());
                    AppLog.w("Kinorium avatar: saved "+bmp.getWidth()+"x"+bmp.getHeight());
                    return true;
                }
            } catch (Exception e) { AppLog.w("Kinorium avatar: "+e.getMessage()); }
            finally { if (conn!=null) conn.disconnect(); }
        }
        AppLog.w("Kinorium avatar: no usable profile image");
        return false;
    }
    private KinoriumAvatar() {}
}
