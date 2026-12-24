package app.winstonpub.companion;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Small line icons used by the companion controls. */
final class Glyph extends Drawable {
    private final String kind;
    private final int size;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    Glyph(String kind, int size, int color) {
        this.kind = kind; this.size = size;
        p.setColor(color); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.7f);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
    }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void draw(Canvas c) {
        Rect r = getBounds(); c.save(); c.translate(r.left, r.top); c.scale(r.width()/24f, r.height()/24f);
        if ("scan".equals(kind)) {
            line(c, 3, 9, 3, 3, 9, 3); line(c, 15, 3, 21, 3, 21, 9);
            line(c, 3, 15, 3, 21, 9, 21); line(c, 15, 21, 21, 21, 21, 15);
            line(c, 7, 12, 17, 12);
        } else if ("photo".equals(kind)) {
            c.drawRoundRect(3, 4, 21, 20, 3, 3, p);
            c.drawCircle(8.5f, 9, 1.6f, p);
            line(c, 4, 17, 10, 12, 14, 16, 17, 13, 21, 17);
        } else if ("screen".equals(kind)) {
            c.drawRoundRect(2, 4, 22, 18, 3, 3, p);
            line(c, 12, 18, 12, 21); line(c, 8, 21, 16, 21);
        } else if ("remote".equals(kind)) {
            c.drawRoundRect(7, 2, 17, 22, 3, 3, p);
            c.drawCircle(12, 9, 2.5f, p);
            line(c, 10, 15, 14, 15); line(c, 10, 18, 14, 18);
        } else if ("backup".equals(kind) || "restore".equals(kind)) {
            line(c, 4, 14, 4, 20, 20, 20, 20, 14);
            if ("backup".equals(kind)) {
                line(c, 12, 16, 12, 3); line(c, 7, 8, 12, 3, 17, 8);
            } else {
                line(c, 12, 3, 12, 16); line(c, 7, 11, 12, 16, 17, 11);
            }
        } else if ("update".equals(kind)) {
            c.drawArc(4,4,20,20,35,250,false,p);
            line(c, 15, 3, 19, 5, 17, 9);
        } else if ("kinorium".equals(kind)) {
            c.drawCircle(12,12,9,p);
            line(c, 9, 7, 9, 17); line(c, 16, 7, 9, 12, 16, 17);
        } else {
            line(c, 6, 3, 15, 3, 20, 8, 20, 21, 6, 21, 6, 3);
            line(c, 15, 3, 15, 8, 20, 8);
            line(c, 9, 15, 12, 12, 15, 15); line(c, 12, 12, 12, 18);
        }
        c.restore();
    }
    private void line(Canvas c, float... xy) {
        Path path = new Path(); path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i+1]);
        c.drawPath(path, p);
    }
    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
