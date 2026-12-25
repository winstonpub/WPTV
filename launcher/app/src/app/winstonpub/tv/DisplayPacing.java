package app.winstonpub.tv;

import android.app.Activity;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

/** Requests the fastest advertised mode at the current resolution; Android retains final control. */
final class DisplayPacing implements DisplayManager.DisplayListener {
    private final Activity activity;
    private final DisplayManager manager;
    DisplayPacing(Activity activity) {
        this.activity=activity;
        manager=(DisplayManager)activity.getSystemService(Context.DISPLAY_SERVICE);
    }
    void start() {
        if(manager!=null) manager.registerDisplayListener(this,new Handler(Looper.getMainLooper()));
        apply();
    }
    void stop() { if(manager!=null) manager.unregisterDisplayListener(this); }
    private void apply() {
        Window window=activity.getWindow();
        if(window==null) return;
        Display display=Build.VERSION.SDK_INT>=30?activity.getDisplay():activity.getWindowManager().getDefaultDisplay();
        if(display==null) return;
        Display.Mode current=display.getMode(), best=current;
        for(Display.Mode mode:display.getSupportedModes()) {
            if(mode.getPhysicalWidth()==current.getPhysicalWidth() &&
                    mode.getPhysicalHeight()==current.getPhysicalHeight() &&
                    mode.getRefreshRate()>best.getRefreshRate()+0.1f) best=mode;
        }
        WindowManager.LayoutParams lp=window.getAttributes();
        if(lp.preferredDisplayModeId!=best.getModeId() || Math.abs(lp.preferredRefreshRate-best.getRefreshRate())>0.1f) {
            lp.preferredDisplayModeId=best.getModeId();
            lp.preferredRefreshRate=best.getRefreshRate();
            window.setAttributes(lp);
        }
    }
    @Override public void onDisplayAdded(int id) {}
    @Override public void onDisplayRemoved(int id) {}
    @Override public void onDisplayChanged(int id) {apply();}
}
