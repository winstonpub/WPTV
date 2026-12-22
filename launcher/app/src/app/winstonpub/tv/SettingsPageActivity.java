package app.winstonpub.tv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Shared two-column presentation for settings opened as activities. */
abstract class SettingsPageActivity extends Activity {
    protected LinearLayout layout;
    private TextView caption;
    protected int pageDp(int n) { return SettingsWidgets.dp(this, n); }
    protected void settingsPage(String title, String subtitle) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackground(SettingsWidgets.background());
        root.setPadding(pageDp(38),pageDp(24),pageDp(38),pageDp(24));
        setContentView(root);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        side.setPadding(pageDp(12),0,pageDp(28),0);
        root.addView(side,new LinearLayout.LayoutParams(0,-1, 0.43f));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        side.addView(icon,new LinearLayout.LayoutParams(pageDp(100),pageDp(100)));
        TextView heading = pageText(title,26,Color.WHITE,true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0,pageDp(14),0,pageDp(4));
        side.addView(heading);
        caption = pageText(subtitle,16,0xffb5c5ce,false);
        caption.setGravity(Gravity.CENTER);
        side.addView(caption);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll,new LinearLayout.LayoutParams(0,-1,1));
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pageDp(8),pageDp(4),pageDp(8),pageDp(8));
        scroll.addView(layout);
    }
    private TextView pageText(String s,int size,int color,boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return t;
    }
    protected void settingsRow(TextView row, String detail) {
        SettingsWidgets.focusable(row);
        row.setOnFocusChangeListener((v,focused) -> {
            v.setBackground(SettingsWidgets.card(this,focused));
            if (focused && detail != null) caption.setText(detail);
        });
    }
}
