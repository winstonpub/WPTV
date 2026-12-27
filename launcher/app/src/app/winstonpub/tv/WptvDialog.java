package app.winstonpub.tv;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.Window;
import android.widget.*;
import java.util.ArrayList;

/** Shared television dialog with remote-focus styling. */
final class WptvDialog {
    private final Context c;
    private final Dialog dialog;
    private final LinearLayout body, actions;
    private final ArrayList<TextView> buttons=new ArrayList<>();
    private TextView selectedOption;
    private LinearLayout options;
    private ScrollView optionScroll;
    private int dp(int n){return SettingsWidgets.dp(c,n);}
    WptvDialog(Context c,String title,String message) {
        this.c=c; dialog=new Dialog(c); dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        body=new LinearLayout(c); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24),dp(20),dp(24),dp(20));
        body.setBackground(SettingsWidgets.card(c,false));
        TextView heading=text(title,24,Color.WHITE); heading.setTypeface(Ui.displaySemibold);
        body.addView(heading);
        if(message!=null && !message.isEmpty()) {
            TextView desc=text(message,18,0xffc7cfda);
            desc.setPadding(0,dp(12),0,dp(12)); body.addView(desc);
        }
        actions=new LinearLayout(c); actions.setGravity(Gravity.END); actions.setOrientation(LinearLayout.HORIZONTAL);
        dialog.setContentView(body);
    }
    private TextView text(String s,int size,int color){
        TextView t=new TextView(c);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;
    }
    void input(EditText field){
        field.setTextColor(Color.WHITE);field.setHintTextColor(0xffaebdc8);
        field.setBackground(SettingsWidgets.menuRow(c,false));
        field.setPadding(dp(12),dp(10),dp(12),dp(10));
        field.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(c,f)));
        body.addView(field,new LinearLayout.LayoutParams(-1,-2));
    }
    void option(String label,boolean selected,Runnable run) {
        if(options==null) {
            optionScroll=new ScrollView(c);
            options=new LinearLayout(c); options.setOrientation(LinearLayout.VERTICAL);
            optionScroll.addView(options);
            LinearLayout.LayoutParams scrollParams=new LinearLayout.LayoutParams(-1,-2);
            scrollParams.topMargin=dp(8); body.addView(optionScroll,scrollParams);
        }
        TextView t=text((selected?"◉   ":"○   ")+label,19,Color.WHITE);
        t.setGravity(Gravity.CENTER_VERTICAL); t.setPadding(dp(14),0,dp(14),0);
        t.setFocusable(true);t.setBackground(SettingsWidgets.menuRow(c,false));
        t.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(c,f)));
        t.setOnClickListener(v->{dialog.dismiss();run.run();});
        if(selected) selectedOption=t;
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48));p.topMargin=dp(4);options.addView(t,p);
    }
    void button(String label,Runnable run) {
        TextView t=text(label,17,Color.WHITE);t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14),0,dp(14),0);t.setFocusable(true);
        t.setBackground(SettingsWidgets.menuRow(c,false));
        t.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(c,f)));
        t.setOnClickListener(v->{dialog.dismiss();if(run!=null)run.run();});
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(44));p.leftMargin=dp(6);
        actions.addView(t,p);buttons.add(t);
    }
    void show(){
        if(optionScroll!=null) {
            int maxHeight=(int)(c.getResources().getDisplayMetrics().heightPixels*.60f);
            int contentHeight=options.getChildCount()*dp(52);
            if(contentHeight>maxHeight) {
                android.view.ViewGroup.LayoutParams lp=optionScroll.getLayoutParams();
                lp.height=maxHeight; optionScroll.setLayoutParams(lp);
            }
        }
        if(!buttons.isEmpty()) {LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(16);body.addView(actions,p);}
        dialog.show();
        if(selectedOption!=null) selectedOption.requestFocus();
        Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(Math.min(c.getResources().getDisplayMetrics().widthPixels-dp(32),dp(570)),-2);}
    }
    static void message(Context c,String title,String message){WptvDialog d=new WptvDialog(c,title,message);d.button("Понятно",null);d.show();}
    static void choose(Context c,String title,String[] labels,int at,java.util.function.IntConsumer setter){
        WptvDialog d=new WptvDialog(c,title,null);
        for(int i=0;i<labels.length;i++){final int index=i;d.option(labels[i],i==at,()->setter.accept(index));}
        d.show();
    }
}
