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
    protected LinearLayout side;
    private TextView caption;
    protected int px(int n){return Math.round(n*getResources().getDisplayMetrics().widthPixels/1920f);}
    protected LinearLayout.LayoutParams menuParams(){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,px(62));
        p.bottomMargin=px(6); return p;
    }
    private ImageView pageIcon;
    private View pagePreview;
    protected int pageDp(int n) { return SettingsWidgets.dp(this, n); }
    protected void settingsPage(String title, String subtitle) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackground(SettingsWidgets.background());
        Ui.init(this); root.setPadding(0,0,px(86),px(20));
        setContentView(root);
        side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        side.setPadding(pageDp(12),0,pageDp(28),0);
        root.addView(side,new LinearLayout.LayoutParams(px(990),-1));
        ImageView icon = new ImageView(this);
        pageIcon=icon;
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
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content,new LinearLayout.LayoutParams(0,-1,1));
        TextView pageTitle=pageText(title,26,Color.WHITE,true);
        pageTitle.setTypeface(Ui.displaySemibold);
        pageTitle.setTextSize(0,px(36)); pageTitle.setGravity(Gravity.CENTER_VERTICAL);
        pageTitle.setPadding(px(40),px(42),0,0);
        content.addView(pageTitle,new LinearLayout.LayoutParams(-1,px(134)));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        content.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(px(10),px(6),px(10),px(8)); layout.setClipToPadding(false);
        scroll.addView(layout);
    }
    /** Use the same half-screen preview area as the home settings. */
    /** Keep the preview fixed when the focused row changes its caption. */
    protected void pinPreviewCaption() {
        caption.setLayoutParams(new LinearLayout.LayoutParams(-1,px(72)));
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(2);
    }

    protected void setPagePreview(View preview) {
        if (pagePreview!=null) side.removeView(pagePreview);
        if (pageIcon!=null) side.removeView(pageIcon);
        pagePreview=preview;
        preview.setFocusable(false);
        side.addView(preview,0,new LinearLayout.LayoutParams(-1,-2));
    }

    protected static abstract class ScreenPreview extends View {
        protected ScreenPreview(Activity activity) { super(activity); }
        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            int width=MeasureSpec.getSize(widthSpec);
            int height=Math.round(width*9/16f);
            if (MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED)
                height=Math.min(height,MeasureSpec.getSize(heightSpec));
            setMeasuredDimension(width,height);
        }
    }
    private TextView pageText(String s,int size,int color,boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return t;
    }
    protected void settingsRow(TextView row, String detail) {
        row.setFocusable(true); row.setFocusableInTouchMode(true);
        row.setTypeface(Ui.medium); row.setTextSize(0,px(30)); row.setSingleLine();
        row.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.setPadding(px(30),0,px(30),0);
        row.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused},{}},new int[]{0xffdafff8,0xf2ffffff}));
        row.setBackground(SettingsWidgets.menuRow(this,false));
        row.setOnFocusChangeListener((v,focused) -> {
            v.setScaleX(focused?1.02f:1); v.setScaleY(focused?1.02f:1); v.setBackground(SettingsWidgets.menuRow(this,focused));
            if (focused && detail != null) caption.setText(detail);
        });
    }
    protected void navigationArrow(TextView row) {
        row.setCompoundDrawablesWithIntrinsicBounds(null,null,SettingsWidgets.chevron(this),null);
        row.setCompoundDrawablePadding(pageDp(12));
    }
}
