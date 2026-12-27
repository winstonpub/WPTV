package app.winstonpub.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

/**
 * Background (aurora) and glass, using the shaders in Shaders. The aurora is drawn into a ¼-scale layer, scaled up,
 * and only redrawn when it moves (advance, up to ~30 times per second); in the frames between steps the GPU just
 * reuses the layer. The glass reads the frosted aurora computed in Frost or, with a recommendation's image as the
 * background, its blurred version (setFrost).
 * If AGSL fails (it shouldn't on Android 13+), it falls back to a gradient and plain translucent glass: the home screen
 * is never left blank.
 * Without AGSL (Android 8 to 12) the glass over a photo is still glass: the photo's blurred copy (the same `int[]` the
 * shaders would read, box-averaged into a small bitmap that bilinear filtering spreads into a blur) is drawn through
 * the rounded shape, mapped to the screen so it shows what is really behind it, then the tint, the rim and a sheen
 * along the top. The small bitmaps and their pixel buffers are made once and reused; nothing is allocated per frame.
 */
final class Scene {
    final Shaders.Palette palette = new Shaders.Palette();
    private RuntimeShader aurora, glass, liquid;
    private final Frost frost = new Frost();
    private final Paint auroraPaint = new Paint();
    private final Paint glassPaint = new Paint();
    private final Paint liquidPaint = new Paint();
    private final Paint flatFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flatRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fallback = new Paint();
    private final Recording auroraNode = Recording.create("aurora");
    // The layer is drawn at a quarter size and scaled up: filtered, its soft shapes stay soft instead of stepping.
    private final Paint layerPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int w = 1, h = 1, lw = 1, lh = 1;
    private float speed = 1, baseDim, dim, time;
    private boolean auroraDirty = true, imageFrost, imageGlass;
    private Bitmap frostImage, glassA, glassB, liquidImage;
    private BitmapShader glassShaderA, liquidFrostShader, liquidImageShader;
    private final boolean withGlass;

    // --- Without AGSL: the glass drawn with bitmaps
    /** The photo's glass copy (480×270) box-averaged 8×, and its frost copy (192×108) 4×: 60×33 and 48×27. */
    private static final int SOFT = 8, SOFT_FROST = 4;
    private static final int SW = Backdrop.GW / SOFT, SH = Backdrop.GH / SOFT, SFW = Backdrop.FW / SOFT_FROST, SFH = Backdrop.FH / SOFT_FROST;
    private final Paint softPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix softMatrix = new Matrix();
    private final RectF sheenRect = new RectF();
    private final Paint liquidDecor = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Matrix decorMatrix = new Matrix();
    private android.graphics.LinearGradient liquidWash, liquidRim;
    private android.graphics.RadialGradient liquidGlow;
    private android.graphics.LinearGradient bevelLight, glint;
    private final android.graphics.Path bevelPath = new android.graphics.Path(), glintPath = new android.graphics.Path();
    private final RectF bevelOuter = new RectF(), bevelInner = new RectF(), glintBox = new RectF();
    private static final android.graphics.ColorMatrixColorFilter BEVEL_COLOR = bevelColor();
    private static android.graphics.ColorMatrixColorFilter bevelColor() {
        android.graphics.ColorMatrix saturation=new android.graphics.ColorMatrix();
        saturation.setSaturation(1.55f);
        android.graphics.ColorMatrix light=new android.graphics.ColorMatrix(new float[]{
                1.10f,0,0,0,7, 0,1.10f,0,0,7, 0,0,1.10f,0,7, 0,0,0,1,0});
        light.postConcat(saturation);
        return new android.graphics.ColorMatrixColorFilter(light);
    }

    /** Clear glass with a refracted bevel. The light in the bevel comes from the
     * background image; the polished surfaces add only neutral reflections. */
    void liquidGlass(Canvas c, RectF r, float radius) {
        if (r.isEmpty()) return;
        if (liquidWash==null) {
            liquidWash=new android.graphics.LinearGradient(0,0,0,1,
                    new int[]{0x35383c48,0x141c202a,0x35171a23},
                    new float[]{0,.48f,1},Shader.TileMode.CLAMP);
            liquidRim=new android.graphics.LinearGradient(0,0,0,1,
                    new int[]{0xf0ffffff,0x70ffffff,0x40ffffff,0xc0ffffff},
                    new float[]{0,.28f,.72f,1},Shader.TileMode.CLAMP);
            liquidGlow=new android.graphics.RadialGradient(.12f,0,0.82f,
                    new int[]{0x38ffffff,0x10ffffff,0x00ffffff},
                    new float[]{0,.35f,1},Shader.TileMode.CLAMP);
            bevelLight=new android.graphics.LinearGradient(0,0,1,1,
                    new int[]{0xeeffffff,0x36ffffff,0x12ffffff,0xaaffffff,0x35ffffff},
                    new float[]{0,.24f,.56f,.82f,1},Shader.TileMode.CLAMP);
            glint=new android.graphics.LinearGradient(0,0,1,0,
                    new int[]{0x00ffffff,0x35ffffff,0xeaffffff,0x52ffffff,0x00ffffff},
                    new float[]{0,.22f,.48f,.72f,1},Shader.TileMode.CLAMP);
        }
        float shortSide=Math.min(r.width(),r.height());
        float rad=Math.min(Math.max(radius,shortSide*.14f),shortSide*.5f);
        float band=Math.max(2,Math.min(rad*.27f,shortSide*.045f));
        BitmapShader detailed=imageGlass ? liquidImageShader : null;
        BitmapShader source=detailed!=null ? detailed : imageFrost ? (glass==null ? softShaderFrost : liquidFrostShader) : null;
        float sourceW=detailed!=null ? Backdrop.GW : glass==null ? Backdrop.FW/(float)SOFT_FROST : Backdrop.FW;
        float sourceH=detailed!=null ? Backdrop.GH : glass==null ? Backdrop.FH/(float)SOFT_FROST : Backdrop.FH;
        if (source!=null) {
            drawThrough(c,r,rad,source,sourceW,sourceH,.68f);
        }
        // Magnify the background within the curved rim to suggest refraction.
        bevelOuter.set(r);
        bevelInner.set(r);
        bevelInner.inset(band,band);
        if (source!=null && !bevelInner.isEmpty()) {
            bevelPath.reset();
            bevelPath.setFillType(android.graphics.Path.FillType.EVEN_ODD);
            bevelPath.addRoundRect(bevelOuter,rad,rad,android.graphics.Path.Direction.CW);
            bevelPath.addRoundRect(bevelInner,Math.max(1,rad-band),Math.max(1,rad-band),
                    android.graphics.Path.Direction.CW);
            int save=c.save();
            c.clipPath(bevelPath);
            c.scale(1.09f,1.15f,r.centerX(),r.centerY());
            softPaint.setColorFilter(BEVEL_COLOR);
            drawThrough(c,r,rad,source,sourceW,sourceH,.98f);
            softPaint.setColorFilter(null);
            c.restoreToCount(save);
        }
        liquidDecor.setStyle(Paint.Style.FILL);
        liquidDecor.setColor(Color.WHITE);
        decorMatrix.setScale(1,r.height());
        decorMatrix.postTranslate(0,r.top);
        liquidWash.setLocalMatrix(decorMatrix);
        liquidDecor.setShader(liquidWash);
        c.drawRoundRect(r,rad,rad,liquidDecor);
        decorMatrix.setScale(r.width(),r.height());
        decorMatrix.postTranslate(r.left,r.top);
        liquidGlow.setLocalMatrix(decorMatrix);
        liquidDecor.setShader(liquidGlow);
        c.drawRoundRect(r,rad,rad,liquidDecor);
        // A single fine bevel keeps the glass edge subtle.
        liquidDecor.setStyle(Paint.Style.STROKE);
        bevelLight.setLocalMatrix(decorMatrix);
        liquidDecor.setShader(bevelLight);
        liquidDecor.setStrokeWidth(Math.max(1,band*.18f));
        bevelOuter.set(r);
        bevelOuter.inset(band*.38f,band*.38f);
        c.drawRoundRect(bevelOuter,rad-band*.38f,rad-band*.38f,liquidDecor);
        decorMatrix.setScale(1,r.height());
        decorMatrix.postTranslate(0,r.top);
        liquidRim.setLocalMatrix(decorMatrix);
        liquidDecor.setShader(liquidRim);
        liquidDecor.setStyle(Paint.Style.STROKE);
        liquidDecor.setStrokeWidth(Math.max(1,Math.min(2,r.height()*.006f)));
        c.drawRoundRect(r,rad,rad,liquidDecor);
        // Short curved reflections on opposite corners.
        glintBox.set(r);
        glintBox.inset(band*.48f,band*.48f);
        decorMatrix.setScale(Math.max(1,rad*2.7f),1);
        decorMatrix.postTranslate(r.left,r.top);
        glint.setLocalMatrix(decorMatrix);
        liquidDecor.setShader(glint);
        liquidDecor.setStrokeWidth(Math.max(1,band*.22f));
        float gr=Math.max(1,rad-band*.48f);
        glintPath.reset();
        glintPath.moveTo(glintBox.left,glintBox.top+gr);
        bevelOuter.set(glintBox.left,glintBox.top,glintBox.left+2*gr,glintBox.top+2*gr);
        glintPath.arcTo(bevelOuter,180,90,false);
        glintPath.lineTo(Math.min(glintBox.right,glintBox.left+rad*2.7f),glintBox.top);
        c.drawPath(glintPath,liquidDecor);
        decorMatrix.setScale(Math.max(1,rad*2.7f),1);
        decorMatrix.postTranslate(r.right-rad*2.7f,r.bottom);
        glint.setLocalMatrix(decorMatrix);
        glintPath.reset();
        glintPath.moveTo(glintBox.right,glintBox.bottom-gr);
        bevelOuter.set(glintBox.right-2*gr,glintBox.bottom-2*gr,glintBox.right,glintBox.bottom);
        glintPath.arcTo(bevelOuter,0,90,false);
        glintPath.lineTo(Math.max(glintBox.left,glintBox.right-rad*2.7f),glintBox.bottom);
        c.drawPath(glintPath,liquidDecor);
        liquidDecor.setShader(null);
        liquidDecor.setStyle(Paint.Style.FILL);
    }
    private int[] softPxA, softPxB, softPxFrost;         // reused pixel buffers
    private Bitmap softA, softB, softFrost;               // reused small bitmaps
    private BitmapShader softShaderA, softShaderB, softShaderFrost;   // remade after each setPixels (a shader keeps the pixels as they were)
    private float glassMix, offX, offY;

    Scene() {
        this(true);
    }

    Scene(boolean withGlass) {
        this(withGlass, true);
    }

    Scene(boolean withGlass, boolean useShaders) {
        this.withGlass = withGlass;
        try {
            if (useShaders) {
            aurora = new RuntimeShader(Shaders.AURORA);
            glass = new RuntimeShader(Shaders.GLASS);
            liquid = new RuntimeShader(Shaders.LIQUID);
            auroraPaint.setShader(aurora);
            glassPaint.setShader(glass);
            liquidPaint.setShader(liquid);
            }
        } catch (RuntimeException | LinkageError e) {   // Android 8 to 12: no AGSL, flat look instead
            AppLog.w("shader unavailable, using gradient: " + e.getMessage());
            aurora = null;
            glass = null;
            liquid = null;
        }
        auroraNode.setUseCompositingLayer(true, layerPaint);
        flatRim.setStyle(Paint.Style.STROKE);
        flatRim.setColor(0x33FFFFFF);
        flatRim.setStrokeWidth(1.5f);
        if (glass == null) {
            sheenPaint.setStyle(Paint.Style.STROKE);
            sheenPaint.setStrokeWidth(1.5f);
        }
    }

    void setSize(int width, int height) {
        w = Math.max(1, width);
        h = Math.max(1, height);
        lw = Math.max(1, Math.round(w / 4f));
        lh = Math.max(1, Math.round(h / 4f));
        auroraNode.setPosition(0, 0, lw, lh);
        if (glass == null) {
            // The sheen fades over a fixed height from each glass's top edge, drawn with a translate: a local matrix
            // per glass would rebuild the native gradient on every draw on Android 8 to 12.
            sheenPaint.setShader(new android.graphics.LinearGradient(0, 0, 0, Math.max(1, h * 0.1f),
                    new int[] {0x66FFFFFF, 0x1AFFFFFF, 0x05FFFFFF}, new float[] {0, 0.45f, 1}, Shader.TileMode.CLAMP));
        }
        if (aurora != null) {
            aurora.setFloatUniform("res", w, h);
            aurora.setFloatUniform("layer", lw, lh);
            setFrostScale();
            if (imageGlass) liquid.setFloatUniform("imageScale", (float) Backdrop.GW / w, (float) Backdrop.GH / h);
        }
        push();
    }

    /** speed: 1 on the home screen, less on the screensaver; dim: how much to darken (0 to 1). */
    void setMotion(float speed, float dim) {
        this.speed = speed;
        baseDim = dim;
        push();
    }

    /** Call after changing `palette`. Bright palettes are dimmed a little so white text stays readable. */
    void applyPalette() {
        push();
        if (aurora == null) fallback.setShader(Ui.gradient(h, palette.color(1), palette.color(0)));
    }

    private void push() {
        dim = Math.min(0.6f, baseDim + Math.max(0, Math.min(0.22f, (palette.brightest() - 0.45f) * 0.5f)));
        if (aurora == null) return;
        aurora.setFloatUniform("speed", speed);
        aurora.setFloatUniform("dim", dim);
        palette.apply(aurora);
        advance(time);
    }

    /** Moves the aurora to `seconds`: redraws the layer on the next draw, recomputes the glass's frosted aurora now. */
    void advance(float seconds) {
        time = seconds;
        if (aurora == null) return;
        aurora.setFloatUniform("t", seconds);
        if (withGlass && (!imageFrost || !imageGlass)) {
            BitmapShader s = frost.render(seconds, speed, dim, palette.c, (float) w / h);
            if (!imageFrost) glass.setInputShader("frost", s);
            if (!imageGlass) {
                liquid.setInputShader("imageA", s);
                liquid.setInputShader("imageB", s);
                liquid.setFloatUniform("mixB", 0);
                liquid.setFloatUniform("imageScale", (float) Frost.W / w, (float) Frost.H / h);
            }
        }
        auroraDirty = true;
    }

    /** The liquid glass now shows this photo (Backdrop.GW × GH, slightly blurred). */
    void setGlassImage(int[] pixels) {
        setGlassImages(pixels, null);
    }

    /** Photo transition: both photos in the glass, blended by setGlassMix (0 = the first one). */
    void setGlassImages(int[] from, int[] to) {
        imageGlass = true;
        glassMix = 0;
        if (liquid == null) {           // no AGSL (Android 8 to 12): the bitmaps path reads small soft copies instead
            liquidImage=fill(liquidImage,from);
            liquidImageShader=linear(liquidImage);
            if (softPxA == null) softPxA = new int[SW * SH];
            if (softA == null) softA = Bitmap.createBitmap(SW, SH, Bitmap.Config.ARGB_8888);
            softShaderA = soften(from, Backdrop.GW, SOFT, SW, SH, softPxA, softA);
            if (to != null) {
                if (softPxB == null) softPxB = new int[SW * SH];
                if (softB == null) softB = Bitmap.createBitmap(SW, SH, Bitmap.Config.ARGB_8888);
                softShaderB = soften(to, Backdrop.GW, SOFT, SW, SH, softPxB, softB);
            } else {
                softShaderB = null;
            }
            return;
        }
        glassA = fill(glassA, from);
        liquidImageShader=linear(glassA);
        if (to != null) glassB = fill(glassB, to);
        glassShaderA = linear(glassA);
        liquid.setInputShader("imageA", glassShaderA);
        liquid.setInputShader("imageB", to != null ? linear(glassB) : glassShaderA);
        liquid.setFloatUniform("mixB", 0);
        liquid.setFloatUniform("imageScale", (float) Backdrop.GW / w, (float) Backdrop.GH / h);
    }

    void setGlassMix(float t) {
        glassMix = Math.max(0, Math.min(1, t));
        if (liquid != null) liquid.setFloatUniform("mixB", glassMix);
    }

    /** The liquid glass goes back to the frosted aurora. */
    void clearGlass() {
        if (!imageGlass) return;
        imageGlass = false;
        advance(time);
    }

    private static Bitmap fill(Bitmap b, int[] pixels) {
        if (b == null) b = Bitmap.createBitmap(Backdrop.GW, Backdrop.GH, Bitmap.Config.ARGB_8888);
        b.setPixels(pixels, 0, Backdrop.GW, 0, 0, Backdrop.GW, Backdrop.GH);
        return b;
    }

    private static BitmapShader linear(Bitmap b) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }

    /**
     * Box-averages `src` (stride `srcW`) by `f` on each side into `px` (`w` × `h`) and `into`, and returns a shader
     * over it (made again each time: a BitmapShader keeps the pixels as they were when it was created). Scaled up on
     * screen with bilinear filtering, the small copy reads as a wide blur. ~20k to 130k pixel reads: well under a
     * millisecond, so it can run on every step of a photo fade.
     */
    private static BitmapShader soften(int[] src, int srcW, int f, int w, int h, int[] px, Bitmap into) {
        int n = f * f;
        for (int y = 0; y < h; y++) {
            int rowBase = y * f * srcW;
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0, base = rowBase + x * f;
                for (int j = 0; j < f; j++) {
                    int i = base + j * srcW;
                    for (int k = 0; k < f; k++) {
                        int c = src[i + k];
                        r += (c >> 16) & 0xFF;
                        g += (c >> 8) & 0xFF;
                        b += c & 0xFF;
                    }
                }
                px[y * w + x] = 0xFF000000 | ((r / n) << 16) | ((g / n) << 8) | (b / n);
            }
        }
        into.setPixels(px, 0, w, 0, 0, w, h);
        return Frost.filter(new BitmapShader(into, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP), BitmapShader.FILTER_MODE_LINEAR);
    }

    /**
     * Liquid Glass in rectangle `r` (screen coordinates). band and refraction in px (the thick rim and how much it
     * bends the image), specular = rim highlight, alpha = opacity of the whole glass.
     */
    void liquid(Canvas c, RectF r, float radius, int tint, float tintAlpha, float lift, float band, float refraction,
                float specular, float alpha) {
        if (alpha <= 0.004f) return;
        if (liquid == null) {
            if (imageGlass && softShaderA != null) {
                // Mapped by what the copy covers: 270 / 8 = 33.75 rows, of which the bitmap holds 33.
                bitmapGlass(c, r, radius, softShaderA, Backdrop.GW / (float) SOFT, Backdrop.GH / (float) SOFT, softShaderB,
                        glassMix, tint, Math.max(0.5f, tintAlpha), lift, 1, specular, alpha);
            } else {
                glass(c, r, radius, tint, Math.max(0.5f, tintAlpha), 0, 0, lift, 1, alpha);
            }
            return;
        }
        liquidState.geometry(liquid,r,radius,false);
        liquidState.colors(liquid,tint,tintAlpha);
        liquidState.lift(liquid,lift);
        float b=Math.max(1,band);
        if(liquidState.band!=b) {liquid.setFloatUniform("band",b);liquidState.band=b;}
        if(liquidState.refraction!=refraction) {liquid.setFloatUniform("refraction",refraction);liquidState.refraction=refraction;}
        if(liquidState.specular!=specular) {liquid.setFloatUniform("specular",specular);liquidState.specular=specular;}
        liquidPaint.setAlpha(Math.round(255 * Math.min(1, alpha)));
        c.drawRect(r.left - 1, r.top - 1, r.right + 1, r.bottom + 1, liquidPaint);
        liquidPaint.setAlpha(255);
    }

    /** The glass now reads the blurred background image (Backdrop.FW × FH, ARGB). */
    void setFrost(int[] pixels) {
        imageFrost = true;
        if (glass == null) {            // as above: a small soft copy for the bitmaps path (also mid-fade, every step)
            if (softPxFrost == null) softPxFrost = new int[SFW * SFH];
            if (softFrost == null) softFrost = Bitmap.createBitmap(SFW, SFH, Bitmap.Config.ARGB_8888);
            softShaderFrost = soften(pixels, Backdrop.FW, SOFT_FROST, SFW, SFH, softPxFrost, softFrost);
            return;
        }
        if (frostImage == null) frostImage = Bitmap.createBitmap(Backdrop.FW, Backdrop.FH, Bitmap.Config.ARGB_8888);
        frostImage.setPixels(pixels, 0, Backdrop.FW, 0, 0, Backdrop.FW, Backdrop.FH);
        BitmapShader s = new BitmapShader(frostImage, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        liquidFrostShader=s;
        glass.setInputShader("frost", s);
        setFrostScale();
    }

    /** Back to the frosted aurora. */
    void clearFrost() {
        if (!imageFrost) return;
        imageFrost = false;
        setFrostScale();
        advance(time);
    }

    /** True where the glass is drawn by shaders (Android 13+); without them a plain color needs no image pass. */
    boolean shaded() {
        return glass != null;
    }

    /** The current blurred image (so the bottom drawer can blur the background), or null with the aurora. */
    Bitmap frostImage() {
        return imageFrost ? frostImage : null;
    }

    // RuntimeShader invalidates its native shader on uniform writes. Keep the last values
    // for each shader and only send uniforms that actually changed.
    private final UniformState glassState=new UniformState(), liquidState=new UniformState();
    private static final class UniformState {
        float cx=Float.NaN,cy,hw,hh,radius,top,invX,invY,depthX,depthY,depthZ,depthW;
        int tint,glow;
        float tintAlpha=Float.NaN,glowAlpha=Float.NaN,lift=Float.NaN,body=Float.NaN;
        float band=Float.NaN,refraction=Float.NaN,specular=Float.NaN;
        void geometry(RuntimeShader shader,RectF r,float rad,boolean full) {
            float x=r.centerX(),y=r.centerY(),w=r.width()/2,h=r.height()/2;
            if(cx!=x || cy!=y) {shader.setFloatUniform("center",x,y);cx=x;cy=y;}
            if(hw!=w || hh!=h || Float.isNaN(invX)) {
                shader.setFloatUniform("halfSize",w,h);hw=w;hh=h;
                if(full) {
                    invX=1/Math.max(w,1);invY=1/Math.max(h,1);
                    shader.setFloatUniform("invHalf",invX,invY);
                    float inner=Math.min(w,h);
                    depthX=1/Math.max(inner*.6f,1);depthY=Math.min(24,inner*.5f);
                    depthZ=1/Math.max(inner*.9f,1);depthW=1/Math.max(r.height(),1);
                    shader.setFloatUniform("depth",depthX,depthY,depthZ,depthW);
                } else invX=0;
            }
            float clipped=full?rad:Math.min(rad,Math.min(r.width(),r.height())/2);
            if(radius!=clipped) {shader.setFloatUniform("radius",clipped);radius=clipped;}
            if(full && top!=r.top) {shader.setFloatUniform("top",r.top);top=r.top;}
        }
        void colors(RuntimeShader shader,int color,float alpha) {
            if(tintAlpha!=alpha || tint!=color) {
                shader.setFloatUniform("tint",Color.red(color)/255f,Color.green(color)/255f,Color.blue(color)/255f,alpha);
                tint=color;tintAlpha=alpha;
            }
        }
        void lift(RuntimeShader shader,float value) {
            if(lift!=value) {shader.setFloatUniform("lift",value);lift=value;}
        }
    }

    /** Offset (px) of the layer that will draw glass, if it was moved on screen without being redrawn. */
    void setOffset(float x, float y) {
        if(offX==x && offY==y) return;
        offX = x;
        offY = y;
        if (glass != null) glass.setFloatUniform("offset", x, y);
        if (liquid != null) liquid.setFloatUniform("offset", x, y);
    }

    private void setFrostScale() {
        if (glass == null) return;
        if (imageFrost) glass.setFloatUniform("frostScale", (float) Backdrop.FW / w, (float) Backdrop.FH / h);
        else glass.setFloatUniform("frostScale", (float) Frost.W / w, (float) Frost.H / h);
    }

    void drawBackground(Canvas c) {
        if (aurora == null) {
            if (fallback.getShader() == null) applyPalette();
            c.drawRect(0, 0, w, h, fallback);
            return;
        }
        if (auroraDirty) {
            Canvas rc = auroraNode.beginRecording(lw, lh);
            try {
                rc.drawPaint(auroraPaint);
            } finally {
                auroraNode.endRecording();
            }
            auroraDirty = false;
        }
        c.save();
        c.scale((float) w / lw, (float) h / lh);
        auroraNode.draw(c);
        c.restore();
    }

    /**
     * Glass in rectangle `r` (screen coordinates, no canvas transform: the shader uses the real position).
     * body = 1: full glass; body = 0: just the light rim, on top of something already drawn.
     */
    void glass(Canvas c, RectF r, float radius, int tint, float tintAlpha, int glow, float glowAlpha, float lift, float body) {
        glass(c, r, radius, tint, tintAlpha, glow, glowAlpha, lift, body, 1);
    }

    /** Same, with an opacity (0 to 1) for the whole glass. */
    void glass(Canvas c, RectF r, float radius, int tint, float tintAlpha, int glow, float glowAlpha, float lift, float body, float alpha) {
        if (alpha <= 0.004f) return;
        if (glass == null) {
            if (imageFrost && softShaderFrost != null) {
                bitmapGlass(c, r, radius, softShaderFrost, Backdrop.FW / (float) SOFT_FROST, Backdrop.FH / (float) SOFT_FROST, null, 0,
                        tint, Math.max(0.35f, tintAlpha), lift, body, 1, alpha);
                return;
            }
            if (body > 0) {
                flatFill.setColor(Ui.alpha(tint | 0xFF000000, Math.max(0.35f, tintAlpha)));
                c.drawRoundRect(r, radius, radius, flatFill);
            }
            c.drawRoundRect(r, radius, radius, flatRim);
            return;
        }
        glassState.geometry(glass,r,radius,true);
        glassState.colors(glass,tint,tintAlpha);
        if(glassState.glow!=glow || glassState.glowAlpha!=glowAlpha) {
            glass.setFloatUniform("glow",Color.red(glow)/255f,Color.green(glow)/255f,Color.blue(glow)/255f,glowAlpha);
            glassState.glow=glow;glassState.glowAlpha=glowAlpha;
        }
        glassState.lift(glass,lift);
        if(glassState.body!=body) {glass.setFloatUniform("body",body);glassState.body=body;}
        glassPaint.setAlpha(Math.round(255 * Math.min(1, alpha)));
        c.drawRect(r.left - 1, r.top - 1, r.right + 1, r.bottom + 1, glassPaint);
        glassPaint.setAlpha(255);
    }

    /**
     * The glass without shaders: the soft copy `a` (`aw` × `ah`; blended with `b` by `mix` during a photo change)
     * stretched to the screen and drawn through the rounded rectangle, minus the layer's offset, so the glass shows
     * what is really behind it; then the same tint as the flat fill, a faint lift, the rim and a sheen on the top
     * edge. The paints and matrices are reused: nothing is allocated here.
     */
    private void bitmapGlass(Canvas c, RectF r, float radius, BitmapShader a, float aw, float ah, BitmapShader b, float mix,
                             int tint, float tintAlpha, float lift, float body, float specular, float alpha) {
        radius = Math.min(radius, Math.min(r.width(), r.height()) / 2);
        if (body > 0) {
            drawThrough(c, r, radius, a, aw, ah, alpha * body);
            if (b != null && mix > 0.004f) drawThrough(c, r, radius, b, aw, ah, alpha * body * mix);
            // The tint and the lift in one pass (fill rate is what this GPU runs out of): the lift pulls the tint a
            // little toward white instead of a second full-area fill.
            int tinted = lift > 0.001f ? blend(tint | 0xFF000000, 0xFFFFFFFF, Math.min(0.25f, lift * 2)) : tint | 0xFF000000;
            flatFill.setColor(Ui.alpha(tinted, tintAlpha * alpha * body));
            c.drawRoundRect(r, radius, radius, flatFill);
        }
        flatRim.setAlpha(Math.round(0x33 * alpha));
        c.drawRoundRect(r, radius, radius, flatRim);
        flatRim.setAlpha(0x33);
        if (specular > 0.001f) {
            sheenPaint.setAlpha(Math.round(255 * Math.min(1, specular) * alpha));
            c.save();
            c.translate(0, r.top);
            sheenRect.set(r.left, 0, r.right, r.height());
            c.drawRoundRect(sheenRect, radius, radius, sheenPaint);
            c.restore();
        }
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** `shader` (covering `bw` × `bh` of its bitmap's scale) stretched over the screen, inside the rounded rectangle. */
    private void drawThrough(Canvas c, RectF r, float radius, BitmapShader shader, float bw, float bh, float alpha) {
        softMatrix.setScale(w / bw, h / bh);
        softMatrix.postTranslate(-offX, -offY);
        shader.setLocalMatrix(softMatrix);
        softPaint.setShader(shader);
        softPaint.setAlpha(Math.round(255 * Math.max(0, Math.min(1, alpha))));
        c.drawRoundRect(r, radius, radius, softPaint);
        softPaint.setShader(null);
    }
}
