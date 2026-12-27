package app.winstonpub.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ButtonMapperActivity extends SettingsPageActivity {
    private boolean capturing;
    private String captured;
    private String captureLabel = "";
    private String pendingLabel = "";
    private String pendingId = "";
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private JSONObject maps;
    private static final String[] GESTURES = {"Одинарное нажатие", "Двойное нажатие", "Долгое нажатие"};
    private static final String[] FIELDS = {"single", "double", "long"};
    private static final String[] ACTIONS = {"Ничего", "Открыть приложение", "Домой", "Назад", "Недавние приложения",
            "Настройки Android", "Громче", "Тише", "Без звука", "Воспроизведение", "Пауза", "Следующий трек", "Предыдущий трек", "Действие WPTV"};
    private static final String[] IDS = {"none", "app", "home", "back", "recents", "settings", "up", "down", "mute", "start", "pause", "next", "previous", "wptv"};
    private static final String[] WPTV_NAMES = {"Предпросмотр заставки", "Приложения",
            "Открыть магазин WPTV", "Настройки главного экрана WPTV"};
    private static final String[] WPTV_IDS = {"wptv:saver", "wptv:apps", "wptv:store", "wptv:settings"};
    @Override public void onCreate(Bundle b) { super.onCreate(b); render(); }
    @Override protected void onResume() { super.onResume(); if (!capturing) render(); }
    @Override protected void onPause() {
        super.onPause();
        if (capturing) endCapture();
    }
    private boolean enabled() {
        android.view.accessibility.AccessibilityManager am = (android.view.accessibility.AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (am == null) return false;
        for (android.accessibilityservice.AccessibilityServiceInfo info : am.getEnabledAccessibilityServiceList(-1))
            if (info.getId().contains(getPackageName()) && info.getId().contains("RemoteKeyService")) return true;
        return false;
    }
    private boolean configured() {
        String services = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (services == null) return false;
        android.content.ComponentName target = new android.content.ComponentName(this, RemoteKeyService.class);
        for (String service : services.split(":")) {
            if (target.equals(android.content.ComponentName.unflattenFromString(service))) return true;
        }
        return false;
    }
    private void button(String text, Runnable click) { button(text,click,false); }
    private void button(String text,Runnable click,boolean opens) {
        TextView b=new TextView(this);
        b.setText(text);
        b.setTextSize(20); b.setTextColor(0xfff4f8fa);
        b.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        b.setPadding(dp(20),0,dp(20),0); settingsRow(b,text);
        if (text.equals("Кнопка приложения") || opens || text.startsWith("Открыть") || text.startsWith("Информация")) navigationArrow(b);
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams lp=menuParams();
        layout.addView(b,lp);
    }
    private int dp(int n) { return SettingsWidgets.dp(this,n); }
    private void section(String text) {
        TextView t=new TextView(this); t.setText(text); t.setTextSize(17);
        t.setTextColor(Accent.EDGE[Prefs.accent()]); t.setPadding(0,dp(18),0,dp(8)); layout.addView(t);
    }
    private void render() {
        maps=ButtonMap.read(this);
        settingsPage("Кнопки пульта","Назначение кнопок телевизионного пульта");
        setPagePreview(new SettingsIllustration(this,true));
        TextView status=new TextView(this);
        status.setText(enabled()?"Служба специальных возможностей включена"
                :configured()?"Разрешение сохранено, Android ещё не подключил службу"
                :"Служба специальных возможностей выключена в Android");
        status.setTextSize(17); status.setTextColor(0xffb5c5ce); status.setPadding(0,dp(6),0,dp(10)); layout.addView(status);
        if (!enabled()) {
            section("Доступ к пульту");
            button("Открыть специальные возможности", () -> openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            if (Build.VERSION.SDK_INT>=33) {
                TextView help=new TextView(this);
                help.setText("Если Android блокирует службу, откройте информацию о WPTV и разрешите ограниченные настройки, если пункт доступен.");
                help.setTextSize(16); help.setTextColor(0xffb5c5ce); layout.addView(help);
                button("Информация о WPTV",()->openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
            }
            button("Проверить состояние службы",this::render);
        }
        section("Добавить назначение");
        button("Кнопка приложения",this::chooseBrandedButton);
        button("Другая кнопка",()->capture(""));
        section("Назначенные кнопки");
        List<String> keys=new ArrayList<>(); maps.keys().forEachRemaining(keys::add); Collections.sort(keys);
        for(String id:keys) button(name(id)+" · "+summary(maps.optJSONObject(id)),()->edit(id),true);
        if(keys.isEmpty()) {
            TextView hint=new TextView(this); hint.setText("Пока нет назначений. Добавьте кнопку и нажмите её на пульте.");
            hint.setTextColor(0xffb5c5ce); hint.setTextSize(17); layout.addView(hint);
        } else button("Сбросить все назначения",()->new AlertDialog.Builder(this).setTitle("Сбросить назначения?")
                .setNegativeButton("Отмена",null).setPositiveButton("Сбросить",(d,w)->{ ButtonMap.save(this,new JSONObject()); render(); }).show());
        TextView note=new TextView(this);
        note.setText("Некоторые системные кнопки телевизор не передаёт приложениям.");
        note.setTextColor(0xffb5c5ce); note.setTextSize(15); note.setPadding(0,dp(16),0,0); layout.addView(note);
    }
    private void openSettings(Intent intent) {
        try { startActivity(intent); }
        catch (RuntimeException e) {
            Toast.makeText(this, "Откройте этот раздел в системных настройках телевизора", Toast.LENGTH_LONG).show();
        }
    }
    private String name(String id) {
        JSONObject entry = maps == null ? null : maps.optJSONObject(id);
        String label = entry == null ? "" : entry.optString("label", "");
        if (label.isEmpty() && id.equals(pendingId)) label = pendingLabel;
        if (!label.isEmpty()) return label;
        try {
            String[] parts = id.split(":"); return ButtonMap.keyName(Integer.parseInt(parts[0])) + "  ·  " + id;
        } catch (Exception e) { return id; }
    }
    private void chooseBrandedButton() {
        String[] labels = {"Netflix", "Prime Video", "YouTube", "Disney+", "Кинопоиск", "VK Видео", "Okko", "Wink", "IVI", "Другая кнопка приложения"};
        WptvDialog.choose(this,"Как подписана кнопка пульта",labels,-1,index->capture(labels[index]));
    }

    private void capture(String label) {
        if (!enabled()) {
            Toast.makeText(this, "Сначала включите специальные возможности WPTV", Toast.LENGTH_LONG).show();
            return;
        }
        captureLabel = label;
        capturing = true; captured = null; ButtonMap.capture(this, true);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(android.view.Gravity.CENTER);
        panel.setBackground(SettingsWidgets.background());
        panel.setPadding(dp(40),dp(40),dp(40),dp(40));
        TextView title=new TextView(this);
        title.setText("Кнопки пульта");
        title.setTextColor(Accent.EDGE[Prefs.accent()]);
        title.setTextSize(20); panel.addView(title);
        TextView prompt=new TextView(this);
        prompt.setTextSize(28); prompt.setTextColor(0xfff4f8fa);
        prompt.setGravity(android.view.Gravity.CENTER);
        prompt.setPadding(dp(30),dp(26),dp(30),dp(26));
        prompt.setBackground(SettingsWidgets.card(this,false));
        prompt.setText(label.isEmpty()?"Нажмите кнопку пульта":"Нажмите кнопку "+label);
        panel.addView(prompt);
        TextView hint=new TextView(this);
        hint.setText("Назад — отменить захват"); hint.setTextColor(0xffb5c5ce);
        hint.setTextSize(18); hint.setPadding(0,dp(16),0,0); panel.addView(hint);
        setContentView(panel);
        handler.post(pollCaptured);
    }
    private final Runnable pollCaptured = new Runnable() {
        @Override public void run() {
            if (!capturing) return;
            String id = ButtonMap.captured(ButtonMapperActivity.this);
            if (id != null) finishCapture(id);
            else handler.postDelayed(this, 100);
        }
    };
    private void finishCapture(String id) {
        pendingId = id;
        pendingLabel = captureLabel;
        endCapture();
        render();
        edit(id);
    }
    private void endCapture() {
        capturing = false; captured = null;
        handler.removeCallbacks(pollCaptured);
        ButtonMap.capture(this, false);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (!capturing) return super.dispatchKeyEvent(e);
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) { endCapture(); render(); return true; }
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) captured = ButtonMap.id(e);
        if (e.getAction() == KeyEvent.ACTION_UP && captured != null) {
            String id = captured;
            finishCapture(id);
        }
        return true;
    }
    private void edit(String id) {
        JSONObject item = maps.optJSONObject(id);
        String[] choices = new String[5];
        for (int i = 0; i < 3; i++) choices[i] = GESTURES[i] + " — " + actionName(item == null ? "" : item.optString(FIELDS[i], ""));
        choices[3] = "Переименовать";
        choices[4] = "Удалить назначение";
        new AlertDialog.Builder(this).setTitle(name(id)).setItems(choices, (d, at) -> {
            if (at == 4) { maps.remove(id); ButtonMap.save(this, maps); render(); return; }
            if (at == 3) { rename(id); return; }
            chooseAction(id, at);
        }).setNegativeButton("Готово", (d,w) -> render()).show();
    }
    private String summary(JSONObject item) {
        if(item==null) return "Не назначено";
        java.util.ArrayList<String> actions=new java.util.ArrayList<>();
        for(int i=0;i<FIELDS.length;i++) {
            String value=item.optString(FIELDS[i],"");
            if(!value.isEmpty() && !value.equals("none"))
                actions.add((i==0?"1×":i==1?"2×":"Удержание")+": "+actionName(value));
        }
        return actions.isEmpty()?"Не назначено":android.text.TextUtils.join(" · ",actions);
    }
    private void rename(String id) {
        EditText field=new EditText(this);
        field.setSingleLine(); field.setHint("Название кнопки"); field.setText(name(id));
        field.selectAll();
        new AlertDialog.Builder(this).setTitle("Переименовать кнопку").setView(field)
            .setNegativeButton("Отмена",(d,w)->edit(id)).setPositiveButton("Сохранить",(d,w)->{
                String label=field.getText().toString().trim();
                if(!label.isEmpty()) try {
                    JSONObject item=maps.optJSONObject(id);
                    if(item!=null) {item.put("label",label.substring(0,Math.min(64,label.length()))); ButtonMap.save(this,maps);}
                    if(id.equals(pendingId)) {pendingId=""; pendingLabel="";}
                } catch(Exception e) {Toast.makeText(this,"Не удалось сохранить",Toast.LENGTH_SHORT).show();}
                render(); edit(id);
            }).show();
    }
    private String actionName(String action) {
        if(action.startsWith("shortcut:")) return "Приложения";
        for(int i=0;i<WPTV_IDS.length;i++) if(WPTV_IDS[i].equals(action)) return WPTV_NAMES[i];
        if(action.equals("play")) return "Воспроизведение / пауза";
        if (action.startsWith("app:")) {
            return applicationName(action.substring(4));
        }
        for (int i=0;i<IDS.length;i++) if (IDS[i].equals(action)) return ACTIONS[i];
        return "Ничего";
    }
    private String applicationName(String pkg) {
        try {return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}
        catch(Exception e) {return pkg;}
    }
    private void chooseAction(String id, int field) {
        new AlertDialog.Builder(this).setTitle(GESTURES[field]).setItems(ACTIONS, (d, at) -> {
            if (IDS[at].equals("app")) chooseApp(id, field);
            else if (IDS[at].equals("wptv")) chooseWptv(id,field);
            else save(id, field, IDS[at]);
        }).setNegativeButton("Назад", (d,w) -> edit(id)).show();
    }
    private void chooseWptv(String id,int field) {
        new AlertDialog.Builder(this).setTitle("Действие WPTV").setItems(WPTV_NAMES,(d,at)->{
            save(id,field,WPTV_IDS[at]);
        }).setNegativeButton("Назад",(d,w)->chooseAction(id,field)).show();
    }
    private void chooseApp(String id, int field) {
        List<String[]> apps = HomeApps.launchable(this);
        Collections.sort(apps, (a,b) -> a[1].compareToIgnoreCase(b[1]));
        String[] labels = new String[apps.size()];
        for (int i=0;i<apps.size();i++) labels[i] = apps.get(i)[1];
        new AlertDialog.Builder(this).setTitle("Выберите приложение").setItems(labels, (d, at) -> save(id, field, "app:" + apps.get(at)[0]))
                .setNegativeButton("Назад", (d,w) -> chooseAction(id, field)).show();
    }
    private void save(String id, int field, String action) {
        try {
            JSONObject item = maps.optJSONObject(id);
            if (item == null) item = new JSONObject();
            if (id.equals(pendingId) && !pendingLabel.isEmpty()) item.put("label", pendingLabel);
            item.put(FIELDS[field], action.equals("none")?"":action);
            // An empty mapping leaves the button to Android.
            if (item.optString("single").isEmpty() && item.optString("double").isEmpty() && item.optString("long").isEmpty()) maps.remove(id);
            else maps.put(id, item);
            ButtonMap.save(this, maps);
        } catch (Exception e) { Toast.makeText(this, "Не удалось сохранить", Toast.LENGTH_SHORT).show(); }
        render();
        edit(id);
    }
}
