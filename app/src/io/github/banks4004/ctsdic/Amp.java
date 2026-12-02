package io.github.banks4004.ctsdic;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Arrays;
import java.util.Locale;

/**
 * Talking to the factory Bose amplifier as the radio would: the amp commands in app/class2.json
 * (amp_command's header, then the item and its bytes; the amp echoes each as amp_echo). Shared by
 * Settings → Audio, the home screen's volume buttons and the service's "Restore each driver's sound".
 * Every frame goes through the board, once the transmit check has passed.
 */
final class Amp {

    static final int VOLUME = Class2.itemCode("amp_volume");
    static final int VOLUME_MAX = (int) Class2.steps("volume")[1];
    /** The radio's header for a command to the amp: amp_command's first three bytes. */
    private static final String HEADER = Class2.message("amp_command").pattern.text.substring(0, 8);
    private static final long TX_OFF_AFTER_MS = 4000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable TX_OFF = new Runnable() {
        @Override
        public void run() {
            Class2LinkService.sendToBoard("TX OFF");
        }
    };
    /** Uptime ms of the last send from anywhere in the app, 0 = none. */
    static volatile long lastSentAt;

    private Amp() {
    }

    /** Items are kept by item and sub-item, its first byte: 80, or A0 / A1 in some sent at wake. */
    static int key(int item, int sub) {
        return item << 8 | (sub & 0xFF);
    }

    static int keyOf(int item, int[] bytes) {
        return key(item, bytes.length > 0 ? bytes[0] : 0);
    }

    static int volumeLevel(int b) {
        return Class2.decodeInt("amp_volume", "level", b);
    }

    static int volumeByte(int level) {
        return Class2.encode("amp_volume", "level", level);
    }

    /**
     * The frames for a volume change, as the radio sends them at its end stops:
     * down to 0 is amp_mute_at_zero then the level; up from 0 is amp_unmute then the level.
     */
    static int[][] volumeFrames(int from, int to) {
        int[] set = Class2.ampItem("amp_volume", "level", to);
        if (to == 0 && from > 0) {
            return new int[][] {Class2.ampItem("amp_mute_at_zero"), set};
        }
        if (from == 0 && to > 0) {
            return new int[][] {Class2.ampItem("amp_unmute"), set};
        }
        return new int[][] {set};
    }

    /**
     * Sends frames in order, each the item then its bytes, and turns the board's TX off once things
     * have been quiet a few seconds. False if no board is connected.
     */
    static boolean send(int[]... frames) {
        if (!sendUnrecorded(frames)) {
            return false;
        }
        Context c = Class2LinkService.context();
        if (c != null) {
            for (int[] f : frames) {
                DriverSound.noteSent(c, f);
            }
        }
        return true;
    }

    /** As send, but not kept as the driver's sound: the caller records it itself (Settings, Audio). */
    static boolean sendUnrecorded(int[]... frames) {
        Context c = Class2LinkService.context();
        if (c != null && CarCheck.blocks(c, "audio")) {
            return false;                                // no amp on this car, or the board can't send
        }
        String[] lines = new String[frames.length + 1];
        lines[0] = "TX ON";
        CarStatus s = Class2LinkService.carStatus();
        for (int i = 0; i < frames.length; i++) {
            StringBuilder frame = new StringBuilder("TX " + HEADER);
            for (int b : frames[i]) {
                frame.append(String.format(Locale.US, " %02X", b & 0xFF));
            }
            lines[i + 1] = frame.toString();
            if (s != null) {
                s.noteAmpSent(frames[i][0], Arrays.copyOfRange(frames[i], 1, frames[i].length));
            }
        }
        if (!Class2LinkService.sendToBoard(lines)) {
            return false;
        }
        lastSentAt = SystemClock.uptimeMillis();
        MAIN.removeCallbacks(TX_OFF);
        MAIN.postDelayed(TX_OFF, TX_OFF_AFTER_MS);
        return true;
    }

    /**
     * Sends whole frames (hex, no CRC), e.g. the Car settings' writes and the oil life reset, the
     * same way: TX on, the frames, TX off once it has been quiet a few seconds. False if no board.
     */
    static boolean sendRaw(String... frames) {
        String[] lines = new String[frames.length + 1];
        lines[0] = "TX ON";
        for (int i = 0; i < frames.length; i++) {
            lines[i + 1] = "TX " + frames[i];
        }
        if (!Class2LinkService.sendToBoard(lines)) {
            return false;
        }
        lastSentAt = SystemClock.uptimeMillis();
        MAIN.removeCallbacks(TX_OFF);
        MAIN.postDelayed(TX_OFF, TX_OFF_AFTER_MS);
        return true;
    }

    /** An item's bytes as they stand: what we sent, the amp's echo, or the car's, newest first. */
    static int[] current(CarStatus s, int key, int[] fallback) {
        CarStatus.AmpItem a = s != null ? s.ampItems().get(key) : null;
        int[] best = fallback;
        long bestAt = -1;
        if (a != null) {
            if (a.car != null && a.carAt > bestAt) {
                best = a.car;
                bestAt = a.carAt;
            }
            if (a.ours != null && a.oursAt > bestAt) {
                best = a.ours;
                bestAt = a.oursAt;
            }
            if (a.amp != null && a.ampAt > bestAt) {
                best = a.amp;
            }
        }
        return best != null ? best.clone() : null;
    }

    /** The amp's volume level as it stands, or -1 if it hasn't been seen since the app started. */
    static int volume(CarStatus s) {
        int[] b = current(s, key(VOLUME, 0x80), null);
        return b != null && b.length > 1 ? volumeLevel(b[1]) : -1;
    }

    /**
     * One volume step from the home screen: sent, and kept as the driver's volume (DriverSound). Starts
     * from the level the car last set (14 from the radio interface) when none has been seen.
     */
    static boolean stepVolume(Context c, int dir) {
        stepVolumeTo(c, dir);
        return lastStepSent;
    }

    private static int lastAsked = -1;
    private static long lastAskedAt;
    private static boolean lastStepSent;

    /**
     * Steps the volume and returns the level asked for. A step within a second of the last one counts
     * from that one, not from the amp's echo (which may not be back yet when a knob turns quickly).
     * Without a board nothing is sent, but the level still moves so the bar can show it.
     */
    static int stepVolumeTo(Context c, int dir) {
        long now = SystemClock.uptimeMillis();
        int was = now - lastAskedAt < 1000 && lastAsked >= 0 ? lastAsked : volume(Class2LinkService.carStatus());
        if (was < 0) {
            was = lastAsked >= 0 ? lastAsked : AppSettings.ampVolume(c) >= 0 ? AppSettings.ampVolume(c) : 14;
        }
        int to = Math.max(0, Math.min(VOLUME_MAX, was + dir));
        lastAsked = to;
        lastAskedAt = now;
        lastStepSent = send(volumeFrames(was, to));
        return to;
    }
}
