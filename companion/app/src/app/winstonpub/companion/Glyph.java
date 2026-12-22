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
