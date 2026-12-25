package app.winstonpub.tv;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

/** Recognizes presses only for explicitly mapped buttons. */
final class ButtonGestures {
    private static final long LONG_MS = 550, DOUBLE_MS = 300;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AccessibilityService service;
    private final Map<String, Press> presses = new HashMap<>();
    private final Map<String, Runnable> pending = new HashMap<>();
    private final Map<String, Long> released = new HashMap<>();
    private static final class Press {
        String single, twice, hold;
        boolean longDone;
        Runnable timer;
    }
    ButtonGestures(AccessibilityService service) { this.service = service; }
    boolean onKey(KeyEvent e) {
        String id = ButtonMap.id(e);
        int action = e.getAction();
        if (action == KeyEvent.ACTION_DOWN) {
            if (presses.containsKey(id)) return true;
            if (e.getRepeatCount() != 0) return false;
            JSONObject config = ButtonMap.read(service).optJSONObject(id);
            if (config == null) return false;
            Press p = new Press();
            p.single = config.optString("single", "");
            p.twice = config.optString("double", "");
            p.hold = config.optString("long", "");
            if(p.single.equals("none")) p.single="";
            if(p.twice.equals("none")) p.twice="";
            if(p.hold.equals("none")) p.hold="";
            if(p.single.isEmpty() && p.twice.isEmpty() && p.hold.isEmpty()) return false;
            presses.put(id, p);
            if (!p.hold.isEmpty()) {
                p.timer = () -> {
                    if (presses.get(id) != p) return;
                    p.longDone = true;
                    cancelPending(id);
                    ButtonMap.execute(service, p.hold);
                };
                handler.postDelayed(p.timer, LONG_MS);
            }
            return true;
        }
        Press p = presses.get(id);
        if (p == null) return false;
        if (action != KeyEvent.ACTION_UP) return true;
        presses.remove(id);
        if (p.timer != null) handler.removeCallbacks(p.timer);
        if (e.isCanceled() || p.longDone) return true;
        long now = SystemClock.uptimeMillis();
        Long last = released.get(id);
        if (!p.twice.isEmpty() && last != null && now - last <= DOUBLE_MS) {
            cancelPending(id);
            ButtonMap.execute(service, p.twice);
        } else if (!p.twice.isEmpty()) {
            cancelPending(id);
            released.put(id, now);
            Runnable run = () -> {
                pending.remove(id); released.remove(id);
                ButtonMap.execute(service, p.single);
            };
            pending.put(id, run);
            handler.postDelayed(run, DOUBLE_MS);
        } else ButtonMap.execute(service, p.single);
        return true;
    }
    private void cancelPending(String id) {
        Runnable r = pending.remove(id);
        if (r != null) handler.removeCallbacks(r);
        released.remove(id);
    }
    void clear() { handler.removeCallbacksAndMessages(null); presses.clear(); pending.clear(); released.clear(); }
}
