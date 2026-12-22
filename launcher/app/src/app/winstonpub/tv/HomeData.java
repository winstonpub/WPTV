package app.winstonpub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional crypto prices (Binance, every 5 min) and weather/sunrise/sunset (Open-Meteo, every 30 min), cached
 * so the screen opens with numbers. Only fetched while the home screen or the screensaver is visible (the screen asks).
 * Neither source needs a key. Location and currency come from config.properties.
 */
final class HomeData {
    static final String[] COINS = {"USD", "EUR", "CNY", "GBP", "JPY", "CHF", "INR", "TRY", "AED", "KZT", "BYN"};
    static final String[] COIN_NAMES = {"Доллар США", "Евро", "Китайский юань", "Британский фунт", "Японская иена", "Швейцарский франк", "Индийская рупия", "Турецкая лира", "Дирхам ОАЭ", "Казахстанский тенге", "Белорусский рубль"};
    static boolean dollarRow() { return false; }
    static boolean dollarsApart(Context c) { return false; }
    static boolean unitUsd(int i) { return false; }
    static int coinCount() { return active().length; }
    private static int activeVersion = -1;
    private static int[] activeRows = new int[0];
    static int[] active() {
        if (activeVersion == Prefs.version) return activeRows;
        int[] rows = new int[COINS.length];
        int count = 0;
        if (Prefs.quotes()) for (int i = 0; i < COINS.length && count < 5; i++) if (Prefs.coin(i)) rows[count++] = i;
        activeRows = java.util.Arrays.copyOf(rows, count);
        activeVersion = Prefs.version;
        return activeRows;
    }
    static String coinName(int i) { return Ui.tr(COIN_NAMES[i]); }

    // Both forecasts in one answer, the next 48 hours and today plus 5 days: Home Settings → Forecast switches without
    // asking again, and offline too.
    private static final String WEATHER_QUERY = "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code"
            + "&hourly=temperature_2m,weather_code,is_day&timezone=auto&forecast_days=6&forecast_hours=48";

    private static String weatherPlace() {
        return Prefs.latitude() + "," + Prefs.longitude();
    }

    private static String weatherUrl() {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + Prefs.latitude() + "&longitude=" + Prefs.longitude() + WEATHER_QUERY;
    }
    private static final long PRICES_EVERY = 5 * 60_000L, WEATHER_EVERY = 30 * 60_000L;
    interface Listener { void onData(); }

    /** Settings changed (city, coins): fetch again now. */
    void settingsChanged() {
        pricesAt = 0;
        weatherAt = 0;
        pricesFailedAt = 0;
        weatherFailedAt = 0;
    }

    /** 0 = raining now, > 0 = hours until the next rain, -1 = none in the next hours. */
    static int rainInHours(Weather w, long now) {
        if (isRain(w.code)) return 0;
        for (int i = 0; i < w.hourCode.size() && i < w.hours.size(); i++) {
            if (!isRain(w.hourCode.get(i))) continue;
            return Math.max(1, Math.round((w.hours.get(i) - now) / 3_600_000f));
        }
        return -1;
    }

    /** WMO drizzle, rain, showers and thunderstorms (snow is not rain). */
    private static boolean isRain(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    /**
     * Binance.com refuses the US (HTTP 451); Binance.US answers the same call in dollars. data-api.binance.vision is
     * Binance's own address for public market data, with Binance.com's pairs on another domain and certificate chain: it
     * answers where a network blocks or intercepts api.binance.com (a TCL and a Mi Box on one network: "Trust anchor for
     * certification path not found", #375). A refusal skips it: the US keeps Binance.US's dollars.
     */
    private static final String VISION = "https://data-api.binance.vision", US = "https://api.binance.us";
    private static final String[] PRICE_HOSTS = {"https://api.binance.com", VISION, US};

    private static final String RATES_URL = "https://www.cbr.ru/scripts/XML_daily.asp";

    /** Official rubles per one unit, including currencies published with a larger nominal. */
    private static double[] parseRates(String xml) throws Exception {
        if (xml.contains("<!DOCTYPE")) throw new IOException("Unexpected XML document");
        org.xmlpull.v1.XmlPullParser parser = android.util.Xml.newPullParser();
        parser.setInput(new java.io.StringReader(xml));
        double[] rates = new double[COINS.length];
        java.util.Arrays.fill(rates, Double.NaN);
        String code = "";
        double nominal = 0, value = 0;
        for (int event = parser.getEventType(); event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT; event = parser.next()) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG) {
                String tag = parser.getName();
                if (tag.equals("Valute")) { code = ""; nominal = 0; value = 0; }
                else if (tag.equals("CharCode")) code = parser.nextText().trim();
                else if (tag.equals("Nominal")) nominal = Double.parseDouble(parser.nextText().trim());
                else if (tag.equals("Value")) value = Double.parseDouble(parser.nextText().trim().replace(',', '.'));
            } else if (event == org.xmlpull.v1.XmlPullParser.END_TAG && parser.getName().equals("Valute") && nominal > 0) {
                for (int i = 0; i < COINS.length; i++) if (COINS[i].equals(code)) rates[i] = value / nominal;
            }
        }
        for (double rate : rates) if (!Double.isFinite(rate) || rate <= 0) throw new IOException("Incomplete currency rates");
        return rates;
    }

    private void applyRates(String current, String previous) throws Exception {
        double[] rates = parseRates(current), before = previous == null ? null : parseRates(previous);
        for (int i = 0; i < rates.length; i++) {
            prices[i] = rates[i];
            changes[i] = before == null ? Double.NaN : (rates[i] / before[i] - 1) * 100;
        }
    }

    private static String previousRatesUrl() {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("dd/MM/yyyy", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("Europe/Moscow"));
        return RATES_URL + "?date_req=" + format.format(new java.util.Date(System.currentTimeMillis() - 86400000L));
    }

    static final class Weather {
        double temp = Double.NaN, max = Double.NaN, min = Double.NaN;
        int code = -1;
        boolean isDay = true;
        long sunrise, sunset;   // today's, in epoch ms
        // Next hours (starting at the next full hour): time, temperature, code and day/night.
        final List<Long> hours = new ArrayList<>();
        final List<Double> hourTemp = new ArrayList<>();
        final List<Integer> hourCode = new ArrayList<>();
        final List<Boolean> hourDay = new ArrayList<>();
        // The next 5 days (from tomorrow): noon of each day on the TV's clock, high, low and code.
        final List<Long> days = new ArrayList<>();
        final List<Double> dayMax = new ArrayList<>();
        final List<Double> dayMin = new ArrayList<>();
        final List<Integer> dayCode = new ArrayList<>();
    }

    private static HomeData instance;

    static synchronized HomeData get(Context c) {
        if (instance == null) instance = new HomeData(c.getApplicationContext());
        return instance;
    }

    final double[] prices = emptyRates();
    /** 24 h change (%), in the same order. */
    final double[] changes = emptyRates();
    private static double[] emptyRates() {
        double[] result = new double[COINS.length];
        java.util.Arrays.fill(result, Double.NaN);
        return result;
    }
    volatile long pricesAt, weatherAt;
    volatile Weather weather = new Weather();

    private final SharedPreferences cache;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private volatile boolean fetchingPrices, fetchingWeather;
    private volatile long pricesFailedAt, weatherFailedAt;
    /** The city of the forecast in memory: another process (ScreensaverAlone) can see the city change under it. */
    private volatile String weatherFor = "";

    private HomeData(Context c) {
        cache = c.getSharedPreferences("homedata", Context.MODE_PRIVATE);
        try {
            if (Prefs.quotes()) {
                String current = cache.getString("rubRates", null);
                if (current != null) {
                    applyRates(current, cache.getString("rubPrevious", null));
                    pricesAt = cache.getLong("rubRatesAt", 0);
                }
            }
            String w = cache.getString("weather", null);
            // The cached forecast is for the city it was fetched for; another city means fetch again.
            if (w != null && weatherPlace().equals(cache.getString("weatherPlace", ""))) {
                weather = parseWeather(w);
                // Fetched with another query (an older version): shown, and fetched again now.
                weatherAt = WEATHER_QUERY.equals(cache.getString("weatherQuery", "")) ? cache.getLong("weatherAt", 0) : 0;
                weatherFor = weatherPlace();
            }
        } catch (Exception ignored) {}
        // As for the picks: a fetch made before the Wi-Fi is up (the TV just started) is tried again when it comes.
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            if (cm != null) cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    if (pricesFailedAt == 0 && weatherFailedAt == 0) return;
                    pricesFailedAt = 0;
                    weatherFailedAt = 0;
                    main.postDelayed(HomeData.this::refreshIfStale, 2000);
                }
            });
        } catch (RuntimeException e) {
            AppLog.w("weather: no network callback: " + e.getMessage());
        }
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    /** Fetches whatever is stale. The screen calls this when it appears and every minute while it's visible. */
    void refreshIfStale() {
        long now = System.currentTimeMillis();
        // A negative age (the TV's clock went back) counts as stale: otherwise the data would freeze.
        if (!fetchingPrices && Prefs.quotes() && (now - pricesAt > PRICES_EVERY || now < pricesAt) && !failedRecently(pricesFailedAt, now)) {
            fetchingPrices = true;
            io.execute(() -> {
                try {
                    String body = get(RATES_URL);
                    String previous = null;
                    try {
                        previous = get(previousRatesUrl());
                        parseRates(previous);
                    } catch (Exception ignored) { previous = null; }
                    applyRates(body, previous);
                    pricesAt = System.currentTimeMillis();
                    cache.edit().putString("rubRates", body).putString("rubPrevious", previous)
                            .putLong("rubRatesAt", pricesAt).apply();
                    notifyListeners();
                } catch (Exception e) {
                    pricesFailedAt = System.currentTimeMillis();
                    AppLog.w("prices: " + e.getMessage());
                } finally {
                    fetchingPrices = false;
                }
            });
        }
        boolean moved = !weatherPlace().equals(weatherFor);
        if (!fetchingWeather && (moved || now - weatherAt > WEATHER_EVERY || now < weatherAt) && !failedRecently(weatherFailedAt, now)) {
            fetchingWeather = true;
            io.execute(() -> {
                try {
                    String place = weatherPlace();
                    String body = get(weatherUrl());
                    weather = parseWeather(body);
                    weatherAt = System.currentTimeMillis();
                    weatherFor = place;
                    cache.edit().putString("weather", body).putLong("weatherAt", weatherAt).putString("weatherPlace", place)
                            .putString("weatherQuery", WEATHER_QUERY).apply();
                    notifyListeners();
                } catch (Exception e) {
                    weatherFailedAt = System.currentTimeMillis();
                    AppLog.w("weather: " + e.getMessage());
                } finally {
                    fetchingWeather = false;
                }
            });
        }
    }

    private static boolean failedRecently(long at, long now) {
        return at != 0 && now >= at && now - at < 2 * 60_000L;
    }

    private void notifyListeners() {
        main.post(() -> { for (Listener l : new ArrayList<>(listeners)) l.onData(); });
    }

    private static Weather parseWeather(String body) throws Exception {
        JSONObject o = new JSONObject(body);
        // Open-Meteo writes every time at the place's offset of now, even past a DST change (Berlin's sunrise after the
        // change still reads 07:51 at GMT+2): read them at that offset, as LG and Samsung do, not by the zone's rules.
        TimeZone zone = o.has("utc_offset_seconds") ? new SimpleTimeZone(o.getInt("utc_offset_seconds") * 1000, "GMT")
                : TimeZone.getTimeZone(o.optString("timezone", TimeZone.getDefault().getID()));
        Weather w = new Weather();
        JSONObject current = o.getJSONObject("current");
        w.temp = current.getDouble("temperature_2m");
        w.code = current.getInt("weather_code");
        w.isDay = current.optInt("is_day", 1) == 1;
        JSONObject daily = o.getJSONObject("daily");
        w.max = daily.getJSONArray("temperature_2m_max").getDouble(0);
        w.min = daily.getJSONArray("temperature_2m_min").getDouble(0);
        w.sunrise = localTime(daily.getJSONArray("sunrise").getString(0), zone);
        w.sunset = localTime(daily.getJSONArray("sunset").getString(0), zone);
        JSONObject hourly = o.optJSONObject("hourly");
        if (hourly != null) {
            JSONArray times = hourly.getJSONArray("time");
            JSONArray temps = hourly.getJSONArray("temperature_2m");
            JSONArray codes = hourly.getJSONArray("weather_code");
            JSONArray days = hourly.optJSONArray("is_day");
            long now = System.currentTimeMillis();
            for (int i = 0; i < times.length() && w.hours.size() < 6; i++) {
                long at = localTime(times.getString(i), zone);
                if (at <= now) continue;
                w.hours.add(at);
                w.hourTemp.add(temps.getDouble(i));
                w.hourCode.add(codes.getInt(i));
                w.hourDay.add(days == null || days.optInt(i, 1) == 1);
            }
        }
        JSONArray dates = daily.getJSONArray("time"), highs = daily.getJSONArray("temperature_2m_max"),
                lows = daily.getJSONArray("temperature_2m_min"), codes = daily.optJSONArray("weather_code");
        long now = System.currentTimeMillis();
        for (int i = 0; codes != null && i < dates.length() && w.days.size() < 5; i++) {
            String date = dates.getString(i);
            // Only days that haven't started at the city: today, and past days in a forecast kept offline, are left out.
            if (localTime(date + "T12:00", zone) - 12 * 3600_000L <= now) continue;
            w.days.add(localTime(date + "T12:00", TimeZone.getDefault()));   // its noon on the TV's clock: named right anywhere
            w.dayMax.add(highs.optDouble(i));
            w.dayMin.add(lows.optDouble(i));
            w.dayCode.add(codes.optInt(i, -1));
        }
        return w;
    }

    private static long localTime(String iso, TimeZone zone) throws ParseException {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
        f.setTimeZone(zone);
        return f.parse(iso).getTime();
    }

    static List<String[]> findCity(String name) throws Exception {
        String lang = Ui.language.replaceAll("-.*", "");   // Open-Meteo takes the language without the country
        JSONObject o = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=10&format=json&language=" + lang
                + "&name=" + URLEncoder.encode(name.trim(), "UTF-8")));
        JSONArray results = o.optJSONArray("results");
        List<String[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();   // places with the same name, state and country read the same
        for (int i = 0; results != null && i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String city = r.optString("name", "");
            if (city.isEmpty() || !r.has("latitude") || !r.has("longitude")) continue;
            StringBuilder label = new StringBuilder(city);
            for (String part : new String[] {r.optString("admin1", ""), r.optString("country", "")}) {
                if (!part.isEmpty() && !part.equals(city)) label.append(", ").append(part);
            }
            if (!seen.add(label.toString())) continue;
            out.add(new String[] {label.toString(), city,
                    String.format(Locale.US, "%.4f", r.getDouble("latitude")), String.format(Locale.US, "%.4f", r.getDouble("longitude"))});
        }
        return out;
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        c.setRequestProperty("User-Agent", "WinstonPubTV");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }

    /**
     * Night at your location: from sunset to sunrise (like Apple's "Automatic" appearance: the light design darkens).
     * Uses the last weather fetched (it moves ~1 min a day); without data, 6:00 and 18:00.
     */
    boolean isNight(long now) {
        return isNight(Prefs.theme(), now, weather.sunrise, weather.sunset);
    }

    /** The same from what it depends on (SleepOverlay gets these in its Intent). */
    static boolean isNight(String theme, long now, long sunrise, long sunset) {
        if (theme.equals("dark")) return true;
        if (theme.equals("light")) return false;
        long t = Shaders.timeOfDay(now, 0);
        long rise = Shaders.timeOfDay(sunrise, 6 * 60 * 60_000L);
        long set = Shaders.timeOfDay(sunset, 18 * 60 * 60_000L);
        return t < rise || t >= set;
    }

    // MARK: - Formatting

    private static Locale locale() {
        return Ui.locale();
    }

    /** 4.15M · 580.4k · 21.0k · 1.04k · 5.61 (as short as possible; the dollar always with cents). */
    static String price(double v) {
        return compact(v);
    }

    /** 4.15M · 416.3k · 12.2k · 1.04k · 531 · 5.05: abbreviated, for the price row on the home screen. */
    static String compact(double v) {
        if (Double.isNaN(v)) return "—";
        java.math.BigDecimal rounded = java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.CEILING);
        return String.format(locale(), "%.2f", rounded);
    }

    /**
     * $108,234 · $185.20 · R$ 581.234 · 74 264 € (cents only below a thousand), in the configured currency, with the
     * symbol and spaces where the language puts them.
     */
    static String brl(double v) {
        return money(v, currencySymbol());
    }

    /** A coin row's price in its own unit: dollars where the row says so, the TV's currency elsewhere (#486). */
    static String coinPrice(int i, double v) {
        return compact(v);
    }

    private static String money(double v, String symbol) {
        if (Double.isNaN(v)) return symbol + "—";
        return Ui.once("money" + symbol, v, () -> {
            DecimalFormat f = (DecimalFormat) NumberFormat.getCurrencyInstance(locale());
            DecimalFormatSymbols s = f.getDecimalFormatSymbols();
            s.setCurrencySymbol(symbol.trim());   // our symbols: ICU would write "US$" outside the US
            f.setDecimalFormatSymbols(s);
            f.setMinimumFractionDigits(v >= 1000 ? 0 : 2);
            f.setMaximumFractionDigits(v >= 1000 ? 0 : 2);
            return f.format(v);
        });
    }

    /** The weather in words, from Open-Meteo's WMO code. */
    static String condition(int code, boolean day) {
        if (code < 0) return "";
        if (code == 0) return day ? Ui.tr("Clear") : Ui.tr("night|Clear");
        if (code == 1) return day ? Ui.tr("Mostly Sunny") : Ui.tr("Mostly Clear");
        if (code == 2) return Ui.tr("Partly Cloudy");
        if (code == 3) return Ui.tr("Cloudy");
        if (code == 45 || code == 48) return Ui.tr("Fog");
        if (code >= 51 && code <= 57) return Ui.tr("Drizzle");
        if (code == 65 || code == 67 || code == 82) return Ui.tr("Heavy Rain");
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return Ui.tr("Snow");
        if (code >= 95) return Ui.tr("Thunderstorms");
        return Ui.tr("Rain");
    }

    /** "H:24°  L:15°" (in Portuguese, "Máx. 24°  Mín. 15°"), with the given space between the two. */
    static String highLow(Weather wx, String space) {
        return Ui.trf("H:{max}", "max", degrees(wx.max)) + space + Ui.trf("L:{min}", "min", degrees(wx.min));
    }

    private static String currencySymbol() { return "₽"; }

    /** Open-Meteo returns Celsius by default. */
    static String degrees(double v) {
        return Double.isNaN(v) ? "—" : Math.round(v) + "°C";
    }

    /** "+1.2%" / "−0.8%" (a real minus sign); "+1,2 %" in the languages that space the percent sign. */
    static String change(double v) {
        if (Double.isNaN(v)) return "";
        return Ui.once("change", v, () -> {
            NumberFormat f = NumberFormat.getPercentInstance(locale());
            f.setMinimumFractionDigits(1);
            f.setMaximumFractionDigits(1);
            return (v >= 0 ? "+" : "−") + f.format(Math.abs(v) / 100);
        });
    }

    static String hour(long at) {
        return Ui.hour(at);
    }

    /** "Seg", "Mon", "Lun", "Mo", "Пн": the short day of the week, capitalized and without the abbreviation's dot. */
    static String weekday(long at) {
        return Ui.once("weekday", at, () -> {
            String s = Ui.datePattern("format|EEE").format(at);
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
            return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Ui.locale()) + s.substring(1);
        });
    }

    /** "Sunday", "domingo", "Sonntag": a day's full name, for TalkBack. */
    static String weekdayName(long at) {
        return Ui.once("weekdayName", at, () -> new SimpleDateFormat("EEEE", Ui.locale()).format(new java.util.Date(at)));
    }

    /** How long ago the data was fetched, if it's stale (no internet): "12 min ago". */
    static String staleness(long at, long every) {
        if (at == 0) return "";
        long age = System.currentTimeMillis() - at;
        if (age < every * 2) return "";
        long minutes = age / 60_000;
        return minutes < 60 ? Ui.trf("{n} min ago", "n", minutes) : Ui.trf("{n} h ago", "n", minutes / 60);
    }
}
