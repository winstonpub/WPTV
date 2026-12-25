package app.winstonpub.tv;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Shared between the settings and accessibility service processes. */
final class ButtonMap {
    static File file(Context c) { return new File(c.getFilesDir(), "button-map.json"); }
    static File captureFile(Context c) { return new File(c.getFilesDir(), "button-capture"); }
    static File capturedFile(Context c) { return new File(c.getFilesDir(), "button-captured"); }
    static JSONObject read(Context c) {
        if (!file(c).exists()) return new JSONObject();
        try { return new JSONObject(new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8)); }
        catch (Exception e) { return new JSONObject(); }
    }
    static void save(Context c, JSONObject data) {
        try {
            File tmp = new File(c.getFilesDir(), "button-map.tmp");
            Files.write(tmp.toPath(), data.toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(file(c))) throw new java.io.IOException("rename failed");
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    static String id(KeyEvent e) { return e.getKeyCode() + ":" + e.getScanCode(); }
    static void capture(Context c, boolean on) {
        try {
            if (on) {
                capturedFile(c).delete();
                Files.write(captureFile(c).toPath(), Long.toString(SystemClock.elapsedRealtime()).getBytes(StandardCharsets.UTF_8));
            } else {
                captureFile(c).delete();
                capturedFile(c).delete();
            }
        } catch (Exception ignored) {}
    }
    static void reportCaptured(Context c, KeyEvent event) {
        try {
            if (!capturing(c)) return;
            Files.write(capturedFile(c).toPath(), id(event).getBytes(StandardCharsets.UTF_8));
            AppLog.w("Remote button captured: " + id(event));
        } catch (Exception ignored) {}
    }

    static String captured(Context c) {
        try {
            if (!capturedFile(c).exists()) return null;
            String id = new String(Files.readAllBytes(capturedFile(c).toPath()), StandardCharsets.UTF_8);
            return id.matches("\\d+:\\d+") ? id : null;
        } catch (Exception e) { return null; }
    }
    static boolean capturing(Context c) {
        if (!captureFile(c).exists()) return false;
        try {
            long t = Long.parseLong(new String(Files.readAllBytes(captureFile(c).toPath()), StandardCharsets.UTF_8));
            long age = SystemClock.elapsedRealtime() - t;
            return age >= 0 && age < 60000;
        } catch (Exception e) { return false; }
    }
    static String keyName(int code) { return KeyEvent.keyCodeToString(code).replace("KEYCODE_", ""); }
    static void execute(android.accessibilityservice.AccessibilityService service, String action) {
        try {
            if (action.equals("wptv:apps") || action.startsWith("shortcut:")) {
                service.startActivity(new Intent(service,HomeActivity.class).setAction(Intent.ACTION_ALL_APPS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } else if (action.startsWith("app:")) {
                String pkg = action.substring(action.indexOf(':')+1);
                if(!pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) return;
                Intent i = service.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = service.getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) service.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (action.equals("wptv:saver")) {
                SaverChoices savers=SaverChoices.discover(service);
                if(savers.selected(service)!=0) savers.preview(service);
                else service.startActivity(new Intent(service,SettingsActivity.class)
                        .putExtra("screensaver",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (action.equals("wptv:store")) {
                service.startActivity(new Intent(service,ApplicationsActivity.class).putExtra("storeGrid",true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (action.equals("wptv:settings")) {
                service.startActivity(new Intent(service,SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SETTINGS,true)
                        .putExtra("homeSettings",true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (action.equals("home")) service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
            else if (action.equals("back")) service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
            else if (action.equals("recents")) service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS);
            else if (action.equals("settings")) service.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else if (action.equals("up") || action.equals("down") || action.equals("mute")) {
                AudioManager audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
                if (audio != null) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        action.equals("up") ? AudioManager.ADJUST_RAISE : action.equals("down") ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE,
                        AudioManager.FLAG_SHOW_UI);
            } else if (action.equals("play") || action.equals("start") || action.equals("pause") || action.equals("next") || action.equals("previous")) {
                AudioManager audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
                int code = action.equals("play") ? KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                        : action.equals("start") ? KeyEvent.KEYCODE_MEDIA_PLAY
                        : action.equals("pause") ? KeyEvent.KEYCODE_MEDIA_PAUSE
                        : action.equals("next") ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS;
                if (audio != null) {
                    audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
                    audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
                }
            }
        } catch (RuntimeException e) { AppLog.w("Button action failed: " + e); }
    }
}
