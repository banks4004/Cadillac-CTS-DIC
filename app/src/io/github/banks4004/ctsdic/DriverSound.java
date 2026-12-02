package io.github.banks4004.ctsdic;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Each driver's amplifier sound, as the factory radio kept it per driver:
 * volume, balance, fade, bass / mid / treble, sound field (DSP) and auto volume (AVC).
 *
 * Every sound change the app sends (home screen volume, Settings) is
 * recorded here for the driver in the seat (Amp.send calls noteSent). The app sends a driver's whole set
 * at a driver change and after the radio interface resets the amp at a power-mode change
 * (Class2LinkService), as the factory radio did.
 */
final class DriverSound {

    int volume = -1;              // 0-28, -1 never set
    int balance = 0x80, fade = 0x80;                 // bytes: 00 left / front .. 80 .. FF right / back
    int bass = 0x80, mid = 0x80, treble = 0x80;      // bytes, 21.25 a step, 80 = 0
    int dsp;                      // 0 Normal, 01 Talk, 05 Driver seat, 06 Rear seat, 07 Spacious
    boolean avc;

    /** The sound field codes, in the radio's order, and their names (app/class2.json, sound_fields). */
    static final int[] DSP_CODES = new int[Class2.soundFields().size()];
    static final String[] DSP_NAMES = new String[DSP_CODES.length];

    static {
        int i = 0;
        for (java.util.Map.Entry<Integer, String> e : Class2.soundFields().entrySet()) {
            DSP_CODES[i] = e.getKey();
            DSP_NAMES[i++] = e.getValue();
        }
    }

    // the amp items a driver's sound is made of, by Amp's key (item, then its first byte)
    private static final int K_VOLUME = Class2.ampKey("amp_volume"), K_BALANCE = Class2.ampKey("amp_balance"),
        K_FADE = Class2.ampKey("amp_fade"), K_TONE = Class2.ampKey("amp_tone"),
        K_FIELD = Class2.ampKey("amp_sound_field"), K_NORMAL = Class2.ampKey("amp_sound_field_normal"),
        K_AVC_ON = Class2.ampKey("amp_avc_on"), K_AVC_OFF = Class2.ampKey("amp_avc_off");
    /** The tone frame the app sends: a new setting, not an answer to the amp. */
    private static final int TONE_NEW = Class2.commandCode("amp_tone", "kind", "a new setting");

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("driver_sound", Context.MODE_PRIVATE);
    }

    /** The driver in the seat: the car's word if it has said, else the last one it named, else 1. */
    static int active(Context c) {
        CarStatus s = Class2LinkService.carStatus();
        if (s != null && (s.driver == 1 || s.driver == 2)) {
            return s.driver;
        }
        return prefs(c).getInt("last_driver", 1);
    }

    /** The last driver the car named, kept across restarts (Class2LinkService), -1 if none yet. */
    static int lastDriver(Context c) {
        return prefs(c).getInt("last_driver", -1);
    }

    static void setLastDriver(Context c, int d) {
        prefs(c).edit().putInt("last_driver", d).apply();
    }

    static DriverSound of(Context c, int driver) {
        SharedPreferences p = prefs(c);
        String k = "d" + driver + "_";
        DriverSound s = new DriverSound();
        s.volume = p.getInt(k + "volume", -1);
        s.balance = p.getInt(k + "balance", 0x80);
        s.fade = p.getInt(k + "fade", 0x80);
        s.bass = p.getInt(k + "bass", 0x80);
        s.mid = p.getInt(k + "mid", 0x80);
        s.treble = p.getInt(k + "treble", 0x80);
        s.dsp = p.getInt(k + "dsp", 0);
        s.avc = p.getBoolean(k + "avc", false);
        return s;
    }

    void save(Context c, int driver) {
        String k = "d" + driver + "_";
        prefs(c).edit().putInt(k + "volume", volume).putInt(k + "balance", balance).putInt(k + "fade", fade)
            .putInt(k + "bass", bass).putInt(k + "mid", mid).putInt(k + "treble", treble).putInt(k + "dsp", dsp)
            .putBoolean(k + "avc", avc).apply();
    }

    /** One frame the app just sent the amp (item, bytes): recorded for the driver in the seat. */
    static void noteSent(Context c, int[] f) {
        if (f.length < 2) {
            return;
        }
        int d = active(c);
        DriverSound s = of(c, d);
        int key = Amp.key(f[0], f[1]);
        if (key == K_VOLUME && f.length > 2) {
            s.volume = Amp.volumeLevel(f[2]);
        } else if (key == K_BALANCE && f.length > 2) {
            s.balance = f[2];
        } else if (key == K_FADE && f.length > 2) {
            s.fade = f[2];
        } else if (key == K_TONE && f.length > 5) {
            s.bass = f[3];
            s.mid = f[4];
            s.treble = f[5];
        } else if (key == K_NORMAL) {
            s.dsp = 0;
        } else if (key == K_FIELD && f.length > 2) {
            s.dsp = f[2];
        } else if (key == K_AVC_ON) {
            s.avc = true;
        } else if (key == K_AVC_OFF) {
            s.avc = false;
        } else {
            return;
        }
        s.save(c, d);
    }

    /** The whole set as amp frames, as the radio sent them at a driver change; from the volume now. */
    int[][] frames(int volumeNow) {
        int[][] vol = volume >= 0 ? Amp.volumeFrames(Math.max(0, volumeNow), volume) : new int[0][];
        int[][] rest = {
            Class2.ampItemRaw("amp_balance", "step", balance),
            Class2.ampItemRaw("amp_fade", "step", fade),
            Class2.ampItemRaw("amp_tone", "kind", TONE_NEW, "bass", bass, "mid", mid, "treble", treble),
            dsp == 0 ? Class2.ampItem("amp_sound_field_normal") : Class2.ampItemRaw("amp_sound_field", "field", dsp),
            Class2.ampItem(avc ? "amp_avc_on" : "amp_avc_off"),
        };
        int[][] all = new int[vol.length + rest.length][];
        System.arraycopy(vol, 0, all, 0, vol.length);
        System.arraycopy(rest, 0, all, vol.length, rest.length);
        return all;
    }

    /** Sends driver n's whole set to the amp. False if no board is connected. */
    static boolean apply(Context c, int driver) {
        DriverSound s = of(c, driver);
        int now = Amp.volume(Class2LinkService.carStatus());
        return Amp.send(s.frames(now >= 0 ? now : 14));
    }

    /** One stepped control by index: 0 balance, 1 fade, 2 bass, 3 mid, 4 treble (bytes). */
    int get(int i) {
        switch (i) {
            case 0: return balance;
            case 1: return fade;
            case 2: return bass;
            case 3: return mid;
            default: return treble;
        }
    }

    void put(int i, int b) {
        switch (i) {
            case 0: balance = b; break;
            case 1: fade = b; break;
            case 2: bass = b; break;
            case 3: mid = b; break;
            default: treble = b; break;
        }
    }
}
