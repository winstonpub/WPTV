package app.winstonpub.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;
import java.nio.charset.StandardCharsets;

/** Accepts text only from the shell (DUMP permission), while the WPTV IME has an editor. */
public final class VoiceTextReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent) {
        boolean ok=false;
        if(intent!=null && "app.winstonpub.tv.VOICE_TEXT".equals(intent.getAction())) {
            try {
                String encoded=intent.getStringExtra("data");
                if(encoded!=null && encoded.length()<=1200) {
                    String text=new String(Base64.decode(encoded,Base64.DEFAULT),StandardCharsets.UTF_8);
                    if(text.length()>0 && text.length()<=200 && !text.matches("(?s).*[\\p{Cntrl}].*"))
                        ok=WptvKeyboardService.commitVoice(text);
                }
            } catch(RuntimeException ignored) {}
        }
        setResultCode(ok?1:0);
    }
}
