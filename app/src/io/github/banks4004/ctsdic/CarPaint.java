package io.github.banks4004.ctsdic;

import android.content.Context;

/**
 * The 3D car's paint (Settings → Appearance → Paint): the 2006 CTS's factory colors. Cadillac's names; the codes
 * and swatches are the paint supplier's (paintscratch.com, 2006 Cadillac CTS), matched to the names by
 * color. Infrared, the model's own paint, keeps the ramp tuned in Blender. The others are made from
 * their swatch the same way: the swatch in linear light, scaled as Infrared's ramp is to its own
 * swatch, then the same darker steps toward the edges.
 */
final class CarPaint {

    static final class Color {
        final String id, name, code;
        final int rgb;

        Color(String id, String name, String code, int rgb) {
            this.id = id;
            this.name = name;
            this.code = code;
            this.rgb = rgb;
        }
    }

    static final String INFRARED = "infrared";
    static final Color[] ALL = {                   // the default first
        new Color(INFRARED, "Infrared", "80 / WA301N, tintcoat", 0x891C11),
        new Color("black_raven", "Black Raven", "41 / WA8555", 0x020202),
        new Color("white_diamond", "White Diamond", "98 / WA800J, tricoat", 0xFFFFEB),
        new Color("light_platinum", "Light Platinum", "67 / WA994L", 0xDFDED7),
        new Color("silver_smoke", "Silver Smoke", "42 / WA911L", 0xB3B8BB),
        new Color("stealth_gray", "Stealth Gray", "46 / WA928L", 0x484A4D),
        new Color("blue_chip", "Blue Chip", "25 / WA722J", 0x245668),
        new Color("sand_storm", "Sand Storm", "15 / WA929L", 0xD3C69B),
        new Color("radiant_bronze", "Radiant Bronze", "53 / WA317N", 0x726858),
        new Color("blackberry", "Blackberry", "71 / WA320N", 0x524850),
    };

    // Infrared's tuned ramp against its swatch: facing at about half the swatch, then the middle and
    // edge-on steps at these fractions of facing.
    private static final float FACING = 0.52f, MIDDLE = 0.42f, EDGE = 0.115f;

    private static volatile String chosenId;
    private static volatile float[] chosenRamp;     // null: the model's own paint

    private CarPaint() {
    }

    static String chosen(Context c) {
        if (chosenId == null) {
            use(AppSettings.carColor(c));
        }
        return chosenId;
    }

    static void choose(Context c, String id) {
        AppSettings.setCarColor(c, id);
        use(id);
    }

    /** The paint ramp to draw (facing, middle, edge-on; linear light), or null for the model's own. */
    static float[] ramp(Context c) {
        chosen(c);
        return chosenRamp;
    }

    private static void use(String id) {
        Color color = null;
        for (Color k : ALL) {
            if (k.id.equals(id)) {
                color = k;
            }
        }
        if (color == null || color.id.equals(INFRARED)) {
            chosenRamp = null;
            chosenId = INFRARED;
            return;
        }
        float[] r = new float[9];
        for (int ch = 0; ch < 3; ch++) {
            float facing = linear((color.rgb >> (16 - 8 * ch)) & 255) * FACING;
            r[ch] = facing;
            r[3 + ch] = facing * MIDDLE;
            r[6 + ch] = facing * EDGE;
        }
        chosenRamp = r;
        chosenId = color.id;
    }

    private static float linear(int srgb8) {
        float s = srgb8 / 255f;
        return s <= 0.04045f ? s / 12.92f : (float) Math.pow((s + 0.055f) / 1.055f, 2.4f);
    }
}
