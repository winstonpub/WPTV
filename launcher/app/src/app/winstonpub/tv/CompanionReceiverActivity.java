package app.winstonpub.tv;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/** Pairing display. The connection continues after leaving this screen. */
public final class CompanionReceiverActivity extends Activity {
    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }
    private GradientDrawable panel(int color, int edge, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radius)); g.setStroke(dp(1), edge);
        return g;
    }
    private TextView text(LinearLayout parent, String value, int size, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        parent.addView(t);
        return t;
    }
    private void gap(LinearLayout p, int height) { p.addView(new View(this), new LinearLayout.LayoutParams(1, dp(height))); }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l;
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.addView(new Background(), new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        LinearLayout content = column();
        int width = Math.min(dp(820), getResources().getDisplayMetrics().widthPixels - dp(80));
        root.addView(content, new FrameLayout.LayoutParams(width, -2, Gravity.CENTER));
        TextView brand = text(content, "WPTV", 14, 0xff70ddc9, true);
        brand.setLetterSpacing(0.13f);
        gap(content, 12);
        text(content, "Компаньон", 38, 0xfff3f6f7, true);
        gap(content, 8);
        text(content, "Подключите телефон для отправки фотографий и APK на телевизор.", 19, 0xffaebdc8, false);
        gap(content, 25);
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(24), dp(24), dp(28), dp(24));
        card.setBackground(panel(0xff202a36, 0xff374c58, 24));
        content.addView(card, new LinearLayout.LayoutParams(-1, -2));
        ImageView qr = new ImageView(this);
        int side = dp(230);
        qr.setScaleType(ImageView.ScaleType.CENTER);
        qr.setBackground(panel(0xffffffff, 0xffffffff, 12));
        qr.setContentDescription("QR-код подключения");
        card.addView(qr, new LinearLayout.LayoutParams(side, side));
        LinearLayout details = column();
        details.setPadding(dp(28), 0, 0, 0);
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        text(details, "QR-КОД", 13, 0xff70ddc9, true).setLetterSpacing(0.08f);
        gap(details, 10);
        text(details, "Откройте компаньон на телефоне и отсканируйте QR-код.", 21, 0xfff1f5f7, true);
        gap(details, 20);
        text(details, "Или введите код подключения", 16, 0xffaebdc8, false);
        gap(details, 6);
        TextView code = text(details, "", 32, 0xffb7a3f4, true);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        gap(content, 16);
        text(content, "Телефон и телевизор должны быть в одной сети Wi-Fi. Код действует 5 минут.", 15, 0xffaebdc8, false);
        CompanionLink link = CompanionLink.INSTANCE;
        if (!link.start(this)) { code.setText("Нет сети"); return; }
        text(details, "При ручном подключении сравните отпечаток ТВ с телефоном", 12, 0xffaebdc8, false);
        text(details, link.fingerprint(), 12, 0xffaebdc8, false);
        TextView phones=new TextView(this);
        phones.setText("Подключённые телефоны");
        phones.setTextColor(0xffffffff);phones.setTextSize(18);phones.setGravity(Gravity.CENTER);
        phones.setFocusable(true);phones.setPadding(dp(16),dp(10),dp(16),dp(10));
        phones.setBackground(SettingsWidgets.menuRow(this,false));
        phones.setOnFocusChangeListener((v,f)->v.setBackground(SettingsWidgets.menuRow(this,f)));
        phones.setOnClickListener(v -> showPhones(link));
        content.addView(phones);
        String pin = link.code();
        android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
        timer.postDelayed(new Runnable() {
            public void run() {
                if(isFinishing() || isDestroyed()) return;
                if(link.remaining()==0) { link.renewCode(); recreate(); }
                else timer.postDelayed(this,1000);
            }
        },1000);
        code.setLetterSpacing(0f);
        code.setText(pin);
        String host = "ranchu".equals(android.os.Build.HARDWARE) || "goldfish".equals(android.os.Build.HARDWARE)
                ? "127.0.0.1" : CompanionLink.localAddress();
        try {
            String payload = "winstonpub://connect?host=" + host + "&port=" + link.port() + "&code=" + pin + "&fp=" + link.fingerprint();
            if (!host.matches("[0-9.]+")) throw new IllegalArgumentException();
            Map<EncodeHintType,Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 4);
            BitMatrix m = new MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints);
            int unit = Math.max(1, side / m.getWidth()), offset = (side - unit * m.getWidth()) / 2;
            int[] pixels = new int[side * side]; Arrays.fill(pixels, Color.WHITE);
            for (int y = 0; y < m.getHeight(); y++) for (int x = 0; x < m.getWidth(); x++)
                if (m.get(x,y)) for (int dy = 0; dy < unit; dy++)
                    Arrays.fill(pixels, (offset + y * unit + dy) * side + offset + x * unit,
                            (offset + y * unit + dy) * side + offset + (x + 1) * unit, Color.BLACK);
            qr.setImageBitmap(Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888));
        } catch (Exception e) { qr.setContentDescription("Используйте код подключения"); }
    }

    private void showPhones(CompanionLink link) {
        java.util.Map<String,?> devices=link.paired();
        String[] keys=devices.keySet().toArray(new String[0]);
        String[] names=new String[keys.length];
        for(int i=0;i<keys.length;i++) names[i]=String.valueOf(devices.get(keys[i]));
        WptvDialog d=new WptvDialog(this,"Подключённые телефоны",keys.length==0?"Подключённых телефонов пока нет.":null);
        for(int i=0;i<keys.length;i++){
            final int index=i;
            d.option(names[i],false,()->{
                WptvDialog confirm=new WptvDialog(this,names[index],"Отключить телефон?");
                confirm.button("Отмена",null);
                confirm.button("Отключить",()->{link.revoke(keys[index]);showPhones(link);});
                confirm.show();
            });
        }
        d.button("Закрыть",null);d.show();
    }
    private final class Background extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Background() { super(CompanionReceiverActivity.this); }
        @Override protected void onDraw(Canvas c) {
            SettingsBackdrop.draw(c, getWidth(), getHeight());
        }
    }
}
