package io.github.banks4004.ctsdic;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Debug: the overlay permission, the Class 2 board (status and the latest lines), the modules heard
 * and the bus log. Shown in Settings' Debug section.
 */
final class DebugPanel {

    private final Activity a;
    private final Palette pal;
    private final Switch logToggle;
    private final TextView carText;
    private final TextView permission, serial, lines;

    DebugPanel(final Activity a, Palette pal, LinearLayout root) {
        this.a = a;
        this.pal = pal;

        permission = new TextView(a);
        permission.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        permission.setPadding(0, dp(6), 0, dp(14));
        permission.setClickable(true);
        permission.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + a.getPackageName())));
            }
        });
        root.addView(permission);

        root.addView(heading("CLASS 2 BOARD"));
        serial = new TextView(a);
        serial.setTextColor(pal.subtle);
        serial.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        root.addView(serial);

        lines = monoBox(root);

        // the modules heard, raw (Settings, This Car has what they mean)
        root.addView(heading("MODULES HEARD"));
        carText = new TextView(a);
        carText.setTextColor(pal.subtle);
        carText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        root.addView(carText);

        root.addView(heading("BUS LOG"));
        TextView logWhere = new TextView(a);
        logWhere.setTextColor(pal.subtle);
        logWhere.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        logWhere.setPadding(0, 0, 0, dp(8));
        logWhere.setText("Saved on this unit, one file per drive, in Android/data/" + a.getPackageName() + "/files/logs");
        root.addView(logWhere);
        logToggle = toggle("Record bus log", new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton view, boolean on) {
                if (view.isPressed()) {      // ignore the programmatic set in refresh()
                    BusLog.setRecording(a, on);
                }
            }
        });
        root.addView(logToggle);
    }

    void refresh() {
        boolean granted = Settings.canDrawOverlays(a);
        permission.setText(granted
            ? "Overlay permission granted"
            : "Overlay permission NOT granted — tap here to fix");
        permission.setTextColor(granted ? pal.ok : pal.alert);

        serial.setText(Class2LinkService.usbStatus + "   —   " + SerialReader.totalLines() + " lines\nTransmit check: "
            + Class2LinkService.txCheckText());
        lines.setText(SerialReader.recentText());

        carText.setText(carText());

        logToggle.setChecked(BusLog.recording());
    }

    private TextView heading(String label) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(pal.subtle);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setLetterSpacing(0.1f);
        t.setPadding(0, dp(18), 0, dp(6));
        return t;
    }

    /** The module addresses heard since the bus woke, raw; Settings, This Car says what they mean. */
    private String carText() {
        CarStatus s = Class2LinkService.carStatus();
        StringBuilder b = new StringBuilder();
        if (s != null) {
            for (int m : s.modulesHeard()) {
                b.append(b.length() > 0 ? " " : "").append(String.format(java.util.Locale.US, "%02X", m));
            }
        }
        return (b.length() > 0 ? b.toString() : "none yet") + (s != null && s.censusSettled(android.os.SystemClock.uptimeMillis())
            ? "  (settled)" : "") + "\nWhat they mean, and how this car differs from the tested car, can be found in the "
            + "This Car menu in Settings.";
    }

    /** A big switch on a card. */
    private Switch toggle(String label, CompoundButton.OnCheckedChangeListener onChange) {
        Switch s = new Switch(a);
        s.setText(label);
        s.setTextColor(pal.text);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        s.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.card);
        bg.setCornerRadius(dp(16));
        s.setBackground(bg);
        s.setOnCheckedChangeListener(onChange);
        return s;
    }

    /** A box of monospaced text on the panel color, full width. */
    private TextView monoBox(LinearLayout root) {
        TextView t = new TextView(a);
        t.setTextColor(pal.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.MONOSPACE);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.panel);
        bg.setCornerRadius(dp(10));
        t.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        root.addView(t, lp);
        return t;
    }

    private int dp(int v) {
        return AlertOverlay.dp(a, v);
    }
}
