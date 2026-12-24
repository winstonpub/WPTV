package app.winstonpub.tv;

import android.widget.TextView;
import android.view.Gravity;

public final class WidgetSettingsActivity extends SettingsPageActivity {
    private int page, selected;
    private Preview preview;
    private HomeView home;
    private int previewTarget;
    @Override public void onCreate(android.os.Bundle state){
        super.onCreate(state);
        settingsPage("Виджеты","Настройте виджеты главного экрана");
        preview=new Preview();setPagePreview(preview);pinPreviewCaption();
        show(0,0);
    }
    @Override protected void onResume(){super.onResume();if(home!=null){home.resume();updatePreview();}}
    @Override protected void onPause(){if(home!=null)home.pause();super.onPause();}
    @Override protected void onDestroy(){if(home!=null)home.destroy();super.onDestroy();}
    private void updatePreview(){
        if(home==null)return;
        home.showWidgetSettingsPreview(previewTarget,-1,-1,false);
    }
    private boolean enabled(int id){
        if(id==0)return Prefs.weather();
        if(id==6)return Prefs.calendarWidget();
        return id==8?Prefs.kinoriumWidget():(Prefs.lowerWidgets()&(1<<(id-1)))!=0;
    }
    private void show(int mode,int focus){
        page=mode;
        layout.removeAllViews();
        previewTarget=mode==0?0:selected;
        String[] names={"Погода","Календарь","Кинофакты","Состояние ТВ","Кинориум"};
        int[] ids={0,6,3,5,8};
        for(int n=0;n<ids.length;n++){
            final int id=ids[n],index=n;
            row(names[n]+" · "+(enabled(id)?"Вкл.":"Выкл."),false,()->{
                if(id==0)Prefs.setWeather(!enabled(id));
                else if(id==6)Prefs.setCalendarWidget(!enabled(id));
                else if(id==8)Prefs.setKinoriumWidget(!enabled(id));
                else Prefs.setWidget(id,true);
                show(0,index);
            });
            layout.getChildAt(layout.getChildCount()-1).setTag(id);
        }
        android.view.View v=layout.getChildAt(Math.max(0,Math.min(focus,layout.getChildCount()-1)));
        if(v!=null)v.requestFocus();
        updatePreview();
    }
    private void row(String name,boolean arrow,Runnable action){
        TextView t=new TextView(this);t.setText(name);t.setGravity(Gravity.CENTER_VERTICAL);
        settingsRow(t,null);if(arrow)navigationArrow(t);
        t.setOnClickListener(v->action.run());layout.addView(t,menuParams());
        t.setOnFocusChangeListener((v,f)->{
            v.setBackground(SettingsWidgets.menuRow(this,f));
            if(f && preview!=null){
                if(page==0 && v.getTag() instanceof Integer)previewTarget=(Integer)v.getTag();
                updatePreview();
            }
        });
    }
    /** Scale the real home screen as a whole, keeping its 16:9 drawing coordinates. */
    private final class Preview extends android.view.ViewGroup {
        private static final int HOME_WIDTH=960,HOME_HEIGHT=540;
        Preview(){
            super(WidgetSettingsActivity.this);
            setClipChildren(true);
            home=new HomeView(WidgetSettingsActivity.this);
            home.setFocusable(false);home.setFocusableInTouchMode(false);
            home.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            addView(home);
        }
        @Override protected void onMeasure(int ws,int hs){
            int width=MeasureSpec.getSize(ws),height=Math.round(width*9/16f);
            if(MeasureSpec.getMode(hs)!=MeasureSpec.UNSPECIFIED)height=Math.min(height,MeasureSpec.getSize(hs));
            setMeasuredDimension(width,height);
            home.measure(MeasureSpec.makeMeasureSpec(HOME_WIDTH,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(HOME_HEIGHT,MeasureSpec.EXACTLY));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            home.layout(0,0,HOME_WIDTH,HOME_HEIGHT);
        }
        @Override protected void dispatchDraw(android.graphics.Canvas c){
            int save=c.save();
            c.scale(getWidth()/(float)HOME_WIDTH,getHeight()/(float)HOME_HEIGHT);
            super.dispatchDraw(c);c.restoreToCount(save);
        }
    }
}
