package app.winstonpub.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONTokener;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Renders an already accessible public list with the standard Android WebView. */
final class KinoriumRenderedList {
    private static boolean directoryReady;
    private static final long TIMEOUT_MS = 22000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void ensureWebViewDirectory() {
        if (android.os.Build.VERSION.SDK_INT >= 28 && !directoryReady) {
            String name = android.app.Application.getProcessName();
            WebView.setDataDirectorySuffix(name.endsWith(":home") ? "kinorium_home" : "kinorium_main");
            directoryReady = true;
        }
    }

    static String read(Context context, String address) throws IOException {
        return read(context, address, false);
    }

    static String read(Context context, String address, boolean profile) throws IOException {
        return read(context, address, profile, false);
    }

    static String badges(Context context, String address) throws IOException {
        return read(context, address, false, true);
    }

    private static String read(Context context, String address, boolean profile, boolean badges) throws IOException {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        AtomicReference<WebView> view = new AtomicReference<>();
        AtomicReference<String> error = new AtomicReference<>();
        long started = android.os.SystemClock.elapsedRealtime();
        MAIN.post(() -> {
            try {
                ensureWebViewDirectory();
                WebView web = new WebView(context);
                view.set(web);
                web.getSettings().setJavaScriptEnabled(true);
                web.getSettings().setDomStorageEnabled(true);
                web.getSettings().setAllowFileAccess(false);
                web.getSettings().setAllowContentAccess(false);
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
                web.measure(android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY));
                web.layout(0, 0, 1280, 720);
                web.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest request) {
                        String host = request.getUrl().getHost();
                        return request.isForMainFrame() && !("https".equals(request.getUrl().getScheme())
                                && "ru.kinorium.com".equals(host));
                    }
                });
                web.loadUrl(address);
                Runnable sample = new Runnable() {
                    private int previousCards = -1;
                    @Override public void run() {
                        if (finished.getCount() == 0) return;
                        String sampleHtml = profile ? "(function(){var d=document.documentElement;if(!d)return '';"
                                + "var c=document.querySelector('link[rel=canonical]');"
                                + "var id=c&&((c.href.match(/\\/user\\/(\\d+)/)||[])[1]);"
                                + "var img=document.querySelector('.userPage__avatar-box img, img.avatar.photo');"
                                + "if(!img&&id){var links=document.querySelectorAll('a.userAvatar');"
                                + "for(var i=0;i<links.length;i++){if(new URL(links[i].href).pathname==='/user/'+id+'/'){img=links[i].querySelector('img');if(img)break;}}}"
                                + "var src=img&&(img.currentSrc||img.src);"
                                + "if(!src){var m=document.querySelector('meta[property=\"og:image\"]');src=m&&m.content;}"
                                + "var tag='';if(src){var t=document.createElement('img');t.className='avatar photo';"
                                + "t.setAttribute('data-wptv-avatar','1');t.src=src;tag=t.outerHTML;}"
                                + "var name='';var links=document.querySelectorAll('a[href]');"
                                + "for(var j=0;id&&j<links.length;j++){var a=links[j];"
                                + "if(new URL(a.href).pathname.replace(/\\/$/,'')!=='/user/'+id)continue;"
                                + "var n=(a.classList.contains('userAvatar')&&a.getAttribute('title'))"
                                + "||(a.closest('h1.username')&&a.textContent.trim());"
                                + "if(n){name=n;break;}}"
                                + "if(!name){var heading=document.querySelector('h1.username');"
                                + "if(heading)name=heading.textContent.trim();}"
                                + "if(!name){var title=document.title.match(/^(.+?)\\s+[—–|]\\s+(?:Кинориум|Kinorium)/i);if(title)name=title[1].trim();}"
                                + "if(name){var n=document.createElement('span');n.setAttribute('data-wptv-profile-name',name);tag=n.outerHTML+tag;}"
                                + "return tag+d.outerHTML;})()" :
                                "(function(){return document.documentElement?document.documentElement.outerHTML:'';})()";
                        web.evaluateJavascript(sampleHtml, response -> {
                            if (finished.getCount() == 0) return;
                            try {
                                Object decoded = new JSONTokener(response).nextValue();
                                String html = decoded instanceof String ? (String)decoded : "";
                                if (html.contains("<title>Checking browser</title>") ||
                                        html.contains("JavaScript is required to continue")) {
                                    if (android.os.SystemClock.elapsedRealtime() - started < TIMEOUT_MS - 2000) {
                                        MAIN.postDelayed(this, 1000);
                                        return;
                                    }
                                    error.set("Кинориум требует проверку браузера. Откройте проверку сайта в настройках.");
                                    finished.countDown();
                                    return;
                                }
                                if (!html.isEmpty() && html.length() <= 5 * 1024 * 1024) {
                                    result.set(html);
                                    // The collection is populated after the initial HTML loads.
                                    boolean ready = badges ? html.contains("class=\"badgesList\"") : profile
                                            ? html.contains("rel=\"canonical\" href=\"https://ru.kinorium.com/user/")
                                            : html.contains("data-movieid") && html.contains("data-moviename")
                                                    || html.contains("filmList__item") || html.contains("filmList__movie");
                                    int cards = badges ? html.split("badgesList__item-img", -1).length - 1
                                            : html.split("data-movieid=", -1).length - 1;
                                    boolean stable = previousCards == cards;
                                    previousCards = cards;
                                    if (ready && (profile || stable)) {
                                        finished.countDown();
                                        return;
                                    }
                                }
                            } catch (Exception ignored) {}
                            if (android.os.SystemClock.elapsedRealtime() - started < TIMEOUT_MS - 1000)
                                MAIN.postDelayed(this, 1000);
                            else finished.countDown();
                        });
                    }
                };
                MAIN.postDelayed(sample, 2500);
            } catch (RuntimeException e) {
                error.set("Не удалось открыть список в WebView");
                finished.countDown();
            }
        });
        try {
            finished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Синхронизация прервана", e);
        } finally {
            finished.countDown();
            MAIN.post(() -> {
                WebView web = view.getAndSet(null);
                if (web != null) { web.stopLoading(); web.destroy(); }
            });
        }
        if (error.get() != null) throw new IOException(error.get());
        if (result.get() == null) throw new IOException("Страница списка не загрузилась");
        return result.get();
    }
}
