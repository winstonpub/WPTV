package app.winstonpub.tv;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.provider.Settings;
import android.os.Bundle;
import android.view.View;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class KeyboardSettingsActivity extends SettingsPageActivity {
    private SharedPreferences prefs;
    private KeyboardPreview preview;
    private int parentIndex=-1;
    private String pendingKey,pendingValue;
    private int number(String key,int def){return key.equals(pendingKey)?Integer.parseInt(pendingValue):prefs.getInt(key,def);}
    private void restoreRows(){
        int index=parentIndex; parentIndex=-1; pendingKey=null; rows();
        if(index>=0) layout.getChildAt(index).requestFocus();
    }
    @Override public void onBackPressed(){if(parentIndex>=0)restoreRows();else super.onBackPressed();}

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs=getSharedPreferences("keyboard_layout",0);
        KeyboardAppearance.migrate(this);
        settingsPage("Клавиатура WPTV","Настройте внешний вид клавиатуры");
        preview=new KeyboardPreview();
        setPagePreview(preview);
        pinPreviewCaption();
        rows();
    }

    private void rows() {
        layout.removeAllViews();
        TextView test=row("Предпросмотр","Проверьте ввод текста. Нажмите Назад для закрытия клавиатуры.");
        test.setOnClickListener(v->showKeyboardPreview());
        String[] styleValues=new String[KeyboardAppearance.IDS.length];
        for(int i=0;i<styleValues.length;i++)styleValues[i]=String.valueOf(KeyboardAppearance.IDS[i]);
        choice("Стиль клавиатуры","Оформление панели и клавиш","panelStyle",
                KeyboardAppearance.STYLES,styleValues,String.valueOf(KeyboardAppearance.normalize(prefs.getInt("panelStyle",7))),true);
        int height=prefs.getInt("height",30);
        if (height!=35 && height!=30 && height!=40) height=30;
        choice("Высота", "Доля высоты экрана", "height",
                new String[]{"30%","35%","40%"},new String[]{"30","35","40"},String.valueOf(height),true);
        choice("Буфер обмена","Положение кнопок буфера","position",
                new String[]{"Справа","Слева"},new String[]{"right","left"},
                prefs.getString("position","right"),false);
        TextView system=row("Системные настройки","Выбор способа ввода в Android");
        navigationArrow(system); system.setOnClickListener(v->{
            try { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); }
            catch (RuntimeException ignored) {}
        });
        preview.invalidate();
    }

    private void choice(String title,String detail,String key,String[] labels,String[] values,
                        String current,boolean numeric) {
        int selected=java.util.Arrays.asList(values).indexOf(current);
        TextView item=row(title+" · "+labels[Math.max(0,selected)],detail);
        navigationArrow(item);
        item.setOnClickListener(v->{
            parentIndex=layout.indexOfChild(item); layout.removeAllViews();
            for (int i=0;i<labels.length;i++) {
                final int index=i;
                TextView option=row((i==selected?"✓  ":"")+labels[i],detail);
                final View.OnFocusChangeListener base=option.getOnFocusChangeListener(); option.setOnFocusChangeListener((w,focused)->{
                    base.onFocusChange(w,focused); if(focused){pendingKey=key;pendingValue=values[index];preview.invalidate();}
                });
                option.setOnClickListener(w->{
                    SharedPreferences.Editor edit=prefs.edit();
                    if (numeric) edit.putInt(key,Integer.parseInt(values[index]));
                    else edit.putString(key,values[index]);
                    edit.apply(); restoreRows();
                });
            }
            layout.getChildAt(Math.max(0,selected)).requestFocus();
        });
    }

    private void showKeyboardPreview() {
        android.widget.EditText field=new android.widget.EditText(this);
        field.setSingleLine();
        field.setHint("Введите текст");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Предпросмотр клавиатуры")
                .setView(field).setNegativeButton("Закрыть",null).create();
        dialog.getWindow();
        dialog.setOnShowListener(d->{
            field.requestFocus();
            android.view.Window window=dialog.getWindow();
            if (window!=null) window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (ime!=null) field.post(()->ime.showSoftInput(field,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
        });
        dialog.show();
    }

    private TextView row(String title,String detail) {
        TextView item=new TextView(this);
        item.setText(title); item.setTextSize(20); item.setTextColor(Color.WHITE);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(pageDp(20),0,pageDp(12),0);
        settingsRow(item,detail);
        LinearLayout.LayoutParams lp=menuParams();
        layout.addView(item,lp);
        return item;
    }

    private final class KeyboardPreview extends ScreenPreview {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final KeyboardGlass glass=new KeyboardGlass(this);
        private final Runnable wallpaperReady=this::postInvalidate;
        private android.graphics.Bitmap blurredSource,blurredPreview;
        private int blurStyle;
        private final android.graphics.Paint bitmapPaint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
        private void drawBlurSample(Canvas canvas,android.graphics.Bitmap source,android.graphics.RectF screen,android.graphics.RectF panel,int style){
            if(blurredPreview==null || source!=blurredSource || blurStyle!=style){
                blurStyle=style;
                blurredSource=source;
                blurredPreview=android.graphics.Bitmap.createBitmap(160,90,android.graphics.Bitmap.Config.ARGB_8888);
                Canvas sample=new Canvas(blurredPreview);
                if(source!=null){
                    android.graphics.Bitmap readable=source;
                    if(android.os.Build.VERSION.SDK_INT>=26 && source.getConfig()==android.graphics.Bitmap.Config.HARDWARE)
                        readable=source.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
                    if(readable!=null)sample.drawBitmap(readable,null,new android.graphics.Rect(0,0,160,90),bitmapPaint);
                    else sample.drawColor(0xff263744);
                    if(readable!=null && readable!=source)readable.recycle();
                }else sample.drawColor(0xff263744);
                int[] pixels=new int[160*90];
                blurredPreview.getPixels(pixels,0,160,0,0,160,90);
                ScreenBlur.blur(pixels,160,90,style==14?7:3,3);
                blurredPreview.setPixels(pixels,0,160,0,0,160,90);
            }
            float radius=pageDp(16)*screen.width()/Math.max(1,getResources().getDisplayMetrics().widthPixels);
            android.graphics.RectF extended=new android.graphics.RectF(panel);
            extended.bottom+=Math.max(2,radius*2);
            android.graphics.Path path=new android.graphics.Path();
            path.addRoundRect(extended,radius,radius,android.graphics.Path.Direction.CW);
            canvas.save();canvas.clipRect(panel);canvas.clipPath(path);
            bitmapPaint.setColor(Color.WHITE);
            canvas.drawBitmap(blurredPreview,null,screen,bitmapPaint);
            canvas.restore();
            android.graphics.drawable.GradientDrawable tint=KeyboardAppearance.panel(style, radius/16f);
            tint.setBounds(Math.round(panel.left),Math.round(panel.top),Math.round(panel.right),Math.round(panel.bottom));
            tint.draw(canvas);
        }
        KeyboardPreview() { super(KeyboardSettingsActivity.this); }
        @Override protected void onDraw(Canvas canvas) {
            float w=getWidth()-pageDp(8), h=w*9/16;
            if (h>getHeight()-pageDp(30)) { h=getHeight()-pageDp(30); w=h*16/9; }
            float x=(getWidth()-w)/2, y=(getHeight()-h)/2;
            paint.setColor(0xff263744);
            canvas.drawRoundRect(x,y,x+w,y+h,pageDp(12),pageDp(12),paint);
            canvas.save();
            android.graphics.Path clip=new android.graphics.Path();
            clip.addRoundRect(x,y,x+w,y+h,pageDp(12),pageDp(12),android.graphics.Path.Direction.CW);
            canvas.clipPath(clip);
            Backdrop wallpaper=Photos.backdrop(getContext(),wallpaperReady);
            android.graphics.Bitmap image=wallpaper==null?null:
                    wallpaper.image!=null?wallpaper.image:wallpaper.lightImage;
            if(image!=null){
                paint.setColor(Color.WHITE);
                canvas.drawBitmap(image,null,new android.graphics.RectF(x,y,x+w,y+h),paint);
            }else glass.drawPreviewBackground(canvas,new android.graphics.RectF(x,y,x+w,y+h));
            canvas.restore();
            String position="position".equals(pendingKey)?pendingValue:prefs.getString("position","right");
            int rows=5;
            float scale=w/getResources().getDisplayMetrics().widthPixels;
            float bh=h*Math.max(30,number("height",30))/100;
            float rh=(bh-pageDp(10)*scale)/(rows==6?7:5);
            float actionWidth=rows==6?0:pageDp(164)*scale;
            float bw=Math.min(w-pageDp(24)*scale,rh*(rows==6?11.5f:12.5f)+actionWidth+pageDp(32)*scale);
            float left=x+(w-bw)/2, top=y+h-bh;
            int panelStyle=KeyboardAppearance.normalize(number("panelStyle",7)), keyStyle=panelStyle;
            canvas.save();
            canvas.clipRect(x,y,x+w,y+h);
            android.graphics.drawable.GradientDrawable panel=KeyboardAppearance.panel(panelStyle,scale*getResources().getDisplayMetrics().density);
            panel.setBounds((int)left,(int)top,(int)(left+bw),(int)(top+bh));
            if(panelStyle==13 || panelStyle==14){
                drawBlurSample(canvas,image,new android.graphics.RectF(x,y,x+w,y+h),
                        new android.graphics.RectF(left,top,left+bw,top+bh),panelStyle);
            }else panel.draw(canvas);


            int sidePadding=16, topPadding=4;
            rh=(bh-pageDp(topPadding+6)*scale)/5;
            left+=pageDp(sidePadding)*scale; top+=pageDp(topPadding)*scale; bw-=pageDp(sidePadding*2)*scale;
            float separator=rows==6?0:(bw-actionWidth)/13;
            float letterLeft=left+(position.equals("left")?actionWidth+separator:0);
            float letterWidth=bw-actionWidth-separator;

            String[] lines={"1234567890","йцукенгшщзхъ","фывапролджэ","ячсмитьбюё"};
            String[] actions={"Выделить всё","Копировать","Вырезать","Вставить"};
            String[] commands={"⇧","?123",KeyboardAppearance.LANGUAGE,"Пробел","⌫","✓"};
            float gap=pageDp(2)*scale;
            float density=scale*getResources().getDisplayMetrics().density;
            unitWidth=letterWidth/12-2*gap;
            for(int r=0;r<rows;r++){
                int count=r<4?lines[r].length():r==4?commands.length:actions.length;
                float unit=letterWidth/(r==4?8:count), a=letterLeft;
                for(int i=0;i<count;i++){
                    String label=r<4?lines[r].substring(i,i+1):r==4?commands[i]:actions[i];
                    float width=unit*("Пробел".equals(label)?3:1);
                    cell(canvas,label,a,top+(r==5?6:r)*rh,width,rh,gap,keyStyle,density);
                    a+=width;
                }
            }
            if(actionWidth>0){
                float ax=position.equals("left")?left:left+letterWidth+separator;
                for(int i=0;i<4;i++)cell(canvas,actions[i],ax,top+i*rh*1.25f,actionWidth,rh*1.25f,gap,keyStyle,density);
            }
            canvas.restore();
        }
        private float unitWidth;
        private void cell(Canvas canvas,String label,float x,float y,float width,float height,float gap,int style,float density){
            android.graphics.drawable.GradientDrawable key=KeyboardAppearance.key(style,density,false);
            key.setBounds(Math.round(x+gap),Math.round(y+gap),Math.round(x+width-gap),Math.round(y+height-gap));
            key.draw(canvas);
            KeyboardAppearance.drawLabel(canvas,paint,label,x+gap,y+gap,width-2*gap,height-2*gap,unitWidth,.8f);
        }
    }
}
