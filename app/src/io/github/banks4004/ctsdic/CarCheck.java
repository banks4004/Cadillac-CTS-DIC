package io.github.banks4004.ctsdic;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * How this car and board differ from the car the app was tested on (Class2.referenceTested), and what
 * that means for each feature in app/class2.json's "features": works, untested on this car, not
 * available (a module it needs wasn't heard, or the board can't send, or sending to the car is switched
 * off in Settings), or limited on a read-only board or with sending off.
 * The This Car page, the pop-up, the graying out and the blocked sending all ask here.
 *
 * Judged only once the module check has settled this drive (CarStatus.censusSettled), or from what was
 * kept from the last drive (CarIdentity); until then nothing counts as missing.
 */
final class CarCheck {

    static final int CHECKING = 0, MATCHES = 1, DIFFERS = 2;
    static final int WORKS = 0, UNTESTED = 1, NOT_AVAILABLE = 2, LIMITED = 3;
    static final int BOARD_UNKNOWN = 0, BOARD_OK = 1, BOARD_READ_ONLY = 2, BOARD_FAILED = 3;

    private CarCheck() {
    }

    /** The verdict at one moment. */
    static final class Verdict {
        int state = CHECKING;
        String vin;                       // characters 2-17, or null if never heard
        boolean sameAsTested;             // year and model / engine codes like the tested car
        Set<Integer> modules;             // null while checking
        boolean modulesFromLastDrive;
        int board = BOARD_UNKNOWN;
        /** Sending to the car is switched off (AppSettings.SEND): every feature that sends is blocked. */
        boolean sendingOff;
        /** What differs, in plain words, one sentence each: what the pop-up says. */
        final List<String> differences = new ArrayList<>();
        /** Modules a feature or setting needs that weren't heard. */
        final Set<Integer> missingNeeded = new TreeSet<>();
        private final Map<String, Integer> status = new LinkedHashMap<>();
        private final Map<String, String> reason = new LinkedHashMap<>();

        /** WORKS, UNTESTED, NOT_AVAILABLE or LIMITED. */
        int status(String feature) {
            Class2.feature(feature);
            Integer s = status.get(feature);
            return s != null ? s : WORKS;
        }

        /** Why a feature isn't fully there, e.g. "no Bose amp found", or null. */
        String reason(String feature) {
            return reason.get(feature);
        }

        /** The note a grayed-out or untested control shows, or null when it simply works. */
        String note(String feature) {
            switch (status(feature)) {
                case NOT_AVAILABLE:
                    return Class2.feature(feature).sends
                        && (sendingOff || board == BOARD_READ_ONLY || board == BOARD_FAILED)
                        ? "Not available: " + reason(feature) + ". See This Car."
                        : "Not available on this car: " + reason(feature) + ". See This Car.";
                case UNTESTED:
                    return "Untested on this car. See This Car.";
                case LIMITED:
                    return "Limited: " + reason(feature) + ". See This Car.";
                default:
                    return null;
            }
        }

        /** Whether a car setting (app/class2.json, "settings") can be changed: its module is there and the board can send. */
        String settingBlocked(String setting) {
            if (sendingOff) {
                return "Not available: " + SENDING_OFF + ". See This Car.";
            }
            if (board == BOARD_READ_ONLY) {
                return "Not available: this board is read only. See This Car.";
            }
            if (board == BOARD_FAILED) {
                return "Not available: the transmit check failed. See This Car.";
            }
            int module = Class2.setting(setting).module;
            if (modules != null && !modules.contains(module)) {
                return "Not available on this car: " + lower(Class2.moduleMissing(module)) + ". See This Car.";
            }
            return null;
        }

        /** A fingerprint of what differs, so a "don't show again" holds only while nothing changes. */
        String fingerprint() {
            return vin + "|" + String.join(" ", differences);
        }
    }

    private static final String SENDING_OFF = "sending to the car is off";

    private static Verdict cached;
    private static long cachedAt;

    /**
     * The verdict now: this drive's identity and modules where settled, else the last drive's. Worked out
     * at most twice a second (the home screen asks ten times a second).
     */
    static Verdict now(Context c) {
        long t = android.os.SystemClock.uptimeMillis();
        if (cached == null || t - cachedAt >= 500) {
            cached = judge(c);
            cachedAt = t;
        }
        return cached;
    }

    private static Verdict judge(Context c) {
        Verdict v = new Verdict();
        CarStatus s = Class2LinkService.carStatus();
        long uptime = android.os.SystemClock.uptimeMillis();
        v.vin = CarIdentity.vin(c, s);
        v.sameAsTested = v.vin != null && CarIdentity.likeReference(v.vin);
        if (s != null && s.censusSettled(uptime)) {
            v.modules = s.modulesHeard();
        } else {
            v.modules = CarIdentity.modules(c);
            v.modulesFromLastDrive = v.modules != null;
        }
        if (Class2LinkService.txCheck == Class2LinkService.CHECK_PASSED) {
            v.board = BOARD_OK;
        } else if (Class2LinkService.txCheck == Class2LinkService.CHECK_FAILED) {
            v.board = Class2LinkService.boardCannotTransmit() ? BOARD_READ_ONLY : BOARD_FAILED;
        }
        v.sendingOff = !AppSettings.on(c, AppSettings.SEND);
        if (v.modules == null) {
            for (Class2.Feature f : Class2.features()) {
                blockSending(v, f);                     // switched off counts even while checking
            }
            return v;                                   // CHECKING: nothing counts as missing yet
        }

        // the car itself
        if (v.vin != null && !v.sameAsTested) {
            int year = Class2.vinYear(v.vin);
            String codes = Class2.vinCodes(v.vin);
            boolean otherYear = year != Class2.referenceYear();
            boolean otherCodes = codes == null || !codes.equals(Class2.referenceCodes());
            boolean otherEngine = Class2.vinEngineCode(v.vin) != Class2.referenceEngineCode();
            String what = otherCodes ? (otherEngine ? "different engine code" : "different model code") : null;
            if (otherYear) {
                v.differences.add((year > 0 ? String.valueOf(year) : "An unknown model year") + (what != null ? ", " + what : "") + ".");
            } else if (what != null) {
                v.differences.add(Character.toUpperCase(what.charAt(0)) + what.substring(1) + ".");
            }
        }

        // modules each feature or setting needs
        Map<Integer, String> firstUse = new LinkedHashMap<>();
        for (Class2.Feature f : Class2.features()) {
            for (int need : f.needs) {
                if (!v.modules.contains(need)) {
                    v.missingNeeded.add(need);
                    if (!firstUse.containsKey(need)) {
                        firstUse.put(need, f.label);
                    }
                }
            }
        }
        for (Class2.Setting st : Class2.settings()) {
            if (!v.modules.contains(st.module)) {
                v.missingNeeded.add(st.module);
                if (!firstUse.containsKey(st.module)) {
                    firstUse.put(st.module, st.label);
                }
            }
        }
        for (Map.Entry<Integer, String> e : firstUse.entrySet()) {
            String use = e.getValue();
            v.differences.add(Class2.moduleMissing(e.getKey()) + ": " + use + " won't work.");
        }

        // the board
        if (v.board == BOARD_READ_ONLY) {
            v.differences.add("This board is read only: settings that send to the car are off.");
        } else if (v.board == BOARD_FAILED) {
            v.differences.add("The transmit check failed: settings that send to the car are off until the next key-on.");
        }

        // each feature: the board's reason first, then a missing module, then an untested car
        for (Class2.Feature f : Class2.features()) {
            if (blockSending(v, f)) {
                continue;
            }
            String missing = null;
            for (int need : f.needs) {
                if (!v.modules.contains(need)) {
                    missing = lower(Class2.moduleMissing(need));
                    break;
                }
            }
            if (missing != null) {
                v.status.put(f.name, NOT_AVAILABLE);
                v.reason.put(f.name, missing);
            } else if (v.vin != null && !v.sameAsTested) {
                v.status.put(f.name, UNTESTED);
            }
        }
        v.state = v.differences.isEmpty() ? MATCHES : DIFFERS;
        return v;
    }

    /**
     * A feature that sends, while sending is off or the board can't send: limited (if it has read_only
     * text) or not available, with why. True if it was blocked.
     */
    private static boolean blockSending(Verdict v, Class2.Feature f) {
        String why = v.sendingOff ? SENDING_OFF : v.board == BOARD_READ_ONLY ? "this board is read only"
            : v.board == BOARD_FAILED ? "the transmit check failed" : null;
        if (!f.sends || why == null) {
            return false;
        }
        if (f.readOnly != null) {
            v.status.put(f.name, LIMITED);
            v.reason.put(f.name, why + ". " + f.readOnly);
        } else {
            v.status.put(f.name, NOT_AVAILABLE);
            v.reason.put(f.name, why);
        }
        return true;
    }

    /** Whether a feature is grayed out and its sending blocked now. */
    static boolean blocks(Context c, String feature) {
        return now(c).status(feature) == NOT_AVAILABLE;
    }

    /** The note for a feature, or null when it simply works. */
    static String note(Context c, String feature) {
        return now(c).note(feature);
    }

    /** A short word for the home screen's amp caption when the volume buttons are blocked. */
    static String shortReason(Context c, String feature) {
        Verdict v = now(c);
        if (v.sendingOff) {
            return "SENDING OFF";
        }
        if (v.board == BOARD_READ_ONLY) {
            return "READ-ONLY BOARD";
        }
        if (v.board == BOARD_FAILED) {
            return "TX CHECK FAILED";
        }
        return "NOT ON THIS CAR";
    }

    private static String lower(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}
