package app.winstonpub.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.view.Gravity;
import android.view.Window;
import android.widget.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lists Android's disabled packages. All package changes require an authorized local ADB connection. */
final class DisabledContent {
    private final Activity activity;
    private boolean closed;
    private LinearLayout list;
    private int generation;
    private final java.util.Set<String> enabledHere=new java.util.HashSet<>();
    DisabledContent(Activity a){activity=a;}
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().widthPixels/1920f);}
    private int size(int n){return Math.round(n*activity.getResources().getDisplayMetrics().widthPixels/1920f);}
    private TextView text(String value,int size,int color){
        TextView t=new TextView(activity);t.setText(value);t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size(Math.round(size*1.6f)));t.setTextColor(color);return t;
    }
    void close(){closed=true;generation++;}
    android.view.View build(){
        LinearLayout root=new LinearLayout(activity);
        root.setOrientation(LinearLayout.HORIZONTAL);root.setBackground(SettingsWidgets.background());
        int width=activity.getResources().getDisplayMetrics().widthPixels;
        root.setPadding(0,0,(int)(width*86/1920f),0);
        LinearLayout side=new LinearLayout(activity);side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        root.addView(side,new LinearLayout.LayoutParams((int)(width*990/1920f),-1));
        android.view.View logo=new android.view.View(activity) {
            private final HomeDesign design=new HomeDesign();
            { design.initBrand(activity); }
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                design.brand(canvas,1,getWidth()/2f,getHeight()/2f,getWidth()*.86f);
            }
        };
        side.addView(logo,new LinearLayout.LayoutParams(dp(520),dp(260)));
        TextView sideTitle=text("Отключённый контент",26,Color.WHITE);
        sideTitle.setTypeface(Ui.displaySemibold);sideTitle.setGravity(Gravity.CENTER);sideTitle.setPadding(0,dp(14),0,dp(8));side.addView(sideTitle);
        TextView caption=text("Отключённые приложения Android",16,0xffb5c5ce);
        caption.setGravity(Gravity.CENTER);side.addView(caption);
        LinearLayout content=new LinearLayout(activity);content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content,new LinearLayout.LayoutParams(0,-1,1));
        TextView title=text("Отключённый контент",24,Color.WHITE);
        title.setTypeface(Ui.displaySemibold);title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(dp(20),dp(16),0,0);content.addView(title,new LinearLayout.LayoutParams(-1,dp(70)));
        TextView hint=text("Для изменения требуется разрешённая отладка телевизора.",16,0xffb5c5ce);
        hint.setPadding(dp(20),0,dp(10),dp(12));content.addView(hint);
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);
        list=new LinearLayout(activity);list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(10),0,dp(10),dp(16));scroll.addView(list);
        content.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView back=text("Назад — вернуться",16,0xffb5c5ce);
        back.setPadding(dp(20),dp(8),0,dp(16));content.addView(back);
        root.post(this::refresh);
        return root;
    }
    private TextView row(String label){
        TextView t=text(label,18,Color.WHITE);t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12),0,dp(12),0);t.setFocusable(true);
        t.setBackground(SettingsWidgets.menuRow(activity,false));
        t.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(activity,f)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(58));lp.topMargin=dp(6);
        t.setLayoutParams(lp);return t;
    }
    private boolean alive(int g){return !closed && g==generation && !activity.isFinishing() && !activity.isDestroyed();}
    private void status(String msg,boolean retry){
        list.removeAllViews();TextView t=text(msg,18,0xffc7cfda);t.setPadding(0,dp(12),0,dp(12));list.addView(t);
        if(retry){TextView r=row("Повторить");r.setOnClickListener(v->refresh());list.addView(r);r.requestFocus();}
    }
    private void refresh(){
        int g=++generation;status("Чтение списка приложений…",false);
        new Thread(()->{
            List<String> packages=new ArrayList<>();String error=null;
            try(Adb adb=Adb.connect(activity.getApplicationContext(),30000,()->activity.runOnUiThread(()->
                    Toast.makeText(activity,"Подтвердите отладку на телевизоре",Toast.LENGTH_LONG).show()))){
                String out=adb.shell("pm list packages -d --user 0");
                for(String line:out.split("\\r?\\n")){
                    String p=line.trim();
                    if(p.startsWith("package:")){p=p.substring(8);if(p.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))packages.add(p);}
                }
                if(packages.isEmpty() && !out.trim().isEmpty())error="Не удалось прочитать список Android.";
            }catch(Exception e){error="Нет доступа к отладке телевизора. Включите её и подтвердите запрос Android.";}
            Collections.sort(packages);final String failure=error;
            activity.runOnUiThread(()->{
                if(!alive(g))return;
                if(failure!=null){status(failure,true);return;}
                if(packages.isEmpty() && enabledHere.isEmpty()){status("Отключённых приложений нет.",false);return;}
                list.removeAllViews();
                for(String pkg:packages)addPackage(pkg,false);
                for(String pkg:enabledHere)if(!packages.contains(pkg))addPackage(pkg,true);
                list.getChildAt(0).requestFocus();
            });
        },"wptv-disabled-list").start();
    }
    private void addPackage(String pkg,boolean enabled){
        PackageManager pm=activity.getPackageManager();
        String label=pkg,description="Android не предоставил описание назначения.";
        try{
            ApplicationInfo info=pm.getApplicationInfo(pkg,0);
            label=String.valueOf(info.loadLabel(pm));
            CharSequence desc=info.loadDescription(pm);
            if(desc!=null && desc.length()>0)description=desc.toString();
        }catch(Exception ignored){}
        LinearLayout card=new LinearLayout(activity);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20),dp(14),dp(20),dp(14));card.setBackground(SettingsWidgets.menuRow(activity,false));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(10);list.addView(card,cp);
        card.addView(text(label,20,Color.WHITE));card.addView(text(pkg,14,0xffaebdc8));
        card.addView(text(description,16,0xffc7cfda));
        card.addView(text(enabled?"Включено в этом сеансе.":"Причина отключения: Android не сообщает причину. Приложение отключено для пользователя 0.",15,0xffaebdc8));
        TextView enable=row(enabled?"Отключить":"Включить");card.addView(enable);
        if(!HomeMode.mayTurnOff(pkg) || pkg.equals(activity.getPackageName())){
            enable.setText("Защищённый компонент");enable.setFocusable(false);return;
        }
        if(enabled){
            try {
                ApplicationInfo info=pm.getApplicationInfo(pkg,0);
                if((info.flags & ApplicationInfo.FLAG_SYSTEM)!=0){
                    enable.setText("Системное приложение защищено");enable.setFocusable(false);return;
                }
            } catch(Exception e){enable.setText("Не удалось проверить приложение");enable.setFocusable(false);return;}
        }
        enable.setOnClickListener(v->change(pkg,!enabled));
    }
    private void change(String pkg,boolean enable){
        if(!pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+") || !HomeMode.mayTurnOff(pkg))return;
        WptvDialog confirm=new WptvDialog(activity,enable?"Включить приложение?":"Отключить приложение?",pkg);
        confirm.button("Отмена",null);confirm.button(enable?"Включить":"Отключить",()->{
            int g=++generation;status("Изменение состояния…",false);
            new Thread(()->{
                boolean ok=false;
                try(Adb adb=Adb.connect(activity.getApplicationContext(),30000,()->{})){
                    if(!enable){
                        ApplicationInfo info=activity.getPackageManager().getApplicationInfo(pkg,0);
                        java.util.Set<String> one=java.util.Collections.singleton(pkg);
                        java.util.Set<String> wifi=HomeMode.wifiOwners(adb);
                        java.util.Set<String> needed=HomeMode.neededByTv(adb,one);
                        if((info.flags & ApplicationInfo.FLAG_SYSTEM)!=0 || wifi==null || wifi.contains(pkg)
                                || needed==null || needed.contains(pkg) || !HomeMode.mayTurnOff(pkg))
                            throw new IllegalStateException("Protected package");
                    }
                    String result=adb.shell((enable?"pm enable --user 0 ":"pm disable-user --user 0 ")+pkg);
                    ok=result.contains(enable?"new state: enabled":"new state: disabled-user");
                }catch(Exception ignored){}
                final boolean success=ok;
                activity.runOnUiThread(()->{
                    if(!alive(g))return;
                    if(success){if(enable)enabledHere.add(pkg);else enabledHere.remove(pkg);}
                    if(!success)Toast.makeText(activity,"Android не разрешил изменение",Toast.LENGTH_LONG).show();
                    refresh();
                });
            },"wptv-package-change").start();
        });confirm.show();
    }
}
