package io.github.banks4004.ctsdic;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The pop-up when this car or board differs from the one the app was tested on (CarCheck): what differs
 * in plain words, Details (the This Car page) and OK, and "Don't show again for this car", which holds
 * until the VIN or the differences change. Over any app, like the warning banners, but touchable; the
 * service shows it only once the module check has settled and the car is stopped.
 */
final class CarNotice {

    private static View showing;

    private CarNotice() {
    }

    static void show(final Context context, final CarCheck.Verdict v) {
        if (showing != null) {
            return;
        }
        final WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            return;
        }
        Palette pal = Palette.of(context);
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.card);
        bg.setCornerRadius(dp(context, 16));
        bg.setStroke(Math.max(1, dp(context, 1)), pal.ink(0x30));
        card.setBackground(bg);
        card.setPadding(dp(context, 24), dp(context, 20), dp(context, 24), dp(context, 14));

        TextView title = text(context, "Not quite the car this app was tested on", 20, pal.text);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        card.addView(title);
        TextView body = text(context, String.join(" ", v.differences), 16, pal.text);
        body.setPadding(0, dp(context, 10), 0, 0);
        card.addView(body);
        TextView tested = text(context, "Tested on a " + Class2.referenceTested() + ".", 13, pal.subtle);
        tested.setPadding(0, dp(context, 8), 0, 0);
        card.addView(tested);

        final CheckBox never = new CheckBox(context);
        never.setText("Don't show again for this car");
        never.setTextColor(pal.text);
        never.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        nl.topMargin = dp(context, 10);
        card.addView(never, nl);

        LinearLayout buttons = new LinearLayout(context);
        buttons.setGravity(Gravity.END);
        final View cardView = card;
        TextView details = button(context, pal, "Details", false);
        TextView ok = button(context, pal, "OK", true);
        details.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                close(context, wm, cardView, never.isChecked(), v);
                Intent i = new Intent(context, SettingsActivity.class);
                i.putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_THIS_CAR);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(i);
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                close(context, wm, cardView, never.isChecked(), v);
            }
        });
        buttons.addView(details);
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        ol.leftMargin = dp(context, 12);
        buttons.addView(ok, ol);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        bl.topMargin = dp(context, 8);
        card.addView(buttons, bl);

        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            Math.min(dp(context, 620), Math.max(m.widthPixels, m.heightPixels) * 11 / 20),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        try {
            wm.addView(card, lp);
            showing = card;
        } catch (RuntimeException e) {
            // no overlay permission: the This Car page still says it all
        }
    }

    private static void close(Context context, WindowManager wm, View card, boolean never, CarCheck.Verdict v) {
        if (never) {
            CarIdentity.dismissNotice(context, v.fingerprint());
        }
        try {
            wm.removeView(card);
        } catch (RuntimeException ignored) {
            // already gone
        }
        showing = null;
    }

    private static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    private static TextView button(Context c, Palette pal, String label, boolean main) {
        TextView b = text(c, label, 16, main ? pal.bg : pal.text);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 22), dp(c, 12), dp(c, 22), dp(c, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 12));
        if (main) {
            bg.setColor(pal.text);
        } else {
            bg.setStroke(Math.max(1, dp(c, 1)), pal.ink(0x50));
        }
        b.setBackground(bg);
        return b;
    }

    private static int dp(Context c, int v) {
        return AlertOverlay.dp(c, v);
    }
}
