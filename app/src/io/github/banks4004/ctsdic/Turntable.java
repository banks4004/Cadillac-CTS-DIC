package io.github.banks4004.ctsdic;

/**
 * The car's turntable angle, in degrees: follows a drag, coasts on after a flick and slows to a
 * stop, and after a quiet spell swings itself back to the rendered view (0) on a critically damped
 * spring, so it eases off and settles without overshooting.
 *
 * Touch arrives on the UI thread and the renderer steps it on the GL thread, hence synchronized.
 */
final class Turntable {

    /** Drag gain: a swipe across the 1280 px screen turns the car about a full circle. */
    static final float DEG_PER_PX = 0.28f;
    /** Coasting friction, per second: the spin halves about every 0.3 s. */
    private static final float FRICTION = 2.2f;
    private static final float MAX_SPEED = 900f;     // deg/s, so a wild flick stays readable
    private static final float STOP_SPEED = 3f;      // deg/s: slower than this, the coast is over
    /** How long it sits after the last touch (or the end of a coast) before going home. */
    static final long IDLE_MS = 5000;
    /** Return spring stiffness, rad/s. Critically damped, it settles in about 1.5 s. */
    private static final float SPRING = 3.2f;

    private float angle;
    private float velocity;            // deg/s
    private boolean dragging;
    private boolean returning;
    private long quietSince;           // uptime ms
    synchronized void touchDown(long now) {
        dragging = true;
        returning = false;
        velocity = 0;
        quietSince = now;
    }

    synchronized void drag(float dxPx, long now) {
        angle += dxPx * DEG_PER_PX;
        quietSince = now;
    }

    /** Finger lifted, moving at `vxPx` px/s: carry that on as spin. */
    synchronized void release(float vxPx, long now) {
        dragging = false;
        velocity = Math.max(-MAX_SPEED, Math.min(MAX_SPEED, vxPx * DEG_PER_PX));
        quietSince = now;
    }

    /** Advances `dt` seconds. True while anything is still moving (keep drawing frames). */
    synchronized boolean step(float dt, long now) {
        if (dragging) {
            return true;
        }
        if (returning) {
            float accel = -SPRING * SPRING * angle - 2f * SPRING * velocity;
            velocity += accel * dt;
            angle += velocity * dt;
            if (Math.abs(angle) < 0.05f && Math.abs(velocity) < 0.5f) {
                angle = 0;
                velocity = 0;
                returning = false;
            }
            return returning;
        }
        if (Math.abs(velocity) > STOP_SPEED) {
            angle += velocity * dt;
            velocity *= (float) Math.exp(-FRICTION * dt);
            quietSince = now;
            return true;
        }
        velocity = 0;
        if (angle != 0 && now - quietSince >= IDLE_MS) {    // left alone: swing back to the front view
            angle = wrap(angle);       // go home the short way round
            returning = true;
            return true;
        }
        return false;
    }

    /** Milliseconds until the swing home should start, or -1 if it is already home. */
    synchronized long msUntilReturn(long now) {
        if (angle == 0 || dragging || returning) {
            return -1;
        }
        return Math.max(0, quietSince + IDLE_MS - now);
    }

    synchronized float angle() {
        return angle;
    }

    /** -180..180. */
    private static float wrap(float a) {
        a %= 360f;
        if (a > 180f) {
            a -= 360f;
        } else if (a < -180f) {
            a += 360f;
        }
        return a;
    }
}
