package io.github.banks4004.ctsdic;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * assets/car.bin (from cars/<car>, the one build.py --car packs). No exporter is included; a new car
 * needs one that writes this format: the render camera and lamps, then one chunk per material (colors, shine, and
 * indexed triangles). Meters, car centered on the origin, front toward -y, z up. Parsed once and kept,
 * since the GL surface can be recreated.
 */
final class CarModel {

    static final int FLAG_GLASS = 1;
    static final int FLAG_UV = 2;              // vertices carry texture coordinates (stride 36)
    static final int FLAG_MASK = 4;            // the texture is a repeating cut-out mask, not color

    static final class Chunk {
        String name;
        boolean paint;                             // the body paint, which Settings can recolor (CarPaint)
        final float[] colors = new float[9];     // paint ramp: facing, middle, edge-on
        float alpha, metallic, roughness, roughness2, coat;
        int flags;
        String texture = "";                       // color image in assets, or empty
        String metalTexture = "";                  // metal map in assets (also sets roughness), or empty
        // The moving group: -1 fixed; 0-3 a wheel (spins); 4-7 a door LF RF LR RR, 8 the hood, 9 the
        // trunk lid (each swings on its hinge).
        int wheel = -1;
        final float[] pivot = new float[3];        // wheel center, or hinge point
        final float[] axis = new float[3];         // axle (camber and toe included), or hinge axis
        float radius;                              // wheel: rolling radius (m). Hinge: full opening, radians
        float rimRadius;                           // wheel: the rim's outer radius
        float face;                                // wheel: the rim's outer face, along the axle
        // A lamp: color, strength, and how much each of low beam, high beam, parking, brake, turn L,
        // turn R, reverse, fog lights it (the largest wins). All zero for a part that is not a lamp.
        final float[] lampColor = new float[3];
        float lampStrength;
        final float[] lampBy = new float[8];
        ByteBuffer vertices;                       // x y z nx ny nz ao [u v], float
        ByteBuffer indices;                        // unsigned short
        int indexCount;

        int stride() {
            return (flags & FLAG_UV) != 0 ? 36 : 28;
        }
    }

    final float[] boundsMin = new float[3];
    final float[] boundsMax = new float[3];
    final float[] camera = new float[3];
    final float[] target = new float[3];
    float lensMm, sensorMm;
    final List<float[]> lamps = new ArrayList<>();  // to-the-lamp direction xyz, energy
    final List<Chunk> chunks = new ArrayList<>();
    int triangles;

    private static CarModel loaded;

    static synchronized CarModel get(Context context) throws IOException {
        if (loaded == null) {
            loaded = parse(read(context.getAssets().open("car.bin")));
        }
        return loaded;
    }

    private static byte[] read(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(2 << 20);
            byte[] buf = new byte[64 << 10];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static CarModel parse(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt() != 0x56535443) {             // "CTSV"
            throw new IOException("car.bin: bad header");
        }
        int version = b.getInt();
        if (version != 6) {
            throw new IOException("car.bin: version " + version + ", expected 6");
        }
        CarModel m = new CarModel();
        floats(b, m.boundsMin);
        floats(b, m.boundsMax);
        floats(b, m.camera);
        floats(b, m.target);
        m.lensMm = b.getFloat();
        m.sensorMm = b.getFloat();
        int lamps = b.getInt();
        for (int i = 0; i < lamps; i++) {
            float[] l = new float[4];
            floats(b, l);
            m.lamps.add(l);
        }
        int count = b.getInt();
        for (int i = 0; i < count; i++) {
            Chunk c = new Chunk();
            c.name = string(b);
            c.paint = c.name.startsWith("CTSV_Paint");
            floats(b, c.colors);
            c.alpha = b.getFloat();
            c.metallic = b.getFloat();
            c.roughness = b.getFloat();
            c.roughness2 = b.getFloat();
            c.coat = b.getFloat();
            c.flags = b.getInt();
            c.texture = string(b);
            c.metalTexture = string(b);
            c.wheel = b.getInt();
            floats(b, c.pivot);
            floats(b, c.axis);
            c.radius = b.getFloat();
            c.rimRadius = b.getFloat();
            c.face = b.getFloat();
            floats(b, c.lampColor);
            c.lampStrength = b.getFloat();
            floats(b, c.lampBy);
            int verts = b.getInt();
            c.indexCount = b.getInt();
            c.vertices = direct(b, verts * c.stride());
            c.indices = direct(b, c.indexCount * 2);
            if (c.indexCount % 2 == 1) {
                b.getShort();                        // alignment padding
            }
            m.triangles += c.indexCount / 3;
            m.chunks.add(c);
        }
        return m;
    }

    private static String string(ByteBuffer b) throws IOException {
        byte[] s = new byte[b.getShort() & 0xFFFF];
        b.get(s);
        return new String(s, "UTF-8");
    }

    private static void floats(ByteBuffer b, float[] out) {
        for (int i = 0; i < out.length; i++) {
            out[i] = b.getFloat();
        }
    }

    /** The next `bytes` bytes as a native-order direct buffer, which is what GL wants. */
    private static ByteBuffer direct(ByteBuffer src, int bytes) {
        ByteBuffer d = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        ByteBuffer slice = src.slice().order(ByteOrder.LITTLE_ENDIAN);
        slice.limit(bytes);
        d.put(slice);
        d.position(0);
        src.position(src.position() + bytes);
        return d;
    }
}
