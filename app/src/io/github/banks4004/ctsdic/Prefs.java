package io.github.banks4004.ctsdic;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * A few things kept across reboots: whether the bus log is recording, and each driver's name.
 */
public final class Prefs {

    private static final String FILE = "ctsdic";
    private static final String RECORD_LOG = "recordLog";
    private static final String DRIVER_NAME = "driverName";     // + the driver's number

    private Prefs() {
    }

    private static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Debug's "Record bus log" (BusLog). Off until switched on. */
    public static boolean recordLog(Context context) {
        return get(context).getBoolean(RECORD_LOG, false);
    }

    public static void setRecordLog(Context context, boolean on) {
        get(context).edit().putBoolean(RECORD_LOG, on).apply();
    }

    /** Driver n's name (1 or 2), as set in Settings, Drivers: "Driver n" until then. */
    public static String driverName(Context context, int driver) {
        return get(context).getString(DRIVER_NAME + driver, "Driver " + driver);
    }

    public static void setDriverName(Context context, int driver, String name) {
        get(context).edit().putString(DRIVER_NAME + driver, name).apply();
    }
}
