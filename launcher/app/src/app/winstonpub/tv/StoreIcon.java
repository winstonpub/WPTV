package app.winstonpub.tv;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Compact fallback artwork for catalog entries without a bundled icon. */
final class StoreIcon extends Drawable {
    private final Paint p=new Paint(1);
    private final String name,pkg;
    StoreIcon(String name,String pkg) { this.name=name; this.pkg=pkg; }
    @Override public void draw(Canvas c) {
        Rect r=getBounds(); float w=r.width(),h=r.height();
        c.save(); c.translate(r.left,r.top); c.scale(w/100f,h/100f);
        int color=pkg.equals("com.vk.tv")?0xff1687f8:pkg.equals("ru.rutube.app")?0xff242424:
            pkg.equals("ru.vk.store.tv")?0xff6245e8:0xff167c87;
        p.setColor(color); c.drawRoundRect(2,2,98,98,22,22,p);
        p.setColor(0xffffffff); p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER); p.setTextSize(34);
        String mark=pkg.equals("com.vk.tv")?"VK":pkg.equals("ru.rutube.app")?"▶":
            pkg.equals("ru.vk.store.tv")?"Ru":name.substring(0,Math.min(2,name.length())).toUpperCase(java.util.Locale.ROOT);
        c.drawText(mark,50,62,p); c.restore();
    }
    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
