package app.winstonpub.tv;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** Shared background for the TV settings and phone companion connection. */
final class SettingsBackdrop {
    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private static LinearGradient base;
    private static RadialGradient glow;
    private static int width, height;

    static void draw(Canvas c, int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (width != w || height != h) {
            width = w;
            height = h;
            base = new LinearGradient(0, 0, w, h, 0xff14252c, 0xff191827, Shader.TileMode.CLAMP);
            glow = new RadialGradient(w * .92f, h * .12f, w * .55f,
                    0x554d397a, 0x00191827, Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setShader(base);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(glow);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1, h / 1080f));
        paint.setColor(0x1870ddc9);
        for (int i = 0; i < 5; i++)
            c.drawCircle(w * .02f, h * 1.15f, h * (.35f + .12f * i), paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
