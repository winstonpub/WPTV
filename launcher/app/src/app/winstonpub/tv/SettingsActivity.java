package app.winstonpub.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * WPTV's settings (the app's icon, "All Apps", or the gear on the home screen), in the style of Apple TV's
 * settings: the big symbol and title on the left, the list on the right with the focused row in white. "Home screen"
 * opens the WPTV / Original choice (with a check on the current one); the switch runs in the main process
 * (HomeMode) and this screen only asks for it and follows the state file.
 */
public class SettingsActivity extends Activity {
    /**
     * Opens these settings on Fire TV: the app's icon and Launcher Manager start the home screen there, so only this
     * extra (the gear on the home screen) keeps the settings themselves open.
     */
    static final String EXTRA_SETTINGS = "app.winstonpub.tv.SETTINGS";

    private SettingsView view;
    private DisabledContent disabledPage;
    void openDisabledContent() {
        if(disabledPage!=null)return;
        view.pause();
        disabledPage=new DisabledContent(this);
        setContentView(disabledPage.build());
    }
    private void closeDisabledContent() {
        if(disabledPage==null)return;
        disabledPage.close(); disabledPage=null;
        setContentView(view); view.resume(); view.invalidate();
    }
    private DreamView preview;   // "Screensaver": the screensaver right here, without changing the system setting

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (openFireHome(getIntent())) return;
        Watchdog.install(this);
        Updates.schedule(this);   // the week's update check, once (a fresh install has had no boot or update yet)
        Ui.init(this);
        view = new SettingsView(this);
        if (getIntent().getBooleanExtra("home_settings", false)) view.showSettingsRow(0);

        setContentView(view);
    }

    /**
     * Fire TV: Amazon keeps the Home button, so the app's icon and Launcher Manager open the home screen
     * (FireHomeActivity) directly. Launcher Manager may start this activity by name, without a launcher category, so
     * every launch goes to the home screen unless it comes from our gear (EXTRA_SETTINGS) or asks for the preview.
     */
    private boolean openFireHome(Intent intent) {
        if (!HomeMode.AMAZON || intent == null) return false;
        if (intent.getBooleanExtra("screensaver", false) || intent.getBooleanExtra(EXTRA_SETTINGS, false)) return false;
        startActivity(new Intent(this, FireHomeActivity.class));
        finish();
        return true;
    }

    /** The CVTE sources arriving (#577), told on the read's thread: judge the rows again and draw them. */
    private final Runnable cvteArrived = () -> { if (view != null) view.post(view::sourcesArrived); };

    @Override protected void onResume() {
        super.onResume();
        if (view == null) return;
        if(disabledPage==null) view.resume();
        HomeApps.whenCvteArrives(cvteArrived);
        if(getIntent().getBooleanExtra("homeSettings",false)) {
            getIntent().removeExtra("homeSettings");
            view.page(SettingsView.HOME_GROUPS,0);
        }
        // From ADB: am start -n app.winstonpub.tv/.SettingsActivity --ez screensaver true (straight to the preview).
        if (preview == null && getIntent().getBooleanExtra("screensaver", false)) {
            getIntent().removeExtra("screensaver");
            view.pause();
            showPreview();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (openFireHome(intent)) return;
        setIntent(intent);
    }

    @Override protected void onPause() {
        HomeApps.forgetCvteArrives(cvteArrived);
        closePreview();     // before pausing the view: closing the preview resumes it (view.resume)
        if (view != null) view.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if(disabledPage!=null)disabledPage.close();
        if (view != null) { view.stopKeyPage(); view.destroyHomePreview(); }
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(disabledPage!=null) {
            if(event.getKeyCode()==KeyEvent.KEYCODE_BACK || event.getKeyCode()==KeyEvent.KEYCODE_ESCAPE) {
                if(event.getAction()==KeyEvent.ACTION_UP)closeDisabledContent();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        if (preview != null) {
            // Like the real screensaver: arrows, OK or Back close it (other keys go on to the system); with Watch from the
            // screensaver on, OK opens the title first.
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BACK:
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        boolean ok = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER || event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                        if (ok && Prefs.saverWatch()) preview.watch();
                        closePreview();
                    }
                    return true;
                default:
                    return super.dispatchKeyEvent(event);
            }
        }
        if (view.onKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    void showPreview() {
        preview = new DreamView(this, true);
        setContentView(preview);
        preview.start();
    }

    private void closePreview() {
        if (preview == null) return;
        preview.stop();
        preview = null;
        setContentView(view);
        view.resume();
    }

    static final class SettingsView extends android.view.ViewGroup implements Choreographer.FrameCallback {
        private final HomeView homePreview;
        private boolean homePreviewRunning;
        private int previewVersion = -1;
        private Paint previewCaption, previewBorder;
        private final RectF previewRect = new RectF();
        private final android.graphics.Path previewClip = new android.graphics.Path();
        private static final int MAIN = 0, HOME_CHOICE = 1, HOME_SETTINGS = 2, REMOTE_KEYS = 3, PICKER = 4, SHELF_EDIT = 5,
                POWER = 6, TMDB_KEY = 7, PICKS = 8, PICK_FROM = 9, WATCH_APPS = 10,
                HOME_HUB = 11, HOME_GROUPS = 12, SAVER_SETTINGS = 13, WEATHER_HUB = 14, WEATHER_SETTINGS = 15, CURRENCY_SETTINGS = 16, PANEL_SETTINGS = 17, SAVER_CONTENT = 18,
                LAUNCHER_SETTINGS = 19, TV_SETTINGS = 20;
        private int homeGroup;
        private DreamView saverPreview;
        private boolean saverPreviewRunning;
        private static final float LIST_ROW_H = 68, LIST_ROW_GAP = 6;
        private static final int PICK_VISIBLE = 9;
        private static final float LIST_X = 1000, LIST_R = 1824, LIST_TOP = 186, ROW_GAP = 8, CHOICE_H = 104;
        // The main menu: nine rows, then the comparison, the picks (with the Watchmode credit) and two notices, all on
        // one 1080 px screen: the rows share the 462 px that seven took.
        private static final float MAIN_TOP = 140, ROW_H = 62, MAIN_GAP = 6;
    private static final int[] ACCENT_FILL = Accent.FILL;
    private static final int[] ACCENT_EDGE = Accent.EDGE;
        private static final int[] ACCENT_GLOW = {0xFF6944A8, 0xFF8954D0, 0xFF6543AF, 0xFF328F79};
        private static final int AMBER = 0xFFFFC266, INK = 0xFFFFFFFF;

        private final SettingsActivity activity;
        private final HomeDesign brand = new HomeDesign();
        private android.graphics.LinearGradient rowFill, rowBorder;
        private static final String[] MAIN_ICONS = {"home","apps","smart_button","hdmi","gamepad",
                "tv_settings","live_tv","cast","bolt","keyboard","accessibility"};
        private static final String[] GROUP_ICONS = {"sparkles","partly_cloudy_day","apps","play","gamepad","smart_button","apps"};
        private static final String[] HUB_ICONS = {"home","bedtime"};
        private final Scene scene = new Scene();
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Spring[] pop = new Spring[12];
        private final List<String> appPkgs = new ArrayList<>(), appLabels = new ArrayList<>();
        // The list picker (the app of a remote button): what it shows, which one is in use, where we are.
        private final List<String> pickLabels = new ArrayList<>();
        // The shelf editor (also the top buttons' one, with editingTop): what it can hold (selected ones first, in
        // order) and the selection.
        private final List<String[]> shelfRows = new ArrayList<>();
        private boolean someServicesOff;   // is a streaming service on the TV switched off in Picks from (counted when the screen opens)
        private final List<String[]> services = new ArrayList<>();   // {key, name} of the streaming services on the TV (Picks from)
        private final List<String> shelfOrder = new ArrayList<>();
        private boolean editingTop;
        private boolean editingInputs;   // the editor edits the drawer's inputs instead of the shelf or top buttons
        /** The shelf editor's first row: the order set here or the last one opened first (Prefs.shelfRecent). */
        private static final String ORDER_ROW = "#order";
        private static final String IPTV_APP_ROW = "#iptv-app";
        private int pickFor, pickCurrent, pickScroll;   // pickFor: the remote button (index + 1)
        private float touchX, touchY;
        private static final int PICK_CITY = 0, PICK_LANGUAGE = -1, PICK_SLEEP = -2, PICK_PLACE = -3, PICK_PHOTOS = -4,
                PICK_ALBUM = -5;
        /**
         * The pickers from PICK_SLEEP down (Sleep Timer's, then My Photos' with Immich): their choices as {value, name},
         * and the value now.
         */
        private final List<String[]> choices = new ArrayList<>();
        private String choiceNow = "";
        private final List<String[]> cities = new ArrayList<>();
        private String cityStatus = "";
        private JSONObject updates = new JSONObject();   // Updates' file (the main process writes it), read in poll
        private long checkAskedAt, installAskedAt;       // OK on Updates, on the wall clock as the file's "at"
        private String installed = "";                   // this app's version (an update starts a new process)
        // TMDB key: the page a phone opens (KeyPage), its QR code and what the screen says, all made when they change,
        // never while drawing.
        private KeyPage keyPage;
        private boolean keyWatchmode;   // the screen is the Watchmode key's, else TMDB's
        private boolean keyFromRating;
        private Bitmap keyQr;
        private boolean keyChecking;
        private int[] keyRowIds = new int[0];
        private StaticLayout keyPurpose, keySteps, keyStatus;
        private String keyHelp;   // the purpose and the steps, for TalkBack
        private Paint keyHeading, keyUrl, qrPaint, qrSlot;
        // Continue Watching apps: {package, name}, null until the background scan is done; hidden items when opened.
        private List<String[]> watchApps;
        private int watchScan, watchHiddenCount;
        private final RectF tmp = new RectF(), rowRect = new RectF(), focusBox = new RectF();
        private JSONObject state = new JSONObject(), recs = new JSONObject();
        private boolean hasKey;
        private int screen = MAIN, focus;
        private boolean running, okDown, backDown, wasBusy, framePending;
        private String pollStamp = "";
        private StaticLayout errorLayout;   // the last error, wrapped (rebuilt only when it changes)
        private StaticLayout fireLayout;    // Fire TV: where to turn the service on (rebuilt with the size or language)
        private String fireShown;
        private Toast whyToast;   // why the focused option is unavailable
        private String[] whyRows;  // each row's reason, worked out once per screen (null: again on the next frame)
        private int whyScreen = -1, whyScroll = -1;
        private boolean whyDollar;
        private String liveButtonText;   // Home Settings > Live TV button's value (liveButtonValue)
        private int liveButtonAt;
        private int sleepLeft;     // the sleep timer's minutes left, read with the state, not on every frame
        private int whyState = -1;
        private String errorShown;
        private final Spoken spoken;
        private long startedAt, lastNanos, pendingAt, lastSky;
        // The aurora's own clock, which runs only in the frames drawn: it rests with the screen, and the next key or the
        // minute's redraw doesn't jump it ahead (at this speed, a minute moves it a whole noise cell).
        private float skySeconds;
        private long requestedAt;   // the switch asked for: its stamp, to tell whether its job ever started
        private boolean stalled;    // it didn't: a TV maker's background blocker (stalledText says what to do)
        private boolean homeTaken;  // WPTV mode, but Home opens a launcher they installed (read when Home Screen opens)
        private boolean fireService;   // Fire TV: RemoteKeyService is on, so Home brings WPTV back
        private final boolean phone;   // installed on a phone: the settings say where it goes (HomeMode.phone)
        private int w, h;
        private float k = 1;
        // Burn-in: where the text and rows are drawn this minute (BurnIn); the background stays.
        private int burnX, burnY;
        private Paint title, subtitle, version, rowLabel, rowValue, rowSub, header, cellLabel, cellValue, warn, spinner, white, shadow, focusEdge;
        private TextPaint notice, rowValueFit;

        private final Runnable poll = new Runnable() {
            @Override public void run() {
                if (!running) return;
                clampHomeScroll();
                state = HomeMode.state(getContext());
                checkDebugging();
                fireService = HomeMode.fireServiceOn(getContext());
                sleepLeft = SleepTimer.minutesLeft(getContext());
                hasKey = Recs.hasKey(getContext());
                recs = Recs.status(getContext());
                String updatesWas = updatesValue();
                updates = Updates.state(getContext());
                if (screen == HOME_SETTINGS && pickScroll + focus == updatesRow() && !updatesWas.equals(updatesValue())) {
                    spoken.focusMoved();   // TalkBack reads the Updates row's new value
                }
                boolean nowBusy = !busyText().isEmpty();
                if (nowBusy) {
                    pendingAt = 0;
                    stalled = false;
                } else if (pendingAt != 0 && SystemClock.uptimeMillis() - pendingAt >= 10_000) {
                    // Asked 10 s ago and its job never ran: say why, rather than quietly showing Original again (#364).
                    pendingAt = 0;
                    if (!ModeJob.started(getContext(), requestedAt)) {
                        stalled = true;
                        AppLog.w("the switch's job didn't start" + (RemoteKeys.TCL ? " (TCL's AUTO_START not allowed?)" : ""));
                        announceForAccessibility(stalledText());
                    }
                }
                // What can change the reasons away from a key: a switch (or the watchdog's revert), the overlay's and the
                // listener's checks, and on Home Settings the Dollar row coming or going with a price fetch (only there:
                // the other screens don't load HomeData for it).
                int whyNow = (freeActive() ? 1 : 0) | (Capabilities.refused(getContext(), Capabilities.OVERLAY) ? 2 : 0)
                        | (Capabilities.refused(getContext(), Capabilities.LISTENER) ? 4 : 0)
                        | (screen == HOME_SETTINGS && dollar() ? 8 : 0);
                if (whyNow != whyState) whyRows = null;
                whyState = whyNow;
                // A switch just ended: TalkBack reads how it went (the newest notice).
                JSONArray notices = state.optJSONArray("notices");
                if (wasBusy && !nowBusy && notices != null && notices.length() > 0) {
                    JSONObject newest = notices.optJSONObject(0);
                    if (newest != null) announceForAccessibility(newest.optString("text"));
                }
                wasBusy = nowBusy;
                // Redrawn only when something shown changed: also My Photos' count (Immich's arrive while it shows) and
                // the minute (the notices' "{n} min ago").
                String stamp = state.toString() + recs.toString() + updates.toString() + ":" + sleepLeft + ":" + whyNow
                        + ":" + hasKey + ":" + pendingAt + ":" + stalled + ":" + busy() + ":" + updatesValue()
                        + ":" + (Trakt.available() ? traktValue() : "") + ":" + (Plex.available() ? watchValue(Plex.PKG) : "")
                        + ":" + System.currentTimeMillis() / 60_000
                        + ":" + (screen == HOME_SETTINGS ? Photos.files(getContext()).size() : 0) + ":" + BurnIn.step() + ":" + fireService
                        + ":" + (screen == PICKS && !Prefs.kinoriumNick().isEmpty() ? KinoriumPicks.status(getContext()) : "");
                if (!stamp.equals(pollStamp)) invalidate();
                pollStamp = stamp;
                handler.postDelayed(this, busy() || updating() ? 500 : 2000);
            }
        };

        SettingsView(SettingsActivity a) {
            super(a);
            activity = a;
            brand.initBrand(a);
            setWillNotDraw(false);
            homePreview = new HomeView(a);
            homePreview.setFocusable(false);
            homePreview.setFocusableInTouchMode(false);
            homePreview.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            homePreview.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            homePreview.setVisibility(INVISIBLE);
            addView(homePreview);
            saverPreview = new DreamView(a, true);
            saverPreview.setVisibility(INVISIBLE);
            saverPreview.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(saverPreview);
            for (int i = 0; i < pop.length; i++) pop[i] = new Spring(0.28f, 0.85f, 0);
            Shaders.settings(scene.palette);
            scene.setMotion(0.5f, 0.2f);
            phone = HomeMode.phone(a);
            fireService = HomeMode.fireServiceOn(a);
            scene.applyPalette();
            setFocusable(true);
            setContentDescription("WPTV");
            installed = Updates.installedVersion(a);
            // TalkBack: one item per row, id = row + 1.
            spoken = new Spoken(this, new Spoken.Source() {
                @Override public void items(List<Integer> out) { for (int i = 1; i <= rowCount(); i++) out.add(i); }
                @Override public String text(int id) { return id >= 1 && id <= rowCount() ? rowText(id - 1) : ""; }
                @Override public boolean bounds(int id, Rect out) {
                    if (id < 1 || id > rowCount()) return false;
                    rowBox(id - 1).round(out);
                    return true;
                }
                @Override public int focused() { return focus + 1; }
                @Override public void focus(int id) {
                    focus = id - 1;
                    invalidate();
                }
                @Override public void click(int id) { activate(); }
            });
        }

        @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
            return spoken;
        }

        /** A row as TalkBack reads it: its name and its value, as on screen, and why where it's unavailable. */
        private String rowText(int row) {
            String why = unavailable(row);
            return why == null ? rowValueText(row) : rowValueText(row) + ", " + Ui.tr("Unavailable") + ". " + why;
        }

        private String rowValueText(int row) {
            switch (screen) {
                case MAIN: {
                    return row >= 0 && row < mainNames().length ? mainNames()[row] : "";
                }
                case HOME_CHOICE: {
                    String name = row == 0 ? "WPTV, " + (Capabilities.screensaver(getContext()) && !HomeMode.AMAZON
                            ? Ui.tr("no ads, with the new screensaver") : Ui.tr("no ads"))
                            : "Original, " + Ui.tr("the TV's factory home screen");
                    boolean inUse = row == 0 ? freeActive() && !homeTaken : !freeActive();
                    return name + (inUse ? Ui.tr(". In use") : "") + ", " + Ui.trf("{i} of {n}", "i", row + 1, "n", 2);
                }
                case HOME_GROUPS: case SAVER_SETTINGS: case HOME_HUB:
                case HOME_SETTINGS:
                case REMOTE_KEYS:
                case PICKS:
                case POWER: {
                    boolean keys = screen == REMOTE_KEYS;
                    String[] labels = listLabels(), values = listValues();
                    int at = keys ? row : pickScroll + row;
                    return at >= labels.length || at >= values.length ? "" : values[at].equals("›") ? labels[at] : labels[at] + ", " + values[at];   // "›" is only drawn
                }
                case PICKER: {
                    int at = pickScroll + row;
                    if (at >= pickLabels.size()) return "";
                    // "›" (Immich albums opens a list) is only drawn, as in Home Settings
                    return pickLabels.get(at).replace("›", "").trim() + (at == pickCurrent ? Ui.tr(", selected") : "")
                            + ", " + Ui.trf("{i} of {n}", "i", at + 1, "n", pickLabels.size());
                }
                case PICK_FROM: {
                    int at = pickScroll + row;
                    if (at >= services.size()) return "";
                    return services.get(at)[1] + ", " + onOff(!Prefs.serviceOff(services.get(at)[0])) + ", " + Ui.trf("{i} of {n}", "i", at + 1, "n", services.size());
                }
                case WATCH_APPS: {
                    int at = pickScroll + row;
                    if (watchApps == null || at >= listSize()) return "";
                    if (at == watchApps.size()) return hiddenLabel();
                    String[] app = watchApps.get(at);
                    return app[1] + ", " + watchValue(app[0]) + ", "
                            + Ui.trf("{i} of {n}", "i", at + 1, "n", watchApps.size());
                }
                case SHELF_EDIT: {
                    int at = pickScroll + row;
                    if (at >= shelfRows.size()) return "";
                    String[] app = shelfRows.get(at);
                    if (app[0].equals(ORDER_ROW)) return app[1] + ", " + shelfOrderValue();
                    int place = shelfOrder.indexOf(app[0]);
                    if (editingTop) {
                        return app[1] + ", " + (place >= 0 ? Ui.trf("in the top buttons, place {n}", "n", place + 1)
                                : Ui.tr("not in the top buttons"));
                    }
                    if (editingInputs) {
                        return app[1] + ", " + (place >= 0 ? Ui.trf("in the inputs, place {n}", "n", place + 1)
                                : Ui.tr("not in the inputs"));
                    }
                    return app[1] + ", " + (place >= 0 ? Ui.trf("on the shelf, place {n}", "n", place + 1)
                            : Ui.tr("not on the shelf"));
                }
                case TMDB_KEY:
                    if (row >= keyRowIds.length) return "";
                    // TalkBack can't see the drawn text: the first row also says what the key is for and how to get one.
                    return row == 0 && keyHelp != null ? keyLabel(keyRowIds[0]) + ". " + keyHelp : keyLabel(keyRowIds[row]);
                default:
                    return "";
            }
        }

        private RectF rowBox(int row) {
            if (screen == MAIN) {
                if (row < 0 || row >= mainNames().length) { focusBox.setEmpty(); return focusBox; }
                int position=row;
                float top=(LIST_TOP+20+position*(LIST_ROW_H+LIST_ROW_GAP))*k;
                focusBox.set(LIST_X*k,top,LIST_R*k,top+LIST_ROW_H*k);
                return focusBox;
            }
            float top, height;
            if (screen == MAIN) {
                top = MAIN_TOP + row * (ROW_H + MAIN_GAP);
                height = ROW_H;
            } else if (screen == HOME_CHOICE) {
                top = LIST_TOP + 20 + row * (CHOICE_H + ROW_GAP);
                height = CHOICE_H;
            } else {
                top = LIST_TOP + 20 + row * (LIST_ROW_H + LIST_ROW_GAP);
                height = LIST_ROW_H;
            }
            focusBox.set(LIST_X * k, top * k, LIST_R * k, (top + height) * k);
            return focusBox;
        }

        void resume() {
            if (running) return;
            running = true;
            whyRows = null;
            clampHomeScroll();
            liveButtonText = null;   // the device on the port may have another name by now
            startedAt = SystemClock.uptimeMillis();
            lastNanos = 0;
            handler.post(poll);
            invalidate();
            spoken.readAgain();
            Photos.importInbox(getContext(), this::invalidate);   // photos a computer just sent
        }

        void pause() {
            blurLevel = -1;
            homePreview.setBlurDemo(null);
            if (Prefs.previewAccent != -1 || Prefs.previewTheme != null || Prefs.previewReadability != -1 || Prefs.previewIntensity != -1 || Prefs.previewSelection != -1 || Prefs.previewPanel != -1) {
                Prefs.previewReadability = -1;
                Prefs.previewIntensity = Prefs.previewSelection = Prefs.previewPanel = -1;
                Prefs.previewAccent = -1;
                Prefs.previewFullWidth = -1;
                Prefs.previewTheme = null;
                Prefs.version++;
            }
            if (Prefs.previewSaverSize != -1 || Prefs.previewSaverPosition != -1) {
                Prefs.previewSaverSize = Prefs.previewSaverPosition = -1;
                Prefs.version++;
            }
            stopSaver();
            if (homePreviewRunning) {
                homePreviewRunning = false;
                homePreview.setVisibility(INVISIBLE);
                homePreview.pause();
            }
            Plex.cancelSignIn();   // leaving Settings ends a sign-in still waiting for its code
            if (running && !busy() && memoryMissing()) {   // measured once the home screen is back in front
                AppLog.w("memory of " + state.optString("mode") + " missing: measuring again");
                ModeJob.schedule(getContext(), ModeJob.MEMORY, state.optString("mode"), 5_000);
            }
            running = false;
            handler.removeCallbacks(poll);
            Choreographer.getInstance().removeFrameCallback(this);
            framePending = false;
            if (keyPage != null) {   // the phone's page answers only while its code shows (not after Home, standby, another app)
                stopKeyPage();
                setKeyStatus(Ui.tr("This code has expired."), false);
                keyRowsChanged();
            }
        }

        @Override public void doFrame(long frameTimeNanos) {
            framePending = false;
            if (!running) return;
            invalidate();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            w = width;
            h = height;
            k = w / 1920f;
            scene.setSize(w, h);
            previewCaption = Ui.text(Ui.semibold, 34 * k, 0xFFF5F5F7);
            previewCaption.setTextAlign(Paint.Align.CENTER);
            previewBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
            Symbols.warm(getContext(), "chevron_right", 22 * k);
            Symbols.warm(getContext(), "check", 26 * k);
            title = Ui.text(Ui.displaySemibold, 50 * k, 0xFFFFFFFF);
            title.setTextAlign(Paint.Align.CENTER);
            subtitle = Ui.text(Ui.regular, 26 * k, 0x99FFFFFF);
            subtitle.setTextAlign(Paint.Align.CENTER);
            version = Ui.text(Ui.regular, 22 * k, 0x66FFFFFF);
            version.setTextAlign(Paint.Align.CENTER);
            rowLabel = Ui.text(Ui.medium, 30 * k, 0xF2FFFFFF);
            rowValue = Ui.text(Ui.regular, 28 * k, 0x8CFFFFFF);
            rowValue.setTextAlign(Paint.Align.RIGHT);
            rowValueFit = new TextPaint(rowValue);
            rowSub = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            header = Ui.text(Ui.semibold, 21 * k, 0x73FFFFFF);
            header.setLetterSpacing(0.06f);
            cellLabel = Ui.text(Ui.regular, 25 * k, 0xD9FFFFFF);
            cellValue = Ui.numbers(Ui.regular, 25 * k, 0xD9FFFFFF);
            cellValue.setTextAlign(Paint.Align.RIGHT);
            warn = Ui.text(Ui.regular, 23 * k, AMBER);
            notice = new TextPaint(Ui.text(Ui.regular, 23 * k, 0xB3FFFFFF));
            spinner = new Paint(Paint.ANTI_ALIAS_FLAG);
            spinner.setStyle(Paint.Style.STROKE);
            spinner.setStrokeCap(Paint.Cap.ROUND);
            spinner.setStrokeWidth(3.5f * k);
            white = new Paint(Paint.ANTI_ALIAS_FLAG);
            rowFill = new android.graphics.LinearGradient(LIST_X*k,0,LIST_R*k,0,
                    SettingsWidgets.FOCUS,null,android.graphics.Shader.TileMode.CLAMP);
            rowBorder = new android.graphics.LinearGradient(LIST_X*k,0,LIST_R*k,0,
                    SettingsWidgets.EDGE,null,android.graphics.Shader.TileMode.CLAMP);
            focusEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
            focusEdge.setStyle(Paint.Style.STROKE);
            focusEdge.setStrokeWidth(2 * k);
            shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            shadow.setMaskFilter(new BlurMaskFilter(22 * k, BlurMaskFilter.Blur.NORMAL));
            keyHeading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            keyUrl = Ui.text(Ui.medium, 27 * k, 0xF2FFFFFF);
            qrPaint = new Paint();   // no filtering: each module stays a sharp square
            qrPaint.setFilterBitmap(false);
            qrSlot = new Paint(Paint.ANTI_ALIAS_FLAG);
            qrSlot.setColor(0x14FFFFFF);
        }

        private boolean busy() {
            return !busyText().isEmpty() || (pendingAt != 0 && SystemClock.uptimeMillis() - pendingAt < 10_000);
        }

        private String busyText() {
            long at = state.optLong("busyAt"), now = SystemClock.elapsedRealtime();
            boolean stale = now < at || now - at > 10 * 60_000L;
            return stale ? "" : state.optString("busy");
        }

        private boolean freeActive() {
            return HomeMode.FREE.equals(state.optString("mode")) && !state.optBoolean("homeReverted");
        }

        /** Memory is measured two minutes after a switch: until then its cells say it's coming. */
        private boolean memorySoon() {
            return System.currentTimeMillis() - state.optLong("since") < 180_000;
        }

        /**
         * The mode in use was measured at its switch, but its memory wasn't, well after it should have been (the job
         * didn't run, ADB was away, or its home screen wasn't in front then). Only after a switch: before one, asking
         * would bring up the TV's ADB prompt.
         */
        private boolean memoryMissing() {
            String mode = state.optString("mode");
            JSONObject metrics = state.optJSONObject("metrics");
            JSONObject m = metrics == null ? null : metrics.optJSONObject(mode);
            if (m == null || !state.has("since") || memorySoon()) return false;
            if (HomeMode.FREE.equals(mode) ? !freeActive() : state.optString("originalHome").isEmpty()) return false;
            return !m.has("memAvailableMB") || !m.has("homePssMB");
        }

        /**
         * Why a switch never started, and what to do. TCL's TclAppBoot blocks the job until its permission is allowed
         * from a computer, and an uninstall takes that back (#364, #375): the README's command, for both of its names.
         */
        private static String stalledText() {
            return RemoteKeys.TCL
                    ? Ui.trf("TCL blocks WPTV from running in the background, so nothing changed. From a computer, "
                            + "run this, then try again: {command}", "command",
                            "adb shell \"appops set app.winstonpub.tv AUTO_START allow || appops set app.winstonpub.tv APP_AUTO_START allow\"")
                    : Ui.tr("The TV didn't let WPTV run in the background, so nothing changed. Try again in a minute.");
        }

        private int rowCount() {
            switch (screen) {
            case MAIN: return mainNames().length;
                case HOME_CHOICE: return 2;
                case HOME_HUB: return HUB.length;
                case LAUNCHER_SETTINGS: return LAUNCHER_OPTIONS.length;
                case TV_SETTINGS: return TV_OPTIONS.length;
                case HOME_GROUPS: return GROUPS.length;
                case SAVER_SETTINGS: return 4;
                case WEATHER_HUB: return 2;
                case WEATHER_SETTINGS: return 2;
                case CURRENCY_SETTINGS: return SETTINGS_VISIBLE;
                case HOME_SETTINGS: return Math.min(SETTINGS_VISIBLE, settingLabels().length);
                case PICKER: return Math.min(PICK_VISIBLE, pickLabels.size());
                case SHELF_EDIT: return Math.min(PICK_VISIBLE, shelfRows.size());
                case POWER: return powerRows().length;
                case TMDB_KEY: return keyRowIds.length;
                case PICKS: return picksLabels().length;
                case PICK_FROM: return Math.min(PICK_VISIBLE, services.size());
                case WATCH_APPS: return Math.min(PICK_VISIBLE, listSize());
                default: return Prefs.KEYS.length;
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (w == 0) return;
            long now = System.nanoTime();
            float dt = lastNanos == 0 ? 1 / 60f : Math.min(0.05f, (now - lastNanos) / 1e9f);
            lastNanos = now;
            boolean moving = screen == MAIN && busy(); // Only the main list draws the switch spinner.
            for (int i = 0; i < pop.length; i++) {
                pop[i].target = i == focus && i < rowCount() ? 1 : 0;
                moving |= pop[i].step(dt);
            }
            // Frames only while something moves; whatever changes the screen calls invalidate(), which starts them again.
            if (running && moving && !framePending) {
                framePending = true;
                Choreographer.getInstance().postFrameCallback(this);
            }
            long up = SystemClock.uptimeMillis();
            float seconds = (up - startedAt) / 1000f;   // the spinner's
            skySeconds += dt;
            if (up - lastSky >= 100) {
                lastSky = up;
                scene.advance(skySeconds);
            }
            SettingsBackdrop.draw(c, w, h);

            // Burn-in: the title, rows and pictures step a few pixels off their resting place (the background stays).
            int burn = BurnIn.step();
            burnX = BurnIn.x(burn, k);
            burnY = BurnIn.y(burn, k);
            int save = c.save();
            c.translate(burnX, burnY);

            syncHomePreview();
            float cx = 500 * k;
            if (homePreviewRunning || saverPreviewRunning) {
                c.drawText(saverPreviewRunning ? "Предпросмотр заставки" : previewKind == 3 && screen == PICKER
                        ? BlurDemo.hasPhoto() ? "Предпросмотр размытия" : "Образец размытия фона" : Ui.tr("Home screen preview"), cx, 224 * k, previewCaption);
                previewBorder.setShader(new android.graphics.LinearGradient(previewRect.left,0,previewRect.right,0,
                        SettingsWidgets.EDGE,null,android.graphics.Shader.TileMode.CLAMP));
                previewBorder.setStyle(Paint.Style.STROKE);
                previewBorder.setStrokeWidth(3 * k);
                c.drawRoundRect(previewRect, 18 * k, 18 * k, previewBorder);
                if (screen == PICKS && !Prefs.kinoriumNick().isEmpty()) {
                    Paint caption = Ui.text(Ui.medium, 26*k, 0xCCFFFFFF);
                    caption.setTextAlign(Paint.Align.CENTER);
                    c.drawText(KinoriumPicks.status(getContext()), cx, 816*k, caption);
                }
                if (screen == HOME_GROUPS || screen == HOME_HUB || screen == SAVER_SETTINGS) {
                    String[] captions = screen == HOME_GROUPS ? new String[]{"Цвет акцента, стиль блоков, размытие и фотографии","Погода и прогноз","Видимость виджетов","Подборки и продолжение просмотра","Пульт, приложения, входы и звуки","Кнопки вверху экрана","Приложения на панели избранного"}
                        : screen == HOME_HUB ? new String[]{"Оформление, виджеты и приложения","Фон, время запуска и оформление заставки"}
                        : new String[]{"Посмотреть выбранную заставку","Время бездействия на главном экране","Выбрать приложение заставки","Настроить заставку WPTV"};
                    Paint caption = Ui.text(Ui.medium, 26*k, 0xCCFFFFFF);
                    caption.setTextAlign(Paint.Align.CENTER);
                    c.drawText(captions[Math.min(focus + pickScroll, captions.length - 1)],cx,816*k,caption);
                }
            } else if (screen == REMOTE_KEYS) {
                drawRemoteIllustration(c, cx);
            } else {
                brand.brand(c,k,500,425,448);
                title.setTextSize(68*k);
                c.drawText("WPTV",cx,642*k,title);
                title.setTextSize(50*k);
                c.drawText(Ui.tr("Your TV's home screen and screensaver"),cx,699*k,subtitle);
                c.drawText(versionName(getContext()),cx,748*k,version);
            }

            if (screen == MAIN) drawMain(c, seconds); else if (screen == HOME_CHOICE) drawChoice(c); else if (screen == PICKER) drawPicker(c); else if (screen == SHELF_EDIT) drawShelfEditor(c);
            else if (screen == TMDB_KEY) drawKey(c);
            else if (screen == PICK_FROM) drawServices(c);
            else if (screen == WATCH_APPS) drawWatchApps(c);
            else drawList(c);
            c.restoreToCount(save);
        }

        private void drawRemoteIllustration(Canvas c, float cx) {
            android.text.TextPaint p = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFF263747);
            c.drawRoundRect(375*k, 245*k, 625*k, 765*k, 64*k, 64*k, p);
            p.setColor(0xFF405367); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3*k);
            c.drawRoundRect(375*k, 245*k, 625*k, 765*k, 64*k, 64*k, p);
            p.setStyle(Paint.Style.FILL);
            String[] labels=keyLabels(), values=keyValues();
            int selected=Math.min(pickScroll+focus,labels.length-1);
            int count=Math.min(labels.length,9);
            for(int i=0;i<count;i++) {
                float x=(i%2==0 ? 445 : 555)*k, y=(310+(i/2)*83)*k;
                p.setColor(i==selected ? Accent.EDGE[Prefs.accent()] : 0xFF53677B);
                c.drawRoundRect(x-34*k,y-23*k,x+34*k,y+23*k,18*k,18*k,p);
                p.setColor(0xFFFFFFFF); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(20*k);
                c.drawText(Integer.toString(i+1),x,y-(p.ascent()+p.descent())/2,p);
            }
            p.setTextSize(27*k); p.setColor(0xFFFFFFFF); p.setTextAlign(Paint.Align.CENTER);
            c.drawText("Кнопки пульта",cx,212*k,p);
            if(selected>=0 && selected<values.length) {
                p.setTextSize(23*k); p.setColor(0xCCFFFFFF);
                c.drawText(TextUtils.ellipsize(labels[selected]+" · "+values[selected],p,820*k,TextUtils.TruncateAt.END).toString(),cx,815*k,p);
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            saverPreview.measure(MeasureSpec.makeMeasureSpec(960, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(540, MeasureSpec.EXACTLY));
            homePreview.measure(MeasureSpec.makeMeasureSpec(960, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(540, MeasureSpec.EXACTLY));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            float scale = 0.9f * k;
            int left = Math.round(68 * k), top = Math.round(265 * k);
            saverPreview.setPivotX(0); saverPreview.setPivotY(0);
            saverPreview.setScaleX(scale); saverPreview.setScaleY(scale);
            saverPreview.layout(left,top,left+960,top+540);
            homePreview.setPivotX(0);
            homePreview.setPivotY(0);
            homePreview.setScaleX(scale);
            homePreview.setScaleY(scale);
            homePreview.layout(left, top, left + 960, top + 540);
            previewRect.set(left, top, left + 960 * scale, top + 540 * scale);
        }

        @Override protected boolean drawChild(Canvas c, View child, long time) {
            if (child != homePreview && child != saverPreview) return super.drawChild(c, child, time);
            int save = c.save();
            previewClip.reset();
            previewClip.addRoundRect(previewRect, 18 * k, 18 * k, android.graphics.Path.Direction.CW);
            c.clipPath(previewClip);
            boolean more = super.drawChild(c, child, time);
            c.restoreToCount(save);
            return more;
        }

        private void stopSaver() {
            if (saverPreviewRunning) {
                saverPreviewRunning = false;
                saverPreview.stop();
                saverPreview.setVisibility(INVISIBLE);
            }
        }
        private int previewPage() {
            if (screen == HOME_HUB && focus == 1) return SAVER_SETTINGS;
            int page = screen == PICKER && pickFor == OPTION ? parentPage : screen;
            return page == SAVER_CONTENT ? SAVER_SETTINGS : page;
        }
        private int previewKind, previewStamp = -1, blurLevel = -1;
        private void syncBlurDemo() {
            int level = screen == PICKER && pickFor == OPTION && previewKind == 3 ? pickScroll + focus : -1;
            if (level == blurLevel) return;
            blurLevel = level;
            if (level < 0) { homePreview.setBlurDemo(null); return; }
            BlurDemo.selectSource(getContext());
            BlurDemo.get(level, () -> {
                if (blurLevel == level) homePreview.setBlurDemo(BlurDemo.cached(level));
            });
        }
        private void updateOptionPreview() {
            int kind = screen == PICKER && pickFor == OPTION ? previewKind : 0;
            int index = pickScroll + focus;
            int accent = kind == 1 ? index : -1;
            String theme = kind == 2 && index >= 0 && index < THEMES.length ? THEMES[index] : null;
            int intensity = kind == 6 ? Math.max(0, Math.min(4, index)) * 25 : -1;
            int selection = kind == 7 && index >= 0 && index < Prefs.SELECTION_IDS.length ? Prefs.SELECTION_IDS[index] : -1;
            int panel = kind == 8 && index >= 0 && index < Prefs.PANEL_IDS.length ? Prefs.PANEL_IDS[index] : -1;
            int readability = kind == 9 ? Math.max(0, Math.min(3, index)) : -1;
            int size = kind == 4 ? index : -1;
            int position = kind == 5 ? index : -1;
            int desktopStyle = kind == 11 ? index : -1;
            if (Prefs.previewReadability != readability || Prefs.previewSelection != selection || Prefs.previewPanel != panel || Prefs.previewIntensity != intensity || Prefs.previewAccent != accent || !java.util.Objects.equals(Prefs.previewTheme, theme)
                    || Prefs.previewSaverSize != size || Prefs.previewSaverPosition != position || Prefs.previewFullWidth != desktopStyle) {
                Prefs.previewFullWidth = desktopStyle;
                Prefs.previewReadability = readability;
                Prefs.previewSelection = selection;
                Prefs.previewPanel = panel;
                Prefs.previewIntensity = intensity;
                Prefs.previewAccent = accent;
                Prefs.previewTheme = theme;
                Prefs.previewSaverSize = size;
                Prefs.previewSaverPosition = position;
                Prefs.version++;
            }
        }
        private void syncHomePreview() {
            updateOptionPreview();
            syncBlurDemo();
            int page = previewPage();
            if (running && page == SAVER_SETTINGS) {
                if (!saverPreviewRunning) {
                    saverPreviewRunning = true;
                    saverPreview.setVisibility(VISIBLE);
                    saverPreview.start();
                }
                if (previewStamp != Prefs.version) {
                    previewStamp = Prefs.version;
                    saverPreview.refreshSettings();
                }
            } else stopSaver();
            boolean show = running && !saverPreviewRunning && (page == HOME_SETTINGS || page == HOME_GROUPS || page == HOME_HUB || page == PICKS || page == WEATHER_HUB || page == WEATHER_SETTINGS || page == CURRENCY_SETTINGS || page == PANEL_SETTINGS);
            if (show != homePreviewRunning) {
                homePreviewRunning = show;
                homePreview.setVisibility(show ? VISIBLE : INVISIBLE);
                if (show) {
                    previewVersion = -1;
                    homePreview.resume();
                } else homePreview.pause();
            }
            homePreview.showBlockStylePreview(show && screen == PICKER && pickFor == OPTION && previewKind == 8);
            if (show && previewVersion != Prefs.version) {
                previewVersion = Prefs.version;
                homePreview.refreshSettingsPreview();
            }
        }

        void destroyHomePreview() {
            homePreviewRunning = false;
            homePreview.destroy();
        }

        // All pointer input stays with the settings list.
        @Override public boolean dispatchTouchEvent(MotionEvent event) { return onTouchEvent(event); }

        private String[] mainNames() {
            return new String[]{"Лаунчер","Главный экран","Кнопки пульта","Настройки телевизора","IPTV-плейлисты","Проверка скорости"};
        }
        private void drawMain(Canvas c, float seconds) {
            Paint heading=Ui.text(Ui.displaySemibold,34*k,0xffffffff);
            c.drawText("Настройки",(LIST_X+30)*k,(LIST_TOP-24)*k,heading);
            String[] icons={"settings","home","gamepad","tv_settings","live_tv","bolt","sync","",""};
            String[] labels=mainNames();
            for (int position=0;position<labels.length;position++) {
                int i=position;
                rowRect.set(rowBox(i));
                float f=drawRowBackground(c,i);
                rowLabel.setColor(blend(0xf2ffffff,INK,f));
                float base=rowRect.centerY()+Ui.halfCap(rowLabel);
                if (!icons[i].isEmpty()) drawSettingIcon(c,icons[i],f,false);
                else {
                    Paint arrow=Ui.text(Ui.medium,30*k,blend(0xff83dbff,0xffffffff,f));
                    arrow.setTextAlign(Paint.Align.CENTER);
                    c.drawText(i==7 ? "↑" : "↓",rowRect.left+45*k,rowRect.centerY()+Ui.halfCap(arrow),arrow);
                }
                c.drawText(labels[i],rowRect.left+89*k,base,rowLabel);
                float cw=Symbols.width(getContext(),"chevron_right",22*k);
                Symbols.draw(getContext(),c,"chevron_right",rowRect.right-30*k-cw/2,rowRect.centerY(),22*k,blend(0x66ffffff,0x99dafff8,f));
            }
            Paint hint=Ui.text(Ui.regular,23*k,0x99ffffff);
            c.drawText("OK — выбрать     Назад — вернуться",(LIST_X+30)*k,(LIST_TOP+20+labels.length*(LIST_ROW_H+LIST_ROW_GAP)+26)*k,hint);
        }
        private void drawMainLegacy(Canvas c, float seconds) {
            boolean working = busy();
            String busyText = busyText();
            String mode = freeActive() ? "WPTV" : Ui.tr("Original");
            Paint mainHeading = Ui.text(Ui.displaySemibold, 36*k, 0xFFFFFFFF);
            c.drawText("Настройки", (LIST_X+30)*k, 104*k, mainHeading);
            String[] labels = mainNames();
            String[] values = {working ? "" : mode};
            for (int i = 0; i < labels.length; i++) {
                float y = (MAIN_TOP + i * (ROW_H + MAIN_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + ROW_H * k);
                float f = drawRowBackground(c, i);
                boolean off = unavailable(i) != null;
                int ink = off ? blend(0x73FFFFFF, 0x73DAFFF8, f) : blend(0xF2FFFFFF, INK, f);
                rowLabel.setColor(ink);
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                drawSettingIcon(c, MAIN_ICONS[i], f, off);
                c.drawText(labels[i], rowRect.left + 89 * k, base, rowLabel);
                float right = rowRect.right - 30 * k;
                if (off) {
                    rowValue.setColor(blend(0x59FFFFFF, 0x59DAFFF8, f));
                    c.drawText(Ui.tr("Unavailable"), right, base, rowValue);
                } else if (i >= 1) {
                    float cw = Symbols.width(getContext(), "chevron_right", 22 * k);
                    Symbols.draw(getContext(), c, "chevron_right", right - cw / 2, rowRect.centerY(), 22 * k, blend(0x66FFFFFF, 0x99DAFFF8, f));
                } else if (i == 0 && working) {
                    // Switching: the current step in place of the value, with the spinning arc.
                    String text = busyText.isEmpty() ? Ui.tr("Starting…") : busyText;
                    rowValue.setColor(blend(0xB3FFFFFF, 0xB3DAFFF8, f));
                    String shown = TextUtils.ellipsize(text, new TextPaint(rowValue), 470 * k, TextUtils.TruncateAt.END).toString();
                    c.drawText(shown, right, base, rowValue);
                    float sx = right - rowValue.measureText(shown) - 26 * k;
                    spinner.setColor(blend(0xFFFFFFFF, INK, f));
                    Ui.spinner(c, sx, rowRect.centerY(), 12 * k, seconds * 1.3f, spinner);
                } else {
                    rowValue.setColor(blend(0x8CFFFFFF, 0x8CDAFFF8, f));
                    c.drawText(values[i], right, base, rowValue);
                }
            }

            float y = (MAIN_TOP + labels.length * (ROW_H + MAIN_GAP) + 20) * k;
            String error = phone ? HomeMode.phoneText() : stalled ? stalledText() : state.optString("error");
            if (working && busyText.equals(Ui.tr("Accept “Allow USB debugging?” on the TV (tick “Always allow”)."))) {
                c.drawText(Ui.tr("On the TV: tick “Always allow” and press OK."),
                        LIST_X * k + 30 * k, y, warn);
                y += 46 * k;
            } else if (!working && !error.isEmpty()) {
                // The whole message, on up to five lines: some say what to do (the Wi-Fi one, #14). A stalled switch's
                // ends with a command, which must never be cut: eight there.
                int width = Math.round(760 * k);
                if (errorLayout == null || !error.equals(errorShown) || errorLayout.getWidth() != width) {
                    errorShown = error;
                    errorLayout = StaticLayout.Builder.obtain(error, 0, error.length(), new TextPaint(warn), width)
                            .setMaxLines(stalled ? 8 : 5).setEllipsize(TextUtils.TruncateAt.END).build();
                }
                c.save();
                c.translate(LIST_X * k + 30 * k, y - errorLayout.getLineBaseline(0));
                errorLayout.draw(c);
                c.restore();
                y += errorLayout.getLineBaseline(errorLayout.getLineCount() - 1) - errorLayout.getLineBaseline(0) + 46 * k;
            }
            y = drawComparison(c, y);
            y = drawRecs(c, y + 26 * k);
            drawNotices(c, y + 40 * k);
        }

        /** Home screen picks: status, and the credit TMDB asks for. */
        private float drawRecs(Canvas c, float y) {
            if (!hasKey) return y - 26 * k;
            float x = LIST_X * k + 30 * k;
            c.drawText(Ui.tr("RECOMMENDATIONS"), x, y, header);
            String line;
            String error = recs.optString("error");
            int count = recs.optInt("count");
            if (error.equals(Recs.NO_KNOWN_APPS)) line = Ui.tr("None of the TV's streaming apps can give picks.");
            else if (error.equals(Recs.NO_APPS)) line = Ui.trf("TMDB has none of the TV's apps for tmdb_region={region}.", "region", Recs.REGION);
            else if (!error.isEmpty()) line = Ui.trf("Error: {error}.", "error", error);
            else if (count > 0) line = Ui.trf("On · {n} titles from the TV's apps, new ones every hour.", "n", count);
            else line = Ui.tr("Fetching titles…");
            c.drawText(TextUtils.ellipsize(line, notice, 790 * k, TextUtils.TruncateAt.END).toString(), x, y + 42 * k, notice);
            version.setTextAlign(Paint.Align.LEFT);
            c.drawText(Ui.tr("This product uses the TMDB API but is not endorsed or certified by TMDB."), x, y + 78 * k, version);
            if (!Recs.watchmodeKey().isEmpty()) {
                c.drawText(Ui.tr("Links to the titles by Watchmode."), x, y + 108 * k, version);
            }
            version.setTextAlign(Paint.Align.CENTER);
            return y + (Recs.watchmodeKey().isEmpty() ? 78 : 108) * k;
        }

        private String safeIcon(String[] icons,int index) {
            return index>=0 && index<icons.length ? icons[index] : "settings";
        }
        private String settingsIcon(int index) {
            if (screen==LAUNCHER_SETTINGS) return new String[]{"home","apps","settings","keyboard","cast","sync","upload","download"}[index];
            if (screen==TV_SETTINGS) return index==0 ? "tv_settings" : "hdmi";
            if (screen==HOME_HUB) return safeIcon(HUB_ICONS,index);
            if (screen==HOME_GROUPS) return safeIcon(GROUP_ICONS,index);
            if (screen==HOME_SETTINGS) {
                int row=full(index);
                if (row==HOME_LAYOUT) return "home";
                if (row==2) return "lightbulb";
                if (row==DARK_FROM_ROW) return "sunny";
                if (row==DARK_UNTIL_ROW) return "apps";
                if (row==BLUR_ROW) return "foggy";
                if (row==PHOTOS_ROW) return "sunset";
                if (row==SOUNDS_ROW) return "speaker";
                if (row==BLUETOOTH_ROW) return "bluetooth";
                if (row==RECENTS_ROW) return "recents";
                if (row==STATUS_ICONS_ROW) return "wifi";
                if (row==LIVE_BUTTON_ROW) return "live_tv";
                if (row==POWER_ON_ROW) return "bolt";
                if (row==COIN_ROWS+8) return "sync";
                if (row==COIN_ROWS+12) return "keystone";
                return safeIcon(GROUP_ICONS,homeGroup);
            }
            if (screen==SAVER_SETTINGS || screen==SAVER_CONTENT || screen==POWER) return "bedtime";
            if (screen==REMOTE_KEYS) return "gamepad";
            if (screen==PICKS) return "play";
            if (screen==PANEL_SETTINGS) return "apps";
            return "cloud";
        }

        private void drawSettingIcon(Canvas c,String name,float f,boolean disabled) {
            float x=rowRect.left+45*k, y=rowRect.centerY();
            int color=disabled ? 0x669fb3ca : blend(0xff83dbff,0xffffffff,f);
            if ("keyboard".equals(name)) {
                white.setColor(color);
                white.setStyle(Paint.Style.STROKE);
                white.setStrokeWidth(2.5f*k);
                c.drawRoundRect(x-18*k,y-12*k,x+18*k,y+12*k,4*k,4*k,white);
                white.setStyle(Paint.Style.FILL);
                for(int line=0;line<2;line++)
                    for(int j=-2;j<=2;j++) c.drawCircle(x+j*6*k,y+(line*5-6)*k,1.5f*k,white);
                c.drawLine(x-8*k,y+6*k,x+8*k,y+6*k,white);
            } else Symbols.draw(getContext(),c,name,x,y,29*k,color);
        }

        private float drawRowBackground(Canvas c, int i) {
            float f = Ui.clamp(pop[i].value);
            tmp.set(rowRect);
            tmp.inset(-8*k*f,-1*k*f);
            float r=17*k;
            white.setColor(0x4d354369);
            c.drawRoundRect(tmp,r,r,white);
            if (f>0.01f) {
                shadow.setColor(Ui.alpha(0xff7050e8,0.42f*f));
                c.drawRoundRect(tmp,r,r,shadow);
                white.setShader(rowFill);
                white.setAlpha(Math.round(255*f));
                c.drawRoundRect(tmp,r,r,white);
                white.setShader(null);
                white.setAlpha(255);
            }
            focusEdge.setShader(rowBorder);
            focusEdge.setAlpha(Math.round(24+231*f));
            focusEdge.setStrokeWidth((1+2*f)*k);
            c.drawRoundRect(tmp,r,r,focusEdge);
            focusEdge.setShader(null);
            rowRect.set(tmp);
            return f;
        }

        private float drawComparison(Canvas c, float y) {
            float x = LIST_X * k + 30 * k, colA = LIST_R * k - 220 * k, colB = LIST_R * k - 30 * k;
            c.drawText(Ui.tr("COMPARISON"), x, y, header);
            JSONObject metrics = state.optJSONObject("metrics");
            JSONObject a = metrics == null ? null : metrics.optJSONObject(HomeMode.ORIGINAL);
            JSONObject b = metrics == null ? null : metrics.optJSONObject(HomeMode.FREE);
            if (a == null && b == null) {   // before the first switch: what the table will hold, not six dashes
                String line = Ui.tr("Measured at each switch, for both home screens.");
                c.drawText(TextUtils.ellipsize(line, notice, 790 * k, TextUtils.TruncateAt.END).toString(), x, y + 42 * k, notice);
                return y + 82 * k;
            }
            cellValue.setColor(0x73FFFFFF);
            c.drawText(Ui.tr("Original"), colA, y, cellValue);
            c.drawText("WPTV", colB, y, cellValue);
            cellValue.setColor(0xD9FFFFFF);
            // The mode just switched to: its memory comes two minutes later, so its cells wait with "…", not "—".
            boolean soon = !busy() && memorySoon();
            JSONObject current = HomeMode.FREE.equals(state.optString("mode")) ? b : a;
            String[][] rows = {{Ui.tr("Home button"), "homeMs"}, {Ui.tr("Free memory"), "memAvailableMB"},
                    {Ui.tr("Home screen memory"), "homePssMB"}};
            for (int i = 0; i < rows.length; i++) {
                float base = y + (46 + 40 * i) * k;
                c.drawText(rows[i][0], x, base, cellLabel);
                boolean waits = soon && i > 0;
                c.drawText(metric(a, rows[i][1], waits && current == a), colA, base, cellValue);
                c.drawText(metric(b, rows[i][1], waits && current == b), colB, base, cellValue);
            }
            return y + (46 + 40 * rows.length) * k;
        }

        private void drawNotices(Canvas c, float y) {
            float x = LIST_X * k + 30 * k;
            c.drawText(Ui.tr("NOTICES"), x, y, header);
            JSONArray notices = state.optJSONArray("notices");
            int shown = 0;
            for (int i = 0; notices != null && i < notices.length() && shown < 2; i++) {
                JSONObject o = notices.optJSONObject(i);
                if (o == null) continue;
                String line = ago(o.optLong("at")) + " · " + o.optString("text").replace("winstonpub TV", "WPTV");
                c.drawText(TextUtils.ellipsize(line, notice, 790 * k, TextUtils.TruncateAt.END).toString(), x, y + (42 + 38 * shown) * k, notice);
                shown++;
            }
            if (shown == 0) c.drawText(Ui.tr("None yet."), x, y + 42 * k, notice);
        }

        /** Home screen choice: WPTV or the original, with a check on the one in use. */
        private void drawChoice(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(Ui.tr("Home Screen"), LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            // Fire TV keeps Amazon's screensaver, and its switch measures nothing.
            String free = Capabilities.screensaver(getContext()) && !HomeMode.AMAZON ? Ui.tr("No ads, with the new screensaver") : Ui.tr("No ads");
            String[][] options = {{"WPTV", free},
                    {Ui.tr("Original"), Ui.tr("The TV's factory home screen")}};
            int current = !freeActive() ? 1 : homeTaken ? -1 : 0;   // neither: Home opens a launcher they installed
            for (int i = 0; i < 2; i++) {
                float y = (LIST_TOP + 20 + i * (CHOICE_H + ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + CHOICE_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                rowSub.setColor(blend(0x8CFFFFFF, 0x99DAFFF8, f));
                c.drawText(options[i][0], rowRect.left + 30 * k, rowRect.top + 44 * k, rowLabel);
                c.drawText(options[i][1], rowRect.left + 30 * k, rowRect.top + 80 * k, rowSub);
                if (i == current) {
                    float cw = Symbols.width(getContext(), "check", 26 * k);
                    Symbols.draw(getContext(), c, "check", rowRect.right - 30 * k - cw / 2, rowRect.centerY(), 26 * k, blend(0xFFFFFFFF, INK, f));
                }
            }
            float hy = (LIST_TOP + 20 + 2 * (CHOICE_H + ROW_GAP) + 40) * k;
            if (!HomeMode.AMAZON) {
                Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
                c.drawText(Ui.tr("Switching takes a few seconds; the screen blinks while it measures."), LIST_X * k + 30 * k, hy, hint);
            } else if (freeActive() && !fireService) {
                // Fire TV: WPTV mode is only complete with the accessibility service, turned on by hand where the
                // switch has no ADB. Said here, where the choice is made, not only in the notice after the switch.
                String text = Ui.tr("WPTV is on. Turn on WPTV in Settings > Accessibility, so the Home button brings it back.");
                int width = Math.round((LIST_R - LIST_X - 60) * k);
                if (fireLayout == null || !text.equals(fireShown) || fireLayout.getWidth() != width) {
                    fireShown = text;
                    fireLayout = StaticLayout.Builder.obtain(text, 0, text.length(), new TextPaint(warn), width).build();
                }
                c.save();
                c.translate(LIST_X * k + 30 * k, hy - fireLayout.getLineBaseline(0));
                fireLayout.draw(c);
                c.restore();
            }
        }

        private static int blend(int a, int b, float f) {
            int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
            int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return (Math.round(aa + (ba - aa) * f) << 24) | (Math.round(ar + (br - ar) * f) << 16)
                    | (Math.round(ag + (bg - ag) * f) << 8) | Math.round(ab + (bb - ab) * f);
        }

        private static String metric(JSONObject m, String key, boolean soon) {
            if (m == null || !m.has(key)) return soon ? "…" : "—";
            long v = m.optLong(key);
            if (key.equals("homeMs")) return Ui.trf("{n} ms", "n", v);
            if (key.equals("memAvailableMB") && v >= 1024) return Ui.trf("{n} GB", "n", String.format(Ui.locale(), "%.2f", v / 1024.0));
            return Ui.trf("{n} MB", "n", v);
        }

        private static String ago(long at) {
            long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60_000);
            if (minutes < 1) return Ui.tr("now");
            if (minutes < 60) return Ui.trf("{n} min ago", "n", minutes);
            if (minutes < 48 * 60) return Ui.trf("{n} h ago", "n", minutes / 60);
            return Ui.plural("plural|one:{n} day ago|other:{n} days ago", minutes / 1440);
        }

        private static String versionName(Context c) {
            try {
                return "WPTV " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                return "WPTV";
            }
        }

        /** A mouse (or a touch screen) clicks a row; the wheel and hover work too. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touchX = e.getX();
                    touchY = e.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (Math.hypot(e.getX() - touchX, e.getY() - touchY) < 24 * k) {
                        int row = rowAt(e.getX(), e.getY());
                        if (row >= 0) {
                            focus = row - pickScroll;
                            activate();
                            whyRows = null;   // as after OK
                            invalidate();
                            spoken.focusMoved();
                        }
                    }
                    return true;
                default:
                    return true;
            }
        }

        /** The row the pointer was last over (screen * 1000 + row, -1: none): only a new one moves the focus. */
        private int hoveredRow = -1;

        /** As on the home screen: the focus moves when the pointer comes onto another row, not at every nudge. */
        @Override public boolean onHoverEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_HOVER_MOVE) {
                int row = rowAt(e.getX(), e.getY()), at = row - pickScroll, code = row < 0 ? -1 : screen * 1000 + row;
                boolean entered = code != hoveredRow;
                hoveredRow = code;
                if (entered && row >= 0 && at != focus) {
                    focus = at;
                    invalidate();
                    spoken.focusMoved();
                }
            }
            return true;
        }

        @Override public boolean onGenericMotionEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (v != 0) {
                    wheel(v < 0 ? 1 : -1);
                    return true;
                }
            }
            return super.onGenericMotionEvent(e);
        }

        /** The row under the pointer, counted from the list's first row (pickScroll's offset included). */
        private int rowAt(float x, float y) {
            x -= burnX;   // the rows are drawn that far from their resting places (BurnIn)
            y -= burnY;
            if (screen == MAIN) {
                for (int i=0;i<mainNames().length;i++) if (rowBox(i).contains(x,y)) return i;
                return -1;
            }
            if (x < LIST_X * k || x > LIST_R * k) return -1;
            for (int i = 0; i < rowCount(); i++) {
                RectF r = rowBox(i);
                if (!r.isEmpty() && r.contains(x, y)) return pickScroll + i;
            }
            return -1;
        }

        private void wheel(int dir) {
            if (scrolling()) {
                if (dir > 0 && pickScroll + rowCount() < listSize()) pickScroll++;
                else if (dir < 0 && pickScroll > 0) pickScroll--;
            } else if (dir > 0 && focus < rowCount() - 1) {
                focus++;
            } else if (dir < 0 && focus > 0) {
                focus--;
            }
            invalidate();
            spoken.focusMoved();
        }

        boolean onKey(KeyEvent e) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down && focus > 0) focus--;
                    else if (down && scrolling() && pickScroll > 0) pickScroll--;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down && focus < rowCount() - 1) focus++;
                    else if (down && scrolling() && pickScroll + rowCount() < listSize()) pickScroll++;
                    invalidate();
                    spoken.focusMoved();
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (down && screen == SHELF_EDIT) {
                        moveShelfApp(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                        spoken.focusMoved();   // TalkBack reads the new value or place
                    }
                    whyRows = null;   // a value or the rows' order changed: what each row needs may have too
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (down) {
                        if (e.getRepeatCount() == 0) okDown = true;
                    } else {
                        if (okDown && !e.isCanceled() && spoken.keyClick()) {
                            activate();
                            whyRows = null;   // the same after OK
                        }
                        okDown = false;
                    }
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (screen == MAIN) return false;   // leaves the settings
                    if (down) {
                        if (e.getRepeatCount() == 0) backDown = true;
                    } else {
                        if (backDown && !e.isCanceled()) {
                            if (screen == PICKER && pickFor == OPTION) {
                                returnOption();
                            } else if ((screen == WEATHER_SETTINGS || screen == CURRENCY_SETTINGS) && activity.getIntent().hasExtra("widgetPage")) {
                                activity.finish();
                            } else if (screen == WEATHER_SETTINGS || screen == CURRENCY_SETTINGS) {
                                page(HOME_GROUPS, screen == WEATHER_SETTINGS ? 1 : 2);
                            } else if (screen == WEATHER_HUB) {
                                page(HOME_GROUPS, 1);
                            } else if (screen == PANEL_SETTINGS) {
                                page(HOME_SETTINGS, Math.max(0, shownRow(DARK_UNTIL_ROW)));
                            } else if (screen == HOME_SETTINGS) {
                                page(HOME_GROUPS, homeGroup);
                            } else if (screen == LAUNCHER_SETTINGS || screen == TV_SETTINGS) {
                                page(MAIN, screen == LAUNCHER_SETTINGS ? 0 : 3);
                            } else if (screen == SAVER_CONTENT) {
                                page(SAVER_SETTINGS, 3);
                            } else if (screen == HOME_CHOICE) {
                                page(LAUNCHER_SETTINGS, 0);
                            } else if (screen == HOME_GROUPS || screen == SAVER_SETTINGS) {
                                page(HOME_HUB, screen == SAVER_SETTINGS ? 1 : 0);
                            } else if (screen == PICKER && pickFor == PICK_ALBUM) {
                                openPhotoSources();
                            } else if (screen == PICKER && pickFor == PICK_PHOTOS) {
                                showSettingsRow(shownRow(PHOTOS_ROW));
                            } else if (screen == PICKER && pickFor <= PICK_SLEEP) {
                                focus = powerFocus(pickFor == PICK_SLEEP ? P_SLEEP : P_WHERE);
                                pickScroll = 0;   // the picker's scroll isn't this short list's
                                screen = POWER;
                            } else if (screen == PICKER && (pickFor == PICK_CITY || pickFor == PICK_LANGUAGE)) {
                                if (pickFor == PICK_CITY && weatherCityPicker) { weatherCityPicker = false; page(WEATHER_SETTINGS, 0); }
                                else showSettingsRow(pickFor == PICK_CITY ? shownRow(CITY_ROW) : 0);
                            } else if (screen == PICKER) {
                                focus = pickFor - 1;
                                screen = REMOTE_KEYS;
                            } else if (screen == TMDB_KEY) {
                                closeKeyScreen();
                            } else if (screen == PICKS) {
                                showSettingsRow(shownRow(PICKS_ROW));
                            } else if (screen == PICK_FROM) {
                                countServicesOff();
                                pickScroll = 0;   // the Picks screen has a few rows
                                focus = 1;
                                screen = PICKS;
                            } else if (screen == WATCH_APPS) {
                                showSettingsRow(shownRow(WATCH_ROW));
                            } else if (screen == SHELF_EDIT && editingInputs) {
                                page(TV_SETTINGS,1);
                            } else if (screen == SHELF_EDIT && (homeGroup==5 || homeGroup==6)) {
                                page(HOME_GROUPS,homeGroup);
                            } else {
                                focus = screen == SHELF_EDIT
                                        ? (editingTop ? 2 : editingInputs ? 3 : 1)
                                        : screen == REMOTE_KEYS ? 2 : screen == HOME_HUB ? 1 : 0;
                                screen = MAIN;
                            }
                        }
                        backDown = false;
                    }
                    invalidate();
                    spoken.focusMoved();
                    return true;
                default:
                    return false;
            }
        }

        // MARK: - Home Settings and Remote Buttons

        private static final String[] UNITS = {"auto", "C", "F"}, THEMES = {"auto", "light", "dark"},
                CLOCKS = {"auto", "24", "12"};
        /** Home Settings: language, temperature, theme, its two times (only with the Schedule theme), background blur,
         *  clock, my photos, sounds, top of the screen, picks, Continue Watching's apps, watch from the screensaver,
         *  Android apps, folders in All Apps, status icons, Bluetooth audio, Recent Apps, at power-on, Live TV button,
         *  burn-in protection, weather, city, forecast, now playing, Home Assistant (only on builds with its address),
         *  quotes, one row per coin, then the small clock, export and import settings, the TMDB and Watchmode keys and
         *  updates (the last row). These are the full list's numbers: `full` and `shownRow` convert from and to the
         *  rows on screen. */
        private static final int DARK_FROM_ROW = 3, DARK_UNTIL_ROW = 4, BLUR_ROW = 5, CLOCK_ROW = 6, PHOTOS_ROW = 7,
                SOUNDS_ROW = 8, TOP_ROW = 9, PICKS_ROW = 10, WATCH_ROW = 11, SAVER_ROW = 12, ANDROID_APPS_ROW = 13,
                FOLDERS_ROW = 14, STATUS_ICONS_ROW = 15, BLUETOOTH_ROW = 16, RECENTS_ROW = 17, POWER_ON_ROW = 18,
                LIVE_BUTTON_ROW = 19, BURN_IN_ROW = 20, WEATHER_ROW = 21, CITY_ROW = 22, FORECAST_ROW = 23, PLAYING_ROW = 24,
                HOME_ROW = Config.HOME_ASSISTANT ? 25 : -1, QUOTES_ROW = Config.HOME_ASSISTANT ? 26 : 25, COIN_ROWS = QUOTES_ROW + 1;
        /** No "home" on Xiaomi TVs: their remote sends one Home press as a burst of presses (HomeView.BURST_MS). */
        private static final String[] RECENTS = new String[] {"off", "twice"};
        /** Home Settings rows on screen at once (what fits above the hints at 1080p); a longer list scrolls. */
        private static final int SETTINGS_VISIBLE = 10;

        /** The Dollar row is there when the Dollar card can show; HomeData reads that from its cache when it's built. */
        private boolean dollar() {
            HomeData.get(getContext());
            return false;
        }

        /** Home Settings got shorter under the focus (the Dollar row went): the scroll and the focus stay inside the list. */
        private void clampHomeScroll() {
            if (screen != HOME_SETTINGS) return;
            int rows = settingLabels().length;
            int maxScroll = Math.max(0, rows - SETTINGS_VISIBLE);
            if (pickScroll > maxScroll) pickScroll = maxScroll;
            int visible = Math.min(SETTINGS_VISIBLE, rows);
            if (focus >= visible) focus = Math.max(0, visible - 1);
        }

        // Keep the full row numbers used by the settings handlers, and omit fixed settings from the list.
        private static boolean visibleFull(int row) {
            int last = COIN_ROWS + 8;
            return row != 0 && row != 1 && row != 2 && row != CLOCK_ROW && row != TOP_ROW && row != COIN_ROWS + 3
                    && row != last - 2 && row != last - 1
                    ;
        }
        // Logical order of the home settings. Row IDs remain stable for the handlers.
        private static int[] orderedRows() {
            return new int[] {HOME_LAYOUT, COIN_ROWS + 9, COIN_ROWS + 12, COIN_ROWS + 10, DARK_FROM_ROW, DARK_UNTIL_ROW, BLUR_ROW, PHOTOS_ROW,
                    WEATHER_ROW, CITY_ROW, FORECAST_ROW, QUOTES_ROW, COIN_ROWS, COIN_ROWS + 1, COIN_ROWS + 2,
                    PICKS_ROW, WATCH_ROW, SAVER_ROW, PLAYING_ROW,
                    ANDROID_APPS_ROW, FOLDERS_ROW, RECENTS_ROW, STATUS_ICONS_ROW, BLUETOOTH_ROW,
                    POWER_ON_ROW, LIVE_BUTTON_ROW, BURN_IN_ROW, SOUNDS_ROW, HOME_ROW,
                    COIN_ROWS + 4, COIN_ROWS + 5, COIN_ROWS + 8};
        }
        private static final String[] GROUPS = {"Оформление", "Погода", "Виджеты", "Контент", "Приложения и управление",
                "Верхние кнопки", "Избранные приложения"};
        private static final String[] HUB = {"Настройки главного экрана", "Настройки заставки"};
        private static final String[] LAUNCHER_OPTIONS = {"Выбор главного экрана","Отключённый контент","Разрешения WPTV","Клавиатура WPTV",
                "Компаньон","Проверить обновления","Экспорт настроек","Импорт настроек"};
        private static final String[] TV_OPTIONS = {"Настройки Android TV","Входы телевизора"};

        private static final String[] HOME_BACKGROUNDS = {"Обои Wallhaven","Слайд-шоу","Своя фотография"};
        private static final int[] HOME_BG_MODES = {3,0,2};
        private int homeBackgroundIndex() { return homeBackgroundMode()==2 ? 2 : homeBackgroundMode()==3 ? 0 : 1; }
        private static final String[] BACKGROUNDS = {"Слайд-шоу", "Градиент", "Своя фотография", "Обои Wallhaven"};
        private String saverBackgroundLabel() { return BACKGROUNDS[Math.max(0, Math.min(2, Prefs.saverBackground()))]; }
        private int homeBackgroundMode() {
            if (Prefs.homeWallhaven() && Prefs.homeBackgroundMode()==2) return 3;
            if (Prefs.homeBackgroundMode() >= 0) return Prefs.homeBackgroundMode();
            if (Photos.homeOff(getContext())) return 1;
            return Photos.homePhoto(getContext()) != null ? 2 : 0;
        }
        private void chooseBackground(boolean saver, int mode) {
            Context c = getContext();
            if (mode == 3) {
                activity.startActivity(new Intent(activity, WallhavenActivity.class).putExtra("target",saver?"saver":"home"));
            } else if (mode == 2) {
                activity.startActivity(new Intent(activity, PhotosActivity.class).putExtra("selectBackground", saver ? "saver" : "home"));
            } else if (saver) Prefs.setSaverBackground(mode, "");
            else {
                Prefs.setHomeBackgroundMode(mode);
                Photos.setHomePhoto(c, null);
                Photos.setHomeOff(c, mode == 1);
                Prefs.setPhoneWallpaper(mode == 0);
            }
            invalidate();
        }
        private static final String[] WIDTH_STYLES = {"По размеру приложений","Во всю ширину"};
        private static final int HOME_LAYOUT = COIN_ROWS + 13;
        private static final String[] HOME_LAYOUTS = {"Исходный", "Cinema"};
        private static final String[] PANEL_STYLES = {"Жидкое стекло", "Матовое стекло", "Сплошная", "Акцентная рамка", "Двойная рамка"};
        private static final String[] SELECTION_STYLES = {"Увеличение","Свечение","Яркий контур","Двойной контур","Линия"};
        private static final String[] RATING_SOURCES = {"Не показывать","Кинопоиск","Кинориум"};
        private static final int[] RATING_IDS = {0,1,4};
        private static int styleIndex(int[] ids, int value) {
            for (int i = 0; i < ids.length; i++) if (ids[i] == value) return i;
            return 0;
        }
        private static final String[] BLURS = {"Без размытия", "Слабое", "Среднее", "Сильное"};
        private static final String[] COLORS = {"Бирюзовый", "Фиолетовый", "Тёмно-фиолетовый", "Морская волна", "Синий", "Небесный", "Малиновый", "Розовый", "Янтарный", "Коралловый", "Индиго", "Оливковый"};
        private static final String[] INTERVALS = {"30 секунд", "1 минута", "2 минуты", "5 минут", "10 минут", "30 минут"};
        private List<Integer> orderedVisible() {
            int[][] groups = {{COIN_ROWS+9,COIN_ROWS+12,COIN_ROWS+10,DARK_FROM_ROW,BLUR_ROW,DARK_UNTIL_ROW,PHOTOS_ROW},
                {CITY_ROW,FORECAST_ROW},
                {},
                    {PICKS_ROW,COIN_ROWS+11,WATCH_ROW,HOME_ROW},
                {ANDROID_APPS_ROW,RECENTS_ROW,STATUS_ICONS_ROW,BLUETOOTH_ROW,POWER_ON_ROW,LIVE_BUTTON_ROW,BURN_IN_ROW,SOUNDS_ROW},
                {COIN_ROWS+4,COIN_ROWS+5,COIN_ROWS+8}};
            List<Integer> rows = new ArrayList<>();
            for (int id : groups[Math.max(0,Math.min(groups.length-1,homeGroup))]) if (id >= 0 && visibleFull(id)) rows.add(id);
            return rows;
        }
        private int full(int shown) {
            List<Integer> rows = orderedVisible();
            return shown >= 0 && shown < rows.size() ? rows.get(shown) : -1;
        }
        private int shownRow(int full) { return orderedVisible().indexOf(full); }
        private String[] shown(String[] all) {
            String[] byId = new String[HOME_LAYOUT + 1];
            for (int i = 0; i < all.length; i++) {
                int row = i;
                if (row < byId.length) byId[row] = all[i];
            }
            List<String> out = new ArrayList<>();
            for (int row : orderedVisible()) out.add(byId[row] == null ? "" : byId[row]);
            return out.toArray(new String[0]);
        }
        private static String settingGroup(int row) {
            if (row == HOME_LAYOUT || row == 2 || row == COIN_ROWS + 9 || row == COIN_ROWS + 12 || row == BLUR_ROW || row == COIN_ROWS + 3 || row == PHOTOS_ROW
                    || row == DARK_FROM_ROW || row == DARK_UNTIL_ROW) return Ui.tr("Appearance");
            if (row == WEATHER_ROW || row == CITY_ROW || row == FORECAST_ROW) return Ui.tr("Weather");
            if (row == TOP_ROW || row == PICKS_ROW || row == WATCH_ROW || row == SAVER_ROW || row == PLAYING_ROW) return Ui.tr("Home content");
            if (row == COIN_ROWS + 4 || row == COIN_ROWS + 5 || row == COIN_ROWS + 8) return Ui.tr("System");
            return Ui.tr("Device and navigation");
        }

        /** "7:00 PM" or "19:00", as the Clock row says. One fixed instant per time: Ui.time keeps a text for each. */
        private static String minutes(int m) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.clear();
            c.set(2000, 0, 1, m / 60, m % 60);
            return Ui.time(c.getTimeInMillis());
        }

        private String[] settingLabels() { return shown(allSettingLabels()); }

        private String[] allSettingLabels() {
            List<String> l = new ArrayList<>();
            l.add(Ui.tr("Language"));
            l.add(Ui.tr("Temperature"));
            l.add(Ui.tr("Theme"));
            l.add("Затемнение фона");
            l.add("Ширина панели избранного");
            l.add(Ui.tr("Background blur"));
            l.add(Ui.tr("Clock"));
            l.add("Фон главного экрана");
            l.add(Ui.tr("Navigation sounds"));
            l.add("");   // reserved row ID
            l.add(Ui.tr("Picks"));
            l.add(Ui.tr("Continue Watching apps"));
            l.add(Ui.tr("Watch from the screensaver"));
            l.add(Ui.tr("Android apps"));
            l.add(Ui.tr("Folders in All Apps"));
            l.add(Ui.tr("Status icons"));   // before the weather widget: City and Forecast are the widget's
            l.add(Ui.tr("Bluetooth audio"));
            l.add(Ui.tr("Recent Apps"));
            l.add(Ui.tr("At power-on"));
            l.add(Ui.tr("Live TV button"));
            l.add(Ui.tr("Burn-in protection"));
            l.add("");
            l.add(Ui.tr("City"));
            l.add(Ui.tr("Forecast"));
            l.add(Ui.tr("Now Playing widget"));
            if (HOME_ROW >= 0) l.add("Home Assistant");
            l.add("");l.add("");l.add("");l.add("");
            l.add("");   // reserved row ID
            l.add(Ui.tr("Export settings"));
            l.add(Ui.tr("Import settings"));
            l.add(Ui.tr("TMDB key"));
            l.add(Ui.tr("Watchmode key"));
            l.add("Проверить обновления WPTV");
            l.add(Ui.tr("Accent color"));
            l.add("Стиль выделения");
            l.add("Источник рейтинга");
            l.add("Стили блоков");
            l.add("Вид главного экрана");
            return l.toArray(new String[0]);
        }

        /** The Updates row: the last one, after the coins and the keys. */
        private int updatesRow() {
            return shownRow(COIN_ROWS + 8);
        }

        private int keyRow() { return -1; }

        /** The two Backup rows, just before the keys: OK writes or reads winstonpubtv-settings.json. */
        private int exportRow() { return shownRow(COIN_ROWS + 4); }

        private int importRow() { return shownRow(COIN_ROWS + 5); }

        private int watchmodeRow() { return -1; }

        /** A key's row: "Not set", or the key's last 4 characters (all that's ever shown of it). */
        private static String keyValue(String key) {
            return key.length() < 4 ? Ui.tr("Not set") : "•••• " + key.substring(key.length() - 4);
        }

        private String[] picksLabels() {
            return Trakt.available() ? new String[] {Ui.tr("Picks per tab"), Ui.tr("Picks from"), "Trakt", "Кинориум"}
                    : new String[] {Ui.tr("Picks per tab"), Ui.tr("Picks from"), "Кинориум"};
        }

        private String[] picksValues() {
            String from = someServicesOff ? Ui.tr("services|Some") : Ui.tr("services|All");
            String kinorium = Prefs.kinoriumNick().isEmpty() ? "Подключить ›" : Prefs.kinoriumNick() + " ›";
            return Trakt.available() ? new String[] {String.valueOf(Prefs.cards()), from, traktValue(), kinorium}
                    : new String[] {String.valueOf(Prefs.cards()), from, kinorium};
        }

        private int kinoriumRow() { return Trakt.available() ? 3 : 2; }

        private void connectKinorium() {
            EditText field = new EditText(activity);
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_NUMBER);
            field.setHint("ID профиля");
            field.setText(Prefs.kinoriumNick());
            String current = Prefs.kinoriumNick().isEmpty() ? "" : "\n\n" + KinoriumPicks.status(getContext());
            WptvDialog d=new WptvDialog(activity,"Кинориум",
                    "Введите числовой ID профиля Кинориума. WPTV загрузит открытые списки и достижения."+current);
            d.input(field);
            d.button("Подключить",()->{
                String nick=field.getText().toString().trim();
                if(!nick.matches("[1-9][0-9]{0,17}")) {
                    Toast.makeText(getContext(),"Введите числовой ID профиля",Toast.LENGTH_LONG).show();return;
                }
                Prefs.setKinoriumNick(nick);Recs.get(getContext()).retryKinorium();invalidate();
            });
            if(!Prefs.kinoriumNick().isEmpty()) {
                d.button("Проверка сайта",()->activity.startActivity(new Intent(activity,KinoriumBrowserActivity.class)));
                d.button("Отключить",()->{Prefs.setKinoriumNick("");Recs.get(getContext()).refreshIfStale();invalidate();});
            } else d.button("Отмена",null);
            d.show();
        }

        /** The Trakt row on the Picks screen (the last one), only with a Trakt API app in config.properties; else -1. */
        private static int traktRow() {
            return Trakt.available() ? 2 : -1;
        }

        private String traktValue() {
            Context c = getContext();
            String code = Trakt.code();
            if (code != null) return Ui.trf("{url}, code {code}", "url", Trakt.url(), "code", code);
            if (Trakt.busy()) return Ui.tr("Connecting…");
            if (Trakt.signedIn(c)) return Trakt.user(c).isEmpty() ? Ui.tr("Signed in") : Trakt.user(c);
            return Trakt.message().isEmpty() ? Ui.tr("Sign in") : Trakt.message();
        }

        /** OK on the Trakt row: shows a code to sign in with, or asks before signing out. */
        private void traktOk() {
            Context c = getContext();
            if (!Trakt.signedIn(c)) {
                // TalkBack reads the row again at each step: the code as it appears, then signed in (or why not).
                Trakt.signIn(c, () -> handler.post(() -> {
                    invalidate();
                    spoken.focusMoved();
                }));
                return;
            }
            String user = Trakt.user(c).isEmpty() ? "Trakt" : Trakt.user(c);
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Trakt")
                    .setMessage(Ui.trf("Sign out of {name}? The picks go back to TMDB's alone.", "name", user))
                    .setPositiveButton(Ui.tr("Sign out"), (d, which) -> { Trakt.signOut(c); invalidate(); })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
        }

        private String[] settingValues() {
            String[] v = new String[allSettingLabels().length];
            String lang = Prefs.language();
            v[0] = lang.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(lang);
            String unit = Prefs.temperature();
            v[1] = unit.equals("C") ? "°C" : unit.equals("F") ? "°F" : Ui.tr("unit|Automatic");
            String theme = Prefs.theme();
            v[2] = theme.equals("light") ? Ui.tr("Light") : theme.equals("dark") ? Ui.tr("Dark")
                    : Ui.tr("Automatic");
            v[DARK_FROM_ROW] = Prefs.intensity() + "%";
            v[DARK_UNTIL_ROW] = Prefs.panelFullWidth()?"Во всю ширину":"По размеру приложений";
            int blur = Prefs.blur();
            v[BLUR_ROW] = BLURS[blur];
            int photos = Photos.files(getContext()).size();
            v[PHOTOS_ROW] = HOME_BACKGROUNDS[homeBackgroundIndex()];
            if (ImmichPhotos.configured(getContext())) v[PHOTOS_ROW] = immichPhotosValue(photos);
            String clock = Prefs.clockFormat();
            v[CLOCK_ROW] = clock.equals("24") ? Ui.tr("24 hours") : clock.equals("12") ? Ui.tr("12 hours") : Ui.tr("Automatic");
            v[SOUNDS_ROW] = onOff(Prefs.sounds());
            v[PICKS_ROW] = "›";   // opens its own screen: Picks per tab and Picks from
            v[SAVER_ROW] = onOff(Prefs.saverWatch());
            v[WATCH_ROW] = watchCount();
            String rec = Prefs.recents();
            v[RECENTS_ROW] = rec.equals("twice") ? "По двойному нажатию Домой" : rec.equals("home") ? Ui.tr("recents|Drawer and Home twice") : rec.equals("drawer") ? Ui.tr("recents|In the drawer") : Ui.tr("Off");
            String power = Prefs.powerOn();
            v[POWER_ON_ROW] = power.equals("home") ? Ui.tr("power|Home screen") : power.equals("live") ? liveButtonValue() : Ui.tr("TV's choice");
            v[LIVE_BUTTON_ROW] = liveButtonValue();
            v[ANDROID_APPS_ROW] = onOff(Prefs.androidApps());
            v[FOLDERS_ROW] = onOff(Prefs.appFolders());
            v[STATUS_ICONS_ROW] = onOff(Prefs.statusIcons());
            v[BURN_IN_ROW] = onOff(Prefs.burnIn());
            v[BLUETOOTH_ROW] = onOff(Prefs.bluetoothAudio());
            v[CITY_ROW] = !cityStatus.isEmpty() ? cityStatus : Prefs.city().isEmpty() ? "—" : Prefs.city();
            v[FORECAST_ROW] = Prefs.forecast().equals("days") ? Ui.tr("Next days") : Ui.tr("Next hours");
            v[PLAYING_ROW] = onOff(Prefs.nowPlaying());
            if (HOME_ROW >= 0) v[HOME_ROW] = onOff(HomeAssistant.on(getContext()));
            v[COIN_ROWS+4] = "›";
            v[COIN_ROWS+5] = "›";
            v[COIN_ROWS + 6] = keyValue(Recs.key());
            v[COIN_ROWS + 7] = keyValue(Recs.watchmodeKey());
            v[COIN_ROWS + 8] = updatesValue();
            
            v[COIN_ROWS + 9] = COLORS[Prefs.accent()];
            v[COIN_ROWS + 10] = SELECTION_STYLES[styleIndex(Prefs.SELECTION_IDS, Prefs.selectionStyle())];
            v[COIN_ROWS + 11] = Prefs.ratingSource()==5 ? "TVmaze" : RATING_SOURCES[Prefs.ratingSource()==4 ? 2 : Prefs.ratingSource()==1 ? 1 : 0];
            v[COIN_ROWS + 12] = PANEL_STYLES[styleIndex(Prefs.PANEL_IDS,Prefs.panelStyle())];
            List<String> visible = new ArrayList<>();
            for (int i : orderedVisible()) visible.add(v[i] == null ? "" : v[i]);
            return visible.toArray(new String[0]);
        }

        /**
         * The Live TV button's row: Live TV, or the input it opens under its name. Naming it asks the TV for its inputs,
         * and the list is drawn at every frame while the focus moves: read again only when a setting changed or the
         * screen came back.
         */
        private String liveButtonValue() {
            if (liveButtonText == null || liveButtonAt != Prefs.version) {
                HomeApps.Item box = HomeApps.liveButtonInput(getContext());
                liveButtonText = box != null ? box.label : Ui.tr("Live TV");
                liveButtonAt = Prefs.version;
            }
            return liveButtonText;
        }

        /** "auto", then English and every language with a catalogue. */
        private static String[] languageChoices() {
            String[] all = Ui.languages();
            String[] v = new String[all.length + 1];
            v[0] = "auto";
            System.arraycopy(all, 0, v, 1, all.length);
            return v;
        }

        /**
         * What the focused screen's row `i` needs from the TV (Capabilities.NEED_…), or null. A new option that needs
         * something adds its line here; drawing, keys and TalkBack then treat it as unavailable where the TV lacks it.
         */
        private String need(int i) {
            switch (screen) {
                case MAIN: return null;
                case LAUNCHER_SETTINGS: return i == 0 ? Capabilities.NEED_SWITCH : null;
                case TV_SETTINGS: return i == 1 ? Capabilities.NEED_INPUTS : null;
                case HOME_HUB: return null;
                case SAVER_SETTINGS: return null;
                case HOME_SETTINGS:
                    return full(pickScroll + i) == PLAYING_ROW ? Capabilities.NEED_LISTENER
                            : full(pickScroll + i) == HOME_ROW ? Capabilities.NEED_HOME_ASSISTANT
                            : full(pickScroll + i) == BLUETOOTH_ROW ? Capabilities.NEED_BLUETOOTH
                            : full(pickScroll + i) == POWER_ON_ROW ? Capabilities.NEED_LIVE_BUTTON
                            : full(pickScroll + i) == LIVE_BUTTON_ROW ? Capabilities.NEED_HDMI
                            : full(pickScroll + i) == SAVER_ROW ? Capabilities.NEED_SCREENSAVER : null;
                case POWER: {
                    int id = powerRows()[i];
                    return id == P_WHERE ? Capabilities.NEED_OVERLAY : null;
                }
                case SHELF_EDIT: {   // only to add it: one already among the buttons can still move or go
                    String key = shelfRows.get(pickScroll + i)[0];
                    if (editingInputs || !editingTop || shelfOrder.contains(key)) return null;
                    return HomeApps.TOP_LIVE.equals(key) ? Capabilities.NEED_LIVE_BUTTON
                            : HomeApps.TOP_STORE.equals(key) ? Capabilities.NEED_APP_STORE
                            : HomeApps.TOP_BLUETOOTH.equals(key) ? Capabilities.NEED_BLUETOOTH_SCREEN : null;
                }
                default:
                    return null;
            }
        }

        /** The CVTE sources arrived (#577): forget what the rows were judged by, so this frame sees them. */
        void sourcesArrived() {
            whyRows = null;
            liveButtonText = null;
            postInvalidate();
        }

        /** Why row `i` can't be used here, for the person to read; null where it works. */
        private String unavailable(int i) {
            int n = rowCount();
            if (i < 0 || i >= n) return null;
            boolean d = screen == HOME_SETTINGS && dollar();
            if (whyRows == null || whyRows.length != n || whyScreen != screen || whyScroll != pickScroll || whyDollar != d) {
                whyRows = new String[n];
                whyScreen = screen;
                whyScroll = pickScroll;
                whyDollar = d;
                for (int r = 0; r < n; r++) {
                    String need = need(r);
                    whyRows[r] = need == null ? null : Capabilities.missing(getContext(), need);
                }
            }
            return whyRows[i];
        }

        /** OK on Export settings: writes the file and says where it is. */
        private void exportSettings() {
            Context c = getContext().getApplicationContext();
            new Thread(() -> {   // the file is synced to the flash, which can take a moment on a slow TV
                int n = Backup.export(c);
                handler.post(() -> say(n < 0 ? Ui.tr("Couldn't save the settings.")
                        : Ui.trf("Saved {n} settings. Take the file with tools/settings.py.", "n", n)));
            }, "export-settings").start();
        }

        /** OK on Import settings: asks first, since it changes what the screens show right now. */
        private void askImport() {
            File f = Backup.file(getContext());
            if (!f.isFile()) {
                say(Ui.tr("There is no settings file. Export first, or send one with tools/settings.py."));
                return;
            }
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Ui.tr("Import settings"))
                    .setMessage(Ui.tr("Replace your choices with the ones in the settings file? Keys and photos stay as they are."))
                    .setPositiveButton(Ui.tr("Import"), (d, which) -> importSettings())
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // one stray OK keeps what is there
        }

        /** The file is read on a worker thread; its choices are applied here, followed by what each row does after a change. */
        private void importSettings() {
            Context c = getContext().getApplicationContext();
            new Thread(() -> {
                JSONObject file = Backup.read(Backup.file(c));
                handler.post(() -> {
                    boolean icons = Prefs.statusIcons(), recent = Prefs.shelfRecent();
                    int n = Backup.apply(c, file);
                    if (n >= 0) {
                        HomeData.get(c).settingsChanged();
                        SleepOverlay.update(c);   // the pill's place, glass and language
                        if (Prefs.statusIcons() && !icons) requestBluetooth();
                        if (recent && !Prefs.shelfRecent()) Recent.clear(c);   // back to "My order": the list goes, as from its row
                        if (Prefs.topContent().equals(Prefs.TOP_CONTINUE) && !WatchNext.allowed(c)) {
                            HomeMode.requestWatchGrant(c);
                            handler.postDelayed(() -> {
                                if (running && !WatchNext.allowed(c)) activity.requestPermissions(new String[] {WatchNext.PERMISSION}, 1);
                            }, 10_000);
                        }
                        whyRows = null;   // the Quotes widget may have changed, and the language
                    }
                    say(n < 0 ? Ui.tr("That isn't a WPTV settings file.") : Ui.trf("Restored {n} settings.", "n", n));
                    invalidate();
                    spoken.focusMoved();
                });
            }, "import-settings").start();
        }

        private void say(String text) {
            if (whyToast != null) whyToast.cancel();
            whyToast = Toast.makeText(getContext(), text, Toast.LENGTH_LONG);
            whyToast.show();
        }

        /** OK on an unavailable row: a toast says why; false if it isn't unavailable. */
        private boolean tellWhy() {
            String why = unavailable(focus);
            if (whyToast != null) whyToast.cancel();
            whyToast = why == null ? null : Toast.makeText(getContext(), why, Toast.LENGTH_LONG);
            if (whyToast != null) whyToast.show();
            return why != null;
        }

        /**
         * Sleep Timer's rows, by what they set: the timer, whether it shows on screen and (where it shows over other
         * apps) where. Values are picked from lists (OK), as on the TV's own settings; ← → step them.
         */
        private static final int P_SLEEP = 0, P_SHOW = 1, P_WHERE = 2;

        private int[] powerRows() {
            return Prefs.sleepShown() ? new int[] {P_SLEEP, P_SHOW, P_WHERE} : new int[] {P_SLEEP, P_SHOW};
        }

        private int powerRow() {
            int[] rows = powerRows();
            return rows[Math.min(focus, rows.length - 1)];
        }

        private int powerFocus(int id) {
            int[] rows = powerRows();
            for (int i = 0; i < rows.length; i++) if (rows[i] == id) return i;
            return 0;
        }

        private String[] powerLabels() {
            int[] rows = powerRows();
            String[] out = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                switch (rows[i]) {
                    case P_SLEEP: out[i] = Ui.tr("Sleep Timer"); break;
                    case P_SHOW: out[i] = Ui.tr("Show Time Left"); break;
                    default: out[i] = Ui.tr("Position");
                }
            }
            return out;
        }

        private String[] powerValues() {
            int[] rows = powerRows();
            String[] out = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                switch (rows[i]) {
                    case P_SLEEP: out[i] = sleepLeft == 0 ? Ui.tr("Off") : Ui.trf("{time} left", "time", SleepTimer.duration(sleepLeft)); break;
                    case P_SHOW: out[i] = onOff(Prefs.sleepShown()); break;
                    default: out[i] = SleepOverlay.placeName(Prefs.sleepPlace());
                }
            }
            return out;
        }

        /** OK on a Sleep Timer row: its list of choices, or (on a switch) the other value. */
        private void activatePower() {
            Context c = getContext();
            List<String[]> list = new ArrayList<>();
            switch (powerRow()) {
                case P_SLEEP:
                    list.add(new String[] {"0", Ui.tr("Off")});
                    for (int m : new int[] {5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240}) {
                        list.add(new String[] {String.valueOf(m), SleepTimer.duration(m)});
                    }
                    int left = SleepTimer.minutesLeft(c);
                    openChoices(PICK_SLEEP, list, String.valueOf(left));
                    return;
                case P_WHERE:
                    for (int i = 0; i < SleepOverlay.PLACES; i++) list.add(new String[] {String.valueOf(i), SleepOverlay.placeName(i)});
                    openChoices(PICK_PLACE, list, String.valueOf(Prefs.sleepPlace()));
                    return;
                default:
                    adjust(1);
            }
        }

        private void openChoices(int which, List<String[]> list, String now) {
            choices.clear();
            choices.addAll(list);
            choiceNow = now;
            openPicker(which);
        }

        /** OK in a Sleep Timer picker: applied, and back to its row. */
        private void pickPower() {
            Context c = getContext();
            String[] choice = choices.get(pickScroll + focus);
            int row = pickFor == PICK_SLEEP ? P_SLEEP : P_WHERE;
            if (pickFor == PICK_SLEEP) {
                SleepTimer.set(c, Integer.parseInt(choice[0]));
                sleepLeft = SleepTimer.minutesLeft(c);
            } else {
                Prefs.setSleepPlace(Integer.parseInt(choice[0]));
                SleepOverlay.update(c);
            }
            pickScroll = 0;
            screen = POWER;
            focus = powerFocus(row);
        }

        private static final String[] SAVER_CONTROLS = {"Фон заставки", "Смена моих фото", "Случайный порядок фото",
                "Размер часов", "Положение часов", "Показывать часы", "Показывать дату",
                "Показывать погоду", "Читаемость текста"};
        private static final int[] IDLE_SECONDS = {15, 30, 60, 120, 300, 600, 0};
        private static final String[] IDLE_LABELS = {"15 секунд", "30 секунд", "1 минута", "2 минуты", "5 минут", "10 минут", "Выключено"};
        private static String idleLabel(int seconds) {
            for (int i=0;i<IDLE_SECONDS.length;i++) if (IDLE_SECONDS[i] == seconds) return IDLE_LABELS[i];
            return "30 секунд";
        }

        private String[] listLabels() {
            if (screen == LAUNCHER_SETTINGS) return LAUNCHER_OPTIONS;
            if (screen == TV_SETTINGS) return TV_OPTIONS;
            if (screen == HOME_HUB) return HUB;
            if (screen == HOME_GROUPS) return GROUPS;
            if (screen == PANEL_SETTINGS) return new String[]{"Стиль выделения", "Ширина панели"};
            if (screen == SAVER_CONTENT) return SAVER_CONTROLS;
            if (screen == SAVER_SETTINGS) {
                SaverChoices savers=SaverChoices.discover(getContext());
                int selected=savers.selected(getContext());
                return new String[]{"Предпросмотр", "Запуск после бездействия", "Приложение заставки",
                        selected == 0 ? "Настройка заставки WPTV" : "Открыть " + savers.labels[selected]};
            }
            if (screen == WEATHER_HUB) return new String[]{"Погода"};
            if (screen == WEATHER_SETTINGS) return new String[]{"Город","Прогноз"};
            return screen == REMOTE_KEYS ? keyLabels() : screen == POWER ? powerLabels() : screen == PICKS ? picksLabels() : settingLabels();
        }

        private String[] listValues() {
            if (screen == LAUNCHER_SETTINGS) return new String[]{freeActive() ? "WPTV" : Ui.tr("Original"),"›","›","›","›","›","›","›"};
            if (screen == TV_SETTINGS) return new String[]{"›","›"};
            if (screen == HOME_HUB) return new String[]{"›","›"};
            if (screen == HOME_GROUPS) return new String[]{"›","›","›","›","›","›","›"};
            if (screen == PANEL_SETTINGS) return new String[]{
                    SELECTION_STYLES[styleIndex(Prefs.SELECTION_IDS, Prefs.selectionStyle())], Prefs.panelFullWidth()?"Во всю ширину":"По размеру приложений"};
            if (screen == SAVER_CONTENT) return new String[]{saverBackgroundLabel(),INTERVALS[intervalIndex()],
                    onOff(Photos.shuffled(getContext())),SIZES[Prefs.saverClockSize()],POSITIONS[Prefs.saverPosition()],
                    onOff(Prefs.saverClock()),onOff(Prefs.saverDate()),onOff(Prefs.saverWeather()),
                    READABILITY[Prefs.saverReadability()]};
            if (screen == SAVER_SETTINGS) {
                SaverChoices savers=SaverChoices.discover(getContext());
                return new String[]{"›",idleLabel(Prefs.saverIdleSeconds()),savers.labels[savers.selected(getContext())],"›"};
            }
            if (screen == WEATHER_HUB) return new String[]{"›"};
            if (screen == WEATHER_SETTINGS) return new String[]{Prefs.city(),Prefs.forecast().equals("days") ? "По дням" : "По часам"};
            return screen == REMOTE_KEYS ? keyValues() : screen == POWER ? powerValues() : screen == PICKS ? picksValues() : settingValues();
        }

        private static String onOff(boolean on) {
            return on ? Ui.tr("On") : Ui.tr("Off");
        }

        /** Android 12 and newer only let an app see Bluetooth connections with this permission. */
        private void requestBluetooth() {
            if (android.os.Build.VERSION.SDK_INT >= 31
                    && activity.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[] {"android.permission.BLUETOOTH_CONNECT"}, 1);
            }
        }

        private String[] keyLabels() {
            if (RemoteKeys.CHROMECAST_SABRINA) return new String[] {Ui.tr("YouTube button")};
            if (RemoteKeys.GOOGLE_STREAMER) return new String[] {Ui.tr("YouTube button"), Ui.tr("Netflix button"),
                    Ui.tr("Custom button") + " \u2605"};
            if (RemoteKeys.ONN) return new String[] {Ui.tr("YouTube button"), Ui.tr("Netflix button"),
                    Ui.tr("Disney+ button"), Ui.tr("Paramount+ button"), Ui.tr("Free TV button")};
            if (RemoteKeys.JVC_SKYWORTH) return new String[] {Ui.tr("Inputs"), Ui.tr("Settings button")};
            if (RemoteKeys.PHILIPS_GTV) return new String[] {Ui.tr("Settings button"), Ui.tr("All Apps button"), Ui.tr("TV Guide button"),
                    Ui.tr("Netflix button"), Ui.tr("YouTube button"), Ui.tr("Prime Video button")};
            if (RemoteKeys.HISENSE) return new String[] {Ui.tr("Prime Video button"), Ui.tr("YouTube button"),
                    Ui.tr("Disney+ button"), Ui.tr("All Apps button"), Ui.tr("Settings button"), Ui.tr("Profile button")};
            if (RemoteKeys.VESTEL) return new String[] {Ui.tr("Netflix button"), Ui.tr("YouTube button"),
                    Ui.tr("Prime Video button"), Ui.tr("Google Play button")};
            if (RemoteKeys.STEM_NETFLIX) return new String[] {Ui.tr("Netflix button")};
            if (RemoteKeys.KTC) return new String[] {Ui.tr("Tabii button")};
            if (RemoteKeys.XIAOMI_PATCHWALL_ONLY) return new String[] {Ui.tr("PatchWall button")};
            if (RemoteKeys.XIAOMI_AFKR0) return new String[] {Ui.tr("PatchWall button"), Ui.tr("Netflix button"),
                    Ui.tr("Prime Video button"), Ui.tr("YouTube button")};
            if (RemoteKeys.XIAOMI) return new String[] {Ui.tr("Mi button"), Ui.tr("YouTube button"), Ui.tr("PatchWall button"),
                    Ui.tr("Okko button"), Ui.tr("VK button"), Ui.tr("Rutube button"), Ui.tr("KION button"),
                    Ui.tr("Wink button"), Ui.tr("IVI button")};
            if (RemoteKeys.SONY) return new String[] {Ui.tr("BRAVIA CORE button"),
                    Ui.tr("Netflix button"), Ui.tr("Disney+ button"),
                    Ui.tr("Prime Video button"), Ui.tr("YouTube button"),
                    Ui.tr("Crunchyroll button"), Ui.tr("Google Play button"), Ui.tr("SonyLIV button"),
                    Ui.tr("Settings button")};
            return new String[] {Ui.tr("Netflix button"), Ui.tr("YouTube button"),
                    Ui.tr("Prime Video button"), Ui.tr("TCL Channel button"), Ui.tr("Settings button")};
        }

        private String[] keyValues() {
            String[] v = new String[Prefs.KEYS.length];
            for (int i = 0; i < v.length; i++) {
                int at = appPkgs.indexOf(Prefs.keyApp(Prefs.KEYS[i]));
                v[i] = at >= 0 ? appLabels.get(at) : Ui.tr("Not installed");
            }
            return v;
        }

        /** Installed TV apps, by name, after "Nothing": what a remote button can open. */
        private void loadApps() {
            List<String[]> found = new ArrayList<>();
            for (String[] app : HomeApps.launchable(getContext())) {
                if (!app[0].equals(getContext().getPackageName())) found.add(app);
            }
            Collections.sort(found, (a, b) -> a[1].toLowerCase(Locale.ROOT).compareTo(b[1].toLowerCase(Locale.ROOT)));
            appPkgs.clear();
            appLabels.clear();
            appPkgs.add("");
            // An empty choice leaves the key to the system's receiver.
            appLabels.add(RemoteKeys.GOOGLE_STREAMER ? Ui.tr("Google default") : RemoteKeys.ONN ? Ui.tr("onn default")
                    : RemoteKeys.SONY ? Ui.tr("Sony default") : RemoteKeys.VESTEL ? Ui.tr("Vestel default") : RemoteKeys.XIAOMI || RemoteKeys.XIAOMI_AFKR0
                    ? Ui.tr("Xiaomi default") : RemoteKeys.PHILIPS_GTV ? Ui.tr("Philips default") : Ui.tr("Nothing"));
            if (RemoteKeys.JVC_SKYWORTH) {
                appPkgs.add(Prefs.TV_SHORTCUTS);
                appLabels.add(Ui.tr("Inputs"));
                appPkgs.add(Prefs.QUICK_SETTINGS);
                appLabels.add(Ui.tr("Quick Settings"));
            }
            if (RemoteKeys.TCL || RemoteKeys.PHILIPS_GTV || RemoteKeys.SONY) {
                if (!RemoteKeys.SONY) {
                    appPkgs.add(Prefs.QUICK_PANEL);
                    appLabels.add(Ui.tr("Quick Settings"));
                }
                // The Settings button's default, listed even where TV Settings has no launcher entry.
                boolean listed = false;
                for (String[] f : found) listed |= f[0].equals("com.android.tv.settings");
                if (!listed) {
                    appPkgs.add("com.android.tv.settings");
                    appLabels.add(Ui.tr("TV Settings"));
                }
            }
            // On Xiaomi's MiTV-AFKR0 the Mi TV+ button can open this home screen too, like the Mi button elsewhere; so
            // can onn's buttons.
            if (RemoteKeys.XIAOMI || RemoteKeys.XIAOMI_AFKR0 || RemoteKeys.ONN) {
                appPkgs.add(HomeMode.PKG);
                appLabels.add("WPTV");
            }
            if (RemoteKeys.HISENSE || RemoteKeys.GOOGLE_STREAMER || RemoteKeys.ONN || RemoteKeys.PHILIPS_GTV) {
                appPkgs.add(Prefs.ALL_APPS);
                appLabels.add(Ui.tr("All Apps"));
            }
            for (String[] f : found) {
                appPkgs.add(f[0]);
                appLabels.add(f[1]);
            }
        }

        /** Changes the focused row's value one step (OK and → go forward, ← goes back). */
        private void adjust(int dir) {
            // Refused or without WPTV mode, Now Playing can still be turned off (and the refusal is then forgotten).
            boolean turnOff = screen == HOME_SETTINGS && full(pickScroll + focus) == PLAYING_ROW && Prefs.nowPlaying();
            if (unavailable(focus) != null && !turnOff) return;
            if (screen == PICKS) {
                if (focus == 0) {
                    int n = Prefs.cards() - 3, span = Recs.MAX_CARDS - 3 + 1;
                    Prefs.setCards(3 + (n + dir + span) % span);
                }
                return;
            }
            if (screen == POWER) {
                int row = powerRow();
                if (row == P_SLEEP) {
                    SleepTimer.step(getContext(), dir);
                    sleepLeft = SleepTimer.minutesLeft(getContext());
                } else if (row == P_SHOW) {
                    Prefs.setSleepShown(!Prefs.sleepShown());
                    SleepOverlay.update(getContext());
                } else if (row == P_WHERE) {
                    Prefs.setSleepPlace((Prefs.sleepPlace() + dir + SleepOverlay.PLACES) % SleepOverlay.PLACES);
                    SleepOverlay.update(getContext());
                }
                focus = powerFocus(row);   // rows come and go with the switches above them
                return;
            }
            if (screen == PICK_FROM) {
                toggleService();
                return;
            }
            if (screen == REMOTE_KEYS) {
                int n = appPkgs.size();
                int at = appPkgs.indexOf(Prefs.keyApp(Prefs.KEYS[focus]));
                int next = at < 0 ? (dir > 0 ? 0 : n - 1) : (at + dir + n) % n;
                Prefs.setKeyApp(Prefs.KEYS[focus], appPkgs.get(next));
                HomeMode.ensureRemoteService(getContext(), 3_000);   // all on Nothing: the service goes off
                return;
            }
            int row = full(pickScroll + focus);
            if (row == COIN_ROWS + 9) return;
            switch (row) {
                case 0: break;   // OK opens the language picker.
                case 1: {
                    int at = java.util.Arrays.asList(UNITS).indexOf(Prefs.temperature());
                    Prefs.setTemperature(UNITS[(at + dir + UNITS.length) % UNITS.length]);
                    break;
                }
                case 2: {
                    int at = java.util.Arrays.asList(THEMES).indexOf(Prefs.theme());
                    Prefs.setTheme(THEMES[(at + dir + THEMES.length) % THEMES.length]);
                    SleepOverlay.update(getContext());   // the pill's glass follows
                    whyRows = null;   // the two time rows come or go, so the rows below change places
                    break;
                }
                case PHOTOS_ROW:
                    if (ImmichPhotos.configured(getContext())) return;   // OK opens the choice of source
                    if (Photos.files(getContext()).isEmpty()) return;
                    Prefs.setPhotos(!Prefs.photos());
                    return;
                case BLUR_ROW: return;
                case CLOCK_ROW: {
                    int at = java.util.Arrays.asList(CLOCKS).indexOf(Prefs.clockFormat());
                    Prefs.setClockFormat(CLOCKS[(at + dir + CLOCKS.length) % CLOCKS.length]);
                    break;
                }
                case SOUNDS_ROW: Prefs.setSounds(!Prefs.sounds()); break;
                case PICKS_ROW: return;
                case SAVER_ROW: Prefs.setSaverWatch(!Prefs.saverWatch()); break;
                case WATCH_ROW: return;   // a list of its own (OK)
                case RECENTS_ROW: {
                    int at = java.util.Arrays.asList(RECENTS).indexOf(Prefs.recents());
                    Prefs.setRecents(RECENTS[(at + dir + RECENTS.length) % RECENTS.length]);
                    break;
                }
                case POWER_ON_ROW: {   // read at the next full start (HomeMode.bootCheck, HomeActivity)
                    int at = java.util.Arrays.asList(Prefs.POWER_ON).indexOf(Prefs.powerOn());
                    Prefs.setPowerOn(Prefs.POWER_ON[(at + dir + Prefs.POWER_ON.length) % Prefs.POWER_ON.length]);
                    return;
                }
                case LIVE_BUTTON_ROW: {   // Live TV, then every HDMI input the TV lists (the drawer's, dimmed ones too)
                    List<String> ids = new ArrayList<>();
                    ids.add("");
                    for (HomeApps.Item it : HomeApps.allInputs(getContext())) if (it.inputId != null) ids.add(it.inputId);
                    int at = Math.max(0, ids.indexOf(Prefs.liveButton()));
                    Prefs.setLiveButton(ids.get((at + dir + ids.size()) % ids.size()));
                    return;   // nothing the weather or the prices depend on
                }
                case ANDROID_APPS_ROW: Prefs.setAndroidApps(!Prefs.androidApps()); break;
                case BURN_IN_ROW:
                    Prefs.setBurnIn(!Prefs.burnIn());
                    return;   // nothing the weather or the prices depend on
                case FOLDERS_ROW:   // off: the folders made are kept for when it's on again
                    Prefs.setAppFolders(!Prefs.appFolders());
                    return;   // nothing the weather or the prices depend on
                case STATUS_ICONS_ROW: {
                    boolean on = !Prefs.statusIcons();
                    Prefs.setStatusIcons(on);
                    if (on) requestBluetooth();
                    break;
                }
                case BLUETOOTH_ROW:   // the drawer reads the paired speakers while it's open
                    Prefs.setBluetoothAudio(!Prefs.bluetoothAudio());
                    return;
                case CITY_ROW: return;
                case FORECAST_ROW:   // both are in memory: nothing to fetch
                    Prefs.setForecast(Prefs.forecast().equals("days") ? "hours" : "days");
                    return;
                case PLAYING_ROW:   // the listener follows the widget: allowed while it's on, taken back when it goes off
                    Prefs.setNowPlaying(!Prefs.nowPlaying());
                    HomeMode.nowPlayingAccess(getContext());
                    break;
                case HOME_ROW:   // off: what it read is forgotten, and nothing is asked of the server until it's on again
                    Prefs.setHomeAssistant(!Prefs.homeAssistant());
                    if (!Prefs.homeAssistant()) HomeAssistant.forget(getContext());
                    return;

            }
            HomeData.get(getContext()).settingsChanged();
        }

        private boolean weatherCityPicker;
        private void askCity() {
            weatherCityPicker = screen == WEATHER_SETTINGS;
            if (Ui.tr("Searching…").equals(cityStatus)) return;
            EditText field = new EditText(activity);
            field.setSingleLine(true);
            field.setHint(Ui.tr("Type the city's name"));
            field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Ui.tr("City"))
                    .setView(field)
                    .setPositiveButton(Ui.tr("Search"), (d, which) -> searchCity(field.getText().toString()))
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .create();
            field.setOnEditorActionListener((v, action, event) -> {
                dialog.dismiss();
                searchCity(field.getText().toString());
                return true;
            });
            dialog.show();
        }

        // MARK: - Updates (GitHub's releases)

        /**
         * OK on Updates: installs one that's ready, else checks now. Both run as jobs in the main process, as the week's
         * check does, so one process writes the state; this screen reads it in poll.
         */
        private void updateNow() {
            ReleaseUpdater.check(activity, true);
        }

        private boolean checkAsked() { return false; }

        private String updatesValue() { return "Проверить"; }

        private boolean updating() { return false; }

        // MARK: - TMDB key (from a phone through KeyPage's QR code, or typed with the remote)

        private static final int K_NEW = 0, K_TYPE = 1, K_REMOVE = 2;
        private static final float QR_SIDE = 300;

        private static String keyLabel(int id) {
            return id == K_NEW ? Ui.tr("New code") : id == K_TYPE ? Ui.tr("Type it with the remote") : Ui.tr("Remove the key");
        }

        private void openKeyScreen(boolean watchmode) {
            keyWatchmode = watchmode;
            screen = TMDB_KEY;
            pickScroll = 0;
            focus = 0;
            keyStatus = null;
            keyRowIds = new int[0];
            // The steps, in the TV's language, beside the code; the phone's page says the same.
            String steps = Ui.tr("Free, and it takes two minutes:") + (watchmode
                    ? "\n1. " + Ui.tr("Create an account at api.watchmode.com.")
                    + "\n2. " + Ui.tr("Copy the API key it gives you.")
                    + "\n3. " + Ui.tr("Scan this code with your phone and paste the key there.")
                    : "\n1. " + Ui.tr("Create an account at themoviedb.org.")
                    + "\n2. " + Ui.tr("Open Settings → API and request a developer key.")
                    + "\n3. " + Ui.tr("Scan this code with your phone and paste the API Read Access Token (or the API Key) there."));
            int width = Math.round((LIST_R - LIST_X - 60 - QR_SIDE - 40) * k);
            keySteps = StaticLayout.Builder.obtain(steps, 0, steps.length(), notice, width).setLineSpacing(6 * k, 1).build();
            String purpose = watchmode ? Ui.tr("The key makes a pick open the title's page in its app, where the app allows it.")
                    : Ui.tr("The key brings the picks: what's trending on your streaming apps, with their photos on the screensaver.");
            keyPurpose = StaticLayout.Builder.obtain(purpose, 0, purpose.length(), notice, Math.round((LIST_R - LIST_X - 60) * k))
                    .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build();
            keyHelp = purpose + " " + steps.replace('\n', ' ');
            startKeyPage();
        }

        private void closeKeyScreen() {
            stopKeyPage();
            if(keyFromRating) {
                keyFromRating=false;
                showSettingsRow(shownRow(COIN_ROWS+11));
                return;
            }
            showSettingsRow(keyWatchmode ? watchmodeRow() : keyRow());
        }

        /**
         * Back on Home Settings with the focus on `row`, scrolled so it shows: City, past the first screen since Continue
         * Watching's rows, came back with the focus off screen (and the picker's scroll isn't this list's).
         */
        private void showSettingsRow(int row) {
            screen = HOME_SETTINGS;
            int rows = settingLabels().length, visible = Math.min(SETTINGS_VISIBLE, rows);
            pickScroll = row < visible ? 0 : Math.max(0, Math.min(row - 3, rows - visible));
            focus = row - pickScroll;
        }

        /** A new page and its code (a new port and token); the old one stops. */
        private void startKeyPage() {
            stopKeyPage();
            InetAddress lan = KeyPage.lanAddress(getContext());
            if (lan == null) {
                setKeyStatus(Ui.tr("The TV isn't on a network: connect it, or type the key."), true);
            } else {
                try {
                    keyPage = new KeyPage(lan, keyWatchmode, keyListener);
                    keyQr = qrBitmap(Qr.encode(keyPage.url));
                    // While the code waits (5 minutes at most), the TV's screensaver doesn't cover it.
                    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    setKeyStatus(Ui.tr("Waiting for your phone. The code works for 5 minutes."), false);
                } catch (IOException | RuntimeException e) {
                    stopKeyPage();
                    setKeyStatus(Ui.trf("Error: {error}.", "error", e.getMessage()), true);
                }
            }
            keyRowsChanged();
        }

        void stopKeyPage() {
            if (keyPage != null) keyPage.close();
            keyPage = null;
            keyQr = null;
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        /** The QR code's modules as a bitmap, one pixel each, with the light margin readers need (4 modules). */
        private static Bitmap qrBitmap(boolean[][] modules) {
            int quiet = 4, n = modules.length + 2 * quiet;
            int[] pixels = new int[n * n];
            java.util.Arrays.fill(pixels, 0xFFFFFFFF);
            for (int y = 0; y < modules.length; y++) {
                for (int x = 0; x < modules.length; x++) if (modules[y][x]) pixels[(y + quiet) * n + x + quiet] = 0xFF000000;
            }
            return Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888);
        }

        private final KeyPage.Listener keyListener = new KeyPage.Listener() {
            @Override public void checking() {
                handler.post(() -> {
                    keyChecking = true;
                    setKeyStatus(keyWatchmode ? Ui.tr("Checking the key with Watchmode…") : Ui.tr("Checking the key with TMDB…"), false);
                    keyRowsChanged();
                });
            }

            @Override public String accept(String key, boolean watchmode) {
                return watchmode ? saveWatchmodeKey(key) : saveKey(key);
            }

            @Override public void closed(KeyPage page, boolean expired) {
                handler.post(() -> {
                    if (page != keyPage) return;   // an older page, or the key came another way
                    stopKeyPage();
                    if (expired) setKeyStatus(Ui.tr("This code has expired."), false);
                    keyRowsChanged();
                });
            }
        };

        /** Off the UI thread: checks the key with TMDB and saves it if it works. Null when it's saved, else why not. */
        private String saveKey(String pasted) {
            String key = Recs.cleanKey(pasted);
            String why = key.isEmpty() ? Ui.tr("That doesn't look like a TMDB key.") : Recs.checkKey(key);
            if (why == null) Prefs.setTmdbKey(key);
            keyChecked(why, false, Ui.tr("Saved. The picks arrive in a moment."));
            return why;
        }

        /** As saveKey, for the Watchmode key. */
        private String saveWatchmodeKey(String pasted) {
            String key = Recs.cleanKey(pasted);
            String why = key.isEmpty() ? Ui.tr("That doesn't look like a Watchmode key.") : Recs.checkWatchmodeKey(key);
            if (why == null) Prefs.setWatchmodeKey(key);
            keyChecked(why, true, Ui.tr("Saved. The picks' pages arrive in a moment."));
            return why;
        }

        private void keyChecked(String why, boolean watchmode, String saved) {
            handler.post(() -> {
                keyChecking = false;
                if (why == null) Recs.get(getContext()).refreshIfStale();
                if (watchmode == keyWatchmode) {   // not if the other key's screen opened meanwhile
                    if (why == null) {
                        stopKeyPage();   // typed: the phone's page has nothing left to do
                        setKeyStatus(saved, false);
                    } else {
                        setKeyStatus(why, true);
                    }
                }
                keyRowsChanged();
            });
        }

        /** The rows for now: a new code once the last one is used up, typing, and removing a key given on the TV. */
        private void keyRowsChanged() {
            int was = focus < keyRowIds.length ? keyRowIds[focus] : K_TYPE;
            int[] ids = new int[3];
            int n = 0;
            if (keyPage == null && !keyChecking) ids[n++] = K_NEW;
            ids[n++] = K_TYPE;
            if (!(keyWatchmode ? Prefs.watchmodeKey() : Prefs.tmdbKey()).isEmpty()) ids[n++] = K_REMOVE;
            boolean added = n > 0 && ids[0] == K_NEW && (keyRowIds.length == 0 || keyRowIds[0] != K_NEW);
            keyRowIds = java.util.Arrays.copyOf(ids, n);
            if (screen != TMDB_KEY) return;
            focus = 0;   // a new code just became possible: there first
            if (!added) for (int i = 0; i < n; i++) if (ids[i] == was) focus = i;
            invalidate();
            spoken.focusMoved();   // the rows changed under TalkBack: it reads the focused one again
        }

        private void setKeyStatus(String text, boolean error) {
            int width = Math.round((LIST_R - LIST_X - 60) * k);
            TextPaint paint = error ? new TextPaint(warn) : notice;
            keyStatus = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                    .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build();
            if (screen == TMDB_KEY && running) announceForAccessibility(text);   // not over another app
            invalidate();
        }

        private void activateKey() {
            if (focus >= keyRowIds.length) return;
            switch (keyRowIds[focus]) {
                case K_NEW: startKeyPage(); break;
                case K_TYPE: askKey(); break;
                default: askRemoveKey();
            }
        }

        /** The fallback: the key typed with the remote (the on-screen keyboard), then checked as a phone's would be. */
        private void askKey() {
            if (keyChecking) return;
            EditText field = new EditText(activity);
            field.setSingleLine(true);
            field.setHint(keyWatchmode ? Ui.tr("Watchmode key") : Ui.tr("API Read Access Token or API Key"));
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE);
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(keyWatchmode ? Ui.tr("Watchmode key") : Ui.tr("TMDB key"))
                    .setView(field)
                    .setPositiveButton(Ui.tr("Save"), (d, which) -> typedKey(field.getText().toString()))
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .create();
            field.setOnEditorActionListener((v, action, event) -> {
                dialog.dismiss();
                typedKey(field.getText().toString());
                return true;
            });
            dialog.show();
        }

        private void typedKey(String text) {
            if (text.trim().isEmpty() || keyChecking) return;
            keyChecking = true;
            boolean watchmode = keyWatchmode;
            setKeyStatus(watchmode ? Ui.tr("Checking the key with Watchmode…") : Ui.tr("Checking the key with TMDB…"), false);
            keyRowsChanged();
            new Thread(() -> {
                if (watchmode) saveWatchmodeKey(text);
                else saveKey(text);
            }, "Key").start();
        }

        /** Asks, then forgets the key given on the TV (one built in from config.properties is used again). */
        private void askRemoveKey() {
            AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(keyWatchmode ? Ui.tr("Remove the Watchmode key?") : Ui.tr("Remove the TMDB key?"))
                    .setPositiveButton(Ui.tr("Remove"), (d, which) -> {
                        if (keyWatchmode) Prefs.setWatchmodeKey("");
                        else Prefs.setTmdbKey("");
                        keyStatus = null;   // the row and Home Settings say it
                        keyRowsChanged();
                        spoken.focusMoved();
                    })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // one stray OK keeps it
        }

        /** The rows, the code with the steps beside it, the address under it for a phone without a camera, and the status. */
        private void drawKey(Canvas c) {
            float x = LIST_X * k + 30 * k, pitch = LIST_ROW_H + LIST_ROW_GAP;
            c.drawText(keyWatchmode ? Ui.tr("Watchmode key") : Ui.tr("TMDB key"), x, (LIST_TOP - 24) * k, keyHeading);
            int rows = rowCount();
            for (int i = 0; i < rows; i++) {
                float y = (LIST_TOP + 20 + i * pitch) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                c.drawText(keyLabel(keyRowIds[i]), rowRect.left + 30 * k, rowRect.centerY() + Ui.halfCap(rowLabel), rowLabel);
            }
            float top = (LIST_TOP + 20 + rows * pitch + 16) * k;
            if (keyPurpose != null) {   // what the key is for, then how to get one
                c.save();
                c.translate(x, top);
                keyPurpose.draw(c);
                c.restore();
                top += keyPurpose.getHeight() + 26 * k;
            }
            Bitmap qr = keyQr;
            if (qr != null) {
                int n = qr.getWidth();
                float side = Math.max(1, (int) (QR_SIDE * k / n)) * n;   // whole pixels per module
                tmp.set(x, top, x + side, top + side);
                c.drawBitmap(qr, null, tmp, qrPaint);
            } else {   // used up or expired: where the code goes, until New code
                tmp.set(x, top, x + QR_SIDE * k, top + QR_SIDE * k);
                c.drawRoundRect(tmp, 12 * k, 12 * k, qrSlot);
            }
            float below = top + QR_SIDE * k;
            if (keySteps != null) {
                c.save();
                c.translate(x + (QR_SIDE + 40) * k, top);
                keySteps.draw(c);
                c.restore();
                below = Math.max(below, top + keySteps.getHeight());
            }
            below += 44 * k;
            KeyPage page = keyPage;
            if (page != null) {
                c.drawText(Ui.tr("No camera? On a phone on the same network, open:"), x, below, notice);
                c.drawText(page.url, x, below + 38 * k, keyUrl);
                below += 90 * k;
            }
            StaticLayout status = keyStatus;
            if (status != null) {
                c.save();
                c.translate(x, below - status.getLineBaseline(0));
                status.draw(c);
                c.restore();
            }
        }

        // MARK: - My Photos (sent from a computer: tools/photos.py)

        // MARK: - My Photos from an Immich server (ImmichPhotos)

        private boolean albumsAsked;

        /** My Photos with an Immich server: where they come from, and how many came. */
        private String immichPhotosValue(int photos) {
            if (!albumsAsked) {
                albumsAsked = true;
                ImmichPhotos.loadAlbums(getContext(), this::invalidate);
            }
            String source = Prefs.photoSource();
            if ("default".equals(source)) return Ui.tr("photos|Default");
            if (!Prefs.photos()) return Ui.tr("Off");   // nothing syncs: OK on a choice turns it on again
            String from = "album".equals(source) ? Ui.trf("Immich: {album}", "album", Prefs.photoAlbumName()) : Ui.tr("Immich: all");
            return photos == 0 ? from : from + " · " + Ui.plural("plural|one:{n} photo|other:{n} photos", photos);
        }

        /** OK on My Photos with an Immich server: the picks' photos, all of Immich, or one of its albums. */
        private void openPhotoSources() {
            List<String[]> list = new ArrayList<>();
            list.add(new String[] {"default", Ui.tr("photos|Default")});
            list.add(new String[] {"immich", Ui.tr("Immich: all photos")});
            list.add(new String[] {"album", Ui.tr("Immich albums") + "  ›"});
            openChoices(PICK_PHOTOS, list, Prefs.photoSource());
        }

        private void openAlbums() {
            List<String[]> list = new ArrayList<>();
            for (ImmichPhotos.Album a : ImmichPhotos.albums) list.add(new String[] {a.id, a.name});
            openChoices(PICK_ALBUM, list, "album".equals(Prefs.photoSource()) ? Prefs.photoAlbum() : "");
        }

        /** OK in My Photos' lists: applied (the sync starts now), and back to its row. */
        private void pickPhotoSource() {
            String[] choice = choices.get(pickScroll + focus);
            if (pickFor == PICK_PHOTOS && "album".equals(choice[0])) {
                if (!ImmichPhotos.albums.isEmpty()) {
                    openAlbums();
                    return;
                }
                // Not read yet: the list opens when they come
                ImmichPhotos.loadAlbums(getContext(), () -> {
                    if (screen == PICKER && pickFor == PICK_PHOTOS && !ImmichPhotos.albums.isEmpty()) {
                        openAlbums();
                        spoken.focusMoved();
                    }
                    invalidate();
                });
                return;
            }
            boolean album = pickFor == PICK_ALBUM;
            String source = album ? "album" : choice[0], id = album ? choice[0] : "", name = album ? choice[1] : "";
            if (!source.equals(Prefs.photoSource()) || !id.equals(Prefs.photoAlbum())) {
                Prefs.setPhotoSource(source, id, name);
                ImmichPhotos.sourceChanged(getContext());
            }
            // Also when it's the same choice: My Photos turned off earlier (before the key came) is on again
            Prefs.setPhotos(!"default".equals(source));
            ImmichPhotos.syncIfDue(getContext(), null);   // the new source starts coming now, not at the next home screen
            showSettingsRow(shownRow(PHOTOS_ROW));
        }

        private void searchCity(String name) {
            if (name.trim().isEmpty()) return;
            cityStatus = Ui.tr("Searching…");
            invalidate();
            new Thread(() -> {
                List<String[]> found;
                String error;
                try {
                    found = HomeData.findCity(name);
                    error = found.isEmpty() ? Ui.tr("No city with that name.") : "";
                } catch (Exception e) {
                    found = new ArrayList<>();
                    error = Ui.trf("Couldn't search now: {error}", "error", e.getMessage());
                    AppLog.w("city search: " + e.getMessage());
                }
                List<String[]> result = found;
                String message = error;
                handler.post(() -> {
                    cityStatus = message;
                    if (!result.isEmpty() && (screen == HOME_SETTINGS || screen == WEATHER_SETTINGS)) {
                        cities.clear();
                        cities.addAll(result);
                        openPicker(PICK_CITY);
                        spoken.focusMoved();
                    }
                    invalidate();
                    if (!message.isEmpty()) handler.postDelayed(() -> { cityStatus = ""; invalidate(); }, 4000);
                });
            }).start();
        }

        private boolean scrolling() {
            return screen == PICKER || screen == SHELF_EDIT || screen == HOME_SETTINGS || screen == SAVER_SETTINGS || screen == SAVER_CONTENT || screen == PANEL_SETTINGS || screen == CURRENCY_SETTINGS || screen == PICK_FROM || screen == WATCH_APPS;
        }

        private int listSize() {
            if (screen == WATCH_APPS) return watchApps == null ? 0 : watchApps.size() + (watchHiddenCount > 0 ? 1 : 0);
            return screen == SHELF_EDIT ? shelfRows.size() : screen == HOME_SETTINGS ? settingLabels().length
                    : screen == SAVER_SETTINGS || screen == SAVER_CONTENT || screen == PANEL_SETTINGS || screen == CURRENCY_SETTINGS ? listLabels().length : screen == PICK_FROM ? services.size() : pickLabels.size();
        }

        // MARK: - Continue Watching apps

        /** How long the ADB grant gets before Android's permission dialog asks instead. */
        private boolean watchLocked() {
            return false;
        }

        /** Looks for the apps that can feed Continue Watching, in the background (only here, never on the home screen). */
        private void scanWatchApps() {
            final int scan = ++watchScan;
            final Context c = getContext().getApplicationContext();
            new Thread(() -> {
                final List<String[]> found = WatchNext.sources(c);
                handler.post(() -> {
                    if (scan != watchScan) return;
                    watchApps = found;
                    if (screen == WATCH_APPS) {
                        pickScroll = 0;
                        focus = 0;
                        spoken.focusMoved();
                    }
                    invalidate();
                });
            }, "watch-apps").start();
        }

        /** "5 of 7": the apps on, of those found. */
        private String watchCount() {
            if (watchApps == null) return "…";
            Set<String> off = Prefs.watchOff();
            int on = 0;
            for (String[] app : watchApps) if (!off.contains(app[0])) on++;
            return Ui.trf("{on} of {total}", "on", on, "total", watchApps.size());
        }

        private String hiddenLabel() {
            return Ui.trf("Show hidden items ({n})", "n", watchHiddenCount);
        }

        /** Plex's row also holds its sign-in (Plex.java), only in :home where the account is. */
        private static boolean isPlex(String pkg) {
            return Plex.PKG.equals(pkg) && Plex.available();
        }

        /**
         * An app row's value: On or Off; Plex's also says who is signed in ("On · chase"), "Sign in" when no one is,
         * and the code while signing in.
         */
        private String watchValue(String pkg) {
            boolean on = !Prefs.watchOff().contains(pkg);
            if (!isPlex(pkg)) return onOff(on);
            Context c = getContext();
            String code = Plex.code();
            if (code != null) return Ui.trf("{url}, code {code}", "url", Plex.url(), "code", code);
            if (Plex.busy()) return Ui.tr("Connecting…");
            if (!Plex.message().isEmpty()) return Plex.message();
            if (!on) return onOff(false);
            String who = Plex.signedIn(c) ? (Plex.user(c).isEmpty() ? Ui.tr("Signed in") : Plex.user(c)) : Ui.tr("Sign in");
            return Ui.trf("{state} · {account}", "state", onOff(true), "account", who);
        }

        /** OK on Plex: sign in (or out), and on or off in Continue Watching, in one small menu. */
        private void plexMenu() {
            Context c = getContext();
            boolean signedIn = Plex.signedIn(c), signingIn = Plex.busy(), on = !Prefs.watchOff().contains(Plex.PKG);
            // Signed in wins: once the code is typed the account is saved, and only Sign out undoes it.
            String first = signedIn ? Ui.tr("Sign out") : signingIn ? Ui.tr("Cancel sign-in") : Ui.tr("Sign in");
            String[] items = {first, on ? Ui.tr("Turn off") : Ui.tr("Turn on")};
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Plex")   // the row behind it already says who is signed in
                    .setItems(items, (d, which) -> {
                        // Each choice does what its label said, if it still applies (a sign-in may have finished
                        // while the menu was open): Sign in never starts a second account, Sign out only signs out.
                        if (which == 0 && signedIn) {
                            if (Plex.signedIn(c)) Plex.signOut(c);
                        } else if (which == 0 && signingIn) {
                            Plex.cancelSignIn();
                        } else if (which == 0) {
                            // TalkBack reads the row again at each step: the code as it appears, then who signed in.
                            if (!Plex.signedIn(c)) Plex.signIn(c, () -> handler.post(() -> {
                                invalidate();
                                spoken.focusMoved();
                            }));
                        } else {
                            Set<String> off = Prefs.watchOff();
                            if (!off.remove(Plex.PKG)) off.add(Plex.PKG);
                            Prefs.setWatchOff(off);
                        }
                        invalidate();
                        spoken.focusMoved();
                    })
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
        }

        private void openWatchApps() {
            watchHiddenCount = Prefs.watchHidden().size();
            pickScroll = 0;
            focus = 0;
            screen = WATCH_APPS;
        }

        /** OK: an app on or off, or the hidden items back. */
        private void toggleWatchApp() {
            int at = pickScroll + focus;
            if (watchApps == null || at >= listSize()) return;
            if (at == watchApps.size()) {
                Prefs.setWatchHidden(new HashSet<>());
                watchHiddenCount = 0;
                int size = listSize();
                if (pickScroll > 0 && pickScroll + PICK_VISIBLE > size) pickScroll = Math.max(0, size - PICK_VISIBLE);
                focus = Math.max(0, Math.min(size - pickScroll, PICK_VISIBLE) - 1);
                announceForAccessibility(Ui.tr("Hidden items are back"));
                spoken.focusMoved();
                return;
            }
            String pkg = watchApps.get(at)[0];
            if (isPlex(pkg)) {
                plexMenu();
                return;
            }
            Set<String> off = Prefs.watchOff();
            if (!off.remove(pkg)) off.add(pkg);
            Prefs.setWatchOff(off);
            spoken.focusMoved();
        }

        private void drawWatchApps(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(Ui.tr("Continue Watching apps"),
                    LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            if (watchApps == null || watchApps.isEmpty() && watchHiddenCount == 0) {
                c.drawText(watchApps == null ? Ui.tr("Looking for the apps…")
                        : Ui.tr("No app on this TV shares what you watch."), LIST_X * k + 30 * k, (LIST_TOP + 56) * k, hint);
                return;
            }
            Set<String> off = Prefs.watchOff();
            int rows = rowCount();
            for (int i = 0; i < rows; i++) {
                int at = pickScroll + i;
                boolean hiddenRow = at == watchApps.size();
                boolean on = hiddenRow || !off.contains(watchApps.get(at)[0]);
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(on ? 0xF2FFFFFF : 0x80FFFFFF, on ? INK : 0x80DAFFF8, f));
                rowValue.setColor(blend(0xB3FFFFFF, 0xB3DAFFF8, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                boolean plex = !hiddenRow && isPlex(watchApps.get(at)[0]);
                String label = hiddenRow ? hiddenLabel() : watchApps.get(at)[1];
                c.drawText(TextUtils.ellipsize(label, new TextPaint(rowLabel), plex ? 260 * k : 560 * k, TextUtils.TruncateAt.END).toString(), rowRect.left + 30 * k, base, rowLabel);
                if (!hiddenRow) {
                    String value = watchValue(watchApps.get(at)[0]);
                    c.drawText(TextUtils.ellipsize(value, new TextPaint(rowValue), plex ? 500 * k : 260 * k, TextUtils.TruncateAt.END).toString(),
                            rowRect.right - 30 * k, base, rowValue);
                }
            }
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            c.drawText(Ui.tr("OK turns an app on or off in Continue Watching."), LIST_X * k + 30 * k, hy, hint);
        }

        // MARK: - Shelf editor

        private void openShelfEditor(boolean top) {
            editingTop = top;
            editingInputs = false;
            shelfOrder.clear();
            if (top) {
                shelfOrder.addAll(HomeApps.topButtonKeys());
                rebuildShelfRows(HomeApps.topCandidates());
            } else {
                // Only what the shelf shows: one that was uninstalled would hold a place (and count toward the
                // limit) without a row to take it off. An input the TV lists counts as shown too (see ShelfKeys).
                PackageManager pm = getContext().getPackageManager();
                Set<String> inputs = HomeApps.inputKeys(getContext());
                for (String pkg : HomeApps.shelfPackages(getContext())) {
                    if (HomeApps.launchIntent(pm, pkg) != null || inputs.contains(pkg)) shelfOrder.add(pkg);
                }
                rebuildShelfRows(HomeApps.shelfCandidates(getContext()));
            }
            pickScroll = 0;
            focus = 0;
            screen = SHELF_EDIT;
        }

        private void openInputsEditor() {
            editingTop = false;
            editingInputs = true;
            shelfOrder.clear();
            for (HomeApps.Item it : HomeApps.orderedInputs(getContext())) shelfOrder.add(it.key);
            rebuildShelfRows(HomeApps.inputCandidates(getContext()));
            pickScroll = 0;
            focus = 0;
            screen = SHELF_EDIT;
        }

        /** The order row (shelf only), then selected apps, in shelf order, then the rest in the order they came. */
        private void rebuildShelfRows(List<String[]> candidates) {
            shelfRows.clear();
            if (!editingTop && !editingInputs) shelfRows.add(new String[] {ORDER_ROW, Ui.tr("Shelf order")});
            for (String pkg : shelfOrder) {
                for (String[] cand : candidates) if (cand[0].equals(pkg)) { shelfRows.add(cand);
                    if (editingTop && pkg.equals(HomeApps.TOP_IPTV))
                        shelfRows.add(new String[]{IPTV_APP_ROW, "Приложение IPTV"});
                    break; }
            }
            for (String[] cand : candidates) {
                if (!shelfOrder.contains(cand[0]) && !cand[0].equals(ORDER_ROW) && !cand[0].equals(IPTV_APP_ROW)) {
                    shelfRows.add(cand);
                    if (editingTop && cand[0].equals(HomeApps.TOP_IPTV) && !shelfOrder.contains(cand[0]))
                        shelfRows.add(new String[]{IPTV_APP_ROW, "Приложение IPTV"});
                }
            }
        }

        /** The shelf puts the last app opened first, so the places set here don't apply (and can't be changed). */
        private boolean shelfOrderLocked() {
            return !editingTop && !editingInputs && Prefs.shelfRecent();
        }

        /** "My order" deletes the list of apps opened: nothing is kept while the shelf doesn't use it. */
        private void switchShelfOrder() {
            boolean on = !Prefs.shelfRecent();
            Prefs.setShelfRecent(on);
            if (!on) Recent.clear(getContext());
        }

        private String shelfOrderValue() {
            return Prefs.shelfRecent() ? Ui.tr("Last opened first") : Ui.tr("My order");
        }

        /** Same rows after a change: keeps the focus on the app that was focused. */
        private void refreshShelfRows(String focusedPkg) {
            List<String[]> all = new ArrayList<>(shelfRows);
            rebuildShelfRows(all);
            for (int i = 0; i < shelfRows.size(); i++) {
                if (!shelfRows.get(i)[0].equals(focusedPkg)) continue;
                int visible = rowCount();
                if (i < pickScroll) pickScroll = i;
                else if (i >= pickScroll + visible) pickScroll = i - visible + 1;
                focus = i - pickScroll;
                break;
            }
            if (editingTop) Prefs.setTopButtons(shelfOrder);
            else if (editingInputs) saveInputsOrder();
            else Prefs.setShelf(shelfOrder);
        }

        /** The order keeps the place of inputs the TV no longer lists; a hidden one stays hidden until it's shown. */
        private void saveInputsOrder() {
            List<String> saved = Prefs.inputsOrder();
            Prefs.setInputsOrder(VisibleOrder.replace(saved == null ? shelfOrder : saved, shelfOrder));
            List<String> hidden = new ArrayList<>(Prefs.inputsHidden());
            hidden.removeAll(shelfOrder);
            for (String[] row : shelfRows) {
                if (!shelfOrder.contains(row[0]) && !hidden.contains(row[0])) hidden.add(row[0]);
            }
            Prefs.setInputsHidden(hidden);
        }

        /** OK: puts the app on the shelf (at the end) or takes it off. */
        private void toggleShelfApp() {
            if (pickScroll + focus >= shelfRows.size()) return;   // an empty list has no row under OK
            String pkg = shelfRows.get(pickScroll + focus)[0];
            if (pkg.equals(IPTV_APP_ROW)) {
                List<String[]> apps = new ArrayList<>(HomeApps.launchable(getContext()));
                apps.sort((a,b) -> a[1].compareToIgnoreCase(b[1]));
                if (apps.isEmpty()) { say("Нет доступных приложений."); return; }
                String[] names = new String[apps.size()];
                int selected = 0;
                for (int i=0;i<apps.size();i++) {
                    names[i] = apps.get(i)[1];
                    if (apps.get(i)[0].equals(Prefs.iptvApp())) selected = i;
                }
                options(names, selected, i -> Prefs.setIptvApp(apps.get(i)[0], apps.get(i)[1]));
                return;
            }
            if (pkg.equals(ORDER_ROW)) {
                options(new String[]{"Мой порядок","Сначала последние"},Prefs.shelfRecent()?1:0,
                        i->{ if ((i==1)!=Prefs.shelfRecent()) switchShelfOrder(); });
                return;
            }
            if (shelfOrder.contains(pkg)) shelfOrder.remove(pkg);
            else if (editingTop || editingInputs || shelfOrder.size() < HomeApps.maxShelf(getContext())) shelfOrder.add(pkg);
            else return;
            refreshShelfRows(pkg);
        }

        /** ← → : moves a shelf app one place earlier or later. */
        private void moveShelfApp(int dir) {
            if (pickScroll + focus >= shelfRows.size()) return;
            String pkg = shelfRows.get(pickScroll + focus)[0];
            if (pkg.equals(ORDER_ROW) || pkg.equals(IPTV_APP_ROW)) return;
            if (shelfOrderLocked()) return;
            int at = shelfOrder.indexOf(pkg), to = at + dir;
            if (at < 0 || to < 0 || to >= shelfOrder.size()) return;
            shelfOrder.remove(at);
            shelfOrder.add(to, pkg);
            refreshShelfRows(pkg);
        }

        private void drawShelfEditor(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(editingTop ? Ui.tr("Top Buttons") : editingInputs ? Ui.tr("Inputs") : Ui.tr("Shelf"),
                    LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            int rows = rowCount();
            boolean locked = shelfOrderLocked();
            for (int i = 0; i < rows; i++) {
                String[] app = shelfRows.get(pickScroll + i);
                int place = shelfOrder.indexOf(app[0]);
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                if (app[0].equals(IPTV_APP_ROW)) {
                    rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                    rowValue.setColor(blend(0xB3FFFFFF, 0xB3DAFFF8, f));
                    float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                    c.drawText(app[1], rowRect.left + 30*k, base, rowLabel);
                    String label = Prefs.iptvAppLabel().isEmpty() ? "Выбрать" : Prefs.iptvAppLabel();
                    c.drawText(TextUtils.ellipsize(label,new TextPaint(rowValue),300*k,TextUtils.TruncateAt.END).toString(),
                            rowRect.right - 30*k, base, rowValue);
                    continue;
                }
                if (app[0].equals(ORDER_ROW)) {
                    rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                    rowValue.setColor(blend(0xB3FFFFFF, 0xB3DAFFF8, f));
                    float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                    c.drawText(app[1], rowRect.left + 30 * k, base, rowLabel);
                    c.drawText(shelfOrderValue(), rowRect.right - 30 * k, base, rowValue);
                    continue;
                }
                boolean off = unavailable(i) != null;
                rowLabel.setColor(off ? blend(0x73FFFFFF, 0x73DAFFF8, f)
                        : blend(place >= 0 ? 0xF2FFFFFF : 0x80FFFFFF, place >= 0 ? INK : 0x80DAFFF8, f));
                // The places are greyed while the shelf puts the last app opened first: they don't apply then.
                rowValue.setColor(off ? blend(0x59FFFFFF, 0x59DAFFF8, f)
                        : locked && place >= 0 ? blend(0x4DFFFFFF, 0x4DDAFFF8, f) : blend(0xB3FFFFFF, 0xB3DAFFF8, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                c.drawText(TextUtils.ellipsize(app[1], new TextPaint(rowLabel), 520 * k, TextUtils.TruncateAt.END).toString(), rowRect.left + 30 * k, base, rowLabel);
                float right = rowRect.right - 30 * k;
                if (place >= 0 && !off) {
                    // On the shelf: a check, as in the pickers, after its place.
                    float cw = Symbols.width(getContext(), "check", 26 * k);
                    Symbols.draw(getContext(), c, "check", right - cw / 2, rowRect.centerY(), 26 * k, blend(0xFFFFFFFF, INK, f));
                    right -= cw + 16 * k;
                }
                c.drawText(off ? Ui.tr("Unavailable") : place >= 0 ? "#" + (place + 1) : Ui.tr("shelf|Off"), right, base, rowValue);
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            if (!editingTop && !editingInputs && HomeApps.lowRam(getContext())) {
                c.drawText(Ui.tr("This TV has little memory, so the shelf holds fewer apps."), LIST_X * k + 30 * k, hy + 38 * k, hint);
            }
            int max = HomeApps.maxShelf(getContext());
            c.drawText(editingTop ? Ui.tr("OK adds or removes a button. ← → change the order.")
                    : editingInputs ? Ui.tr("OK shows or hides an input. ← → change the order.")
                    : locked && max == Integer.MAX_VALUE ? Ui.tr("OK adds or removes an app. The last one opened comes first.")
                    : locked ? Ui.trf("OK adds or removes (up to {n}). The last one opened comes first.", "n", max)
                    : max == Integer.MAX_VALUE ? Ui.tr("OK adds or removes an app. ← → change the order.")
                    : Ui.trf("OK adds or removes (up to {n}). ← → change the order.", "n", max),
                    LIST_X * k + 30 * k, hy, hint);
        }

        private static final int OPTION = -6;
        private int parentPage, parentFocus, parentScroll;
        private String optionTitle;
        private boolean palette;
        private java.util.function.IntConsumer applyOption;
        private void page(int next, int row) {
            screen = next; focus = row; pickScroll = 0; whyRows = null;
            for (Spring spring : pop) spring.snap(0);
            invalidate(); spoken.focusMoved();
        }
        private void returnOption() {
            Prefs.previewAccent = -1;
            Prefs.previewFullWidth = -1;
            Prefs.previewTheme = null;
            Prefs.previewReadability = -1;
            Prefs.previewIntensity = Prefs.previewSelection = Prefs.previewPanel = -1;
            Prefs.previewSaverSize = Prefs.previewSaverPosition = -1;
            Prefs.version++;
            previewKind = 0;
            pickScroll = parentScroll; screen = parentPage; focus = parentFocus;
            whyRows = null; invalidate(); spoken.focusMoved();
        }
        private int intervalIndex() {
            for (int i=0;i<Photos.SLIDES.length;i++) if (Photos.SLIDES[i]==Photos.slideSeconds(getContext())) return i;
            return 0;
        }
        private boolean options(String[] names, int selected, java.util.function.IntConsumer setter) {
            int row = screen == HOME_SETTINGS ? full(pickScroll + focus) : -1;
            previewKind = names == COLORS ? 1 : names == SIZES ? 4 : names == POSITIONS ? 5 : row == 2 ? 2 : row == DARK_FROM_ROW ? 6 : names == READABILITY ? 9 : names == PANEL_STYLES ? 8 : names == SELECTION_STYLES ? 7 : row == BLUR_ROW ? 3 : 0;
            if (names == WIDTH_STYLES) previewKind = 11;
            parentPage = screen; parentFocus = focus; parentScroll = pickScroll;
            optionTitle = screen == SHELF_EDIT ? (shelfRows.get(pickScroll+focus)[0].equals(IPTV_APP_ROW) ? "Приложение IPTV" : Ui.tr("Shelf order")) : listLabels()[pickScroll+focus];
            palette = names == COLORS;
            applyOption = setter;
            choices.clear();
            for (int i=0;i<names.length;i++) choices.add(new String[]{String.valueOf(i),names[i]});
            choiceNow = String.valueOf(selected);
            openPicker(OPTION);
            invalidate(); spoken.focusMoved();
            return true;
        }
        private static final String[] CLOCK_STYLES={"Тонкие","Стандарт","Моноширинные"};
        private static final String[] READABILITY = {"Без эффектов", "Тень", "Обводка и тень", "Усиленная обводка"};
        private static final String[] SIZES = {"Маленькие","Средние","Большие"};
        private static final String[] POSITIONS = {"Авто","Центр","Слева сверху","Слева снизу","Справа снизу","Справа сверху"};
        private boolean openOption() {
            Context c = getContext();
            if (screen == PANEL_SETTINGS && focus == 1) return options(WIDTH_STYLES, Prefs.panelFullWidth()?1:0,i->Prefs.setPanelFullWidth(i==1));
            if (screen == PANEL_SETTINGS) return options(SELECTION_STYLES, styleIndex(Prefs.SELECTION_IDS, Prefs.selectionStyle()), i -> Prefs.setSelectionStyle(Prefs.SELECTION_IDS[i]));
            if (screen == WEATHER_HUB) { page(WEATHER_SETTINGS,0); return true; }
            if (screen == WEATHER_SETTINGS) {
                if (focus == 0) { askCity(); return true; }
                else return options(new String[]{"По часам","По дням"}, Prefs.forecast().equals("days") ? 1 : 0, i->Prefs.setForecast(i==1 ? "days" : "hours"));
            }
            if (screen == SAVER_CONTENT) {
                int row = focus + pickScroll;
                if (row == 0) return options(BACKGROUNDS, Prefs.saverBackground(), i -> chooseBackground(true, i));
                if (row == 1) return options(INTERVALS, intervalIndex(), i -> Photos.setSlideSeconds(c, Photos.SLIDES[i]));
                if (row == 2) Photos.setShuffled(c, !Photos.shuffled(c));
                else if (row == 3) return options(SIZES, Prefs.saverClockSize(), Prefs::setSaverClockSize);
                else if (row == 4) return options(POSITIONS, Prefs.saverPosition(), Prefs::setSaverPosition);
                else if (row == 5) Prefs.setSaverClock(!Prefs.saverClock());
                else if (row == 6) Prefs.setSaverDate(!Prefs.saverDate());
                else if (row == 7) Prefs.setSaverWeather(!Prefs.saverWeather());
                else if (row == 8) return options(READABILITY, Prefs.saverReadability(), Prefs::setSaverReadability);


                Prefs.version++;
                invalidate(); return true;
            }
            if (screen == SAVER_SETTINGS && focus + pickScroll == 1) {
                int selected = 1;
                for (int i=0;i<IDLE_SECONDS.length;i++) if (IDLE_SECONDS[i] == Prefs.saverIdleSeconds()) selected = i;
                return options(IDLE_LABELS, selected, i -> Prefs.setSaverIdleSeconds(IDLE_SECONDS[i]));
            }
            if (screen == SAVER_SETTINGS && focus + pickScroll == 2) {
                SaverChoices savers=SaverChoices.discover(getContext());
                return options(savers.labels,savers.selected(getContext()),i->savers.select(getContext(),i));
            }
            if (screen == SAVER_SETTINGS && focus + pickScroll == 3) {
                SaverChoices savers=SaverChoices.discover(getContext());
                if (savers.selected(getContext()) != 0) {
                    savers.openApp(activity);
                    return true;
                }
                page(SAVER_CONTENT, 0); return true;
            }
            if (screen == PICKS && focus == 0) {
                String[] counts = new String[Recs.MAX_CARDS-2];
                for (int i=0;i<counts.length;i++) counts[i]=String.valueOf(i+3);
                return options(counts,Prefs.cards()-3,i->Prefs.setCards(i+3));
            }
            if (screen != HOME_SETTINGS) return false;
            int row = full(focus+pickScroll);
            if (row == PHOTOS_ROW) return options(HOME_BACKGROUNDS, homeBackgroundIndex(),i->chooseBackground(false,HOME_BG_MODES[i]));
            if (row == COIN_ROWS+9) return options(COLORS,Prefs.accent(),Prefs::setAccent);
            if (row == COIN_ROWS+12) return options(PANEL_STYLES,styleIndex(Prefs.PANEL_IDS,Prefs.panelStyle()),i->Prefs.setPanelStyle(Prefs.PANEL_IDS[i]));
            if (row == COIN_ROWS+10) return options(SELECTION_STYLES,styleIndex(Prefs.SELECTION_IDS,Prefs.selectionStyle()),
                    i -> Prefs.setSelectionStyle(Prefs.SELECTION_IDS[i]));
            if (row == COIN_ROWS+11) {
                activity.startActivity(new Intent(activity,RatingSettingsActivity.class)); return true;
            }
            if (row == DARK_UNTIL_ROW) return options(WIDTH_STYLES,Prefs.panelFullWidth()?1:0,i->Prefs.setPanelFullWidth(i==1));
            if (row == DARK_FROM_ROW) return options(new String[]{"0%","25%","50%","75%","100%"}, Math.round(Prefs.intensity()/25f),i->Prefs.setIntensity(i*25));
            if (row == BLUR_ROW) return options(BLURS,Prefs.blur(),Prefs::setBlur);
            if (row == 2) return options(new String[]{"Автоматически","Светлая","Тёмная"},
                    java.util.Arrays.asList(THEMES).indexOf(Prefs.theme()),i->{Prefs.setTheme(THEMES[i]); SleepOverlay.update(c);});
            if (row == FORECAST_ROW) return options(new String[]{"По часам","По дням"}, Prefs.forecast().equals("days") ? 1 : 0,
                    i->Prefs.setForecast(i==1 ? "days" : "hours"));
            if (row == RECENTS_ROW) return options(new String[]{"Выкл.","По двойному нажатию Домой"},
                    java.util.Arrays.asList(RECENTS).indexOf(Prefs.recents()),i->Prefs.setRecents(RECENTS[i]));
            if (row == POWER_ON_ROW) return options(new String[]{"Как на телевизоре","Главный экран",liveButtonValue()},
                    java.util.Arrays.asList(Prefs.POWER_ON).indexOf(Prefs.powerOn()),i->Prefs.setPowerOn(Prefs.POWER_ON[i]));
            if (row == LIVE_BUTTON_ROW) {
                List<String> ids=new ArrayList<>(), names=new ArrayList<>();
                ids.add(""); names.add(Ui.tr("Live TV"));
                for (HomeApps.Item item : HomeApps.allInputs(c)) if (item.inputId != null) { ids.add(item.inputId); names.add(item.label); }
                return options(names.toArray(new String[0]),ids.indexOf(Prefs.liveButton()),i->Prefs.setLiveButton(ids.get(i)));
            }
            if (row == PHOTOS_ROW && !ImmichPhotos.configured(c) && !Photos.files(c).isEmpty())
                return options(new String[]{"Выбрать фотографии","Показывать","Не показывать"},Prefs.photos()?1:2,i->{
                    if(i==0) activity.startActivity(new Intent(activity, PhotosActivity.class)); else Prefs.setPhotos(i==1);
                });
            return false;
        }

        private void openPicker(int which) {
            pickFor = which;
            pickLabels.clear();
            if (which == PICK_CITY) {
                for (String[] city : cities) pickLabels.add(city[0]);
                pickCurrent = -1;
            } else if (which == PICK_LANGUAGE) {
                String[] choices = languageChoices();
                for (String code : choices) {
                    pickLabels.add(code.equals("auto") ? Ui.tr("Automatic") : Ui.languageName(code));
                }
                pickCurrent = java.util.Arrays.asList(choices).indexOf(Prefs.language());
            } else if (which <= PICK_SLEEP) {
                pickCurrent = -1;
                for (int i = 0; i < choices.size(); i++) {
                    pickLabels.add(choices.get(i)[1]);
                    if (choices.get(i)[0].equals(choiceNow)) pickCurrent = i;
                }
            } else {
                pickLabels.addAll(appLabels);
                pickCurrent = appPkgs.indexOf(Prefs.keyApp(Prefs.KEYS[which - 1]));
            }
            int visible = Math.min(PICK_VISIBLE, pickLabels.size());
            int at = Math.max(0, pickCurrent);
            pickScroll = Math.max(0, Math.min(at - 3, pickLabels.size() - visible));
            focus = at - pickScroll;
            screen = PICKER;
        }

        /** A long list (the apps): nine rows at a time, the one in use checked. */
        private void drawPicker(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            String title = pickFor == OPTION ? optionTitle : pickFor == PICK_CITY ? Ui.tr("City")
                    : pickFor == PICK_LANGUAGE ? Ui.tr("Language")
                    : pickFor == PICK_SLEEP ? Ui.tr("Sleep Timer") : pickFor == PICK_PLACE ? Ui.tr("Position")
                    : pickFor == PICK_PHOTOS ? Ui.tr("My Photos") : pickFor == PICK_ALBUM ? Ui.tr("Immich albums")
                    : keyLabels()[pickFor - 1];
            c.drawText(title, LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            int rows = rowCount();
            for (int i = 0; i < rows; i++) {
                int at = pickScroll + i;
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                boolean off = unavailable(i) != null;
                rowLabel.setColor(off ? blend(0x73FFFFFF, 0x73DAFFF8, f) : blend(0xF2FFFFFF, INK, f));
                if (pickFor == OPTION && palette) {
                    Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                    dot.setColor(Accent.EDGE[at]);
                    c.drawCircle(rowRect.right - 100*k, rowRect.centerY(), 15*k, dot);
                }
                // A long name (an Immich album) stops short of the check mark.
                c.drawText(TextUtils.ellipsize(pickLabels.get(at), new TextPaint(rowLabel), rowRect.width() - 130 * k,
                        TextUtils.TruncateAt.END).toString(), rowRect.left + 30 * k, rowRect.centerY() + Ui.halfCap(rowLabel), rowLabel);
                if (off) {
                    rowValue.setColor(blend(0x59FFFFFF, 0x59DAFFF8, f));
                    c.drawText(Ui.tr("Unavailable"), rowRect.right - 30 * k, rowRect.centerY() + Ui.halfCap(rowLabel), rowValue);
                } else if (at == pickCurrent) {
                    float cw = Symbols.width(getContext(), "check", 26 * k);
                    Symbols.draw(getContext(), c, "check", rowRect.right - 30 * k - cw / 2, rowRect.centerY(), 26 * k, blend(0xFFFFFFFF, INK, f));
                }
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            c.drawText(Ui.trf("{i} of {n}", "i", pickScroll + focus + 1, "n", pickLabels.size()) + "  ·  " + Ui.tr("OK picks, Back cancels."),
                    LIST_X * k + 30 * k, hy, hint);
        }

        /** "Some" only when one of the services the TV has is off (one it doesn't have, a typo in hide_services, or one found by name that starts off, doesn't count). */
        private void countServicesOff() {
            someServicesOff = false;
            for (String[] service : Recs.installedServices(getContext())) someServicesOff |= service[0].indexOf('.') < 0 && Prefs.serviceOff(service[0]);
        }

        private void toggleService() {
            int at = pickScroll + focus;
            if (at >= services.size()) return;
            String key = services.get(at)[0];
            Prefs.setServiceOff(key, !Prefs.serviceOff(key));
        }

        /** Picks from: one row per streaming service on the TV, On or Off. */
        private void drawServices(Canvas c) {
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            c.drawText(Ui.tr("Picks from"), LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            int rows = Math.min(PICK_VISIBLE, services.size());
            for (int i = 0; i < rows; i++) {
                float y = (LIST_TOP + 20 + i * (LIST_ROW_H + LIST_ROW_GAP)) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                rowValue.setColor(blend(0xB3FFFFFF, 0xB3DAFFF8, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                String[] service = services.get(pickScroll + i);   // the list scrolls past 9 services, like the pickers
                c.drawText(service[1], rowRect.left + 30 * k, base, rowLabel);
                c.drawText(onOff(!Prefs.serviceOff(service[0])), rowRect.right - 30 * k, base, rowValue);
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * (LIST_ROW_H + LIST_ROW_GAP) + 36) * k;
            c.drawText(services.isEmpty() ? Ui.tr("No streaming apps on this TV.")
                    : Ui.tr("Titles from a service that is off are left out of the picks."),
                    LIST_X * k + 30 * k, hy, hint);
        }

        private void drawList(Canvas c) {
            clampHomeScroll();
            boolean keys = screen == REMOTE_KEYS;
            String[] labels = listLabels();
            String[] values = listValues();
            Paint heading = Ui.text(Ui.displaySemibold, 34 * k, 0xFFFFFFFF);
            String headingText = screen == LAUNCHER_SETTINGS ? "Лаунчер" : screen == TV_SETTINGS ? "Настройки телевизора"
                    : keys ? Ui.tr("Remote Buttons") : screen == POWER ? Ui.tr("Sleep Timer")
                    : screen == PICKS ? Ui.tr("Picks") : screen == HOME_HUB ? "Главный экран" : screen == SAVER_CONTENT ? "Настройки заставки в WPTV" : screen == PANEL_SETTINGS ? "Панель избранного" : screen == HOME_GROUPS ? "Настройки главного экрана" : screen == SAVER_SETTINGS ? "Настройки заставки"
                    : screen == WEATHER_HUB ? "Погода" : screen == WEATHER_SETTINGS ? "Погода" : screen == CURRENCY_SETTINGS ? "Погода" : GROUPS[homeGroup];
            c.drawText(headingText, LIST_X * k + 30 * k, (LIST_TOP - 24) * k, heading);
            float pitch = LIST_ROW_H + LIST_ROW_GAP;
            int from = keys ? 0 : Math.min(pickScroll, Math.max(0, labels.length - rowCount()));
            int rows = keys ? Math.min(labels.length, values.length)
                    : Math.min(rowCount(), Math.min(labels.length, values.length) - from);
            for (int i = 0; i < rows; i++) {
                float y = (LIST_TOP + 20 + i * pitch) * k;
                rowRect.set(LIST_X * k, y, LIST_R * k, y + LIST_ROW_H * k);
                float f = drawRowBackground(c, i);
                rowLabel.setColor(blend(0xF2FFFFFF, INK, f));
                boolean locked = unavailable(i) != null, watchOff = screen == HOME_SETTINGS && full(from + i) == WATCH_ROW && watchLocked();
                if (locked) values[from + i] = Ui.tr("Unavailable");
                rowValue.setColor(blend(locked ? 0x59FFFFFF : 0xB3FFFFFF, locked ? 0x59DAFFF8 : 0xB3DAFFF8, f));
                if (locked || watchOff) rowLabel.setColor(blend(0x73FFFFFF, 0x73DAFFF8, f));
                float base = rowRect.centerY() + Ui.halfCap(rowLabel);
                drawSettingIcon(c,settingsIcon(from+i),f,locked || watchOff);
                float start=rowRect.left+89*k;
                float labelWidth=rowRect.right-start-40*k;
                if (!values[from+i].isEmpty()) labelWidth-=135*k;
                float originalSize=rowLabel.getTextSize();
                float measured=rowLabel.measureText(labels[from+i]);
                if (measured>labelWidth) rowLabel.setTextSize(originalSize*labelWidth/measured);
                c.drawText(labels[from+i],start,base,rowLabel);
                float labelEnd=start+rowLabel.measureText(labels[from+i]);
                rowLabel.setTextSize(originalSize);
                float right = rowRect.right - 30 * k;
                if (screen == HOME_SETTINGS && !locked && full(from + i) == WATCH_ROW) {
                    float cw = Symbols.width(getContext(), "chevron_right", 22 * k);
                    Symbols.draw(getContext(), c, "chevron_right", right - cw / 2, rowRect.centerY(), 22 * k,
                            blend(watchOff ? 0x33FFFFFF : 0x66FFFFFF, watchOff ? 0x33DAFFF8 : 0x99DAFFF8, f));
                    right -= cw + 16 * k;
                }
                // A long value (an update that failed, a city) stops short of its label.
                float room = Math.max(0,right-labelEnd-20*k);
                c.drawText(TextUtils.ellipsize(values[from + i], rowValueFit, room, TextUtils.TruncateAt.END).toString(),
                        right, base, rowValue);
            }
            Paint hint = Ui.text(Ui.regular, 23 * k, 0x8CFFFFFF);
            float hy = (LIST_TOP + 20 + rows * pitch + 36) * k;
            // A list longer than the screen says where we are in it, as the app picker does. Photos say where they come
            // from; on the Sleep Timer screen, the timer and Position open a list on OK.
            String where = rows < labels.length || screen == PANEL_SETTINGS
                    ? Ui.trf("{i} of {n}", "i", from + focus + 1, "n", labels.length) + "  ·  " : "";
            c.drawText(where + (screen == HOME_SETTINGS && full(from + focus) == PHOTOS_ROW ? (ImmichPhotos.configured(getContext())
                    ? Ui.tr("OK chooses where they come from: default, Immich or an album.")
                    : Photos.files(getContext()).isEmpty()
                    ? "Загрузите фото через компаньон WPTV."
                    : "OK — управление фотографиями")
                    : screen == POWER && powerRow() != P_SHOW && unavailable(focus) == null ? "OK — открыть список"
                    : screen == HOME_SETTINGS && full(from + focus) == POWER_ON_ROW && unavailable(focus) == null
                    ? Ui.tr("Only after a full start, not from standby.")
                    : screen == HOME_SETTINGS && full(from + focus) == FOLDERS_ROW ? Ui.tr("In All Apps, hold OK on an app or a folder.")
                    : screen == HOME_SETTINGS && full(from + focus) == BURN_IN_ROW
                    ? Ui.tr("For OLED TVs: the screen shifts a few pixels every 90 seconds.")
                    : screen == HOME_SETTINGS && from + focus == exportRow() ? Ui.tr("OK saves your choices to a file. No keys go in it.")
                    : screen == HOME_SETTINGS && from + focus == importRow() ? Ui.tr("OK restores your choices from that file.")
                    : screen == HOME_SETTINGS && (from + focus == keyRow() || from + focus == watchmodeRow()) ? Ui.tr("OK: send it from your phone, or type it.")
                    : screen == HOME_SETTINGS && from + focus == updatesRow() ? "OK — проверить обновления WPTV на GitHub"
                    : "OK — выбрать     Назад — вернуться"), LIST_X * k + 30 * k, hy, hint);
            if (keys) {
                c.drawText(RemoteKeys.KTC ? Ui.tr("Netflix, YouTube and Prime Video: the TV itself controls those buttons.")
                        : RemoteKeys.SONY ? Ui.tr("Sony default: the button opens what it always did.")
                        : RemoteKeys.VESTEL ? Ui.tr("Vestel default: the button opens what it always did.")
                        : RemoteKeys.PHILIPS_GTV ? Ui.tr("Philips default: the button opens what it always did.")
                        : RemoteKeys.STEM_NETFLIX || RemoteKeys.JVC_SKYWORTH || RemoteKeys.XIAOMI_AFKR0
                        ? Ui.tr("The other buttons: the TV itself controls them.")
                        : RemoteKeys.XIAOMI ? Ui.tr("Xiaomi default: the button opens what it always did.")
                        : RemoteKeys.HISENSE ? Ui.tr("Netflix: the TV itself controls that button.")
                        : RemoteKeys.GOOGLE_STREAMER ? Ui.tr("The other buttons: the TV itself controls them.")
                        : RemoteKeys.ONN ? Ui.tr("onn default: the button opens what it always did.")
                        : RemoteKeys.supported() ? Ui.tr("Disney and Globoplay: the TV itself controls those buttons.")
                        : Ui.tr("TCL remote buttons: on this TV they work as always."), LIST_X * k + 30 * k, hy + 38 * k, hint);
                // No key service on this TV (RemoteKeys.FILTER_SAFE): inside other apps the buttons do nothing.
                if (!RemoteKeys.FILTER_SAFE) c.drawText(Ui.tr("On this TV they work on WPTV's home screen only."),
                        LIST_X * k + 30 * k, hy + 76 * k, hint);
            }
        }

        /**
         * USB or wireless debugging is on (Developer options); an unreadable setting counts as on, so it never blocks.
         * Wireless alone is enough where `adb tcpip 5555` opened the port (Chromecast with Google TV, #195).
         */
        private static boolean debuggingOn(Context c) {
            android.content.ContentResolver r = c.getContentResolver();
            return android.provider.Settings.Global.getInt(r, android.provider.Settings.Global.ADB_ENABLED, 1) != 0
                    || android.provider.Settings.Global.getInt(r, "adb_wifi_enabled", 0) != 0;
        }

        private boolean probing;   // one look at the port at a time: a second OK meanwhile opens no second dialog

        /**
         * The settings say debugging is off: the dialog only if port 5555 is closed too (firmware whose ADB listens
         * with the setting off still switches, and *Original* must never be held back by a setting). Off the UI thread.
         */
        private void switchOrAsk(String mode) {
            if (probing) return;
            probing = true;
            new Thread(() -> {
                boolean open = Adb.listening();
                post(() -> {
                    probing = false;
                    if (!isAttachedToWindow()) return;   // the screen closed meanwhile: no dialog on a gone window
                    if (!open) askDebugging();
                    else if (screen == HOME_CHOICE && !busy()) startSwitch(mode);
                });
            }, "AdbPort").start();
        }

        private boolean debuggingAsked; // once per Settings screen: Cancel isn't asked again until it opens anew

        /**
         * In WPTV mode with debugging off and port 5555 closed, the boot check, an update's check, *Original*
         * and the watchdog can't reach the TV's ADB: offered here too, not only when a mode is chosen (a Yandex TV
         * updated with it off got only "Couldn't check WPTV").
         */
        private void checkDebugging() {
            Context c = getContext();
            if (debuggingAsked || HomeMode.AMAZON || HomeMode.phone(c) || busy() || debuggingOn(c)) return;
            if (!HomeMode.FREE.equals(state.optString("mode"))) return;
            debuggingAsked = true;
            new Thread(() -> {
                boolean open = Adb.listening();
                post(() -> {
                    if (!open && isAttachedToWindow() && running) askDebugging(Ui.tr("WPTV checks the home screen and brings back the original through the TV's own debugging. Turn on USB debugging in Developer options."));
                });
            }, "AdbPort").start();
        }

        private void startSwitch(String mode) {
            requestedAt = HomeMode.request(getContext(), mode);
            pendingAt = SystemClock.uptimeMillis();
            stalled = false;
            screen = MAIN;
            focus = 0;
            for (Spring s : pop) s.snap(0);
            invalidate();
            spoken.focusMoved();
        }

        /** Debugging is off: offers the TV's Developer options, where it is turned on. */
        private void askDebugging() {
            askDebugging(Ui.tr("WPTV changes the home screen through the TV's own debugging. Turn on USB debugging in Developer options, then come back and choose again."));
        }

        private void askDebugging(String message) {
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Ui.tr("USB debugging is off"))
                    .setMessage(message)
                    .setPositiveButton(Ui.tr("Developer options"), (d, which) -> openDeveloperOptions())
                    .setNegativeButton(Ui.tr("Cancel"), null)
                    .show();
        }

        /**
         * The TV's Developer options. Some hide them in their settings and still open them by the standard request (a
         * Yandex TV, YNDX-00092); where nothing answers, About, where pressing Build seven times shows them.
         */
        private void openDeveloperOptions() {
            Context c = getContext();
            try {
                c.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                AppLog.w("no Developer options to open: " + e.getMessage());
            }
            try {
                c.startActivity(new Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Toast.makeText(c, Ui.tr("Press Build seven times to show Developer options."), Toast.LENGTH_LONG).show();
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                Toast.makeText(c, Ui.tr("This TV doesn't open its Developer options."), Toast.LENGTH_LONG).show();
            }
        }

        private void activate() {
            Context c = getContext();
            if (tellWhy()) return;
            if (screen == MAIN) {
                switch (focus) {
                    case 0: page(LAUNCHER_SETTINGS,0); break;
                    case 1: page(HOME_HUB,0); break;
                    case 2: activity.startActivity(new Intent(activity,ButtonMapperActivity.class)); break;
                    case 3: page(TV_SETTINGS,0); break;
                    case 4: activity.startActivity(new Intent(activity,IptvPlaylistsActivity.class)); break;
                    case 5: activity.startActivity(new Intent(activity,SpeedTestActivity.class)); break;
                    case 6: updateNow(); break;
                    case 7: exportSettings(); break;
                    case 8: askImport(); break;
                }
                invalidate();
                return;
            }
            if (screen == LAUNCHER_SETTINGS) {
                switch (focus) {
                    case 0:
                        if (!busy()) {
                            homeTaken=freeActive() && HomeMode.homeIsTheirs(c);
                            page(HOME_CHOICE,freeActive()?0:1);
                        }
                        break;
                    case 1: activity.openDisabledContent(); break;
                    case 2: activity.startActivity(new Intent(activity,PermissionsActivity.class)); break;
                    case 3: activity.startActivity(new Intent(activity,KeyboardSettingsActivity.class)); break;
                    case 4: activity.startActivity(new Intent(activity,CompanionReceiverActivity.class)); break;
                    case 5: updateNow(); break;
                    case 6: exportSettings(); break;
                    case 7: askImport(); break;
                }
                invalidate();
                return;
            }
            if (screen == TV_SETTINGS) {
                if (focus==0) HomeApps.open(activity,HomeApps.tvSettings(),null);
                else openInputsEditor();
                return;
            }
            if (screen == HOME_HUB) {
                page(focus == 0 ? HOME_GROUPS : SAVER_SETTINGS, 0);
                return;
            }
            if (screen == HOME_GROUPS) {
                homeGroup = focus;
                if(homeGroup==1){page(WEATHER_SETTINGS,0);return;}
                if(homeGroup==2){activity.startActivity(new android.content.Intent(activity,WidgetSettingsActivity.class));return;}
                if(homeGroup==5){openShelfEditor(true);return;}
                if(homeGroup==6){openShelfEditor(false);return;}
                page(HOME_SETTINGS,0);
                if (homeGroup == 3) { watchApps = null; scanWatchApps(); }
                return;
            }
            if (screen == SAVER_SETTINGS && focus + pickScroll == 0) {
                SaverChoices savers=SaverChoices.discover(getContext());
                if (savers.selected(getContext()) == 0) { pause(); activity.showPreview(); }
                else savers.preview(getContext());
                return;
            }
            if (screen == PICKER && pickFor == OPTION) {
                int index = pickScroll + focus;
                returnOption();
                applyOption.accept(index);
                whyRows = null;
                invalidate();
                return;
            }
            if (openOption()) return;
            if (screen == HOME_CHOICE) {
                boolean wantFree = focus == 0;
                // WPTV again while a launcher they installed holds Home: the switch takes it back.
                boolean already = wantFree ? freeActive() && !homeTaken
                        : HomeMode.ORIGINAL.equals(state.optString("mode", HomeMode.ORIGINAL));
                // Fire TV's switch needs no ADB (the key service and the state file, #539): never this dialog there.
                if (!already && !busy() && !HomeMode.AMAZON && !debuggingOn(c)) {
                    // Both ways go through the TV's own debugging: with it off the switch can only fail.
                    switchOrAsk(wantFree ? HomeMode.FREE : HomeMode.ORIGINAL);
                    return;
                }
                if (!already && !busy()) {
                    requestedAt = HomeMode.request(c, wantFree ? HomeMode.FREE : HomeMode.ORIGINAL);
                    pendingAt = SystemClock.uptimeMillis();
                    stalled = false;
                }
                screen = MAIN;
                focus = 0;
            } else if (screen == PICKER && pickFor == PICK_CITY) {
                String[] city = cities.get(pickScroll + focus);
                Prefs.setCity(city[1], city[2], city[3]);
                HomeData.get(c).settingsChanged();
                if (Prefs.city() != null && screen == PICKER && weatherCityPicker) { weatherCityPicker = false; page(WEATHER_SETTINGS, 0); }
                else showSettingsRow(shownRow(CITY_ROW));
            } else if (screen == PICKER && (pickFor == PICK_PHOTOS || pickFor == PICK_ALBUM)) {
                pickPhotoSource();
            } else if (screen == PICKER && pickFor <= PICK_SLEEP) {
                pickPower();
            } else if (screen == PICKER && pickFor == PICK_LANGUAGE) {
                Prefs.setLanguage(languageChoices()[pickScroll + focus]);
                SleepOverlay.update(c);   // the pill speaks it too
                focus = 0;
                pickScroll = 0;
                screen = HOME_SETTINGS;
            } else if (screen == PICKER) {
                int at = pickScroll + focus;
                Prefs.setKeyApp(Prefs.KEYS[pickFor - 1], appPkgs.get(at));
                HomeMode.ensureRemoteService(c, 3_000);
                focus = pickFor - 1;
                screen = REMOTE_KEYS;
            } else if (screen == SHELF_EDIT) {
                toggleShelfApp();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == WATCH_APPS) {
                toggleWatchApp();
                invalidate();
                return;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == WATCH_ROW) {
                if (watchLocked()) return;
                openWatchApps();
            } else if (screen == REMOTE_KEYS) {
                openPicker(focus + 1);
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == CITY_ROW) {
                askCity();
                return;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == PHOTOS_ROW && ImmichPhotos.configured(getContext())) {
                openPhotoSources();
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == PHOTOS_ROW) {
                // My Photos: each one, its place, in the screensaver or not, the home screen's (PhotosActivity)
                if (!Photos.files(getContext()).isEmpty()) activity.startActivity(new Intent(activity, PhotosActivity.class));
                return;
            } else if (screen == HOME_SETTINGS && pickScroll + focus == exportRow()) {
                exportSettings();
                return;
            } else if (screen == HOME_SETTINGS && pickScroll + focus == importRow()) {
                askImport();
                return;
            } else if (screen == HOME_SETTINGS && pickScroll + focus == updatesRow()) {
                updateNow();
                return;
            } else if (screen == HOME_SETTINGS && (pickScroll + focus == keyRow() || pickScroll + focus == watchmodeRow())) {
                openKeyScreen(pickScroll + focus == watchmodeRow());
            } else if (screen == TMDB_KEY) {
                activateKey();
                invalidate();
                spoken.focusMoved();
                return;
            } else if (screen == HOME_SETTINGS && full(pickScroll + focus) == PICKS_ROW) {
                countServicesOff();
                screen = PICKS;
                pickScroll = 0;   // this list is short: it draws from row 0
                focus = 0;
            } else if (screen == PICKS && focus == 1) {
                services.clear();
                services.addAll(Recs.installedServices(c));
                screen = PICK_FROM;
                pickScroll = 0;
                focus = 0;
            } else if (screen == PICK_FROM) {
                toggleService();
                invalidate();
                return;
            } else if (screen == POWER) {
                activatePower();
            } else if (screen == PICKS && focus == kinoriumRow()) {
                connectKinorium();
                return;
            } else if (screen == PICKS && focus == traktRow()) {
                traktOk();
                invalidate();
                return;
            } else if (screen == PICKS) {
                adjust(1);
                invalidate();
                return;
            } else if (screen == HOME_SETTINGS) {
                adjust(1);
                invalidate();
                return;
            } else if (focus == 0) {
                page(HOME_HUB,0);
            } else if (focus == 1) {
                openShelfEditor(false);
            } else if (focus == 2) {
                openShelfEditor(true);
            } else if (focus == 3) {
                openInputsEditor();
            } else if (focus == 4) {
                activity.startActivity(new Intent(activity, ButtonMapperActivity.class));
                return;
            } else if (focus == 6) {
                activity.startActivity(new Intent(activity, IptvPlaylistsActivity.class));
                return;
            } else if (focus == 7) {
                activity.startActivity(new Intent(activity, CompanionReceiverActivity.class));
                return;
            } else if (focus == 10) {
                activity.startActivity(new Intent(activity, PermissionsActivity.class));
                return;
            } else if (focus == 9) {
                activity.startActivity(new Intent(activity, KeyboardSettingsActivity.class));
                return;
            } else if (focus == 8) {
                activity.startActivity(new Intent(activity, SpeedTestActivity.class));
                return;
            } else {
                // As the drawer's TV Settings: where nothing answers the standard request (an HY300 Pro+ in WPTV
                // mode, #379), Android TV's own settings, and never a crash.
                HomeApps.open(activity, HomeApps.tvSettings(), null);
            }
            for (Spring s : pop) s.snap(0);
            invalidate();
            spoken.focusMoved();
        }
    }
}

