package app.winstonpub.tv;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

abstract class TvPanelActivity extends Activity {
    LinearLayout body;
    ScrollView scroll;
    int dp(float n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    void panel(String title,String subtitle) {
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(0xFF101824);
        scroll.setFillViewport(true);
        body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(36),dp(22),dp(36),dp(28));
        scroll.addView(body); setContentView(scroll);
        text(title,30,0xFFF2F7FC,true);
        if(subtitle!=null && !subtitle.isEmpty()) text(subtitle,16,0xFF9FB5C5,false);
    }
    TextView text(String s,int size,int color,boolean bold) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if(bold) t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        t.setPadding(0,dp(6),0,dp(8)); body.addView(t); return t;
    }
    private GradientDrawable shape(int color,int stroke) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(12));
        d.setStroke(dp(2),stroke); return d;
    }
    Button button(String text,Runnable action) {
        Button b=new Button(this); b.setText(text); b.setAllCaps(false); b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        b.setTextSize(17); b.setTextColor(Color.WHITE); b.setPadding(dp(18),0,dp(18),0);
        StateListDrawable bg=new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused},shape(0xFF234A52,0xFF57D9CE));
        bg.addState(new int[]{android.R.attr.state_pressed},shape(0xFF234A52,0xFF57D9CE));
        bg.addState(new int[]{},shape(0xFF192635,0xFF334455));
        b.setBackground(bg); b.setFocusable(true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52)); lp.bottomMargin=dp(7);
        body.addView(b,lp); b.setOnClickListener(v->action.run()); return b;
    }
    void backButton() { button("‹ Назад",this::finish); }
}
