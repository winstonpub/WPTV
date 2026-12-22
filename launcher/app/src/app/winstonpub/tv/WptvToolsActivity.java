package app.winstonpub.tv;
import android.app.*;
import android.content.*;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.text.*;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;

/** Central launcher tools, reachable from Settings. */
public final class WptvToolsActivity extends TvPanelActivity {
    private String page="tools", query="";
    private LinearLayout results;
    private void go(String p) { page=p; show(); }
    @Override public void onCreate(Bundle b) { super.onCreate(b); show(); }
    private void show() {
        results=null;
        if(page.equals("tools")) {
            panel("Инструменты WPTV","Поиск, профили и обслуживание");
            button("Поиск по WPTV",()->{ query=""; go("search"); });
            button("Семейные профили · "+FamilyProfiles.active(this),()->go("profiles"));
            button("Простой интерфейс · "+(WptvTools.simple(this)?"Вкл":"Выкл"),()->{
                WptvTools.setSimple(this,!WptvTools.simple(this)); go("tools");
            });
            button("Расход ресурсов",()->go("resources"));
            button("Проверить обновления",()->ReleaseUpdater.check(this,true));
            button("Состояние WPTV",()->go("status"));
            button("Резервная копия",()->go("backup"));
            button("Магазин приложений WPTV",()->startActivity(new Intent(this,ApplicationsActivity.class).putExtra("storeGrid",true)));
            button("Компаньон и телефоны",()->startActivity(new Intent(this,CompanionReceiverActivity.class)));
            button("Настройки лаунчера",()->startActivity(new Intent(this,SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SETTINGS,true)));
            backButton();
        } else if(page.equals("profiles")) {
            panel("Семейные профили","Каждый профиль хранит свои поддерживаемые настройки и избранное.");
            FamilyProfiles.save(this);
            JSONObject all=FamilyProfiles.all(this);
            Iterator<String> names=all.keys();
            while(names.hasNext()) {
                String name=names.next();
                button((name.equals(FamilyProfiles.active(this))?"✓  ":"")+name,()->{
                    if(name.equals(FamilyProfiles.active(this))) return;
                    new AlertDialog.Builder(this).setTitle(name).setMessage("Переключить профиль?")
                        .setPositiveButton("Переключить",(d,w)->{FamilyProfiles.select(this,name); show();})
                        .setNegativeButton("Отмена",null).show();
                });
            }
            button("Создать профиль из текущего",()->{
                EditText e=new EditText(this); e.setSingleLine(); e.setHint("Имя профиля");
                new AlertDialog.Builder(this).setTitle("Новый профиль").setView(e)
                    .setPositiveButton("Создать",(d,w)->{if(!FamilyProfiles.create(this,e.getText().toString()))
                        Toast.makeText(this,"Имя пустое или уже используется",0).show(); show();})
                    .setNegativeButton("Отмена",null).show();
            });
            button("Удалить профиль",()->{
                ArrayList<String> namesList=new ArrayList<>(); Iterator<String> it=all.keys();
                while(it.hasNext()) {String n=it.next(); if(!n.equals(FamilyProfiles.active(this))&&!n.equals("Основной")) namesList.add(n);}
                new AlertDialog.Builder(this).setTitle("Удалить профиль").setItems(namesList.toArray(new String[0]),(d,w)->{
                    String n=namesList.get(w); new AlertDialog.Builder(this).setMessage("Удалить "+n+"?")
                        .setPositiveButton("Удалить",(a,z)->{FamilyProfiles.delete(this,n);show();})
                        .setNegativeButton("Отмена",null).show();
                }).setNegativeButton("Отмена",null).show();
            });
            button("‹ Инструменты",()->go("tools"));
        } else if(page.equals("resources")) {
            panel("Расход ресурсов","Экономичный режим ограничивает частоту анимации до 30 кадров/с.");
            for(String mode:new String[]{"normal","eco"}) button((WptvTools.eco(this)==mode.equals("eco")?"✓  ":"")+
                (mode.equals("eco")?"Экономичный":"Обычный"),()->{WptvTools.resources(this,mode); show();});
            button("‹ Инструменты",()->go("tools"));
        } else if(page.equals("status")) {
            panel("Состояние WPTV","Проверка локальных компонентов");
            ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            text("Сеть · "+(cm!=null && cm.getActiveNetwork()!=null?"Подключена":"Нет подключения"),17,0xffd7e6ee,false);
            text("Версия · "+Updates.installedVersion(this),17,0xffd7e6ee,false);
            text("Режим · "+HomeMode.state(this).optString("mode","Original"),17,0xffd7e6ee,false);
            text("Телефоны · "+getSharedPreferences("paired_phones",0).getAll().size(),17,0xffd7e6ee,false);
            text("Кинориум · "+(Prefs.kinoriumNick().isEmpty()?"Не подключён":"ID задан"),17,0xffd7e6ee,false);
            text("Alpaca TV · "+(installed("cc.alcopa.tv")?"Установлен":"Не установлен"),17,0xffd7e6ee,false);
            text("Кинопоиск · "+(installed("ru.kinopoisk.tv")||installed("ru.kinopoisk.yandex.tv")?"Установлен":"Не установлен"),17,0xffd7e6ee,false);
            text("Иви · "+(installed("ru.ivi.client")?"Установлен":"Не установлен"),17,0xffd7e6ee,false);
            button("Обновить состояние",this::show);
            button("‹ Инструменты",()->go("tools"));
        } else if(page.equals("backup")) {
            panel("Резервная копия","Экспорт не включает пароли и токены.");
            button("Экспортировать настройки на ТВ",()->toast(Backup.export(this)>=0?"Копия сохранена":"Ошибка экспорта"));
            button("Восстановить сохранённую копию",()->{
                JSONObject data=Backup.read(Backup.file(this));
                if(data==null) {toast("Копия не найдена");return;}
                new AlertDialog.Builder(this).setMessage("Заменить текущие настройки?")
                    .setPositiveButton("Восстановить",(d,w)->{Backup.apply(this,data);Prefs.reload();toast("Настройки восстановлены");})
                    .setNegativeButton("Отмена",null).show();
            });
            button("‹ Инструменты",()->go("tools"));
        } else if(page.equals("search")) {
            panel("Поиск по WPTV","Приложения, настройки и сохранённые каталоги");
            EditText input=new EditText(this); input.setSingleLine(); input.setHint("Название"); input.setText(query);
            body.addView(input); results=new LinearLayout(this); results.setOrientation(1); body.addView(results);
            input.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s,int st,int c,int a) {}
                public void onTextChanged(CharSequence s,int st,int before,int count) { query=s.toString(); renderResults(); }
                public void afterTextChanged(Editable e) {}
            });
            renderResults(); button("‹ Инструменты",()->go("tools"));
        }
    }
    private boolean installed(String pkg) {
        try {getPackageManager().getPackageInfo(pkg,0);return true;} catch(Exception e){return false;}
    }
    private void toast(String s) {Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void renderResults() {
        if(results==null) return;
        results.removeAllViews(); String q=query.trim().toLowerCase(Locale.ROOT);
        if(q.isEmpty()) return;
        LinearLayout outer=body; body=results;
        for(String name:new String[]{"Главный экран","Заставка","Кнопки пульта","Компаньон","Проверка скорости","IPTV-плейлисты"})
            if(name.toLowerCase(Locale.ROOT).contains(q)) button("Настройки · "+name,()->
                startActivity(new Intent(this,SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SETTINGS,true)));
        Intent launch=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for(android.content.pm.ResolveInfo info:getPackageManager().queryIntentActivities(launch,0)) {
            String name=String.valueOf(info.loadLabel(getPackageManager()));
            if(name.toLowerCase(Locale.ROOT).contains(q)) button("Приложение · "+name,()->{
                try {startActivity(new Intent().setComponent(new ComponentName(info.activityInfo.packageName,info.activityInfo.name)));}
                catch(RuntimeException e){toast("Приложение недоступно");}
            });
        }
        for(AppCatalog.Entry e:AppCatalog.ALL) if(e.name.toLowerCase(Locale.ROOT).contains(q))
            button("Магазин · "+e.name,()->startActivity(new Intent(this,ApplicationsActivity.class).putExtra("storeGrid",true)));
        List<Recs.Pick> films=CatalogLibrary.search(Recs.get(this),q);
        for(int i=0;i<Math.min(30,films.size());i++) {
            Recs.Pick p=films.get(i); button("Кино · "+p.title,()->CatalogToolsActivity.open(this,p));
        }
        if(results.getChildCount()==0) text("В локальных данных ничего не найдено",16,0xff9fb5c5,false);
        body=outer;
    }
    @Override public void onBackPressed() { if(!page.equals("tools")) go("tools"); else super.onBackPressed(); }
}