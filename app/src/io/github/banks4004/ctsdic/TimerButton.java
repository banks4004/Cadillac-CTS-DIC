package io.github.banks4004.ctsdic;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * One launch timer beside the car (0-60 or the quarter mile): a caption, the time, and a line under it.
 * Tap arms it, a hold resets it (MainActivity wires those); this only draws a LaunchTimer's state.
 */
final class TimerButton extends LinearLayout {

    private final TextView caption, value, sub;
    private final GradientDrawable frame = new GradientDrawable();
    private final int stroke;
    private final Palette pal;

    TimerButton(Context c, Palette pal) {
        super(c);
        this.pal = pal;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = AlertOverlay.dp(c, 10);
        setPadding(pad, pad, pad, pad);
        stroke = Math.max(1, AlertOverlay.dp(c, 1));
        frame.setCornerRadius(AlertOverlay.dp(c, 14));
        frame.setColor(pal.light ? pal.card : 0x0DFFFFFF);
        setBackground(frame);
        caption = text(c, 12, pal.label);
        caption.setLetterSpacing(0.12f);
        value = text(c, 26, pal.text);
        sub = text(c, 12, pal.label);
        sub.setLetterSpacing(0.08f);
    }

    private TextView text(Context c, int sp, int color) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setSingleLine();
        addView(t);
        return t;
    }

    /**
     * Shows the timer as it stands. mphNow: the current speed (or -1); metric: km/h for speeds.
     */
    void show(String title, LaunchTimer timer, double mphNow, boolean metric, long now) {
        caption.setText(title);
        int state = timer != null ? timer.state() : LaunchTimer.IDLE;
        boolean live = state == LaunchTimer.ARMED || state == LaunchTimer.RUNNING;
        frame.setStroke(stroke, pal.ink(live ? 0xB0 : 0x40));
        String unit = metric ? "KM/H" : "MPH";
        switch (state) {
            case LaunchTimer.ARMED:
                boolean wait = timer.waitingForStop();
                set(value, wait ? "ARMED" : "READY", pal.text);
                sub.setText(wait ? "STOP TO START" : "LAUNCH TO START");
                break;
            case LaunchTimer.RUNNING:
                set(value, String.format(Locale.US, "%.1f s", timer.elapsedS(now)), pal.text);
                sub.setText(mphNow >= 0 ? Math.round(mphNow * (metric ? 1.609344 : 1)) + " " + unit : "");
                break;
            case LaunchTimer.DONE:
                set(value, String.format(Locale.US, "%.2f s", timer.resultS()), pal.text);
                sub.setText(timer.trapMph() > 0
                    ? Math.round(timer.trapMph() * (metric ? 1.609344 : 1)) + " " + unit + " TRAP"
                    : "HOLD TO RESET");
                break;
            default:
                set(value, "--", pal.dim);
                sub.setText("TAP TO ARM");
                break;
        }
    }

    private void set(TextView v, String text, int color) {
        v.setText(text);
        v.setTextColor(color);
    }
}
