package app.winstonpub.companion;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.animation.AlphaAnimation;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Paired screen viewer with direct touch coordinates. */
public final class ScreenActivity extends Activity {
    private ImageView image;
    private LinearLayout bar;
    private TextView error;
    private String host,token,fp;
    private volatile boolean active;
    private volatile HttpURLConnection current;
    private Thread worker;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService input=Executors.newSingleThreadExecutor();
    private final Runnable hide=()->{if(active){bar.setVisibility(View.GONE);immersive();}};
    private float startX,startY;
    private long lastSent;
    private boolean touching,moved;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            |View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            |View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    private void showBar() {
        bar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hide);handler.postDelayed(hide,5000);
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences p=getSharedPreferences("pairing",0);
        host=p.getString("host","");token=p.getString("token","");fp=p.getString("fp","");
        if(!host.matches("[0-9.]+:[0-9]{1,5}") || !token.matches("[0-9a-f]{64}") || !fp.matches("[0-9a-f]{64}")) {
            finish();return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);setContentView(root);
        image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(image,new FrameLayout.LayoutParams(-1,-1));
        image.setOnTouchListener((v,e)->touch(e));
        error=new TextView(this);error.setText("Подключение…");error.setTextColor(0xffe6eef1);
        error.setTextSize(16);root.addView(error,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16),dp(6),dp(48),dp(6));bar.setBackgroundColor(0xe6202a36);
        root.addView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        LinearLayout back=new LinearLayout(this);
        back.setGravity(Gravity.CENTER);
        GradientDrawable backShape=new GradientDrawable();
        backShape.setColor(0xff293544);backShape.setCornerRadius(dp(14));backShape.setStroke(dp(1),0xff435568);
        back.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x4470ddc9),backShape,null));
        back.setPadding(dp(12),0,dp(14),0);
        back.setMinimumHeight(dp(44));back.setContentDescription("Назад");
        back.setFocusable(true);
        TextView arrow=new TextView(this);
        arrow.setText("‹");arrow.setTextSize(25);arrow.setTextColor(0xff70ddc9);
        arrow.setIncludeFontPadding(false);back.addView(arrow);
        TextView backLabel=new TextView(this);
        backLabel.setText("Назад");backLabel.setTextSize(15);backLabel.setTextColor(0xffe6eef1);
        backLabel.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
        backLabel.setPadding(dp(6),0,0,0);back.addView(backLabel);
        back.setOnClickListener(v->finish());bar.addView(back);
        TextView title=new TextView(this);title.setText("Просмотр экрана ТВ");title.setTextSize(20);
        title.setTextColor(0xffe6eef1);title.setPadding(dp(16),0,0,0);bar.addView(title);
        View dot=new View(this);
        GradientDrawable green=new GradientDrawable();green.setShape(GradientDrawable.OVAL);green.setColor(0xff42ed89);
        dot.setBackground(green);dot.setContentDescription("Трансляция активна");
        FrameLayout.LayoutParams d=new FrameLayout.LayoutParams(dp(12),dp(12),Gravity.TOP|Gravity.RIGHT);
        d.topMargin=dp(12);d.rightMargin=dp(12);root.addView(dot,d);
        AlphaAnimation blink=new AlphaAnimation(1f,.3f);blink.setDuration(650);
        blink.setRepeatMode(AlphaAnimation.REVERSE);blink.setRepeatCount(AlphaAnimation.INFINITE);dot.startAnimation(blink);
        root.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_UP)showBar();return true;});
        immersive();showBar();
    }
    private float[] point(float x,float y) {
        if(image.getDrawable()==null || image.getWidth()==0 || image.getHeight()==0)return null;
        float w=image.getDrawable().getIntrinsicWidth(),h=image.getDrawable().getIntrinsicHeight();
        float k=Math.min(image.getWidth()/w,image.getHeight()/h);
        float left=(image.getWidth()-w*k)/2f,top=(image.getHeight()-h*k)/2f;
        float nx=(x-left)/(w*k),ny=(y-top)/(h*k);
        if(nx<0 || nx>1 || ny<0 || ny>1)return null;
        return new float[]{nx,ny};
    }
    private void sendTouch(float[] end,int mode) {
        if(end==null || !active)return;
        String body=Math.round(startX*1000)+","+Math.round(startY*1000)+","+
            Math.round(end[0]*1000)+","+Math.round(end[1]*1000)+","+mode;
        post("/screen-touch",body);
    }
    private boolean touch(MotionEvent e) {
        float[] p=point(e.getX(),e.getY());
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if(e.getY()<dp(32) && bar.getVisibility()!=View.VISIBLE){showBar();return true;}
                if(p==null){showBar();return true;}
                startX=p[0];startY=p[1];lastSent=android.os.SystemClock.uptimeMillis();
                touching=true;moved=false;sendTouch(p,0);return true;
            case MotionEvent.ACTION_MOVE:
                if(touching && p!=null) {
                    if(Math.hypot(p[0]-startX,p[1]-startY)>.012)moved=true;
                    long now=android.os.SystemClock.uptimeMillis();
                    if(now-lastSent>200){sendTouch(p,0);lastSent=now;}
                }
                return true;
            case MotionEvent.ACTION_UP:
                if(touching && p!=null) {
                    if(Math.hypot(p[0]-startX,p[1]-startY)>.012)moved=true;
                    sendTouch(p,moved?2:1);
                }
                touching=false;return true;
            case MotionEvent.ACTION_CANCEL:touching=false;return true;
            default:return true;
        }
    }
    private void post(String path,String body) {
        input.execute(()->{
            HttpURLConnection c=null;
            try {
                c=SecureTransport.connection("https://"+host+path,fp);
                c.setConnectTimeout(4000);c.setReadTimeout(7000);
                c.setRequestProperty("X-Winston-Token",token);c.setRequestMethod("POST");c.setDoOutput(true);
                byte[] data=body.getBytes(StandardCharsets.US_ASCII);c.setFixedLengthStreamingMode(data.length);
                try(OutputStream out=c.getOutputStream()){out.write(data);}
                if(c.getResponseCode()!=200 && path.equals("/screen-touch"))
                    runOnUiThread(()->{if(active){error.setText("Не удалось передать касание");error.setVisibility(View.VISIBLE);handler.postDelayed(()->error.setVisibility(View.GONE),1800);}});
            } catch(Exception ignored) {} finally {if(c!=null)c.disconnect();}
        });
    }
    @Override protected void onResume() {
        super.onResume();if(image==null)return;
        active=true;showBar();
        worker=new Thread(()->{
            while(active && !Thread.currentThread().isInterrupted()) {
                HttpURLConnection c=null;
                try {
                    c=SecureTransport.connection("https://"+host+"/screen",fp);current=c;
                    c.setRequestProperty("X-Winston-Token",token);
                    c.setConnectTimeout(5000);c.setReadTimeout(20000);
                    if(c.getResponseCode()!=200)throw new java.io.IOException();
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    try(InputStream in=c.getInputStream()) {
                        byte[] buf=new byte[8192];int n;
                        while((n=in.read(buf))!=-1) {
                            if(bytes.size()+n>8*1024*1024)throw new java.io.IOException();
                            bytes.write(buf,0,n);
                        }
                    }
                    byte[] data=bytes.toByteArray();Bitmap frame=BitmapFactory.decodeByteArray(data,0,data.length);
                    if(frame==null)throw new java.io.IOException();
                    runOnUiThread(()->{if(active){image.setImageBitmap(frame);error.setVisibility(View.GONE);}});
                } catch(Exception e) {
                    if(active)runOnUiThread(()->{if(active){error.setText("Нет кадра · проверьте подключение");error.setVisibility(View.VISIBLE);}});
                } finally {current=null;if(c!=null)c.disconnect();}
                try {Thread.sleep(1200);} catch(InterruptedException e){break;}
            }
        },"screen-viewer");worker.start();
    }
    @Override public void onBackPressed(){finish();}
    @Override protected void onPause() {
        active=false;handler.removeCallbacksAndMessages(null);
        HttpURLConnection c=current;if(c!=null)c.disconnect();
        if(worker!=null)worker.interrupt();
        if(host!=null && token!=null && fp!=null)post("/screen-stop","stop");
        super.onPause();
    }
    @Override protected void onDestroy(){input.shutdown();super.onDestroy();}
}
