package app.winstonpub.tv;

import android.util.Log;

/** The app's log (adb logcat -s WinstonPubTV). Never logs keys. */
final class AppLog {
    private AppLog() {}

    static void w(String message) {
        Log.i("WinstonPubTV", message);
    }
}
