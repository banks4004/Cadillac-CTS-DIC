package io.github.banks4004.ctsdic;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * The car's own personalization settings, the factory radio's Feature Programming list: kept by the
 * modules (door A4 / A1, memory seat A6, RIM 42, DIM 40, amp 81) for whichever driver the car has
 * recognized, read and written over Class 2 as the radio did. Their reads, answers and writes are the
 * "settings" in app/class2.json; this class keeps the values for the Car settings.
 *
 * The write frames carry no driver number: a write always lands on the driver in the seat. The app keeps
 * each driver's last-read values (cached) so the other driver's can be shown, read-only.
 */
final class CarFeatures {

    // The modules' values for the driver in the seat (LIVE), or a driver's cached copy.
    boolean personalization = true;
    int seat = 0x20;              // memory seat A6's byte; its bits are the table's seat bits
    int lights = 0x30;            // DIM item 33's byte; its bits are the table's lights bits
    int twilight;                 // seconds
    boolean horn = true, delayedLocking = true, doorsUnlockKeyOff = true, window, mirror, chime;
    /** When these values were read from the car (wall clock ms), 0 = never. */
    long readAt;
    /** Which of them the car has answered (bits by module setting, see bit()); the rest are defaults. */
    int known;

    /** The values for the driver in the seat, as the car last answered. */
    static final CarFeatures LIVE = new CarFeatures();

    /** The reads the radio sent on opening Feature Programming, in its order; the modules answer each. */
    static final String[] READS = Class2.settingReads();

    static final String PERSONALIZATION = "personalization", TWILIGHT = "twilight", AUTO_EXIT_SEAT = "autoExitSeat",
        RECALL_POSITIONS = "recallPositions", WINDOW = "window", MIRROR = "mirror", CHIME = "chime",
        DELAYED_LOCKING = "delayedLocking", DOORS_UNLOCK = "doorsUnlockKeyOff", HORN = "horn",
        FLASH_UNLOCK = "flashUnlock", LIGHTS_UNLOCK = "lightsUnlock";

    /** Twilight Delay's choices, as on the radio. */
    static final int[] TWILIGHT_SECONDS = Class2.setting("twilight").choices;

    /** From the modules' answers, where the car has sent them. True if any were there. */
    boolean read(CarStatus s) {
        if (s == null) {
            return false;
        }
        int found = 0;
        int i = 0;
        for (Class2.Setting st : Class2.settings()) {
            int v = st.decode(s.moduleSetting(st.function, st.module, st.item));
            if (v >= 0) {
                store(st.name, v);
                found++;
                known |= 1 << i;
            }
            i++;
        }
        return found > 0;
    }

    /** A value from the car, into its field. */
    private void store(String setting, int v) {
        switch (setting) {
            case "personalization": personalization = v != 0; break;
            case "chime": chime = v != 0; break;
            case "twilight": twilight = v; break;
            case "horn": horn = v != 0; break;
            case "seat": seat = v; break;
            case "lights": lights = v; break;
            case "doors_unlock": doorsUnlockKeyOff = v != 0; break;
            case "delayed_locking": delayedLocking = v != 0; break;
            case "window": window = v != 0; break;
            case "mirror": mirror = v != 0; break;
            default: throw new IllegalArgumentException("app/class2.json: no field for setting " + setting);
        }
    }

    /** The table's setting a switch key belongs to. */
    static String settingOf(String key) {
        switch (key) {
            case PERSONALIZATION: return "personalization";
            case CHIME: return "chime";
            case TWILIGHT: return "twilight";
            case HORN: return "horn";
            case AUTO_EXIT_SEAT:
            case RECALL_POSITIONS: return "seat";
            case FLASH_UNLOCK:
            case LIGHTS_UNLOCK: return "lights";
            case DOORS_UNLOCK: return "doors_unlock";
            case DELAYED_LOCKING: return "delayed_locking";
            case WINDOW: return "window";
            default: return "mirror";
        }
    }

    /** For a switch that is one bit of a setting's byte (seat, lights): that bit's mask, else 0. */
    private static int mask(String key) {
        String name;
        switch (key) {
            case AUTO_EXIT_SEAT: name = "auto_exit_seat"; break;
            case RECALL_POSITIONS: name = "recall_positions"; break;
            case FLASH_UNLOCK: name = "flash_unlock"; break;
            case LIGHTS_UNLOCK: name = "lights_unlock"; break;
            default: return 0;
        }
        return 1 << Class2.setting(settingOf(key)).bits.get(name);
    }

    // ---------- values by key (the Car settings page) ----------

    boolean on(String key) {
        switch (key) {
            case PERSONALIZATION: return personalization;
            case AUTO_EXIT_SEAT:
            case RECALL_POSITIONS: return (seat & mask(key)) != 0;
            case WINDOW: return window;
            case MIRROR: return mirror;
            case CHIME: return chime;
            case DELAYED_LOCKING: return delayedLocking;
            case DOORS_UNLOCK: return doorsUnlockKeyOff;
            case HORN: return horn;
            case FLASH_UNLOCK:
            case LIGHTS_UNLOCK: return (lights & mask(key)) != 0;
            default: return false;
        }
    }

    /** Sets a switch's value here (nothing is sent). */
    void set(String key, boolean v) {
        switch (key) {
            case PERSONALIZATION: personalization = v; break;
            case AUTO_EXIT_SEAT:
            case RECALL_POSITIONS: seat = v ? seat | mask(key) : seat & ~mask(key); break;
            case WINDOW: window = v; break;
            case MIRROR: mirror = v; break;
            case CHIME: chime = v; break;
            case DELAYED_LOCKING: delayedLocking = v; break;
            case DOORS_UNLOCK: doorsUnlockKeyOff = v; break;
            case HORN: horn = v; break;
            case FLASH_UNLOCK:
            case LIGHTS_UNLOCK: lights = v ? lights | mask(key) : lights & ~mask(key); break;
            default: break;
        }
    }

    /** The frames that write one setting's current value, as the radio sent them. */
    String[] frames(String key) {
        switch (key) {
            case AUTO_EXIT_SEAT:
            case RECALL_POSITIONS: return Class2.setting("seat").write(seat);
            case FLASH_UNLOCK:
            case LIGHTS_UNLOCK: return Class2.setting("lights").write(lights);
            case TWILIGHT: return Class2.setting("twilight").write(twilight);
            case PERSONALIZATION:
            case WINDOW:
            case MIRROR:
            case CHIME:
            case DELAYED_LOCKING:
            case DOORS_UNLOCK:
            case HORN: return Class2.setting(settingOf(key)).write(on(key) ? 1 : 0);
            default: return new String[0];
        }
    }

    /**
     * Sends one setting now (the Car settings page), then the module's read, so its answer confirms it
     * (answeredAt). Returns false if no board is connected.
     */
    boolean write(String key) {
        String[] w = frames(key);
        String[] all = java.util.Arrays.copyOf(w, w.length + 1);
        all[w.length] = readFrame(key);
        return Amp.sendRaw(all);
    }

    /** The one read (of READS) that a setting's module answers. */
    static String readFrame(String key) {
        return Class2.setting(settingOf(key)).read;
    }

    /** Uptime ms the module last answered this setting for the driver in the seat; 0 = not yet. */
    static long answeredAt(CarStatus s, String key) {
        if (s == null) {
            return 0;
        }
        Class2.Setting st = Class2.setting(settingOf(key));
        return s.moduleSettingAt(st.function, st.module, st.item);
    }

    /** A setting's value as a number: Twilight Delay's seconds, else 1 on, 0 off. */
    int value(String key) {
        return TWILIGHT.equals(key) ? twilight : on(key) ? 1 : 0;
    }

    void setValue(String key, int v) {
        if (TWILIGHT.equals(key)) {
            twilight = v;
        } else {
            set(key, v != 0);
        }
    }

    /** The bit in known for a setting: its place in app/class2.json's settings, as read() counts. */
    private static int bit(String key) {
        String name = settingOf(key);
        int i = 0;
        for (Class2.Setting st : Class2.settings()) {
            if (st.name.equals(name)) {
                return 1 << i;
            }
            i++;
        }
        throw new IllegalArgumentException("app/class2.json: no setting " + name);
    }

    /** Whether this setting's value came from the car, not a default. */
    boolean knows(String key) {
        return (known & bit(key)) != 0;
    }

    private static final String[] ALL = {PERSONALIZATION, TWILIGHT, AUTO_EXIT_SEAT, WINDOW, MIRROR, CHIME,
        DELAYED_LOCKING, DOORS_UNLOCK, HORN, FLASH_UNLOCK};
    private static long keptUpTo;

    /**
     * Driver n, in the seat: their last-kept values with what the modules have answered since laid
     * over them, kept again when there is a new answer. Never null.
     */
    static CarFeatures keep(Context c, int driver, CarStatus s) {
        CarFeatures k = cached(c, driver);
        if (k == null) {
            k = new CarFeatures();
        }
        long newest = 0;
        for (String key : ALL) {
            newest = Math.max(newest, answeredAt(s, key));
        }
        if (newest > 0 && k.read(s) && newest != keptUpTo) {
            keptUpTo = newest;
            k.readAt = System.currentTimeMillis();
            k.save(c, driver);
        }
        return k;
    }

    /** Whether a setting can be written on this car and board now (CarCheck): its module was heard. */
    static boolean mayWrite(Context c, String key) {
        return CarCheck.now(c).settingBlocked(settingOf(key)) == null;
    }

    // ---------- each driver's last-read copy ----------

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("car_features", Context.MODE_PRIVATE);
    }

    /** Keeps these values as driver n's, read just now. */
    void save(Context c, int driver) {
        try {
            JSONObject o = new JSONObject();
            o.put("pers", personalization).put("seat", seat).put("lights", lights).put("twilight", twilight)
                .put("horn", horn).put("delayed", delayedLocking).put("doors", doorsUnlockKeyOff).put("window", window)
                .put("mirror", mirror).put("chime", chime).put("at", System.currentTimeMillis()).put("known", known);
            prefs(c).edit().putString("d" + driver, o.toString()).apply();
        } catch (org.json.JSONException ignored) {
            // nothing kept
        }
    }

    /** Driver n's values as last read, or null if they never have been. */
    static CarFeatures cached(Context c, int driver) {
        String s = prefs(c).getString("d" + driver, null);
        if (s == null) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(s);
            CarFeatures f = new CarFeatures();
            f.personalization = o.optBoolean("pers", true);
            f.seat = o.optInt("seat", 0x20);
            f.lights = o.optInt("lights", 0x30);
            f.twilight = o.optInt("twilight", 0);
            f.horn = o.optBoolean("horn", true);
            f.delayedLocking = o.optBoolean("delayed", true);
            f.doorsUnlockKeyOff = o.optBoolean("doors", true);
            f.window = o.optBoolean("window", false);
            f.mirror = o.optBoolean("mirror", false);
            f.chime = o.optBoolean("chime", false);
            f.readAt = o.optLong("at", 0);
            f.known = o.optInt("known", 0);
            return f;
        } catch (org.json.JSONException e) {
            return null;
        }
    }
}
