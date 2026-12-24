package app.winstonpub.tv;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/** A small, non-interactive cursor window. All methods run on the main thread. */
final class CursorOverlay {
    private static final Handler handler=new Handler(Looper.getMainLooper());
    private static CursorView view;
    private static WindowManager.LayoutParams layout;
    private static int x,y,width,height,tip;
    private static long touched;
    private static final Runnable expire=new Runnable() {
        public void run() {
            long left=30000-(SystemClock.uptimeMillis()-touched);
            if(left<=0) hide(view.getContext()); else handler.postDelayed(this,left);
        }
    };
    static void show(Context c) {
        touched=SystemClock.uptimeMillis();
        if(view!=null) return;
        try {
            WindowManager wm=c.getSystemService(WindowManager.class);
            android.util.DisplayMetrics m=new android.util.DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(m);
            width=m.widthPixels;height=m.heightPixels;x=width/2;y=height/2;
            tip=Math.max(2,Math.round(9*m.density));
            int size=Math.round(58*m.density);
            view=new CursorView(c);
            layout=new WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
            layout.gravity=Gravity.TOP|Gravity.LEFT;
            layout.alpha=0.78f;
            layout.x=x-tip;layout.y=y-tip;
            wm.addView(view,layout);
            handler.removeCallbacks(expire);handler.postDelayed(expire,30000);
        } catch(RuntimeException e) {view=null;layout=null;}
    }
    static int[] place(Context c,float nx,float ny) {
        show(c);
        if(view==null) return null;
        return move(c,Math.round(nx*(width-1))-x,Math.round(ny*(height-1))-y);
    }
    static int[] move(Context c,int dx,int dy) {
        if(view==null) return null;
        touched=SystemClock.uptimeMillis();
        x=Math.max(0,Math.min(width-1,x+dx));y=Math.max(0,Math.min(height-1,y+dy));
        layout.x=x-tip;layout.y=y-tip;
        try {c.getSystemService(WindowManager.class).updateViewLayout(view,layout);}
        catch(RuntimeException e) {hide(c);return null;}
        return new int[]{x,y};
    }
    static void hide(Context c) {
        handler.removeCallbacks(expire);
        if(view!=null) {
            try {c.getSystemService(WindowManager.class).removeView(view);} catch(RuntimeException ignored) {}
        }
        view=null;layout=null;
    }
    private static final class CursorView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow=new Path();
        private final float d;
        CursorView(Context c) {
            super(c);d=c.getResources().getDisplayMetrics().density;
            setLayerType(View.LAYER_TYPE_SOFTWARE,null);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            arrow.moveTo(0,0);arrow.lineTo(3,29);arrow.lineTo(11,21);
            arrow.lineTo(17,34);arrow.lineTo(23,31);arrow.lineTo(17,19);
            arrow.lineTo(29,18);arrow.close();
        }
        protected void onDraw(Canvas c) {
            c.save();c.translate(9*d,9*d);c.scale(d,d);
            p.setStyle(Paint.Style.FILL);p.setColor(0xff54f5e1);
            p.setShadowLayer(7,0,0,0xff00f5da);c.drawPath(arrow,p);
            p.clearShadowLayer();p.setColor(0xffffffff);c.drawPath(arrow,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.3f);p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(0xff41e6d3);c.drawPath(arrow,p);c.restore();
        }
    }
}
