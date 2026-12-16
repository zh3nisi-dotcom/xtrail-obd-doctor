package kz.obdfuel;

import android.content.Context;
import android.content.SharedPreferences;

/** All user-adjustable settings in one place. */
public final class Prefs {
    private Prefs() { }

    public static SharedPreferences sp(Context c) { return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE); }

    /** Fuel-flow correction factor (filled litres ÷ calculated litres). */
    public static double calib(Context c) {
        try { return Double.parseDouble(sp(c).getString("calib", "1.0")); } catch (Exception e) { return 1.0; }
    }
    public static void setCalib(Context c, double v) { sp(c).edit().putString("calib", String.valueOf(v)).apply(); }

    /** true = poll all ~30 PIDs; false = only what the fuel/cooling analysis needs (faster updates). */
    public static boolean fullPoll(Context c) { return sp(c).getBoolean("full_poll", false); }
    public static void setFullPoll(Context c, boolean v) { sp(c).edit().putBoolean("full_poll", v).apply(); }

    /** Keep the screen on while recording. */
    public static boolean keepScreen(Context c) { return sp(c).getBoolean("keep_screen", true); }
    public static void setKeepScreen(Context c, boolean v) { sp(c).edit().putBoolean("keep_screen", v).apply(); }

    /** UI language: "en" (default), "ru", "kk". */
    public static String lang(Context c) { return sp(c).getString("lang", L.EN); }
    public static void setLang(Context c, String v) { sp(c).edit().putString("lang", v).apply(); }

    public static String deviceName(Context c) { return sp(c).getString("dev_name", null); }
    public static String deviceAddr(Context c) { return sp(c).getString("dev_addr", null); }
    public static void setDevice(Context c, String addr, String name) { sp(c).edit().putString("dev_addr", addr).putString("dev_name", name).apply(); }
}
