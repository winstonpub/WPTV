package app.winstonpub.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.LinkedHashMap;

final class SaverChoices {
    final String[] labels, components;
    private SaverChoices(String[] l,String[] c) { labels=l; components=c; }
    static SaverChoices discover(Context c) {
        LinkedHashMap<String,String> found=new LinkedHashMap<>();
        found.put(HomeMode.DREAM,"WPTV");
        for (ResolveInfo r:c.getPackageManager().queryIntentServices(
                new Intent("android.service.dreams.DreamService"),0)) {
            if (r.serviceInfo==null || r.serviceInfo.packageName.equals(c.getPackageName())
                    || !r.serviceInfo.exported
                    || !"android.permission.BIND_DREAM_SERVICE".equals(r.serviceInfo.permission)) continue;
            // Android's diagnostic solid-color dream is not a user screensaver.
            if (r.serviceInfo.packageName.startsWith("com.android.")
                    && (r.serviceInfo.name.endsWith(".Colors") || r.serviceInfo.name.endsWith(".ColorsDreamService")
                    || "Colors".equalsIgnoreCase(r.loadLabel(c.getPackageManager()).toString()))) continue;
            String component=new ComponentName(r.serviceInfo.packageName,r.serviceInfo.name).flattenToString();
            found.put(component,r.loadLabel(c.getPackageManager()).toString());
        }
        return new SaverChoices(found.values().toArray(new String[0]),found.keySet().toArray(new String[0]));
    }
    int selected(Context c) {
        String active=Settings.Secure.getString(c.getContentResolver(),"screensaver_components");
        if(active!=null) for(int i=0;i<components.length;i++) {
            ComponentName name=ComponentName.unflattenFromString(components[i]);
            for(String part:active.split(",")) if(name!=null && name.equals(ComponentName.unflattenFromString(part.trim()))) return i;
        }
        return 0;
    }
    static boolean explicitlyChosen(Context c,String current) {
        String saved=c.getSharedPreferences("saver_choice",Context.MODE_PRIVATE).getString("component","");
        ComponentName wanted=ComponentName.unflattenFromString(saved);
        if(wanted==null || current==null) return false;
        for(String part:current.split(",")) if(wanted.equals(ComponentName.unflattenFromString(part.trim()))) return true;
        return false;
    }
    /** Open the selected dream's settings activity, or its app when no settings entry is exposed. */
    void openApp(Context c) {
        int index=selected(c);
        if (index == 0) return;
        ComponentName service=ComponentName.unflattenFromString(components[index]);
        if (service == null) return;
        android.content.pm.PackageManager pm=c.getPackageManager();
        try {
            android.content.pm.ServiceInfo info=pm.getServiceInfo(service,android.content.pm.PackageManager.GET_META_DATA);
            int xml=info.metaData == null ? 0 : info.metaData.getInt("android.service.dream",0);
            if (xml != 0) {
                try (android.content.res.XmlResourceParser parser=info.loadXmlMetaData(pm,"android.service.dream")) {
                    if (parser != null) {
                        int event;
                        while ((event=parser.next()) != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                            if (event != org.xmlpull.v1.XmlPullParser.START_TAG) continue;
                            String cls=parser.getAttributeValue("http://schemas.android.com/apk/res/android","settingsActivity");
                            if (cls != null && !cls.isEmpty()) {
                                ComponentName target=cls.contains("/") ? ComponentName.unflattenFromString(cls)
                                        : new ComponentName(service.getPackageName(),cls.startsWith(".") ? service.getPackageName()+cls : cls);
                                if (target != null && target.getPackageName().equals(service.getPackageName())) {
                                    c.startActivity(new Intent().setComponent(target));
                                    return;
                                }
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        Intent launch=HomeApps.launchIntent(pm,service.getPackageName());
        if (launch != null) {
            try { c.startActivity(launch); return; } catch (RuntimeException ignored) {}
        }
        android.widget.Toast.makeText(c,"Приложение заставки не предоставляет экран настроек.",android.widget.Toast.LENGTH_LONG).show();
    }
    /** Ask Android to run the selected DreamService as a temporary preview. */
    void preview(Context context) {
        Context c=context.getApplicationContext();
        ComponentName name=ComponentName.unflattenFromString(components[selected(c)]);
        if(name==null || !name.getPackageName().matches("[a-zA-Z0-9_.]+")
                || !name.getClassName().matches("[a-zA-Z0-9_.$]+")) return;
        new Thread(()->{
            try(Adb adb=Adb.connect(c,10000,null)) {
                String user=adb.shell("am get-current-user").trim();
                if(!user.matches("[0-9]+")) throw new Exception();
                // IDreamManager.testDream(int userId, ComponentName), Android 14.
                String result=adb.shell("service call dreams 6 i32 "+user+" i32 1 s16 '"
                        +name.getPackageName()+"' s16 '"+name.getClassName()+"'");
                if(!result.contains("00000000") || result.contains("Exception")) throw new Exception();
            } catch(Exception e) {
                new android.os.Handler(c.getMainLooper()).post(()->android.widget.Toast.makeText(c,
                        "Не удалось запустить предпросмотр заставки. Проверьте доступ ADB.",1).show());
            }
        }).start();
    }
    void select(Context context,int index) {
        if(index<0 || index>=components.length) return;
        Context c=context.getApplicationContext();
        String component=components[index];
        new Thread(()->{
            try(Adb adb=Adb.connect(c,10000,null)) {
                if(ComponentName.unflattenFromString(component)==null || !component.matches("[a-zA-Z0-9_.$/]+")) throw new Exception();
                adb.shell("settings put secure screensaver_components "+component);
                String actual=adb.shell("settings get secure screensaver_components").trim();
                ComponentName expected=ComponentName.unflattenFromString(component);
                if(!expected.equals(ComponentName.unflattenFromString(actual))) throw new Exception();
                c.getSharedPreferences("saver_choice",Context.MODE_PRIVATE).edit().putString("component",component).apply();
                android.os.Handler h=new android.os.Handler(c.getMainLooper());
                h.post(()->android.widget.Toast.makeText(c,"Заставка выбрана",0).show());
            } catch(Exception e) {
                new android.os.Handler(c.getMainLooper()).post(()->android.widget.Toast.makeText(c,
                    "Не удалось изменить системную заставку. Проверьте разрешение отладки ADB.",1).show());
            }
        }).start();
    }
}
