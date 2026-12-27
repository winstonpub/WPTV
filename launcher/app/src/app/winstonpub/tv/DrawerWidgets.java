package app.winstonpub.tv;

import android.content.*;
import android.net.*;
import android.app.ActivityManager;
import android.os.StatFs;
import org.json.*;
import java.util.*;
import java.text.SimpleDateFormat;
import java.util.regex.*;

final class DrawerWidgets {
    static final int[] TYPES={3,5,8};
    static final String[] names={"Без виджета","Календарь серий","Ближайшие премьеры","Кинофакты","Статистика Кинориума","Состояние ТВ","Календарь","","Кинориум"};
    static final String[] help={"Погода на всю ширину","Ближайшие эпизоды из списка «Буду смотреть» или эфир TVmaze","Даты выхода фильмов в российский прокат","Новый факт каждый день","Профиль, список и достижения","Память, накопитель, интернет и VPN","Неделя и сегодняшняя дата",""};
    static final String[][] facts={
        {"В «Психо» Хичкока шоколадный","сироп заменил кровь. В чёрно-белом","кадре цвет был неважен."},
        {"Для «Властелина колец» актёров","сажали на разном расстоянии","от камеры, меняя их рост в кадре."},
        {"В 1995 году «История игрушек»","стала первым полнометражным","мультфильмом целиком в 3D-графике."},
        {"Шум меча в «Звёздных войнах»","соединил гул кинопроектора","и помехи от телевизора."},
        {"В «Парке юрского периода»","для крупных планов использовали","полноразмерных роботов."},
        {"Движение в кукольной анимации","создают по кадрам. На секунду","может уйти 24 отдельных снимка."},
        {"«Паразиты» стали первым фильмом","не на английском, взявшим «Оскар»","в категории «Лучший фильм»."}};
    private static final Locale RU=new Locale("ru");
    private static String date(long ms,String pattern){return new SimpleDateFormat(pattern,RU).format(new Date(ms));}
    private static final java.util.concurrent.ExecutorService IO=java.util.concurrent.Executors.newSingleThreadExecutor();
    int films, series;
    float storageUsed;
    String storageLabel = "", connection = "";
    private final String[][] lines=new String[8][];
    private final long[] next=new long[8];
    private String profile;
    private final List<String> filmFacts=new ArrayList<>();
    private int factIndex;
    private boolean factsLoaded;
    private void loadFilmFacts(Context c) {
        if(factsLoaded)return;
        factsLoaded=true;
        try(java.io.BufferedReader in=new java.io.BufferedReader(new java.io.InputStreamReader(
                c.getAssets().open("film-facts.json"),"UTF-8"))) {
            StringBuilder json=new StringBuilder();String line;
            while((line=in.readLine())!=null)json.append(line);
            JSONArray rows=new JSONArray(json.toString());
            for(int i=0;i<rows.length();i++) {
                String text=rows.getJSONObject(i).optString("text","");
                if(!text.isEmpty())filmFacts.add(text);
            }
        } catch(Exception ignored) {}
        for(String[] fact:facts)filmFacts.add(android.text.TextUtils.join(" ",fact));
        Collections.shuffle(filmFacts);
        factIndex=0;
    }
    String fact(int offset){
        return filmFacts.isEmpty()?android.text.TextUtils.join(" ",facts[(factIndex+offset)%facts.length])
                :filmFacts.get((factIndex+offset)%filmFacts.size());
    }
    void nextFact(int count){factIndex=(factIndex+count)%Math.max(1,filmFacts.size());}
    String[] text(int id){
        if(id==3)return new String[]{fact(0)};
        return lines[id]==null?new String[]{"Загрузка…"}:lines[id];
    }
    void refresh(Context context,int mask,Runnable ready){
        Context c=context.getApplicationContext();
        loadFilmFacts(c);
        String nick=Prefs.kinoriumNick();
        if(!nick.equals(profile)){
            profile=nick;
            next[1]=next[4]=0;
            lines[1]=lines[4]=null;
            films=series=0;
        }
        for(int i=1;i<=6;i++){
            if((mask&(1<<(i-1)))==0 || next[i]>android.os.SystemClock.elapsedRealtime())continue;
            final int id=i;
            next[i]=android.os.SystemClock.elapsedRealtime()+(i<=2?900000:10000);
            (id<=2?IO:NetworkJobs.POOL).execute(()->{
                String[] result;
                final Summary summary = new Summary();
                try{result=load(c,id,nick,summary);}catch(Exception e){result=new String[]{"Нет данных","Проверьте интернет"};}
                final String[] value=result;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                    if((id==1 || id==4) && !nick.equals(profile))return;
                    if(id==4){films=summary.films;series=summary.series;}
                    if(id==5){
                        storageUsed=summary.used;
                        storageLabel=summary.storage;
                        connection=summary.connection;
                    }
                    lines[id]=value;
                    if(id<=2 && value.length<2)next[id]=android.os.SystemClock.elapsedRealtime()+60000;
                    ready.run();
                });
            });
        }
    }
    private static final class Summary {
        int films, series;
        float used;
        String storage = "", connection = "";
    }
    private static String[] load(Context c,int id,String nick,Summary summary)throws Exception{
        long now=System.currentTimeMillis();
        if(id==3)return facts[Calendar.getInstance().get(Calendar.DAY_OF_YEAR)%facts.length];
        if(id==6){
            Calendar day=Calendar.getInstance();int index=(day.get(Calendar.DAY_OF_WEEK)+5)%7;
            day.add(Calendar.DATE,-index);StringBuilder week=new StringBuilder();
            for(int i=0;i<7;i++){int n=day.get(Calendar.DAY_OF_MONTH);week.append(i==index?"["+n+"]":n).append("    ");day.add(Calendar.DATE,1);}
            return new String[]{date(now,"EEEE, d MMMM yyyy"),"Пн    Вт    Ср    Чт    Пт    Сб    Вс",week.toString()};
        }
        if(id==5){
            ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();
            ((ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
            StatFs disk=new StatFs(c.getFilesDir().getPath());
            ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc=cm.getNetworkCapabilities(cm.getActiveNetwork());
            String link=nc==null?"Нет сети":nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?"Ethernet":nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":"Сеть";
            String net=nc!=null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?"есть интернет":"нет интернета";
            long total=disk.getTotalBytes(), used=total-disk.getAvailableBytes();
            summary.used=total>0 ? used/(float)total : 0;
            summary.storage=String.format(RU,"%.1f / %.1f ГБ",used/1073741824d,total/1073741824d);
            summary.connection=link;
            return new String[]{String.format(RU,"ОЗУ свободно   %.1f из %.1f ГБ",m.availMem/1073741824d,m.totalMem/1073741824d),
                String.format(RU,"Накопитель   %.1f из %.1f ГБ свободно",disk.getAvailableBytes()/1073741824d,disk.getTotalBytes()/1073741824d),
                link+" · "+net+" · VPN "+(YoutubeSession.active(c)?"вкл.":"выкл.")};
        }
        SharedPreferences store=c.getSharedPreferences("kinorium_picks",0);
        JSONArray items=new JSONArray(nick.equals(store.getString("nick",""))?store.getString("items","[]"):"[]");
        Map<String,String> shows=new LinkedHashMap<>();
        for(int i=0;i<items.length();i++){
            JSONObject row=items.getJSONObject(i);
            if(row.optBoolean("serial"))shows.put(row.optString("id"),row.optString("title"));
        }
        if(id==4){
            if(nick.isEmpty())return new String[]{"Подключите профиль","в настройках подборок"};
            summary.series=shows.size();
            summary.films=items.length()-shows.size();
            int earned=0;List<KinoriumBadges.Badge> all=KinoriumBadges.read(c);
            for(KinoriumBadges.Badge b:all)if(b.earned)earned++;
            return new String[]{"Просмотрено   "+store.getString("watched_"+nick,"—"),
               "В планах   "+(items.length()-shows.size())+" фильмов · "+shows.size()+" сериалов",
               "Достижения   "+(all.isEmpty()?"—":earned+" из "+all.size())};
        }
        SharedPreferences cache=c.getSharedPreferences("drawer_calendar",0);
        String key=id==1?"episodes"+nick+"-"+shows.hashCode():"cinema";
        String day=date(now,"yyyy-MM-dd");
        String saved=cache.getString(key,"");
        if(day.equals(cache.getString(key+"date",""))&&!saved.isEmpty() && now-cache.getLong(key+"at",0)<3600000)return saved.split("\n");
        List<String> rows=new ArrayList<>();
        try{
            if(id==2){
                String html=FilmRatings.read("https://www.kinoafisha.info/releases/");
                Matcher m=Pattern.compile("class=\"(movieList_title grid_cell12|movieItem_title)\"[^>]*>([^<]+)<").matcher(html);
                String date=null;
                while(m.find()&&rows.size()<3){
                    if(m.group(1).startsWith("movieList")){
                        Date d=new SimpleDateFormat("d MMMM yyyy",RU).parse(m.group(2).trim());
                        date=date(d.getTime(),"yyyy-MM-dd").compareTo(day)<0?null:date(d.getTime(),"dd.MM");
                    }else if(date!=null)rows.add(date+"   "+android.text.Html.fromHtml(m.group(2).trim(),0));
                }
            }else{
                if(!shows.isEmpty())try{personal(shows,rows,day);}catch(Exception ignored){}
                if(rows.isEmpty()){
                    Calendar cal=Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
                    SimpleDateFormat iso=new SimpleDateFormat("yyyy-MM-dd",Locale.US);iso.setTimeZone(cal.getTimeZone());
                    for(int j=0;j<2 && rows.size()<3;j++,cal.add(Calendar.DATE,1)){
                        JSONArray a=new JSONArray(FilmRatings.read("https://api.tvmaze.com/schedule?country=US&date="+iso.format(cal.getTime())));
                        for(int i=0;i<a.length()&&rows.size()<3;i++){
                            JSONObject e=a.getJSONObject(i),show=e.optJSONObject("show");
                            if(show==null || !"Scripted".equals(show.optString("type")) || e.optInt("number")<1)continue;
                            long time=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US).parse(e.getString("airstamp").replace("Z","+0000")).getTime();
                            if(time>now)rows.add(date(time,"dd.MM")+"   "+show.optString("name")+" · "+e.optInt("season")+"×"+e.optInt("number"));
                        }
                    }
                    if(!rows.isEmpty())rows.add(0,"Эфир США · TVmaze");
                }else rows.add(0,"Мои сериалы · TVmaze");
            }
        }catch(Exception e){if(rows.isEmpty() && day.equals(cache.getString(key+"date",""))&&!saved.isEmpty())return saved.split("\n");}
        if(rows.isEmpty())return new String[]{id==1?"Нет ближайших серий в эфире":"Нет доступных дат премьер"};
        cache.edit().putString(key,android.text.TextUtils.join("\n",rows)).putString(key+"date",day).putLong(key+"at",now).apply();
        return rows.toArray(new String[0]);
    }
    private static void personal(Map<String,String> shows,List<String> rows,String day)throws Exception{
        StringBuilder values=new StringBuilder();
        for(String id:shows.keySet())if(id.matches("[0-9]+"))values.append(JSONObject.quote(id)).append(" ");
        String query="SELECT ?kr ?maze WHERE { VALUES ?kr { "+values+" } ?item wdt:P8847 ?kr; wdt:P8600 ?maze . } LIMIT 8";
        JSONArray matches=new JSONObject(FilmRatings.read("https://query.wikidata.org/sparql?format=json&query="+java.net.URLEncoder.encode(query,"UTF-8"))).getJSONObject("results").getJSONArray("bindings");
        TreeMap<String,String> sorted=new TreeMap<>();
        for(int i=0;i<matches.length();i++){
            JSONObject pair=matches.getJSONObject(i);
            String id=pair.getJSONObject("maze").getString("value");
            if(!id.matches("[0-9]+"))continue;
            JSONObject episode=new JSONObject(FilmRatings.read("https://api.tvmaze.com/shows/"+id+"?embed=nextepisode")).optJSONObject("_embedded");
            if(episode==null || (episode=episode.optJSONObject("nextepisode"))==null)continue;
            String d=episode.optString("airdate","");
            if(d.compareTo(day)<0 || d.length()!=10)continue;
            sorted.put(d+id,d.substring(8)+"."+d.substring(5,7)+"   "+shows.get(pair.getJSONObject("kr").getString("value"))+" · "+episode.optInt("season")+"×"+episode.optInt("number"));
        }
        for(String value:sorted.values())if(rows.size()<3)rows.add(value);
    }
    static String dayKey(Calendar day){return date(day.getTimeInMillis(),"yyyy-MM-dd");}
    static int calendarRows(Calendar selected){
        Calendar first=(Calendar)selected.clone();first.set(Calendar.DAY_OF_MONTH,1);
        return (((first.get(Calendar.DAY_OF_WEEK)+5)%7)+first.getActualMaximum(Calendar.DAY_OF_MONTH)+6)/7;
    }
    static Calendar monthAt(Calendar selected,int offset){
        Calendar month=(Calendar)selected.clone();month.set(Calendar.DAY_OF_MONTH,1);month.add(Calendar.MONTH,offset);return month;
    }
    static void calendar(android.graphics.Canvas c,android.graphics.RectF r,android.graphics.Paint p,Calendar selected,boolean browsing,int offsetMonths){
        Calendar today=Calendar.getInstance(), first=monthAt(selected,offsetMonths);
        first.set(Calendar.DAY_OF_MONTH,1);
        int month=first.get(Calendar.MONTH),year=first.get(Calendar.YEAR);
        int rows=calendarRows(first);
        String monthTitle=date(first.getTimeInMillis(),"LLLL yyyy");
        first.add(Calendar.DATE,-((first.get(Calendar.DAY_OF_WEEK)+5)%7));
        float cw=r.width()/7,rh=r.height()/(rows+2),size=Math.min(cw*.47f,rh*.62f);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);p.setTextSize(size);p.setColor(-1);
        String weekday=date(selected.getTimeInMillis(),"EEEE");
        weekday=weekday.substring(0,1).toUpperCase(RU)+weekday.substring(1);
        String heading=offsetMonths==0?weekday+" · "+monthTitle:monthTitle;
        if(p.measureText(heading)>r.width())p.setTextSize(size*r.width()/p.measureText(heading));
        c.drawText(heading,r.centerX(),r.top+rh*.77f,p);p.setTextSize(size);
        String[] days={"Пн","Вт","Ср","Чт","Пт","Сб","Вс"};
        for(int i=0;i<7;i++)c.drawText(days[i],r.left+(i+.5f)*cw,r.top+rh*2.05f,p);
        String selectedKey=dayKey(selected),todayKey=dayKey(today);
        for(int n=0;n<rows*7;n++,first.add(Calendar.DATE,1)){
            float x=r.left+(n%7+.5f)*cw,y=r.top+(2.2f+n/7)*rh;
            String key=dayKey(first);
            if(key.equals(selectedKey)){
                p.setColor(browsing?0xff298e90:0xff287f80);
                c.drawCircle(x,y+rh*.42f,Math.min(cw,rh)*.43f,p);
            }
            p.setColor(first.get(Calendar.MONTH)==month && first.get(Calendar.YEAR)==year?-1:0xff90969e);
            if(key.equals(todayKey)&&!key.equals(selectedKey))p.setColor(0xff71dfd2);
            c.drawText(""+first.get(Calendar.DAY_OF_MONTH),x,y+rh*.68f,p);
        }
    }
}
