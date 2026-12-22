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
        if(request.equals("GET /backup HTTP/1.1")) {
            int count=Backup.export(app);
            if(count<0) { reply(socket,500,"Backup failed"); return true; }
            reply(socket,200,new String(java.nio.file.Files.readAllBytes(Backup.file(app).toPath()),StandardCharsets.UTF_8)); return true;
        }
        if(request.equals("POST /key HTTP/1.1") || request.equals("POST /restore HTTP/1.1")) {
            int size;
            try { size=Integer.parseInt(headers.get("content-length")); } catch(Exception e) { size=0; }
            if(size<=0 || size>65536 || headers.containsKey("transfer-encoding")) { reply(socket,413,"Invalid size"); return true; }
            byte[] data=new byte[size]; new DataInputStream(in).readFully(data);
            if(request.equals("POST /key HTTP/1.1")) {
                String key=new String(data,StandardCharsets.US_ASCII);
                if(!Arrays.asList("3","4","19","20","21","22","23","66","67").contains(key)) { reply(socket,400,"Invalid key"); return true; }
                try(Adb adb=Adb.connect(app,3000,null)) { adb.shell("input keyevent "+key); }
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
