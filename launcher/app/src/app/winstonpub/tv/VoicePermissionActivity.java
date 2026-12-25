package app.winstonpub.tv;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

/** Android owns the microphone consent dialog. Opened only by pressing the microphone key. */
public final class VoicePermissionActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED) {
            WptvKeyboardService.voicePermissionResult(true); finish(); return;
        }
        if(state==null) requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},1);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        boolean granted=results.length>0 && results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED;
        WptvKeyboardService.voicePermissionResult(granted);
        if(!granted) Toast.makeText(this,"Для голосового ввода нужен доступ к микрофону",Toast.LENGTH_LONG).show();
        finish();
    }
}
