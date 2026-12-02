package io.github.banks4004.ctsdic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;

/**
 * The standing indicators, drawn over everything like the banners and, like them, not touchable:
 * a dot per warning that is on, bottom left, and a door
 * icon bottom right while a door is ajar. Each is its own small window, present only while needed.
 * Main thread only.
 */
final class StatusOverlay {

    private static final int DOT_DP = 28;
    private static final int GAP_DP = 12;
    private static final int MARGIN_DP = 18;
    private static final int DOOR_DP = 32;

    private static LinearLayout dots;
    private static String dotsKey = "";
    private static View door;

    private StatusOverlay() {
    }

    static void update(Context context, CarStatus status) {
        Context app = context.getApplicationContext();
        WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            return;
        }
        if (!AppSettings.on(app, AppSettings.CORNERS)) {
            hide(app);                       // switched off in Settings
            return;
        }
        int[] dotList = status.dots();               // color, symbol, color, symbol, ...
        String key = java.util.Arrays.toString(dotList);
        if (dotList.length == 0) {
            remove(wm, dots);
            dots = null;
        } else if (!key.equals(dotsKey) || dots == null) {
            if (dots == null) {
                dots = new LinearLayout(app);
                dots.setOrientation(LinearLayout.HORIZONTAL);
                if (!add(wm, dots, Gravity.BOTTOM | Gravity.START, app)) {
                    dots = null;
                }
            }
            if (dots != null) {
                dots.removeAllViews();
                int size = AlertOverlay.dp(app, DOT_DP);
                for (int i = 0; i < dotList.length / 2; i++) {
                    View dot = new Dot(app, dotList[2 * i], dotList[2 * i + 1]);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                    if (i > 0) {
                        lp.leftMargin = AlertOverlay.dp(app, GAP_DP);
                    }
                    dots.addView(dot, lp);
                }
            }
        }
        dotsKey = dotList.length == 0 ? "" : key;

        boolean ajar = status.anyDoorOpen();
        if (ajar && door == null) {
            door = new DoorIcon(app);
            if (!add(wm, door, Gravity.BOTTOM | Gravity.END, app)) {
                door = null;
            }
        } else if (!ajar && door != null) {
            remove(wm, door);
            door = null;
        }
    }

    /** Takes everything down, e.g. when the service stops. */
    static void hide(Context context) {
        WindowManager wm = (WindowManager) context.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) {
            remove(wm, dots);
            remove(wm, door);
        }
        dots = null;
        door = null;
        dotsKey = "";
    }

    private static boolean add(WindowManager wm, View v, int gravity, Context app) {
        int side = v instanceof DoorIcon ? AlertOverlay.dp(app, DOOR_DP) : WindowManager.LayoutParams.WRAP_CONTENT;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            side, side,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT);
        lp.gravity = gravity;
        lp.x = AlertOverlay.dp(app, MARGIN_DP);
        lp.y = AlertOverlay.dp(app, MARGIN_DP);
        try {
            wm.addView(v, lp);
            return true;
        } catch (RuntimeException e) {
            return false;              // no overlay permission
        }
    }

    private static void remove(WindowManager wm, View v) {
        if (v == null) {
            return;
        }
        try {
            wm.removeView(v);
        } catch (RuntimeException ignored) {
            // Already gone.
        }
    }

    /** A warning dot: a disc in the warning's color with its symbol (DotGlyphs) in it. */
    private static final class Dot extends View {
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint symbol = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int glyph;

        Dot(Context context, int color, int glyph) {
            super(context);
            this.glyph = glyph;
            disc.setColor(color);
            // dark on the light amber, white on red and gray
            symbol.setColor(color == CarStatus.C_WARN ? 0xFF1C1C1C : 0xFFF2F2F2);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawOval(0, 0, getWidth(), getHeight(), disc);
            DotGlyphs.draw(c, glyph, getWidth() / 36f, symbol, disc);
        }
    }

    /** The door icon: a red disc with a white car door in it. */
    private static final class DoorIcon extends View {
        private final Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        DoorIcon(Context context) {
            super(context);
            red.setColor(CarStatus.C_ALERT);
            white.setColor(0xFFF2F2F2);
        }

        @Override
        protected void onDraw(Canvas c) {
            float u = getWidth() / 36f;               // drawn on the icon's 36-unit grid
            c.drawOval(0, 0, getWidth(), getHeight(), red);
            poly(c, u, white, 9, 8, 19.5f, 8, 28, 16.5f, 28, 28.5f, 9, 28.5f);       // door (slanted front)
            poly(c, u, red, 12, 11, 18.3f, 11, 25, 17.7f, 25, 19, 12, 19);           // window
            rect.set(12.5f * u, 21.5f * u, 17.5f * u, 23.5f * u);                    // handle
            c.drawRoundRect(rect, u, u, red);
        }

        private void poly(Canvas c, float u, Paint p, float... xy) {
            path.reset();
            path.moveTo(xy[0] * u, xy[1] * u);
            for (int i = 2; i < xy.length; i += 2) {
                path.lineTo(xy[i] * u, xy[i + 1] * u);
            }
            path.close();
            c.drawPath(path, p);
        }
    }
}
