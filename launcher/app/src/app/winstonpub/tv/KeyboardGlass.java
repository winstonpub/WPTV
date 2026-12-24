package app.winstonpub.tv;

import android.graphics.Canvas;
import android.graphics.RectF;

/** Background used in the keyboard settings preview when no photo is selected. */
final class KeyboardGlass {
    private final Scene scene=new Scene();
    private int width,height;
    KeyboardGlass(android.view.View owner){}
    void drawPreviewBackground(Canvas c,RectF screen){
        if(screen.width()<1 || screen.height()<1 || !c.isHardwareAccelerated())return;
        int w=Math.round(screen.width()),h=Math.round(screen.height());
        if(w!=width || h!=height){width=w;height=h;scene.setSize(w,h);scene.applyPalette();}
        c.save();c.translate(screen.left,screen.top);
        scene.drawBackground(c);
        c.restore();
    }
}
