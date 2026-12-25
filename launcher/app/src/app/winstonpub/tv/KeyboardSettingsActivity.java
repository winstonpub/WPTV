package app.winstonpub.tv;

import android.app.Dialog;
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
        Dialog dialog=new Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(pageDp(24),pageDp(22),pageDp(24),pageDp(18));
        panel.setBackground(SettingsWidgets.card(this,false));
        TextView title=new TextView(this);
        title.setText("Предпросмотр клавиатуры");
        title.setTextColor(Color.WHITE);title.setTypeface(Ui.displaySemibold);
        title.setTextSize(24);
        panel.addView(title,new LinearLayout.LayoutParams(-1,-2));
        android.widget.EditText field=new android.widget.EditText(this);
        field.setSingleLine(true);field.setHint("Введите текст");
        field.setTextColor(Color.WHITE);field.setHintTextColor(0xffaebdc7);
        field.setTextSize(20);field.setPadding(pageDp(14),0,pageDp(14),0);
        field.setBackground(SettingsWidgets.card(this,false));
        LinearLayout.LayoutParams inputParams=new LinearLayout.LayoutParams(-1,pageDp(52));
        inputParams.topMargin=pageDp(16);panel.addView(field,inputParams);
        TextView close=new TextView(this);
        close.setText("Закрыть");close.setTextColor(Color.WHITE);close.setTextSize(18);
        close.setGravity(Gravity.CENTER_VERTICAL);close.setPadding(pageDp(14),0,0,0);
        close.setFocusable(true);close.setBackground(SettingsWidgets.menuRow(this,false));
        close.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(this,f)));
        close.setOnClickListener(v->dialog.dismiss());
        LinearLayout.LayoutParams closeParams=new LinearLayout.LayoutParams(-1,pageDp(44));
        closeParams.topMargin=pageDp(10);panel.addView(close,closeParams);
        dialog.setContentView(panel);
        android.view.Window window=dialog.getWindow();
        if(window!=null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.5f);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    |android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        dialog.setOnShowListener(d->{
            if(window!=null) window.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-pageDp(32),px(850)),
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            field.requestFocus();
            android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(ime!=null) field.post(()->ime.showSoftInput(field,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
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
            float scale=w/getResources().getDisplayMetrics().widthPixels;
            int percent=number("height",30);
            if(percent!=30 && percent!=35 && percent!=40) percent=30;
            int screenHeight=getResources().getDisplayMetrics().heightPixels;
            float totalPx=Math.max(pageDp(120),screenHeight*percent/100-pageDp(10));
            float bh=(totalPx*4/5+pageDp(10))*scale;
            float rowHeight=Math.max(1,(screenHeight*percent/100-pageDp(10))/5);
            float bw=Math.min(w-pageDp(24)*scale,(rowHeight*12.5f+pageDp(KeyboardLayout.ACTION_WIDTH_DP+32))*scale);
            float left=x+(w-bw)/2, top=y+h-bh;
            int panelStyle=KeyboardAppearance.normalize(number("panelStyle",7)), keyStyle=panelStyle;
            canvas.save();
            canvas.clipRect(x,y,x+w,y+h);
            android.graphics.drawable.GradientDrawable panel=KeyboardAppearance.panel(panelStyle,scale*getResources().getDisplayMetrics().density);
            panel.setBounds((int)left,(int)top,(int)(left+bw),(int)(top+bh));
            if(panelStyle==13 || panelStyle==14) {
                drawBlurSample(canvas,image,new android.graphics.RectF(x,y,x+w,y+h),
                        new android.graphics.RectF(left,top,left+bw,top+bh),panelStyle);
            } else panel.draw(canvas);
            float gap=pageDp(3)*scale, pad=pageDp(16)*scale;
            left+=pad; bw-=2*pad; top+=pageDp(4)*scale;
            float keyH=(bh-pageDp(10)*scale)/4;
            top+=pageDp(4)*scale;
            float sideWidth=pageDp(KeyboardLayout.ACTION_WIDTH_DP)*scale, bodyWidth=bw-sideWidth;
            boolean leftSide=position.equals("left");
            float letterLeft=left+(leftSide?sideWidth:0), sideLeft=left+(leftSide?0:bodyWidth);
            unitWidth=bodyWidth/12-gap*2;
            String[][] lines=KeyboardLayout.rows(true,false,false);
            float density=scale*getResources().getDisplayMetrics().density;
            for(int r=0;r<lines.length;r++) {
                float sum=0; for(String key:lines[r]) sum+=KeyboardLayout.weight(key);
                float cellUnit=bodyWidth/sum, at=letterLeft;
                for(String key:lines[r]) {
                    float width=cellUnit*KeyboardLayout.weight(key);
                    String shown=key;
                    cell(canvas,shown,at,top+r*keyH,width,keyH,gap,keyStyle,density);
                    at+=width;
                }
            }
            for(int i=0;i<KeyboardLayout.CLIPBOARD.length;i++) {
                float sy=top+i*keyH;
                android.graphics.drawable.GradientDrawable action=KeyboardAppearance.key(keyStyle,density,false);
                action.setBounds(Math.round(sideLeft+gap),Math.round(sy+gap),Math.round(sideLeft+sideWidth-gap),Math.round(sy+keyH-gap));
                action.draw(canvas);
                canvas.save();canvas.translate(sideLeft+gap,sy+gap);
                KeyboardAppearance.drawActionIcon(canvas,paint,KeyboardLayout.CLIPBOARD[i],sideWidth-2*gap,keyH-2*gap);
                canvas.restore();
            }
            canvas.restore();
        }
        private float unitWidth;
        private void cell(Canvas canvas,String label,float x,float y,float width,float height,float gap,int style,float density){
            android.graphics.drawable.GradientDrawable key=KeyboardAppearance.key(style,density,false);
            if(KeyboardLayout.DONE.equals(label)) key.setColor(Accent.EDGE[Prefs.accent()]);
            key.setBounds(Math.round(x+gap),Math.round(y+gap),Math.round(x+width-gap),Math.round(y+height-gap));
            key.draw(canvas);
            if(!KeyboardLayout.SPACE.equals(label))
                KeyboardAppearance.drawLabel(canvas,paint,label,x+gap,y+gap,width-2*gap,height-2*gap,unitWidth,.9f);
        }
    }
}
