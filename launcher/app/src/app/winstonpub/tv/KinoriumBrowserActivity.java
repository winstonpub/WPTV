package app.winstonpub.tv;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visible, ordinary browser for a site's interactive verification when required. */
public final class KinoriumBrowserActivity extends Activity {
    private WebView web;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        String id=Prefs.kinoriumNick();
        if(!id.matches("[1-9][0-9]{0,17}")) { finish(); return; }
        KinoriumRenderedList.ensureWebViewDirectory();
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF171B29);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(20,8,20,8);
        TextView help=new TextView(this);
        help.setTextColor(Color.WHITE);
        help.setText("Кинориум · Завершите проверку сайта, если она появится");
        header.addView(help,new LinearLayout.LayoutParams(0,-2,1));
        Button done=new Button(this);
        done.setText("Готово");
        done.setOnClickListener(v -> finishCheck());
        header.addView(done);
        root.addView(header);
        web=new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r) {
                if(!r.isForMainFrame()) return false;
                String host=r.getUrl().getHost();
                return !"https".equals(r.getUrl().getScheme()) ||
                        !("ru.kinorium.com".equals(host) || "kinorium.com".equals(host));
            }
        });
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        web.loadUrl("https://ru.kinorium.com/user/"+id+"/");
    }
    private void finishCheck() {
        CookieManager.getInstance().flush();
        Recs.get(getApplicationContext()).retryKinorium();
        finish();
    }
    @Override public void onBackPressed() {
        if(web!=null && web.canGoBack()) web.goBack(); else finishCheck();
    }
    @Override protected void onDestroy() {
        if(web!=null) {
            if(web.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup)web.getParent()).removeView(web);
            web.destroy(); web=null;
        }
        super.onDestroy();
    }
}
