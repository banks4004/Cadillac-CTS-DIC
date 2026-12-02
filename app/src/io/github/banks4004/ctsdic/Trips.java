package io.github.banks4004.ctsdic;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/**
 * The two trip odometers and the average fuel economy, kept across restarts.
 *
 * Distance is the ECM's own distance counter on Class 2 (88 7B 10 06: 4000 counts per mile). Nothing
 * else counts, not GPS, so a missing counter shows as missing distance.
 *
 * Each trip has its own average MPG: its miles over the gallons the engine used, as the factory
 * radio worked it out. The fuel is the ECM's fuel-used counter (CarStatus.FUEL_COUNTS_PER_GAL), so
 * idling counts too. Both are added up only while the counter is coming in, so a trip driven
 * before this (or with the board unplugged) does not skew it. Resetting a trip resets its average.
 * Main thread only.
 */
final class Trips {

    private static final String PREFS = "trips";
    private static final double M_PER_MI = 1609.344;

    double tripA, tripB;                       // meters
    // Per trip, for its average: distance and fuel counted while the fuel counter was coming in.
    private double fuelDistA, fuelDistB;       // meters
    private double fuelA, fuelB;               // US gallons
    private long fuelAt;                       // uptime ms of the last fuel reading
    private boolean dirty;
    private long savedAt;
    private final SharedPreferences prefs;

    Trips(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        tripA = Double.longBitsToDouble(prefs.getLong("a", 0));
        tripB = Double.longBitsToDouble(prefs.getLong("b", 0));
        fuelDistA = Double.longBitsToDouble(prefs.getLong("fuelDistA", 0));
        fuelDistB = Double.longBitsToDouble(prefs.getLong("fuelDistB", 0));
        fuelA = Double.longBitsToDouble(prefs.getLong("fuelA", 0));
        fuelB = Double.longBitsToDouble(prefs.getLong("fuelB", 0));
    }

    private static final double M_PER_COUNT = M_PER_MI / 4000;   // the ECM's distance counter

    /** Distance from the ECM's counter since its last message, in counts. */
    void onDistance(int counts, long now) {
        if (counts <= 0) {
            return;
        }
        addDistance(counts * M_PER_COUNT, now);
        dirty = true;
        maybeSave();
    }

    private void addDistance(double d, long now) {
        tripA += d;
        tripB += d;
        if (fuelAt != 0 && now - fuelAt < 3000) {   // the counter is coming in (every 0.5 s)
            fuelDistA += d;
            fuelDistB += d;
        }
    }

    /** The bus went quiet (key off): keep what we have. */
    void onBusQuiet() {
        save();
    }

    /** Fuel the engine used since the last counter reading, in counts. */
    void onFuel(int counts, long now) {
        double gal = counts / CarStatus.FUEL_COUNTS_PER_GAL;
        fuelA += gal;
        fuelB += gal;
        fuelAt = now;
        dirty = true;
        maybeSave();
    }

    /** Trip A's (or B's) average MPG, or NaN until it has used a little fuel (~1 minute of idling). */
    double averageMpg(boolean a) {
        double fuel = a ? fuelA : fuelB;
        double dist = a ? fuelDistA : fuelDistB;
        return fuel >= 0.015 ? (dist / M_PER_MI) / fuel : Double.NaN;
    }

    static double miles(double meters) {
        return meters / M_PER_MI;
    }

    void resetA() {
        tripA = fuelDistA = fuelA = 0;
        dirty = true;
        save();
    }

    void resetB() {
        tripB = fuelDistB = fuelB = 0;
        dirty = true;
        save();
    }

    private void maybeSave() {
        if (dirty && SystemClock.uptimeMillis() - savedAt > 15_000) {
            save();
        }
    }

    void save() {
        if (!dirty) {
            return;
        }
        prefs.edit()
            .putLong("a", Double.doubleToLongBits(tripA))
            .putLong("b", Double.doubleToLongBits(tripB))
            .putLong("fuelDistA", Double.doubleToLongBits(fuelDistA))
            .putLong("fuelDistB", Double.doubleToLongBits(fuelDistB))
            .putLong("fuelA", Double.doubleToLongBits(fuelA))
            .putLong("fuelB", Double.doubleToLongBits(fuelB))
            .apply();
        dirty = false;
        savedAt = SystemClock.uptimeMillis();
    }
}
