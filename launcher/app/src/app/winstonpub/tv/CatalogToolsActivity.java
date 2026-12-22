package app.winstonpub.tv;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public final class CatalogToolsActivity extends TvPanelActivity {
    public static final class ToolsView extends ScrollView {
        private final CatalogToolsActivity owner;
        ToolsView(CatalogToolsActivity a) { super(a); owner=a; }
        void dataReady() { owner.runOnUiThread(()->{ if(!owner.isFinishing()) owner.scheduleRows(); }); }
    }
    private String page="tools", query="";
    private Recs.Pick card;
    private LinearLayout results;
    private boolean rowsPending;
    private final Runnable redraw=()->{ rowsPending=false; refreshRows(); };

    static void open(android.app.Activity a,Recs.Pick p) {
        Intent i=new Intent(a,CatalogToolsActivity.class);
        if(p!=null) i.putExtra("title",p.title).putExtra("kind",p.kind).putExtra("url",p.publicUrl)
                .putExtra("backdrop",p.backdrop).putExtra("launch",p.launchUrl)
                .putExtra("search",p.youtubeSearch).putExtra("video",p.videoId).putExtra("kpTop",p.kpTop).putExtra("id",p.id);
        a.startActivity(i);
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        if(getIntent().hasExtra("title")) {
            card=new Recs.Pick(); Intent i=getIntent();
            card.title=i.getStringExtra("title"); card.kind=i.getStringExtra("kind"); card.publicUrl=i.getStringExtra("url");
            card.backdrop=i.getStringExtra("backdrop"); card.launchUrl=i.getStringExtra("launch");
            card.youtubeSearch=i.getStringExtra("search"); card.videoId=i.getStringExtra("video"); card.kpTop=i.getBooleanExtra("kpTop",false); card.id=i.getIntExtra("id",0);
            page="card";
        }
        show();
    }
    private void start(String title,String subtitle) {
        scroll=new ToolsView(this); scroll.setBackgroundColor(0xFF101824);
        body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(36),dp(22),dp(36),dp(28)); scroll.addView(body); setContentView(scroll);
        text(title,30,0xFFF2F7FC,true); if(subtitle!=null) text(subtitle,16,0xFF9FB5C5,false);
    }
    private void show() {
        results=null;
        if(page.equals("card") && card!=null) {
            start(card.title,"Действия с карточкой");
            JSONObject d=FilmDetails.get(card,scroll);
            text(d==null ? "Сведения загружаются…" : FilmDetails.description(d)
                    +(d.optInt("year")>0 ? " · "+d.optInt("year") : ""),16,0xFF9FB5C5,false);
            text("Рейтинги",20,0xFFF2F7FC,true);
            text("Кинопоиск · "+FilmRatings.status(card,1,scroll),16,0xFF9FB5C5,false);
            text("Кинориум · "+FilmRatings.status(card,4,scroll),16,0xFF9FB5C5,false);
            text("TVmaze · "+FilmRatings.status(card,5,scroll),16,0xFF9FB5C5,false);
            button("Открыть",()->{ CatalogLibrary.open(this,card); finish(); });
            if("movie".equals(card.kind) || "tv".equals(card.kind))
                button("Найти в Альпаке",()->{ AlpacSearch.open(this,card.title); finish(); });
            button(CatalogLibrary.saved(card) ? "Убрать из «Посмотреть позже»" : "Посмотреть позже",()->{
                CatalogLibrary.save(card,!CatalogLibrary.saved(card)); show();
            });
            button("Не показывать эту карточку",()->{ CatalogLibrary.hide(card,true); finish(); });
            button("Все инструменты подборок",()->{ page="tools"; show(); });
            backButton(); return;
        }
        if(page.equals("filters")) {
            start("Фильтры и сортировка","Применяются к карточкам подборок");
            button("Год от · "+year("yearFrom"),()->yearDialog("Год от","yearFrom"));
            button("Год до · "+year("yearTo"),()->yearDialog("Год до","yearTo"));
            button("Жанр · "+CatalogLibrary.GENRES[CatalogLibrary.value("genreFilter")],()->
                choose("Жанр",CatalogLibrary.GENRES,CatalogLibrary.value("genreFilter"),i->set("genreFilter",i)));
            String[] scores=new String[11]; scores[0]="Любой"; for(int i=1;i<=10;i++) scores[i]=i+" и выше";
            button("Минимальный рейтинг · "+scores[CatalogLibrary.value("minRating")],()->
                choose("Минимальный рейтинг",scores,CatalogLibrary.value("minRating"),i->set("minRating",i)));
            button("Сортировка · "+CatalogLibrary.SORTS[CatalogLibrary.value("catalogSort")],()->
                choose("Сортировка",CatalogLibrary.SORTS,CatalogLibrary.value("catalogSort"),i->set("catalogSort",i)));
            button("Сбросить фильтры",()->{ CatalogLibrary.filters(0,0,0,0,0); show(); });
            button("Готово",()->{ page="tools"; show(); }); return;
        }
        if(page.equals("search") || page.equals("saved")) {
            boolean search=page.equals("search");
            start(search ? "Поиск по каталогам" : "Посмотреть позже",
                    search ? "Поиск по загруженным подборкам WPTV" : "Сохранённые карточки");
            if(search) {
                EditText field=new EditText(this); field.setSingleLine(true); field.setTextColor(-1);
                field.setHintTextColor(0xFF91A6B8); field.setHint("Название фильма или сериала"); field.setText(query);
                body.addView(field);
                field.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence s,int st,int c,int a) {}
                    public void onTextChanged(CharSequence s,int st,int before,int count) { query=s.toString(); scheduleRows(); }
                    public void afterTextChanged(Editable e) {}
                });
            }
            results=new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL); body.addView(results);
            refreshRows(); backButton(); return;
        }
        start("Инструменты подборок","Поиск, сохранённое и настройки отображения");
        button("Поиск по всем каталогам",()->{ page="search"; query=""; show(); });
        button("Посмотреть позже",()->{ page="saved"; show(); });
        button("Фильтры и сортировка",()->{ page="filters"; show(); });
        button("Обновить подборки",()->{
            Recs.get(this).forceCatalogRefresh(); android.widget.Toast.makeText(this,"Обновление запрошено",0).show();
        });
        button("Настройки рейтингов",()->startActivity(new Intent(this,RatingSettingsActivity.class)));
        button("Показать скрытые карточки",()->new AlertDialog.Builder(this).setMessage("Вернуть все скрытые карточки?")
                .setPositiveButton("Вернуть",(d,w)->CatalogLibrary.clearHidden()).setNegativeButton("Отмена",null).show());
        backButton();
    }
    private String year(String key) { int n=CatalogLibrary.value(key); return n==0 ? "Любой" : String.valueOf(n); }
    private void yearDialog(String label,String key) {
        EditText e=new EditText(this); e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        e.setHint("Например, 2020"); if(CatalogLibrary.value(key)>0) e.setText(year(key));
        new AlertDialog.Builder(this).setTitle(label).setView(e).setPositiveButton("ОК",(d,w)->{
            int n=0; try { n=Integer.parseInt(e.getText().toString()); } catch(Exception ignored) {}
            set(key,n>=1880 && n<=2100 ? n : 0);
        }).setNeutralButton("Любой",(d,w)->set(key,0)).setNegativeButton("Отмена",null).show();
    }
    private void set(String key,int v) {
        String[] keys={"yearFrom","yearTo","minRating","genreFilter","catalogSort"};
        int[] values=new int[5]; for(int i=0;i<5;i++) values[i]=keys[i].equals(key) ? v : CatalogLibrary.value(keys[i]);
        CatalogLibrary.filters(values[0],values[1],values[2],values[3],values[4]); show();
    }
    private void choose(String title,String[] names,int selected,java.util.function.IntConsumer done) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names,selected,(d,i)->{ d.dismiss(); done.accept(i); })
                .setNegativeButton("Отмена",null).show();
    }
    private void scheduleRows() {
        if(rowsPending || scroll==null) return;
        rowsPending=true; scroll.postDelayed(redraw,250);
    }
    private void refreshRows() {
        if(page.equals("card") && card!=null) { show(); return; }
        if(results==null || !(page.equals("search") || page.equals("saved"))) return;
        List<Recs.Pick> list=page.equals("saved") ? CatalogLibrary.saved()
                : query.trim().isEmpty() ? new ArrayList<>() : CatalogLibrary.search(Recs.get(this),query);
        results.removeAllViews();
        LinearLayout outer=body; body=results;
        if(list.isEmpty()) text(page.equals("search") ? "Введите название для поиска" : "Список пока пуст",16,0xFF9FB5C5,false);
        for(int i=0;i<Math.min(100,list.size());i++) {
            Recs.Pick p=list.get(i);
            button(p.title,()->{ card=p; page="card"; show(); });
        }
        body=outer;
    }
    @Override public void onBackPressed() {
        if(!page.equals("tools")) { page="tools"; show(); } else super.onBackPressed();
    }
}
