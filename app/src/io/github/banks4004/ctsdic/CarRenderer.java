package io.github.banks4004.ctsdic;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Draws the car on its turntable, OpenGL ES 2.0. The look follows a Blender render of the model: the
 * same camera, its three sun lamps, paint that darkens toward the edges, on black with a soft pool of
 * light on the ground and the car's shadow in it. Everything is lit in linear light and
 * tone-mapped at the end, the way Blender does, only far more simply.
 *
 * Frames are drawn only while something moves (render-when-dirty), so a parked car costs nothing.
 */
final class CarRenderer implements GLSurfaceView.Renderer {

    /** Overall brightness; the Blender lamp energies are scaled by this. */
    private static final float EXPOSURE = 0.7f;
    /** The ground pool: radius in meters, and the render's falloff and strength. */
    private static final float POOL_R = 3.2f;
    /** Room either side of the car's length, so it never leaves the screen as it turns. */
    private static final float FIT_HALF_TAN = 0.645f;      // 0.43 fills the screen; x1.5 = 2/3 size

    private static final String CAR_VS =
        "uniform mat4 uMvp;\n"
        + "uniform mat4 uModel;\n"
        + "uniform mat3 uRot;\n"
        + "attribute vec3 aPos;\n"
        + "attribute vec3 aNrm;\n"
        + "attribute vec2 aUv;\n"
        + "attribute float aAo;\n"            // ambient occlusion, baked at export
        + "varying vec3 vN;\n"
        + "varying vec3 vP;\n"
        + "varying vec2 vUv;\n"
        + "varying float vAo;\n"
        + "void main() {\n"
        + "  vP = (uModel * vec4(aPos, 1.0)).xyz;\n"
        + "  vN = uRot * aNrm;\n"
        + "  vUv = aUv;\n"
        + "  vAo = aAo;\n"
        + "  gl_Position = uMvp * vec4(aPos, 1.0);\n"
        + "}\n";

    private static final String CAR_FS =
        "precision mediump float;\n"
        + "uniform vec3 uC0; uniform vec3 uC1; uniform vec3 uC2;\n"
        + "uniform float uAlpha; uniform float uMetal; uniform float uRough; uniform float uRough2;\n"
        + "uniform float uCoat;\n"
        + "uniform float uTextured; uniform float uMetalMapped; uniform float uMasked;\n"
        + "uniform vec3 uEmit;\n"                  // a lit lamp's own light (zero for everything else)
        + "uniform float uStudio;\n"               // 0 the dark studio, 1 the light theme's white one
        + "uniform sampler2D uTex; uniform sampler2D uMetalTex;\n"
        + "uniform vec3 uCam;\n"
        + "uniform vec3 uKey; uniform vec3 uTop; uniform vec3 uFill; uniform vec3 uEnergy;\n"
        + "varying vec3 vN;\n"
        + "varying vec3 vP;\n"
        + "varying vec2 vUv;\n"
        + "varying float vAo;\n"
        // A dark studio: a soft overhead box and a faint horizon, so chrome and paint have something to
        // reflect besides the lamps.
        + "float env(vec3 r, float rough) {\n"
        + "  float up = max(r.z, 0.0);\n"
        + "  float box = pow(up, mix(6.0, 1.5, rough));\n"
        + "  float horizon = exp(-abs(r.z) * mix(12.0, 3.0, rough)) * 0.18;\n"
        + "  float gnd = smoothstep(0.0, -0.5, r.z) * 0.10;\n"   // the lit ground below
        + "  float dark = 0.008 + 0.35 * box + 0.7 * horizon + gnd;\n"
        // the light theme's studio: white walls all round and a pale floor
        + "  float white = 0.30 + 0.5 * box + 0.35 * horizon + smoothstep(0.0, -0.5, r.z) * 0.2;\n"
        + "  return mix(dark, white, uStudio);\n"
        + "}\n"
        + "vec3 lamp(vec3 n, vec3 v, vec3 l, float e, vec3 diff, vec3 f0, float shin) {\n"
        + "  float nl = max(dot(n, l), 0.0);\n"
        + "  vec3 h = normalize(l + v);\n"
        + "  float s = pow(max(dot(n, h), 0.0), shin) * (shin + 8.0) / 25.0;\n"
        + "  return e * nl * (diff + f0 * s);\n"
        + "}\n"
        + "void main() {\n"
        + "  vec3 n = normalize(vN);\n"
        + "  vec3 v = normalize(uCam - vP);\n"
        + "  if (dot(n, v) < 0.0) n = -n;\n"          // the model's faces are not consistently wound
        + "  float nv = max(dot(n, v), 0.0);\n"
        + "  float f = 1.0 - nv;\n"                   // Blender's Layer Weight 'Facing', roughly
        + "  vec3 base = f < 0.55 ? mix(uC0, uC1, f / 0.55) : mix(uC1, uC2, (f - 0.55) / 0.45);\n"
        + "  if (uTextured > 0.5) base = pow(texture2D(uTex, vUv).rgb, vec3(2.2));\n"   // sRGB image
        + "  float metal = uMetal;\n"
        + "  float rough = uRough;\n"
        + "  if (uMetalMapped > 0.5) {\n"           // metal-mapped parts: chrome where the map is white
        + "    metal = texture2D(uMetalTex, vUv).r;\n"
        + "    rough = mix(uRough, uRough2, metal);\n"
        + "  }\n"
        + "  vec3 diff = base * (1.0 - metal);\n"
        + "  vec3 f0 = mix(vec3(0.04), base, metal);\n"
        // the suns have real size (15 degrees), so their highlights are never sharper than this
        + "  float rl = max(rough, 0.3);\n"
        + "  float shin = clamp(2.0 / (rl * rl * rl * rl) - 2.0, 2.0, 2048.0);\n"
        // baked occlusion: all of the soft light and reflections; the lamps, which cast no real
        // shadows here, in part, so wells and gaps read as shadowed
        + "  float ao = vAo;\n"
        + "  float aoLamp = mix(0.45, 1.0, ao);\n"
        + "  vec3 c = diff * mix(0.02, 0.07, uStudio) * ao;\n"
        + "  c += aoLamp * lamp(n, v, uKey, uEnergy.x, diff, f0, shin);\n"
        + "  c += aoLamp * lamp(n, v, uTop, uEnergy.y, diff, f0, shin);\n"
        + "  c += ao * uEnergy.z * max(dot(n, uFill) * 0.5 + 0.5, 0.0) * diff * 0.22;\n"   // big soft fill
        // brushed and painted metal (rims) scatter the big lamps broadly, not only in a highlight
        + "  float broad = metal * rough * 0.9;\n"
        + "  c += aoLamp * broad * f0 * (uEnergy.x * max(dot(n, uKey), 0.0) + uEnergy.y * max(dot(n, uTop), 0.0));\n"
        + "  vec3 r = reflect(-v, n);\n"
        + "  vec3 fr = f0 + (1.0 - f0) * pow(f, 5.0);\n"
        + "  c += ao * fr * env(r, rough) * (1.0 - 0.7 * rough);\n"
        + "  float fc = 0.04 + 0.96 * pow(f, 5.0);\n"
        + "  c += uCoat * fc * (ao * 0.5 * env(r, 0.05)\n"
        + "      + aoLamp * lamp(n, v, uKey, uEnergy.x, vec3(0.0), vec3(1.0), 600.0));\n"
        // a cut-out mask (a grille's mesh, say): black through the holes (mipmapped, so it doesn't
        // shimmer). Biased one mip level blurrier: at the normal viewing size each opening is a few px,
        // and sharp sampling turns it into grit; up close it still resolves.
        + "  if (uMasked > 0.5) c *= texture2D(uTex, vUv, 1.0).r;\n"
        // a lit lamp behind a see-through lens fills it in
        + "  float lit = clamp(max(max(uEmit.r, uEmit.g), uEmit.b), 0.0, 1.0);\n"
        // a filmic curve (ACES fit) with a little extra saturation: nearer Blender's AgX Punchy
        + "  c = (c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14);\n"
        + "  float y = dot(c, vec3(0.2126, 0.7152, 0.0722));\n"
        + "  c = clamp(mix(vec3(y), c, 1.25), 0.0, 1.0);\n"
        // a lit lamp's own light, mapped on its own and screened over the surface, so a brake lamp
        // stays red instead of being washed toward orange by the lighting on its lens
        + "  vec3 e = (uEmit * (2.51 * uEmit + 0.03)) / (uEmit * (2.43 * uEmit + 0.59) + 0.14);\n"
        + "  c = 1.0 - (1.0 - c) * (1.0 - clamp(e, 0.0, 1.0));\n"
        + "  gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), mix(uAlpha, 1.0, lit));\n"
        + "}\n";

    // Wind streaks: thin ribbons running along the car's length, always turned to face the camera,
    // bright at the leading end and fading back along the tail, faded in and out at the ends of
    // their run. Drawn additively after the car, behind it where the car hides them.
    private static final String WIND_VS =
        "uniform mat4 uVp;\n"
        + "uniform mat3 uRot;\n"
        + "uniform vec3 uCam;\n"
        + "uniform vec2 uLane;\n"            // x across the car, z height
        + "uniform float uHead;\n"           // y of the leading end
        + "uniform float uLen;\n"
        + "uniform float uWidth;\n"
        + "attribute vec2 aQ;\n"             // x: 0 tail .. 1 head; y: -1 .. 1 across
        + "varying float vT;\n"
        + "varying float vY;\n"
        + "varying float vS;\n"
        + "void main() {\n"
        + "  float y = uHead - uLen * (1.0 - aQ.x);\n"
        + "  vec3 w = uRot * vec3(uLane.x, y, uLane.y);\n"
        + "  vec3 dir = uRot * vec3(0.0, 1.0, 0.0);\n"
        + "  vec3 side = normalize(cross(dir, uCam - w));\n"
        + "  w += side * aQ.y * uWidth;\n"
        + "  vT = aQ.x;\n"
        + "  vY = y;\n"
        + "  vS = aQ.y;\n"
        + "  gl_Position = uVp * vec4(w, 1.0);\n"
        + "}\n";

    private static final String WIND_FS =
        "precision mediump float;\n"
        + "uniform float uAlpha;\n"
        + "uniform vec3 uTint;\n"            // pale blue added on dark; dark gray laid over on light
        + "uniform vec2 uRange;\n"           // the run's ends, along y
        + "varying float vT;\n"
        + "varying float vY;\n"
        + "varying float vS;\n"
        + "void main() {\n"
        + "  float a = uAlpha * vT * vT;\n"
        + "  a *= smoothstep(uRange.x, uRange.x + 1.0, vY) * (1.0 - smoothstep(uRange.y - 1.0, uRange.y, vY));\n"
        + "  a *= 1.0 - vS * vS;\n"
        + "  gl_FragColor = vec4(uTint * a, a);\n"
        + "}\n";

    // Wheel motion blur: a dish over each rim's outer face, faded in as the wheel speeds up. It is
    // the rim as a camera sees it spinning: the bright outer lip and hub stay, the spokes smear
    // into the dark behind them, with faint rings where their edges blur. It also hides the spin's
    // cap (MAX_WHEEL_STEP), which would otherwise show as spokes turning at a fixed rate. The dish
    // follows the rim's own shape (dish()): a flat disc at the hub's plane floated centimeters off
    // a dished wheel's spokes and lip, and from the 3/4 view the sharp rim showed beside it.
    private static final String BLUR_VS =
        "uniform mat4 uMvp;\n"
        + "attribute vec3 aPos;\n"           // car frame
        + "attribute vec2 aUv;\n"            // across the rim, -1 .. 1
        + "varying vec2 vUv;\n"
        + "void main() {\n"
        + "  vUv = aUv;\n"
        + "  gl_Position = uMvp * vec4(aPos, 1.0);\n"
        + "}\n";

    private static final String BLUR_FS =
        "precision mediump float;\n"
        + "uniform float uBlur;\n"
        + "uniform vec3 uN;\n"               // the disc's outward normal, world
        + "uniform vec3 uKey; uniform vec3 uTop; uniform vec3 uEnergy;\n"
        + "varying vec2 vUv;\n"
        + "void main() {\n"
        + "  float r = length(vUv);\n"
        + "  if (r > 1.0) discard;\n"
        + "  float lip = smoothstep(0.84, 0.9, r);\n"
        + "  float hub = 1.0 - smoothstep(0.18, 0.26, r);\n"
        + "  float spokes = 0.28 + 0.025 * sin(r * 45.0) + 0.06 * smoothstep(0.3, 0.8, r);\n"
        + "  float tone = mix(spokes, 0.66, max(lip, hub));\n"
        + "  vec3 base = vec3(0.76, 0.77, 0.78) * tone;\n"
        + "  float light = 0.06 + 0.45 * (uEnergy.x * max(dot(uN, uKey), 0.0) + uEnergy.y * max(dot(uN, uTop), 0.0));\n"
        + "  vec3 c = base * light;\n"
        + "  c = (c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14);\n"
        + "  float a = uBlur * (1.0 - smoothstep(0.96, 1.0, r));\n"
        + "  gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), a);\n"
        + "}\n";

    // The streaks (car frame: x across, z up): x, z, speed factor, length (m), starting offset (m),
    // and 1 for the extras that only join in at speed. Placed where the 3/4 view sees them: over the
    // roof, along the near side, one far side.
    private static final float[][] WIND = {
        {0.20f, 1.62f, 1.00f, 1.5f, 0.0f, 0},
        {1.10f, 0.70f, 1.15f, 1.0f, 2.7f, 0},
        {1.02f, 0.30f, 0.90f, 1.3f, 5.1f, 0},
        {-0.55f, 1.28f, 1.05f, 0.9f, 1.3f, 0},
        {-1.12f, 0.62f, 0.95f, 1.2f, 3.9f, 0},
        {0.65f, 1.45f, 1.10f, 1.1f, 6.3f, 1},
        {1.18f, 0.95f, 0.95f, 1.4f, 0.8f, 1},
        {1.06f, 0.48f, 1.20f, 0.8f, 4.4f, 1},
        {-0.25f, 1.70f, 0.85f, 1.2f, 2.2f, 1},
    };
    private static final float WIND_FROM = -3.6f, WIND_TO = 3.8f;   // ahead of the bumper to behind
    private static final float WIND_RUN = WIND_TO + 4.5f - WIND_FROM;  // room for the longest tail
    private static final float WIND_SCALE = 0.6f;    // streak speed per car speed (m/s per m/s)
    private static final float WIND_MAX_MPS = 26f;   // past this they would jump, not flow

    // Wheels: they roll at the real speed (the ECM's, on the bus), but never turn more than
    // 40 % of a spoke gap per frame; faster than that the eye sees the spokes stand still or run
    // backwards (the wagon-wheel effect), so above roughly 15 mph they spin at that steady rate.
    private static final int SPOKES = 7;
    private static final float MAX_WHEEL_STEP = (float) (0.4 * 2 * Math.PI / SPOKES);
    private static final long SPEED_FRAME_MS = 33;   // 30 fps while only the speed animates

    private static final String GROUND_VS =
        "uniform mat4 uVp;\n"
        + "attribute vec2 aXY;\n"
        + "varying vec2 vXY;\n"
        + "void main() {\n"
        + "  vXY = aXY;\n"
        + "  gl_Position = uVp * vec4(aXY, -0.002, 1.0);\n"
        + "}\n";

    // The render's ground: dark gray, lit by the lamps, fading out with (1 - r)^1.6 at 85 %, with the
    // car's footprint shadow from the overhead lamp (a soft rounded rectangle that turns with it).
    private static final String GROUND_FS =
        "precision mediump float;\n"
        + "uniform mat2 uInv;\n"
        + "uniform float uPool;\n"
        + "uniform vec2 uHalf;\n"
        + "uniform float uLit;\n"
        + "uniform vec2 uWheel[4];\n"          // the tires' contact points, car frame
        // light the car's own lamps throw on the ground (car frame, like the shadow): the headlights
        // ahead, the brake and reverse lights behind; as the render's glow discs
        + "uniform vec3 uHeadPool; uniform vec3 uBrakePool; uniform vec3 uRevPool;\n"
        + "uniform float uLight; uniform vec3 uBg;\n"     // the light theme: its page color, sRGB
        + "varying vec2 vXY;\n"
        + "float pool(vec2 p, vec2 c, vec2 r) {\n"
        + "  return pow(clamp(1.0 - length((p - c) / r), 0.0, 1.0), 1.6);\n"
        + "}\n"
        + "void main() {\n"
        + "  float r = length(vXY) / uPool;\n"
        + "  float fade = 0.85 * pow(clamp(1.0 - r, 0.0, 1.0), 1.6);\n"
        + "  vec2 p = uInv * vXY;\n"
        + "  vec2 q = abs(p) - uHalf;\n"
        + "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);\n"
        + "  float shadow = mix(0.12, 1.0, smoothstep(-0.15, 0.55, d));\n"
        // where each tire meets the floor: a small dark core and a soft spread, so the car sits on it
        + "  for (int i = 0; i < 4; i++) {\n"
        + "    vec2 t = (p - uWheel[i]) / vec2(0.20, 0.34);\n"
        + "    float k = clamp(1.0 - dot(t, t), 0.0, 1.0);\n"
        + "    shadow *= 1.0 - 0.75 * k * k;\n"
        + "  }\n"
        + "  vec3 c = vec3(uLit * fade * shadow);\n"
        + "  c += uHeadPool * pool(p, vec2(0.0, -3.5), vec2(1.5, 1.7));\n"
        + "  c += uBrakePool * pool(p, vec2(0.0, 3.3), vec2(2.0, 1.5));\n"
        + "  c += uRevPool * pool(p, vec2(0.0, 3.2), vec2(1.6, 1.3));\n"
        + "  c = (c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14);\n"
        + "  if (uLight > 0.5) {\n"
        // a pale floor that is the page itself, so it has no edge: the footprint shadow and the tires'
        // contact darken it, and a lit brake lamp tints it red behind
        + "    vec3 f = uBg * mix(0.60, 1.0, pow(shadow, 0.4)) * (1.0 - 0.04 * fade);\n"
        + "    f = mix(f, vec3(0.80, 0.10, 0.08), clamp(uBrakePool.r * 2.5 * pool(p, vec2(0.0, 3.3), vec2(2.0, 1.5)), 0.0, 0.35));\n"
        + "    gl_FragColor = vec4(f, 1.0);\n"
        + "    return;\n"
        + "  }\n"
        + "  gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);\n"
        + "}\n";

    private final Context context;
    private final Turntable table;
    private final GLSurfaceView view;

    private CarModel model;
    private int carProg, groundProg, windProg;
    // Settings → Appearance → Theme, read each frame: the backdrop, floor, studio and wind follow it.
    private boolean light;
    private float bgR, bgG, bgB;
    private int windVbo;
    private int blurProg;
    // Each wheel's blur dish (dish()): its buffer and vertex count, 0 when the wheel has none.
    private static final int DISH_RINGS = 24, DISH_SEGMENTS = 64;
    private final int[] dishVbo = new int[4];
    private final int[] dishVerts = new int[4];
    private float shownMph;                   // the speed being shown, eased toward the real one

    // The driving pose: the moment the car moves off a stop, the view is committed to turning
    // DRIVE_POSE_DEG clockwise (seen from above); the turn starts POSE_DELAY_MS later, whatever the
    // speed does meanwhile, and takes POSE_TURN_MS, eased in and out. Once the car has been stopped
    // POSE_STOP_MS, it turns back the same way. A stop shorter than that (creeping, a reading of 0
    // at walking pace) doesn't count. Added to the turntable's angle, so a drag still works on top.
    private static final float DRIVE_POSE_DEG = -10f;        // + is counterclockwise seen from above
    private static final long POSE_DELAY_MS = 4000;          // moving off to the turn starting
    private static final long POSE_STOP_MS = 2000;           // stopped to the turn back
    private static final long POSE_TURN_MS = 4000;
    private boolean poseDriving;              // moved off a stop, and not stopped long since
    private long poseDepartedAt;              // uptime ms it moved off
    private long poseLastMovingAt;            // uptime ms it was last seen moving
    private float poseTarget, poseFrom, poseShown;
    private long poseStartAt = -1;            // uptime ms the current turn began, -1 = not turning

    /** Steps the driving pose. Ms until it next needs a frame: 0 now (turning), -1 none due. */
    private long stepPose(long now) {
        long wait = -1;
        if (carSpeedMph(now) > 0f) {
            poseLastMovingAt = now;
            if (!poseDriving) {
                poseDriving = true;                  // off a stop: the delay starts now
                poseDepartedAt = now;
            }
        } else if (poseDriving) {
            long left = poseLastMovingAt + POSE_STOP_MS - now;
            if (left <= 0) {
                poseDriving = false;                 // stopped long enough: turn back at once
            } else {
                wait = left;
            }
        }
        float want = poseDriving ? DRIVE_POSE_DEG : 0f;
        if (want != poseTarget) {
            long left = poseDriving ? poseDepartedAt + POSE_DELAY_MS - now : 0;
            if (left <= 0) {
                poseFrom = poseShown;
                poseTarget = want;
                poseStartAt = now;
            } else {
                wait = wait < 0 ? left : Math.min(wait, left);
            }
        }
        if (poseStartAt >= 0) {
            float t = Math.min(1f, (now - poseStartAt) / (float) POSE_TURN_MS);
            float e = t * t * t * (t * (t * 6f - 15f) + 10f);    // smootherstep: eases in and out
            poseShown = poseFrom + (poseTarget - poseFrom) * e;
            if (t < 1f) {
                return 0;
            }
            poseStartAt = -1;
        }
        return wait;
    }

    // Each wheel: its own shown speed and angle. They all follow shownMph until the ABS module's
    // wheel speeds disagree by SPLIT_COUNTS or more (wheelspin, a burnout, a slide); then each takes
    // its own. The ABS speeds are too coarse (0.64 mph steps, under twice a second) to use always.
    private static final int SPLIT_COUNTS = 3;
    private final float[] wheelMph = new float[4];
    private final float[] wheelAngles = new float[4];    // radians, forwards positive
    private final int[] absWheel = {0, 1, 2, 3};         // each model wheel's ABS index (LF RF LR RR)
    // Backing up: the ECM's speed and the ABS wheel speeds have no direction, so the reverse signal
    // (the backup lamps, RIM AA DB 42 88) decides. It is taken when the car moves off a stop and kept
    // until it stops again, so slipping out of reverse while still rolling back doesn't flip the wheels;
    // reverse coming on mid-roll does count.
    private boolean backingUp;
    private float windMph;                    // the car's own speed: the front wheels' when they differ
    private final float[] windHead = new float[WIND.length];   // each streak's leading end, y
    private final float[][] wheelPivot = new float[4][];
    private final float[][] wheelAxis = new float[4][];
    private final float[] wheelFace = new float[4];
    private float wheelRadius = 0.34f, rimRadius = 0.25f;
    // Per moving group (0-3 wheels, 4-9 doors LF RF LR RR, hood, trunk lid): its matrices this frame.
    private final float[][] wheelModel = new float[10][16];
    private final float[][] wheelMvp = new float[10][16];
    private final float[][] wheelRot = new float[10][9];
    private final boolean[] groupReady = new boolean[10];
    private final float[][] hingePivot = new float[6][];
    private final float[][] hingeAxis = new float[6][];
    private final float[] hingeAngle = new float[6];       // radians, fully open
    // Shown state, eased toward the car's: how open each door / hood / trunk is (0-1), and how lit
    // each lamp function is (0-1, in CarStatus's order).
    private final float[] openShown = new float[6];
    private final float[] lampShown = new float[8];
    private static final float OPEN_S = 0.55f;    // a door swings fully open or shut in this long
    private static final float LAMP_S = 0.12f;    // a lamp comes fully on or off in this long
    private static final float EMIT_SCALE = 0.1f; // Blender's lamp strength to this renderer's light
    private final float[] spin = new float[16];
    private int[] vbo, ibo;
    private int groundVbo;
    private final float[] proj = new float[16];
    private final float[] viewM = new float[16];
    private final float[] vp = new float[16];
    private final float[] modelM = new float[16];
    private final float[] mvp = new float[16];
    private final float[] rot3 = new float[9];
    private final float[] inv2 = new float[4];
    private final float[] wheelXY = new float[8];
    private float[] key, top, fill;
    private float[] energy;
    private final java.util.HashMap<String, Integer> textures = new java.util.HashMap<>();

    private long lastFrameNs;
    private final Runnable kick = new Runnable() {
        @Override
        public void run() {
            view.requestRender();
        }
    };

    CarRenderer(Context context, Turntable table, GLSurfaceView view) {
        this.context = context.getApplicationContext();
        this.table = table;
        this.view = view;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        try {
            model = CarModel.get(context);
        } catch (java.io.IOException e) {
            Log.e("CarRenderer", "car.bin", e);
            model = null;
            return;
        }
        carProg = program(CAR_VS, CAR_FS);
        groundProg = program(GROUND_VS, GROUND_FS);

        int n = model.chunks.size();
        vbo = new int[n];
        ibo = new int[n];
        GLES20.glGenBuffers(n, vbo, 0);
        GLES20.glGenBuffers(n, ibo, 0);
        for (int i = 0; i < n; i++) {
            CarModel.Chunk c = model.chunks.get(i);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[i]);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, c.vertices.capacity(), c.vertices, GLES20.GL_STATIC_DRAW);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo[i]);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, c.indices.capacity(), c.indices, GLES20.GL_STATIC_DRAW);
        }
        float s = 6f;                         // big enough for the headlight pool ahead of the car
        FloatBuffer quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[] {-s, -s, s, -s, -s, s, s, s}).position(0);
        int[] g = new int[1];
        GLES20.glGenBuffers(1, g, 0);
        groundVbo = g[0];
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, groundVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 8 * 4, quad, GLES20.GL_STATIC_DRAW);

        // One streak: a strip of 4 corners, (along, across).
        windProg = program(WIND_VS, WIND_FS);
        FloatBuffer strip = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        strip.put(new float[] {0, -1, 0, 1, 1, -1, 1, 1}).position(0);
        GLES20.glGenBuffers(1, g, 0);
        windVbo = g[0];
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, windVbo);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 8 * 4, strip, GLES20.GL_STATIC_DRAW);

        blurProg = program(BLUR_VS, BLUR_FS);

        // The wheels' axles, from their parts.
        for (CarModel.Chunk c : model.chunks) {
            if (c.wheel >= 4 && c.wheel < 10) {
                hingePivot[c.wheel - 4] = c.pivot;
                hingeAxis[c.wheel - 4] = c.axis;
                hingeAngle[c.wheel - 4] = c.radius;
                groupReady[c.wheel] = true;
            }
            if (c.wheel >= 0 && c.wheel < 4) {
                groupReady[c.wheel] = true;
                wheelPivot[c.wheel] = c.pivot;
                // front at -y, the car's left at +x: LF 0, RF 1, LR 2, RR 3
                absWheel[c.wheel] = (c.pivot[1] < 0 ? 0 : 2) + (c.pivot[0] > 0 ? 0 : 1);
                wheelAxis[c.wheel] = c.axis;
                wheelFace[c.wheel] = c.face;
                rimRadius = c.rimRadius > 0.1f ? c.rimRadius : rimRadius;
                wheelRadius = c.radius > 0.1f ? c.radius : wheelRadius;
            }
        }

        // The blur dishes, now the axles are known.
        GLES20.glGenBuffers(4, dishVbo, 0);
        for (int w = 0; w < 4; w++) {
            FloatBuffer d = wheelPivot[w] != null ? dish(w) : null;
            dishVerts[w] = d != null ? d.capacity() / 5 : 0;
            if (d != null) {
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dishVbo[w]);
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, d.capacity() * 4, d, GLES20.GL_STATIC_DRAW);
            }
        }

        // Lamps from the file: key (the sun), top (the shadow lamp), fill.
        key = model.lamps.get(0);
        top = model.lamps.get(1);
        fill = model.lamps.get(2);
        energy = new float[] {key[3] * EXPOSURE, top[3] * EXPOSURE, fill[3] * EXPOSURE};

        // Image textures, one GL texture per file.
        textures.clear();
        for (CarModel.Chunk c : model.chunks) {
            for (String t : new String[] {c.texture, c.metalTexture}) {
                if (!t.isEmpty() && !textures.containsKey(t)) {
                    textures.put(t, loadTexture(t, (c.flags & CarModel.FLAG_MASK) != 0));
                }
            }
        }

        GLES20.glClearColor(0f, 0f, 0f, 1f);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        lastFrameNs = 0;
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        float aspect = (float) w / h;
        // Same camera as the render, but wide enough that the whole car stays on screen at any angle.
        float halfV = Math.max(FIT_HALF_TAN / aspect, 0.3f);
        float fovy = (float) Math.toDegrees(2 * Math.atan(halfV));
        // Near and far as tight as the scene allows: the depth buffer is 16-bit, and with the near
        // plane at 0.2 m it resolved only ~3 mm at the car, so the hood's underside, 1 cm behind the
        // grille top, showed through it as a dashed line. Nothing comes within 3.9 m of the camera.
        Matrix.perspectiveM(proj, 0, fovy, aspect, 1.5f, 25f);
        if (model != null) {
            Matrix.setLookAtM(viewM, 0, model.camera[0], model.camera[1], model.camera[2],
                model.target[0], model.target[1], model.target[2], 0f, 0f, 1f);
        }
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        long nowNs = System.nanoTime();
        float dt = lastFrameNs == 0 ? 0f : Math.min((nowNs - lastFrameNs) / 1e9f, 0.05f);
        lastFrameNs = nowNs;
        long now = SystemClock.uptimeMillis();
        boolean moving = table.step(dt, now);
        boolean driving = stepSpeed(dt, now);
        boolean parts = stepParts(dt);
        long poseWait = stepPose(now);

        light = Palette.of(context).light;
        int bg = (light ? Palette.LIGHT : Palette.DARK).bg;
        bgR = (bg >> 16 & 255) / 255f;
        bgG = (bg >> 8 & 255) / 255f;
        bgB = (bg & 255) / 255f;
        GLES20.glClearColor(bgR, bgG, bgB, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        if (model != null) {
            draw(table.angle() + poseShown);
        }

        if (moving || parts || poseWait == 0) {
            view.requestRender();
        } else if (driving) {
            view.removeCallbacks(kick);
            view.postDelayed(kick, SPEED_FRAME_MS);
        } else {
            lastFrameNs = 0;                 // a fresh start next time, not one huge step
            long wait = table.msUntilReturn(now);
            if (poseWait > 0 && (wait < 0 || poseWait < wait)) {
                wait = poseWait;                 // the pose turns back after the car has stopped a while
            }
            view.removeCallbacks(kick);
            if (wait >= 0) {
                view.postDelayed(kick, wait + 10);
            }
        }
    }

    /** Moves the doors, trunk and lamps toward the car's state. True while any is still moving. */
    private boolean stepParts(float dt) {
        CarStatus s = Class2LinkService.carStatus();
        boolean moving = false;
        for (int i = 0; i < 6; i++) {
            boolean open = s != null && (i < 4 ? s.door(i) : i == 5 && s.trunk());   // no hood message
            moving |= approach(openShown, i, open ? 1f : 0f, dt / OPEN_S);
        }
        for (int i = 0; i < 8; i++) {
            moving |= approach(lampShown, i, s != null && s.lamp(i) ? 1f : 0f, dt / LAMP_S);
        }
        return moving;
    }

    /** Steps v[i] toward target by at most `step`. True if it has not arrived. */
    private static boolean approach(float[] v, int i, float target, float step) {
        float d = target - v[i];
        if (Math.abs(d) <= step) {
            v[i] = target;
            return false;
        }
        v[i] += Math.signum(d) * step;
        return true;
    }

    /** The car's speed from the board, or 0 when there is none (or it is stale). */
    static float carSpeedMph(long now) {
        CarStatus s = Class2LinkService.carStatus();
        if (s == null || s.speedAt == 0 || now - s.speedAt > 6000) {
            return 0f;
        }
        return (float) s.speedMph;
    }

    /** Eases the shown speed toward the real one and moves the wheels and streaks. True while moving. */
    private boolean stepSpeed(float dt, long now) {
        float target = carSpeedMph(now);
        shownMph += (target - shownMph) * (1f - (float) Math.exp(-dt / 0.5f));   // eases between the speed reports
        if (target == 0f && shownMph < 0.05f) {
            shownMph = 0f;
        }
        // Per wheel: the ABS speeds when they split, else the main speed.
        CarStatus s = Class2LinkService.carStatus();
        boolean split = false;
        if (s != null && s.wheelAt != 0 && now - s.wheelAt < 3000) {
            int lo = 255, hi = 0;
            for (int w = 0; w < 4; w++) {
                lo = Math.min(lo, s.wheelRaw[w]);
                hi = Math.max(hi, s.wheelRaw[w]);
            }
            split = lo >= 0 && hi - lo >= SPLIT_COUNTS;
        }
        boolean reverseOn = s != null && s.lamp(CarStatus.REVERSE);
        boolean stopped = true;
        for (int w = 0; w < 4; w++) {
            stopped &= wheelMph[w] == 0f;
        }
        if (stopped || reverseOn) {
            backingUp = reverseOn;
        }
        float dir = backingUp ? -1f : 1f;
        float ease = 1f - (float) Math.exp(-dt / 0.3f);
        boolean wheelsMoving = false;
        for (int w = 0; w < 4; w++) {
            float tw = split ? s.wheelRaw[absWheel[w]] * CarStatus.ABS_MPH_PER_COUNT : shownMph;
            wheelMph[w] += (tw - wheelMph[w]) * ease;
            if (!split && target == 0f && wheelMph[w] < 0.05f) {          // settled: stop
                wheelMph[w] = 0f;
            }
            wheelAngles[w] += dir * Math.min(wheelMph[w] * 0.44704f / wheelRadius * dt, MAX_WHEEL_STEP);
            wheelAngles[w] %= (float) (2 * Math.PI);
            wheelsMoving |= wheelMph[w] > 0f;
        }
        // The wind: the car's speed over the ground, which is the undriven front wheels' in a split.
        float windTarget = split
            ? (s.wheelRaw[0] + s.wheelRaw[1]) * 0.5f * CarStatus.ABS_MPH_PER_COUNT : shownMph;
        windMph += (windTarget - windMph) * ease;
        float mps = windMph * 0.44704f;
        float d = dir * Math.min(mps, WIND_MAX_MPS) * WIND_SCALE * dt;    // backwards too when backing up
        float run = WIND_RUN;
        for (int i = 0; i < WIND.length; i++) {
            float h = (windHead[i] == 0f ? WIND[i][4] : windHead[i] - WIND_FROM) + d * WIND[i][2];
            windHead[i] = WIND_FROM + (h % run + run) % run;
        }
        return shownMph > 0f || target > 0f || wheelsMoving;
    }

    private void draw(float angleDeg) {
        Matrix.setRotateM(modelM, 0, angleDeg, 0f, 0f, 1f);
        Matrix.multiplyMM(mvp, 0, vp, 0, modelM, 0);
        double a = Math.toRadians(angleDeg);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        // column-major: rotation about z
        rot3[0] = c; rot3[1] = s; rot3[2] = 0;
        rot3[3] = -s; rot3[4] = c; rot3[5] = 0;
        rot3[6] = 0; rot3[7] = 0; rot3[8] = 1;
        inv2[0] = c; inv2[1] = -s; inv2[2] = s; inv2[3] = c;     // the inverse, for the shadow

        // Each door, the hood and the trunk lid: swung about its hinge by how open it is (eased in and
        // out, so it starts and stops softly), then with the car.
        for (int h = 0; h < 6; h++) {
            float[] pv = hingePivot[h], ax = hingeAxis[h];
            if (pv == null) {
                continue;
            }
            float e = openShown[h] * openShown[h] * (3f - 2f * openShown[h]);
            Matrix.setIdentityM(spin, 0);
            Matrix.translateM(spin, 0, pv[0], pv[1], pv[2]);
            Matrix.rotateM(spin, 0, (float) Math.toDegrees(hingeAngle[h] * e), ax[0], ax[1], ax[2]);
            Matrix.translateM(spin, 0, -pv[0], -pv[1], -pv[2]);
            int g = 4 + h;
            Matrix.multiplyMM(wheelModel[g], 0, modelM, 0, spin, 0);
            Matrix.multiplyMM(wheelMvp[g], 0, vp, 0, wheelModel[g], 0);
            float[] m = wheelModel[g], r = wheelRot[g];
            r[0] = m[0]; r[1] = m[1]; r[2] = m[2];
            r[3] = m[4]; r[4] = m[5]; r[5] = m[6];
            r[6] = m[8]; r[7] = m[9]; r[8] = m[10];
        }

        // Each wheel: turned about its axle (along x, through its pivot), then with the car.
        for (int w = 0; w < 4; w++) {
            float spinDeg = (float) Math.toDegrees(wheelAngles[w]);
            float[] pv = wheelPivot[w];
            if (pv == null) {
                continue;
            }
            Matrix.setIdentityM(spin, 0);
            Matrix.translateM(spin, 0, pv[0], pv[1], pv[2]);
            float[] ax = wheelAxis[w];          // the wheel's own axle: camber and toe included
            Matrix.rotateM(spin, 0, spinDeg, ax[0], ax[1], ax[2]);
            Matrix.translateM(spin, 0, -pv[0], -pv[1], -pv[2]);
            Matrix.multiplyMM(wheelModel[w], 0, modelM, 0, spin, 0);
            Matrix.multiplyMM(wheelMvp[w], 0, vp, 0, wheelModel[w], 0);
            float[] m = wheelModel[w], r = wheelRot[w];
            r[0] = m[0]; r[1] = m[1]; r[2] = m[2];
            r[3] = m[4]; r[4] = m[5]; r[5] = m[6];
            r[6] = m[8]; r[7] = m[9]; r[8] = m[10];
        }

        // Ground first.
        GLES20.glUseProgram(groundProg);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(groundProg, "uVp"), 1, false, vp, 0);
        GLES20.glUniformMatrix2fv(GLES20.glGetUniformLocation(groundProg, "uInv"), 1, false, inv2, 0);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(groundProg, "uPool"), POOL_R);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(groundProg, "uHalf"),
            model.boundsMax[0] * 0.92f, model.boundsMax[1] * 0.96f);
        for (int w = 0; w < 4; w++) {
            float[] pv = wheelPivot[w];
            if (pv != null) {
                wheelXY[w * 2] = pv[0];
                wheelXY[w * 2 + 1] = pv[1];
            } else {
                wheelXY[w * 2] = 99f;          // far away: no shadow
                wheelXY[w * 2 + 1] = 99f;
            }
        }
        GLES20.glUniform2fv(GLES20.glGetUniformLocation(groundProg, "uWheel"), 4, wheelXY, 0);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(groundProg, "uLit"),
            0.035f * (energy[0] * Math.max(key[2], 0f) + energy[1] * top[2] + energy[2] * 0.5f) * 1.2f);
        // The lamps' light on the ground: headlights ahead (high beams brighter), brakes and reverse behind.
        float head = Math.min(0.30f, 0.18f * lampShown[CarStatus.LOW] + 0.30f * lampShown[CarStatus.HIGH]);
        float brake = 0.10f * lampShown[CarStatus.BRAKE] + 0.02f * lampShown[CarStatus.PARK];
        float rev = 0.15f * lampShown[CarStatus.REVERSE];
        GLES20.glUniform3f(GLES20.glGetUniformLocation(groundProg, "uHeadPool"), head, head * 0.95f, head * 0.85f);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(groundProg, "uBrakePool"), brake, brake * 0.04f, brake * 0.03f);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(groundProg, "uRevPool"), rev, rev, rev);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(groundProg, "uLight"), light ? 1f : 0f);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(groundProg, "uBg"), bgR, bgG, bgB);
        int aXY = GLES20.glGetAttribLocation(groundProg, "aXY");
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, groundVbo);
        GLES20.glEnableVertexAttribArray(aXY);
        GLES20.glVertexAttribPointer(aXY, 2, GLES20.GL_FLOAT, false, 8, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aXY);

        // Car: opaque chunks come first in the file, glass last.
        int p = carProg;
        GLES20.glUseProgram(p);
        int uMvp = GLES20.glGetUniformLocation(p, "uMvp");
        int uModel = GLES20.glGetUniformLocation(p, "uModel");
        int uRot = GLES20.glGetUniformLocation(p, "uRot");
        int bound = -2;                       // whose matrices are set: -1 the car, 0-3 a wheel
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uCam"), model.camera[0], model.camera[1], model.camera[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uKey"), key[0], key[1], key[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uTop"), top[0], top[1], top[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uFill"), fill[0], fill[1], fill[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uEnergy"), energy[0], energy[1], energy[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uStudio"), light ? 1f : 0f);
        int uC0 = GLES20.glGetUniformLocation(p, "uC0");
        int uC1 = GLES20.glGetUniformLocation(p, "uC1");
        int uC2 = GLES20.glGetUniformLocation(p, "uC2");
        int uAlpha = GLES20.glGetUniformLocation(p, "uAlpha");
        int uMetal = GLES20.glGetUniformLocation(p, "uMetal");
        int uRough = GLES20.glGetUniformLocation(p, "uRough");
        int uRough2 = GLES20.glGetUniformLocation(p, "uRough2");
        int uCoat = GLES20.glGetUniformLocation(p, "uCoat");
        int uTextured = GLES20.glGetUniformLocation(p, "uTextured");
        int uMetalMapped = GLES20.glGetUniformLocation(p, "uMetalMapped");
        int uMasked = GLES20.glGetUniformLocation(p, "uMasked");
        int uEmit = GLES20.glGetUniformLocation(p, "uEmit");
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "uTex"), 0);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "uMetalTex"), 1);
        int aPos = GLES20.glGetAttribLocation(p, "aPos");
        int aNrm = GLES20.glGetAttribLocation(p, "aNrm");
        int aAo = GLES20.glGetAttribLocation(p, "aAo");
        int aUv = GLES20.glGetAttribLocation(p, "aUv");
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glEnableVertexAttribArray(aNrm);
        GLES20.glEnableVertexAttribArray(aAo);
        boolean blending = false;
        float[] paint = CarPaint.ramp(context);            // Settings → Appearance → Paint; null: the model's own
        for (int i = 0; i < model.chunks.size(); i++) {
            CarModel.Chunk ch = model.chunks.get(i);
            boolean glass = (ch.flags & CarModel.FLAG_GLASS) != 0;
            if (glass && !blending) {
                GLES20.glEnable(GLES20.GL_BLEND);
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                GLES20.glDepthMask(false);
                blending = true;
            }
            int who = ch.wheel >= 0 && ch.wheel < 10 && groupReady[ch.wheel] ? ch.wheel : -1;
            if (who != bound) {
                GLES20.glUniformMatrix4fv(uMvp, 1, false, who < 0 ? mvp : wheelMvp[who], 0);
                GLES20.glUniformMatrix4fv(uModel, 1, false, who < 0 ? modelM : wheelModel[who], 0);
                GLES20.glUniformMatrix3fv(uRot, 1, false, who < 0 ? rot3 : wheelRot[who], 0);
                bound = who;
            }
            float glow = 0f;
            if (ch.lampStrength > 0f) {
                for (int f = 0; f < 8; f++) {
                    glow = Math.max(glow, ch.lampBy[f] * lampShown[f]);
                }
            }
            float em = glow * ch.lampStrength * EMIT_SCALE;
            GLES20.glUniform3f(uEmit, ch.lampColor[0] * em, ch.lampColor[1] * em, ch.lampColor[2] * em);
            float[] k = ch.paint && paint != null ? paint : ch.colors;
            GLES20.glUniform3f(uC0, k[0], k[1], k[2]);
            GLES20.glUniform3f(uC1, k[3], k[4], k[5]);
            GLES20.glUniform3f(uC2, k[6], k[7], k[8]);
            GLES20.glUniform1f(uAlpha, ch.alpha);
            GLES20.glUniform1f(uMetal, ch.metallic);
            GLES20.glUniform1f(uRough, ch.roughness);
            GLES20.glUniform1f(uRough2, ch.roughness2);
            GLES20.glUniform1f(uCoat, ch.coat);
            Integer tex = ch.texture.isEmpty() ? null : textures.get(ch.texture);
            Integer metalTex = ch.metalTexture.isEmpty() ? null : textures.get(ch.metalTexture);
            boolean masked = (ch.flags & CarModel.FLAG_MASK) != 0 && tex != null && tex != 0;
            GLES20.glUniform1f(uTextured, tex != null && tex != 0 && !masked ? 1f : 0f);
            GLES20.glUniform1f(uMasked, masked ? 1f : 0f);
            GLES20.glUniform1f(uMetalMapped, metalTex != null && metalTex != 0 ? 1f : 0f);
            if (tex != null) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
            }
            if (metalTex != null) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, metalTex);
            }
            int stride = ch.stride();
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[i]);
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, 0);
            GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, stride, 12);
            GLES20.glVertexAttribPointer(aAo, 1, GLES20.GL_FLOAT, false, stride, 24);
            if (aUv >= 0) {
                if ((ch.flags & CarModel.FLAG_UV) != 0) {
                    GLES20.glEnableVertexAttribArray(aUv);
                    GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, 28);
                } else {
                    GLES20.glDisableVertexAttribArray(aUv);
                    GLES20.glVertexAttrib2f(aUv, 0f, 0f);
                }
            }
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo[i]);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, ch.indexCount, GLES20.GL_UNSIGNED_SHORT, 0);
        }
        if (blending) {
            GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glDepthMask(true);
        }
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aNrm);
        GLES20.glDisableVertexAttribArray(aAo);
        if (aUv >= 0) {
            GLES20.glDisableVertexAttribArray(aUv);
        }
        drawWheelBlur();
        drawWind();
    }

    /** The blur for a wheel turning at `mph`: none below about 6 mph, nearly solid from about 23. */
    private float blurFor(float mph) {
        float omega = mph * 0.44704f / wheelRadius;                         // rad/s
        float t = Math.max(0f, Math.min(1f, (omega - 8f) / 22f));
        return 0.78f * t * t * (3f - 2f * t);              // spokes still ghost through
    }

    /** The spinning-rim discs, each at its own wheel's speed. */
    private void drawWheelBlur() {
        float most = 0f;
        for (float m : wheelMph) {
            most = Math.max(most, m);
        }
        if (blurFor(most) < 0.01f) {
            return;
        }
        int p = blurProg;
        GLES20.glUseProgram(p);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "uMvp"), 1, false, mvp, 0);
        int uBlur = GLES20.glGetUniformLocation(p, "uBlur");
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uKey"), key[0], key[1], key[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uTop"), top[0], top[1], top[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uEnergy"), energy[0], energy[1], energy[2]);
        int uN = GLES20.glGetUniformLocation(p, "uN");
        int aPos = GLES20.glGetAttribLocation(p, "aPos");
        int aUv = GLES20.glGetAttribLocation(p, "aUv");
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glEnableVertexAttribArray(aUv);
        for (int w = 0; w < 4; w++) {
            float[] pv = wheelPivot[w], ax = wheelAxis[w];
            if (pv == null || dishVerts[w] == 0) {
                continue;
            }
            float out = outboard(w);
            float d = wheelFace[w];                                         // the rim's face, for the test below
            float cx = pv[0] + ax[0] * d, cy = pv[1] + ax[1] * d, cz = pv[2] + ax[2] * d;
            // Only the faces turned to the camera: the far wheels' outer faces point away.
            float nx = rot3[0] * ax[0] * out + rot3[3] * ax[1] * out + rot3[6] * ax[2] * out;
            float ny = rot3[1] * ax[0] * out + rot3[4] * ax[1] * out + rot3[7] * ax[2] * out;
            float nz = rot3[2] * ax[0] * out + rot3[5] * ax[1] * out + rot3[8] * ax[2] * out;
            float wx = rot3[0] * cx + rot3[3] * cy + rot3[6] * cz;
            float wy = rot3[1] * cx + rot3[4] * cy + rot3[7] * cz;
            float wz = rot3[2] * cx + rot3[5] * cy + rot3[8] * cz;
            if (nx * (model.camera[0] - wx) + ny * (model.camera[1] - wy) + nz * (model.camera[2] - wz) <= 0f) {
                continue;
            }
            float blur = blurFor(wheelMph[w]);
            if (blur < 0.01f) {
                continue;
            }
            GLES20.glUniform1f(uBlur, blur);
            GLES20.glUniform3f(uN, nx, ny, nz);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, dishVbo[w]);
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 20, 0);
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 20, 12);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, dishVerts[w]);
        }
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aUv);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthMask(true);
    }

    /** Which way is outboard along wheel w's axle: +1 or -1. */
    private float outboard(int w) {
        float out = Math.signum(wheelFace[w]);
        return out != 0f ? out : (wheelPivot[w][0] * wheelAxis[w][0] < 0f ? -1f : 1f);
    }

    /**
     * Wheel w's blur dish: how far outboard its rim reaches at each radius, sampled over every
     * triangle of the wheel (not just the corners, so a long spoke face counts all along it), turned
     * into a surface of revolution 2 mm clear of the rim. Each ring sits on the higher of the bands
     * either side, so the surface between two rings clears the band between them. Vertices: car-frame
     * position, then the disc coordinates the shader shades by. Null if the wheel has no rim geometry.
     */
    private FloatBuffer dish(int w) {
        float[] pv = wheelPivot[w], ax = wheelAxis[w];
        float out = outboard(w);
        float[] band = new float[DISH_RINGS];
        java.util.Arrays.fill(band, Float.NaN);
        float[] p = new float[9];
        for (CarModel.Chunk c : model.chunks) {
            if (c.wheel != w) {
                continue;
            }
            int stride = c.stride();
            for (int t = 0; t + 2 < c.indexCount; t += 3) {
                float nearest = Float.MAX_VALUE;
                for (int k = 0; k < 3; k++) {
                    int v = (c.indices.getShort((t + k) * 2) & 0xFFFF) * stride;
                    for (int j = 0; j < 3; j++) {
                        p[k * 3 + j] = c.vertices.getFloat(v + j * 4) - pv[j];
                    }
                    nearest = Math.min(nearest, radial(p, k * 3, ax));
                }
                if (nearest >= rimRadius) {
                    continue;                          // all outside the rim: the tire
                }
                for (int a = 0; a <= 3; a++) {
                    for (int b = 0; a + b <= 3; b++) {
                        float u = a / 3f, v = b / 3f, s = 1f - u - v;
                        float x = s * p[0] + u * p[3] + v * p[6];
                        float y = s * p[1] + u * p[4] + v * p[7];
                        float z = s * p[2] + u * p[5] + v * p[8];
                        float along = x * ax[0] + y * ax[1] + z * ax[2];
                        float r = (float) Math.sqrt(Math.max(0f, x * x + y * y + z * z - along * along));
                        if (r >= rimRadius) {
                            continue;
                        }
                        int i = (int) (r / rimRadius * DISH_RINGS);
                        float depth = along * out;
                        if (Float.isNaN(band[i]) || depth > band[i]) {
                            band[i] = depth;
                        }
                    }
                }
            }
        }
        // A band with nothing in it (a gap between parts) takes the nearer filled band's depth.
        boolean any = false;
        for (float d : band) {
            any |= !Float.isNaN(d);
        }
        if (!any) {
            return null;
        }
        for (int i = 0; i < DISH_RINGS; i++) {
            for (int k = 1; Float.isNaN(band[i]); k++) {
                float lo = i - k >= 0 ? band[i - k] : Float.NaN, hi = i + k < DISH_RINGS ? band[i + k] : Float.NaN;
                band[i] = Float.isNaN(lo) ? hi : Float.isNaN(hi) ? lo : Math.max(lo, hi);
            }
        }
        float[] ring = new float[DISH_RINGS + 1];
        for (int i = 0; i <= DISH_RINGS; i++) {
            ring[i] = Math.max(band[Math.max(0, i - 1)], band[Math.min(DISH_RINGS - 1, i)]) + 0.002f;
        }
        // Two directions in the wheel's plane (car frame).
        float e1x = ax[1], e1y = -ax[0];                                    // axis x up, flattened
        float l1 = (float) Math.sqrt(e1x * e1x + e1y * e1y);
        e1x /= l1;
        e1y /= l1;
        float e2x = -ax[2] * e1y, e2y = ax[2] * e1x, e2z = ax[0] * e1y - ax[1] * e1x;
        FloatBuffer f = ByteBuffer.allocateDirect(DISH_RINGS * DISH_SEGMENTS * 6 * 5 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
        int[][] corners = {{0, 0}, {1, 0}, {1, 1}, {0, 0}, {1, 1}, {0, 1}};
        for (int i = 0; i < DISH_RINGS; i++) {
            for (int s = 0; s < DISH_SEGMENTS; s++) {
                for (int[] q : corners) {
                    int ri = i + q[0];
                    double angle = 2 * Math.PI * (s + q[1]) / DISH_SEGMENTS;
                    float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                    float r = (float) ri / DISH_RINGS;
                    float along = ring[ri] * out, across = r * rimRadius;
                    f.put(pv[0] + ax[0] * along + (e1x * cos + e2x * sin) * across);
                    f.put(pv[1] + ax[1] * along + (e1y * cos + e2y * sin) * across);
                    f.put(pv[2] + ax[2] * along + e2z * sin * across);
                    f.put(cos * r);
                    f.put(sin * r);
                }
            }
        }
        f.position(0);
        return f;
    }

    /** The distance from the axle of the point at p[at..at+2] (relative to the wheel's center). */
    private static float radial(float[] p, int at, float[] ax) {
        float along = p[at] * ax[0] + p[at + 1] * ax[1] + p[at + 2] * ax[2];
        float all = p[at] * p[at] + p[at + 1] * p[at + 1] + p[at + 2] * p[at + 2];
        return (float) Math.sqrt(Math.max(0f, all - along * along));
    }

    /** The wind streaks, faded in with speed (none when stopped). */
    private void drawWind() {
        float t = Math.max(0f, Math.min(1f, (windMph - 3f) / 37f));       // 3 mph .. 40 mph
        float alpha = 0.28f * t * t * (3f - 2f * t);
        if (alpha < 0.003f) {
            return;
        }
        // Faster: the streaks stretch (up to 3x), brighten a little, and the extras join in.
        float fast = Math.max(0f, Math.min(1f, (windMph - 15f) / 65f));    // 15 .. 80 mph
        alpha += 0.12f * fast;
        float stretch = 1f + 2.2f * fast;
        float extras = Math.max(0f, Math.min(1f, (fast - 0.15f) / 0.45f));
        int p = windProg;
        GLES20.glUseProgram(p);
        GLES20.glEnable(GLES20.GL_BLEND);
        if (light) {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);   // laid over (premultiplied)
        } else {
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE);             // light added, never darkens
        }
        GLES20.glDepthMask(false);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "uVp"), 1, false, vp, 0);
        GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(p, "uRot"), 1, false, rot3, 0);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uCam"), model.camera[0], model.camera[1], model.camera[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(p, "uWidth"), 0.012f);
        int uAlphaW = GLES20.glGetUniformLocation(p, "uAlpha");
        if (light) {
            GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uTint"), 0.30f, 0.32f, 0.36f);
        } else {
            GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uTint"), 0.82f, 0.88f, 1.0f);
        }
        GLES20.glUniform2f(GLES20.glGetUniformLocation(p, "uRange"), WIND_FROM, WIND_TO);
        int uLane = GLES20.glGetUniformLocation(p, "uLane");
        int uHead = GLES20.glGetUniformLocation(p, "uHead");
        int uLen = GLES20.glGetUniformLocation(p, "uLen");
        int aQ = GLES20.glGetAttribLocation(p, "aQ");
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, windVbo);
        GLES20.glEnableVertexAttribArray(aQ);
        GLES20.glVertexAttribPointer(aQ, 2, GLES20.GL_FLOAT, false, 8, 0);
        for (int i = 0; i < WIND.length; i++) {
            GLES20.glUniform2f(uLane, WIND[i][0], WIND[i][1]);
            GLES20.glUniform1f(uHead, windHead[i]);
            if (WIND[i][5] > 0f) {
                if (extras <= 0f) {
                    continue;
                }
                GLES20.glUniform1f(uAlphaW, alpha * extras);
            } else {
                GLES20.glUniform1f(uAlphaW, alpha);
            }
            GLES20.glUniform1f(uLen, WIND[i][3] * stretch);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        }
        GLES20.glDisableVertexAttribArray(aQ);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthMask(true);
    }

    /** A PNG from assets as a mipmapped GL texture (tiled if `repeat`), or 0 if it can't be read. */
    private int loadTexture(String name, boolean repeat) {
        android.graphics.Bitmap bmp;
        try (java.io.InputStream in = context.getAssets().open(name)) {
            bmp = android.graphics.BitmapFactory.decodeStream(in);
        } catch (java.io.IOException e) {
            Log.e("CarRenderer", "texture " + name, e);
            return 0;
        }
        if (bmp == null) {
            return 0;
        }
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        int wrap = repeat ? GLES20.GL_REPEAT : GLES20.GL_CLAMP_TO_EDGE;   // repeat needs 2^n sizes
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap);
        android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);    // sizes are powers of two (export)
        bmp.recycle();
        return t[0];
    }

    private static int program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            Log.e("CarRenderer", "link: " + GLES20.glGetProgramInfoLog(p));
        }
        return p;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            Log.e("CarRenderer", "compile: " + GLES20.glGetShaderInfoLog(s));
        }
        return s;
    }
}
