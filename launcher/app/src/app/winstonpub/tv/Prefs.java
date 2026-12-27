package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Settings changed on the TV itself (WPTV > Settings). config.properties only gives the first
 * values; anything the user changes here wins. Read from the :home process (home screen, screensaver, settings).
 */
final class Prefs {
    private Prefs() {}

    /** Remote keys we handle, with the app each opens until the user picks another. Codes read from the TCL's log. */
    static final int KEY_NETFLIX = 4062, KEY_YOUTUBE = 190, KEY_PRIME = 4099, KEY_TCL_CHANNEL = 4020;
    /** TCL's Settings button: NOTIFICATION, which only Google TV's home app (off in our mode) answers. */
    static final int KEY_TCL_SETTINGS = KeyEvent.KEYCODE_NOTIFICATION;
    /** A TCL Settings button's value that opens our quick settings panel over what's playing. */
    static final String QUICK_PANEL = HomeMode.PKG + "#panel";
    /** The Netflix button on Vestel TVs and Formovie projectors: STEM_1, which the TV hands to its Netflix key receiver (dumpsys window policy). */
    static final int KEY_STEM_NETFLIX = KeyEvent.KEYCODE_STEM_1;
    /**
     * Vestel's YouTube button: TV_INPUT_COMPOSITE_1, a global key MediaTek's hot-key receiver turns into YouTube. That
     * receiver stays on in our mode, so the key is left to it until an app is picked: only one remote was read, and on
     * another Vestel-made TV the same code may be another button.
     */
    static final int KEY_VESTEL_YOUTUBE = KeyEvent.KEYCODE_TV_INPUT_COMPOSITE_1;
    /** Vestel's Prime Video and Google Play buttons: the same receiver's TV_INPUT_COMPONENT_1 and _2. Left to it by default. */
    static final int KEY_VESTEL_PRIME = KeyEvent.KEYCODE_TV_INPUT_COMPONENT_1, KEY_VESTEL_PLAY = KeyEvent.KEYCODE_TV_INPUT_COMPONENT_2;
    /** KTC's (NextStar) Tabii button: BUTTON_8, which the TV hands to its hot-key receiver (its log: "keycode = 195"). */
    static final int KEY_KTC_TABII = KeyEvent.KEYCODE_BUTTON_8;
    /** Xiaomi's Mi button: BUTTON_4, which the TV hands to its GlobalKeyReceiver for PatchWall (its log: "keyCode = 191"). */
    static final int KEY_MI = KeyEvent.KEYCODE_BUTTON_4;
    /** Xiaomi's PatchWall button: BUTTON_5, which the TV hands to the same receiver to open PatchWall (its log: "192"). */
    static final int KEY_XIAOMI_PATCHWALL = KeyEvent.KEYCODE_BUTTON_5;
    /** Sony's app buttons, as SONY_KEY + scan code (read from a BRAVIA's log; the key codes are shared). */
    static final int SONY_KEY = 100_000;
    static final int KEY_SONY_CORE = SONY_KEY + 496, KEY_SONY_NETFLIX = SONY_KEY + 583, KEY_SONY_DISNEY = SONY_KEY + 491,
            KEY_SONY_PRIME = SONY_KEY + 490, KEY_SONY_YOUTUBE = SONY_KEY + 485, KEY_SONY_CRUNCHYROLL = SONY_KEY + 507,
            KEY_SONY_PLAY = SONY_KEY + 587;   // the Google Play button of older remotes: BUTTON_8 (BRAVIA 4K UR3, Android 10)
    /** The SonyLIV button of the BRAVIA VU31's remote (India, Google TV 14), a key code of its own (#395). */
    static final int KEY_SONY_LIV = 3004;
    /** The gear on Sony's Google TV remotes (BRAVIA 8 II): NOTIFICATION, which only launcherx's dashboard answers. */
    static final int KEY_SONY_SETTINGS = KeyEvent.KEYCODE_NOTIFICATION;

    /**
     * A Sony app button by scan code. The BRAVIA VU31's remote (Google TV 14, #395) sends other codes for the same
     * buttons: BUTTON_4 with 758 for Netflix, BUTTON_2 with 652 for Prime Video, BUTTON_15 with 653 for YouTube.
     */
    static int sonyKey(int scanCode) {
        switch (scanCode) {
            case 758: return KEY_SONY_NETFLIX;
            case 652: return KEY_SONY_PRIME;
            case 653: return KEY_SONY_YOUTUBE;
            default: return SONY_KEY + scanCode;
        }
    }
    /**
     * Xiaomi's app buttons (remotes sold in Russia), handed to its hot-key receiver (its log: "dealWithHotkey
     * keycode:199"). None has a default here: "Xiaomi default" (empty) leaves the key to the TV.
     */
    static final int KEY_XIAOMI_OKKO = KeyEvent.KEYCODE_BUTTON_13, KEY_XIAOMI_VK = KeyEvent.KEYCODE_BUTTON_1,
            KEY_XIAOMI_RUTUBE = KeyEvent.KEYCODE_BUTTON_16, KEY_XIAOMI_KION = KeyEvent.KEYCODE_BUTTON_11,
            KEY_XIAOMI_WINK = KeyEvent.KEYCODE_BUTTON_10, KEY_XIAOMI_IVI = KeyEvent.KEYCODE_BUTTON_12;
    /**
     * Xiaomi's MiTV-AFKR0 remote (see RemoteKeys.XIAOMI_AFKR0): the button marked "Mi TV+" is BUTTON_5, the PatchWall
     * one; Netflix is BUTTON_6 (key 416 in its keylayout), Prime Video BUTTON_7 and YouTube BUTTON_16, the code the
     * MiTV-M… remotes use for Rutube, which this remote doesn't have.
     */
    static final int KEY_XIAOMI_NETFLIX = KeyEvent.KEYCODE_BUTTON_6, KEY_XIAOMI_PRIME = KeyEvent.KEYCODE_BUTTON_7,
            KEY_XIAOMI_YOUTUBE = KeyEvent.KEYCODE_BUTTON_16;
    /**
     * Hisense's buttons (Q6N, MediaTek, Android TV 12 tested; read from the key filter): global keys for Google TV's
     * home app (launcherx), or Hisense's 607 for Disney+. The gear sends NOTIFICATION; ALL_APPS (284) and PROFILE_SWITCH
     * (288) are API 28/29 names, so numbers here.
     */
    static final int KEY_HISENSE_PRIME = 295, KEY_HISENSE_YOUTUBE = KeyEvent.KEYCODE_BUTTON_3, KEY_HISENSE_DISNEY = 607,
            KEY_HISENSE_APPS = 284, KEY_HISENSE_SETTINGS = KeyEvent.KEYCODE_NOTIFICATION, KEY_HISENSE_PROFILE = 288;
    /**
     * Philips' Google TV remote (RemoteKeys.PHILIPS_GTV), read on a 65OLED910 (#437): TP Vision's own numbers, as the
     * TV reports them (GLOBAL_FUNCTION 811, LOCAL_OTT1 816, NETFLIX 475, YOUTUBE 781, AMAZON_PRIME_VIDEO 788). The
     * 32PHG6918's remote sends other codes for the same buttons: PhilipsRemote.row turns them into these.
     */
    static final int KEY_PHILIPS_SETTINGS = PhilipsRemote.SETTINGS, KEY_PHILIPS_APPS = PhilipsRemote.APPS,
            KEY_PHILIPS_GUIDE = PhilipsRemote.GUIDE, KEY_PHILIPS_NETFLIX = PhilipsRemote.NETFLIX,
            KEY_PHILIPS_YOUTUBE = PhilipsRemote.YOUTUBE, KEY_PHILIPS_PRIME = PhilipsRemote.PRIME;
    /** Google TV Streamer's Vendor_18d1_Product_9451.kl; MACRO_1 (313) was added in API 34. */
    static final int KEY_GOOGLE_YOUTUBE = KeyEvent.KEYCODE_BUTTON_3, KEY_GOOGLE_NETFLIX = KeyEvent.KEYCODE_BUTTON_4,
            KEY_GOOGLE_CUSTOM = 313;
    /**
     * The onn remote (Vendor_0957_Product_0031.kl; onn 4K Pro, Google TV 14): HID usages 0x77 to 0x7A. YouTube goes to
     * launcherx (off in our mode); Netflix, Disney+ and Paramount+ to droidlogic's and gretzky's receivers. Free TV is
     * usage 0x187, KEYCODE_FEATURED_APP_1 (297, public since API 33: a number here, since minSdk is 26), also for
     * launcherx: without the filter it does nothing in our mode.
     */
    static final int KEY_ONN_YOUTUBE = KeyEvent.KEYCODE_BUTTON_3, KEY_ONN_NETFLIX = KeyEvent.KEYCODE_BUTTON_4,
            KEY_ONN_DISNEY = KeyEvent.KEYCODE_BUTTON_9, KEY_ONN_PARAMOUNT = KeyEvent.KEYCODE_BUTTON_10,
            KEY_ONN_FREE_TV = 297;
    /** A button's value that opens this home screen's All Apps. */
    static final String ALL_APPS = HomeMode.PKG + "#all";
    /**
     * The JVC G24's (Skyworth) Inputs button, one key here whichever way it comes (BUTTON_16 with scan code 383 or 79,
     * or BUTTON_14 with 240: SkyworthRemote.shortcut), and its gear, NOTIFICATION; TV_SHORTCUTS and QUICK_SETTINGS
     * are the values that open the TV's input list and our Quick Settings panel.
     */
    static final int KEY_JVC_SHORTCUT = 200_383, KEY_JVC_SETTINGS = KeyEvent.KEYCODE_NOTIFICATION;
    static final String TV_SHORTCUTS = HomeMode.PKG + "#tvshortcuts";
    static final String QUICK_SETTINGS = HomeMode.PKG + "#quicksettings";
    /** A button's value that steps the sleep timer through SleepSteps' times (5 to 90 minutes, then off; #401). */
    static final String SLEEP_TIMER = HomeMode.PKG + "#sleep";
    static final int[] KEYS = RemoteKeys.CHROMECAST_SABRINA ? new int[] {SabrinaRemote.KEY_YOUTUBE}
            : RemoteKeys.GOOGLE_STREAMER
            ? new int[] {KEY_GOOGLE_YOUTUBE, KEY_GOOGLE_NETFLIX, KEY_GOOGLE_CUSTOM}
            : RemoteKeys.ONN ? new int[] {KEY_ONN_YOUTUBE, KEY_ONN_NETFLIX, KEY_ONN_DISNEY, KEY_ONN_PARAMOUNT,
                    KEY_ONN_FREE_TV}
            : RemoteKeys.JVC_SKYWORTH ? new int[] {KEY_JVC_SHORTCUT, KEY_JVC_SETTINGS}
            : RemoteKeys.PHILIPS_GTV ? new int[] {KEY_PHILIPS_SETTINGS, KEY_PHILIPS_APPS, KEY_PHILIPS_GUIDE, KEY_PHILIPS_NETFLIX,
                    KEY_PHILIPS_YOUTUBE, KEY_PHILIPS_PRIME}
            : RemoteKeys.HISENSE ? new int[] {KEY_HISENSE_PRIME, KEY_HISENSE_YOUTUBE, KEY_HISENSE_DISNEY,
                    KEY_HISENSE_APPS, KEY_HISENSE_SETTINGS, KEY_HISENSE_PROFILE}
            : RemoteKeys.SONY
            ? new int[] {KEY_SONY_CORE, KEY_SONY_NETFLIX, KEY_SONY_DISNEY, KEY_SONY_PRIME, KEY_SONY_YOUTUBE, KEY_SONY_CRUNCHYROLL,
                    KEY_SONY_PLAY, KEY_SONY_LIV, KEY_SONY_SETTINGS}
            : RemoteKeys.VESTEL ? new int[] {KEY_STEM_NETFLIX, KEY_VESTEL_YOUTUBE, KEY_VESTEL_PRIME, KEY_VESTEL_PLAY}
            : RemoteKeys.STEM_NETFLIX ? new int[] {KEY_STEM_NETFLIX}
            : RemoteKeys.KTC ? new int[] {KEY_KTC_TABII}
            : RemoteKeys.XIAOMI_PATCHWALL_ONLY ? new int[] {KEY_XIAOMI_PATCHWALL}
            : RemoteKeys.XIAOMI_AFKR0 ? new int[] {KEY_XIAOMI_PATCHWALL, KEY_XIAOMI_NETFLIX, KEY_XIAOMI_PRIME,
                    KEY_XIAOMI_YOUTUBE}
            : RemoteKeys.XIAOMI ? new int[] {KEY_MI, KEY_YOUTUBE, KEY_XIAOMI_PATCHWALL, KEY_XIAOMI_OKKO, KEY_XIAOMI_VK,
                    KEY_XIAOMI_RUTUBE, KEY_XIAOMI_KION, KEY_XIAOMI_WINK, KEY_XIAOMI_IVI}
            : new int[] {KEY_NETFLIX, KEY_YOUTUBE, KEY_PRIME, KEY_TCL_CHANNEL, KEY_TCL_SETTINGS};

    /** Bumped by every change: screens compare it to know when to redraw. */
    static volatile int version;

    private static Context app;

    static void init(Context c) {
        app = c.getApplicationContext();
        if (sp().getInt("homeBackgroundMode", -1) == 1
                || (sp().getInt("homeBackgroundMode", -1) < 0 && Photos.homeOff(app))) {
            sp().edit().putInt("homeBackgroundMode", 0).putBoolean("phoneWallpaper", true).commit();
            Photos.setHomeOff(app, false);
        }
        if (sp().getBoolean("nowPlaying", false)) {
            sp().edit().putBoolean("nowPlaying", false).commit();
            HomeMode.nowPlayingAccess(app);
        }
        migrateKeys();   // before anything reads the button choices
        Ui.applyLanguage();   // the language picked on the TV, now that it can be read
    }

    /** The TV's own 12/24-hour setting (Settings → System → Date & time). */
    static boolean clock24() {
        return app != null && android.text.format.DateFormat.is24HourFormat(app);
    }

    /** "auto" (the TV's own 12/24-hour setting), "24" or "12". */
    static String clockFormat() { return "24"; }

    static void setClockFormat(String v) { put("clock", v); }

    /** The app's context in this process (null before App.onCreate). */
    static Context context() {
        return app;
    }

    private static SharedPreferences sp() {
        return app.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** For Backup, which exports and imports the person's choices: it writes only what it has checked. */
    static SharedPreferences store() {
        return sp();
    }

    /** Backup wrote settings behind the setters' backs: the screens read them again. */
    static void changed() {
        version++;
    }

    /** Whether Remote Buttons has ever been saved (else every key does its default). */
    static boolean hasSavedKeys() {
        return keysFile().exists();
    }

    /**
     * Reads the file again if another process changed it. On Android 11 the screensaver runs in the main process
     * (ScreensaverAlone), which otherwise keeps the values it first read, whatever the settings screen in :home saves.
     */
    @SuppressWarnings("deprecation")
    static void reload() {
        String before = language();
        app.getSharedPreferences("settings", Context.MODE_MULTI_PROCESS);
        version++;
        if (!language().equals(before)) Ui.applyLanguage();
    }

    private static void put(String key, String value) {
        sp().edit().putString(key, value).apply();
        version++;
    }

    private static void put(String key, int value) {
        sp().edit().putInt(key, value).apply();
        version++;
    }

    private static void put(String key, boolean value) {
        sp().edit().putBoolean(key, value).apply();
        version++;
    }

    /**
     * Without bumping `version`: a new version makes the home screen start over (and fetch the weather and prices
     * again). Continue Watching's lists don't need that: the home screen reads them on every return (reload).
     */
    private static void putQuietly(String key, Set<String> value) {
        sp().edit().putStringSet(key, new HashSet<>(value)).apply();
    }

    // MARK: - Language and units

    /** "auto" or a language code as picked ("pt", "fr", "zh-CN"…); Ui.applyLanguage finds its catalogue. */
    static String language() { return "ru"; }

    static String kinoriumNick() {
        String id=sp().getString("kinoriumNick", "");
        return id.matches("[1-9][0-9]{0,17}") ? id : "";
    }
    static void setKinoriumNick(String nick) { put("kinoriumNick", nick); }

    static void setLanguage(String v) { put("language", v); Ui.applyLanguage(); }

    /** "auto", "C" or "F". */
    static String temperature() { return "C"; }

    static void setTemperature(String v) { put("temperature", v); }

    /** Picks per tab on the home screen: 3 (as it always was) up to Recs.MAX_CARDS. */
    static int cards() {
        SharedPreferences prefs = sp();
        if (!prefs.getBoolean("cards10Migrated", false)) {
            int old = prefs.getInt("cards", 20);
            prefs.edit().putInt("cards", old == 20 ? 10 : old).putBoolean("cards10Migrated", true).apply();
        }
        return Math.max(3, Math.min(Recs.MAX_CARDS, prefs.getInt("cards", 10)));
    }

    static void setCards(int n) { put("cards", n); }

    // 0 hides ratings, 1 Kinopoisk, 4 Kinorium, 5 TVmaze.
    static int ratingSource() {
        int value=sp().getInt("ratingSource",1);
        return value==0 || value==1 || value==4 || value==5 ? value : 1;
    }
    static void setRatingSource(int source) {
        if(source==0 || source==1 || source==4 || source==5) put("ratingSource",source);
    }

    static String ratingOrder() { return sp().getString("ratingOrder","1,4,5"); }
    static void setRatingOrder(String s) { put("ratingOrder",s); }
    static boolean ratingFallback() { return sp().getBoolean("ratingFallback",true); }
    static void setRatingFallback(boolean b) { put("ratingFallback",b); }
    static boolean ratingMultiple() { return sp().getBoolean("ratingMultiple",true); }
    static void setRatingMultiple(boolean b) { put("ratingMultiple",b); }
    static int ratingSize() { return Math.max(0,Math.min(2,sp().getInt("ratingSize",1))); }
    static void setRatingSize(int n) { put("ratingSize",n); }
    static int ratingCorner() { return Math.max(0,Math.min(3,sp().getInt("ratingCorner",1))); }
    static void setRatingCorner(int n) { put("ratingCorner",n); }
    static int[] ratingSources() {
        int primary=ratingSource();
        if(primary==0) return new int[0];
        java.util.LinkedHashSet<Integer> ids=new java.util.LinkedHashSet<>();
        ids.add(primary);
        for(String s:ratingOrder().split(",")) {
            try { int n=Integer.parseInt(s); if(n==1 || n==4 || n==5) ids.add(n); }
            catch(NumberFormatException ignored) {}
        }
        int[] out=new int[ids.size()]; int i=0;
        for(int n:ids) out[i++]=n;
        return out;
    }

    /** Exclude animation wherever the source supplies genre information. */
    static boolean hideAnimation() { return true; }

    static void setHideAnimation(boolean hide) { put("hideAnimation", hide); }

    // MARK: - Picks from

    private static String offList;
    private static int offListAt = -1;

    /** The services (Recs' keys: "netflix", "prime"...) whose titles are left out of the picks, as ",a,b,". */
    private static String offServices() {
        if (offList == null || offListAt != version) {
            String saved = sp().getString("servicesOff", null);
            if (saved == null) saved = hideServices();   // not chosen on the TV yet
            offList = saved.isEmpty() ? "," : "," + saved + ",";
            offListAt = version;
        }
        return offList;
    }

    /** What hide_services in config.properties says, written as the saved list is: "a,b". */
    static String hideServices() {
        StringBuilder first = new StringBuilder();
        for (String key : Config.HIDE_SERVICES.split(",")) {
            key = key.trim().toLowerCase(Locale.ROOT);
            if (!key.isEmpty()) first.append(first.length() > 0 ? "," : "").append(key);
        }
        return first.toString();
    }

    /** A service found by its app's name is keyed by its package, and is off until switched on. */
    private static boolean byName(String key) {
        return key.indexOf('.') >= 0;
    }

    private static String onServices() {
        String saved = sp().getString("servicesOn", "");
        return saved.isEmpty() ? "," : "," + saved + ",";
    }

    static boolean serviceOff(String key) {
        if (key == null) return false;
        return byName(key) ? !onServices().contains("," + key + ",") : offServices().contains("," + key + ",");
    }

    static void setServiceOff(String key, boolean off) {
        if (byName(key)) {
            String on = onServices().replace("," + key + ",", ",");
            if (!off) on += key + ",";
            put("servicesOn", on.length() > 1 ? on.substring(1, on.length() - 1) : "");
            return;
        }
        String list = offServices();
        list = off ? (serviceOff(key) ? list : list + key + ",") : list.replace("," + key + ",", ",");
        put("servicesOff", list.length() > 1 ? list.substring(1, list.length() - 1) : "");
    }

    /** "auto" (dark from sunset to sunrise), "light" or "dark". */
    // Transient values used only while browsing the settings preview in this process.
    static int previewIntensity = -1;
    static int intensity() {
        return Math.max(0, Math.min(100, previewIntensity >= 0 ? previewIntensity : sp().getInt("themeIntensity", 100)));
    }
    static void setIntensity(int value) { put("themeIntensity", Math.max(0, Math.min(100, value))); }
    static String previewTheme;
    static int previewAccent = -1;
    static int previewFullWidth = -1;
    static boolean panelFullWidth() { return previewFullWidth>=0 ? previewFullWidth==1 : sp().getBoolean("panelFullWidth",false); }
    static void setPanelFullWidth(boolean value) { put("panelFullWidth",value); }
    static String theme() {
        return "dark";
    }

    static void setTheme(String v) { put("theme", v); }

    /** Color used for the focus highlight in Settings. */
    static final int CLASSIC = 0, CINEMA = 1, LIBRARY = 2;
    static int homeLayout() {
        return CINEMA;
    }
    static void setHomeLayout(int value) { put("homeLayout", value == CINEMA ? CINEMA : CLASSIC); }

    static int accent() { return Math.max(0, Math.min(Accent.FILL.length - 1, previewAccent >= 0 ? previewAccent : sp().getInt("settingsAccent", 0))); }
    static void setAccent(int v) { put("settingsAccent", v); }

    /** Wi-Fi/Ethernet, Bluetooth and USB icons at the top-left of the home screen. */
    static boolean statusIcons() { return sp().getBoolean("statusicons", false); }
    static void setStatusIcons(boolean on) { put("statusicons", on); }
    /** Burn-in protection (BurnIn): the home screen and the settings step a few pixels every 90 s. Off until turned on. */
    static boolean burnIn() { return sp().getBoolean("burnin", false); }
    static void setBurnIn(boolean on) { put("burnin", on); }

    /** The drawer's Bluetooth audio group: paired speakers and headphones, connected or not (off by default). */
    static boolean bluetoothAudio() { return sp().getBoolean("bluetoothaudio", false); }
    static void setBluetoothAudio(boolean on) { put("bluetoothaudio", on); }

    /** Background blur: 0 low, 1 medium (how it always was), 2 high. */
    static int blur() { return Math.max(0, Math.min(3, sp().getInt("backgroundBlurLevel", sp().getInt("blur", 1) + 1))); }

    static void setBlur(int v) { put("backgroundBlurLevel", v); }

    // MARK: - City

    static String city() { return sp().getString("city", "Челябинск").trim(); }
    static String latitude() { return sp().getString("latitude", "55.1644"); }
    static String longitude() { return sp().getString("longitude", "61.4368"); }

    static void setCity(String name, String latitude, String longitude) {
        sp().edit().putString("city", name).putString("latitude", latitude).putString("longitude", longitude).apply();
        version++;
    }

    /** The home screen's soft click when moving and opening. */
    static boolean sounds() { return sp().getBoolean("sounds", true); }
    static void setSounds(boolean on) { put("sounds", on); }

    /** OK on the screensaver opens the title it shows, in its app; any other key only closes it. Off: any key closes it. */
    static boolean saverWatch() { return sp().getBoolean("saverWatch", false); }
    static void setSaverWatch(boolean on) { put("saverWatch", on); }

    // MARK: - Top of the home screen

    static final String TOP_PICKS = "picks", TOP_CONTINUE = "continue", TOP_NONE = "none";
    static final String[] TOP_CONTENT = {TOP_NONE, TOP_CONTINUE, TOP_PICKS};

    /** What the cards under the title show: the recommendations (TMDB), what you were watching in your apps, or nothing. */
    static String topContent() {
        String v = sp().getString("topContent", TOP_PICKS);
        return v.equals(TOP_CONTINUE) || v.equals(TOP_NONE) ? v : TOP_PICKS;
    }

    static void setTopContent(String v) { put("topContent", v); }

    /** Apps left out of Continue Watching (Settings), by package. */
    static Set<String> watchOff() { return new HashSet<>(sp().getStringSet("watchOff", new HashSet<>())); }
    static void setWatchOff(Set<String> packages) { putQuietly("watchOff", packages); }

    /** Single items hidden from Continue Watching (holding OK on a card), as WatchNext.hideKey. */
    static Set<String> watchHidden() { return new HashSet<>(sp().getStringSet("watchHidden", new HashSet<>())); }
    static void setWatchHidden(Set<String> keys) { putQuietly("watchHidden", keys); }

    /** Recent Apps: "off" (the default: Android manages memory on its own), "drawer" (a shortcut in the bottom drawer and the
     *  remote's app-switch key) or "home" (those, and pressing Home twice). The top button is its own choice (Top Buttons). */
    static String recents() {
        String v = sp().getString("recents", "off");
        return v.equals("home") || v.equals("twice") ? "twice" : "off";
    }


    static void setRecents(String v) { put("recents", v); }

    /**
     * After the TV starts from off, never from standby (Home Settings > At power-on, #396 and #346): "tv" (the TV's
     * choice), "home" (ours, where a TV app takes the screen at boot) or "live" (Live TV, where the TV starts on ours).
     */
    static final String[] POWER_ON = {"tv", "home", "live"};

    static String powerOn() {
        String v = sp().getString("powerOn", "tv");
        return v.equals("home") || v.equals("live") ? v : "tv";
    }

    static void setPowerOn(String v) { put("powerOn", v); }

    /** Home Settings > Live TV button: the TV input (its id) the Live TV button opens instead, or "" for Live TV. */
    static String liveButton() { return sp().getString("liveButton", ""); }

    static void setLiveButton(String inputId) { put("liveButton", inputId); }

    // MARK: - Widgets and coins

    static boolean weather() { return sp().getBoolean("weather", true); }
    static void setWeather(boolean on) { put("weather", on); }
    static boolean calendarWidget(){return sp().getBoolean("calendarWidget",true);}
    static void setCalendarWidget(boolean on){put("calendarWidget",on);}
    /** The weather card's forecast: "hours" (the next 6 hours) or "days" (the next 5 days). */
    static String forecast() { return "days".equals(sp().getString("forecast", "hours")) ? "days" : "hours"; }
    static void setForecast(String v) { put("forecast", v); }

    static boolean nowPlaying() { return false; }
    static void setNowPlaying(boolean on) {   // committed: the main process reads it right away to allow the listener
        sp().edit().putBoolean("nowPlaying", on).commit();
        version++;
    }

    /** Home Assistant's tiles in the drawer (HomeAssistant): off until turned on here, even with a server configured. */
    static boolean homeAssistant() { return sp().getBoolean("homeAssistant", false); }
    static void setHomeAssistant(boolean on) { put("homeAssistant", on); }

    static boolean kinoriumWidget(){return sp().getBoolean("kinoriumWidget",true);}
    static void setKinoriumWidget(boolean on){put("kinoriumWidget",on);}
    static boolean showKinoriumWidget(){return kinoriumWidget() && !kinoriumNick().isEmpty();}

    static int rightWidget(){return 6;}
    static int lowerWidgets(){return sp().getInt("dashboardWidgets",20)&20;}
    static int widgetSize(int id){return Math.max(1,Math.min(3,sp().getInt("widgetSize"+id,2)));}
    static int widgetOrder(int id){return sp().getInt("widgetOrder"+id,id==3?0:id==5?1:id==7?2:3);}
    static void setWidgetSize(int id,int size){put("widgetSize"+id,size);}
    static void setWidgetOrder(int id,int order){put("widgetOrder"+id,order);}
    static void setWidget(int id,boolean below){
        if(below && (id==3 || id==5))put("dashboardWidgets",lowerWidgets()^(1<<(id-1)));
        else put("rightWidget",id);
    }

    /** Your photos (Photos, sent from a computer) on the screensaver and behind the home screen, once imported. */
    static boolean photos() { return sp().getBoolean("photos", true); }
    static void setPhotos(boolean on) { put("photos", on); }
static boolean phoneWallpaper() { return sp().getBoolean("phoneWallpaper", false); }
static void setPhoneWallpaper(boolean on) { put("phoneWallpaper", on); }
    static int homeBackgroundMode() { return sp().getInt("homeBackgroundMode", -1); }
    static void setHomeBackgroundMode(int mode) {
        sp().edit().putInt("homeBackgroundMode",mode).putBoolean("homeWallhaven",false).apply();
        version++;
    }
    static boolean homeWallhaven() { return sp().getBoolean("homeWallhaven",false); }
    static void markHomeWallhaven() { put("homeWallhaven",true); }
    // 0 uses the existing slideshow, 1 the plain gradient, 2 a specific photo.
    static int saverBackground() { return sp().getInt("saverBackground", 0); }
    static String saverPhoto() { return sp().getString("saverPhoto", ""); }
    static void setSaverBackground(int mode, String photo) {
        sp().edit().putInt("saverBackground", mode).putString("saverPhoto", photo).apply();
        version++;
    }
    static final int[] PANEL_IDS = {0, 1, 3, 5, 9};
    static final int[] SELECTION_IDS = {0, 4, 9, 8, 10};
    static int previewSelection = -1, previewPanel = -1;
    private static boolean containsStyle(int[] ids, int value) {
        for (int id : ids) if (id == value) return true;
        return false;
    }
    static int selectionStyle() {
        int value = previewSelection >= 0 ? previewSelection : sp().getInt("selectionStyle", 0);
        if (value == 11) return 10; // Previously saved double line uses the single line.
        return containsStyle(SELECTION_IDS, value) ? value : 0;
    }
    static void setSelectionStyle(int style) { put("selectionStyle", containsStyle(SELECTION_IDS, style) ? style : 0); }
    static int panelStyle() {
        int value = previewPanel >= 0 ? previewPanel : sp().getInt("panelStyle", 0);
        return containsStyle(PANEL_IDS, value) ? value : 0;
    }
    static void setPanelStyle(int style) { put("panelStyle", containsStyle(PANEL_IDS, style) ? style : 0); }

    /**
     * With an Immich server, where My Photos come from: "default" (none of yours: the picks' photos, as without
     * Immich), "immich" (all its photos) or "album" (photoAlbum, its id; photoAlbumName to show).
     */
    static String photoSource() { return sp().getString("photoSource", "immich"); }
    static String photoAlbum() { return sp().getString("photoAlbum", ""); }
    static String photoAlbumName() { return sp().getString("photoAlbumName", ""); }

    static void setPhotoSource(String source, String album, String name) {
        sp().edit().putString("photoSource", source).putString("photoAlbum", album).putString("photoAlbumName", name).apply();
        version++;
    }

    static int previewReadability = -1;
    static int saverReadability() {
        return Math.max(0, Math.min(3, previewReadability >= 0 ? previewReadability : sp().getInt("saverReadability", 1)));
    }
    static void setSaverReadability(int value) { put("saverReadability", Math.max(0, Math.min(3, value))); }
    static int previewSaverSize = -1, previewSaverPosition = -1;
    static int saverClockSize() { return previewSaverSize >= 0 ? previewSaverSize : sp().getInt("saverClockSize", 1); }
    static void setSaverClockSize(int v) { put("saverClockSize", v); }
    static int saverPosition() { return previewSaverPosition >= 0 ? previewSaverPosition : sp().getInt("saverPosition", 0); }
    static void setSaverPosition(int v) { put("saverPosition", v); }
    static boolean saverClock() { return sp().getBoolean("saverClock", true); }
    static int saverIdleSeconds() { return sp().getInt("saverIdleSeconds", 30); }
    static void setSaverIdleSeconds(int seconds) { put("saverIdleSeconds", seconds); }
    static boolean saverDate() { return sp().getBoolean("saverDate", true); }
    static boolean saverWeather() { return sp().getBoolean("saverWeather", true); }
    static boolean saverCaption() { return sp().getBoolean("saverCaption", true); }
    static void setSaverClock(boolean v) { put("saverClock", v); }
    static void setSaverDate(boolean v) { put("saverDate", v); }
    static void setSaverWeather(boolean v) { put("saverWeather", v); }
    static void setSaverCaption(boolean v) { put("saverCaption", v); }

    /**
     * Also list the TV's own system apps (Settings, Files, the manufacturer's apps) in All Apps and the shelf editor.
     * Off keeps the list as it always was: the apps people installed, plus the system ones a TV needs there.
     */
    static boolean androidApps() { return sp().getBoolean("androidapps", false); }
    static void setAndroidApps(boolean on) { put("androidapps", on); }

    // MARK: - TMDB key

    /**
     * The TMDB key given on the TV (Home Settings > TMDB key: from a phone, or typed), or "": then config.properties'
     * one (Recs.key). Never logged.
     */
    static String tmdbKey() { return app == null ? "" : sp().getString("tmdbKey", "").trim(); }

    static void setTmdbKey(String key) {   // committed: ScreensaverAlone reads it from the main process
        sp().edit().putString("tmdbKey", key).commit();
        version++;
    }

    /** The Watchmode key given on the TV, or "": then config.properties' one (Recs.watchmodeKey). Never logged. */
    static String watchmodeKey() { return app == null ? "" : sp().getString("watchmodeKey", "").trim(); }

    static void setWatchmodeKey(String key) {
        sp().edit().putString("watchmodeKey", key).commit();
        version++;
    }

    // MARK: - Shelf

    /** Packages on the home shelf, in order; null until the user edits it (then the built-in list applies). */
    static List<String> shelf() {
        String v = sp().getString("shelf", null);
        if (v == null) return null;
        List<String> out = new ArrayList<>();
        for (String p : v.split(",")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    static void setShelf(List<String> packages) {
        StringBuilder sb = new StringBuilder();
        for (String p : packages) sb.append(sb.length() == 0 ? "" : ",").append(p);
        put("shelf", sb.toString());
    }

    /** The shelf puts the app last opened from WPTV first (Recent) instead of keeping the order set in Settings > Shelf. */
    static boolean shelfRecent() { return sp().getBoolean("shelfRecent", false); }
    static void setShelfRecent(boolean on) { put("shelfRecent", on); }

    /** *Folders in All Apps* (Home Settings, off by default): there, holding OK opens a menu instead of going straight to the shelf. */
    static boolean appFolders() { return false; }
    static void setAppFolders(boolean on) { put("appFolders", on); }

    /** All Apps' folders, in the order they were made (JSON: [{"name": …, "apps": [package…]}]); none until one is made. */
    static List<Folders.Folder> folders() {
        List<Folders.Folder> out = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(sp().getString("folders", "[]"));
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                Folders.Folder f = new Folders.Folder(o.getString("name"));
                JSONArray apps = o.getJSONArray("apps");
                for (int j = 0; j < apps.length(); j++) f.pkgs.add(apps.getString(j));
                if (!f.pkgs.isEmpty() && Folders.find(out, f.name) == null) out.add(f);
            }
        } catch (JSONException e) {
            out.clear();   // unreadable: no folders (the apps are all still in All Apps)
        }
        return out;
    }

    /** Quietly: the home screen reads them again itself, and a new `version` would make it start over when it comes back. */
    static void setFolders(List<Folders.Folder> folders) {
        JSONArray all = new JSONArray();
        try {
            for (Folders.Folder f : folders) all.put(new JSONObject().put("name", f.name).put("apps", new JSONArray(f.pkgs)));
        } catch (JSONException e) {
            return;
        }
        sp().edit().putString("folders", all.toString()).apply();
    }

    // MARK: - Sleep timer

    /** When the sleep timer ends (System.currentTimeMillis); SleepTimer's alarm says whether it's still on. */
    static long sleepAt() { return sp().getLong("sleepAt", 0); }

    /** When it was set, in uptimeMillis (dumpsys power's clock): a TV turned off since ended it (SleepTimer.check). */
    static long sleepFrom() { return sp().getLong("sleepFrom", 0); }

    // No version++ for the sleep settings: HomeActivity would rebuild the home screen and fetch the weather again for a
    // timer; HomeView reads what it needs on resume and every 15 s (updateSleep).
    static void setSleepAt(long at, long from) {
        sp().edit().putLong("sleepAt", at).putLong("sleepFrom", from).apply();
    }

    /** The sleep timer's minutes left on screen: over any app (SleepOverlay), or where this TV can't, on the home screen. */
    static boolean sleepShown() { return sp().getBoolean("sleepShown", true); }
    static void setSleepShown(boolean on) { sp().edit().putBoolean("sleepShown", on).apply(); }

    /** Where it shows over other apps: SleepOverlay's places, the top center first. */
    static int sleepPlace() { return sp().getInt("sleepPlace", 0); }

    static void setSleepPlace(int place) { sp().edit().putInt("sleepPlace", place).apply(); }

    // MARK: - Top buttons

    /**
     * The round buttons at the top right, in order (HomeApps.TOP_ALL). null until the user edits
     * them (then HomeApps.TOP_DEFAULT applies); empty when they took them all off.
     */
    static List<String> topButtons() {
        String v = sp().getString("topButtons", null);
        if (v == null) return null;
        List<String> out = new ArrayList<>();
        for (String p : v.split(",")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    static String iptvApp() { return sp().getString("iptvApp", ""); }
    static String iptvAppLabel() { return sp().getString("iptvAppLabel", ""); }
    static void setIptvApp(String pkg, String label) {
        put("iptvAppLabel", label);
        put("iptvApp", pkg);
    }

    static void setTopButtons(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String p : keys) sb.append(sb.length() == 0 ? "" : ",").append(p);
        put("topButtons", sb.toString());
    }

    // MARK: - Drawer inputs

    /** The drawer's inputs in the person's order (Settings > Inputs): the shown ones' keys ("live", "hdmi1"...),
     *  an input the TV no longer lists keeping its place. null until the editor is used: the TV's order then. */
    static List<String> inputsOrder() {
        String v = sp().getString("inputsOrder", null);
        if (v == null) return null;
        List<String> out = new ArrayList<>();
        for (String p : v.split(",")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    static void setInputsOrder(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String p : keys) sb.append(sb.length() == 0 ? "" : ",").append(p);
        put("inputsOrder", sb.toString());
    }

    /** The inputs Settings > Inputs hides; none until it's used. */
    static List<String> inputsHidden() {
        String v = sp().getString("inputsHidden", "");
        List<String> out = new ArrayList<>();
        for (String p : v.split(",")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    static void setInputsHidden(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String p : keys) sb.append(sb.length() == 0 ? "" : ",").append(p);
        put("inputsHidden", sb.toString());
    }

    // MARK: - Remote buttons

    private static String defaultApp(int keyCode) {
        if (RemoteKeys.CHROMECAST_SABRINA) {
            return keyCode == SabrinaRemote.KEY_YOUTUBE ? "com.google.android.youtube.tv" : "";
        }
        if (RemoteKeys.GOOGLE_STREAMER) {
            return keyCode == KEY_GOOGLE_YOUTUBE ? "com.google.android.youtube.tv" : "";
        }
        if (RemoteKeys.ONN) {
            // YouTube's receiver (launcherx) is off in our mode; the others keep opening their apps until one is picked.
            return keyCode == KEY_ONN_YOUTUBE ? "com.google.android.youtube.tv" : "";
        }
        if (RemoteKeys.JVC_SKYWORTH) {
            if (keyCode == KEY_JVC_SHORTCUT) return TV_SHORTCUTS;
            return keyCode == KEY_JVC_SETTINGS ? QUICK_SETTINGS : "";
        }
        if (RemoteKeys.SONY) {
            if (!sonyGoogleTv()) return "";   // "Sony default": Sony's own receiver opens it
            switch (keyCode) {
                case KEY_SONY_NETFLIX: return "com.netflix.ninja";
                case KEY_SONY_DISNEY: return "com.disney.disneyplus";
                case KEY_SONY_PRIME: return "com.amazon.amazonvideo.livingroom";
                case KEY_SONY_YOUTUBE: return "com.google.android.youtube.tv";
                case KEY_SONY_CRUNCHYROLL: return "com.crunchyroll.crunchyroid";
                case KEY_SONY_LIV: return "com.sonyliv";
                case KEY_SONY_SETTINGS: return "com.android.tv.settings";
                default: return "";
            }
        }
        if (RemoteKeys.XIAOMI_AFKR0) {
            switch (keyCode) {
                case KEY_XIAOMI_NETFLIX: return "com.netflix.ninja";
                case KEY_XIAOMI_PRIME: return "com.amazon.amazonvideo.livingroom";
                case KEY_XIAOMI_YOUTUBE: return "com.google.android.youtube.tv";
                default: return "";   // the Mi TV+ button keeps PatchWall, which also holds the TV's input picker
            }
        }
        if (RemoteKeys.PHILIPS_GTV) {
            switch (keyCode) {
                case KEY_PHILIPS_APPS: return ALL_APPS;
                case KEY_PHILIPS_SETTINGS: return "com.android.tv.settings";
                default: return "";   // the app buttons go on working through Philips' receiver
            }
        }
        if (RemoteKeys.HISENSE) {
            switch (keyCode) {
                case KEY_HISENSE_PRIME: return "com.amazon.amazonvideo.livingroom";
                case KEY_HISENSE_YOUTUBE: return "com.google.android.youtube.tv";
                case KEY_HISENSE_DISNEY: return "com.disney.disneyplus";
                case KEY_HISENSE_APPS: return ALL_APPS;
                case KEY_HISENSE_SETTINGS: return "com.android.tv.settings";
                default: return "";
            }
        }
        switch (keyCode) {
            case KEY_NETFLIX: case KEY_STEM_NETFLIX: return "com.netflix.ninja";
            case KEY_YOUTUBE: return "com.google.android.youtube.tv";
            case KEY_PRIME: return "com.amazon.amazonvideo.livingroom";
            case KEY_TCL_CHANNEL: return "";
            case KEY_TCL_SETTINGS: return "com.android.tv.settings";   // TV Settings, as from our home screen (#289)
            case KEY_MI: return HomeMode.PKG;   // our home screen: the remote has no other Home button
            default: return "";
        }
    }

    // The key service runs in its own small process (:keys), so that a busy home screen can never delay the TV's keys.
    // SharedPreferences are not shared between processes, so these few values live in a tiny file both processes read.
    // The service asks on every key: the values stay in memory and the file is read again only when it changes.
    private static File keysFile() {
        return new File(app.getFilesDir(), "remote-keys.txt");
    }

    private static Boolean sonyGoogleTv;

    /**
     * A Sony with Google TV's home app (launcherx), which takes the app buttons from Sony's receiver and which Free My
     * TV mode turns off: there "Sony default" does nothing (BRAVIA VU31, #395), so the buttons open their apps unless
     * the person picks otherwise. Sony's Android TV sets (VH22) keep Sony's default.
     */
    private static boolean sonyGoogleTv() {
        if (sonyGoogleTv == null) {
            boolean has;
            try {
                app.getPackageManager().getApplicationInfo("com.google.android.apps.tv.launcherx",
                        PackageManager.MATCH_DISABLED_COMPONENTS);
                has = true;
            } catch (PackageManager.NameNotFoundException e) {
                has = false;
            }
            sonyGoogleTv = has;
        }
        return sonyGoogleTv;
    }

    private static final String[] keyApps = new String[KEYS.length];   // null = the default
    private static long keysStamp = Long.MIN_VALUE;
    /** Every button saved as Nothing (the key service off): a button added since stays Nothing too, not its default. */
    private static boolean keysAllOff;

    /** A temporary file per process (two can start together after an update), synced before it replaces the old one. */
    private static boolean writeKeys(String text) {
        File tmp = new File(app.getFilesDir(), "remote-keys." + android.os.Process.myPid() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        return tmp.renameTo(keysFile());
    }

    /** Choices saved before they moved to the file (in SharedPreferences) are copied there once. */
    private static void migrateKeys() {
        if (keysFile().exists()) return;
        SharedPreferences old = sp();
        boolean any = false;
        for (int key : KEYS) any |= old.contains("key" + key);
        if (!any) return;
        StringBuilder sb = new StringBuilder();
        for (int key : KEYS) sb.append(key).append('=').append(old.getString("key" + key, defaultApp(key))).append('\n');
        writeKeys(sb.toString());
    }

    /** Package the key opens ("" = nothing). */
    static String keyApp(int keyCode) {
        synchronized (keyApps) {
            File f = keysFile();
            long stamp = f.lastModified() * 31 + f.length();   // 0 without the file: every key opens its default
            if (stamp != keysStamp) {
                keysStamp = stamp;
                java.util.Arrays.fill(keyApps, null);
                keysAllOff = false;
                if (stamp != 0) {
                    try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                        String line;
                        while ((line = r.readLine()) != null) {
                            for (int i = 0; i < KEYS.length; i++) {
                                String prefix = KEYS[i] + "=";
                                if (line.startsWith(prefix)) keyApps[i] = line.substring(prefix.length());
                            }
                        }
                    } catch (IOException ignored) {
                    }
                    boolean saved = false, on = false;
                    for (String v : keyApps) if (v != null) { saved = true; on |= !v.isEmpty(); }
                    keysAllOff = saved && !on;
                }
            }
            for (int i = 0; i < KEYS.length; i++) if (KEYS[i] == keyCode && keyApps[i] != null) return keyApps[i];
            return keysAllOff ? "" : defaultApp(keyCode);
        }
    }

    static void setKeyApp(int keyCode, String pkg) {
        StringBuilder sb = new StringBuilder();
        for (int key : KEYS) sb.append(key).append('=').append(key == keyCode ? pkg : keyApp(key)).append('\n');
        if (writeKeys(sb.toString())) version++;
    }

    /** Every button at once, in KEYS' order (Backup): one write. Whether it was saved. */
    static boolean setKeyApps(String[] apps) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < KEYS.length; i++) sb.append(KEYS[i]).append('=').append(apps[i]).append('\n');
        boolean saved = writeKeys(sb.toString());
        if (saved) version++;
        return saved;
    }

    /** Remote Buttons back to its defaults (Backup: the file it restores had none saved). */
    static void clearKeys() {
        if (keysFile().delete()) version++;
    }
}

