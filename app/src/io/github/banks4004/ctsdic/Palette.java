package io.github.banks4004.ctsdic;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.View;

/**
 * The app's colors: dark (white on black) or light (dark ink on a pale gray), chosen in Settings,
 * Appearance; Auto, the default, switches between them with the headlights. The pop-up banners and the
 * corner dots float over other apps and keep their own look.
 */
final class Palette {

    final boolean light;
    final int bg;          // the page, and the 3D scene's floor and backdrop
    final int text;        // values and titles
    final int dim;         // a value only last known, and "--"
    final int label;       // the captions over values
    final int icon;        // the gear and the warnings triangle
    final int subtle;      // explanations and headings on the settings pages
    final int card;        // the settings rows
    final int panel;       // the debug page's line box
    final int ok, warn, alert;

    static final Palette DARK = new Palette(false, 0xFF000000, 0xFFF2F2F2, 0x66F2F2F2, 0x88F2F2F2,
        0x80FFFFFF, 0xFF8A9099, 0xFF1B2027, 0xFF0D1014, 0xFF3DDC84, 0xFFFFB020, 0xFFFF5252);
    static final Palette LIGHT = new Palette(true, 0xFFF2F3F5, 0xFF16181C, 0x5C16181C, 0x8C16181C,
        0x8016181C, 0xFF656B74, 0xFFFFFFFF, 0xFFE4E6EA, 0xFF1E9E5A, 0xFFB26A00, 0xFFD32F2F);

    private Palette(boolean light, int bg, int text, int dim, int label, int icon, int subtle, int card,
                    int panel, int ok, int warn, int alert) {
        this.light = light;
        this.bg = bg;
        this.text = text;
        this.dim = dim;
        this.label = label;
        this.icon = icon;
        this.subtle = subtle;
        this.card = card;
        this.panel = panel;
        this.ok = ok;
        this.warn = warn;
        this.alert = alert;
    }

    static Palette of(Context c) {
        String t = AppSettings.theme(c);
        if (AppSettings.THEME_AUTO.equals(t)) {
            return autoDark(c) ? DARK : LIGHT;
        }
        return AppSettings.THEME_LIGHT.equals(t) ? LIGHT : DARK;
    }

    /**
     * Auto: dark while the headlights are on (low beams, DIM item 1, as the car reports them: off by
     * day with the daytime running lamps), switching at once. Until the car has said (the app started
     * after key-on and the headlamp read went unanswered), the dash backlight's night setting stands
     * in: it follows the park lamps, and the app's start-up read always gets it. With neither, or the
     * bus asleep (at key-off the lamps read off), the last choice holds; it is kept for the next start.
     */
    private static Boolean autoDark;

    private static synchronized boolean autoDark(Context c) {
        if (autoDark == null) {
            autoDark = AppSettings.autoWasDark(c);
        }
        CarStatus s = Class2LinkService.carStatus();
        if (s == null || !s.busAwake(android.os.SystemClock.uptimeMillis())) {
            return autoDark;               // nothing to go on: hold what we have
        }
        boolean on;
        if (s.lowKnown) {
            on = s.lamp(CarStatus.LOW);
        } else if (s.backlight >= 0) {
            on = s.backlight == 1;
        } else {
            return autoDark;
        }
        if (on != autoDark) {
            autoDark = on;
            AppSettings.setAutoWasDark(c, on);
        }
        return autoDark;
    }

    /** The ink color at the given alpha (0-255): lines and faint fills that suit either theme. */
    int ink(int alpha) {
        return (alpha << 24) | (text & 0xFFFFFF);
    }

    /** The window behind the page and the navigation bar, to match. */
    void applyTo(Activity a) {
        a.getWindow().setBackgroundDrawable(new ColorDrawable(bg));
        a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        a.getWindow().setNavigationBarColor(bg);
        View d = a.getWindow().getDecorView();
        int f = d.getSystemUiVisibility();
        d.setSystemUiVisibility(light ? f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            : f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
}
