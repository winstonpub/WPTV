package app.winstonpub.tv;
import android.app.*;
import android.os.Bundle;
import java.io.File;
import org.json.JSONObject;
public final class RestoreConfirmActivity extends Activity {
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        File f=new File(getFilesDir(),"restore-pending.json"); JSONObject data=Backup.read(f);
        if(data==null) { finish(); return; }
        new AlertDialog.Builder(this).setTitle("Восстановить настройки?")
            .setMessage("Получена резервная копия. Текущие настройки оформления и лаунчера будут заменены.")
            .setPositiveButton("Восстановить",(d,w)->{ Backup.apply(this,data); Prefs.reload(); f.delete(); finish(); })
            .setNegativeButton("Отмена",(d,w)->{f.delete(); finish();})
            .setOnCancelListener(d->{f.delete(); finish();}).show();
    }
}