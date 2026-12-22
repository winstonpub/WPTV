package app.winstonpub.tv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.*;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.Random;

/** Bounded, user-initiated HTTPS throughput measurement. */
public final class SpeedTestActivity extends Activity {
    private TextView result, status;
    private Button start;
    private volatile boolean cancelled;
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private TextView label(String s,int size,int color) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(56),dp(28),dp(56),dp(28)); root.setBackground(SettingsWidgets.background());
        TextView title=label("Проверка скорости",30,Color.WHITE); title.setTypeface(Typeface.DEFAULT,Typeface.BOLD); root.addView(title);
        TextView note=label("Проверка соединения телевизора через Cloudflare. Расход до 14 МБ трафика.",17,0xffb5c5ce);
        note.setPadding(0,dp(6),0,dp(20)); root.addView(note);
        LinearLayout panel=new LinearLayout(this); panel.setOrientation(1); panel.setPadding(dp(24),dp(20),dp(24),dp(20));
        panel.setBackground(SettingsWidgets.card(this,false)); root.addView(panel,new LinearLayout.LayoutParams(-1,-2));
        result=label("↓ —     ↑ —     Задержка —",26,Accent.EDGE[Prefs.accent()]); panel.addView(result);
        status=label("Готово к проверке",17,0xffb5c5ce); status.setPadding(0,dp(8),0,0); panel.addView(status);
        start=new Button(this); start.setAllCaps(false); start.setText("Начать проверку"); start.setTextSize(20);
        start.setTextColor(Color.WHITE); start.setBackgroundTintList(null); SettingsWidgets.focusable(start);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(260),dp(58)); lp.topMargin=dp(18);
        root.addView(start,lp); setContentView(root);
        start.setOnClickListener(v->runTest()); start.requestFocus();
    }
    private HttpURLConnection open(String path) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL("https://speed.cloudflare.com"+path).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(20000); c.setUseCaches(false);
        c.setRequestProperty("User-Agent","WPTV"); return c;
    }
    private long receive(int bytes) throws Exception {
        HttpURLConnection c=open("/__down?bytes="+bytes+"&_="+System.nanoTime());
        long start=SystemClock.elapsedRealtime(); int total=0;
        try {
            if (c.getResponseCode()!=200) throw new Exception("HTTP "+c.getResponseCode());
            try (InputStream in=c.getInputStream()) {
                byte[] buf=new byte[32768]; int n;
                while ((n=in.read(buf))!=-1) { total+=n; if (cancelled || total>bytes) throw new Exception("Остановлено"); }
            }
            if (total!=bytes) throw new Exception("Неполный ответ");
            return Math.max(1,SystemClock.elapsedRealtime()-start);
        } finally { c.disconnect(); }
    }
    private long upload(byte[] data) throws Exception {
        HttpURLConnection c=open("/__up"); c.setRequestMethod("POST"); c.setDoOutput(true);
        c.setFixedLengthStreamingMode(data.length); c.setRequestProperty("Content-Type","application/octet-stream");
        long start=SystemClock.elapsedRealtime();
        try {
            try (OutputStream out=c.getOutputStream()) { out.write(data); }
            if (c.getResponseCode()!=200) throw new Exception("HTTP "+c.getResponseCode());
            return Math.max(1,SystemClock.elapsedRealtime()-start);
        } finally { c.disconnect(); }
    }
    private void runTest() {
        start.setEnabled(false); status.setText("Измеряем задержку…"); result.setText("↓ —     ↑ —     Задержка —");
        new Thread(()->{
            try {
                long[] latency=new long[3];
                for (int i=0;i<3;i++) latency[i]=receive(1);
                java.util.Arrays.sort(latency);
                runOnUiThread(()->status.setText("Измеряем скорость загрузки…"));
                long down=receive(10*1024*1024);
                runOnUiThread(()->status.setText("Измеряем скорость отправки…"));
                byte[] data=new byte[2*1024*1024]; new Random().nextBytes(data);
                long up=upload(data);
                String s=String.format(Locale.getDefault(),"↓ %.1f Мбит/с     ↑ %.1f Мбит/с     Задержка %d мс",
                    10*1024*1024*8.0/down/1000, data.length*8.0/up/1000,latency[1]);
                runOnUiThread(()->{ if (!cancelled) { result.setText(s); status.setText("Проверка завершена"); start.setEnabled(true); start.setText("Повторить"); } });
            } catch (Exception e) {
                runOnUiThread(()->{ if (!cancelled) { status.setText("Проверка не удалась. Проверьте соединение и повторите."); start.setEnabled(true); } });
            }
        },"speed-test").start();
    }
    @Override protected void onDestroy() { cancelled=true; super.onDestroy(); }
}
