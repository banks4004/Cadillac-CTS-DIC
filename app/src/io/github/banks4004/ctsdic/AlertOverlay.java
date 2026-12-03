package io.github.banks4004.ctsdic;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One warning banner drawn as a system overlay: a dark gray rounded card with the message in white,
 * centered, clearing itself after a few seconds.
 *
 * The window is NOT touchable, so taps fall through to whatever is underneath. That matters on the
 * head unit: a banner over Android Auto must not swallow presses meant for the map.
 */
public final class AlertOverlay {

    // The banner: dark gray, a touch lighter at the top, with white text; in the light theme, white
    // shading to pale gray with dark text, and a firmer edge so it stands off a light screen.
    private static final int CARD_TOP = 0xFF3B3F45;
    private static final int CARD_BOTTOM = 0xFF272A2F;
    private static final int CARD_EDGE = 0x24FFFFFF;
    private static final int ON_CARD = 0xFFFFFFFF;
    private static final int LIGHT_TOP = 0xFFFFFFFF;
    private static final int LIGHT_BOTTOM = 0xFFE9EBEE;
    private static final int LIGHT_EDGE = 0x3316181C;
    private static final int LIGHT_ON_CARD = 0xFF16181C;

    private static final long SHOW_MS = 3000;

    /**
     * A chatty source must never be able to bury the screen in banners. Only one is ever up, and
     * a new one cannot follow sooner than this. The real Class 2 bus is busy enough to need it.
     */
    private static final long MIN_GAP_MS = 1500;
    private static volatile boolean showing = false;
    private static volatile long lastShownAt = 0;

    /** A banner's message. */
    public static final class Msg {
        final String text;
        /**
         * Replace a banner that is showing at once, instead of waiting its turn. Off by default; on
         * for the traction button's banners, so each press shows its result straight away.
         */
        final boolean interrupt;
        /** A smaller second line under the message, or null. */
        final String detail;
        final long showMs;
        /** Chime as it appears (WarningChime): the car's warnings and alerts, nothing else. */
        final boolean chime;

        Msg(String text) {
            this(text, false);
        }

        Msg(String text, boolean interrupt) {
            this(text, interrupt, null, SHOW_MS);
        }

        /** A message with a second line, up for showMs (longer than a warning, to be read). */
        Msg(String text, String detail, long showMs) {
            this(text, false, detail, showMs);
        }

        private Msg(String text, boolean interrupt, String detail, long showMs) {
            this(text, interrupt, detail, showMs, false);
        }

        private Msg(String text, boolean interrupt, String detail, long showMs, boolean chime) {
            this.text = text;
            this.interrupt = interrupt;
            this.detail = detail;
            this.showMs = showMs;
            this.chime = chime;
        }

        /** A warning or alert from the car: a banner like any other, with the chime as it appears. */
        static Msg warning(String text) {
            return new Msg(text, false, null, SHOW_MS, true);
        }
    }

    private AlertOverlay() {
    }

    /**
     * Shows one banner. If one is already up or the last was too recent, this one waits and follows
     * when allowed: banners come from state changes, so a dropped one would never be repeated. Only
     * the latest waits, so a flood still yields a single banner. A banner marked `interrupt` instead
     * replaces whatever is showing at once (anything waiting still follows it).
     */
    public static void show(final Context context, Msg msg) {
        long now = android.os.SystemClock.uptimeMillis();
        if (msg.interrupt) {
            takeDownCurrent();
        } else if (showing || now - lastShownAt < MIN_GAP_MS) {
            if (pending == null && !showing) {
                MAIN.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        showPending(context);
                    }
                }, MIN_GAP_MS - (now - lastShownAt));
            }
            pending = msg;
            return;
        }
        final WindowManager wm =
            (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            return;
        }
        showing = true;
        lastShownAt = now;
        final View card = buildCard(context, msg);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            bannerWidth(context),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(context, 40);

        try {
            wm.addView(card, lp);
        } catch (RuntimeException e) {
            // No overlay permission, or the window manager refused it. Nothing to clean up.
            showing = false;
            return;
        }
        // Here, as the banner actually appears: one that waited its turn chimes when it shows, and one
        // replaced while waiting never does.
        if (msg.chime && AppSettings.on(context, AppSettings.WARNING_CHIME)) {
            WarningChime.play(context);
        }
        currentWm = wm;
        currentCard = card;
        currentRemoval = new Runnable() {
            @Override
            public void run() {
                takeDownCurrent();
                if (pending != null) {
                    MAIN.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            showPending(context);
                        }
                    }, MIN_GAP_MS);
                }
            }
        };
        MAIN.postDelayed(currentRemoval, msg.showMs);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WindowManager currentWm;
    private static View currentCard;
    private static Runnable currentRemoval;

    /** Removes the banner on screen now, if there is one, and cancels its timer. */
    private static void takeDownCurrent() {
        if (currentRemoval != null) {
            MAIN.removeCallbacks(currentRemoval);
            currentRemoval = null;
        }
        if (currentCard != null) {
            try {
                currentWm.removeView(currentCard);
            } catch (RuntimeException ignored) {
                // Already gone.
            }
            currentCard = null;
        }
        showing = false;
    }

    /** The banner waiting behind the last one, if any. Main thread only. */
    private static Msg pending;

    private static void showPending(Context context) {
        Msg msg = pending;
        pending = null;
        if (msg != null) {
            show(context, msg);
        }
    }

    /** A third of the screen's width (1280 on the head unit, so about 427 px). */
    static int bannerWidth(Context context) {
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        return Math.max(m.widthPixels, m.heightPixels) / 3;
    }

    /**
     * The card: dark gray with a slight top-to-bottom gradient and a faint edge, the message in
     * white, centered, on one line (light theme: the same in white and pale gray with dark text). No
     * icon, and the same look for every kind of message.
     */
    static View buildCard(Context context, Msg msg) {
        boolean light = Palette.of(context).light;
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            light ? new int[] {LIGHT_TOP, LIGHT_BOTTOM} : new int[] {CARD_TOP, CARD_BOTTOM});
        bg.setCornerRadius(dp(context, 14));
        bg.setStroke(Math.max(1, dp(context, 1)), light ? LIGHT_EDGE : CARD_EDGE);
        card.setBackground(bg);
        card.setPadding(dp(context, 18), dp(context, 19), dp(context, 18), dp(context, 19));

        TextView text = new TextView(context);
        text.setText(msg.text);
        text.setTextColor(light ? LIGHT_ON_CARD : ON_CARD);
        text.setMaxLines(1);
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        // Shrinks to fit the longest message (COMPETITIVE DRIVING MODE) rather than wrapping.
        text.setAutoSizeTextTypeUniformWithConfiguration(12, 24, 1, TypedValue.COMPLEX_UNIT_SP);
        card.addView(text, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 30)));
        if (msg.detail != null) {
            TextView detail = new TextView(context);
            detail.setText(msg.detail);
            detail.setTextColor(light ? LIGHT_ON_CARD : ON_CARD);
            detail.setAlpha(0.8f);
            detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            detail.setMaxLines(2);
            detail.setGravity(Gravity.CENTER);
            detail.setPadding(0, dp(context, 8), 0, 0);
            card.addView(detail, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        return card;
    }

    static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}
