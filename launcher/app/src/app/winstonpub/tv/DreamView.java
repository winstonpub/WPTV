package app.winstonpub.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.View;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The screensaver, in the same style as the home screen:
 *  - the recommendations' photos in full screen, one every 30 s, with a slow zoom and pan (the "Ken Burns" effect of
 *    the Apple TV photos) and a crossfade between them; each photo is loaded 10% larger than the screen, so the zoom
 *    never upscales it;
 *  - top right, like the iPhone lock screen: the date with the weather, the big Liquid Glass clock (the photo shows
 *    through the digits, bent at the edges; Shaders.GLASS_TEXT) and the compact prices;
 *  - bottom left, the photo's caption: the time-of-day label ("TONIGHT"), the title, and genre · runtime · service.
 * Dark scrims only where there is text, stronger where the photo is bright. Any key exits (as on Apple TV); with Watch
 * from the screensaver on (Prefs.saverWatch), OK first opens the title in its app, and the caption says so.
 * With your own photos on (Photos), those instead, without a caption.
 * Without photos (no TMDB key, or before the first fetch): the big clock over the night aurora.
 */
final class DreamView extends View implements Choreographer.FrameCallback, HomeData.Listener, Recs.Listener {
    private static final long SHOW_MS = 30_000, FADE_MS = 3_000, FIRST_MS = 1_600;
    /** How long each photo shows: yours as My Photos says (Photos.slideSeconds), the picks' SHOW_MS. */
    private long showMs = SHOW_MS;
    private final java.util.Random random = new java.util.Random();
    private static final float ZOOM = 0.1f;
    /** Photos 10% larger than the screen (the zoom goes up to 1.1 without upscaling). */
    private static final int PW = 2112, PH = 1188;
    private static final float MARGIN = 80, RIGHT = 1840, TITLE_W = 900, META_BASE = 1008;
    private static final float DATE_BASE = 92, CLOCK_TOP = 120, CLOCK_SIZE = 200, QUOTES_GAP = 52;
    private static final double DRIFT_PERIOD_S = 600;
    // The high and low and the stale prices line, made again only when they change (drawn on every frame).
    private String range = "", staleLine = "", staleFor = "";
    private HomeData.Weather rangeWeather;
    private int rangeGeneration = -1, rangePrefs = -1, staleGeneration = -1;

    /** One photo on screen: the image, its motion (zooming in or out, toward a corner) and its caption. */
    private static final class Slide {
        final Recs.Pick pick;
        final Bitmap image;
        final float lightCaption, lightClock;
        final boolean zoomIn;
        final boolean whole;          // one of your portraits or panoramas, whole on black: no zoom, which would cut it
        final float panX, panY;
        final Recording caption = Recording.create("caption");
        long startedAt;

        Slide(Recs.Pick pick, Bitmap image, float lightCaption, float lightClock, boolean whole, int n) {
            this.pick = pick;
            this.whole = whole;
            this.image = image;
            this.lightCaption = lightCaption;
            this.lightClock = lightClock;
            zoomIn = n % 2 == 0;
            // Toward one of the corners, alternating, without repeating the previous one.
            panX = (n / 2) % 2 == 0 ? 0.8f : -0.8f;
            panY = n % 3 == 0 ? -0.6f : 0.6f;
        }
    }

    private final Scene scene = new Scene(false);
    private final HomeData data;
    private final Recs recs;
    private final NowPlaying.Watch playing;
    private final TextPaint fit = new TextPaint();
    private String playingCorner, playingBottom;
    private float playingCornerWidth, playingBottomWidth, cornerCap, bottomCap, cornerBase;
    // The bars before what's playing move on every frame (drawn over the recorded text, which stays still).
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Recording content = Recording.create("clock");     // without photos: the clock over the aurora
    private final Recording chrome = Recording.create("corner");     // date, weather, prices and the clock's shadow
    private final float timeOffset = (float) (Math.random() * 300);
    private final Matrix matrix = new Matrix();
    private final float[] placeA = new float[3], placeB = new float[3];
    private final Paint photoPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint black = new Paint();
    private final Set<String> failed = new HashSet<>();     // Recs.key: a movie and a series can have the same ID
    private boolean running, dirty = true, chromeDirty = true;
    private boolean fallback;       // the aurora with the clock (no photos)
    private boolean decoding;
    private String backgroundKey = "";
    private int generation, slides;
    private Slide current, incoming, prepared;
    private long startedAt, firstAt, lastFrame, lastSky;
    private int w, h;
    private float k = 1;
    private long minute = -1;
    private String clock = "", date = "";
    private Paint datePaint, clockPaint, weatherPaint, weatherDim, quotePaint, stalePaint;
    private Paint cornerDate, cornerQuote, cornerStale, labelPaint, metaPaint, hintPaint;
    private TextPaint titlePaint;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            playing.start();   // the listener allowed after the screensaver started (a no-op once watching)
            data.refreshIfStale();
            recs.refreshIfStale();
            recs.prefetchAll();
            dirty = true;
            chromeDirty = true;
            prepareNext();
            handler.postDelayed(this, 60_000);
        }
    };

    private final boolean settingsPreview;

    DreamView(Context c) { this(c, false); }

    DreamView(Context c, boolean settingsPreview) {
        super(c);
        this.settingsPreview = settingsPreview;
        data = HomeData.get(c);
        recs = Recs.get(c);
        playing = new NowPlaying.Watch(c, () -> {
            fitPlaying();
            onData();
        });
        Shaders.dream(scene.palette);
        scene.setMotion(0.4f, 0.32f);
        scene.applyPalette();
        content.setUseCompositingLayer(true, null);
        black.setColor(0xFF000000);
    }

    void start() {
        if (running) return;
        running = true;
        backgroundKey = Prefs.saverBackground() + ":" + Prefs.saverPhoto();
        if (worker.isShutdown()) worker = Executors.newSingleThreadExecutor();
        startedAt = clock();
        lastFrame = 0;
        failed.clear();
        fallback = true;
        showMs = Photos.picks(getContext()).isEmpty() ? SHOW_MS : Photos.slideSeconds(getContext()) * 1000L;
        data.addListener(this);
        recs.addListener(this);
        data.refreshIfStale();
        recs.refreshIfStale();
        recs.prefetchAll();
        Photos.importInbox(getContext(), () -> { if (running) prepareNext(); });
        prepareNext();
        handler.postDelayed(tick, 60_000);
        playing.start();
        Choreographer.getInstance().postFrameCallback(this);
        invalidate();
    }

    void stop() {
        if (!running) return;
        running = false;
        generation++;
        decoding = false;
        Choreographer.getInstance().removeFrameCallback(this);
        handler.removeCallbacks(tick);
        playing.stop();
        data.removeListener(this);
        recs.removeListener(this);
        // The photos stay in GPU memory until the garbage collector runs: release them now (after the last frame).
        final java.util.Set<Bitmap> gone = new java.util.HashSet<>();
        for (Slide s : new Slide[] {current, incoming, prepared}) {
            if (s == null) continue;
            gone.add(s.image);
            
        }
        if (!gone.isEmpty()) handler.postDelayed(() -> { for (Bitmap b : gone) b.recycle(); }, 1000);
        current = incoming = prepared = null;
        slides = 0;
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        worker.shutdownNow();
    }

    @Override public void onData() {
        dirty = true;
        chromeDirty = true;
        invalidate();
    }

    @Override public void onRecs() {
        if (running) prepareNext();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        w = width;
        h = height;
        k = w / 1920f;
        scene.setSize(w, h);
        content.setPosition(0, 0, w, h);
        chrome.setPosition(0, 0, w, h);
        // Without photos (the clock over the aurora).
        datePaint = Ui.text(Ui.semibold, 36 * k, 0xD9FFFFFF);
        datePaint.setTextAlign(Paint.Align.CENTER);
        clockPaint = Ui.numbers(Ui.thin, 280 * k, 0xF2FFFFFF);
        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setLetterSpacing(-0.01f);
        weatherPaint = Ui.numbers(Ui.medium, 30 * k, 0xC7FFFFFF);
        weatherDim = Ui.numbers(Ui.regular, 28 * k, 0x80FFFFFF);
        quotePaint = Ui.numbers(Ui.medium, 24 * k, 0x99FFFFFF);
        stalePaint = Ui.text(Ui.regular, 20 * k, 0x59FFFFFF);
        stalePaint.setTextAlign(Paint.Align.CENTER);
        // With photos: the corner (date, clock, prices) and the caption.
        cornerDate = Ui.numbers(Ui.semibold, 30 * k, 0xEBFFFFFF);
        cornerQuote = Ui.numbers(Ui.regular, 23 * k, 0xC7FFFFFF);
        cornerStale = Ui.text(Ui.medium, 21 * k, 0x99FFFFFF);

        clockPaint.setTextSize(280 * sizeFactor() * k);
        labelPaint = Ui.text(Ui.medium, 25 * k, 0xB8FFFFFF);
        labelPaint.setLetterSpacing(0.1f);
        titlePaint = new TextPaint(Ui.text(Ui.displayMedium, 76 * k, 0xFFFFFFFF));
        titlePaint.setLetterSpacing(0.005f);
        metaPaint = Ui.text(Ui.medium, 29 * k, 0xC7FFFFFF);
        hintPaint = Ui.text(Ui.regular, 24 * k, 0x99FFFFFF);
        metaPaint.setLetterSpacing(0.014f);
        Symbols.warmWeather(getContext(), 30 * k);   // the corner's
        Symbols.warmWeather(getContext(), 32 * k);   // under the clock
        for (Paint p : new Paint[] {cornerDate, cornerQuote, cornerStale, labelPaint, titlePaint, metaPaint, barPaint}) {
            p.setShadowLayer(18 * k, 0, 2 * k, 0x66000000);
        }
        fitPlaying();
        dirty = true;
        chromeDirty = true;
        for (Slide s : new Slide[] {current, incoming, prepared}) if (s != null) recordCaption(s);
    }

    // MARK: - Photos

    /** Your photos when they are on, otherwise the picks'. */
    private List<Recs.Pick> photos() {
        int mode = Prefs.saverBackground();
        if (mode == 1) return java.util.Collections.emptyList();
        if (mode == 2) {
            for (File file : Photos.files(getContext())) {
                if (!file.getName().equals(Prefs.saverPhoto())) continue;
                Recs.Pick p = new Recs.Pick();
                p.kind = "photo"; p.id = file.getName().hashCode(); p.photo = file;
                return java.util.Collections.singletonList(p);
            }
            return java.util.Collections.emptyList();
        }
        List<Recs.Pick> mine = Photos.picks(getContext());   // empty when off, or when My Photos leaves them all out
        return mine.isEmpty() ? recs.showcase() : mine;
    }

    private float sizeFactor() {
        int size = Prefs.saverClockSize();
        return size == 0 ? 0.75f : size == 2 ? 1.25f : 1f;
    }

    /** Rebuild the recorded overlays after changing a screensaver setting. */
    void refreshSettings() {
        String key = Prefs.saverBackground() + ":" + Prefs.saverPhoto();
        if (running && !key.equals(backgroundKey)) {
            stop();
            start();
        }
        if (w == 0 || h == 0 || clockPaint == null) return;
        clockPaint.setTextSize(280 * sizeFactor() * k);
        dirty = chromeDirty = true;
        invalidate();
    }

    /** Loads the next photo in the background (one at a time); once ready, it comes in at the right moment. */
    private void prepareNext() {
        if (!running || decoding || prepared != null) return;
        List<Recs.Pick> list = photos();
        if (list.isEmpty()) return;
        Slide last = incoming != null ? incoming : current;
        int start = 0;
        if (last != null) {
            for (int i = 0; i < list.size(); i++) {
                if (Recs.key(list.get(i)).equals(Recs.key(last.pick))) {
                    start = i + 1;
                    break;
                }
            }
        }
        // Shuffled (My Photos): from anywhere but the one showing, so the same photo never comes twice in a row.
        if (list.size() > 2 && list.get(0).photo != null && Photos.shuffled(getContext())) {
            start = (start + random.nextInt(list.size() - 1)) % list.size();
        }
        Recs.Pick pick = null;
        for (int i = 0; i < list.size() && pick == null; i++) {
            Recs.Pick p = list.get((start + i) % list.size());
            if (!failed.contains(Recs.key(p))) pick = p;
        }
        if (pick == null) {
            if (current == null) fallback = true;
            return;
        }
        if (last != null && Recs.key(pick).equals(Recs.key(last.pick))) {
            // Only one photo: the same one again, with a different motion.
            prepared = newSlide(pick, last.image, last.lightCaption, last.lightClock, last.whole);
            return;
        }
        File file = pick.photo != null ? (pick.photo.exists() ? pick.photo : null) : recs.readyImage(pick);
        if (file == null) {
            failed.add(Recs.key(pick));   // the image is gone from disk: try the next one
            prepareNext();
            return;
        }
        decoding = true;
        final int gen = generation;
        final Recs.Pick chosen = pick;
        worker.execute(() -> {
            Bitmap image = null;
            float[] light = new float[2];
            // Your portraits and panoramas whole, on black; the picks' photos and yours that fill (Photos.fills: they
            // lose little) fill the screen
            boolean whole = false;
            try {
                if (chosen.photo != null) {
                    android.graphics.BitmapFactory.Options size = new android.graphics.BitmapFactory.Options();
                    size.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeFile(file.getPath(), size);
                    whole = !Photos.fills(size.outWidth, size.outHeight);
                }
                int photoWidth = Math.min(3840, Math.max(PW, getResources().getDisplayMetrics().widthPixels));
                int photoHeight = photoWidth * 9 / 16;
                image = Backdrop.photo(file, photoWidth, photoHeight, light, whole ? 0xFF000000 : 0);
                image = Backdrop.gpu(withScrims(image, chosen.photo == null, light[0], light[1]));
            } catch (Exception | OutOfMemoryError e) {
                AppLog.w("screensaver: photo for “" + (chosen.photo != null ? chosen.photo.getName() : chosen.title) + "”: " + e.getMessage());
            }
            final Bitmap ready = image;
            final boolean shownWhole = whole;
            handler.post(() -> {
                if (gen != generation) {
                    // The screensaver closed while the photo was loading: free the memory right away.
                    if (ready != null) ready.recycle();
                    return;
                }
                decoding = false;
                if (ready == null) {
                    failed.add(Recs.key(chosen));
                    prepareNext();
                    return;
                }
                prepared = newSlide(chosen, ready, light[0], light[1], shownWhole);
                invalidate();
            });
        });
    }

    private Slide newSlide(Recs.Pick pick, Bitmap image, float lightCaption, float lightClock, boolean whole) {
        Slide s = new Slide(pick, image, lightCaption, lightClock, whole, slides++);
        if (w > 0) recordCaption(s);
        return s;
    }

    /** The prepared photo goes on screen when its turn comes (the first one right away; the others every 30 s). */
    private void advance(long up) {
        if (current == null) {
            if (prepared == null) return;
            current = prepared;
            prepared = null;
            current.startedAt = up;
            firstAt = up;
            prepareNext();
            return;
        }
        if (incoming == null && prepared != null && up >= current.startedAt + showMs) {
            incoming = prepared;
            prepared = null;
            incoming.startedAt = up;
            return;
        }
        if (incoming != null && up >= incoming.startedAt + FADE_MS) {
            Slide old = current;
            current = incoming;
            incoming = null;
            if (old.image != current.image) {
                // Once the last frame that uses them has been drawn.
                Bitmap gone = old.image;
                handler.postDelayed(() -> {
                    gone.recycle();
                }, 1000);
            }
            prepareNext();
        }
    }

    /**
     * Photo position and scale now: zoom from 1 to 1.1 (or back) and a pan toward a corner, never showing an edge. Your
     * portraits and panoramas stay still, whole.
     */
    private void place(Slide s, long up, float[] out) {
        float u = Ui.clamp((up - s.startedAt) / (float) (showMs + FADE_MS));
        float f = s.whole ? 0 : s.zoomIn ? u : 1 - u;
        float z = 1 + ZOOM * f;
        float rx = w * (z - 1) / 2, ry = h * (z - 1) / 2;
        out[0] = rx * (s.panX * f - 1);
        out[1] = ry * (s.panY * f - 1);
        out[2] = (float) w / s.image.getWidth() * z;
    }

    private void drawPhoto(Canvas c, Slide s, float[] place, float alpha) {
        if (alpha <= 0.004f) return;
        matrix.setScale(place[2], place[2]);
        matrix.postTranslate(place[0], place[1]);
        photoPaint.setAlpha(Math.round(255 * Math.min(1, alpha)));
        c.drawBitmap(s.image, matrix, photoPaint);
    }

    // MARK: - Frames: 20 per second, locked to every 3rd display frame (60 Hz)
    // Motion is slow (under half a pixel per frame). Measured on the TV: ~4 ms of GPU per frame of ours, but drawing
    // every frame, it only reaches ~50 fps (the system also composites the UI on the GPU); at 20 there's room to spare.

    @Override public void doFrame(long frameTimeNanos) {
        if (!running) return;
        if (frameTimeNanos - lastFrame >= 45_000_000L) {
            lastFrame = frameTimeNanos;
            invalidate();
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** The clock that drives the animations. */
    private long clock() {
        long up = SystemClock.uptimeMillis();
        return up;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (w == 0) return;
        long up = clock();
        long now = System.currentTimeMillis();
        if (now / 60_000 != minute) {
            minute = now / 60_000;
            clock = Ui.clock(now);
            date = Ui.date(now);
            dirty = true;
            chromeDirty = true;
        }
        if (running) advance(up);

        // The settings preview starts directly with the selected background.
        // Never show the photo-less fallback while a photo is being decoded.
        if (settingsPreview && current == null && Prefs.saverBackground() != 1) {
            SettingsBackdrop.draw(canvas, w, h);
            drawInfo(canvas, true);
            drawRates(canvas);
            return;
        }
        float first = current == null ? 0 : settingsPreview ? 1 : fadeIn(up - firstAt, FIRST_MS);
        if (current == null || first < 1) {
            if (fallback) drawFallback(canvas, up, current == null ? 1 : 1 - first);
            else canvas.drawRect(0, 0, w, h, black);
        }
        if (current == null) return;
        if (fallback && first >= 1) fallback = false;

        place(current, up, placeA);
        float e = incoming == null ? 0 : fadeIn(up - incoming.startedAt, FADE_MS);
        drawPhoto(canvas, current, placeA, first);
        if (incoming != null) {
            place(incoming, up, placeB);
            drawPhoto(canvas, incoming, placeB, e);
        }

        if (settingsPreview) {
            drawInfo(canvas, true);
            drawRates(canvas);
        } else {
            if (chromeDirty) recordChrome();
            chrome.setAlpha(first);
            chrome.draw(canvas);
        }
        drawCaptions(canvas, up);
    }

    /** What an app is playing, cut to fit the corner and the bottom line: once per title, not while recording. */
    private void fitPlaying() {
        String now = playing.text;
        if (now == null || quotePaint == null) {
            playingCorner = playingBottom = null;
            return;
        }
        fit.set(quotePaint);
        playingBottom = TextUtils.ellipsize(now, fit, w - 2 * MARGIN * k - 60 * k, TextUtils.TruncateAt.END).toString();
        playingBottomWidth = quotePaint.measureText(playingBottom);
        bottomCap = Ui.cap(quotePaint);
    }

    private void drawBars(Canvas c, float x, float base, float cap, int color, float alpha) {
        barPaint.setColor(Ui.alpha(color, alpha));
        NowPlaying.drawBars(c, x, base, cap, barPaint, true, barRect);
    }

    private static float fadeIn(long elapsed, long duration) {
        float t = Ui.clamp(elapsed / (float) duration);
        return t * t * (3 - 2 * t);
    }

    /**
     * Black scrims where there is text, stronger where the photo is bright, painted once onto the photo itself (in the
     * background): each frame draws only the photo (the TV's GPU feels every full-screen layer). With the slow zoom,
     * they move a little along with the photo, which makes no difference to the text.
     */
    private static Bitmap withScrims(Bitmap photo, boolean withCaption, float lightCaption, float lightClock) {
        int w = photo.getWidth(), h = photo.getHeight();
        Canvas c = new Canvas(photo);
        Paint p = new Paint(Paint.DITHER_FLAG);
        float caption = withCaption ? scrimStrength(lightCaption, 0.5f) : 0, corner = scrimStrength(lightClock, 0.42f);
        p.setShader(new LinearGradient(0, h, 0, h * 0.42f,
                new int[] {black(0.55f * caption), black(0.33f * caption), black(0.11f * caption), 0},
                new float[] {0, 0.35f, 0.7f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.42f, w, h, p);
        RadialGradient around = new RadialGradient(0, h, w * 0.7f,
                new int[] {black(caption), black(0.55f * caption), black(0.15f * caption), 0},
                new float[] {0, 0.4f, 0.72f, 1}, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(1, 0.62f, 0, h);
        around.setLocalMatrix(m);
        p.setShader(around);
        c.drawRect(0, h - w * 0.7f * 0.62f, w * 0.7f, h, p);
        p.setShader(new LinearGradient(0, 0, 0, h * 0.3f, new int[] {black(0.3f), black(0.075f), 0},
                new float[] {0, 0.45f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.3f, p);
        float cx = w * 0.86f, cy = h * 0.15f;
        RadialGradient clockSide = new RadialGradient(cx, cy, w * 0.36f,
                new int[] {black(corner), black(0.6f * corner), black(0.15f * corner), 0},
                new float[] {0, 0.42f, 0.75f, 1}, Shader.TileMode.CLAMP);
        Matrix mc = new Matrix();
        mc.setScale(1, 0.72f, cx, cy);
        clockSide.setLocalMatrix(mc);
        p.setShader(clockSide);
        c.drawRect(w * 0.5f, 0, w, cy + w * 0.36f * 0.72f, p);
        return photo;
    }

    private static int black(float a) {
        return Math.round(Math.max(0, Math.min(1, a)) * 255) << 24;
    }

    private static float scrimStrength(float light, float base) {
        return Math.max(base - 0.1f, Math.min(0.78f, base + (light - 0.3f) * 0.9f));
    }

    // MARK: - Corner: date and weather, glass clock, prices

    private void recordChrome() {
        Canvas c = chrome.beginRecording(w, h);
        try {
            drawInfo(c, true);
            drawRates(c);
        } finally {
            chrome.endRecording();
        }
        chromeDirty = false;
    }

    /** The same flat text layout is used over photos and the plain background. */
    private void drawInfo(Canvas c, boolean photo) {
        int position = Prefs.saverPosition();
        if (position == 0) position = photo ? 5 : 1;
        boolean left = position == 2 || position == 3;
        boolean right = position == 4 || position == 5;
        boolean bottom = position == 3 || position == 4;
        boolean showClock = Prefs.saverClock(), showDate = Prefs.saverDate();
        HomeData.Weather wx = data.weather;
        boolean showWeather = Prefs.saverWeather() && Prefs.weather() && !Double.isNaN(wx.temp);
        String temp = showWeather ? HomeData.degrees(wx.temp) : "";
        String symbol = showWeather ? Symbols.weather(wx.code, wx.isDay) : "";
        String highLow = showWeather ? HomeData.highLow(wx, "  ") : "";
        float icon = showWeather ? Symbols.width(getContext(), symbol, 32 * k) : 0;
        float weatherWidth = showWeather ? icon + 12*k + weatherPaint.measureText(temp)
                + 18*k + weatherDim.measureText(highLow) : 0;
        Rect ink = new Rect();
        clockPaint.getTextBounds(clock, 0, clock.length(), ink);
        float clockHeight = showClock ? ink.height() : 0;
        float dateHeight = showDate ? Ui.cap(datePaint) : 0;
        float weatherHeight = showWeather ? Ui.cap(weatherPaint) : 0;
        float gap = 22*k;
        int lines = (showClock ? 1 : 0) + (showDate ? 1 : 0) + (showWeather ? 1 : 0);
        if (lines == 0) return;
        float total = clockHeight + dateHeight + weatherHeight + Math.max(0, lines-1)*gap;
        float width = Math.max(ink.width(),
                Math.max(datePaint.measureText(date), weatherWidth));
        float center = left ? MARGIN*k + width/2 : right ? w-MARGIN*k-width/2 : w/2f;
        float fullHeight = ink.height() + Ui.cap(datePaint) + Ui.cap(weatherPaint) + 2*gap;
        float anchor = position == 1 ? h/2f : bottom ? h-155*k-fullHeight/2 : 80*k+fullHeight/2;
        float top = anchor-total/2;
        float y = top;
        if (showDate) {
            y += dateHeight;
            contrastText(c, date, center, y, datePaint);
            y += gap;
        }
        if (showClock) {
            contrastText(c, clock, center, y-ink.top, clockPaint);
            y += clockHeight + gap;
        }
        if (showWeather) {
            float base = y + weatherHeight;
            float x = center-weatherWidth/2;
            contrastWeather(c, symbol, x+icon/2, base-Ui.halfCap(weatherPaint), 32*k, 0xC7FFFFFF);
            x += icon+12*k;
            contrastText(c, temp, x, base, weatherPaint);
            x += weatherPaint.measureText(temp)+18*k;
            contrastText(c, highLow, x, base, weatherDim);
        }
    }

    private void recordCaption(Slide s) {
        Canvas c = s.caption.beginRecording(w, h);
        try {
            if (s.pick.photo != null) return;   // your photos have no caption
            // With the hint, the caption moves up a line: the hint takes the meta's place, 72 px from the bottom edge.
            boolean hint = Prefs.saverWatch() && s.pick.pkg != null;
            float x = MARGIN * k, metaBase = (META_BASE - (hint ? 44 : 0)) * k, titleBase = metaBase - 58 * k;
            String title = s.pick.title == null ? "" : s.pick.title;
            StaticLayout t = StaticLayout.Builder.obtain(title, 0, title.length(), titlePaint, Math.round(TITLE_W * k))
                    .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false).build();
            float originY = titleBase - t.getLineBaseline(t.getLineCount() - 1);
            float capTop = originY + t.getLineBaseline(0) - Ui.cap(titlePaint);
            c.drawText(Recs.periodLabel(), x, capTop - 30 * k, labelPaint);
            c.save();
            c.translate(x - Ui.leftBearing(titlePaint, title), originY);
            t.draw(c);
            c.restore();
            if (s.pick.meta != null && !s.pick.meta.isEmpty()) c.drawText(s.pick.meta, x, metaBase, metaPaint);
            if (hint) {
                c.drawText(Ui.trf("Press OK to watch on {app} · any other button to close", "app", Recs.serviceName(s.pick)),
                        x, META_BASE * k, hintPaint);
            }
        } finally {
            s.caption.endRecording();
        }
        s.caption.setPosition(0, 0, w, h);
    }

    /** The title whose caption shows, if it has an app on the TV; null for your photos and the clock. */
    private Recs.Pick watchable() {
        Slide s = incoming != null && SystemClock.uptimeMillis() - incoming.startedAt > 1300 ? incoming : current;
        return s == null || s.pick.photo != null || s.pick.pkg == null ? null : s.pick;
    }

    /** OK with Watch from the screensaver on: the title opens in its app, as its card does on the home screen. */
    boolean watch() {
        Recs.Pick p = watchable();
        if (p == null) return false;
        boolean opened = HomeApps.open(getContext(), HomeApps.app(p.pkg, Recs.serviceName(p), p.link), null);
        if (!opened) AppLog.w("screensaver: couldn't open “" + p.title + "” in " + p.pkg);
        return opened;
    }

    /** The caption fades out fast; the new one rises in once the photo has partly changed (like the home screen). */
    private void drawCaptions(Canvas c, long up) {
        if (!Prefs.saverCaption()) return;
        if (incoming == null) {
            float a = current.startedAt == firstAt ? fadeIn(up - firstAt - 700, 900) : 1;
            current.caption.setAlpha(a);
            current.caption.setTranslationY(14 * k * (1 - a));
            current.caption.draw(c);
            return;
        }
        long t = up - incoming.startedAt;
        float out = 1 - Ui.clamp(t / 500f);
        if (out > 0.004f) {
            current.caption.setAlpha(out);
            current.caption.setTranslationY(0);
            current.caption.draw(c);
        }
        float in = fadeIn(t - 1300, 900);
        if (in > 0.004f) {
            incoming.caption.setAlpha(in);
            incoming.caption.setTranslationY(14 * k * (1 - in));
            incoming.caption.draw(c);
        }
    }

    // MARK: - Without photos: the big clock over the aurora

    private void drawFallback(Canvas canvas, long up, float alpha) {
        float t = (up - startedAt) / 1000f;
        if (up - lastSky >= 100) {
            lastSky = up;
            scene.advance(timeOffset + t);
        }
        scene.drawBackground(canvas);
        if (dirty) {
            Canvas rc = content.beginRecording(w, h);
            try {
                drawContent(rc);
            } finally {
                content.endRecording();
            }
            dirty = false;
        }
        double phase = 2 * Math.PI * t / DRIFT_PERIOD_S;
        float dx = (float) (40 * k * Math.sin(phase)), dy = (float) (26 * k * Math.sin(2 * phase + 0.7));
        content.setTranslationX(dx);
        content.setTranslationY(dy);
        content.setAlpha(alpha);
        content.draw(canvas);
        if (playingBottom != null) {
            float bars = NowPlaying.barsWidth(bottomCap) + bottomCap * 0.6f;
            drawBars(canvas, w / 2f - (bars + playingBottomWidth) / 2 + dx, h - 92 * k + dy, bottomCap, quotePaint.getColor(), alpha);
        }
    }

    private void drawContent(Canvas c) {
        drawInfo(c, false);
        drawRates(c);
    }

    /** Draw readable overlay text over both bright and dark photographs. */
    private void contrastText(Canvas c, String text, float x, float y, Paint paint) {
        int mode = Prefs.saverReadability();
        int color = paint.getColor();
        Paint.Style style = paint.getStyle();
        float stroke = paint.getStrokeWidth();
        if (mode >= 2) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth((mode == 3 ? 5 : 3) * k);
            paint.setColor(0xD9000000);
            c.drawText(text, x, y, paint);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }
        if (mode > 0) paint.setShadowLayer((mode == 3 ? 12 : 5)*k, 0, 2*k, 0xCC000000);
        c.drawText(text, x, y, paint);
        paint.clearShadowLayer();
        paint.setStyle(style);
        paint.setStrokeWidth(stroke);
        paint.setColor(color);
    }

    private void contrastWeather(Canvas c, String symbol, float x, float y, float size, int color) {
        int mode = Prefs.saverReadability();
        if (mode == 1) {
            Symbols.draw(getContext(), c, symbol, x, y + 2*k, size * 1.08f, 0x66000000);
            Symbols.draw(getContext(), c, symbol, x, y + 3*k, size, 0x99000000);
        } else if (mode >= 2) {
            float d = (mode == 3 ? 3 : 1.6f) * k;
            for (int i = 0; i < 8; i++) {
                double angle = i * Math.PI / 4;
                Symbols.draw(getContext(), c, symbol, x + d*(float)Math.cos(angle),
                        y + d*(float)Math.sin(angle), size, 0xCC000000);
            }
        }
        Symbols.draw(getContext(), c, symbol, x, y, size, color);
    }

    private void contrastCoin(Canvas c, String coin, float x, float y, float cap, int color) {
        int mode = Prefs.saverReadability();
        if (mode == 1) {
            Glyphs.coin(getContext(), c, coin, x, y + 2*k, cap, 0x66000000);
            Glyphs.coin(getContext(), c, coin, x, y + 3*k, cap, 0x99000000);
        } else if (mode >= 2) {
            float d = (mode == 3 ? 3 : 1.6f) * k;
            for (int i = 0; i < 8; i++) {
                double angle = i * Math.PI / 4;
                Glyphs.coin(getContext(), c, coin, x + d*(float)Math.cos(angle),
                        y + d*(float)Math.sin(angle), cap, 0xCC000000);
            }
        }
        Glyphs.coin(getContext(), c, coin, x, y, cap, color);
    }

    private void drawRates(Canvas c) {
        float cx = w / 2f;
        // Currency rates along the bottom edge.
        float cap = Ui.cap(quotePaint), spacing = 56 * k, gap = 10 * k;
        int[] coins = HomeData.active();
        String[] values = new String[playingBottom != null || !Prefs.saverRates() ? 0 : HomeData.coinCount()];
        float total = spacing * (values.length - 1);
        if (playingBottom != null) {
            float bars = NowPlaying.barsWidth(bottomCap) + bottomCap * 0.6f;
            contrastText(c, playingBottom, cx - (bars + playingBottomWidth) / 2 + bars, h - 92 * k, quotePaint);
        }
        for (int i = 0; i < values.length; i++) {
            values[i] = HomeData.price(data.prices[coins[i]]);
            total += Glyphs.width(getContext(), HomeData.COINS[coins[i]], cap) + gap + quotePaint.measureText(values[i]);
        }
        float x = cx - total / 2, base = h - 92 * k;
        for (int i = 0; i < values.length; i++) {
            float gw = Glyphs.width(getContext(), HomeData.COINS[coins[i]], cap);
            contrastCoin(c, HomeData.COINS[coins[i]], x + gw / 2, base - cap / 2, cap, 0x80FFFFFF);
            x += gw + gap;
            contrastText(c, values[i], x, base, quotePaint);
            x += quotePaint.measureText(values[i]) + spacing;
        }
        String stale = HomeData.staleness(data.pricesAt, 5 * 60_000L);
        if (!stale.isEmpty() && values.length > 0) {
            if (!stale.equals(staleFor) || Ui.generation != staleGeneration) {
                staleLine = Ui.trf("prices from {ago}", "ago", stale);
                staleFor = stale;
                staleGeneration = Ui.generation;
            }
            contrastText(c, staleLine, cx, base + 38 * k, stalePaint);
        }
    }
}
