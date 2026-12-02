package io.github.banks4004.ctsdic;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * The warnings that are on now, from the warning triangle on the home screen: one card each, in the
 * pop-up banners' style, stacked like a notification panel. Swipe a card sideways to dismiss it. A
 * warning the car is still sending comes straight back (they repeat about every 0.7 s while on);
 * one it has stopped sending stays gone. The list follows the car while the page is open.
 */
public class WarningsActivity extends Activity {

    private Palette pal;

    private LinearLayout list;
    private String shownKey = "";
    private boolean swiping;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, 300);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pal = Palette.of(this);
        pal.applyTo(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(28);
        root.setPadding(pad, dp(20), pad, pad);

        root.addView(PageHeader.make(this, "Warnings"));

        TextView hint = new TextView(this);
        hint.setText("Swipe one away to dismiss it. If the car is still sending it, it comes back.");
        hint.setTextColor(pal.subtle);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setPadding(0, dp(4), 0, dp(18));
        root.addView(hint);

        // The cards in a centered column, like a notification panel.
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        FrameLayout column = new FrameLayout(this);
        column.addView(list, new FrameLayout.LayoutParams(dp(640), FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL));
        root.addView(column, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ScrollView scroller = new ScrollView(this);
        scroller.setBackgroundColor(pal.bg);
        scroller.addView(root);
        setContentView(scroller);
    }

    @Override
    protected void onResume() {
        super.onResume();
        shownKey = "\u0000";                  // force a rebuild
        ui.post(refresher);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refresher);
        super.onPause();
    }

    /** Rebuilds the list when what is on changes; never in the middle of a swipe. */
    private void refresh() {
        if (swiping) {
            return;
        }
        if (Palette.of(this) != pal) {
            recreate();                          // the theme changed (Auto, with the headlights)
            return;
        }
        CarStatus s = Class2LinkService.carStatus();
        List<CarStatus.Warning> now = s != null ? s.warnings() : new java.util.ArrayList<CarStatus.Warning>();
        StringBuilder key = new StringBuilder();
        for (CarStatus.Warning w : now) {
            key.append(w.key).append(';');
        }
        if (key.toString().equals(shownKey)) {
            return;
        }
        shownKey = key.toString();
        list.removeAllViews();
        if (now.isEmpty()) {
            TextView none = new TextView(this);
            none.setText(s != null ? "No warnings" : "Not connected to the car");
            none.setTextColor(pal.subtle);
            none.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, dp(60), 0, 0);
            list.addView(none, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return;
        }
        for (CarStatus.Warning w : now) {
            View card = AlertOverlay.buildCard(this, new AlertOverlay.Msg(w.text));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            card.setOnTouchListener(new Swipe(w.key));
            list.addView(card, lp);
        }
    }

    /** Drag a card sideways; let go past a third of its width (or flick it) and it is dismissed. */
    private final class Swipe implements View.OnTouchListener {
        private final String key;
        private final int slop = ViewConfiguration.get(WarningsActivity.this).getScaledTouchSlop();
        private float downX, downY;
        private boolean dragging;
        private VelocityTracker velocity;

        Swipe(String key) {
            this.key = key;
        }

        @Override
        public boolean onTouch(final View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    dragging = false;
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(e);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    velocity.addMovement(e);
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true;
                        swiping = true;
                        v.getParent().requestDisallowInterceptTouchEvent(true);   // not a scroll
                    }
                    if (dragging) {
                        v.setTranslationX(dx);
                        v.setAlpha(Math.max(0f, 1f - Math.abs(dx) / v.getWidth()));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!dragging) {
                        recycle();
                        return true;
                    }
                    velocity.addMovement(e);
                    velocity.computeCurrentVelocity(1000);
                    float vx = velocity.getXVelocity();
                    recycle();
                    float dx = v.getTranslationX();
                    boolean flung = Math.abs(vx) > dp(900) && Math.signum(vx) == Math.signum(dx);
                    if (e.getActionMasked() == MotionEvent.ACTION_UP
                        && (Math.abs(dx) > v.getWidth() / 3f || flung)) {
                        v.animate().translationX(Math.signum(dx) * v.getWidth() * 1.2f).alpha(0f)
                            .setDuration(180).withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    CarStatus s = Class2LinkService.carStatus();
                                    if (s != null) {
                                        s.dismissed.put(key, SystemClock.uptimeMillis());
                                    }
                                    swiping = false;
                                    refresh();
                                }
                            }).start();
                    } else {
                        v.animate().translationX(0f).alpha(1f).setDuration(180)
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    swiping = false;
                                }
                            }).start();
                    }
                    return true;
                }
                default:
                    return true;
            }
        }

        private void recycle() {
            if (velocity != null) {
                velocity.recycle();
                velocity = null;
            }
        }
    }

    private int dp(int v) {
        return AlertOverlay.dp(this, v);
    }
}
