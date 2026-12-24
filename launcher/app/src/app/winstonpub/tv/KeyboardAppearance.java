package app.winstonpub.tv;

import android.graphics.drawable.GradientDrawable;

final class KeyboardAppearance {
    static final String[] STYLES={"Контур","Акцент","Светлый","Жидкое стекло","Матовое стекло"};
    static final int[] IDS={7,8,9,13,14};
    static int normalize(int v){
        if(v==10)return 13;
        if(v==11)return 14;
        for(int id:IDS)if(id==v)return v;
        return 7;
    }
    static void migrate(android.content.Context context){
        android.content.SharedPreferences prefs=context.getSharedPreferences("keyboard_layout",0);
        if(!prefs.getBoolean("contourReset051",false))
            prefs.edit().putInt("panelStyle",7).putBoolean("contourReset051",true).commit();
        int old=prefs.getInt("panelStyle",7), current=normalize(old);
        if(old!=current)prefs.edit().putInt("panelStyle",current).commit();
    }
    private static int accent(){return Accent.EDGE[Prefs.accent()];}
    private static int alpha(int color,int a){return (color&0x00ffffff)|(a<<24);}
    private static int mix(int a,int b,float f){
        return android.graphics.Color.rgb((int)(android.graphics.Color.red(a)*(1-f)+android.graphics.Color.red(b)*f),
            (int)(android.graphics.Color.green(a)*(1-f)+android.graphics.Color.green(b)*f),
            (int)(android.graphics.Color.blue(a)*(1-f)+android.graphics.Color.blue(b)*f));
    }
    private static GradientDrawable surface(int style,float density,boolean key,boolean focused){
        int i=normalize(style), a=accent();
        GradientDrawable g;
        int edge=0, stroke=1;
        if(focused){
            g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{Accent.FILL[Prefs.accent()],alpha(a,210)});
            edge=a;stroke=2;
        }else if(i==13){
            g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    key?new int[]{0x70557588,0x50304759}:new int[]{0x403c5261,0x30202c39});
            edge=0x889fc4d8;
        }else if(i==14){
            g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    key?new int[]{0x80566069,0x70414a53}:new int[]{0x80404a54,0x70404952});
            edge=0x8895a4b2;
        }else{
            int base=0xff17212b, face=0xff344b50;
            switch(i){
                case 7:face=0xff17212b;edge=0xff8195a3;break;
                case 8:base=0xff21464b;face=0xff24565b;edge=alpha(a,160);break;
                case 9:base=0xff52616d;face=0xff62727d;break;
            }
            g=new GradientDrawable();g.setColor(key?face:base);
        }
        if(edge!=0)g.setStroke(Math.max(1,Math.round(stroke*density)),edge);
        return g;
    }
    static final String LANGUAGE="🌐";
    static void drawLabel(android.graphics.Canvas canvas,android.graphics.Paint paint,String label,
                          float x,float y,float width,float height,float unit,float scale) {
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        paint.setColor(android.graphics.Color.WHITE);
        if(LANGUAGE.equals(label)){
            float cx=x+width/2,cy=y+height/2,r=Math.min(width,height)*.34f;
            android.graphics.Paint.Style old=paint.getStyle();
            float stroke=paint.getStrokeWidth();
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1,r*.115f));
            canvas.drawCircle(cx,cy,r,paint);
            canvas.drawOval(cx-r*.45f,cy-r,cx+r*.45f,cy+r,paint);
            canvas.drawLine(cx-r,cy,cx+r,cy,paint);
            paint.setStrokeWidth(stroke);
            paint.setStyle(old);
            return;
        }
        int icon=label.equals("Выделить всё")?1:label.equals("Копировать")?2:label.equals("Вырезать")?3:label.equals("Вставить")?4:0;
        if(icon!=0){
            float d=Math.min(width*.12f,height*.51f);
            canvas.save(); canvas.translate(x+width*.055f,y+(height-d)/2); canvas.scale(d/24,d/24);
            paint.setStyle(android.graphics.Paint.Style.STROKE); paint.setStrokeWidth(1.9f);
            if(icon==1){
                for(int i=0;i<4;i++){canvas.drawLine(2,2,9,2,paint);canvas.drawLine(2,2,2,9,paint);canvas.rotate(90,12,12);}
                canvas.drawRect(7,7,17,17,paint);
            }else if(icon==2){
                canvas.drawRoundRect(7,7,21,22,2,2,paint);
                canvas.drawLine(3,17,3,2,paint); canvas.drawLine(3,2,16,2,paint);
            }else if(icon==3){
                canvas.drawCircle(5,6,3,paint); canvas.drawCircle(5,18,3,paint);
                canvas.drawLine(7,8,22,21,paint); canvas.drawLine(7,16,22,3,paint);
            }else{
                canvas.drawRoundRect(4,5,20,22,2,2,paint); canvas.drawRect(9,2,15,7,paint);
                canvas.drawLine(8,12,16,12,paint); canvas.drawLine(8,16,16,16,paint);
            }
            paint.setStyle(android.graphics.Paint.Style.FILL);canvas.restore();
            x+=width*.20f; width*=.80f;
        }
        paint.setTextSize(100);
        boolean single=label.length()==1;
        float limit=single?unit*.86f:width*.88f*100/Math.max(1,paint.measureText(label));
        paint.setTextSize(Math.max(1,Math.min(limit,height*.78f*scale)));
        // A shared font baseline keeps letters with ascenders and descenders aligned.
        android.graphics.Paint.FontMetrics fm=paint.getFontMetrics();
        float baseline=y+height/2-(fm.ascent+fm.descent)/2;
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        canvas.drawText(label,x+width/2,baseline,paint);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
    }
    private static float radius(int i){return i==7?8:10;}
    static GradientDrawable panel(int style,float density){
        int i=normalize(style);float r=radius(i)*density;
        GradientDrawable g=surface(i,density,false,false);
        g.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});return g;
    }
    static GradientDrawable key(int style,float density,boolean focused){
        int i=normalize(style);
        GradientDrawable g=surface(i,density,true,focused);
        g.setCornerRadius(radius(i)*density);return g;
    }
}
