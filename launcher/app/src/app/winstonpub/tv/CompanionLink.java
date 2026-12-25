package app.winstonpub.tv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;


/** The paired receiver lives in the launcher process, independently of the QR screen. */
final class CompanionLink {
    static final CompanionLink INSTANCE = new CompanionLink();
    private android.content.Context app;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile ServerSocket server;
    private volatile Socket client;
    private NsdManager nsd;
    private NsdManager.RegistrationListener registration;
    private String code, fingerprint;
    private long expires, pairWindow;
    private int pairFailures;
    private final java.util.concurrent.ThreadPoolExecutor clients=new java.util.concurrent.ThreadPoolExecutor(
        4,4,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(16));
    private android.content.SharedPreferences devices;
    private static final long PAIR_TTL=5*60_000L;
    private java.lang.ref.WeakReference<Activity> visible = new java.lang.ref.WeakReference<>(null);
    private boolean pendingInstall, awaitingPermission;
    private static final long APK_LIMIT = 512L * 1024 * 1024, PHOTO_LIMIT = 128L * 1024 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();

    synchronized boolean start(android.content.Context c) {
        if (server != null && !server.isClosed()) return true;
        app = c.getApplicationContext();
        if (nsd != null && registration != null) {
            try { nsd.unregisterService(registration); } catch (RuntimeException ignored) {}
            registration = null;
        }
        try {
            java.security.KeyStore identity=SecureTransport.identity(app);
            fingerprint=SecureTransport.fingerprint(identity);
            javax.net.ssl.SSLServerSocketFactory factory=SecureTransport.server(identity).getServerSocketFactory();
            ServerSocket s;
            try { s=factory.createServerSocket(47831); }
            catch(BindException occupied) { s=factory.createServerSocket(0); }
            devices=app.getSharedPreferences("paired_phones",0);
            server=s; renewCode(); registerService(s.getLocalPort());
            final ServerSocket listening=s;
            new Thread(()->serve(listening),"companion-receiver").start();
            return true;
        } catch (Exception e) { AppLog.w("TLS receiver: "+e.getClass().getSimpleName()); return false; }
    }
    synchronized void renewCode() {
        code=String.format(Locale.US,"%06d",RANDOM.nextInt(1000000));
        expires=android.os.SystemClock.elapsedRealtime()+PAIR_TTL;
    }
    synchronized String code() {
        if(code==null || android.os.SystemClock.elapsedRealtime()>=expires) renewCode();
        return code;
    }
    String fingerprint() { return fingerprint; }
    long remaining() { return Math.max(0,expires-android.os.SystemClock.elapsedRealtime()); }
    Map<String,?> paired() { return devices==null?Collections.emptyMap():devices.getAll(); }
    void revoke(String key) { if(devices!=null) devices.edit().remove(key).apply(); }
    private synchronized String pair(String pin,String name) {
        long now=android.os.SystemClock.elapsedRealtime();
        if(now-pairWindow>30000 || pairWindow==0) {pairWindow=now; pairFailures=0;}
        if(pairFailures>=5) return null;
        if(code==null || now>=expires || !code.equals(pin)) {pairFailures++; return null;}
        String token=SecureTransport.random();
        try { devices.edit().putString(SecureTransport.hash(token.getBytes(StandardCharsets.US_ASCII)),name).commit(); }
        catch(Exception e) { return null; }
        code=null; expires=0; return token;
    }
    int port() { return server == null ? 0 : server.getLocalPort(); }
    void resumed(Activity a) {
        visible = new java.lang.ref.WeakReference<>(a);
        if (awaitingPermission) {
            awaitingPermission = false;
            if (app.getPackageManager().canRequestPackageInstalls()) pendingInstall = true;
            else message("\u0420\u0430\u0437\u0440\u0435\u0448\u0435\u043d\u0438\u0435 \u043d\u0430 \u0443\u0441\u0442\u0430\u043d\u043e\u0432\u043a\u0443 \u043d\u0435 \u0432\u044b\u0434\u0430\u043d\u043e.");
        }
        if (pendingInstall) requestInstall();
    }
    void paused(Activity a) { if (visible.get() == a) visible.clear(); }
    private void message(String text) {
        main.post(() -> { if (app != null) android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_SHORT).show(); });
    }
    private void requestInstall() {
        pendingInstall = true;
        Activity a = visible.get();
        if (a == null || a.isFinishing()) return;
        pendingInstall = false;
        if (!CompanionApkProvider.apk(app).isFile()) return;
        try {
            if (!app.getPackageManager().canRequestPackageInstalls()) {
                awaitingPermission = true;
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.getPackageName())));
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(CompanionApkProvider.uri(), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(i);
        } catch (RuntimeException e) { awaitingPermission = false; message("\u0421\u0438\u0441\u0442\u0435\u043c\u043d\u044b\u0439 \u0443\u0441\u0442\u0430\u043d\u043e\u0432\u0449\u0438\u043a \u043d\u0435\u0434\u043e\u0441\u0442\u0443\u043f\u0435\u043d."); }
    }
    private void registerService(int port) {
        nsd = (NsdManager)app.getSystemService(android.content.Context.NSD_SERVICE);
        if (nsd == null) return;
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("WPTV");
        info.setServiceType("_winstonpub._tcp.");
        info.setPort(port);
        registration = new NsdManager.RegistrationListener() {
            public void onServiceRegistered(NsdServiceInfo i) {}
            public void onServiceUnregistered(NsdServiceInfo i) {}
            public void onRegistrationFailed(NsdServiceInfo i, int e) {}
            public void onUnregistrationFailed(NsdServiceInfo i, int e) {}
        };
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration); }
        catch (RuntimeException ignored) {}
    }

    static String localAddress() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (SocketException ignored) {}
        return "нет локального IPv4";
    }

    private void serve(ServerSocket s) {
        while(!s.isClosed()) {
            try {
                Socket socket=s.accept();
                InetAddress peer=socket.getInetAddress();
                if(!peer.isSiteLocalAddress() && !peer.isLoopbackAddress()) {socket.close(); continue;}
                socket.setSoTimeout(20000);
                socket.setTcpNoDelay(true);
                try {
                    clients.execute(()->{
                        try(Socket owned=socket) {receive(owned);}
                        catch(IOException | RuntimeException ignored) {}
                    });
                } catch(java.util.concurrent.RejectedExecutionException busy) {socket.close();}
            } catch(IOException e) {if(!s.isClosed()) AppLog.w("TLS accept: "+e.getClass().getSimpleName());}
        }
    }
    private static String line(InputStream in, int[] budget) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) != -1) {
            if (--budget[0] < 0) throw new IOException("headers too large");
            if (ch == '\n') return new String(b.toByteArray(), StandardCharsets.US_ASCII).replace("\r", "");
            b.write(ch);
        }
        throw new EOFException();
    }

    private static void reply(Socket s, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 " + status + " Response\r\nConnection: close\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
                + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private boolean voiceText(String text) throws Exception {
        String component="app.winstonpub.tv/.WptvKeyboardService";
        String encoded=android.util.Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);
        try(Adb adb=Adb.connect(app,5000,null)) {
            String previous=adb.shell("settings get secure default_input_method").trim();
            if(!previous.matches("[a-zA-Z0-9_.$]+/[a-zA-Z0-9_.$]+")) return false;
            boolean already=previous.equals(component) || previous.equals("app.winstonpub.tv/app.winstonpub.tv.WptvKeyboardService");
            boolean enabled=adb.shell("ime list -s").contains("app.winstonpub.tv/");
            try {
                if(!already) {
                    if(!enabled) adb.shell("ime enable "+component);
                    adb.shell("ime set "+component);
                    android.os.SystemClock.sleep(650);
                }
                for(int attempt=0;attempt<5;attempt++) {
                    String result=adb.shell("am broadcast -n app.winstonpub.tv/.VoiceTextReceiver -a app.winstonpub.tv.VOICE_TEXT --es data "+encoded);
                    if(result.contains("result=1")) return true;
                    android.os.SystemClock.sleep(250);
                }
                return false;
            } finally {
                if(!already) {
                    adb.shell("ime set "+previous);
                    if(!enabled) adb.shell("ime disable "+component);
                }
            }
        }
    }

    private void ensureOverlay() throws Exception {
        if(!android.provider.Settings.canDrawOverlays(app)) {
            try(Adb adb=Adb.connect(app,3000,null)) {
                adb.shell("appops set "+HomeMode.PKG+" SYSTEM_ALERT_WINDOW allow");
            }
            if(!android.provider.Settings.canDrawOverlays(app)) throw new IOException("Overlay permission unavailable");
        }
    }
    private void cursor(boolean enabled) throws Exception {
        if(enabled) ensureOverlay();
        main.post(()->{if(enabled) CursorOverlay.show(app); else CursorOverlay.hide(app);});
    }
    private void screenTouch(String value) throws Exception {
        if(!value.matches("[0-9]{1,4},[0-9]{1,4},[0-9]{1,4},[0-9]{1,4},[012]")) throw new IOException("Invalid touch");
        String[] parts=value.split(",");
        int sx=Integer.parseInt(parts[0]),sy=Integer.parseInt(parts[1]),x=Integer.parseInt(parts[2]),y=Integer.parseInt(parts[3]);
        if(sx>1000 || sy>1000 || x>1000 || y>1000) throw new IOException("Invalid touch");
        ensureOverlay();
        java.util.concurrent.FutureTask<int[]> task=new java.util.concurrent.FutureTask<>(()->{
            ScreenIndicator.viewing(app);ScreenIndicator.usedCursor();
            return CursorOverlay.place(app,x/1000f,y/1000f);
        });
        main.post(task);
        int[] pos=task.get(3,java.util.concurrent.TimeUnit.SECONDS);
        if(pos==null) throw new IOException("Cursor unavailable");
        if(parts[4].equals("0")) return;
        android.view.WindowManager wm=app.getSystemService(android.view.WindowManager.class);
        android.util.DisplayMetrics m=new android.util.DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(m);
        int ax=Math.round(sx*(m.widthPixels-1)/1000f),ay=Math.round(sy*(m.heightPixels-1)/1000f);
        try(Adb adb=Adb.connect(app,3000,null)) {
            if(parts[4].equals("1")) adb.shell("input tap "+pos[0]+" "+pos[1]);
            else adb.shell("input swipe "+ax+" "+ay+" "+pos[0]+" "+pos[1]+" 350");
        }
    }
    private void movePointer(int dx,int dy,boolean click) throws Exception {
        java.util.concurrent.FutureTask<int[]> task=new java.util.concurrent.FutureTask<>(()->CursorOverlay.move(app,dx,dy));
        main.post(task);
        int[] pos=task.get(3,java.util.concurrent.TimeUnit.SECONDS);
        if(pos==null) throw new IOException("Cursor not active");
        if(click) try(Adb adb=Adb.connect(app,3000,null)) {
            adb.shell("input tap "+pos[0]+" "+pos[1]);
        }
    }

    /** Authenticated, persistent pointer channel. Small moves never start an ADB shell. */
    private void pointerStream(Socket socket,InputStream input) throws Exception {
        ensureOverlay();
        main.post(()->CursorOverlay.show(app));
        OutputStream out=socket.getOutputStream();
        out.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        out.flush();
        socket.setSoTimeout(30000);
        DataInputStream packets=new DataInputStream(input);
        try {
            while(true) {
                int dx=packets.readShort(),dy=packets.readShort(),click=packets.readUnsignedByte();
                if(Math.abs(dx)>500 || Math.abs(dy)>500 || click>1) throw new IOException("Invalid pointer packet");
                if(click==1) movePointer(dx,dy,true);
                else if(dx!=0 || dy!=0) main.post(()->CursorOverlay.move(app,dx,dy));
                else main.post(()->CursorOverlay.show(app));
            }
        } finally {main.post(()->CursorOverlay.hide(app));}
    }

    private byte[] lastScreen;
    private final java.util.concurrent.atomic.AtomicBoolean videoBusy=new java.util.concurrent.atomic.AtomicBoolean();
    private volatile Adb videoAdb;
    private long screenAt;
    private synchronized byte[] screenFrame() throws Exception {
        long now=android.os.SystemClock.elapsedRealtime();
        if(lastScreen!=null && now-screenAt<700) return lastScreen;
        byte[] raw;
        try(Adb adb=Adb.connect(app,5000,null)) {
            raw=adb.execBytes("screencap -p",64*1024*1024).toByteArray();
        }
        // Some TV firmware prints a diagnostic line before the PNG on stdout.
        // BitmapFactory requires the PNG signature at the start of the buffer.
        int offset=pngOffset(raw);
        if(offset<0) throw new IOException("Screen capture did not return a PNG");
        if(offset!=0) raw=java.util.Arrays.copyOfRange(raw,offset,raw.length);
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(raw,0,raw.length,bounds);
        if(bounds.outWidth<=0 || bounds.outHeight<=0) throw new IOException("Screen unavailable");
        int sample=1;
        while(bounds.outWidth/sample>1600 || bounds.outHeight/sample>1600) sample*=2;
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=sample;
        Bitmap bitmap=BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        if(bitmap==null) throw new IOException("Screen unavailable");
        ByteArrayOutputStream jpeg=new ByteArrayOutputStream();
        try {bitmap.compress(Bitmap.CompressFormat.JPEG,70,jpeg);} finally {bitmap.recycle();}
        lastScreen=jpeg.toByteArray();screenAt=android.os.SystemClock.elapsedRealtime();
        return lastScreen;
    }

    static int pngOffset(byte[] data) {
        byte[] signature={(byte)0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a};
        int end=Math.min(data.length-signature.length-8,4096);
        for(int i=0;i<=end;i++) {
            int j=0;
            while(j<signature.length && data[i+j]==signature[j]) j++;
            if(j==signature.length && data[i+12]=='I' && data[i+13]=='H'
                    && data[i+14]=='D' && data[i+15]=='R') return i;
        }
        return -1;
    }
    private static void replyImage(Socket socket,byte[] image) throws IOException {
        OutputStream out=socket.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: image/jpeg\r\nCache-Control: no-store\r\nContent-Length: "
            +image.length+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(image);out.flush();
    }

    private boolean receive(Socket socket) throws IOException {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        int[] budget = {8192};
        String request = line(in, budget);
        Map<String,String> headers = new HashMap<>();
        String h;
        while (!(h = line(in, budget)).isEmpty()) {
            int colon = h.indexOf(':');
            if (colon < 1) throw new IOException("bad header");
            String key = h.substring(0, colon).toLowerCase(Locale.US);
            if (headers.put(key, h.substring(colon + 1).trim()) != null) throw new IOException("duplicate header");
        }
        if (request.equals("GET /hello HTTP/1.1")) {
            reply(socket,200,"WPTV TLS"); return true;
        }
        if (request.equals("POST /pair HTTP/1.1")) {
            String name="Телефон";
            try {
                String raw=headers.get("x-device-name");
                if(raw!=null && raw.length()<=256) name=new String(android.util.Base64.decode(raw,0),StandardCharsets.UTF_8);
            } catch(RuntimeException ignored) {}
            name=name.replaceAll("[\\p{Cntrl}]","").trim();
            if(name.isEmpty()) name="Телефон";
            String token=pair(headers.get("x-winston-code"),name.substring(0,Math.min(name.length(),64)));
            if(token==null) { reply(socket,403,"Code expired or invalid"); return false; }
            reply(socket,200,token);
            message("Телефон подключён. Для нового телефона откройте экран компаньона.");
            return true;
        }
        String token=headers.get("x-winston-token");
        boolean authorized=false;
        if(token!=null && token.matches("[0-9a-f]{64}")) {
            try { authorized=devices.contains(SecureTransport.hash(token.getBytes(StandardCharsets.US_ASCII))); }
            catch(Exception ignored) {}
        }
        if(!authorized) { reply(socket,403,"Not paired"); return false; }
        if(request.equals("GET /pointer-stream HTTP/1.1")) {
            try {pointerStream(socket,in);} catch(Exception e) {AppLog.w("Pointer stream: "+e.getClass().getSimpleName());}
            return true;
        }
        if(request.equals("GET /screen-video HTTP/1.1")) {
            if(!videoBusy.compareAndSet(false,true)) { reply(socket,409,"Video already active"); return true; }
            try(Adb adb=Adb.connect(app,5000,null)) {
                videoAdb=adb;
                OutputStream out=socket.getOutputStream();
                out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: video/avc\r\nCache-Control: no-store\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                main.post(()->ScreenIndicator.viewing(app));
                boolean compact="720".equals(headers.get("x-wptv-video-mode"));
                String rate=headers.get("x-wptv-video-bitrate");
                String bitrate="4000000";
                if(!compact) {
                    if("8".equals(rate)) bitrate="8000000";
                    else if("12".equals(rate)) bitrate="12000000";
                    else if("20".equals(rate)) bitrate="20000000";
                    else if("4".equals(rate)) bitrate="4000000";
                    else bitrate="8000000";
                }
                adb.execStream(compact
                    ? "screenrecord --output-format=h264 --size 1280x720 --bit-rate 4000000 --time-limit 180 -"
                    : "screenrecord --output-format=h264 --size 1920x1080 --bit-rate "+bitrate+" --time-limit 180 -",out);
            } catch(Exception e) { AppLog.w("Screen video: "+e.getClass().getSimpleName()); }
            finally {videoAdb=null;videoBusy.set(false);main.post(()->ScreenIndicator.stop(app));}
            return true;
        }
        if(request.equals("GET /screen HTTP/1.1")) {
            try {
                ensureOverlay();
                main.post(()->ScreenIndicator.viewing(app));
                replyImage(socket,screenFrame());
            }
            catch(Exception e) {AppLog.w("Screen capture: "+e.getClass().getSimpleName()+": "+e.getMessage());reply(socket,503,"Screen unavailable");}
            return true;
        }
        if(request.equals("GET /favorites HTTP/1.1")) {
            org.json.JSONArray list=new org.json.JSONArray();
            android.content.pm.PackageManager pm=app.getPackageManager();
            for(String pkg:HomeApps.shelfPackages(app)) {
                if(list.length()>=100 || !pkg.matches("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+")) continue;
                try {
                    Intent launch=HomeApps.launchIntent(pm,pkg);
                    if(launch==null) continue;
                    android.content.pm.ResolveInfo ri=pm.resolveActivity(launch,0);
                    String name=ri==null?pkg:String.valueOf(ri.loadLabel(pm));
                    org.json.JSONObject item=new org.json.JSONObject();
                    item.put("pkg",pkg); item.put("name",name);
                    try {
                        android.graphics.drawable.Drawable d=pm.getApplicationIcon(pkg);
                        Bitmap b=Bitmap.createBitmap(72,72,Bitmap.Config.ARGB_8888);
                        android.graphics.Canvas canvas=new android.graphics.Canvas(b);
                        d.setBounds(0,0,72,72); d.draw(canvas);
                        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                        b.compress(Bitmap.CompressFormat.PNG,100,bytes); b.recycle();
                        item.put("icon",android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP));
                    } catch(Exception ignored) {}
                    list.put(item);
                } catch(Exception ignored) {}
            }
            reply(socket,200,list.toString()); return true;
        }
        if(request.equals("GET /backup HTTP/1.1")) {
            int count=Backup.export(app);
            if(count<0) { reply(socket,500,"Backup failed"); return true; }
            reply(socket,200,new String(java.nio.file.Files.readAllBytes(Backup.file(app).toPath()),StandardCharsets.UTF_8)); return true;
        }
        if(request.equals("POST /key HTTP/1.1") || request.equals("POST /restore HTTP/1.1")
                || request.equals("POST /launch HTTP/1.1") || request.equals("POST /text HTTP/1.1")
                || request.equals("POST /pointer HTTP/1.1") || request.equals("POST /cursor HTTP/1.1")
                || request.equals("POST /voice HTTP/1.1") || request.equals("POST /screen-touch HTTP/1.1")
                || request.equals("POST /screen-stop HTTP/1.1")) {
            int size;
            try { size=Integer.parseInt(headers.get("content-length")); } catch(Exception e) { size=0; }
            if(size<=0 || size>65536 || headers.containsKey("transfer-encoding")) { reply(socket,413,"Invalid size"); return true; }
            byte[] data=new byte[size]; new DataInputStream(in).readFully(data);
            if(request.equals("POST /key HTTP/1.1")) {
                String key=new String(data,StandardCharsets.US_ASCII);
                if(!Arrays.asList("3","4","7","8","9","10","11","12","13","14","15","16","19","20","21","22","23","24","25","66","67","164","166","167","231","284").contains(key)) { reply(socket,400,"Invalid key"); return true; }
                try(Adb adb=Adb.connect(app,3000,null)) {
                    if(key.equals("284")) adb.shell("am start -n app.winstonpub.tv/.HomeActivity -a android.intent.action.ALL_APPS");
                    else adb.shell("input keyevent "+key);
                }
                catch(Exception e) { reply(socket,503,"Remote unavailable"); return true; }
            } else if(request.equals("POST /launch HTTP/1.1")) {
                String key=new String(data,StandardCharsets.US_ASCII);
                String pkg;
                switch(key) {
                    case "youtube": pkg="com.google.android.youtube.tv"; break;
                    case "rutube": pkg="ru.rutube.app"; break;
                    case "ivi": pkg="ru.ivi.client"; break;
                    case "kinopoisk": pkg="ru.kinopoisk.tv"; break;
                    default:
                        if(!HomeApps.shelfPackages(app).contains(key) || !key.matches("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+")) {
                            reply(socket,400,"Invalid app"); return true;
                        }
                        pkg=key; break;
                }
                try {
                    Intent launch=HomeApps.launchIntent(app.getPackageManager(),pkg);
                    if(launch==null) { reply(socket,404,"App not installed"); return true; }
                    app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch(RuntimeException e) { reply(socket,503,"Launch failed"); return true; }
            } else if(request.equals("POST /screen-stop HTTP/1.1")) {
                Adb stream=videoAdb;if(stream!=null) stream.close();
                main.post(()->ScreenIndicator.stop(app));
            } else if(request.equals("POST /screen-touch HTTP/1.1")) {
                try {screenTouch(new String(data,StandardCharsets.US_ASCII));}
                catch(Exception e) {reply(socket,503,"Touch unavailable");return true;}
            } else if(request.equals("POST /voice HTTP/1.1")) {
                String text=new String(data,StandardCharsets.UTF_8).trim();
                if(text.isEmpty() || text.length()>200 || text.matches("(?s).*[\\p{Cntrl}].*")) {
                    reply(socket,400,"Invalid text");return true;
                }
                try {if(!voiceText(text)) {reply(socket,409,"No focused text field");return true;}}
                catch(Exception e) {reply(socket,503,"Voice input unavailable");return true;}
            } else if(request.equals("POST /cursor HTTP/1.1")) {
                String value=new String(data,StandardCharsets.US_ASCII);
                if(!value.equals("on") && !value.equals("off")) {reply(socket,400,"Invalid cursor");return true;}
                try {cursor(value.equals("on"));}
                catch(Exception e) {reply(socket,503,"Cursor permission unavailable");return true;}
            } else if(request.equals("POST /pointer HTTP/1.1")) {
                String value=new String(data,StandardCharsets.US_ASCII);
                if(!value.matches("-?[0-9]{1,3},-?[0-9]{1,3},[01]")) { reply(socket,400,"Invalid pointer"); return true; }
                String[] parts=value.split(",");
                int dx=Integer.parseInt(parts[0]),dy=Integer.parseInt(parts[1]);
                if(Math.abs(dx)>500 || Math.abs(dy)>500) { reply(socket,400,"Invalid pointer"); return true; }
                try { movePointer(dx,dy,parts[2].equals("1")); }
                catch(Exception e) { reply(socket,503,"Pointer unavailable"); return true; }
            } else if(request.equals("POST /text HTTP/1.1")) {
                String text=new String(data,StandardCharsets.US_ASCII);
                if(!text.matches("[a-zA-Z0-9 ., _-]{1,200}")) { reply(socket,400,"Invalid text"); return true; }
                try(Adb adb=Adb.connect(app,3000,null)) { adb.shell("input text '"+text.replace(" ","%s")+"'"); }
                catch(Exception e) { reply(socket,503,"Remote unavailable"); return true; }
            } else {
                File staged=new File(app.getFilesDir(),"restore-pending.json");
                try(OutputStream out=new FileOutputStream(staged)) { out.write(data); }
                if(Backup.read(staged)==null) { staged.delete(); reply(socket,400,"Invalid backup"); return true; }
                main.post(()->{ try { app.startActivity(new Intent(app,RestoreConfirmActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch(RuntimeException ignored) { message("Откройте настройки WPTV для восстановления."); } });
            }
            reply(socket,200,"OK"); return true;
        }
        boolean photo = request.equals("POST /photo HTTP/1.1");
        boolean apk = request.equals("POST /apk HTTP/1.1");
        boolean kinorium = request.equals("POST /kinorium HTTP/1.1");
        if ((!photo && !apk && !kinorium) || headers.containsKey("transfer-encoding")) {
            reply(socket, 400, "Invalid request");
            return true;
        }
        long length;
        try { length = Long.parseLong(headers.get("content-length")); }
        catch (RuntimeException e) { reply(socket, 400, "Invalid length"); return true; }
        if (length <= 0 || length > (kinorium ? 32 : photo ? PHOTO_LIMIT : APK_LIMIT)) {
            reply(socket, 413, "File too large");
            return true;
        }
        if (kinorium) {
            byte[] data=new byte[(int)length];
            new DataInputStream(in).readFully(data);
            String id=new String(data,StandardCharsets.UTF_8).trim();
            if (!id.matches("[1-9][0-9]{0,17}")) {
                reply(socket,400,"Invalid Kinorium ID"); return true;
            }
            main.post(() -> {
                Prefs.setKinoriumNick(id);
                Recs.get(app).retryKinorium();
                Recs.get(app).refreshIfStale();
                message("ID Кинориума применён. Синхронизация запущена.");
            });
            reply(socket,200,"Kinorium ID applied");
            return true;
        }
        File temp = File.createTempFile("companion-", ".part", app.getCacheDir());
        try {
            try (OutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[65536];
                for (long left = length; left > 0;) {
                    int n = in.read(buf, 0, (int)Math.min(buf.length, left));
                    if (n < 0) throw new EOFException();
                    out.write(buf, 0, n);
                    left -= n;
                }
            }
            if (photo) {
                BitmapFactory.Options b = new BitmapFactory.Options();
                b.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(temp.getPath(), b);
                if (b.outWidth <= 0 || b.outHeight <= 0 || (long)b.outWidth * b.outHeight > 120000000L) {
                    reply(socket, 422, "Unsupported image dimensions");
                    return true;
                }
                String ext = "image/png".equals(b.outMimeType) ? ".png" :
                        "image/webp".equals(b.outMimeType) ? ".webp" :
                        "image/jpeg".equals(b.outMimeType) ? ".jpg" :
                        Build.VERSION.SDK_INT >= 28 && ("image/heif".equals(b.outMimeType) || "image/heic".equals(b.outMimeType)) ? ".heic" : null;
                if (ext == null) { reply(socket, 422, "Unsupported image"); return true; }
                File inbox = Photos.privateInbox(app);
                if (!inbox.isDirectory() && !inbox.mkdirs()) throw new IOException("inbox");
                File dest = new File(inbox, UUID.randomUUID().toString() + ext);
                File partial = new File(inbox, "." + dest.getName() + ".part");
                try {
                    copy(temp, partial);
                    if (!partial.renameTo(dest)) throw new IOException("photo");
                } finally { partial.delete(); }
                Photos.importInbox(app, () -> {
                    List<File> files = Photos.files(app);
                    if (!files.isEmpty()) {
                        File wallpaper = Collections.max(files, Comparator.comparing(File::getName));
                        Photos.setInSaver(app, wallpaper, false);
                        Photos.setHomePhoto(app, wallpaper);
                        Prefs.setPhoneWallpaper(true);
                        Prefs.setHomeBackgroundMode(2);
                    }
                    message("Фото импортировано и выбрано для главного экрана.");
                });
                reply(socket, 200, "Photo received");
                message("Фото получено. Импорт в фоновом режиме.");
            } else {
                if (app.getPackageManager().getPackageArchiveInfo(temp.getPath(), 0) == null) {
                    reply(socket, 422, "Invalid APK");
                    return true;
                }
                File staged = new File(app.getFilesDir(), "companion-staging.part");
                try {
                    copy(temp, staged);
                    if (!staged.renameTo(CompanionApkProvider.apk(app))) throw new IOException("stage");
                } finally { staged.delete(); }
                main.post(() -> requestInstall());
                
                reply(socket, 200, "APK received; confirm installation on TV");
            }
        } finally { temp.delete(); }
        return true;
    }

    private static void copy(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
    }

}
