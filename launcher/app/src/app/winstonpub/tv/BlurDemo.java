package app.winstonpub.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.Context;
import java.io.File;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** A local sample for comparing blur levels when browsing the settings. */
final class BlurDemo {
    private static final Backdrop[] levels = new Backdrop[4];
    private static final boolean[] loading = new boolean[4];
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static File source;
    private static long modified;
    private static int generation;

    static void selectSource(Context context) {
        File photo = Photos.homeOn(context) ? Photos.homePhoto(context) : null;
        long stamp = photo == null ? 0 : photo.lastModified();
        if (java.util.Objects.equals(source, photo) && modified == stamp) return;
        source = photo; modified = stamp; generation++;
        java.util.Arrays.fill(levels, null);
        java.util.Arrays.fill(loading, false);
    }

    static void get(int level, Runnable ready) {
        if (levels[level] != null) { ready.run(); return; }
        if (loading[level]) {
            main.postDelayed(() -> get(level, ready), 100);
            return;
        }
        loading[level] = true;
        final File file = source;
        final int request = generation;
        worker.execute(() -> {
            Backdrop b = null;
            try {
                Bitmap photo = file == null ? null : BitmapFactory.decodeFile(file.getPath());
                b = Backdrop.make(photo == null ? landscape() : photo, true, true, level);
            }
            catch (RuntimeException | OutOfMemoryError e) { AppLog.w("blur sample: " + e.getMessage()); }
            final Backdrop result = b;
            main.post(() -> {
                if (request != generation) return;
                levels[level] = result;
                loading[level] = false;
                if (result != null) ready.run();
            });
        });
    }

    static Backdrop cached(int level) { return levels[level]; }
    static boolean hasPhoto() { return source != null; }

    private static Bitmap landscape() {
        Bitmap b = Bitmap.createBitmap(1200, 675, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, 675,
                new int[]{0xff183c69, 0xff5096a0, 0xffe3ab86}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 1200, 675, p);
        p.setShader(null);
        p.setColor(0xffffd6a0);
        c.drawCircle(925, 160, 68, p);
        int[] colors = {0xff536c83, 0xff315867, 0xff183b4e};
        for (int layer = 0; layer < 3; layer++) {
            Path path = new Path();
            float base = 320 + layer * 98;
            path.moveTo(0, base + 70);
            for (int x = 0; x <= 1200; x += 8) {
                float y = base + (float)(48 * Math.sin(x * 0.012 + layer * 2)
                        + 22 * Math.sin(x * 0.031 + layer) + 10 * Math.sin(x * 0.079));
                path.lineTo(x, y);
            }
            path.lineTo(1200, 675); path.lineTo(0, 675); path.close();
            p.setColor(colors[layer]); c.drawPath(path, p);
            if (layer > 0) {
                p.setColor(layer == 1 ? 0xff244858 : 0xff102f40);
                for (int x = 0; x < 1200; x += 5) {
                    float ridge = base + (float)(48 * Math.sin(x * 0.012 + layer * 2)
                            + 22 * Math.sin(x * 0.031 + layer) + 10 * Math.sin(x * 0.079));
                    float height = 8 + (x * 17 % 19);
                    Path tree = new Path();
                    tree.moveTo(x, ridge-height);
                    tree.lineTo(x-height*0.23f, ridge+2);
                    tree.lineTo(x+height*0.23f, ridge+2);
                    tree.close(); c.drawPath(tree, p);
                }
            }
        }
        return b;
    }
}
