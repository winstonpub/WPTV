package app.winstonpub.companion;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.ArrayList;
import java.util.regex.*;

public final class MainActivity extends Activity {
    private EditText code;
    private TextView status;
    private Button photo, apk, kinorium, scan, connect, remote, screen, backup, restore;
    private TextView connectionTitle;
    private LinearLayout pairCard, actions;
    private View dot;
    private Button change;
    private String destination = "", session = "", fingerprint = "";
    private NsdManager.DiscoveryListener discovery;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int attempt;
    private static final int PHOTO = 1, APK = 2;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ReleaseUpdater.check(this, false);
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(30), dp(22), dp(28));
        GradientDrawable backdrop = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff14252c, 0xff191827});
        scroll.setBackground(backdrop);
        scroll.setFillViewport(true);
        scroll.addView(box);
        setContentView(scroll);
        TextView brand = label(box, "WPTV", 12);
        brand.setTextColor(0xff70ddc9); brand.setLetterSpacing(0.13f);
        brand.setTypeface(Typeface.create("sans-serif-medium", 0));
        space(box, 8);
        TextView title = label(box, "Компаньон", 34);
        title.setTextColor(0xfff3f6f7); title.setTypeface(Typeface.create("sans-serif-medium", 0));
        space(box, 16);

        LinearLayout connection = card(box);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL); connection.addView(line);
        dot = new View(this); line.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        line.addView(new View(this), new LinearLayout.LayoutParams(dp(10), 1));
        connectionTitle = label(line, "Телевизор не подключён", 18);
        connectionTitle.setTypeface(Typeface.create("sans-serif-medium", 0));
        status = label(connection, "Подключите телефон к телевизору.", 14);
        status.setTextColor(0xffaebdc8);
        change = styledButton("Сменить телевизор", false);
        change.setTextSize(14); change.setMinHeight(dp(36)); change.setMinimumHeight(dp(36));
        change.setBackgroundColor(Color.TRANSPARENT);
        change.setTextColor(0xff70ddc9); change.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        change.setPadding(0, 0, 0, 0);
        change.setOnClickListener(v -> resetPairing());
        connection.addView(change); change.setVisibility(View.GONE);
        space(box, 16);
        pairCard = card(box);
        TextView pairTitle = label(pairCard, "Подключение", 21);
        pairTitle.setTypeface(Typeface.create("sans-serif-medium", 0));
        TextView help = label(pairCard, "На ТВ откройте Настройки → Компаньон. Оба устройства должны быть в одной сети.", 14);
        help.setTextColor(0xffaebdc8);
        space(pairCard, 14);
        scan = styledButton("Сканировать QR-код", true);
        icon(scan, "scan", 0xff102b2b);
        scan.setOnClickListener(v -> startActivityForResult(new Intent(this, ScanActivity.class), 3));
        pairCard.addView(scan);
        space(pairCard, 18);
        TextView or = label(pairCard, "ИЛИ ВВЕДИТЕ КОД", 12);
        or.setTextColor(0xffaebdc8); or.setLetterSpacing(0.10f); or.setGravity(Gravity.CENTER);
        space(pairCard, 8);
        code = field(pairCard, "Код из 6 цифр", InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new InputFilter[] { new InputFilter.LengthFilter(6) });
        space(pairCard, 10);
        connect = styledButton("Подключиться", false);
        connect.setOnClickListener(v -> discover(code.getText().toString().trim())); pairCard.addView(connect);
        space(box, 16);
        LinearLayout remoteCard = card(box);
        remote = styledButton("Пульт телевизора", false);
        icon(remote, "remote", 0xffb7a3f4);
        remote.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        remote.setOnClickListener(v -> remoteDialog());
        remoteCard.addView(remote);
        space(remoteCard, 8);
        screen = styledButton("Просмотр экрана", false);
        icon(screen, "screen", 0xffb7a3f4);
        screen.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        screen.setOnClickListener(v -> {
            if(validAddress(destination) && session.matches("[0-9a-f]{64}"))
                startActivity(new Intent(this,ScreenActivity.class));
        });
        remoteCard.addView(screen);
        space(box, 16);
        actions = card(box);
        TextView actionTitle = label(actions, "Передача на ТВ", 21);
        actionTitle.setTypeface(Typeface.create("sans-serif-medium", 0));
        TextView actionHint = label(actions, "Отправляйте файлы на подключённый телевизор.", 14);
        actionHint.setTextColor(0xffaebdc8);
        space(actions, 12);
        photo = button(actions, "Загрузить фото на ТВ", PHOTO);
        space(actions, 8);
        apk = button(actions, "Отправить APK приложение", APK);
        space(actions, 8);
        kinorium = styledButton("Кинориум", false);
        icon(kinorium, "kinorium", 0xffb7a3f4);
        kinorium.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        kinorium.setOnClickListener(v -> sendKinoriumDialog());
        actions.addView(kinorium);
        space(box, 16);
        LinearLayout copies = card(box);
        TextView copiesTitle = label(copies, "Резервная копия", 21);
        copiesTitle.setTypeface(Typeface.create("sans-serif-medium", 0));
        TextView copiesHint = label(copies, "Сохраните настройки ТВ в файл или восстановите их из копии.", 14);
        copiesHint.setTextColor(0xffaebdc8);
        space(copies, 12);
        backup = styledButton("Сохранить настройки ТВ", false);
        icon(backup, "backup", 0xffb7a3f4);
        backup.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        backup.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"wptv-settings.json"); startActivityForResult(i,10);});
        copies.addView(backup);
        space(copies, 8);
        restore = styledButton("Восстановить настройки ТВ", false);
        icon(restore, "restore", 0xffb7a3f4);
        restore.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        restore.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json"); startActivityForResult(i,11);});
        copies.addView(restore);
        space(box, 16);
        Button updates = styledButton("Проверить обновления", false);
        icon(updates, "update", 0xffb7a3f4);
        updates.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        updates.setOnClickListener(v -> ReleaseUpdater.check(this, true));
        box.addView(updates);
        setConnection(false);
        space(box, 14);
        TextView note = label(box, "Передача защищена TLS. При ручном подключении сравните отпечатки ТВ и телефона.", 12);
        note.setTextColor(0xff8998a5);
        if (Intent.ACTION_VIEW.equals(getIntent().getAction())) pair(getIntent().getData());
        else {
            android.content.SharedPreferences saved=getSharedPreferences("pairing",0);
            String host=saved.getString("host",""), token=saved.getString("token",""), fp=saved.getString("fp","");
            if(validAddress(host) && token.matches("[0-9a-f]{64}") && fp.matches("[0-9a-f]{64}")) {
                destination=host; session=token; fingerprint=fp;
                setConnection(true); status.setText("Сохранённое сопряжение. Проверка при передаче.");
            }
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (Intent.ACTION_VIEW.equals(intent.getAction())) pair(intent.getData());
    }

    private void pair(Uri u) {
        if (u == null || !"winstonpub".equals(u.getScheme()) || !"connect".equals(u.getHost())) return;
        String host = u.getQueryParameter("host") + ":" + u.getQueryParameter("port");
        String pin = u.getQueryParameter("code");
        String fp = u.getQueryParameter("fp");
        if (!validAddress(host) || pin == null || !pin.matches("[0-9]{6}") || fp==null || !fp.matches("[0-9a-f]{64}")) {
            status.setText("Неверный QR-код."); return;
        }
        stopDiscovery(); destination = session = ""; setConnection(false);
        pairPinned(host,pin,fp,++attempt);
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
    }
    @Override protected void onDestroy() { attempt++; stopDiscovery(); main.removeCallbacksAndMessages(null); super.onDestroy(); }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, int edge, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radius)); g.setStroke(dp(1), edge);
        return g;
    }
    private LinearLayout card(LinearLayout parent) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(18), dp(18), dp(18), dp(18));
        l.setBackground(shape(0xff202a36, 0xff374c58, 22));
        parent.addView(l, new LinearLayout.LayoutParams(-1, -2));
        return l;
    }
    private void space(LinearLayout p, int n) { p.addView(new View(this), new LinearLayout.LayoutParams(1, dp(n))); }
    private Button styledButton(String title, boolean primary) {
        Button v = new Button(this);
        v.setText(title); v.setAllCaps(false); v.setTextSize(16);
        v.setTypeface(Typeface.create("sans-serif-medium", 0));
        v.setTextColor(primary ? 0xff102b2b : 0xffe6eef1);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(14), dp(10), dp(14), dp(10));
        v.setMinHeight(dp(50)); v.setMinimumHeight(dp(50));
        v.setStateListAnimator(null);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4470ddc9),
                shape(primary ? 0xff70ddc9 : 0xff293544, primary ? 0xff70ddc9 : 0xff435568, 14), null));
        return v;
    }
    private void setConnection(boolean yes) {
        connectionTitle.setText(yes ? "Телевизор подключён" : "Телевизор не подключён");
        dot.setBackground(shape(yes ? 0xff70ddc9 : 0xff8895a4, yes ? 0xff70ddc9 : 0xff8895a4, 10));
        pairCard.setVisibility(yes ? View.GONE : View.VISIBLE);
        change.setVisibility(yes ? View.VISIBLE : View.GONE);
        photo.setEnabled(yes); apk.setEnabled(yes); kinorium.setEnabled(yes);
        remote.setEnabled(yes); screen.setEnabled(yes); backup.setEnabled(yes); restore.setEnabled(yes);
        actions.setAlpha(yes ? 1f : .52f);
    }
    private void resetPairing() {
        ++attempt; stopDiscovery(); destination = session = "";
        fingerprint=""; getSharedPreferences("pairing",0).edit().clear().apply();
        code.setText(""); setConnection(false); status.setText("Подключите телефон к телевизору.");
    }
    private TextView label(LinearLayout box, String text, int size) {
        TextView v = new TextView(this);
        v.setText(text); v.setTextSize(size); v.setTextColor(0xffe6f4f2);
        v.setIncludeFontPadding(false);
        v.setPadding(0, dp(3), 0, dp(3)); box.addView(v); return v;
    }
    private EditText field(LinearLayout box, String hint, int type) {
        EditText v = new EditText(this);
        v.setSingleLine(true); v.setInputType(type); v.setHint(hint);
        v.setTextColor(0xfff3f6f7); v.setHintTextColor(0xff9aaab7);
        v.setTextSize(19); v.setGravity(Gravity.CENTER);
        v.setPadding(dp(12), dp(10), dp(12), dp(10));
        v.setBackground(shape(0xff17212c, 0xff495d6c, 14));
        box.addView(v); return v;
    }
    private Button button(LinearLayout box, String text, int kind) {
        Button v = styledButton(text, false);
        icon(v, kind == PHOTO ? "photo" : "apk", 0xffb7a3f4);
        v.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        v.setOnClickListener(w -> choose(kind)); box.addView(v); return v;
    }
    private void icon(Button b, String kind, int color) {
        Glyph g = new Glyph(kind, dp(22), color);
        g.setBounds(0, 0, dp(22), dp(22));
        b.setCompoundDrawables(g, null, null, null); b.setCompoundDrawablePadding(dp(10));
    }
    private boolean validAddress(String s) {
        if (s == null) return false;
        Matcher m = Pattern.compile("^([0-9]{1,3})\\.([0-9]{1,3})\\.([0-9]{1,3})\\.([0-9]{1,3}):([0-9]{1,5})$").matcher(s);
        if (!m.matches()) return false;
        int a = Integer.parseInt(m.group(1)), b = Integer.parseInt(m.group(2));
        for (int i = 1; i <= 4; i++) if (Integer.parseInt(m.group(i)) > 255) return false;
        int port = Integer.parseInt(m.group(5));
        return port > 0 && port <= 65535 && (a == 10 || a == 192 && b == 168 || a == 172 && b >= 16 && b <= 31 || a == 127);
    }
    private boolean probe(String host,String pin) {
        if(!validAddress(host)) return false;
        try { SecureTransport.inspect(host); return true; } catch(Exception e) { return false; }
    }
    private void connected(String host,String pin,int id) {
        new Thread(()->{
            try {
                String fp=SecureTransport.inspect(host);
                main.post(()->{
                    if(id!=attempt) return;
                    stopDiscovery();
                    new android.app.AlertDialog.Builder(this).setTitle("Сверьте отпечаток ТВ")
                        .setMessage("Он должен полностью совпадать с отпечатком на телевизоре.\n\n"+fp)
                        .setPositiveButton("Совпадает", (d,w)->pairPinned(host,pin,fp,id))
                        .setNegativeButton("Отмена",null).show();
                });
            } catch(Exception e) { main.post(()->status.setText("Не удалось проверить ТВ.")); }
        }).start();
    }
    private void pairPinned(String host,String pin,String fp,int id) {
        status.setText("Защищённое сопряжение…");
        new Thread(()->{
            HttpURLConnection c=null;
            try {
                c=SecureTransport.connection("https://"+host+"/pair",fp);
                c.setRequestMethod("POST"); c.setDoOutput(true); c.setFixedLengthStreamingMode(0);
                c.setRequestProperty("X-Winston-Code",pin);
                String name=android.util.Base64.encodeToString(Build.MODEL.getBytes(java.nio.charset.StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);
                c.setRequestProperty("X-Device-Name",name);
                try(OutputStream out=c.getOutputStream()) {}
                if(c.getResponseCode()!=200) throw new IOException("Код истёк или уже использован");
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()) { byte[] buf=new byte[128]; int n; while((n=in.read(buf))!=-1) { if(bytes.size()+n>64) throw new IOException(); bytes.write(buf,0,n); } }
                String token=bytes.toString("UTF-8");
                if(!token.matches("[0-9a-f]{64}")) throw new IOException("Неверный ответ ТВ");
                main.post(()->{
                    if(id!=attempt) return;
                    stopDiscovery(); destination=host; session=token; fingerprint=fp;
                    getSharedPreferences("pairing",0).edit().putString("host",host).putString("token",token).putString("fp",fp).apply();
                    setConnection(true); status.setText("Защищённое соединение установлено.");
                });
            } catch(Exception e) { main.post(()->{ if(id==attempt) status.setText("Не удалось подключиться. Обновите код на ТВ."); }); }
            finally { if(c!=null) c.disconnect(); }
        }).start();
    }    private void stopDiscovery() {
        if (discovery == null) return;
        try { ((NsdManager)getSystemService(NSD_SERVICE)).stopServiceDiscovery(discovery); }
        catch (RuntimeException ignored) {}
        discovery = null;
    }
    private void discover(String pin) {
        if (!pin.matches("[0-9]{6}")) { status.setText("Введите шесть цифр с телевизора."); return; }
        stopDiscovery();
        int id = ++attempt;
        destination = session = ""; setConnection(false);
        status.setText("Ищем телевизор в сети…");
        // Separate emulators use an ADB reverse tunnel in the development setup.
        if ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE)) {
            new Thread(() -> {
                if (probe("127.0.0.1:47831", pin)) connected("127.0.0.1:47831", pin, id);
                else main.post(() -> { if (id == attempt) startDiscovery(pin, id); });
            }).start();
        } else startDiscovery(pin, id);
    }
    private void startDiscovery(String pin, int id) {
        NsdManager manager = (NsdManager)getSystemService(NSD_SERVICE);
        if (manager == null) { status.setText("Поиск сети недоступен."); return; }
        ArrayList<NsdServiceInfo> found = new ArrayList<>();
        discovery = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String t) {}
            public void onDiscoveryStopped(String t) {}
            public void onServiceFound(NsdServiceInfo i) { main.post(() -> { if (id == attempt) found.add(i); }); }
            public void onServiceLost(NsdServiceInfo i) {}
            public void onStartDiscoveryFailed(String t, int e) { main.post(() -> { if (id == attempt) { stopDiscovery(); status.setText("Поиск не запустился."); } }); }
            public void onStopDiscoveryFailed(String t, int e) {}
        };
        try { manager.discoverServices("_winstonpub._tcp.", NsdManager.PROTOCOL_DNS_SD, discovery); }
        catch (RuntimeException e) { discovery = null; status.setText("Поиск сети недоступен."); return; }
        main.postDelayed(() -> {
            if (id != attempt) return;
            stopDiscovery(); resolve(manager, found, 0, pin, id);
        }, 4000);
    }
    private void resolve(NsdManager manager, ArrayList<NsdServiceInfo> found, int at, String pin, int id) {
        if (id != attempt) return;
        if (at >= found.size()) { status.setText("ТВ не найден. Проверьте код и общую сеть."); return; }
        try {
            manager.resolveService(found.get(at), new NsdManager.ResolveListener() {
                public void onResolveFailed(NsdServiceInfo i, int e) { main.post(() -> resolve(manager, found, at + 1, pin, id)); }
                public void onServiceResolved(NsdServiceInfo i) {
                    String host = i.getHost() == null ? "" : i.getHost().getHostAddress() + ":" + i.getPort();
                    new Thread(() -> {
                        if (probe(host, pin)) connected(host, pin, id);
                        else main.post(() -> resolve(manager, found, at + 1, pin, id));
                    }).start();
                }
            });
        } catch (RuntimeException e) { resolve(manager, found, at + 1, pin, id); }
    }
    private void choose(int kind) {
        if (!validAddress(destination) || !session.matches("[0-9a-f]{64}")) {
            status.setText("Сначала подключитесь к телевизору."); return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(kind == PHOTO ? "image/*" : "application/vnd.android.package-archive");
        try { startActivityForResult(i, kind); }
        catch (RuntimeException e) { status.setText("Не найден выбор файлов."); }
    }
    private static String kinoriumId(String input) {
        String s=input == null ? "" : input.trim();
        if (s.matches("[1-9][0-9]{0,17}")) return s;
        try {
            URI u=new URI(s);
            String host=u.getHost();
            if (!"https".equalsIgnoreCase(u.getScheme()) || host==null
                    || !(host.equalsIgnoreCase("kinorium.com") || host.equalsIgnoreCase("ru.kinorium.com"))
                    || u.getUserInfo()!=null || u.getPort()!=-1) return "";
            Matcher m=Pattern.compile("^/user/([1-9][0-9]{0,17})/?$").matcher(u.getPath());
            return m.matches() ? m.group(1) : "";
        } catch (Exception e) { return ""; }
    }
    private void sendKinoriumDialog() {
        if (!validAddress(destination) || !session.matches("[0-9a-f]{64}")) {
            status.setText("Сначала подключитесь к телевизору."); return;
        }
        EditText input=new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("ID или ссылка на профиль");
        input.setTextColor(0xfff3f6f7);
        input.setPadding(dp(16),dp(12),dp(16),dp(12));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this)
                .setTitle("Кинориум").setMessage("Введите ID или ссылку на профиль Кинориума.")
                .setView(input).setNegativeButton("Отмена",null).setPositiveButton("Отправить",null).create();
        dialog.setOnShowListener(d -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String id=kinoriumId(input.getText().toString());
            if (id.isEmpty()) { input.setError("Введите числовой ID или ссылку вида https://kinorium.com/user/123/"); return; }
            dialog.dismiss();
            sendKinorium(id);
        }));
        dialog.show();
    }
    private void sendKinorium(String id) {
        final String host=destination, pin=session;
        photo.setEnabled(false); apk.setEnabled(false); kinorium.setEnabled(false);
        status.setText("Отправка профиля…");
        new Thread(() -> {
            HttpURLConnection c=null;
            String result;
            try {
                if (!validAddress(host) || !pin.matches("[0-9a-f]{64}")) throw new IOException("Нет подключения");
                c=SecureTransport.connection("https://"+host+"/kinorium",fingerprint);
                c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(15000);
                c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("X-Winston-Token",pin);
                c.setRequestProperty("Content-Type","text/plain; charset=utf-8");
                byte[] body=id.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out=c.getOutputStream()) { out.write(body); }
                int response=c.getResponseCode();
                if (response!=200) throw new IOException(response==404 || response==400
                        ? "Обновите WPTV на телевизоре" : "Ошибка ТВ: "+response);
                result="Профиль Кинориума отправлен и применён на ТВ.";
            } catch (Exception e) { result="Не удалось отправить профиль: "+e.getMessage(); }
            finally { if (c!=null) c.disconnect(); }
            final String message=result;
            runOnUiThread(() -> { status.setText(message); photo.setEnabled(true); apk.setEnabled(true); kinorium.setEnabled(true); });
        }).start();
    }
    private HttpURLConnection secure(String path) throws Exception {
        if(!validAddress(destination) || !session.matches("[0-9a-f]{64}")) throw new IOException("Нет соединения");
        HttpURLConnection c=SecureTransport.connection("https://"+destination+path,fingerprint);
        c.setRequestProperty("X-Winston-Token",session); return c;
    }
    private void remoteDialog() {
        if(!validAddress(destination) || !session.matches("[0-9a-f]{64}")) {
            status.setText("Сначала подключитесь к телевизору."); return;
        }
        startActivity(new Intent(this,RemoteActivity.class));
    }
    private void command(String path,byte[] bytes) {
        new Thread(()->{
            HttpURLConnection c=null;
            try {
                c=secure(path); c.setRequestMethod("POST"); c.setDoOutput(true); c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()) {out.write(bytes);}
                int code=c.getResponseCode();
                if(code!=200) throw new IOException("Ошибка ТВ "+code);
                if(path.equals("/restore")) main.post(()->status.setText("Подтвердите восстановление на ТВ."));
            } catch(Exception e) {main.post(()->status.setText("Команда не выполнена. Проверьте соединение и права ADB на ТВ."));}
            finally {if(c!=null)c.disconnect();}
        }).start();
    }
    private void backupFile(Uri uri,boolean restore) {
        new Thread(()->{
            HttpURLConnection c=null;
            try {
                if(restore) {
                    ByteArrayOutputStream b=new ByteArrayOutputStream();
                    try(InputStream in=getContentResolver().openInputStream(uri)) {
                        if(in==null) throw new IOException();
                        byte[] buf=new byte[4096]; int n;
                        while((n=in.read(buf))!=-1) {if(b.size()+n>65536)throw new IOException(); b.write(buf,0,n);}
                    }
                    command("/restore",b.toByteArray());
                } else {
                    c=secure("/backup"); if(c.getResponseCode()!=200)throw new IOException();
                    try(InputStream in=c.getInputStream();OutputStream out=getContentResolver().openOutputStream(uri)) {
                        if(out==null)throw new IOException(); byte[] b=new byte[4096]; int n,total=0;
                        while((n=in.read(b))!=-1){total+=n;if(total>65536)throw new IOException();out.write(b,0,n);}
                    }
                    main.post(()->status.setText("Резервная копия сохранена."));
                }
            } catch(Exception e) {main.post(()->status.setText("Не удалось обработать резервную копию."));}
            finally {if(c!=null)c.disconnect();}
        }).start();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if((request==10 || request==11) && result==RESULT_OK && data!=null && data.getData()!=null) {
            backupFile(data.getData(),request==11); return;
        }
        if (request == 3 && result == RESULT_OK && data != null && data.getData() != null) {
            pair(data.getData()); return;
        }
        if ((request != PHOTO && request != APK) || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String host = destination;
        String pin = session;
        photo.setEnabled(false); apk.setEnabled(false); kinorium.setEnabled(false); status.setText("Передача…");
        new Thread(() -> upload(uri, request, host, pin)).start();
    }
    private void upload(Uri uri, int kind, String host, String pin) {
        File tmp = null; HttpURLConnection c = null;
        String result;
        try {
            if (!validAddress(host) || !pin.matches("[0-9a-f]{64}")) throw new IOException("Неверный адрес или код");
            tmp = File.createTempFile("upload-", ".tmp", getCacheDir());
            long limit = (kind == PHOTO ? 128L : 512L) * 1024 * 1024, size = 0;
            try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                if (in == null) throw new IOException("Файл недоступен");
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) != -1) {
                    size += n; if (size > limit) throw new IOException("Файл слишком большой");
                    out.write(buf, 0, n);
                }
            }
            if (size == 0) throw new IOException("Пустой файл");
            c = SecureTransport.connection("https://" + host + (kind == PHOTO ? "/photo" : "/apk"),fingerprint);
            c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(60000);
            c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("X-Winston-Token", pin);
            c.setRequestProperty("Content-Type", "application/octet-stream"); c.setFixedLengthStreamingMode(size);
            try (InputStream in = new FileInputStream(tmp); OutputStream out = c.getOutputStream()) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            int response = c.getResponseCode();
            if (response == 403) throw new IOException("Неверный код");
            if (response == 422) throw new IOException("ТВ не распознал изображение. Выберите JPEG, PNG, WebP или поддерживаемый телевизором HEIC.");
            if (response == 413) throw new IOException("Файл превышает лимит телевизора. Обновите WPTV на ТВ.");
            if (response != 200) throw new IOException("Ошибка ТВ: " + response);
            result = kind == PHOTO ? "Фото передано. Проверьте фон на ТВ." : "APK передан. Подтвердите установку на ТВ.";
        } catch (Exception e) { result = "Не удалось передать файл: " + (e.getMessage() == null ? "ошибка сети" : e.getMessage()); }
        finally { if (c != null) c.disconnect(); if (tmp != null) tmp.delete(); }
        final String text = result;
        runOnUiThread(() -> { status.setText(text); photo.setEnabled(true); apk.setEnabled(true); kinorium.setEnabled(true); });
    }
}
