package app.winstonpub.tv;

import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class RatingSettingsActivity extends TvPanelActivity {
    private static final String[] NAMES={"Не показывать","Кинопоиск","Кинориум","TVmaze"};
    private static final int[] IDS={0,1,4,5};
    private TextView preview;
    private int index(int id) { for(int i=0;i<IDS.length;i++) if(IDS[i]==id) return i; return 0; }
    @Override public void onCreate(Bundle b) { super.onCreate(b); show(); }
    private void choose(String title,String[] names,int selected,java.util.function.IntConsumer done) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names,selected,(d,i)->{
            done.accept(i); d.dismiss(); show();
        }).setNegativeButton("Отмена",null).show();
    }
    private void show() {
        layoutPanel();
        previewButton("Источник · "+NAMES[index(Prefs.ratingSource())],()->choose("Источник",NAMES,index(Prefs.ratingSource()),
                i->Prefs.setRatingSource(IDS[i])));
        previewButton("Резервный рейтинг · "+(Prefs.ratingFallback()?"Вкл.":"Выкл."),()->{
            Prefs.setRatingFallback(!Prefs.ratingFallback()); show();
        });
        previewButton("Несколько рейтингов · "+(Prefs.ratingMultiple()?"Вкл.":"Выкл."),()->{
            Prefs.setRatingMultiple(!Prefs.ratingMultiple()); show();
        });
        int[][] orders={{1,4,5},{1,5,4},{4,1,5},{4,5,1},{5,1,4},{5,4,1}};
        String[] orderNames=new String[orders.length]; int selected=0;
        String current=android.text.TextUtils.join(",",toList(Prefs.ratingSources()));
        for(int i=0;i<orders.length;i++) {
            orderNames[i]=NAMES[index(orders[i][0])]+" → "+NAMES[index(orders[i][1])]+" → "+NAMES[index(orders[i][2])];
            if(current.equals(android.text.TextUtils.join(",",toList(orders[i])))) selected=i;
        }
        final int orderIndex=selected;
        previewButton("Приоритет источников · "+orderText(),()->choose("Порядок источников",orderNames,orderIndex,i->{
            Prefs.setRatingOrder(android.text.TextUtils.join(",",toList(orders[i])));
            Prefs.setRatingSource(orders[i][0]);
        }));
        previewButton("Размер · "+new String[]{"Маленький","Обычный","Крупный"}[Prefs.ratingSize()],
                ()->choose("Размер",new String[]{"Маленький","Обычный","Крупный"},Prefs.ratingSize(),Prefs::setRatingSize));
        String[] corners={"Сверху слева","Сверху справа","Снизу слева","Снизу справа"};
        previewButton("Положение · "+corners[Prefs.ratingCorner()],()->choose("Положение",corners,Prefs.ratingCorner(),Prefs::setRatingCorner));
        updatePreview();
    }
    private void layoutPanel() {
        LinearLayout root=new LinearLayout(this);
        root.setPadding(dp(24),dp(20),dp(24),dp(20));
        root.setBackgroundColor(0xFF101824); setContentView(root);
        preview=new TextView(this); preview.setGravity(Gravity.CENTER); preview.setTextColor(Color.WHITE);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF243E50,0xFF302448});
        bg.setCornerRadius(dp(18)); bg.setStroke(dp(2),0xFF446374); preview.setBackground(bg);
        LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1); left.rightMargin=dp(24); root.addView(preview,left);
        ScrollView sc=new ScrollView(this); root.addView(sc,new LinearLayout.LayoutParams(0,-1,1.25f));
        body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); sc.addView(body);
        text("Рейтинги карточек",30,0xFFF2F7FC,true);
    }
    private void previewButton(String name,Runnable action) {
        android.widget.Button b=button(name,action);
        b.setOnFocusChangeListener((v,focused)->{ if(focused) { updatePreview(); preview.setContentDescription(name); } });
    }
    private void updatePreview() {
        if(preview==null) return;
        int source=Prefs.ratingSource();
        String score=source==0 ? "Рейтинг скрыт" : NAMES[index(source)]+"  8,5";
        if(source!=0 && Prefs.ratingMultiple()) score+="\n"+"Дополнительные оценки включены";
        preview.setText("Предпросмотр\n\n"+score+"\n\n"+new String[]{"Сверху слева","Сверху справа","Снизу слева","Снизу справа"}[Prefs.ratingCorner()]);
        preview.setTextSize(new float[]{16,19,23}[Prefs.ratingSize()]);
        preview.setGravity((Prefs.ratingCorner()<2 ? Gravity.TOP : Gravity.BOTTOM)
                | (Prefs.ratingCorner()%2==0 ? Gravity.START : Gravity.END));
        preview.setPadding(dp(20),dp(20),dp(20),dp(20));
    }
    private String orderText() {
        StringBuilder s=new StringBuilder();
        for(int id:Prefs.ratingSources()) { if(s.length()>0) s.append(" → "); s.append(NAMES[index(id)]); }
        return s.length()==0 ? "выключено" : s.toString();
    }
    private static java.util.List<Integer> toList(int[] ids) {
        java.util.ArrayList<Integer> out=new java.util.ArrayList<>(); for(int id:ids) out.add(id); return out;
    }
}
