package io.github.banks4004.ctsdic;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;
import java.util.TreeSet;

/**
 * Which car the app is on, kept across starts: the VIN (CarStatus.vin) and the modules the car has
 * (heard within CarStatus.CENSUS_MS of it running). Both come from what the car broadcasts anyway, so
 * a start where the board powered up too late to hear the VIN still knows the car from last time. Read
 * against app/class2.json's reference car (Class2.referenceCodes) to say how far this car is from the
 * one the app was built and tested on.
 */
final class CarIdentity {

    private CarIdentity() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("car_identity", Context.MODE_PRIVATE);
    }

    /** Keeps what this drive has settled. Cheap: called with every line, it writes only on a change. */
    static void update(Context c, CarStatus s, long now) {
        SharedPreferences p = prefs(c);
        SharedPreferences.Editor e = null;
        if (s.vin != null && !s.vin.equals(p.getString("vin", null))) {
            e = p.edit().putString("vin", s.vin);
        }
        if (s.censusSettled(now)) {
            String heard = text(s.modulesHeard());
            if (!heard.equals(p.getString("modules", null))) {
                e = (e != null ? e : p.edit()).putString("modules", heard).putLong("modulesAt", System.currentTimeMillis());
            }
        }
        if (e != null) {
            e.apply();
        }
    }

    /** The VIN as the bus gives it (characters 2-17): this drive's, else the last one heard, else null. */
    static String vin(Context c, CarStatus s) {
        return s != null && s.vin != null ? s.vin : prefs(c).getString("vin", null);
    }

    /** The modules the car had the last time it ran long enough to tell, or null if never. */
    static Set<Integer> modules(Context c) {
        String t = prefs(c).getString("modules", null);
        if (t == null) {
            return null;
        }
        Set<Integer> out = new TreeSet<>();
        for (String a : t.split(" ")) {
            if (!a.isEmpty()) {
                out.add(Integer.parseInt(a, 16));
            }
        }
        return out;
    }

    /** The differences the user said not to show again for (CarCheck.Verdict.fingerprint), or null. */
    static String noticeDismissed(Context c) {
        return prefs(c).getString("noticeDismissed", null);
    }

    static void dismissNotice(Context c, String fingerprint) {
        prefs(c).edit().putString("noticeDismissed", fingerprint).apply();
    }

    /** When the kept module list was settled (wall clock ms), 0 = never. */
    static long modulesAt(Context c) {
        return prefs(c).getLong("modulesAt", 0);
    }

    /** Whether this car has the same model, body and engine codes as the reference car. */
    static boolean likeReference(String vin) {
        String codes = Class2.vinCodes(vin);
        return codes != null && codes.equals(Class2.referenceCodes()) && Class2.vinYear(vin) == Class2.referenceYear();
    }

    /** One line about the car, e.g. "2006, engine code U (6.0 V8 (LS2)), the same as the reference car". */
    static String summary(String vin) {
        if (vin == null) {
            return "Not identified yet: the VIN comes from the dash module after the key is turned on";
        }
        int year = Class2.vinYear(vin);
        char engine = Class2.vinEngineCode(vin);
        String name = Class2.vinEngineName(engine);
        StringBuilder b = new StringBuilder();
        b.append(year > 0 ? String.valueOf(year) : "Model year code " + vin.charAt(8))
            .append(", engine code ").append(engine).append(name != null ? " (" + name + ")" : "");
        b.append(likeReference(vin) ? ": the same model, engine and year as the car this app was tested on"
            : ": not the car this app was tested on (" + Class2.referenceCar() + "), so some readouts and "
                + "settings may differ");
        return b.toString();
    }

    private static String text(Set<Integer> modules) {
        StringBuilder b = new StringBuilder();
        for (int a : modules) {
            b.append(b.length() > 0 ? " " : "").append(String.format(java.util.Locale.US, "%02X", a));
        }
        return b.toString();
    }
}
