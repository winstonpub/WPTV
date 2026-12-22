package app.winstonpub.tv;
import android.content.Context;
final class WptvTools {
    static boolean simple(Context c) { return c.getSharedPreferences("wptv_tools",0).getBoolean("simple",false); }
    static boolean eco(Context c) { return "eco".equals(c.getSharedPreferences("wptv_tools",0).getString("resources","normal")); }
    static void setSimple(Context c,boolean v) { c.getSharedPreferences("wptv_tools",0).edit().putBoolean("simple",v).apply(); }
    static void resources(Context c,String v) { c.getSharedPreferences("wptv_tools",0).edit().putString("resources",v).apply(); }
    private WptvTools() {}
}