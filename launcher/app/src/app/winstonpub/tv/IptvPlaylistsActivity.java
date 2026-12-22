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
        JSONArray lists = IptvPlaylists.list(this);
        for (int i = 0; i < lists.length(); i++) {
            JSONObject item = lists.optJSONObject(i);
            if (item == null) continue;
            TextView label = new TextView(this);
            label.setText(item.optString("name"));
            label.setTextSize(17);
            label.setTextColor(0xffb5c5ce);
            label.setPadding(pageDp(4),pageDp(10),0,pageDp(4));
            layout.addView(label);
            TextView copy = new TextView(this);
            copy.setText("Копировать");
            copy.setTextSize(20);
            copy.setTextColor(0xfff4f8fa);
            copy.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            copy.setPadding(pageDp(20),0,pageDp(20),0);
            settingsRow(copy,item.optString("name") + "\nСкопировать ссылку в буфер обмена");
            copy.setOnClickListener(v -> IptvPlaylists.copy(this,item));
            layout.addView(copy,new LinearLayout.LayoutParams(-1,pageDp(54)));
        }
    }
}
