package app.winstonpub.tv;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import java.util.Calendar;
import java.util.Locale;

/** Alternative home surfaces. Geometry uses the same 1920 x 1080 reference frame as HomeView. */
final class HomeDesign {
    final RectF apps = new RectF(), play = new RectF();
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint ink = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private boolean library;
    // Both the settings preview and launcher draw on the UI thread in :home.
    // Share one sampled copy per resource, including across layout changes.
    private static Bitmap mountains, sunset;
    private boolean cinema;
    private LinearGradient shade;
    private int shadeHeight;
    private final Path clip = new Path();
    int accent() { return Accent.EDGE[Prefs.accent()]; }
    private Context context;
    private static final int WHITE = Color.WHITE, DIM = 0xffc7cfda, BLACK = 0xff101115;
    private static final String[] DAYS = {"Пн","Вт","Ср","Чт","Пт","Сб","Вс"};

    // The existing TV banner contains both the ribbon and the wordmark. Keep only
    // the original ribbon in the header, in the banner's native coordinate system.
    private static Bitmap banner;
    private static final Rect BANNER_BOUNDS = new Rect(0,0,1672,941);
    private final Path ribbon = new Path();
    private final Matrix ribbonMatrix = new Matrix();
    private LinearGradient spectrum = new LinearGradient(0,0,1,0,
            new int[]{0xff19e3fb,0xff6486ff,0xffd953ff},null,Shader.TileMode.CLAMP);

    void initBrand(Context ctx) {
        if (banner==null) {
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inSampleSize=2;
            banner=BitmapFactory.decodeResource(ctx.getResources(),R.drawable.wptv_launcher_banner,opts);
        }
        ribbon.moveTo(179,461);
        ribbon.cubicTo(55,354,160,243,259,259);
        ribbon.cubicTo(328,271,336,333,369,444);
        ribbon.lineTo(425,335);
        ribbon.cubicTo(454,277,525,276,552,341);
        ribbon.lineTo(585,426);
        ribbon.lineTo(595,347);
        ribbon.cubicTo(602,289,650,265,695,296);
        ribbon.lineTo(831,381);
        ribbon.cubicTo(870,405,868,455,832,482);
        ribbon.lineTo(638,602);
        ribbon.cubicTo(589,625,538,595,521,543);
        ribbon.lineTo(476,405);
        ribbon.lineTo(439,509);
        ribbon.cubicTo(400,619,307,626,274,531);
        ribbon.lineTo(205,337);
        ribbon.cubicTo(186,285,144,305,129,367);
        ribbon.quadTo(128,416,179,461);
        ribbon.close();
        ribbon.moveTo(636,537);
        ribbon.lineTo(792,438);
        ribbon.quadTo(803,430,791,422);
        ribbon.lineTo(659,339);
        ribbon.quadTo(645,421,636,537);
        ribbon.close();
        ribbon.setFillType(Path.FillType.EVEN_ODD);
    }

    void brand(Canvas c,float k,float cx,float cy,float width) {
        if (banner==null || width<=0 || k<=0) return;
        c.save();
        c.translate(cx*k,cy*k);
        float scale=width*k/740;
        c.scale(scale,scale);
        c.translate(-490,-433);
        c.clipPath(ribbon);
        brush.setColor(WHITE);
        c.drawBitmap(banner,null,BANNER_BOUNDS,brush);
        c.restore();
    }

    private int gradientAccent = -1;
    private void spectrumColors(int edge,int dark) {
        if (gradientAccent==edge) return;
        gradientAccent=edge;
        spectrum=new LinearGradient(0,0,1,0,new int[]{dark,edge,dark},null,Shader.TileMode.CLAMP);
    }

    private void gradient(Canvas c,RectF r,float radius,float stroke) {
        // A zero-width progress bar produces a singular shader matrix.
        if (r.isEmpty() || !Float.isFinite(r.width()) || !Float.isFinite(r.height())) return;
        int selected=Prefs.accent();
        int edge=Accent.EDGE[selected];
        int dark=Accent.FILL[selected];
        spectrumColors(edge,dark);
        ribbonMatrix.setScale(r.width(),1);
        ribbonMatrix.postTranslate(r.left,0);
        spectrum.setLocalMatrix(ribbonMatrix);
        brush.setShader(spectrum);
        brush.setColor(WHITE);
        if (stroke>0) {
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(stroke);
        }
        c.drawRoundRect(r,radius,radius,brush);
        brush.setShader(null);
        brush.setStyle(Paint.Style.FILL);
    }

    void configure(Context ctx, boolean cinema, boolean side) {
        context = ctx.getApplicationContext();
        library = side;
        this.cinema = cinema;
        shade = null;
        if ((cinema && mountains==null) || (side && sunset==null)) {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 2;
            if (cinema) mountains=BitmapFactory.decodeResource(ctx.getResources(),R.drawable.cinema_alps,opts);
            else sunset=BitmapFactory.decodeResource(ctx.getResources(),R.drawable.library_sunset,opts);
        }
    }

    private static void set(RectF r, float k, float x, float y, float w, float h) {
        r.set(x*k, y*k, (x+w)*k, (y+h)*k);
    }

    void layout(float k, RectF[] nav, int buttons, RectF[] tabs, int count, int selected, boolean clock) {
        float end = clock || library ? 1850 : 1690;
        float slot = Math.min(library ? 96 : 84, (library ? 402 : end-1200) / Math.max(1,buttons));
        for (int i=0; i<buttons; i++) {
            float x = library ? 16+i*slot : end-(buttons-i)*slot;
            float size = Math.min(slot-8, library ? 76 : 62);
            set(nav[3+i],k,x+(slot-size)/2,(library ? 963 : 60)-size/2,size,size);
        }
        if (library) {
            for (int i=0; i<3; i++) set(nav[i],k,22,183+i*125,388,104);
            set(apps,k,22,558,388,104);
            set(play,k,476,344,336,84);
        } else {
            float x=226;
            for (int i=0; i<3; i++) {
                float width = i==0 ? 138 : i==1 ? 390 : 216;
                set(nav[i],k,x,20,width,80);
                x += width+14;
            }
            set(play,k,76,362,344,88);
        }
        int visible = library ? 4 : 5;
        int first = Math.max(0, Math.min(selected-1,count-visible));
        float step = (library ? 1420 : 1760) / (float)visible;
        for (int i=0; i<count; i++) {
            if (i<first || i>=first+visible) tabs[i].setEmpty();
            else set(tabs[i],k,(library ? 462 : 72)+(i-first)*step,library ? 118 : 142,step-18,68);
        }
    }

    void background(Canvas c, int width, int height, boolean fallback) {
        if (width<=0 || height<=0) return;
        if (cinema && mountains != null && fallback) {
            box.set(0,0,width,height);
            brush.setColor(WHITE);
            c.drawBitmap(mountains,null,box,brush);
        }
        c.drawColor(library ? (fallback ? 0xff101013 : 0xc6111216) : 0x44020e21);
        if (shade==null || shadeHeight!=height) {
            shadeHeight=height;
            shade=new LinearGradient(0,0,0,height,0x22000000,library ? 0x66101011 : 0xb8000e1e, Shader.TileMode.CLAMP);
        }
        brush.setShader(shade);
        c.drawRect(0,0,width,height,brush);
        brush.setShader(null);
    }

    private void label(Canvas c, String text, float x, float y, float size, float width, int color, boolean center) {
        label(c,text,x,y,size,width,color,center,Ui.semibold);
    }

    private void label(Canvas c, String text, float x, float y, float size, float width, int color,
                       boolean center, android.graphics.Typeface face) {
        if (TextUtils.isEmpty(text) || width<=0) return;
        ink.setTypeface(face);
        ink.setTextSize(size);
        ink.setColor(color);
        ink.setTextAlign(center ? Paint.Align.CENTER : Paint.Align.LEFT);
        float measured = ink.measureText(text);
        if (measured>width) ink.setTextSize(Math.max(size*.73f,size*width/measured));
        if (ink.measureText(text)>width) text = TextUtils.ellipsize(text,ink,width,TextUtils.TruncateAt.END).toString();
        c.drawText(text,x,y-(ink.ascent()+ink.descent())*.5f,ink);
    }

    private void panel(Canvas c, RectF r, float radius, int color, int edge, float stroke) {
        brush.setColor(color);
        c.drawRoundRect(r,radius,radius,brush);
        if (stroke<=0) return;
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeWidth(stroke);
        brush.setColor(edge);
        c.drawRoundRect(r,radius,radius,brush);
        brush.setStyle(Paint.Style.FILL);
    }

    void outline(Canvas c, RectF r, float k) {
        gradient(c,r,18*k,6*k);
    }

    void caption(Canvas c, RectF r, float k, String title, String meta, float focus) {
        label(c,title,r.left,r.bottom+23*k,26*k,r.width(),focus>.1f ? accent() : WHITE,false);
        if (focus>.1f && !TextUtils.isEmpty(meta)) {
            box.set(r.left,r.bottom-55*k,r.right,r.bottom);
            panel(c,box,12*k,0xdd101016,0,0);
            label(c,meta,r.centerX(),box.centerY(),22*k,r.width()-24*k,WHITE,true);
        }
    }

    void header(Canvas c, float k, String time, int mode, boolean appsFocus, boolean shelf) {
        if (library) {
            brush.setColor(0xe9121215);
            c.drawRect(0,0,430*k,1080*k,brush);
            brush.setColor(0x44ffffff);
            c.drawRect(428*k,0,430*k,1080*k,brush);
            brand(c,k,215,89,222);
            tab(c,k,apps,"Приложения",3,shelf,appsFocus ? 1 : 0);
            if (mode!=0) label(c,mode==1 ? Ui.tr("Continue Watching") : Ui.tr("Picks"),465*k,58*k,54*k,1100*k,WHITE,false);
        } else {
            brand(c,k,137,61,148);
        }
        label(c,time,1782*k,60*k,36*k,152*k,WHITE,true);
    }

    private LinearGradient indicator;
    private int indicatorColor;
    private final Matrix indicatorMatrix = new Matrix();
    private final Path lightLine = new Path();
    private LinearGradient cinemaIndicator;
    private int cinemaIndicatorColor;
    private static final float[] LIGHT_HEIGHTS={18,11,7,4.2f,2.4f};
    private static final int[] LIGHT_OPACITY={55,125,215,255,255};
    private final float[] lineHsv=new float[3];
    private LinearGradient navGlow;
    private int navGlowColor;
    private final Matrix navMatrix = new Matrix();
    private final RectF navBar = new RectF();
    private final Path navDiamond = new Path();
    private RadialGradient selectionGlow;
    private int selectionGlowColor;
    private final Matrix selectionGlowMatrix = new Matrix();

    // Both navigation rows share the accent. The focused level adds a diamond.
    void navigationLine(Canvas c,float k,RectF r,boolean diamond) {
        navigationLine(c,k,r,diamond,1);
    }

    void navigationLine(Canvas c,float k,RectF r,boolean diamond,float opacity) {
        navigationLine(c,k,r,diamond,opacity,false);
    }

    void selectionLine(Canvas c,float k,RectF r,float opacity) {
        navigationLine(c,k,r,true,opacity,true);
    }

    private void navigationLine(Canvas c,float k,RectF r,boolean diamond,float opacity,boolean cardEdge) {
        if (k<=0 || r.width()<=12*k || opacity<=0) return;
        opacity=Math.min(1,opacity);
        int color=Accent.EDGE[Prefs.accent()];
        if (navGlow==null || navGlowColor!=color) {
            navGlowColor=color;
            int vivid=color | 0xff000000;
            int clear=vivid & 0x00ffffff;
            int soft=(vivid & 0x00ffffff) | 0xb0000000;
            navGlow=new LinearGradient(0,0,1,0,
                    new int[]{clear,soft,vivid,vivid,soft,clear},
                    new float[]{0,.10f,.24f,.76f,.90f,1},Shader.TileMode.CLAMP);
        }
        float half=cardEdge ? r.width()*.36f : Math.min(r.width()*.38f,100*k);
        float y=cardEdge ? r.bottom : r.bottom-4*k, x=r.centerX();
        if (cardEdge) {
            if (selectionGlow==null || selectionGlowColor!=color) {
                selectionGlowColor=color;
                selectionGlow=new RadialGradient(0,0,1,
                        new int[]{color | 0xff000000,(color & 0x00ffffff) | 0x75000000,color & 0x00ffffff},
                        new float[]{0,.48f,1},Shader.TileMode.CLAMP);
            }
            selectionGlowMatrix.setScale(half,12*k);
            selectionGlowMatrix.postTranslate(x,y+5*k);
            selectionGlow.setLocalMatrix(selectionGlowMatrix);
            brush.setColor(WHITE);
            brush.setShader(selectionGlow);
            brush.setAlpha(Math.round(120*opacity));
            navBar.set(x-half,y-7*k,x+half,y+17*k);
            c.drawOval(navBar,brush);
            brush.setShader(null);
            brush.setAlpha(255);
        }
        navMatrix.setScale(2*half,1);
        navMatrix.postTranslate(x-half,0);
        navGlow.setLocalMatrix(navMatrix);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(WHITE);
        brush.setShader(navGlow);
        float gap=diamond ? (cardEdge ? 15 : 10)*k : 0;
        for (int i=3;i>=0;i--) {
            float h=(cardEdge ? 4+3*i : 3+3*i)*k;
            brush.setAlpha(Math.round((i==3 ? 18 : i==2 ? 35 : i==1 ? 80 : 255)*opacity));
            navBar.set(x-half,y-h/2,x-gap,y+h/2);
            if (navBar.width()>0) c.drawRoundRect(navBar,h/2,h/2,brush);
            navBar.set(x+gap,y-h/2,x+half,y+h/2);
            if (navBar.width()>0) c.drawRoundRect(navBar,h/2,h/2,brush);
        }
        brush.setShader(null);
        brush.setAlpha(255);
        if (diamond && half>12*k) {
            navDiamond.reset();
            float d=(cardEdge ? 10 : 5.5f)*k;
            navDiamond.moveTo(x,y-d);
            navDiamond.lineTo(x+d,y);
            navDiamond.lineTo(x,y+d);
            navDiamond.lineTo(x-d,y);
            navDiamond.close();
            brush.setColor(color | 0xff000000);
            brush.setAlpha(Math.round(55*opacity));
            c.save();
            c.scale(1.7f,1.7f,x,y);
            c.drawPath(navDiamond,brush);
            c.restore();
            brush.setColor(mixLight(color,.70f));
            brush.setAlpha(Math.round(255*opacity));
            c.drawPath(navDiamond,brush);
            brush.setAlpha(255);
        }
    }
    private LinearGradient buttonRim, buttonFill;
    private int buttonAccent;
    private final Matrix buttonMatrix = new Matrix();
    private final RectF buttonHalo = new RectF();
    private LinearGradient cardSurface, cardRim;
    private int cardAccent;

    void cinemaCard(Canvas c, RectF r, float radius) {
        if (r.isEmpty()) return;
        int index=Prefs.accent(), edge=Accent.EDGE[index], dark=Accent.FILL[index];
        if (cardSurface==null || cardAccent!=edge) {
            cardAccent=edge;
            cardSurface=new LinearGradient(0,0,0,1,
                    new int[]{0xe6000000 | mixLight(dark,.12f) & 0x00ffffff,
                            0xf0181c27,0xf0121520},null,Shader.TileMode.CLAMP);
            cardRim=new LinearGradient(0,0,0,1,
                    new int[]{(edge & 0x00ffffff) | 0xb0000000,
                            (edge & 0x00ffffff) | 0x30000000,0x354b5365},null,Shader.TileMode.CLAMP);
        }
        buttonMatrix.setScale(1,r.height());
        buttonMatrix.postTranslate(0,r.top);
        cardSurface.setLocalMatrix(buttonMatrix);
        cardRim.setLocalMatrix(buttonMatrix);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(WHITE);
        brush.setShader(cardSurface);
        c.drawRoundRect(r,radius,radius,brush);
        brush.setShader(cardRim);
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeWidth(Math.max(1,radius*.055f));
        c.drawRoundRect(r,radius,radius,brush);
        brush.setShader(null);
        brush.setStyle(Paint.Style.FILL);
    }

    void cinemaButton(Canvas c, RectF r, float radius, float k, float focus) {
        if (r.isEmpty()) return;
        int index=Prefs.accent(), edge=Accent.EDGE[index], dark=Accent.FILL[index];
        if (buttonRim==null || buttonAccent!=edge) {
            buttonAccent=edge;
            buttonRim=new LinearGradient(0,0,0,1,
                    new int[]{mixLight(edge,.32f),edge,dark},null,Shader.TileMode.CLAMP);
            buttonFill=new LinearGradient(0,0,0,1,
                    new int[]{mixLight(dark,.13f),dark},null,Shader.TileMode.CLAMP);
        }
        float f=Math.max(0,Math.min(1,focus));
        brush.setShader(null);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(0x70202632);
        c.drawRoundRect(r,radius,radius,brush);
        buttonMatrix.setScale(1,r.height());
        buttonMatrix.postTranslate(0,r.top);
        buttonFill.setLocalMatrix(buttonMatrix);
        brush.setShader(buttonFill);
        brush.setColor(WHITE);
        brush.setAlpha(Math.round(225*f));
        c.drawRoundRect(r,radius,radius,brush);
        brush.setShader(null);
        if (f>.01f) {
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(3*k);
            brush.setColor(edge);
            for (int i=3;i>=1;i--) {
                buttonHalo.set(r);
                buttonHalo.inset(-i*2*k,-i*2*k);
                brush.setAlpha(Math.round((12+(3-i)*10)*f));
                c.drawRoundRect(buttonHalo,radius+i*2*k,radius+i*2*k,brush);
            }
        }
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeWidth((1.5f+2*f)*k);
        buttonRim.setLocalMatrix(buttonMatrix);
        brush.setColor(WHITE);
        brush.setShader(buttonRim);
        brush.setAlpha(Math.round(110+145*f));
        c.drawRoundRect(r,radius,radius,brush);
        brush.setShader(null);
        brush.setStyle(Paint.Style.FILL);
        brush.setAlpha(255);
    }

    private static int mixLight(int color, float amount) {
        int r=(int)(Color.red(color)+(255-Color.red(color))*amount);
        int g=(int)(Color.green(color)+(255-Color.green(color))*amount);
        int b=(int)(Color.blue(color)+(255-Color.blue(color))*amount);
        return Color.rgb(r,g,b);
    }

    // A tapered light with a soft halo. All layers use the selected accent and
    // ordinary gradients so the indicator also works on software Canvas.
    void cinemaLine(Canvas c,float k,RectF r) {
        cinemaLine(c,k,r,1);
    }

    void cinemaLine(Canvas c,float k,RectF r,float opacity) {
        if (k<=0 || r.width()<=12*k || opacity<=0) return;
        int color=Accent.EDGE[Prefs.accent()];
        if (cinemaIndicator==null || cinemaIndicatorColor!=color) {
            cinemaIndicatorColor=color;
            Color.colorToHSV(color,lineHsv);
            lineHsv[1]=Math.max(.78f,lineHsv[1]);
            lineHsv[2]=1;
            int vivid=Color.HSVToColor(lineHsv);
            int clear=vivid & 0x00ffffff;
            int soft=(vivid & 0x00ffffff) | 0x99000000;
            cinemaIndicator=new LinearGradient(0,0,1,0,
                    new int[]{clear,soft,vivid,mixLight(vivid,.55f),vivid,soft,clear},
                    new float[]{0f,.16f,.36f,.5f,.64f,.84f,1f},Shader.TileMode.CLAMP);
        }
        float left=r.left+4*k, right=r.right-4*k, mid=(left+right)*.5f;
        float y=r.bottom-5*k, span=right-left;
        indicatorMatrix.setScale(span,1);
        indicatorMatrix.postTranslate(left,0);
        cinemaIndicator.setLocalMatrix(indicatorMatrix);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(WHITE);
        brush.setShader(cinemaIndicator);
        for (int i=0;i<LIGHT_HEIGHTS.length;i++) {
            float h=LIGHT_HEIGHTS[i]*k;
            brush.setAlpha(Math.round(LIGHT_OPACITY[i]*Math.min(1,opacity)));
            lightLine.reset();
            lightLine.moveTo(left,y);
            lightLine.cubicTo(left+span*.22f,y-h*.28f,mid-span*.19f,y-h,mid,y-h);
            lightLine.cubicTo(mid+span*.19f,y-h,right-span*.22f,y-h*.28f,right,y);
            lightLine.cubicTo(right-span*.22f,y+h*.28f,mid+span*.19f,y+h,mid,y+h);
            lightLine.cubicTo(mid-span*.19f,y+h,left+span*.22f,y+h*.28f,left,y);
            lightLine.close();
            c.drawPath(lightLine,brush);
        }
        brush.setShader(null);
        brush.setAlpha(255);
    }

    private void activeLine(Canvas c,float k,RectF r) {
        if (r.width()<=8*k || k<=0) return;
        int color=Accent.EDGE[Prefs.accent()];
        if (indicator==null || indicatorColor!=color) {
            indicatorColor=color;
            int transparent=color & 0x00ffffff;
            int soft=(color & 0x00ffffff) | 0x66000000;
            indicator=new LinearGradient(0,0,1,0,
                    new int[]{transparent,soft,color,color,soft,transparent},
                    new float[]{0f,.19f,.42f,.58f,.81f,1f},Shader.TileMode.CLAMP);
        }
        float left=r.left+4*k, width=r.width()-8*k;
        indicatorMatrix.setScale(width,1);
        indicatorMatrix.postTranslate(left,0);
        indicator.setLocalMatrix(indicatorMatrix);
        brush.setShader(indicator);
        brush.setColor(WHITE);
        c.drawRoundRect(left,r.bottom-7*k,left+width,r.bottom+2*k,4*k,4*k,brush);
        brush.setShader(null);
    }

    void tab(Canvas c,float k,RectF r,String name,int index,boolean selected,float focus) {
        boolean on = focus>.15f;
        boolean side = library && index>=0;
        if (side || index<0 || on && !cinema) {
            int color = selected && library ? (Accent.FILL[Prefs.accent()]) : on ? Accent.FILL[Prefs.accent()] : index<0 ? 0x551d2430 : 0;
            panel(c,r,20*k,color,on ? (selected && library ? WHITE : accent()) : 0x44ffffff,on ? 4*k : index<0 ? 1.5f*k : 0);
        }
        if (selected && library) {
            gradient(c,r,20*k,side ? 0 : 3*k);
            if (side && on) panel(c,r,20*k,0,WHITE,4*k);
        }
        int fg = selected && side ? 0xff080726 : on || selected || side ? WHITE : DIM;
        if (side) {
            float x = r.left+55*k, y = r.centerY();
            if (index==0) {
                brush.setColor(fg);
                brush.setStyle(Paint.Style.STROKE);
                brush.setStrokeWidth(4*k);
                c.drawCircle(x,y,21*k,brush);
                c.drawLine(x,y,x,y-14*k,brush);
                c.drawLine(x,y,x+12*k,y+4*k,brush);
                brush.setStyle(Paint.Style.FILL);
            } else Symbols.draw(context,c,index==1 ? "play" : index==2 ? "live_tv" : "apps",x,y,38*k,fg);
            if (index==1 && name.contains(" ")) {
                int gap=name.indexOf(' ');
                label(c,name.substring(0,gap),r.left+105*k,y-19*k,33*k,268*k,fg,false);
                label(c,name.substring(gap+1),r.left+105*k,y+19*k,33*k,268*k,fg,false);
            } else label(c,name,r.left+105*k,y,33*k,265*k,fg,false);
        } else {
            boolean prominent=cinema && index>=0 && selected;
            label(c,name,r.centerX(),r.centerY(),(prominent?34:31)*k,r.width()-20*k,fg,true,
                    prominent ? Ui.bold : Ui.semibold);
            if (selected && !library) {
                if (!cinema || index<0) activeLine(c,k,r);
            }
        }
    }

    void feature(Canvas c,float k,Bitmap art,String title,float progress,String left,boolean focus) {
        float x=play.left;
        if (art!=null && !art.isRecycled()) {
            float y = (library ? 118 : 112)*k;
            box.set((library ? 818 : 685)*k,y,1920*k,544*k);
            c.save();
            c.clipRect(box);
            float scale=Math.max(box.width()/art.getWidth(),box.height()/art.getHeight());
            brush.setColor(WHITE);
            c.translate(box.centerX(),box.centerY());
            c.scale(scale,scale);
            c.drawBitmap(art,-art.getWidth()/2f,-art.getHeight()/2f,brush);
            c.restore();
            brush.setShader(new LinearGradient(box.left,0,box.right,0,library ? BLACK : 0xff071629,0,Shader.TileMode.CLAMP));
            c.drawRect(box,brush);
            brush.setShader(new LinearGradient(0,box.top,0,box.bottom,
                    new int[]{0xaa071629,0x00071629,0x00071629,0xbb071629},
                    new float[]{0,.25f,.76f,1}, Shader.TileMode.CLAMP));
            c.drawRect(box,brush);
            brush.setShader(null);
        }
        label(c,title,x,224*k,library ? 62*k : 88*k,(library ? 790 : 1150)*k,WHITE,false);
        if (progress>=0) {
            set(box,k,x/k,293,360,12);
            panel(c,box,6*k,0x66ffffff,0,0);
            box.right=box.left+box.width()*progress;
            gradient(c,box,6*k,0);
            label(c,left,x+385*k,300*k,29*k,360*k,WHITE,false);
        }
        panel(c,play,44*k,focus ? WHITE : 0xd9202936,focus ? accent() : 0x66ffffff,focus ? 5*k : 2*k);
        if (focus) gradient(c,play,44*k,5*k);
        Symbols.draw(context,c,"play",play.left+55*k,play.centerY(),30*k,focus ? BLACK : WHITE);
        label(c,"Продолжить",play.left+94*k,play.centerY(),34*k,play.width()-118*k,focus ? BLACK : WHITE,false);
    }

    void watchMeta(Canvas c,float k,String app,String episode) {
        String text = app==null ? "" : app;
        if (!TextUtils.isEmpty(episode)) text += (text.isEmpty() ? "" : " · ") + episode;
        label(c,text,play.right+36*k,play.centerY(),28*k,500*k,DIM,false);
    }

    private void card(Canvas c, float x, float y, float width, float height) {
        box.set(x,y,x+width,y+height);
        panel(c,box,30,library ? 0xf21e1e21 : 0xb611304b,library ? 0x55ffffff : 0x887bc7fb,2);
    }

    void widgets(Canvas c, Context ctx, float k, String time, String date, HomeData.Weather wx, String city,
                 boolean daily, boolean calendar, int mask, boolean kinorium, DrawerWidgets data) {
        c.save();
        c.scale(k,k);
        float x = library ? 464 : 76;
        float width = library ? (wx == null ? 1390 : 600) : (wx==null ? 1760 : 880);
        if (!library) {
            float groupWidth=wx==null ? width : width+80+650;
            x=(1920-groupWidth)/2;
        }
        if (library) card(c,x,64,width,420);
        float tx = library ? x+width/2 : x+width/2;
        label(c,time,tx,library ? 218 : 370,library ? 166 : 243,width-50,WHITE,true);
        if (!TextUtils.isEmpty(date)) date=Character.toUpperCase(date.charAt(0))+date.substring(1);
        label(c,date,tx,library ? 394 : 545,library ? 42 : 55,width-54,WHITE,true);
        if (!library && wx!=null) {
            float left=x+width+80;
            label(c,city,left+325,305,44,620,WHITE,true);
            if (!Double.isNaN(wx.temp)) {
                Symbols.draw(ctx,c,Symbols.weather(wx.code,wx.isDay),left+170,420,104,Accent.EDGE[Prefs.accent()]);
                label(c,HomeData.degrees(wx.temp),left+255,420,128,390,WHITE,false);
                if (!Double.isNaN(wx.max) && !Double.isNaN(wx.min))
                    label(c,HomeData.highLow(wx,"     "),left+325,535,38,620,DIM,true);
            } else label(c,Ui.tr("No weather data right now."),left+325,420,32,620,WHITE,true);
        }
        if (wx!=null && library) {
            float left = library ? 1086 : 1220;
            float top = library ? 64 : 153;
            if (library) {
                card(c,left,top,768,420);
                if (sunset!=null) {
                    c.save();
                    clip.reset();
                    clip.addRoundRect(box,30,30,Path.Direction.CW);
                    c.clipPath(clip);
                    brush.setColor(WHITE);
                    c.drawBitmap(sunset,null,box,brush);
                    c.restore();
                }
                brush.setShader(new LinearGradient(left,top+130,left,top+300,0x22000000,0xd9131416,Shader.TileMode.CLAMP));
                c.drawRoundRect(box,30,30,brush);
                brush.setShader(null);
                left+=38;
            }
            label(c,city,left,top+59,44,640,WHITE,false);
            if (Double.isNaN(wx.temp)) {
                label(c,Ui.tr("No weather data right now."),left,top+180,31,590,DIM,false);
            } else {
                Symbols.draw(ctx,c,Symbols.weather(wx.code,wx.isDay),left+72,top+175,104,accent());
                label(c,HomeData.degrees(wx.temp),left+169,top+175,128,430,WHITE,false);
                int n=Math.min(3,daily ? wx.days.size() : wx.hours.size());
                for (int i=0;i<n;i++) {
                    float col=left+i*(library ? 234 : 211);
                    String day=daily ? HomeData.weekday(wx.days.get(i)) : HomeData.hour(wx.hours.get(i));
                    String temp=HomeData.degrees(daily ? wx.dayMax.get(i) : wx.hourTemp.get(i));
                    String icon=Symbols.weather(daily ? wx.dayCode.get(i) : wx.hourCode.get(i),daily || wx.hourDay.get(i));
                    label(c,day,col,top+282,28,186,DIM,false);
                    Symbols.draw(ctx,c,icon,col+26,top+341,36,accent());
                    label(c,temp,col+60,top+341,35,135,WHITE,false);
                }
            }
        }
        if (!library) { c.restore(); return; }
        boolean tv=(mask&16)!=0, facts=(mask&4)!=0;
        int n=(calendar?1:0)+(tv?1:0)+(kinorium?1:0)+(facts?1:0);
        float step=(library ? 1410 : 1788)/Math.max(1,n);
        float y=library ? 510 : 559;
        if (calendar) {
            float cw=library ? (n==1 ? 1390 : 652) : step-20;
            float ch=library ? 484 : 241;
            card(c,x,y,cw,ch);
            week(c,x,y,cw,ch);
            x+=cw+20;
            n--;
        }
        int row=0;
        for (int id=5;id>=3;id--) {
            if (id==5 && !tv || id==4 && !kinorium || id==3 && !facts) continue;
            float cw=library ? 1854-x : step-20;
            float ch=library ? 504/n-20 : 241;
            float cy=y+(library ? row*(ch+20) : 0);
            card(c,x,cy,cw,ch);
            float pad=28;
            String heading=DrawerWidgets.names[id==4 ? 8 : id];
            label(c,heading,x+pad,cy+ch*.2f,Math.min(38,ch*.21f),cw-2*pad,accent(),false);
            brush.setColor(0x35ffffff);
            c.drawRect(x+pad,cy+ch*.36f,x+cw-pad,cy+ch*.36f+2,brush);
            String[] lines=data.text(id);
            if (id==3) {
                ink.setTextSize(Math.min(29,ch*.17f));
                String line=lines[0];
                for(int j=0;j<3 && !line.isEmpty();j++) {
                    int end=ink.breakText(line,true,cw-2*pad,null);
                    if (end<line.length() && line.lastIndexOf(' ',end)>0) end=line.lastIndexOf(' ',end);
                    label(c,j==2 ? line : line.substring(0,end),x+pad,cy+ch*(.48f+j*.19f),ink.getTextSize(),cw-2*pad,WHITE,false);
                    line=line.substring(end).trim();
                }
            } else if (id==5 && !data.storageLabel.isEmpty()) {
                float start=x+cw*.37f;
                String icon="Ethernet".equals(data.connection) ? "ethernet" : "wifi";
                Symbols.draw(ctx,c,icon,x+cw*.19f,cy+ch*.57f,Math.min(45,ch*.22f),accent());
                label(c,data.connection,x+cw*.19f,cy+ch*.81f,25,cw*.34f,WHITE,true);
                label(c,"Накопитель",start,cy+ch*.50f,25,cw*.58f,DIM,false);
                label(c,data.storageLabel,start,cy+ch*.69f,30,cw*.58f,WHITE,false);
                box.set(start,cy+ch*.84f,x+cw-pad,cy+ch*.84f+11);
                panel(c,box,6,0x55ffffff,0,0);
                box.right=start+box.width()*data.storageUsed;
                gradient(c,box,6,0);
            } else if (id==4 && lines.length>=3) {
                for (int j=0;j<2;j++) {
                    float mid=x+cw*(j==0 ? .25f : .75f);
                    label(c,j==0 ? "Фильмы" : "Сериалы",mid,cy+ch*.52f,29,cw*.43f,DIM,true);
                    label(c,Integer.toString(j==0 ? data.films : data.series),mid,cy+ch*.77f,
                            Math.min(ch*.31f,65),cw*.44f,WHITE,true);
                }
            } else {
                for (int j=0;j<Math.min(3,lines.length);j++)
                    label(c,lines[j],x+pad,cy+ch*(.48f+j*.19f),Math.min(28,ch*.17f),cw-2*pad,j==2 ? DIM : WHITE,false);
            }
            row++;
            if (!library) x+=step;
        }
        c.restore();
    }

    private void week(Canvas c,float x,float y,float width,float height) {
        Calendar day=Calendar.getInstance();
        String month=day.getDisplayName(Calendar.MONTH,Calendar.LONG_STANDALONE,new Locale("ru"));
        if (month==null) month=String.valueOf(day.get(Calendar.MONTH)+1);
        label(c,Character.toUpperCase(month.charAt(0))+month.substring(1),x+32,y+height*.21f,
                library ? 52 : 38,width-64,accent(),false);
        int today=(day.get(Calendar.DAY_OF_WEEK)+5)%7;
        day.add(Calendar.DATE,-today);
        float step=(width-32)/7;
        for (int i=0;i<7;i++) {
            float mid=x+16+step*(i+.5f);
            label(c,DAYS[i],mid,y+height*.5f,library ? 31 : 25,step-4,DIM,true);
            float cy=y+height*.76f;
            float r=Math.min(step*.45f,library ? 42 : 32);
            if (i==today) {
                box.set(mid-r,cy-r,mid+r,cy+r);
                gradient(c,box,17,0);
            }
            label(c,String.valueOf(day.get(Calendar.DATE)),mid,cy,library ? 36 : 30,step-6,i==today ? BLACK : WHITE,true);
            day.add(Calendar.DATE,1);
        }
    }
}
