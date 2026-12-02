package io.github.banks4004.ctsdic;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.VelocityTracker;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;

/** The 3D car. A horizontal drag turns it; a flick carries on and slows down (see Turntable). */
final class CarView extends GLSurfaceView {

    /** Multisampling the display actually gave us (0 or 1 = none); 4 on the head unit. */
    static volatile int samples;

    private final Turntable table = new Turntable();
    private VelocityTracker tracker;
    private float lastX;

    CarView(Context context) {
        super(context);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(new Msaa());
        setPreserveEGLContextOnPause(true);
        setRenderer(new CarRenderer(context, table, this));
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    private static volatile CarView current;

    /** Draws a frame now, if the car is on screen: something it shows has changed. Any thread. */
    static void poke() {
        CarView v = current;
        if (v != null) {
            v.requestRender();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        current = this;
    }

    @Override
    protected void onDetachedFromWindow() {
        if (current == this) {
            current = null;
        }
        super.onDetachedFromWindow();
    }

    /** Wakes the drawing when the car is moving (it then paces itself until it stops). */
    void pokeIfDriving() {
        if (CarRenderer.carSpeedMph(SystemClock.uptimeMillis()) > 0f) {
            requestRender();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        long now = SystemClock.uptimeMillis();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (tracker == null) {
                    tracker = VelocityTracker.obtain();
                }
                tracker.clear();
                tracker.addMovement(e);
                lastX = e.getX();
                table.touchDown(now);
                break;
            case MotionEvent.ACTION_MOVE:
                if (tracker != null) {
                    tracker.addMovement(e);
                }
                table.drag(e.getX() - lastX, now);
                lastX = e.getX();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                float vx = 0;
                if (tracker != null) {
                    tracker.addMovement(e);
                    tracker.computeCurrentVelocity(1000);
                    vx = e.getActionMasked() == MotionEvent.ACTION_UP ? tracker.getXVelocity() : 0;
                    tracker.recycle();
                    tracker = null;
                }
                table.release(vx, now);
                break;
            default:
                return true;
        }
        requestRender();
        return true;
    }

    /** 4x multisampling for smooth edges (cheap on the head unit's tile-based GPU), else plain. */
    private static final class Msaa implements EGLConfigChooser {
        private static final int EGL_OPENGL_ES2_BIT = 4;

        @Override
        public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
            int[][] wanted = {
                {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                    EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE},
                {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE},
                {EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE},
            };
            for (int[] attrs : wanted) {
                EGLConfig[] out = new EGLConfig[1];
                int[] n = new int[1];
                if (egl.eglChooseConfig(display, attrs, out, 1, n) && n[0] > 0) {
                    int[] v = new int[1];
                    egl.eglGetConfigAttrib(display, out[0], EGL10.EGL_SAMPLES, v);
                    samples = v[0];
                    android.util.Log.i("CarView", "EGL config: " + samples + " samples");
                    return out[0];
                }
            }
            throw new IllegalStateException("no OpenGL ES 2 config");
        }
    }
}
