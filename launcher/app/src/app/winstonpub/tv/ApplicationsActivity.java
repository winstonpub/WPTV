package app.winstonpub.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** TV-friendly catalog with explicit version checks and user-initiated installation. */
public final class ApplicationsActivity extends Activity {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private LinearLayout list;
    private boolean grid;
    private int storeFilter;
    private boolean checkingUpdates;
    private final java.util.Set<String> availableUpdates=new java.util.HashSet<>();
    private int selected;
    private AppCatalog.Entry pending;
    private AppCatalog.Release pendingRelease;
    private boolean waitingPermission, downloading;
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable box(boolean focus) {
        GradientDrawable g=new GradientDrawable(); g.setCornerRadius(dp(14));
        g.setColor(focus?0xff28566a:0xff243441);
        if (focus) g.setStroke(dp(2),0xff71dbd1);
        return g;
    }
    private TextView label(String s,int size,int color) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        grid=getIntent().getBooleanExtra("storeGrid",false);
        LinearLayout root=new LinearLayout(this); root.setOrientation(1);
        root.setPadding(dp(56),dp(28),dp(56),dp(20));
        root.setBackground(new android.graphics.drawable.Drawable() {
            public void draw(android.graphics.Canvas c) { SettingsBackdrop.draw(c,getBounds().width(),getBounds().height()); }
            public void setAlpha(int a) {}
            public void setColorFilter(android.graphics.ColorFilter f) {}
            public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
        });
        TextView title=label(grid?"Магазин приложений WPTV":"Приложения",32,Color.WHITE); title.setTypeface(Typeface.DEFAULT,Typeface.BOLD); root.addView(title);
        if (grid) title.setGravity(Gravity.CENTER);
        TextView sub=label("Выберите приложение для проверки версии",17,0xffb5c5ce);
        sub.setPadding(0,dp(4),0,dp(16)); root.addView(sub);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(false); scroll.setClipToPadding(false);
        list=new LinearLayout(this); list.setOrientation(1); scroll.addView(list);
        if (grid) sub.setGravity(Gravity.CENTER);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1)); setContentView(root);
    }
    private void populate() {
        list.removeAllViews();
        if (grid) { populateStore(); return; }
        for (AppCatalog.Entry e:AppCatalog.ALL) {
            PackageInfo p=AppCatalog.installed(this,e);
            LinearLayout row=addRow(e.name,e.description+"  ·  "+(p==null?"Не установлено":"Установлено "+p.versionName));
            row.setOnClickListener(v -> detail(e));
        }
    }
    private String category(AppCatalog.Entry e) {
        switch (e.pkg) {
            case "cc.alcopa.tv": case "com.vk.tv": case "ru.rutube.app":
            case "org.smarttube.stable": case "com.fgl27.twitch": case "com.example.tiktokxsleppify": return "Видеосервисы";
            case "org.videolan.vlc": case "org.courville.nova": case "org.xbmc.kodi": return "Медиаплееры";
            case "com.m3u.tv": return "IPTV";
            case "me.zhanghai.android.files": return "Файлы";
            case "com.limelight": case "com.valvesoftware.steamlink": return "Игры и трансляция";
            case "com.neilturner.aerialviews": case "com.klinker.android.dream": case "com.blackdream": return "Заставки";
            case "app.tiviate": case "app.opentv": case "nl.vanvrouwerff.iptv": return "IPTV";
            case "org.localsend.localsend_app": return "Передача файлов";
            default: return "Система и магазины";
        }
    }
    private void populateStore() {
        LinearLayout filters=new LinearLayout(this);
        list.addView(filters);
        String[] labels={"Все","Установленные","Обновления"};
        for(int i=0;i<labels.length;i++) {
            final int choice=i;
            Button b=new Button(this); b.setText((storeFilter==i?"✓  ":"")+labels[i]); b.setAllCaps(false);
            filters.addView(b,new LinearLayout.LayoutParams(0,-2,1));
            b.setOnClickListener(v->{storeFilter=choice; selected=-1; populate();
                if(choice==2) checkUpdates();});
        }
        if(storeFilter==2) {
            Button refresh=new Button(this); refresh.setText(checkingUpdates?"Проверяем…":"Проверить обновления");
            refresh.setEnabled(!checkingUpdates); list.addView(refresh); refresh.setOnClickListener(v->checkUpdates());
        }
        String[] groups={"Видеосервисы","Медиаплееры","IPTV","Игры и трансляция","Передача файлов","Файлы","Заставки","Система и магазины"};
        android.view.View current=null;
        for (String group:groups) {
            LinearLayout line=null;
            int count=0;
            for (int i=0;i<AppCatalog.ALL.length;i++) {
                AppCatalog.Entry e=AppCatalog.ALL[i];
                if (!category(e).equals(group)) continue;
                if(storeFilter==1 && AppCatalog.installed(this,e)==null) continue;
                if(storeFilter==2 && !availableUpdates.contains(e.pkg)) continue;
                if (count==0) {
                    TextView heading=label(group,22,Accent.EDGE[Prefs.accent()]);
                    heading.setPadding(dp(6),dp(15),0,dp(4)); heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
                    list.addView(heading);
                }
                if (count%4==0) {
                    line=new LinearLayout(this); line.setWeightSum(4);
                    list.addView(line,new LinearLayout.LayoutParams(-1,dp(132)));
                }
                final int index=i;
                LinearLayout tile=storeTile(e,false);
                tile.setOnFocusChangeListener((v,focus)->{ styleTile(v,focus); if(focus) selected=index; });
                tile.setOnClickListener(v->{ selected=index; detail(e); });
                addStoreTile(line,tile);
                if (selected==index) current=tile;
                count++;
                if (e.pkg.equals("org.localsend.localsend_app")) {
                    if (count%4==0) { line=new LinearLayout(this); line.setWeightSum(4); list.addView(line,new LinearLayout.LayoutParams(-1,dp(132))); }
                    LinearLayout phone=storeTile(e,true);
                    phone.setOnFocusChangeListener((v,focus)->styleTile(v,focus));
                    phone.setOnClickListener(v->showPhoneQr());
                    addStoreTile(line,phone); count++;
                }
            }
        }
        if (current!=null) current.requestFocus();
    }
    private void checkUpdates() {
        if(checkingUpdates) return;
        checkingUpdates=true; populate();
        IO.execute(()->{
            java.util.Set<String> found=new java.util.HashSet<>(); int failed=0;
            for(AppCatalog.Entry e:AppCatalog.ALL) {
                PackageInfo installed=AppCatalog.installed(this,e); if(installed==null) continue;
                try {AppCatalog.Release r=AppCatalog.check(e);
                    if(r.version!=null && AppCatalog.compare(r.version,installed.versionName)>0) found.add(e.pkg);
                } catch(Exception ex) {failed++;}
            }
            final int errors=failed;
            runOnUiThread(()->{checkingUpdates=false; availableUpdates.clear(); availableUpdates.addAll(found);
                if(!isFinishing() && !isDestroyed()) {populate();
                    Toast.makeText(this,errors==0?"Проверка завершена":"Не удалось проверить: "+errors,Toast.LENGTH_LONG).show();}
            });
        });
    }
    private void addStoreTile(LinearLayout line,LinearLayout tile) {
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        lp.setMargins(dp(5),dp(5),dp(5),dp(5)); line.addView(tile,lp);
    }
    private void styleTile(android.view.View v,boolean focus) {
        int a=Prefs.accent();
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                focus?new int[]{Accent.FILL[a],0xff182532}:new int[]{0xff253745,0xff18232e});
        g.setCornerRadius(dp(14)); if(focus) g.setStroke(dp(2),Accent.EDGE[a]); v.setBackground(g);
    }
    private LinearLayout storeTile(AppCatalog.Entry e,boolean phone) {
        LinearLayout tile=new LinearLayout(this); tile.setOrientation(1); tile.setGravity(Gravity.CENTER);
        tile.setFocusable(true); styleTile(tile,false);
        ImageView icon=new ImageView(this);
        try (java.io.InputStream in=getAssets().open("store-icons/"+e.pkg+".img")) {
            android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeStream(in);
            if (bitmap==null) throw new java.io.IOException();
            icon.setImageBitmap(bitmap);
        } catch (Exception ex) {
            try { icon.setImageDrawable(getPackageManager().getApplicationIcon(e.pkg)); }
            catch (Exception missing) { icon.setImageDrawable(new StoreIcon(e.name,e.pkg)); }
        }
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        TextView name=label(phone?"LocalSend · телефон":e.name,17,Color.WHITE);
        name.setSingleLine(); name.setGravity(Gravity.CENTER); name.setTypeface(Typeface.DEFAULT,Typeface.BOLD); tile.addView(name);
        TextView status=label(phone?"QR · Google Play":AppCatalog.installed(this,e)!=null?"Установлено":"Открыть",13,0xffb5c5ce);
        status.setGravity(Gravity.CENTER); tile.addView(status);
        return tile;
    }
    private void showPhoneQr() {
        boolean[][] modules=Qr.encode("https://play.google.com/store/apps/details?id=org.localsend.localsend_app");
        int n=modules.length, scale=8, side=(n+8)*scale;
        android.graphics.Bitmap bmp=android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888);
        bmp.eraseColor(Color.WHITE);
        for(int y=0;y<n;y++) for(int x=0;x<n;x++) if(modules[y][x])
            for(int dy=0;dy<scale;dy++) for(int dx=0;dx<scale;dx++)
                bmp.setPixel((x+4)*scale+dx,(y+4)*scale+dy,Color.BLACK);
        ImageView image=new ImageView(this); image.setImageBitmap(bmp);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout content=new LinearLayout(this); content.setGravity(Gravity.CENTER);
        content.addView(image,new LinearLayout.LayoutParams(dp(250),dp(250)));
        new AlertDialog.Builder(this).setTitle("LocalSend для Android")
            .setMessage("Отсканируйте QR-код камерой телефона, чтобы открыть Google Play.")
            .setView(content).setPositiveButton("Закрыть",null).show();
    }
    private LinearLayout addRow(String name,String description) {
        LinearLayout row=new LinearLayout(this); row.setOrientation(1); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20),dp(10),dp(20),dp(10)); row.setFocusable(true); row.setClickable(true);
        row.setBackground(box(false)); row.setOnFocusChangeListener((v,f)->row.setBackground(box(f)));
        TextView title=label(name,22,Color.WHITE); title.setTypeface(Typeface.DEFAULT,Typeface.BOLD); row.addView(title);
        row.addView(label(description,16,0xffb5c5ce));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=dp(8); list.addView(row,lp);
        return row;
    }
    private void detail(AppCatalog.Entry e) {
        if (e.kind.equals("sourceOnly")) {
            String repo=e.source.replace("https://api.github.com/repos/","https://github.com/").replace("/releases/latest","");
            new AlertDialog.Builder(this).setTitle(e.name)
                .setMessage("Готовый APK в официальных релизах отсутствует. Исходный код доступен на GitHub.")
                .setNegativeButton("Назад",null).setPositiveButton("Открыть GitHub",(d,w)->{
                    try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(repo))); }
                    catch (RuntimeException ex) { Toast.makeText(this,"Нет приложения для открытия ссылки",Toast.LENGTH_LONG).show(); }
                }).show();
            return;
        }
        if (e.kind.equals("store")) {
            new AlertDialog.Builder(this).setTitle(e.name)
                .setMessage("Официальная ТВ-версия распространяется через Google Play.")
                .setNegativeButton("Назад",null).setPositiveButton("Открыть магазин",(d,w)->{
                    try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+e.pkg))); }
                    catch (RuntimeException ex) { Toast.makeText(this,"Google Play недоступен",Toast.LENGTH_LONG).show(); }
                }).show();
            return;
        }
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(e.name).setMessage("Проверяем опубликованную версию…")
            .setNegativeButton("Назад",null).setPositiveButton("Проверить версию",null);
        if(AppCatalog.installed(this,e)!=null) builder.setNeutralButton("Открыть",(d,w)->{
            android.content.Intent launch=HomeApps.launchIntent(getPackageManager(),e.pkg);
            if(launch!=null) try {startActivity(launch);} catch(RuntimeException ignored) {}
            else Toast.makeText(this,"Нет экрана запуска",Toast.LENGTH_SHORT).show();
        });
        AlertDialog d=builder.create();
        d.show(); d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        check(e,d);
    }
    private void check(AppCatalog.Entry e,AlertDialog d) {
        d.setMessage("Проверяем опубликованную версию…");
        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        IO.execute(()->{
            try {
                AppCatalog.Release r=AppCatalog.check(e);
                runOnUiThread(()->{
                    if (!d.isShowing()) return;
                    PackageInfo p=AppCatalog.installed(this,e);
                    if (r.version==null && p!=null) {
                        d.setMessage("Установлено "+p.versionName+"\nВерсия источника доступна внутри APK. Проверка загрузит файл без установки.");
                        Button b=d.getButton(AlertDialog.BUTTON_POSITIVE); b.setText("Проверить APK"); b.setEnabled(true);
                        b.setOnClickListener(v->{ d.dismiss(); download(e,r,true); });
                        return;
                    }
                    boolean newer=p==null || AppCatalog.compare(r.version,p.versionName)>0;
                    d.setMessage((p==null?"Не установлено":"Установлено "+p.versionName)+(r.version==null?"":"\nОпубликовано "+r.version)+
                        (newer?"\nДоступна загрузка":"\nОбновление не требуется"));
                    Button b=d.getButton(AlertDialog.BUTTON_POSITIVE);
                    b.setText(newer?(p==null?"Скачать и установить":"Скачать обновление"):"Проверить версию");
                    b.setEnabled(true); b.setOnClickListener(v->{ if (newer) { d.dismiss(); download(e,r,false); } else check(e,d); });
                });
            } catch (Exception ex) {
                runOnUiThread(()->{
                    if (!d.isShowing()) return;
                    d.setMessage("Не удалось проверить версию. "+ex.getMessage());
                    Button b=d.getButton(AlertDialog.BUTTON_POSITIVE); b.setText("Повторить"); b.setEnabled(true);
                    b.setOnClickListener(v->check(e,d));
                });
            }
        });
    }
    private void download(AppCatalog.Entry e,AppCatalog.Release r,boolean verifyOnly) {
        if (downloading) return;
        downloading=true;
        AlertDialog progress=new AlertDialog.Builder(this).setTitle(e.name).setMessage("Скачиваем и проверяем APK…").setCancelable(false).show();
        IO.execute(()->{
            try {
                String version=AppCatalog.download(this,e,r);
                runOnUiThread(()->{
                    downloading=false; progress.dismiss(); pending=e; pendingRelease=r;
                    if (!isFinishing() && !isDestroyed()) {
                        if (verifyOnly) new AlertDialog.Builder(this).setTitle(e.name)
                            .setMessage("Доступна версия "+version+". Установить обновление?")
                            .setNegativeButton("Назад",null).setPositiveButton("Установить",(d,w)->install()).show();
                        else install();
                    }
                });
            } catch (Exception ex) {
                runOnUiThread(()->{
                    downloading=false; progress.dismiss();
                    if (ex instanceof AppCatalog.NoUpdate) {
                        if (!isFinishing() && !isDestroyed()) new AlertDialog.Builder(this)
                            .setTitle(e.name).setMessage("Установлена эта или более новая версия.")
                            .setPositiveButton("ОК",null).show();
                        return;
                    }
                    if (!isFinishing() && !isDestroyed()) new AlertDialog.Builder(this).setTitle(e.name)
                        .setMessage("Загрузка не выполнена. "+ex.getMessage()).setPositiveButton("ОК",null).show();
                });
            }
        });
    }
    private void install() {
        if (pending==null || !AppCatalog.file(this).isFile()) return;
        try {
            if (Build.VERSION.SDK_INT>=26 && !getPackageManager().canRequestPackageInstalls()) {
                waitingPermission=true;
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName()))); return;
            }
            Intent i=new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(ReleaseApkProvider.uri(),"application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); startActivity(i);
            pending=null; pendingRelease=null;
        } catch (RuntimeException ex) {
            new AlertDialog.Builder(this).setMessage("Системный установщик недоступен").setPositiveButton("ОК",null).show();
        }
    }
    @Override protected void onResume() {
        super.onResume();
        if (waitingPermission) {
            waitingPermission=false;
            if (Build.VERSION.SDK_INT<26 || getPackageManager().canRequestPackageInstalls()) install();
            else Toast.makeText(this,"Разрешите установку из WPTV",Toast.LENGTH_LONG).show();
        }
        if (list!=null && !downloading) populate();
    }
}
