package app.winstonpub.tv;

import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

/** Explicit, one-time setup for the permissions used by WPTV. */
public final class PermissionsActivity extends SettingsPageActivity {
    private static final String PKG="app.winstonpub.tv";
    private static final String KEYS=PKG+"/"+PKG+".RemoteKeyService";
    private static final String LISTENER=PKG+"/"+PKG+".NowPlaying";
    private boolean busy;
    private boolean reportAfterBluetooth;
    private String setupError;

    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        settingsPage("Разрешения WPTV","Настройка доступа к функциям лаунчера");
        render();
    }

    @Override protected void onResume() { super.onResume(); if(layout!=null) render(); }

    private boolean keysAllowed() {
        String s=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if(s==null) return false;
        ComponentName target=new ComponentName(this,RemoteKeyService.class);
        boolean listed=false;
        for(String item:s.split(":")) if(target.equals(ComponentName.unflattenFromString(item))) listed=true;
        if(!listed) return false;
        android.view.accessibility.AccessibilityManager manager=getSystemService(android.view.accessibility.AccessibilityManager.class);
        if(manager==null) return false;
        for(android.accessibilityservice.AccessibilityServiceInfo info:manager.getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            android.content.pm.ServiceInfo service=info.getResolveInfo().serviceInfo;
            if(target.equals(new ComponentName(service.packageName,service.name))) return true;
        }
        return false;
    }
    private boolean bluetooth() {
        return Build.VERSION.SDK_INT<31 || checkSelfPermission("android.permission.BLUETOOTH_CONNECT")==PackageManager.PERMISSION_GRANTED;
    }
    private boolean watch() { return WatchNext.allowed(this); }
    private boolean install() { return getPackageManager().canRequestPackageInstalls(); }
    private void row(String name,boolean allowed,Runnable action) {
        TextView item=new TextView(this);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setText(name+(allowed?" · Разрешено":" · Требует настройки"));
        settingsRow(item,name);
        layout.addView(item,menuParams());
        item.setOnClickListener(v->action.run());
    }
    private void render() {
        layout.removeAllViews();
        TextView setup=new TextView(this);
        setup.setGravity(Gravity.CENTER_VERTICAL);
        setup.setText(busy?"Настройка…":"Настроить разрешения");
        settingsRow(setup,"Настроить доступы WPTV через подключённую отладку");
        layout.addView(setup,menuParams());
        setup.setOnClickListener(v->{if(!busy) confirmSetup();});
        row("Кнопки пульта",keysAllowed(),()->open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        row("Поверх других приложений",Settings.canDrawOverlays(this),()->open(
            new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+PKG))));
        row("Доступ к уведомлениям",NowPlaying.allowed(this),()->open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        row("Продолжить просмотр",watch(),()->{
            if(!watch()) requestPermissions(new String[]{WatchNext.PERMISSION},2);
        });
        row("Bluetooth-аудио",bluetooth(),()->requestBluetooth());
        row("Установка обновлений",install(),()->open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+PKG))));
    }
    private void open(Intent intent) {
        try {startActivity(intent);} catch(RuntimeException e) {
            Toast.makeText(this,"Этот экран недоступен на телевизоре",Toast.LENGTH_LONG).show();
        }
    }
    private void requestBluetooth() {
        if(!bluetooth() && Build.VERSION.SDK_INT>=31)
            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"},1);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        render();
        if(reportAfterBluetooth) {reportAfterBluetooth=false; report();}
    }
    private void confirmSetup() {
        new AlertDialog.Builder(this).setTitle("Настроить разрешения WPTV?")
            .setMessage("WPTV попробует через отладку телевизора включить кнопки пульта, доступ к уведомлениям и показ поверх приложений, разрешить установку обновлений и чтение списка просмотров. Bluetooth запрашивается у Android отдельно. Доступ к уведомлениям позволяет читать уведомления и медиасессии. Другие приложения останутся без изменений.")
            .setNegativeButton("Отмена",null).setPositiveButton("Настроить",(d,w)->{
                busy=true; render();
                new Thread(this::setup,"wptv-permissions").start();
            }).show();
    }
    private void setup() {
        String error=null;
        try(Adb adb=Adb.connect(getApplicationContext(),60000,()->runOnUiThread(()->
            Toast.makeText(this,"Подтвердите отладку на телевизоре",Toast.LENGTH_LONG).show()))) {
            adb.shell("appops set "+PKG+" ACCESS_RESTRICTED_SETTINGS allow");
            adb.shell("appops set "+PKG+" SYSTEM_ALERT_WINDOW allow");
            adb.shell("appops set "+PKG+" REQUEST_INSTALL_PACKAGES allow");
            adb.shell("pm grant "+PKG+" "+WatchNext.PERMISSION);
            adb.shell("cmd notification allow_listener "+LISTENER);
            // Preserve all previously enabled accessibility services.
            String existing=adb.shell("settings get secure enabled_accessibility_services").trim();
            if(existing.equals("null")) existing="";
            if(!existing.isEmpty() && !existing.matches("[A-Za-z0-9_.$/]+(:[A-Za-z0-9_.$/]+)*"))
                throw new java.io.IOException("Не удалось прочитать список служб");
            boolean present=false;
            ComponentName target=new ComponentName(this,RemoteKeyService.class);
            for(String item:existing.split(":"))
                if(target.equals(ComponentName.unflattenFromString(item))) present=true;
            if(!present) {
                String merged=existing.isEmpty()?KEYS:existing+":"+KEYS;
                adb.shell("settings put secure enabled_accessibility_services '"+merged+"'");
            }
            adb.shell("settings put secure accessibility_enabled 1");
        } catch(Exception e) {error=e.getMessage();}
        final String failure=error;
        runOnUiThread(()->{
            if(isFinishing() || isDestroyed()) return;
            busy=false; setupError=failure; render();
            if(!bluetooth()) {reportAfterBluetooth=true; requestBluetooth();}
            else report();
        });
    }
    private void report() {
        new android.os.Handler(getMainLooper()).postDelayed(()->{
            if(isFinishing() || isDestroyed()) return;
            render();
            java.util.ArrayList<String> missing=new java.util.ArrayList<>();
            if(!keysAllowed()) missing.add("Кнопки пульта");
            if(!Settings.canDrawOverlays(this)) missing.add("Показ поверх приложений");
            if(!NowPlaying.allowed(this)) missing.add("Доступ к уведомлениям");
            if(!watch()) missing.add("Продолжить просмотр");
            if(!bluetooth()) missing.add("Bluetooth-аудио");
            if(!install()) missing.add("Установка обновлений");
            String message=missing.isEmpty()?"Все перечисленные доступы включены."
                :"Осталось настроить вручную в списке:\n"+android.text.TextUtils.join("\n",missing);
            if(setupError!=null) message+="\n\n"+setupError;
            new AlertDialog.Builder(this).setTitle("Результат настройки").setMessage(message)
                .setPositiveButton("Понятно",null).show();
        },1200);
    }
}
