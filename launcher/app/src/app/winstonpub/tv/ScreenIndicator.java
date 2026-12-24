package app.winstonpub.tv;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/** Visible on the TV while a paired phone is requesting screen frames. Main thread only. */
final class ScreenIndicator {
    private static final Handler handler=new Handler(Looper.getMainLooper());
    private static View dot;
    private static long seen;
    private static boolean cursorUsed;
    private static final Runnable expiry=new Runnable() {
        public void run() {
            long left=7000-(SystemClock.uptimeMillis()-seen);
            if(left<=0) stop(dot==null?null:dot.getContext()); else handler.postDelayed(this,left);
        }
    };
    static void viewing(Context c) {
        seen=SystemClock.uptimeMillis();
        if(dot!=null) return;
        try {
            float d=c.getResources().getDisplayMetrics().density;
            int size=Math.round(24*d),margin=Math.round(5*d);
            dot=new View(c) {
                final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                protected void onDraw(Canvas canvas) {
                    p.setColor(0xff42ed89);
                    canvas.drawCircle(getWidth()/2f,getHeight()/2f,getWidth()*.27f,p);
                }
            };
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams lp=new WindowManager.LayoutParams(size,size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
            lp.gravity=Gravity.TOP|Gravity.RIGHT;lp.x=margin;lp.y=margin;lp.alpha=.78f;
            c.getSystemService(WindowManager.class).addView(dot,lp);
            android.view.animation.AlphaAnimation blink=new android.view.animation.AlphaAnimation(1f,.3f);
            blink.setDuration(650);blink.setRepeatMode(android.view.animation.Animation.REVERSE);
            blink.setRepeatCount(android.view.animation.Animation.INFINITE);dot.startAnimation(blink);
            handler.removeCallbacks(expiry);handler.postDelayed(expiry,7000);
        } catch(RuntimeException e) {dot=null;}
    }
    static void usedCursor(){cursorUsed=true;}
    static void stop(Context c) {
        handler.removeCallbacks(expiry);
        if(dot!=null) {
            Context context=c!=null?c:dot.getContext();
            dot.clearAnimation();
            try {context.getSystemService(WindowManager.class).removeView(dot);} catch(RuntimeException ignored) {}
            if(cursorUsed) CursorOverlay.hide(context);
        }
        dot=null;cursorUsed=false;
    }
}
