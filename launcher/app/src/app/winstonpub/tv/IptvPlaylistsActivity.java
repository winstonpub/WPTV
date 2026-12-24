package app.winstonpub.tv;

import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

public class IptvPlaylistsActivity extends SettingsPageActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        settingsPage("IPTV-плейлисты","Выберите «Копировать» и вставьте ссылку в IPTV-плеере.");
        SettingsIllustration thumbnail=new SettingsIllustration(this,false);
        setPagePreview(thumbnail);
        thumbnail.setLayoutParams(new LinearLayout.LayoutParams(px(620),-2));
        layout.setClipChildren(false);
        JSONArray lists = IptvPlaylists.list(this);
        for (int i = 0; i < lists.length(); i++) {
            JSONObject item = lists.optJSONObject(i);
            if (item == null) continue;
            TextView name=new TextView(this);
            name.setText(item.optString("name"));
            name.setTextSize(20);
            name.setTextColor(0xfff4f8fa);
            name.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            name.setPadding(pageDp(20),0,pageDp(120),0);
            settingsRow(name,"Скопировать ссылку в буфер обмена"); name.setPadding(px(30),0,px(228),0);
            name.setOnClickListener(v -> IptvPlaylists.copy(this,item));
            LinearLayout.LayoutParams lp=menuParams();
            android.widget.FrameLayout row=new android.widget.FrameLayout(this);
            row.setClipChildren(false); row.setClipToPadding(false); row.addView(name,new android.widget.FrameLayout.LayoutParams(-1,-1));
            TextView copy=new TextView(this);
            copy.setText("Копировать"); copy.setTextSize(0,px(28)); copy.setTextColor(0xffb5c5ce);
            copy.setGravity(Gravity.CENTER_VERTICAL);
            android.widget.FrameLayout.LayoutParams cp=new android.widget.FrameLayout.LayoutParams(-2,-1,Gravity.END);
            cp.rightMargin=px(30); row.addView(copy,cp);
            layout.addView(row,lp);
        }
    }
}
