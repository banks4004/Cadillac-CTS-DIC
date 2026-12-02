package io.github.banks4004.ctsdic;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * The symbols inside the warning dots (StatusOverlay): one for each kind of warning a driver would
 * know at a glance, and the warning triangle for the rest. Drawn on a 36-unit grid (the dot is the
 * whole square), in `fg`; `bg` (the dot's color) cuts holes such as the "!" in the triangle.
 */
final class DotGlyphs {

    static final int TRIANGLE = 0, FUEL = 1, OIL = 2, COOLANT = 3, BATTERY = 4, TRUNK = 5, LOCK = 6,
        SPEED = 7, GEAR = 8, SNOW = 9, STEERING = 10, SKID = 11, TURN = 12;

    private DotGlyphs() {
    }

    /** The symbol for a DIC warning: its "dot" in app/class2.json, else the triangle. */
    static int forDic(Class2.Warning w) {
        if (w.dot == null) {
            return TRIANGLE;
        }
        switch (w.dot) {
            case "fuel": return FUEL;
            case "oil": return OIL;
            case "coolant": return COOLANT;
            case "battery": return BATTERY;
            case "lock": return LOCK;
            case "speed": return SPEED;
            case "gear": return GEAR;
            case "snow": return SNOW;
            case "steering": return STEERING;
            case "skid": return SKID;
            case "turn": return TURN;
            default: throw new IllegalArgumentException("app/class2.json: no dot symbol " + w.dot);
        }
    }

    private static final Path P = new Path();
    private static final RectF R = new RectF();

    /** Draws `glyph` with `u` pixels per grid unit. Main thread only (shared path). */
    static void draw(Canvas c, int glyph, float u, Paint fg, Paint bg) {
        Paint.Style style = fg.getStyle();
        float width = fg.getStrokeWidth();
        switch (glyph) {
            case FUEL:
                rect(c, u, fg, 10, 9, 20.5f, 28);                     // the pump
                rect(c, u, bg, 12.3f, 11.3f, 18.2f, 16.3f);           // its window
                rect(c, u, fg, 8.5f, 27, 22, 29.2f);                  // the base
                stroke(fg, u, 1.8f);
                P.reset();                                            // the hose and nozzle
                P.moveTo(20.5f * u, 12.5f * u);
                P.lineTo(23.2f * u, 12.5f * u);
                P.lineTo(25.8f * u, 15.5f * u);
                P.lineTo(25.8f * u, 23.5f * u);
                P.quadTo(25.8f * u, 25.4f * u, 24.1f * u, 25.4f * u);
                P.quadTo(22.4f * u, 25.4f * u, 22.4f * u, 23.5f * u);
                P.lineTo(22.4f * u, 19.5f * u);
                P.lineTo(20.5f * u, 19.5f * u);
                c.drawPath(P, fg);
                break;
            case OIL:
                poly(c, u, fg, 8, 16, 13, 16, 14.5f, 14, 18.5f, 14, 20, 16, 23.5f, 16, 30, 12.5f, 30.8f, 13.8f,
                    24.5f, 23, 8, 23);                                // can and spout
                rect(c, u, fg, 14.8f, 11.5f, 18.2f, 14);              // the cap
                stroke(fg, u, 1.7f);
                P.reset();                                            // the handle
                P.moveTo(8.5f * u, 17 * u);
                P.lineTo(5 * u, 15 * u);
                P.lineTo(5 * u, 19.5f * u);
                P.lineTo(8.5f * u, 21.5f * u);
                c.drawPath(P, fg);
                fill(fg);
                c.drawCircle(29.5f * u, 18.5f * u, 1.4f * u, fg);    // the drip
                break;
            case COOLANT:
                stroke(fg, u, 2.2f);
                c.drawLine(15 * u, 7 * u, 15 * u, 19 * u, fg);       // thermometer
                fill(fg);
                c.drawCircle(15 * u, 20.5f * u, 3.1f * u, fg);
                stroke(fg, u, 1.6f);
                for (float y = 9; y <= 16.5f; y += 3.75f) {
                    c.drawLine(17.6f * u, y * u, 21.5f * u, y * u, fg);
                }
                for (float y = 26; y <= 29.6f; y += 3.4f) {           // the liquid
                    P.reset();
                    P.moveTo(7 * u, y * u);
                    for (float x = 7; x < 29; x += 5.5f) {
                        P.quadTo((x + 1.4f) * u, (y - 1.6f) * u, (x + 2.75f) * u, y * u);
                        P.quadTo((x + 4.1f) * u, (y + 1.6f) * u, (x + 5.5f) * u, y * u);
                    }
                    c.drawPath(P, fg);
                }
                break;
            case BATTERY:
                roundRect(c, u, fg, 7.5f, 12.5f, 28.5f, 27, 1.5f);
                rect(c, u, fg, 10.5f, 10, 14.5f, 13);                 // terminals
                rect(c, u, fg, 21.5f, 10, 25.5f, 13);
                rect(c, u, bg, 10.8f, 18.8f, 15.2f, 20.6f);           // minus
                rect(c, u, bg, 20.8f, 18.8f, 25.2f, 20.6f);           // plus
                rect(c, u, bg, 22.1f, 17.5f, 23.9f, 21.9f);
                break;
            case TRUNK:
                poly(c, u, fg, 5, 25.5f, 5, 20.5f, 9.5f, 19.3f, 13, 14.8f, 21, 14.8f, 23.8f, 19, 29.5f, 19.6f,
                    31, 25.5f);                                       // the car, side on
                poly(c, u, bg, 13.9f, 16.2f, 16.9f, 16.2f, 16.9f, 19, 11.6f, 19);   // windows
                poly(c, u, bg, 18.2f, 16.2f, 20.4f, 16.2f, 22.3f, 19, 18.2f, 19);
                stroke(fg, u, 2);
                c.drawLine(24.3f * u, 18.6f * u, 29.6f * u, 11.5f * u, fg);   // the lid, up
                fill(bg);
                c.drawCircle(11 * u, 25.8f * u, 3.4f * u, bg);
                c.drawCircle(25 * u, 25.8f * u, 3.4f * u, bg);
                fill(fg);
                c.drawCircle(11 * u, 25.8f * u, 2.5f * u, fg);
                c.drawCircle(25 * u, 25.8f * u, 2.5f * u, fg);
                bg.setStyle(Paint.Style.FILL);
                break;
            case LOCK:
                stroke(fg, u, 2.3f);
                R.set(13 * u, 8.5f * u, 23 * u, 19 * u);
                c.drawArc(R, 180, 180, false, fg);                   // the shackle
                c.drawLine(13 * u, 13.7f * u, 13 * u, 17.5f * u, fg);
                c.drawLine(23 * u, 13.7f * u, 23 * u, 17.5f * u, fg);
                fill(fg);
                roundRect(c, u, fg, 10.5f, 17, 25.5f, 28.5f, 1.6f);
                c.drawCircle(18 * u, 21.6f * u, 1.7f * u, bg);       // keyhole
                rect(c, u, bg, 17.3f, 21.6f, 18.7f, 25.5f);
                break;
            case SPEED:
                stroke(fg, u, 2.2f);
                R.set(8 * u, 9 * u, 28 * u, 29 * u);
                c.drawArc(R, 150, 240, false, fg);                   // the dial
                c.drawLine(18 * u, 19 * u, 24.2f * u, 12.6f * u, fg);   // the needle, high
                fill(fg);
                c.drawCircle(18 * u, 19 * u, 2 * u, fg);
                break;
            case GEAR:
                fill(fg);
                for (int i = 0; i < 8; i++) {                          // teeth
                    c.save();
                    c.rotate(i * 45, 18 * u, 18 * u);
                    rect(c, u, fg, 16.2f, 6.8f, 19.8f, 11);
                    c.restore();
                }
                c.drawCircle(18 * u, 18 * u, 8 * u, fg);
                c.drawCircle(18 * u, 18 * u, 3.2f * u, bg);
                break;
            case SNOW:
                stroke(fg, u, 1.8f);
                for (int i = 0; i < 6; i++) {                          // six arms, each with a V
                    c.save();
                    c.rotate(i * 60, 18 * u, 18 * u);
                    c.drawLine(18 * u, 18 * u, 18 * u, 7.5f * u, fg);
                    c.drawLine(18 * u, 11.5f * u, 15.6f * u, 9.1f * u, fg);
                    c.drawLine(18 * u, 11.5f * u, 20.4f * u, 9.1f * u, fg);
                    c.restore();
                }
                break;
            case STEERING:
                stroke(fg, u, 2.3f);
                c.drawCircle(18 * u, 18 * u, 10 * u, fg);
                c.drawLine(8.5f * u, 17 * u, 15.5f * u, 18 * u, fg);  // spokes
                c.drawLine(27.5f * u, 17 * u, 20.5f * u, 18 * u, fg);
                c.drawLine(18 * u, 20.5f * u, 18 * u, 27.5f * u, fg);
                fill(fg);
                c.drawCircle(18 * u, 18.5f * u, 3 * u, fg);
                break;
            case SKID:
                poly(c, u, fg, 10, 18, 10, 13.5f, 12.5f, 13, 14.2f, 8.5f, 21.8f, 8.5f, 23.5f, 13, 26, 13.5f,
                    26, 18);                                          // the car, from behind
                rect(c, u, fg, 10.8f, 17.5f, 13.2f, 20);              // tires
                rect(c, u, fg, 22.8f, 17.5f, 25.2f, 20);
                rect(c, u, bg, 15, 10, 21, 12.6f);                    // rear window
                stroke(fg, u, 1.6f);
                for (float x : new float[] {12, 24}) {                 // the skid marks
                    P.reset();
                    P.moveTo(x * u, 21.5f * u);
                    P.cubicTo((x - 3.5f) * u, 24 * u, (x + 3.5f) * u, 26 * u, (x - 1) * u, 29.5f * u);
                    c.drawPath(P, fg);
                }
                break;
            case TURN:
                poly(c, u, fg, 4.5f, 18, 10.5f, 12, 10.5f, 15.6f, 15.5f, 15.6f, 15.5f, 20.4f, 10.5f, 20.4f,
                    10.5f, 24);
                poly(c, u, fg, 31.5f, 18, 25.5f, 12, 25.5f, 15.6f, 20.5f, 15.6f, 20.5f, 20.4f, 25.5f, 20.4f,
                    25.5f, 24);
                break;
            default:                                                  // the warning triangle
                fill(fg);
                fg.setStrokeJoin(Paint.Join.ROUND);
                poly(c, u, fg, 18, 7.5f, 29.5f, 27.5f, 6.5f, 27.5f);
                rect(c, u, bg, 16.9f, 13.5f, 19.1f, 21.8f);           // the "!"
                c.drawCircle(18 * u, 24.4f * u, 1.25f * u, bg);
                break;
        }
        fg.setStyle(style);
        fg.setStrokeWidth(width);
    }

    private static void stroke(Paint p, float u, float w) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w * u);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    private static void fill(Paint p) {
        p.setStyle(Paint.Style.FILL);
    }

    private static void rect(Canvas c, float u, Paint p, float l, float t, float r, float b) {
        Paint.Style s = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        c.drawRect(l * u, t * u, r * u, b * u, p);
        p.setStyle(s);
    }

    private static void roundRect(Canvas c, float u, Paint p, float l, float t, float r, float b, float rad) {
        Paint.Style s = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        R.set(l * u, t * u, r * u, b * u);
        c.drawRoundRect(R, rad * u, rad * u, p);
        p.setStyle(s);
    }

    private static void poly(Canvas c, float u, Paint p, float... xy) {
        Paint.Style s = p.getStyle();
        p.setStyle(Paint.Style.FILL);
        P.reset();
        P.moveTo(xy[0] * u, xy[1] * u);
        for (int i = 2; i < xy.length; i += 2) {
            P.lineTo(xy[i] * u, xy[i + 1] * u);
        }
        P.close();
        c.drawPath(P, p);
        p.setStyle(s);
    }
}
