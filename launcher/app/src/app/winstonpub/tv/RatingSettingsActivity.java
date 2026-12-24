package app.winstonpub.tv;

import android.app.AlertDialog;
import android.graphics.*;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;

public final class RatingSettingsActivity extends SettingsPageActivity {
    private static final String[] NAMES={"Не показывать","Кинопоиск","Кинориум","TVmaze"};
    private static final int[] IDS={0,1,4,5};
    private final String[] sizes={"Маленький","Обычный","Крупный"};
    private final String[] corners={"Сверху слева","Сверху справа","Снизу слева","Снизу справа"};
    private Card preview;
    private String title="";
    private Bitmap cover;
    private int index(int id){for(int i=0;i<IDS.length;i++)if(IDS[i]==id)return i;return 0;}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        settingsPage("Источник рейтинга","Рейтинги карточек"); pinPreviewCaption();
        preview=new Card(); setPagePreview(preview); loadCover(); show(0);
    }
    private void loadCover(){
        try {
            java.util.ArrayList<Recs.Pick> picks=new java.util.ArrayList<>();
            Recs recs=Recs.get(this);
            for(String kind:new String[]{"kp_top_movie","movie","catalog_ivi_movies","alpaca_recs"}) {
                try { picks.addAll(recs.now(kind)); } catch(RuntimeException ignored){}
            }
            if(picks.isEmpty())return;
            java.util.Collections.shuffle(picks);
            new Thread(()->{
                for(Recs.Pick p:picks){
                    try{
                        Bitmap image=null;
                        File f=recs.readyImage(p);
                        if(f!=null)image=BitmapFactory.decodeFile(f.getPath());
                        if(image==null && p.artUrl!=null){
                            HttpURLConnection c=(HttpURLConnection)new URL(p.artUrl).openConnection();
                            c.setConnectTimeout(5000);c.setReadTimeout(5000);
                            try(java.io.InputStream in=c.getInputStream()){image=BitmapFactory.decodeStream(in);}finally{c.disconnect();}
                        }
                        if(image!=null){final Bitmap found=image;runOnUiThread(()->{cover=found;title=p.title;preview.invalidate();});return;}
                    }catch(Exception ignored){}
                }
            }).start();
        }catch(RuntimeException ignored){}
    }
    private void row(String name,int i,boolean arrow,Runnable action){
        TextView t=new TextView(this);t.setText(name);t.setGravity(Gravity.CENTER_VERTICAL);
        settingsRow(t,null);if(arrow)navigationArrow(t);
        t.setOnClickListener(v->action.run());layout.addView(t,menuParams());
    }
    private void choose(String name,String[] values,int at,java.util.function.IntConsumer setter){
        new AlertDialog.Builder(this).setTitle(name).setSingleChoiceItems(values,at,(d,i)->{
            setter.accept(i);d.dismiss();show(0);
        }).show();
    }
    private void show(int focus){
        layout.removeAllViews();
        row("Источник · "+NAMES[index(Prefs.ratingSource())],0,true,()->choose("Источник",NAMES,index(Prefs.ratingSource()),i->Prefs.setRatingSource(IDS[i])));
        row("Резервный рейтинг · "+(Prefs.ratingFallback()?"Вкл.":"Выкл."),1,false,()->{Prefs.setRatingFallback(!Prefs.ratingFallback());show(1);});
        row("Несколько рейтингов · "+(Prefs.ratingMultiple()?"Вкл.":"Выкл."),2,false,()->{Prefs.setRatingMultiple(!Prefs.ratingMultiple());show(2);});
        int[][] orders={{1,4,5},{1,5,4},{4,1,5},{4,5,1},{5,1,4},{5,4,1}};
        String[] names=new String[orders.length];int at=0;
        for(int i=0;i<orders.length;i++){
            int[] o=orders[i];names[i]=NAMES[index(o[0])]+" → "+NAMES[index(o[1])]+" → "+NAMES[index(o[2])];
            if(java.util.Arrays.equals(o,Prefs.ratingSources()))at=i;
        }
        final int order=at;
        row("Приоритет источников",3,true,()->choose("Приоритет источников",names,order,i->{
            int[] o=orders[i];Prefs.setRatingOrder(o[0]+","+o[1]+","+o[2]);Prefs.setRatingSource(o[0]);
        }));
        row("Размер · "+sizes[Prefs.ratingSize()],4,true,()->choose("Размер",sizes,Prefs.ratingSize(),Prefs::setRatingSize));
        row("Положение · "+corners[Prefs.ratingCorner()],5,true,()->choose("Положение",corners,Prefs.ratingCorner(),Prefs::setRatingCorner));
        if(layout.getChildAt(focus)!=null)layout.getChildAt(focus).requestFocus();
        preview.invalidate();
    }
    private final class Card extends ScreenPreview {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        Card(){super(RatingSettingsActivity.this);}
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),cw=Math.min(w*.34f,h*.48f),ch=cw*1.5f;
            float x=(w-cw)/2,y=(h-ch)/2;
            RectF r=new RectF(x,y,x+cw,y+ch);
            p.setColor(0xff263c50);c.drawRoundRect(r,12,12,p);
            if(cover!=null){int save=c.save();Path path=new Path();path.addRoundRect(r,12,12,Path.Direction.CW);c.clipPath(path);p.setColor(-1);c.drawBitmap(cover,null,r,p);c.restoreToCount(save);}
            int src=Prefs.ratingSource();
            if(src!=0){
                p.setTextSize(new float[]{12,15,19}[Prefs.ratingSize()]*getResources().getDisplayMetrics().density);
                String s="★ 8,5";float pad=8,tw=p.measureText(s)+pad*2,th=p.getTextSize()+pad;
                int corner=Prefs.ratingCorner();float bx=corner%2==0?x+5:x+cw-tw-5,by=corner<2?y+5:y+ch-th-5;
                p.setColor(0xdd18212b);c.drawRoundRect(new RectF(bx,by,bx+tw,by+th),8,8,p);
                p.setColor(0xffffcd66);c.drawText(s,bx+pad,by+th-pad/2,p);
            }
            p.setColor(-1);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(15*getResources().getDisplayMetrics().density);
            c.drawText(title,w/2,y+ch+p.getTextSize()*1.5f,p);p.setTextAlign(Paint.Align.LEFT);
        }
    }
}
