package io.github.banks4004.ctsdic;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

/**
 * The chime that goes with a warning pop-up (Settings → Pop-ups): two short, soft, low notes, made here
 * rather than read from a sound file. It plays through the head unit's media audio, the path these units
 * send to the car's speakers, mixed over whatever is playing. It asks for no audio focus: it lasts well
 * under a second, and asking would pause some music players.
 */
final class WarningChime {

    private static final int RATE = 44100;
    private static final float NOTE_HZ = 329.6f;               // E4, both notes
    private static final float[] STARTS = {0f, 0.16f};        // seconds
    private static final float LENGTH_S = 0.6f;
    private static final float ATTACK_S = 0.014f;             // a smooth start, so it never clicks
    private static final float DECAY_S = 0.11f;
    private static final float SILENT_BY_S = 0.4f;            // each note is gone this long after it starts

    private static short[] samples;                            // made once at full level; volume is applied per play
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WarningChime() {
    }

    /** Plays the chime at the volume set in Settings. */
    static void play(Context c) {
        play(AppSettings.chimeVolume(c) / 100f);
    }

    /** Plays the chime at `level`, 0 to 1 (the preview passes the slider's). Main thread. */
    static void play(float level) {
        if (level <= 0f) {
            return;
        }
        short[] s = samples();
        final AudioTrack track;
        try {
            track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                .setAudioFormat(new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(s.length * 2)
                .build();
            track.write(s, 0, s.length);
            // Heard loudness follows roughly the square of the gain, so the slider feels even.
            track.setVolume(level * level);
            track.play();
        } catch (RuntimeException e) {
            return;                                            // no audio output, or it refused: the banner still shows
        }
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                track.release();
            }
        }, s.length * 1000L / RATE + 300);
    }

    private static synchronized short[] samples() {
        if (samples == null) {
            float[] x = new float[(int) (LENGTH_S * RATE)];
            for (float start : STARTS) {
                note(x, start);
            }
            int fade = (int) (0.05f * RATE);
            for (int i = 0; i < fade; i++) {
                float f = (float) i / (fade - 1);
                x[x.length - fade + i] *= (1f - f) * (1f - f);
            }
            float peak = 0f;
            for (float v : x) {
                peak = Math.max(peak, Math.abs(v));
            }
            short[] s = new short[x.length];
            for (int i = 0; i < x.length; i++) {
                s[i] = (short) Math.round(x[i] / peak * 0.9f * Short.MAX_VALUE);
            }
            samples = s;
        }
        return samples;
    }

    /** Adds one short, pure note to x: a raised-cosine start, a quick exponential fade, a smooth stop. */
    private static void note(float[] x, float start) {
        int from = (int) (start * RATE);
        for (int i = from; i < x.length; i++) {
            double t = (i - from) / (double) RATE;
            if (t >= SILENT_BY_S) {
                break;
            }
            double rise = t < ATTACK_S ? Math.pow(Math.sin(Math.PI / 2 * t / ATTACK_S), 2) : 1.0;
            double stop = Math.min(1.0, (SILENT_BY_S - t) / 0.1);
            x[i] += (float) (rise * Math.exp(-t / DECAY_S) * stop * Math.sin(2 * Math.PI * NOTE_HZ * t));
        }
    }
}
