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
    private static RadialGradient glow, cyan, violet;
    private static int width, height;

    static void draw(Canvas c, int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (width != w || height != h) {
            width = w;
            height = h;
            base = new LinearGradient(0, 0, w, h, 0xff080e23, 0xff100c25, Shader.TileMode.CLAMP);
            glow = new RadialGradient(w*.94f,0,w*.63f,0x743f218d,0x00311979,Shader.TileMode.CLAMP);
            cyan = new RadialGradient(w*.04f,h*.62f,w*.46f,0x650087b9,0x00035594,Shader.TileMode.CLAMP);
            violet = new RadialGradient(w*.36f,h*.83f,w*.38f,0x594a24b9,0x0035238c,Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        paint.setShader(base);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(glow);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(cyan);
        c.drawRect(0,0,w,h,paint);
        paint.setShader(violet);
        c.drawRect(0,0,w,h,paint);
        paint.setShader(null);
    }
}
