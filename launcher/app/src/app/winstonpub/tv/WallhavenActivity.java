package app.winstonpub.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Wallhaven's public SFW search. Originals are only fetched after the user chooses an action. */
public final class WallhavenActivity extends Activity {
    private static final String[] TOPICS={"Все","Природа","Горы","Космос","Города","Море","Абстракция"};
    private static final String[] QUERY={"","nature","mountains","space","city","ocean","abstract"};
    private static final String[] SORTS={"Популярные","Новые","Случайные"};
    private static final String[] SORT_IDS={"toplist","date_added","random"};
    private final ExecutorService network=Executors.newSingleThreadExecutor();
    private final ExecutorService images=Executors.newFixedThreadPool(2);
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(24*1024*1024) {
        protected int sizeOf(String key,Bitmap b) { return b.getByteCount(); }
    };
    private final ArrayList<Wall> walls=new ArrayList<>();
    private final ArrayList<TextView> topicButtons=new ArrayList<>(), sortButtons=new ArrayList<>();
    private EditText search;
    private TextView status, pageLabel, quality;
    private GridView grid;
    private Tiles tiles;
    private int topic, sort, page=1, pages=1, generation;
    private boolean uhd=true, busy, saving;
    private String query="", seed="", target;
    private volatile boolean closed;
    private Dialog dialog;

    private static final class Wall {
        final String id,thumb,path;
        final int width,height;
        Wall(JSONObject o) throws Exception {
            id=o.getString("id"); path=allowed(o.getString("path"));
            JSONObject t=o.getJSONObject("thumbs");
            thumb=allowed(t.optString("large",t.optString("small")));
            width=o.getInt("dimension_x"); height=o.getInt("dimension_y");
        }
    }
    private static String allowed(String value) throws IOException {
        URL u=new URL(value);
        String h=u.getHost();
        if(!"https".equalsIgnoreCase(u.getProtocol()) || u.getUserInfo()!=null
                || !("wallhaven.cc".equalsIgnoreCase(h) || h.toLowerCase(java.util.Locale.ROOT).endsWith(".wallhaven.cc")))
            throw new IOException("Недопустимый адрес изображения");
        return value;
    }
    private int dp(int n) { return SettingsWidgets.dp(this,n); }
    private TextView text(String s,int size,int color) {
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    private TextView chip(String s,Runnable action) {
        TextView v=text(s,16,Color.WHITE); v.setGravity(Gravity.CENTER); v.setPadding(dp(13),0,dp(13),0);
        v.setFocusable(true); v.setClickable(true); v.setOnClickListener(w->action.run());
        style(v,false);
        v.setOnFocusChangeListener((w,f)->style(v,f || Boolean.TRUE.equals(v.getTag())));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(42)); lp.rightMargin=dp(7);
        v.setLayoutParams(lp);
        return v;
    }
    private void style(View v,boolean selected) { v.setBackground(SettingsWidgets.card(this,selected)); }
    private void mark(TextView v,boolean selected) { v.setTag(selected); style(v,selected || v.hasFocus()); }
    private void horizontal(LinearLayout root,LinearLayout row) {
        HorizontalScrollView sc=new HorizontalScrollView(this); sc.setHorizontalScrollBarEnabled(false);
        sc.addView(row); root.addView(sc,new LinearLayout.LayoutParams(-1,-2));
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        target=getIntent().getStringExtra("target");
        LinearLayout root=new LinearLayout(this); root.setOrientation(1);
        root.setPadding(dp(42),dp(22),dp(42),dp(16)); root.setBackground(SettingsWidgets.background());
        TextView title=text("Обои Wallhaven",30,Color.WHITE); title.setTypeface(Typeface.DEFAULT_BOLD); root.addView(title);
        TextView subtitle=text("Выберите обои для главного экрана или заставки",16,0xffb5c5ce);
        subtitle.setPadding(0,0,0,dp(10)); root.addView(subtitle);
        LinearLayout searchRow=new LinearLayout(this); searchRow.setGravity(Gravity.CENTER_VERTICAL); root.addView(searchRow);
        search=new EditText(this); search.setSingleLine(true); search.setTextColor(Color.WHITE);
        search.setHintTextColor(0xff9caeb9); search.setHint("Поиск, например mountains");
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH); search.setBackground(SettingsWidgets.card(this,false));
        search.setPadding(dp(14),0,dp(14),0);
        searchRow.addView(search,new LinearLayout.LayoutParams(0,dp(46),1));
        search.setOnEditorActionListener((v,id,e)->{
            if(id==EditorInfo.IME_ACTION_SEARCH || id==EditorInfo.IME_ACTION_DONE) { submit(); return true; }
            return false;
        });
        TextView go=chip("Найти",this::submit); LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-2,dp(46));
        gp.leftMargin=dp(8); searchRow.addView(go,gp);
        LinearLayout topics=new LinearLayout(this); topics.setPadding(0,dp(8),0,dp(5)); horizontal(root,topics);
        for(int i=0;i<TOPICS.length;i++) {
            final int n=i; TextView v=chip(TOPICS[i],()->{
                topic=n; query=QUERY[n]; search.setText(""); page=1; seed=""; load();
            }); topicButtons.add(v); topics.addView(v);
        }
        LinearLayout filters=new LinearLayout(this); filters.setGravity(Gravity.CENTER_VERTICAL); horizontal(root,filters);
        for(int i=0;i<SORTS.length;i++) {
            final int n=i; TextView v=chip(SORTS[i],()->{sort=n; page=1; seed=""; load();});
            sortButtons.add(v); filters.addView(v);
        }
        quality=chip("4K и выше",()->{uhd=!uhd; page=1; seed=""; load();}); filters.addView(quality);
        status=text("",15,0xffb5c5ce); status.setPadding(0,dp(6),0,dp(5)); root.addView(status);
        grid=new GridView(this); grid.setNumColumns(4); grid.setHorizontalSpacing(dp(10)); grid.setVerticalSpacing(dp(10));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        android.graphics.drawable.GradientDrawable selector=new android.graphics.drawable.GradientDrawable();
        selector.setColor(0x00000000); selector.setCornerRadius(dp(14));
        selector.setStroke(dp(3),Accent.EDGE[Prefs.accent()]);
        grid.setSelector(selector); grid.setDrawSelectorOnTop(true);
        tiles=new Tiles(); grid.setAdapter(tiles); root.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        grid.setOnItemClickListener((parent,v,index,id)->{ if(index<walls.size()) preview(walls.get(index)); });
        LinearLayout nav=new LinearLayout(this); nav.setGravity(Gravity.CENTER); nav.setPadding(0,dp(8),0,0); root.addView(nav);
        nav.addView(chip("‹ Назад",()->{if(!busy && page>1){page--;load();}}));
        pageLabel=text("1 / 1",16,Color.WHITE); pageLabel.setPadding(dp(12),0,dp(12),0); nav.addView(pageLabel);
        nav.addView(chip("Далее ›",()->{if(!busy && page<pages){page++;load();}}));
        root.setFocusableInTouchMode(true); setContentView(root); root.requestFocus(); load();
    }
    private void submit() {
        query=search.getText().toString().trim(); topic=query.isEmpty()?0:-1; page=1; seed="";
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);
        grid.requestFocus(); load();
    }
    private void load() {
        int token=++generation, requested=page; busy=true;
        for(int i=0;i<topicButtons.size();i++) mark(topicButtons.get(i),i==topic);
        for(int i=0;i<sortButtons.size();i++) mark(sortButtons.get(i),i==sort);
        quality.setText(uhd?"4K и выше":"От 1080p");
        status.setText("Загрузка обоев…"); walls.clear(); tiles.notifyDataSetChanged();
        pageLabel.setText(page+" / "+pages);
        String q=query, order=SORT_IDS[sort], minimum=uhd?"3840x2160":"1920x1080", currentSeed=seed;
        network.execute(()->{
            try {
                String url="https://wallhaven.cc/api/v1/search?categories=111&purity=100&ratios=16x9&atleast="+minimum
                    +"&sorting="+order+"&order=desc&page="+requested+"&q="+URLEncoder.encode(q,"UTF-8");
                if(order.equals("random") && !currentSeed.isEmpty()) url+="&seed="+URLEncoder.encode(currentSeed,"UTF-8");
                JSONObject json=new JSONObject(readText(url)); JSONArray data=json.getJSONArray("data");
                JSONObject meta=json.getJSONObject("meta"); ArrayList<Wall> found=new ArrayList<>();
                for(int i=0;i<data.length();i++) try { found.add(new Wall(data.getJSONObject(i))); } catch(Exception ignored) {}
                int last=Math.max(1,meta.optInt("last_page",1)); String nextSeed=meta.optString("seed","");
                runOnUiThread(()->{
                    if(closed || token!=generation) return;
                    busy=false; pages=last; seed=nextSeed; walls.addAll(found); tiles.notifyDataSetChanged();
                    if(!walls.isEmpty()) {
                        grid.setSelection(0);
                        if(!search.hasFocus()) grid.requestFocus();
                    }
                    pageLabel.setText(page+" / "+pages);
                    status.setText(found.isEmpty()?"Ничего не найдено. Попробуйте другой запрос или 1080p."
                        :"Wallhaven · "+found.size()+" обоев · OK — просмотр");
                });
            } catch(Exception e) {
                runOnUiThread(()->{ if(!closed && token==generation) {
                    busy=false; status.setText("Wallhaven недоступен. Проверьте сеть и нажмите «Найти» для повтора.");
                }});
            }
        });
    }
    private static HttpURLConnection connect(String address) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL(allowed(address)).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(20000); c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent","WPTV/2.61"); c.setUseCaches(true);
        int code=c.getResponseCode();
        if(code!=200) { c.disconnect(); throw new IOException("HTTP "+code); }
        return c;
    }
    private static String readText(String url) throws IOException {
        HttpURLConnection c=connect(url);
        try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[8192]; int n;
            while((n=in.read(buf))!=-1) { if(out.size()+n>4000000) throw new IOException("Ответ слишком большой"); out.write(buf,0,n); }
            return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }
    private Bitmap thumbnail(String url) throws IOException {
        Bitmap b=cache.get(url); if(b!=null) return b;
        HttpURLConnection c=connect(url);
        try(InputStream in=c.getInputStream()) {
            BitmapFactory.Options opts=new BitmapFactory.Options(); opts.inSampleSize=1;
            b=BitmapFactory.decodeStream(in,null,opts);
            if(b!=null) cache.put(url,b);
            return b;
        } finally { c.disconnect(); }
    }
    private final class Tiles extends BaseAdapter {
        public int getCount(){return walls.size();}
        public Wall getItem(int i){return walls.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent) {
            Wall w=getItem(i);
            LinearLayout box=new LinearLayout(WallhavenActivity.this); box.setOrientation(1);
            box.setBackground(SettingsWidgets.card(WallhavenActivity.this,false)); box.setPadding(dp(4),dp(4),dp(4),dp(4));
            ImageView image=new ImageView(WallhavenActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP); image.setTag(w.thumb);
            int width=Math.max(dp(120),(grid.getWidth()-dp(30))/4);
            box.addView(image,new LinearLayout.LayoutParams(-1,Math.round((width-dp(8))*9/16f)));
            TextView caption=text(w.width+" × "+w.height,14,0xffc7d7e0); caption.setGravity(Gravity.CENTER);
            box.addView(caption,new LinearLayout.LayoutParams(-1,dp(25)));
            Bitmap hit=cache.get(w.thumb);
            if(hit!=null) image.setImageBitmap(hit);
            else images.execute(()->{
                try { Bitmap b=thumbnail(w.thumb); runOnUiThread(()->{if(!closed && b!=null) image.setImageBitmap(b);}); }
                catch(Exception ignored) {}
            });
            return box;
        }
    }
    private void preview(Wall w) {
        Dialog d=new Dialog(this,android.R.style.Theme_Material_NoActionBar); dialog=d;
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(20),dp(12),dp(20),dp(12));
        root.setBackground(SettingsWidgets.background());
        TextView heading=text("Предпросмотр · "+w.width+" × "+w.height,22,Color.WHITE); root.addView(heading);
        ImageView image=new ImageView(this); image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageBitmap(cache.get(w.thumb)); root.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=new LinearLayout(this); actions.setGravity(Gravity.CENTER); root.addView(actions);
        actions.addView(chip("На главный экран",()->apply(w,"home",d)));
        actions.addView(chip("На заставку",()->apply(w,"saver",d)));
        actions.addView(chip("На оба экрана",()->apply(w,"both",d)));
        actions.addView(chip("В мои фото",()->apply(w,"library",d)));
        actions.addView(chip("Назад",d::dismiss));
        d.setContentView(root); d.show();
        Window win=d.getWindow(); if(win!=null) win.setLayout(-1,-1);
        images.execute(()->{
            HttpURLConnection c=null;
            try {
                c=connect(w.path);
                BitmapFactory.Options opts=new BitmapFactory.Options();
                opts.inSampleSize=1;
                while(w.width/opts.inSampleSize>2200 || w.height/opts.inSampleSize>1400) opts.inSampleSize*=2;
                Bitmap b;
                try(InputStream in=c.getInputStream()) { b=BitmapFactory.decodeStream(in,null,opts); }
                runOnUiThread(()->{ if(!closed && d.isShowing() && b!=null) image.setImageBitmap(b); });
            } catch(Exception | OutOfMemoryError ignored) {} finally { if(c!=null)c.disconnect(); }
        });
    }
    private void apply(Wall w,String destination,Dialog d) {
        if(saving) return; saving=true;
        Toast.makeText(this,"Загружаем оригинал…",Toast.LENGTH_SHORT).show();
        network.execute(()->{
            File temp=null;
            try {
                temp=File.createTempFile("wallhaven-",".img",getCacheDir());
                HttpURLConnection c=connect(w.path);
                try(InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(temp)) {
                    byte[] buf=new byte[65536]; int n; long total=0;
                    while((n=in.read(buf))!=-1) {
                        total+=n; if(total>50L*1024*1024) throw new IOException("Файл слишком большой");
                        out.write(buf,0,n);
                    }
                } finally { c.disconnect(); }
                File photo=Photos.addDownloaded(getApplicationContext(),temp);
                if(!destination.equals("library")) Prefs.setPhotos(true);
                if(destination.equals("home") || destination.equals("both")) {
                    Prefs.setHomeBackgroundMode(2); Prefs.markHomeWallhaven(); Photos.setHomePhoto(getApplicationContext(),photo);
                    Photos.setHomeOff(getApplicationContext(),false); Prefs.setPhoneWallpaper(true);
                }
                if(destination.equals("saver") || destination.equals("both")) {
                    Photos.setInSaver(getApplicationContext(),photo,true);
                    Prefs.setSaverBackground(2,photo.getName());
                }
                runOnUiThread(()->{
                    saving=false; if(closed) return;
                    d.dismiss(); Toast.makeText(this,"Обои сохранены",Toast.LENGTH_SHORT).show();
                    if(!destination.equals("library")) finish();
                });
            } catch(Exception | OutOfMemoryError e) {
                runOnUiThread(()->{saving=false; if(!closed) Toast.makeText(this,
                    e.getMessage()==null?"Не удалось сохранить обои":e.getMessage(),Toast.LENGTH_LONG).show();});
            } finally { if(temp!=null) temp.delete(); }
        });
    }
    @Override protected void onDestroy() {
        closed=true; if(dialog!=null) dialog.dismiss();
        network.shutdown(); images.shutdownNow(); cache.evictAll(); super.onDestroy();
    }
}
