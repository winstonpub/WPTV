package app.winstonpub.companion;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.Toast;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen touch remote for the paired TV. */
public final class RemoteActivity extends Activity {
    private final ExecutorService commands=Executors.newSingleThreadExecutor();
    private String host,token,fp;
    private RemoteView remote;
    private boolean resumed;
    private PointerChannel pointer;
    private final Handler cursorHandler=new Handler(Looper.getMainLooper());
    private final Runnable cursorHeartbeat=new Runnable() {
        public void run() {
            if(resumed && remote!=null && remote.touchpad) {
                send("/cursor","on");
                cursorHandler.postDelayed(this,10000);
            }
        }
    };
    private void updateCursor() {
        cursorHandler.removeCallbacks(cursorHeartbeat);
        if(pointer!=null){pointer.close();pointer=null;}
        if(!resumed || remote==null) return;
        if(remote.touchpad) pointer=new PointerChannel(host,token,fp);
    }
    @Override protected void onResume() {
        super.onResume();resumed=true;
        if(remote!=null && remote.touchpad) updateCursor();
    }
    @Override protected void onPause() {
        resumed=false;cursorHandler.removeCallbacks(cursorHeartbeat);
        if(pointer!=null){pointer.close();pointer=null;}
        super.onPause();
    }
    @Override public void onBackPressed() {
        if(remote!=null && remote.touchpad) {
            remote.touchpad=false;updateCursor();remote.invalidate();return;
        }
        super.onBackPressed();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        android.content.SharedPreferences p=getSharedPreferences("pairing",0);
        host=p.getString("host","");token=p.getString("token","");fp=p.getString("fp","");
        if(!host.matches("[0-9.]+:[0-9]{1,5}") || !token.matches("[0-9a-f]{64}") || !fp.matches("[0-9a-f]{64}")){
            Toast.makeText(this,"Сначала подключите телевизор",Toast.LENGTH_SHORT).show();finish();return;
        }
        RemoteView view=new RemoteView();
        remote=view;
        setContentView(view);
        commands.execute(()->{
            HttpURLConnection c=null;
            try {
                c=SecureTransport.connection("https://"+host+"/favorites",fp);
                c.setRequestProperty("X-Winston-Token",token);
                if(c.getResponseCode()!=200) throw new java.io.IOException();
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()) {
                    byte[] buf=new byte[4096]; int n;
                    while((n=in.read(buf))!=-1) {
                        if(out.size()+n>8*1024*1024) throw new java.io.IOException();
                        out.write(buf,0,n);
                    }
                }
                JSONArray list=new JSONArray(out.toString("UTF-8"));
                java.util.ArrayList<Favorite> apps=new java.util.ArrayList<>();
                for(int i=0;i<list.length();i++) {
                    JSONObject item=list.getJSONObject(i);
                    Bitmap icon=null;
                    try {
                        byte[] bytes=android.util.Base64.decode(item.optString("icon"),android.util.Base64.DEFAULT);
                        if(bytes.length>0) icon=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    } catch(RuntimeException ignored) {}
                    apps.add(new Favorite(item.getString("pkg"),item.getString("name"),icon));
                }
                runOnUiThread(()->{view.favorites=apps;view.invalidate();});
            } catch(Exception e) {
                runOnUiThread(()->{view.favoritesFailed=true;view.invalidate();});
            } finally {if(c!=null)c.disconnect();}
        });
    }
    private void immersive(){
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                |View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive();}
    private void send(String path,String value){
        commands.execute(()->{
            HttpURLConnection c=null;
            try{
                c=SecureTransport.connection("https://"+host+path,fp);
                c.setRequestProperty("X-Winston-Token",token);
                c.setRequestMethod("POST");c.setDoOutput(true);
                byte[] data=value.getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);
                try(OutputStream out=c.getOutputStream()){out.write(data);}
                int status=c.getResponseCode();
                if(status!=200) {
                    if(path.equals("/voice")) {
                        runOnUiThread(()->{if(!isFinishing())Toast.makeText(this,status==409
                            ? "На ТВ выберите поле поиска и повторите."
                            : "Голосовой ввод недоступен. Проверьте подключение и разрешение ADB на ТВ.",Toast.LENGTH_LONG).show();});
                        return;
                    }
                    throw new java.io.IOException();
                }
            }catch(Exception e){
                runOnUiThread(()->{if(!isFinishing())Toast.makeText(this,"Команда не выполнена. Проверьте подключение и доступ ADB на ТВ.",Toast.LENGTH_SHORT).show();});
            }finally{if(c!=null)c.disconnect();}
        });
    }
    private int hapticLevel() {
        return getSharedPreferences("remote_settings",0).getInt("haptic",55);
    }
    private void vibrateKey(int level) {
        if(level<=0) return;
        try {
            android.os.Vibrator vibrator=(android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
            if(vibrator==null || !vibrator.hasVibrator()) return;
            int duration=12+Math.round(level*0.22f);
            if(android.os.Build.VERSION.SDK_INT>=26 && vibrator.hasAmplitudeControl()) {
                int amplitude=Math.max(1,Math.min(255,Math.round(level*2.55f)));
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(duration,amplitude));
            } else if(android.os.Build.VERSION.SDK_INT>=26) {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(duration,android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            } else vibrator.vibrate(duration);
        } catch(RuntimeException ignored) {}
    }
    private int dp(int n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    private android.graphics.drawable.GradientDrawable panel(int color,int edge,int radius) {
        android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();
        g.setColor(color);g.setCornerRadius(dp(radius));g.setStroke(dp(1),edge);return g;
    }
    private void remoteSettings() {
        android.os.Vibrator vibrator=(android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
        boolean available=vibrator!=null && vibrator.hasVibrator();
        android.app.Dialog dialog=new android.app.Dialog(this);
        android.widget.LinearLayout box=new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(dp(22),dp(22),dp(22),dp(20));
        box.setBackground(panel(0xff202a36,0xff374c58,22));
        android.widget.TextView brand=new android.widget.TextView(this);
        brand.setText("WPTV");brand.setTextSize(12);brand.setLetterSpacing(.13f);brand.setTextColor(0xff70ddc9);
        box.addView(brand);
        android.widget.TextView title=new android.widget.TextView(this);
        title.setText("Настройки пульта");title.setTextSize(24);title.setTextColor(0xfff3f6f7);
        title.setTypeface(Typeface.create("sans-serif-medium",0));
        title.setPadding(0,dp(6),0,dp(16));box.addView(title);
        android.widget.TextView value=new android.widget.TextView(this);
        value.setTextSize(16);value.setTextColor(0xffe6eef1);
        int initial=hapticLevel();
        value.setText(initial==0?"Виброотклик выключен":"Виброотклик · "+initial+"%");
        box.addView(value);
        android.widget.SeekBar slider=new android.widget.SeekBar(this);
        slider.setMax(100);slider.setProgress(initial);slider.setEnabled(available);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff70ddc9));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(0xff70ddc9));
        box.addView(slider);
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar bar,int progress,boolean user) {
                value.setText(progress==0?"Виброотклик выключен":"Виброотклик · "+progress+"%");
                if(user)getSharedPreferences("remote_settings",0).edit().putInt("haptic",progress).apply();
            }
            public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            public void onStopTrackingTouch(android.widget.SeekBar bar) {vibrateKey(bar.getProgress());}
        });
        android.widget.TextView hint=new android.widget.TextView(this);
        hint.setTextSize(14);hint.setTextColor(0xffaebdc8);
        hint.setText(available?"Сила отклика при нажатии кнопок.":"На этом устройстве вибрация недоступна.");
        hint.setPadding(0,dp(4),0,dp(18));box.addView(hint);
        android.widget.LinearLayout row=new android.widget.LinearLayout(this);
        row.setGravity(android.view.Gravity.END);box.addView(row);
        android.widget.Button test=dialogButton("Проверить",false);
        test.setEnabled(available);test.setOnClickListener(v->vibrateKey(hapticLevel()));row.addView(test);
        row.addView(new View(this),new android.widget.LinearLayout.LayoutParams(dp(8),1));
        android.widget.Button done=dialogButton("Готово",true);
        done.setOnClickListener(v->dialog.dismiss());row.addView(done);
        dialog.setContentView(box);
        if(dialog.getWindow()!=null) dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.show();
        if(dialog.getWindow()!=null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-dp(32),dp(400)),-2);
        }
    }
    private android.widget.Button dialogButton(String text,boolean primary) {
        android.widget.Button b=new android.widget.Button(this);
        b.setText(text);b.setAllCaps(false);b.setTextSize(14);
        b.setTextColor(primary?0xff102b2b:0xffe6eef1);
        b.setStateListAnimator(null);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x4470ddc9),
            panel(primary?0xff70ddc9:0xff293544,primary?0xff70ddc9:0xff435568,14),null));
        b.setPadding(dp(14),0,dp(14),0);
        b.setMinHeight(dp(44));b.setMinimumHeight(dp(44));return b;
    }
    private static final int SPEECH_REQUEST=601;
    private void voice() {
        android.content.Intent i=new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,"ru-RU");
        i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,"Назовите фильм или сериал");
        try {startActivityForResult(i,SPEECH_REQUEST);}
        catch(android.content.ActivityNotFoundException e) {
            Toast.makeText(this,"На телефоне нет службы распознавания речи.",Toast.LENGTH_LONG).show();
        }
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data) {
        super.onActivityResult(request,result,data);
        if(request==SPEECH_REQUEST && result==RESULT_OK && data!=null) {
            java.util.ArrayList<String> words=data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if(words!=null && !words.isEmpty()) {
                String text=words.get(0).trim();
                if(!text.isEmpty() && text.length()<=200)send("/voice",text);
            }
        }
    }
    private void keyboard(){
        EditText field=new EditText(this);
        field.setSingleLine(true);field.setHint("Текст латиницей");
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(200)});
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Ввод на телевизоре").setView(field)
                .setNegativeButton("Отмена",null).setPositiveButton("Отправить",(a,b)->{
                    String s=field.getText().toString();
                    if(s.matches("[a-zA-Z0-9 ., _-]{1,200}"))send("/text",s);
                    else Toast.makeText(this,"Доступны латиница, цифры и знаки . , _ -",Toast.LENGTH_LONG).show();
                }).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.show();
    }
    @Override protected void onDestroy(){cursorHandler.removeCallbacks(cursorHeartbeat);commands.shutdown();super.onDestroy();}

    private static final class Favorite {
        final String pkg,name;
        final Bitmap icon;
        Favorite(String pkg,String name,Bitmap icon){this.pkg=pkg;this.name=name;this.icon=icon;}
    }
    private final class RemoteView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Handler handler=new Handler(Looper.getMainLooper());
        private float scale,ox,oy;
        private String pressed="";
        private boolean touchpad, favoritesFailed, onPad, moved;
        private float downX,downY,lastX,lastY,pendingX,pendingY;
        private long lastMove;
        private int favoritePage;
        private java.util.ArrayList<Favorite> favorites=new java.util.ArrayList<>();
        private final Paint bitmapPaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Runnable repeat=new Runnable(){public void run(){
            if(repeating(pressed)){perform(pressed);handler.postDelayed(this,180);}
        }};
        RemoteView(){super(RemoteActivity.this);setBackgroundColor(0xff202020);setContentDescription("Пульт телевизора WPTV");}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            scale=Math.min(w/360f,h/680f);ox=(w-360*scale)/2;oy=(h-680*scale)/2;
        }
        private void color(int c){p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(c);}
        private void round(Canvas c,float l,float t,float r,float b,float rad,int col){
            color(col);c.drawRoundRect(l,t,r,b,rad,rad,p);
        }
        private void circle(Canvas c,float x,float y,float r,int col){color(col);c.drawCircle(x,y,r,p);}
        private void line(Canvas c,float... xy){
            Path path=new Path();path.moveTo(xy[0],xy[1]);
            for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
            c.drawPath(path,p);
        }
        private void stroke(int col,float width){
            color(col);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        }
        private void text(Canvas c,String s,float x,float y,float size,int col){
            color(col);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(size);c.drawText(s,x,y-(p.ascent()+p.descent())/2,p);
        }
        private void ring(Canvas c,float x,float y,float r){
            color(0xff303030);
            p.setShader(new LinearGradient(x-r,y-r,x+r,y+r,0xff484848,0xff242424,Shader.TileMode.CLAMP));
            c.drawCircle(x,y,r,p);p.setShader(null);
            stroke(0xff7160aa,1.7f);
            p.setShader(new LinearGradient(x-r,y-r,x+r,y+r,0xffb358d1,0xff2795dc,Shader.TileMode.CLAMP));
            c.drawCircle(x,y,r-1,p);p.setShader(null);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.save();c.translate(ox,oy);c.scale(scale,scale);
            for(int i=0;i<4;i++){
                float x=45+i*90;
                int index=favoritePage*4+i;
                if(index>=favorites.size()) continue;
                Favorite app=favorites.get(index);
                if(app.icon!=null) {
                    c.drawBitmap(app.icon,null,new RectF(x-28,38,x+28,94),bitmapPaint);
                } else {
                    round(c,x-27,39,x+27,93,12,0xff343434);
                    text(c,app.name.isEmpty()?"?":app.name.substring(0,1),x,66,25,-1);
                }
                String label=app.name;
                if(label.length()>10) label=label.substring(0,9)+"…";
                text(c,label,x,107,12,0xffededed);
            }
            circle(c,334,17,15,pressed.equals("settings")?0xff47616c:0xff343434);
            c.save();c.translate(334,17);c.scale(.75f,.75f);icon(c,"settings",0,0);c.restore();
            if(favorites.isEmpty())
                text(c,favoritesFailed?"Не удалось загрузить избранное":"Избранные приложения",150,38,14,0xffbcbcbc);
            if(!touchpad){
                ring(c,180,301,155);ring(c,180,301,47);
                stroke(0xffeeeeee,4);
                line(c,170,201,180,191,190,201);line(c,170,401,180,411,190,401);
                line(c,82,292,73,301,82,310);line(c,278,292,287,301,278,310);
            }else{
        round(c,35,151,325,438,28,0xff303030);
                stroke(0xff8167ba,1.5f);c.drawRoundRect(36,152,324,437,28,28,p);
                text(c,"Тачпад",180,264,24,0xffeeeeee);
                text(c,"Проведите для перемещения",180,300,14,0xffbcbcbc);
                text(c,"Нажмите для выбора",180,324,14,0xffbcbcbc);
            }
            circle(c,171,472,3.5f,touchpad?0xff666666:0xffeeeeee);
            circle(c,189,472,3.5f,touchpad?0xffeeeeee:0xff666666);
            round(c,10,493,67,672,28,pressed.startsWith("vol")?0xff344651:0xff343434);
            text(c,"+",38.5f,521,26,-1);text(c,"VOL",38.5f,566,12,-1);text(c,"−",38.5f,644,26,-1);
            round(c,293,493,350,672,28,pressed.startsWith("ch")?0xff344651:0xff343434);
            text(c,"⌃",321.5f,521,25,-1);text(c,"CH",321.5f,580,13,-1);text(c,"⌄",321.5f,644,25,-1);
            String[] ids={"keyboard","home","apps","back","voice","mute"};
            for(int i=0;i<6;i++){
                float x=103+(i%3)*77,y=540+(i/3)*86;
                circle(c,x,y,27,pressed.equals(ids[i])?0xff47616c:0xff343434);
                icon(c,ids[i],x,y);
            }
            if(!pressed.isEmpty()){
                float[] pos=highlight(pressed);
                if(pos!=null){stroke(0xffa77cde,2);c.drawCircle(pos[0],pos[1],20,p);}
            }
            c.restore();
        }
        private void icon(Canvas c,String id,float x,float y){
            c.save();c.translate(x,y);stroke(0xffeeeeee,2);
            switch(id){
                case "settings":
                    c.drawCircle(0,0,6,p);c.drawCircle(0,0,2,p);
                    for(int i=0;i<8;i++){line(c,0,-7,0,-10);c.rotate(45);}break;
                case "keyboard":
                    c.drawRoundRect(-13,-9,13,9,3,3,p);
                    for(int i=-8;i<=8;i+=4){line(c,i,-4,i,-3);line(c,i,0,i,1);}
                    line(c,-6,5,6,5);break;
                case "home":line(c,-12,0,0,-12,12,0);line(c,-9,-2,-9,10,9,10,9,-2);break;
                case "apps":
                    for(int a=-1;a<=1;a++)for(int b=-1;b<=1;b++)circle(c,a*7,b*7,2.4f,0xffeeeeee);break;
                case "mute":
                    line(c,-12,-4,-7,-4,0,-10,0,10,-7,4,-12,4,-12,-4);
                    line(c,5,-4,11,4);line(c,11,-4,5,4);break;
                case "voice":
                    c.drawRoundRect(-5,-12,5,4,5,5,p);
                    c.drawArc(-9,-7,9,9,0,180,false,p);line(c,0,9,0,13);break;
                case "back":line(c,-3,-9,-12,-1,-3,7);line(c,-11,-1,5,-1,11,4,11,9);break;
            }
            c.restore();
        }
        private float[] highlight(String id){
            switch(id){
                case "19":return new float[]{180,198};case "20":return new float[]{180,405};
                case "21":return new float[]{78,301};case "22":return new float[]{282,301};
                case "23":return new float[]{180,301};default:return null;
            }
        }
        private String hit(float x,float y){
            if(y>=0 && y<=34 && x>=310 && x<360) return "settings";
            if(y>=36 && y<=113 && x>=0 && x<360) {
                int i=favoritePage*4+Math.min(3,(int)(x/90));
                return i<favorites.size()?"fav"+i:"";
            }
            if(y>=455 && y<=485 && x>=145 && x<=215)return "page";
            if(touchpad && x>=35 && x<=325 && y>=151 && y<=438)return "pad";
            float dx=x-180,dy=y-301;
            if(!touchpad && dx*dx+dy*dy<=155*155){
                if(dx*dx+dy*dy<49*49)return "23";
                return Math.abs(dx)>Math.abs(dy)?(dx<0?"21":"22"):(dy<0?"19":"20");
            }
            if(y>=490 && y<=674 && x>=8 && x<=69)return y<581?"vol+":"vol-";
            if(y>=490 && y<=674 && x>=291 && x<=352)return y<581?"ch+":"ch-";
            if(y>=505 && y<=660 && x>=70 && x<290){
                int col=Math.min(2,Math.max(0,Math.round((x-103)/77)));
                String[] ids={"keyboard","home","apps","back","voice","mute"};
                return ids[(y<582?0:3)+col];
            }
            return "";
        }
        private boolean repeating(String id){
            return id.equals("vol+")||id.equals("vol-")||id.equals("ch+")||id.equals("ch-");
        }
        private void perform(String id){
            if(id.startsWith("fav")){
                int i=Integer.parseInt(id.substring(3));
                if(i<favorites.size())send("/launch",favorites.get(i).pkg);
                return;
            }
            if(id.equals("page")){touchpad=!touchpad;updateCursor();invalidate();return;}
            switch(id){
                case "settings":remoteSettings();break;
                case "vol+":send("/key","24");break;case "vol-":send("/key","25");break;
                case "ch+":send("/key","166");break;case "ch-":send("/key","167");break;
                case "home":send("/key","3");break;case "back":send("/key","4");break;
                case "apps":send("/key","284");break;case "mute":send("/key","164");break;
                case "voice":voice();break;case "keyboard":keyboard();break;
                default:if(id.matches("19|20|21|22|23"))send("/key",id);
            }
        }
        private void flushPad(boolean click) {
            int dx=Math.max(-500,Math.min(500,Math.round(pendingX)));
            int dy=Math.max(-500,Math.min(500,Math.round(pendingY)));
            pendingX-=dx;pendingY-=dy;
            if((dx!=0 || dy!=0 || click) && pointer!=null)pointer.move(dx,dy,click);
            lastMove=android.os.SystemClock.uptimeMillis();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            float x=(e.getX()-ox)/scale,y=(e.getY()-oy)/scale;
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    downX=lastX=x;downY=lastY=y;
                    pressed=hit(x,y);onPad=pressed.equals("pad");moved=false;
                    pendingX=pendingY=0;invalidate();
                    if(!pressed.isEmpty() && !onPad) vibrateKey(hapticLevel());
                    if(repeating(pressed)){perform(pressed);handler.postDelayed(repeat,450);}
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if(onPad) {
                        if(Math.hypot(x-downX,y-downY)>3)moved=true;
                        if(moved) {
                            pendingX+=(x-lastX)*3;pendingY+=(y-lastY)*3;
                            if(android.os.SystemClock.uptimeMillis()-lastMove>=16)flushPad(false);
                        }
                        lastX=x;lastY=y;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    handler.removeCallbacks(repeat);
                    if(onPad) {
                        onPad=false;pressed="";
                        if(moved) {pendingX+=(x-lastX)*3;pendingY+=(y-lastY)*3;flushPad(false);}
                        else {vibrateKey(hapticLevel());flushPad(true);}
                        invalidate();return true;
                    }
                    String id=pressed;pressed="";invalidate();
                    if(downY>=36 && downY<=113 && Math.abs(x-downX)>65 && favorites.size()>4) {
                        int pages=(favorites.size()+3)/4;
                        favoritePage=(favoritePage+(x<downX?1:pages-1))%pages;invalidate();return true;
                    }
                    if(downY>=455 && downY<=485 && Math.abs(x-downX)>65) {
                        touchpad=x<downX;updateCursor();invalidate();return true;
                    }
                    if(!id.isEmpty() && id.equals(hit(x,y)) && !repeating(id)){performClick();perform(id);}
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(repeat);onPad=false;pressed="";invalidate();return true;
                default:return true;
            }
        }
        @Override public boolean performClick(){super.performClick();return true;}
        @Override protected void onDetachedFromWindow(){handler.removeCallbacks(repeat);super.onDetachedFromWindow();}
    }
}
