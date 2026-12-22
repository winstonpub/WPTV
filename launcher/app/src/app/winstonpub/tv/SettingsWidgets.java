package app.winstonpub.tv;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;

final class SettingsWidgets {
    static int dp(Context c,int n) { return Math.round(n*c.getResources().getDisplayMetrics().density); }
    static Drawable background() {
        return new Drawable() {
            public void draw(Canvas c) { SettingsBackdrop.draw(c,getBounds().width(),getBounds().height()); }
            public void setAlpha(int a) {}
            public void setColorFilter(ColorFilter f) {}
            public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }
    static GradientDrawable card(Context c,boolean focused) {
        int a=Prefs.accent();
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                focused?new int[]{Accent.FILL[a],0xff20313d}:new int[]{0xff263844,0xff19242f});
        g.setCornerRadius(dp(c,14));
        g.setStroke(dp(c,2),focused?Accent.EDGE[a]:0x224d6470);
        return g;
    }
    static void focusable(View v) {
        Context c=v.getContext();
        v.setFocusable(true);
        v.setBackground(card(c,v.hasFocus()));
        v.setOnFocusChangeListener((w,f)->w.setBackground(card(c,f)));
    }
    private SettingsWidgets() {}
}
