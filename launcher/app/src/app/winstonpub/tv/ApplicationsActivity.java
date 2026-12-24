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
public final class ApplicationsActivity extends SettingsPageActivity {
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
    private TextView label(String s,int size,int color) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(0,px(size)); t.setTextColor(color);
        t.setTypeface(Ui.medium); return t;
    }
    private ImageView previewIcon;
    private TextView previewName,previewDescription,previewStatus;
    private final java.util.Map<String,android.graphics.Bitmap> icons=new java.util.HashMap<>();
    private android.graphics.drawable.Drawable appIcon(AppCatalog.Entry e){
        android.graphics.Bitmap bitmap=icons.get(e.pkg);
        if(bitmap==null){
            try(java.io.InputStream in=getAssets().open("store-icons/"+e.pkg+".img")){
                bitmap=android.graphics.BitmapFactory.decodeStream(in);
                if(bitmap!=null)icons.put(e.pkg,bitmap);
            }catch(Exception ignored){}
        }
        if(bitmap!=null)return new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
        try{return getPackageManager().getApplicationIcon(e.pkg);}
        catch(Exception missing){return new StoreIcon(e.name,e.pkg);}
    }
    private void preview(AppCatalog.Entry e,boolean phone){
        if(e==null || previewIcon==null || grid)return;
        previewIcon.setImageDrawable(appIcon(e));
        previewName.setText(phone?"LocalSend · телефон":e.name);
        previewDescription.setText(phone?"Версия для телефона в Google Play":e.description);
        PackageInfo installed=AppCatalog.installed(this,e);
        previewStatus.setText(category(e)+"  ·  "+(phone?"QR-код":installed==null?"Не установлено":"Установлено "+installed.versionName));
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        grid=getIntent().getBooleanExtra("storeGrid",false);
        if(grid){
            Ui.init(this);
            LinearLayout root=new LinearLayout(this);root.setOrientation(1);
            root.setBackground(SettingsWidgets.background());
            root.setPadding(px(56),px(28),px(56),px(20));
            TextView title=label("Магазин приложений WPTV",36,Color.WHITE);
            title.setTypeface(Ui.displaySemibold);
            title.setPadding(0,0,0,px(14));root.addView(title);
            ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
            layout=new LinearLayout(this);layout.setOrientation(1);
            layout.setClipToPadding(false);scroll.addView(layout);
            root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            setContentView(root);list=layout;return;
        }
        settingsPage("Приложения","Выберите приложение");
        pinPreviewCaption();
        side.removeAllViews();
        previewIcon=new ImageView(this);
        previewIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        side.addView(previewIcon,new LinearLayout.LayoutParams(px(150),px(150)));
        previewName=label(grid?"Магазин WPTV":"Приложения",36,Color.WHITE);
        previewName.setTypeface(Ui.displaySemibold);previewName.setGravity(Gravity.CENTER);
        previewName.setPadding(0,px(22),0,px(8));side.addView(previewName);
        previewDescription=label("Выберите приложение",26,0xffb5c5ce);
        previewDescription.setGravity(Gravity.CENTER);side.addView(previewDescription);
        previewStatus=label("",22,0xff88939e);previewStatus.setGravity(Gravity.CENTER);
        previewStatus.setPadding(0,px(12),0,0);side.addView(previewStatus);
        previewIcon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        list=layout;
    }
    private void populate() {
        list.removeAllViews();
        if (grid) { populateStore(); return; }
        for (AppCatalog.Entry e:AppCatalog.ALL) {
            PackageInfo p=AppCatalog.installed(this,e);
            LinearLayout row=addRow(e.name,e.description+"  ·  "+(p==null?"Не установлено":"Установлено "+p.versionName));
            row.setOnFocusChangeListener((v,f)->{styleTile(row,f);if(f)preview(e,false);});
            row.setOnClickListener(v -> detail(e));
        }
    }
    private String category(AppCatalog.Entry e) {
        switch (e.pkg) {
            case "io.github.romanvht.byedpi": return "VPN";
            case "ru.vk.store.tv": return "Магазины";
            case "cc.alcopa.tv": case "com.vk.tv": case "ru.rutube.app":
            case "org.smarttube.stable": case "com.fgl27.twitch": case "com.example.tiktokxsleppify": return "Видеосервисы";
            case "org.videolan.vlc": case "org.courville.nova": case "org.xbmc.kodi": return "Медиаплееры";
            case "com.m3u.tv": return "IPTV";
            case "me.zhanghai.android.files": return "Файлы";
            case "com.limelight": case "com.valvesoftware.steamlink": return "Игры и трансляция";
            case "com.neilturner.aerialviews": case "com.klinker.android.dream": case "com.blackdream": return "Заставки";
            case "app.tiviate": case "app.opentv": case "nl.vanvrouwerff.iptv": return "IPTV";
            case "org.localsend.localsend_app": return "Передача файлов";
            default: return "Система";
        }
    }
    private void populateStore() {
        LinearLayout filters=new LinearLayout(this);
        list.addView(filters,new LinearLayout.LayoutParams(-1,px(62)));
        String[] labels={"Все","Установленные","Обновления"};
        for(int i=0;i<labels.length;i++) {
            final int choice=i;
            TextView b=label((storeFilter==i?"✓  ":"")+labels[i],26,storeFilter==i?Accent.EDGE[Prefs.accent()]:Color.WHITE);
            b.setGravity(Gravity.CENTER);b.setSingleLine();b.setFocusable(true);
            b.setBackground(SettingsWidgets.menuRow(this,false));
            b.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(this,f)));
            filters.addView(b,new LinearLayout.LayoutParams(0,-1,1));
            b.setOnClickListener(v->{storeFilter=choice; selected=-1; populate();
                if(choice==2) checkUpdates();});
        }
        if(storeFilter==2) {
            TextView refresh=label(checkingUpdates?"Проверяем…":"Проверить обновления",26,Color.WHITE);
            refresh.setGravity(Gravity.CENTER_VERTICAL);settingsRow(refresh,null);
            refresh.setEnabled(!checkingUpdates); list.addView(refresh,menuParams());
            refresh.setOnClickListener(v->checkUpdates());
        }
        String[] groups={"Видеосервисы","Медиаплееры","IPTV","Игры и трансляция","Передача файлов","Файлы","Файловые менеджеры","Заставки","VPN","Магазины","Система"};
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
                    TextView heading=label(group,24,0xff9fb5c5);
                    heading.setPadding(px(30),px(18),0,px(4)); heading.setTypeface(Ui.displaySemibold);
                    list.addView(heading);
                }
                if (count%3==0) {
                    line=new LinearLayout(this); line.setWeightSum(3);
                    list.addView(line,new LinearLayout.LayoutParams(-1,px(130)));
                }
                final int index=i;
                LinearLayout tile=storeTile(e,false);
                tile.setOnFocusChangeListener((v,focus)->{ styleTile(v,focus); if(focus) {selected=index;preview(e,false);} });
                tile.setOnClickListener(v->{ selected=index; detail(e); });
                addStoreTile(line,tile);
                if (selected==index) current=tile;
                count++;
                if (e.pkg.equals("org.localsend.localsend_app")) {
                    if (count%3==0) { line=new LinearLayout(this); line.setWeightSum(3); list.addView(line,new LinearLayout.LayoutParams(-1,px(130))); }
                    LinearLayout phone=storeTile(e,true);
                    phone.setOnFocusChangeListener((v,focus)->{styleTile(v,focus);if(focus)preview(e,true);});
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
        if(grid){
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    focus?new int[]{Accent.FILL[Prefs.accent()],0xff20313d}:new int[]{0xff263c49,0xff17232f});
            bg.setCornerRadius(px(18));
            bg.setStroke(Math.max(1,px(2)),focus?Accent.EDGE[Prefs.accent()]:0xff344a58);
            v.setBackground(bg);
        }else v.setBackground(SettingsWidgets.menuRow(this,focus));
    }
    private LinearLayout storeTile(AppCatalog.Entry e,boolean phone) {
        LinearLayout tile=new LinearLayout(this);tile.setOrientation(0);tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(px(18),0,px(14),0);
        tile.setFocusable(true);styleTile(tile,false);
        ImageView icon=new ImageView(this);
        icon.setImageDrawable(appIcon(e));icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams image=new LinearLayout.LayoutParams(px(72),px(72));
        image.rightMargin=px(16);tile.addView(icon,image);
        LinearLayout text=new LinearLayout(this);text.setOrientation(1);
        tile.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        TextView name=label(phone?"LocalSend · телефон":e.name,27,Color.WHITE);
        name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTypeface(Ui.displaySemibold);text.addView(name);
        TextView status=label(phone?"QR · Google Play":AppCatalog.installed(this,e)!=null?"Установлено":category(e),20,0xffb5c5ce);
        status.setSingleLine();status.setEllipsize(android.text.TextUtils.TruncateAt.END);text.addView(status);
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
        android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        int width=Math.round(getResources().getDisplayMetrics().widthPixels*.90f);
        int qrSize=Math.round(width*.27f);
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(px(42),px(38),px(42),px(38));
        GradientDrawable background=new GradientDrawable();background.setColor(0xff202c37);
        background.setCornerRadius(px(32));background.setStroke(Math.max(1,px(2)),0xff364d5a);
        content.setBackground(background);
        ImageView image=new ImageView(this);image.setImageBitmap(bmp);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams qrParams=new LinearLayout.LayoutParams(qrSize,qrSize);
        qrParams.rightMargin=px(58);content.addView(image,qrParams);
        LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);
        content.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        TextView eyebrow=label("QR-КОД",24,Accent.EDGE[Prefs.accent()]);
        eyebrow.setTypeface(Ui.displaySemibold);info.addView(eyebrow);
        TextView title=label("LocalSend для телефона",38,Color.WHITE);
        title.setTypeface(Ui.displaySemibold);title.setPadding(0,px(20),0,px(16));info.addView(title);
        TextView instructions=label("Отсканируйте QR-код камерой телефона, чтобы открыть страницу приложения.",28,0xffd0dbe2);
        info.addView(instructions);
        TextView source=label("Google Play  ·  Android",24,0xffa5b6c2);
        source.setPadding(0,px(20),0,0);info.addView(source);
        content.setFocusableInTouchMode(true);
        dialog.setContentView(content);dialog.setCancelable(true);
        android.view.Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.55f);
            window.setLayout(width,android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        if(window!=null)window.setLayout(width,android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    private LinearLayout addRow(String name,String description) {
        LinearLayout row=new LinearLayout(this);row.setOrientation(1);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);row.setClickable(true);styleTile(row,false);
        row.setPadding(px(30),0,px(20),0);
        row.setOnFocusChangeListener((v,f)->styleTile(row,f));
        row.addView(label(name,28,Color.WHITE));
        row.addView(label(description,20,0xffb5c5ce));
        list.addView(row,new LinearLayout.LayoutParams(-1,px(86)));
        return row;
    }
    private final class StoreDialogBuilder extends AlertDialog.Builder {
        StoreDialogBuilder(){super(ApplicationsActivity.this,android.R.style.Theme_Material_Dialog_Alert);}
        @Override public AlertDialog show(){AlertDialog d=super.show();styleDialog(d);return d;}
    }
    private void styleDialog(AlertDialog d){
        android.view.Window window=d.getWindow();
        if(window!=null){
            GradientDrawable bg=new GradientDrawable();bg.setColor(0xff19242f);
            bg.setCornerRadius(px(18));bg.setStroke(Math.max(1,px(2)),0xff334b59);
            window.setBackgroundDrawable(bg);
        }
        for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
            Button b=d.getButton(which);
            if(b!=null){b.setAllCaps(false);b.setTextColor(Accent.EDGE[Prefs.accent()]);
                b.setBackground(SettingsWidgets.menuRow(this,b.hasFocus()));
                b.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(this,f)));}
        }
    }
    private AlertDialog showDialog(AlertDialog.Builder builder){
        AlertDialog d=builder.show();styleDialog(d);return d;
    }
    private void detail(AppCatalog.Entry e) {
        if (e.kind.equals("website")) {
            new StoreDialogBuilder().setTitle(e.name)
                .setMessage("Открыть страницу загрузки приложения?")
                .setNegativeButton("Назад",null).setPositiveButton("Открыть",(d,w)->{
                    try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(e.source))); }
                    catch (RuntimeException ex) { Toast.makeText(this,"Нет приложения для открытия ссылки",Toast.LENGTH_LONG).show(); }
                }).show();
            return;
        }
        if (e.kind.equals("sourceOnly")) {
            String repo=e.source.replace("https://api.github.com/repos/","https://github.com/").replace("/releases/latest","");
            new StoreDialogBuilder().setTitle(e.name)
                .setMessage("Готовый APK в официальных релизах отсутствует. Исходный код доступен на GitHub.")
                .setNegativeButton("Назад",null).setPositiveButton("Открыть GitHub",(d,w)->{
                    try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(repo))); }
                    catch (RuntimeException ex) { Toast.makeText(this,"Нет приложения для открытия ссылки",Toast.LENGTH_LONG).show(); }
                }).show();
            return;
        }
        if (e.kind.equals("rustoreLink")) {
            new StoreDialogBuilder().setTitle(e.name)
                .setMessage("Официальная мобильная версия в RuStore. Управление пультом требует проверки.")
                .setNegativeButton("Назад",null).setPositiveButton("Открыть RuStore",(d,w)->{
                    try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(e.source))); }
                    catch (RuntimeException ex) { Toast.makeText(this,"Нет приложения для открытия ссылки",Toast.LENGTH_LONG).show(); }
                }).show();
            return;
        }
        if (e.kind.equals("store")) {
            new StoreDialogBuilder().setTitle(e.name)
                .setMessage("Официальная ТВ-версия распространяется через Google Play.")
                .setNegativeButton("Назад",null).setPositiveButton("Открыть магазин",(d,w)->{
                    try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+e.pkg))); }
                    catch (RuntimeException ex) { Toast.makeText(this,"Google Play недоступен",Toast.LENGTH_LONG).show(); }
                }).show();
            return;
        }
        AlertDialog.Builder builder=new StoreDialogBuilder().setTitle(e.name).setMessage("Проверяем опубликованную версию…")
            .setNegativeButton("Назад",null).setPositiveButton("Проверить версию",null);
        if(AppCatalog.installed(this,e)!=null) builder.setNeutralButton("Открыть",(d,w)->{
            android.content.Intent launch=HomeApps.launchIntent(getPackageManager(),e.pkg);
            if(launch!=null) try {startActivity(launch);} catch(RuntimeException ignored) {}
            else Toast.makeText(this,"Нет экрана запуска",Toast.LENGTH_SHORT).show();
        });
        AlertDialog d=builder.create();
        d.show(); styleDialog(d); d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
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
        AlertDialog progress=new StoreDialogBuilder().setTitle(e.name).setMessage("Скачиваем и проверяем APK…").setCancelable(false).show();
        IO.execute(()->{
            try {
                String version=AppCatalog.download(this,e,r);
                runOnUiThread(()->{
                    downloading=false; progress.dismiss(); pending=e; pendingRelease=r;
                    if (!isFinishing() && !isDestroyed()) {
                        if (verifyOnly) new StoreDialogBuilder().setTitle(e.name)
                            .setMessage("Доступна версия "+version+". Установить обновление?")
                            .setNegativeButton("Назад",null).setPositiveButton("Установить",(d,w)->install()).show();
                        else install();
                    }
                });
            } catch (Exception ex) {
                runOnUiThread(()->{
                    downloading=false; progress.dismiss();
                    if (ex instanceof AppCatalog.NoUpdate) {
                        if (!isFinishing() && !isDestroyed()) new StoreDialogBuilder()
                            .setTitle(e.name).setMessage("Установлена эта или более новая версия.")
                            .setPositiveButton("ОК",null).show();
                        return;
                    }
                    if (!isFinishing() && !isDestroyed()) new StoreDialogBuilder().setTitle(e.name)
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
            new StoreDialogBuilder().setMessage("Системный установщик недоступен").setPositiveButton("ОК",null).show();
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
