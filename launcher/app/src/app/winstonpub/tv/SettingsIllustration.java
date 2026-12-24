package app.winstonpub.tv;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

/** Illustration scaled to the home settings preview area. */
final class SettingsIllustration extends SettingsPageActivity.ScreenPreview {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean remote;
    SettingsIllustration(Activity activity,boolean remote) {
        super(activity);
        this.remote=remote;
    }

    @Override protected void onDraw(Canvas c) {
        float w=getWidth(), h=getHeight();
        paint.setColor(0xff263744);
        c.drawRoundRect(0,0,w,h,w*.025f,w*.025f,paint);
        int accent=Accent.EDGE[Prefs.accent()];
        if (remote) {
            float left=w*.42f, right=w*.58f, top=h*.08f, bottom=h*.92f;
            paint.setColor(0xff16232d);
            c.drawRoundRect(left,top,right,bottom,w*.035f,w*.035f,paint);
            for (int r=0;r<5;r++) for (int col=0;col<3;col++) {
                paint.setColor(r==1 && col==1?accent:0xff405360);
                c.drawCircle(left+(col+1)*(right-left)/4,top+(r+1)*(bottom-top)/6,w*.012f,paint);
            }
        } else {
            float left=w*.14f, right=w*.86f;
            for (int i=0;i<4;i++) {
                float top=h*(.16f+i*.18f);
                paint.setColor(i==0?accent:0xff405360);
                c.drawRoundRect(left,top,right,top+h*.13f,w*.012f,w*.012f,paint);
                paint.setColor(Color.WHITE);
                paint.setTextSize(h*.065f);
                paint.setTextAlign(Paint.Align.LEFT);
                c.drawText("IPTV",left+w*.035f,top+h*.088f,paint);
            }
        }
    }
}
