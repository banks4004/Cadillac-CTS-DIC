package io.github.banks4004.ctsdic;

/**
 * A 0-60 or quarter-mile timer, run from the ECM's speed (88 29 10 02: ~10 a second while it changes,
 * down to about 1 mph). Tap to arm; once the car has stopped, the first speed above zero is the launch.
 * The start is put back to where the first few speeds extrapolate to zero, since the ECM reads nothing
 * below about 1 mph, and the finish is interpolated between the two speeds either side of it. Timed from
 * the first movement: no drag-strip rollout. No wheelspin check: the ECM's speed comes from the driven
 * wheels' side, so spinning them flatters the time. Plain Java: fed times and speeds, so it can be run
 * against logs off the car. Called from the main thread; synchronized all the same.
 */
final class LaunchTimer {

    static final int IDLE = 0, ARMED = 1, RUNNING = 2, DONE = 3;

    static final double QUARTER_M = 402.336;
    private static final double MPS_PER_MPH = 0.44704;
    private static final int MAX_SAMPLES = 1200;

    private final boolean quarter;
    private double targetMph = 60;             // 0-60 only: 60 mph, or 100 km/h in metric (set on arming)
    private final long giveUpMs;

    private int state = IDLE;
    private boolean stopped;                   // armed and the car has been seen at a standstill
    private final long[] t = new long[MAX_SAMPLES];
    private final double[] v = new double[MAX_SAMPLES];
    private int n;
    private long start;                        // the launch, extrapolated back to zero speed
    private boolean startFitted;
    private double distM;                      // quarter: distance so far, from the fitted start
    private double resultS, trapMph;

    LaunchTimer(boolean quarter) {
        this.quarter = quarter;
        this.giveUpMs = quarter ? 60000 : 30000;
    }

    synchronized int state() {
        return state;
    }

    /** Armed, but the car has not been seen stopped yet. */
    synchronized boolean waitingForStop() {
        return state == ARMED && !stopped;
    }

    synchronized double resultS() {
        return resultS;
    }

    synchronized double trapMph() {
        return trapMph;
    }

    /** Seconds since the launch, while running. */
    synchronized double elapsedS(long now) {
        return state == RUNNING ? Math.max(0, now - start) / 1000.0 : 0;
    }

    /** Tap: arm, from idle only (a result stays until it is reset). The 0-60's end speed is taken now. */
    synchronized void arm(double mphNow, double targetMph) {
        if (state == IDLE) {
            state = ARMED;
            stopped = mphNow == 0;
            this.targetMph = targetMph;
        }
    }

    /** Hold: back to idle, whatever it was doing. */
    synchronized void reset() {
        state = IDLE;
        n = 0;
        resultS = 0;
        trapMph = 0;
    }

    /** The bus went quiet (key off): a run in progress is lost, an armed timer stays armed. */
    synchronized void busQuiet() {
        if (state == RUNNING) {
            reset();
        } else if (state == ARMED) {
            stopped = false;
        }
    }

    /** A speed from the ECM, at uptime ms. */
    synchronized void onSpeed(long now, double mph) {
        if (state == ARMED) {
            if (mph == 0) {
                stopped = true;
            } else if (stopped) {
                state = RUNNING;
                n = 0;
                distM = 0;
                startFitted = false;
                start = now - 100;         // until there are enough speeds to fit it
                add(now, mph);
            }
            return;
        }
        if (state != RUNNING) {
            return;
        }
        if (mph == 0) {                    // stopped again: a creep or an aborted run; wait for the next
            state = ARMED;
            stopped = true;
            return;
        }
        if (now - start > giveUpMs || n == MAX_SAMPLES) {
            reset();                       // not a run: just driving off
            return;
        }
        long tp = t[n - 1];
        double vp = v[n - 1];
        add(now, mph);
        if (!startFitted && (mph >= 8 || n >= 6)) {
            fitStart();
        }
        if (!startFitted) {
            return;
        }
        if (quarter) {
            if (finishQuarter()) {
                state = DONE;
            }
        } else if (mph >= targetMph && vp < targetMph) {
            double at = tp + (targetMph - vp) / (mph - vp) * (now - tp);
            resultS = (at - start) / 1000.0;
            state = DONE;
        }
    }

    private void add(long now, double mph) {
        t[n] = now;
        v[n] = mph;
        n++;
    }

    /**
     * The launch: a straight line through the speeds up to ~8 mph, back to zero. Held within 0.4 s
     * before the first speed (the ECM reads from about 1 mph, so it can't be much earlier).
     */
    private void fitStart() {
        int m = 0;
        double st = 0, sv = 0, stt = 0, stv = 0;
        for (int i = 0; i < n && (i < 2 || v[i] <= 8); i++) {
            double x = (t[i] - t[0]) / 1000.0;
            st += x;
            sv += v[i];
            stt += x * x;
            stv += x * v[i];
            m++;
        }
        double slope = m >= 2 ? (m * stv - st * sv) / (m * stt - st * st) : 0;
        long back = 100;
        if (slope > 0.5) {                 // mph per second
            double x0 = (sv - slope * st) / m / -slope;    // where the line crosses zero, s from t[0]
            back = Math.round(-x0 * 1000);
        }
        start = t[0] - Math.max(0, Math.min(400, back));
        startFitted = true;
        // The quarter's distance: from zero speed at the start up to the first speed; finishQuarter
        // adds the rest, a straight line between each pair of speeds.
        distM = 0.5 * v[0] * MPS_PER_MPH * (t[0] - start) / 1000.0;
        lastIntegrated = 0;
    }

    private int lastIntegrated;            // the quarter's distance covers the speeds up to this one

    /** Adds the newest stretches to the distance; true once it passes a quarter mile. */
    private boolean finishQuarter() {
        for (int i = Math.max(1, lastIntegrated + 1); i < n; i++) {
            double va = v[i - 1] * MPS_PER_MPH, vb = v[i] * MPS_PER_MPH;
            double dt = (t[i] - t[i - 1]) / 1000.0;
            double step = 0.5 * (va + vb) * dt;
            if (distM + step >= QUARTER_M) {
                double rem = QUARTER_M - distM;
                double a = (vb - va) / dt;
                double tau = Math.abs(a) < 1e-6 ? rem / va : (-va + Math.sqrt(Math.max(0, va * va + 2 * a * rem))) / a;
                resultS = (t[i - 1] + tau * 1000 - start) / 1000.0;
                trapMph = (va + a * tau) / MPS_PER_MPH;
                lastIntegrated = i;
                return true;
            }
            distM += step;
            lastIntegrated = i;
        }
        return false;
    }
}
