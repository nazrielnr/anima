package id.anima;

import android.opengl.GLES30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * What stands beside the road: the kerb and the grass behind it, trees, palms, bushes, street lamps and houses. One stretch
 * of it is made once and then only slides by, over and over, so a picture costs four to eight draw calls.
 *
 * Made for a small graphics chip (Allwinner T5, Mali-G31 MP2). Light is worked out at the corners, and that of the street
 * lamps only once, when the stretch is made. The fine detail is painted, see RoadsideArt. Only leaves have holes, because
 * they keep the chip from leaving out what is hidden; behind them stands a solid, darker crown that is drawn first.
 */
final class Roadside {
    /** Metres after which it begins again; a whole number of lane marks, see Stage. */
    static final float LENGTH = 150;
    /** How far behind and ahead of the car something can be seen, and the parts the stretch is cut into. */
    private static final float BEHIND = 13, AHEAD = 62;
    /** How far beside the middle of a plain road the street lamps stand; nothing else stands there. */
    private static final float LAMP_AT = 6.35f;
    private static final int CELL = 5, CELLS = (int) LENGTH / CELL, STRIDE = 32;
    /** What is drawn in one go: grass, shadows and light on the ground, solid things, leaves. */
    private static final int GRASS = 0, FLAT = 1, SOLID = 2, LEAVES = 3, KINDS = 4;

    /** The way is that of RoadScene; each thing keeps its shape and turns with the road where it stands. */
    private static final String VS = "precision highp float;\n" + RoadScene.WAY
            + "layout(location=0) in vec2 aAt; layout(location=1) in vec3 aPos; layout(location=2) in vec4 aNrm; layout(location=3) in vec4 aCol; layout(location=4) in vec2 aUv;\n"
            + "uniform mat4 uCamera; uniform float uRise, uNight, uHead, uShift, uToll; out vec4 vCol; out vec2 vUv;\n"
            + "void main() {\n"
            + "  float x = aAt.x + uShift; int i; float t = find(x, i), bend = mix(uLine[i].z, uLine[i + 1].z, t); vec4 q = way(i, t); vec3 more = mix(uMore[i], uMore[i + 1], t).yzw;\n"
            // As far from the road as it stands beside the plain one.
            + "  float side = aAt.y + (aAt.y < 0. ? mix(outer(i).x, outer(i + 1).x, t) + 5.2 : mix(outer(i).y, outer(i + 1).y, t) - 5.2);\n"
            + "  float lamps = uHead * exp(-max(x - 4., 0.) * .05) * smoothstep(1., 6., x), lit = mix(uLine[i].w, uLine[i + 1].w, t);\n"
            + "#if KIND > 0\n  bool taken = busy(t < .5 ? i : i + 1, side, abs(aAt.y) < 6. ? LOW : 0);\n#endif\n"
            // The kerb turns away below the street that comes in.
            + "#if KIND == 2\n  if (taken && abs(aAt.y) < 6.) side += sign(aAt.y) * 1.2;\n#endif\n"
            // Painted black and white by turns, but not on a toll road, and grey where that would flicker.
            + "  vec3 dye = aCol.rgb;\n#if KIND == 2\n  if (abs(aAt.y) < 5.925) dye = mix(dye, vec3(.58, .585, .575), max(uToll, smoothstep(24., 46., x)));\n#endif\n"
            + "#if KIND == 0\n"
            + "  if (side * -bend > .8) side = -.8 / bend;\n"
            + "  gl_Position = uCamera * vec4(q.x + q.w * side, -more.x, q.y + q.z * side, 1.); vUv = aAt * .4;\n" // LENGTH * .4 is whole, so the grass goes on without a seam
            + "  vec3 ink = aCol.rgb * mix(vec3(1.72, 1.70, 1.64), vec3(.23, .26, .32) + aNrm.w * lit * vec3(1., .76, .48) * 1.5 + lamps * vec3(1., .95, .84) * .20 / (1. + side * side * .02), uNight);\n"
            + "  vCol = vec4(ink, aCol.a * uRise * more.y * (1. - smoothstep(30., 54., x)) * smoothstep(-13., -7., x));\n"
            + "#else\n"
            // Far ahead it grows out of the ground, one thing a little after the other, and behind the car it goes again.
            + "  float up = uRise * more.y * (1. - smoothstep(42., 58., x)) * smoothstep(-13., -9., x);\n"
            + "  if (side * -bend > .8 || taken) up = 0.;\n"
            + "  if (abs(abs(aAt.y) - " + LAMP_AT + ") < .02) up *= smoothstep(.2, .8, lit);\n" // the lamp itself, its shadow and its light
            + "  vec3 p = aPos * vec3(mix(.55, 1., up), up, mix(.55, 1., up)); if (up <= 0.) p = vec3(0.);\n"
            // The lamps stand on a bridge, all else below it.
            + "  if (abs(abs(aAt.y) - " + LAMP_AT + ") < .02) more.x = min(more.x, 0.);\n"
            + "  mat2 turn = mat2(q.z, -q.w, q.w, q.z);\n"
            + "  p.xz = turn * p.xz; vec3 w = vec3(q.x + q.w * side, -more.x - (taken ? .4 : 0.), q.y + q.z * side) + p;\n"
            + "  gl_Position = uCamera * vec4(w, 1.); vUv = aUv;\n"
            + "#if KIND == 1\n"
            + "  vUv = aUv * 2. - 1.;\n"
            + "  vCol = vec4(aCol.rgb, up * mix(aNrm.w < .5 ? .42 : 0., aNrm.w < .5 ? .62 : .17, uNight) * aCol.a);\n"
            + "#else\n"
            + "  vec3 n = normalize(aNrm.xyz); n.xz = turn * n.xz;\n"
            // The sun stands behind the car at the left; leaves let some of its light through. By night a pale sky, the lamps
            // of the street, which are already in aCol.a, and those of the car.
            + "  float sun = dot(n, vec3(-.45, .78, -.43)), key = .5 + .5 * n.y;\n"
            + "  sun = KIND == 3 ? .30 + .70 * max(sun * .75 + .25, 0.) : max(sun, 0.);\n"
            + "  vec3 day = dye * (mix(vec3(.56, .58, .62), vec3(.72, .79, .90), key) + sun * vec3(.84, .77, .64)) * (KIND == 3 ? .80 : 1.);\n"
            + "  vec3 night = dye * (mix(vec3(.13, .15, .195), vec3(.40, .46, .58), key * key) + (aNrm.w > .5 ? 0. : aCol.a) * lit * vec3(1., .76, .48) * 1.7 + lamps * vec3(1., .95, .84) * max(.35 - n.x * .65, 0.) * .42);\n"
            + "  if (aNrm.w > .5) night += vec3(1., .80, .53) * aCol.a * 1.25;\n"
            + "  vCol = vec4(mix(day, night, uNight), smoothstep(.0, .5, up));\n"
            + "#endif\n#endif\n"
            + "}\n";
    /** Not under the small map, through which it would be seen. */
    static final String CALM = "uniform highp vec4 uMap;\n"
            + "float calm() { return mix(1., smoothstep(.90, 1.04, distance(gl_FragCoord.xy, uMap.xy) * uMap.z), uMap.w); }\n";
    private static final String FS = "precision mediump float;\n"
            + "in vec4 vCol; in highp vec2 vUv; out vec4 o; uniform mediump sampler2D uTex;\n" + CarScene.BACKDROP + CALM
            + "void main() {\n"
            + "  float calm = calm();\n"
            + "#if KIND == 0\n"
            + "  o = vec4(texture(uTex, vUv).rgb * vCol.rgb, vCol.a * calm);\n"
            + "#elif KIND == 1\n"
            + "  float d = max(1. - dot(vUv, vUv), 0.); o = vec4(vCol.rgb, vCol.a * d * d * calm);\n"
            + "#elif KIND == 2\n"
            + "  o = vec4(mix(backdrop(gl_FragCoord.xy), texture(uTex, vUv).rgb * vCol.rgb, vCol.a * calm), 1.);\n"
            + "#else\n"
            // The edge of a leaf is as wide as a pixel at every distance; the samples of the picture then make it smooth.
            + "  vec4 leaf = texture(uTex, vUv); float a = min((leaf.a - .42) / clamp(fwidth(leaf.a), .02, .4) + .5, 1.) * smoothstep(.05, .5, vCol.a);\n" // what is not there yet hides nothing
            + "  if (a < .06) discard;\n"
            + "  o = vec4(mix(backdrop(gl_FragCoord.xy), leaf.rgb * vCol.rgb, vCol.a * calm), a);\n"
            + "#endif\n"
            + "}\n";

    private final int[] program = new int[KINDS];
    private int vao, things, lawn;
    /** Milliseconds that making it took. */
    long took;
    /** The first index of each part of the stretch, for each kind. */
    private final int[][] first = new int[KINDS][CELLS + 1];

    // ---- making it, once

    private ByteBuffer points, thingsArt, lawnArt;
    private java.nio.IntBuffer all;
    private Thread maker;
    /** All is worked out and waits to be handed to the graphics chip. */
    private volatile boolean made;
    /** Told when it is. */
    Runnable ready;
    /** How much stands there, see Quality. */
    private final int much = Quality.now.beside;
    private final List<List<int[]>> faces = new ArrayList<>();
    private int count, kind = SOLID;
    /** Where the thing stands, how bright its windows are, how much of the ground is seen, and its colour. */
    private float x, z;
    private int color, glow, cover = 255;
    /** Where the street lamps hang: along the road, to the side. */
    private final List<float[]> lamps = new ArrayList<>();
    private static final float LAMP_HIGH = 4.6f;

    /** The light of the street lamps there, 0 to 1. */
    private float lamplight(float px, float py, float pz, float nx, float ny, float nz) {
        float sum = 0;
        for (float[] l : lamps) {
            float dx = l[0] - x - px, dy = LAMP_HIGH - py, dz = l[1] - z - pz;
            if (dx > LENGTH / 2) dx -= LENGTH;
            if (dx < -LENGTH / 2) dx += LENGTH;
            float d = dx * dx + dy * dy + dz * dz;
            if (d > 200) continue;
            float to = (dx * nx + dy * ny + dz * nz) / (float) Math.sqrt(d + .01f), soft = kind == LEAVES ? .35f : .12f;
            sum += Math.max(0, to * (1 - soft) + soft) * 9 / (d + 7) * (1 - d / 200);
        }
        return Math.min(1, sum);
    }

    private int point(float px, float py, float pz, float nx, float ny, float nz, float u, float v) {
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz) + 1e-6f, lit = kind == FLAT ? 0 : lamplight(px, py, pz, nx / l, ny / l, nz / l);
        points.putFloat(x).putFloat(z).putFloat(px).putFloat(py).putFloat(pz);
        points.put((byte) (nx / l * 127)).put((byte) (ny / l * 127)).put((byte) (nz / l * 127)).put((byte) (kind == GRASS ? lit * 127 : glow > 0 ? 127 : 0));
        points.put((byte) (color >> 16)).put((byte) (color >> 8)).put((byte) color).put((byte) (kind == GRASS || kind == FLAT ? cover : glow > 0 ? glow : lit * 255));
        points.putShort((short) Math.round(Mat.clamp(u, 0, 1) * 65535)).putShort((short) Math.round(Mat.clamp(v, 0, 1) * 65535));
        return count++;
    }

    private void face(int a, int b, int c) { faces.get(kind).add(new int[]{Math.min(CELLS - 1, (int) (x / CELL)), a, b, c}); }

    /** A place on the painted picture, across and down it from 0 to 1. */
    private static float u(int[] of, float t) { return Mat.lerp(of[0] + 1.5f, of[2] - 1.5f, t) / RoadsideArt.SIZE; }
    private static float v(int[] of, float t) { return Mat.lerp(of[1] + 1.5f, of[3] - 1.5f, t) / RoadsideArt.SIZE; }

    private static int shade(int color, float k) {
        int r = 0;
        for (int s = 0; s < 24; s += 8) r |= Math.min(255, Math.round((color >> s & 255) * k)) << s;
        return r;
    }

    /** A trunk or a pole through points of x, y, z and radius. */
    private void tube(int sides, float... p) {
        int rows = p.length / 4, from = count;
        for (int i = 0; i < rows; i++) {
            int below = 4 * Math.max(0, i - 1), above = 4 * Math.min(rows - 1, i + 1);
            float dx = p[above] - p[below], dy = p[above + 1] - p[below + 1], dz = p[above + 2] - p[below + 2], l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            dx /= l; dy /= l; dz /= l;
            // Two directions across it.
            float ax = dy, ay = -dx, az = 0, k = (float) Math.sqrt(ax * ax + ay * ay);
            if (k < .1f) { ax = 1; ay = 0; k = 1; }
            ax /= k; ay /= k;
            float bx = dy * az - dz * ay, by = dz * ax - dx * az, bz = dx * ay - dy * ax;
            for (int n = 0; n <= sides; n++) {
                double a = 2 * Math.PI * n / sides;
                float c = (float) Math.cos(a), s = (float) Math.sin(a), nx = ax * c + bx * s, ny = ay * c + by * s, nz = az * c + bz * s, r = p[4 * i + 3];
                point(p[4 * i] + nx * r, p[4 * i + 1] + ny * r, p[4 * i + 2] + nz * r, nx, ny, nz, u(RoadsideArt.BARK, n / (float) sides), v(RoadsideArt.BARK, i / (float) (rows - 1)));
            }
        }
        for (int i = 0; i < rows - 1; i++) for (int n = 0; n < sides; n++) {
            int a = from + i * (sides + 1) + n, b = a + sides + 1;
            face(a, b, a + 1);
            face(a + 1, b, b + 1);
        }
    }

    /** The solid inside of a crown, which hides what is behind it and is the shade between the leaves. */
    private void core(float cx, float cy, float cz, float wide, float high, int sides, int rows, int[] art) {
        int from = count;
        for (int i = 0; i <= rows; i++) for (int n = 0; n <= sides; n++) {
            double a = Math.PI * (i / (double) rows - .5), b = 2 * Math.PI * n / sides;
            float y = (float) Math.sin(a), r = (float) Math.cos(a), c = (float) Math.cos(b) * r, s = (float) Math.sin(b) * r;
            point(cx + c * wide, cy + y * high, cz + s * wide, c, y, s, u(art, n % 2 == 0 ? .22f : .78f), v(art, i % 2 == 0 ? .22f : .78f));
        }
        for (int i = 0; i < rows; i++) for (int n = 0; n < sides; n++) {
            int a = from + i * (sides + 1) + n, b = a + sides + 1;
            face(a, b, a + 1);
            face(a + 1, b, b + 1);
        }
    }

    /**
     * A small picture of leaves at c that faces n, half: its size. Its light is that of a round crown around o, not of a
     * flat card. hang: its lower edge is really below; otherwise it lies as turn says.
     */
    private void leaves(float[] c, float[] n, float[] o, float half, float turn, boolean hang, int[] art) {
        float ax = n[2], az = -n[0], l = (float) Math.sqrt(ax * ax + az * az);
        if (l < .05f) { ax = 1; az = 0; l = 1; }
        ax /= l; az /= l;
        // Down along the card.
        float bx = -n[1] * az, by = n[0] * az - n[2] * ax, bz = n[1] * ax;
        if (by > 0) { bx = -bx; by = -by; bz = -bz; }
        float cos = hang ? 1 : (float) Math.cos(turn), sin = hang ? 0 : (float) Math.sin(turn);
        int from = count;
        for (int i = 0; i < 4; i++) {
            float s = i % 2 * 2 - 1, t = i / 2 * 2 - 1, p = (s * cos - t * sin) * half, q = (s * sin + t * cos) * half;
            float px = c[0] + ax * p + bx * q, py = c[1] + by * q, pz = c[2] + az * p + bz * q;
            point(px, py, pz, px - o[0], py - o[1], pz - o[2], u(art, i % 2), v(art, i / 2));
        }
        face(from, from + 1, from + 2);
        face(from + 1, from + 3, from + 2);
    }

    /** One of the balls of leaves of which a crown is made. mid and low: the middle of the whole crown and how far it reaches down from there. */
    private void ball(Random r, float cx, float cy, float cz, float wide, float high, float[] mid, float low, int cards, int green, boolean fine) {
        kind = SOLID;
        color = shade(green, .50f);
        core(cx, cy, cz, wide * .74f, high * .74f, fine ? 7 : 6, fine ? 4 : 3, RoadsideArt.LEAF);
        kind = LEAVES;
        float start = r.nextFloat() * 6.28f;
        for (int i = 0; i < cards; i++) { // evenly over a ball, all but its underside
            float y = 1 - 1.55f * (i + .5f) / cards, ring = (float) Math.sqrt(1 - y * y), a = start + i * 2.399963f;
            float[] d = {(float) Math.cos(a) * ring, y, (float) Math.sin(a) * ring};
            float[] at = {cx + d[0] * wide * .80f, cy + y * high * .80f, cz + d[2] * wide * .80f};
            float[] n = {d[0] + (r.nextFloat() - .5f) * .9f, d[1] + (r.nextFloat() - .5f) * .9f, d[2] + (r.nextFloat() - .5f) * .9f};
            float l = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            for (int k = 0; k < 3; k++) n[k] /= l;
            float deep = Mat.clamp((mid[1] - at[1]) / low, -1, 1); // less light gets down into the crown
            color = shade(green, (.96f - .26f * deep) * (.88f + .24f * r.nextFloat()));
            leaves(at, n, new float[]{(cx + mid[0]) / 2, (cy + mid[1]) / 2 - .15f, (cz + mid[2]) / 2}, wide * (fine ? .62f : .74f), r.nextFloat() * 6.28f, false, RoadsideArt.LEAF);
        }
        kind = SOLID;
    }

    private static final int[] GREENS = {0x7b9163, 0x6a865b, 0x8a9a68, 0x637f59};
    private static final int BARK = 0xa39482, PALM = 0xb3a893, METAL = 0x8d939b;

    private void tree(Random r, float at, float side) {
        x = at;
        z = side;
        boolean fine = Math.abs(side) < 12; // the others are far away
        int which = r.nextInt(7);
        if (which < 2) palm(r, fine);
        else if (which == 2) slender(r, fine);
        else broad(r, fine);
    }

    private void broad(Random r, boolean fine) {
        float k = .92f + .38f * r.nextFloat(), lean = (r.nextFloat() - .5f) * .3f;
        shadow(.45f, .4f, 1.95f * k, 1.8f * k);
        color = BARK;
        tube(6, 0, -.02f, 0, .17f * k, 0, .28f * k, 0, .115f * k, lean * .5f, 1.1f * k, lean * .3f, .095f * k, lean, 1.95f * k, lean * .6f, .06f * k);
        int green = GREENS[r.nextInt(GREENS.length)], balls = fine ? 6 : 4;
        float turn = r.nextFloat() * 6.28f;
        float[] mid = {lean, 2.15f * k, lean * .6f};
        ball(r, lean, 2.5f * k, lean * .6f, 1.02f * k, .80f * k, mid, 1.1f * k, fine ? 17 : 9, shade(green, 1.05f), fine);
        for (int i = 1; i < balls; i++) {
            double a = turn + 2 * Math.PI * i / (balls - 1);
            float out = (.74f + .16f * r.nextFloat()) * k, bx = lean + (float) Math.cos(a) * out, bz = lean * .6f + (float) Math.sin(a) * out, by = (1.82f + .42f * r.nextFloat()) * k, wide = (.62f + .16f * r.nextFloat()) * k;
            if (fine) {
                color = BARK;
                tube(4, lean * .5f, 1.05f * k, lean * .3f, .055f * k, bx * .7f, by - .1f * k, bz * .7f, .025f * k);
            }
            ball(r, bx, by, bz, wide, wide * .82f, mid, 1.1f * k, fine ? 11 : 7, shade(green, .93f + .14f * r.nextFloat()), fine);
        }
    }

    /** A column of hanging leaves. */
    private void slender(Random r, boolean fine) {
        float k = .95f + .25f * r.nextFloat(), top = 3.75f * k;
        shadow(.4f, .35f, 1.1f * k, 1 * k);
        color = BARK;
        tube(5, 0, -.02f, 0, .09f * k, 0, .9f * k, 0, .07f * k);
        int green = shade(GREENS[r.nextInt(2)], .92f);
        color = shade(green, .5f);
        core(0, .5f * k + top / 2, 0, .42f * k, top * .47f, 7, 5, RoadsideArt.LONG);
        kind = LEAVES;
        int rows = fine ? 9 : 6;
        for (int i = 0; i < rows; i++) for (int n = 0; n < 5; n++) {
            float t = (i + .5f) / rows, a = i * .63f + n * 1.2566f + r.nextFloat() * .3f, wide = .50f * k * (float) Math.pow(Math.sin(Math.PI * (.13f + .84f * t)), .7), y = (.55f + t * 3.35f) * k;
            float[] d = {(float) Math.cos(a), .22f + .5f * t * t, (float) Math.sin(a)};
            float l = (float) Math.sqrt(1 + d[1] * d[1]);
            for (int c = 0; c < 3; c++) d[c] /= l;
            color = shade(green, (.72f + .34f * t) * (.9f + .2f * r.nextFloat()));
            leaves(new float[]{d[0] * wide, y, d[2] * wide}, d, new float[]{0, y - .25f, 0}, (fine ? .46f : .6f) * k, 0, true, RoadsideArt.LONG);
        }
        kind = SOLID;
    }

    private void palm(Random r, boolean fine) {
        float k = .95f + .3f * r.nextFloat(), high = 2.9f * k, way = r.nextFloat() * 6.28f, lx = (float) Math.cos(way) * .35f * k, lz = (float) Math.sin(way) * .35f * k;
        shadow(.55f + lx, .5f + lz, 1.7f * k, 1.6f * k);
        color = PALM;
        tube(6, 0, -.02f, 0, .17f * k, lx * .08f, .3f * k, lz * .08f, .11f * k, lx * .4f, high * .55f, lz * .4f, .085f * k, lx, high, lz, .075f * k);
        color = 0x7d9152;
        tube(5, lx, high - .05f, lz, .10f * k, lx, high + .22f * k, lz, .05f * k);
        kind = LEAVES;
        int fronds = fine ? 13 : 9, parts = fine ? 4 : 3, green = shade(GREENS[r.nextInt(2)], 1.12f);
        for (int i = 0; i < fronds; i++) {
            double a = way + i * 2.399963;
            float c = (float) Math.cos(a), s = (float) Math.sin(a), rise = 1.15f - 1.35f * i / fronds, reach = (1.45f + .3f * r.nextFloat()) * k, half = .40f * k;
            int from = count, own = shade(green, (.78f + .3f * (1 - i / (float) fronds)) * (.92f + .16f * r.nextFloat()));
            for (int n = 0; n <= parts; n++) {
                float t = n / (float) parts, out = reach * t * (1 - .13f * t), y = high + .14f * k + reach * (rise * t * .62f - (.62f + .15f * rise) * t * t);
                color = shade(own, .70f + .42f * t);
                for (int e = -1; e < 2; e++) { // its two halves hang down from the middle rib
                    float w = e * half, dy = -Math.abs(e) * half * .42f;
                    point(lx + c * out - s * w, y + dy, lz + s * out + c * w, c * .45f - s * e * .35f, .85f, s * .45f + c * e * .35f, u(RoadsideArt.FROND, t), v(RoadsideArt.FROND, .5f + e * .5f));
                }
            }
            for (int n = 0; n < parts; n++) for (int e = 0; e < 2; e++) {
                int q = from + 3 * n + e;
                face(q, q + 3, q + 1);
                face(q + 1, q + 3, q + 4);
            }
        }
        kind = SOLID;
    }

    /** Some are in flower. */
    private void bush(Random r, float at, float side) {
        x = at;
        z = side;
        shadow(.15f, .12f, .95f, .8f);
        int green = shade(GREENS[r.nextInt(GREENS.length)], .95f), flower = r.nextInt(4) == 0 ? new int[]{0xc46a94, 0xd8a25a, 0xcfc8c0}[r.nextInt(3)] : 0;
        float[] mid = {0, .30f, 0};
        ball(r, 0, .34f, 0, .56f, .44f, mid, .4f, 13, green, true);
        ball(r, .48f, .26f, .12f, .40f, .32f, mid, .4f, 8, flower != 0 ? flower : shade(green, 1.06f), true);
        ball(r, -.46f, .25f, -.1f, .38f, .31f, mid, .4f, 8, shade(green, .95f), true);
    }

    private void quad(float[] a, float[] b, float[] c, float[] d, float nx, float ny, float nz, int[] art) {
        int i = point(a[0], a[1], a[2], nx, ny, nz, u(art, 0), v(art, 1));
        point(b[0], b[1], b[2], nx, ny, nz, u(art, 0), v(art, 0));
        point(c[0], c[1], c[2], nx, ny, nz, u(art, 1), v(art, 0));
        point(d[0], d[1], d[2], nx, ny, nz, u(art, 1), v(art, 1));
        face(i, i + 1, i + 2);
        face(i, i + 2, i + 3);
    }

    /** Without its underside, which is never seen. */
    private void box(float x0, float y0, float z0, float x1, float y1, float z1, int[] art) {
        quad(new float[]{x0, y0, z0}, new float[]{x0, y1, z0}, new float[]{x0, y1, z1}, new float[]{x0, y0, z1}, -1, 0, 0, art);
        quad(new float[]{x1, y0, z0}, new float[]{x1, y1, z0}, new float[]{x1, y1, z1}, new float[]{x1, y0, z1}, 1, 0, 0, art);
        quad(new float[]{x0, y0, z0}, new float[]{x0, y1, z0}, new float[]{x1, y1, z0}, new float[]{x1, y0, z0}, 0, 0, -1, art);
        quad(new float[]{x0, y0, z1}, new float[]{x0, y1, z1}, new float[]{x1, y1, z1}, new float[]{x1, y0, z1}, 0, 0, 1, art);
        quad(new float[]{x0, y1, z0}, new float[]{x0, y1, z1}, new float[]{x1, y1, z1}, new float[]{x1, y1, z0}, 0, 1, 0, art);
    }

    /** Lies on the ground and fades to its rim: a shadow, or the light of a lamp by night. */
    private void disc(float cx, float cz, float rx, float rz, boolean light, float strong) {
        int was = kind;
        kind = FLAT;
        glow = light ? 255 : 0;
        cover = Math.round(255 * strong);
        color = light ? 0xffcf8f : 0x04060a;
        int i = point(cx - rx, .015f, cz - rz, 0, 1, 0, 0, 0);
        point(cx + rx, .015f, cz - rz, 0, 1, 0, 1, 0);
        point(cx + rx, .015f, cz + rz, 0, 1, 0, 1, 1);
        point(cx - rx, .015f, cz + rz, 0, 1, 0, 0, 1);
        face(i, i + 1, i + 2);
        face(i, i + 2, i + 3);
        glow = 0;
        cover = 255;
        kind = was;
    }

    /** The wide, soft one of a crown and the dark place where it stands. */
    private void shadow(float cx, float cz, float rx, float rz) {
        disc(cx, cz, rx * 1.15f, rz * 1.15f, false, 1);
        disc(0, 0, Math.min(.5f, rx * .4f), Math.min(.5f, rz * .4f), false, .8f);
    }

    /** At the right side of the car if out is 1; its arm reaches over the road. */
    private void lamp(float at, int out) {
        x = at;
        z = out * LAMP_AT;
        float arm = -out * 1.7f;
        disc(0, arm, 4.2f, 3.4f, true, 1);
        disc(0, 0, .5f, .5f, false, .9f);
        color = METAL;
        box(-.13f, 0, -.13f, .13f, .16f, .13f, RoadsideArt.PLAIN);
        tube(7, 0, .1f, 0, .085f, 0, 2.4f, 0, .062f, 0, 4.1f, 0, .048f, 0, 4.5f, arm * .10f, .042f, 0, 4.66f, arm * .32f, .036f, 0, 4.70f, arm * .84f, .032f);
        color = 0x6c727a;
        box(-.12f, 4.65f, arm - .36f, .12f, 4.75f, arm + .30f, RoadsideArt.PLAIN);
        glow = 255;
        color = 0xe9ebee;
        box(-.10f, 4.60f, arm - .32f, .10f, 4.655f, arm + .18f, RoadsideArt.PLAIN);
        glow = 0;
    }

    private static final int[] WALLS = {0xe6dfd2, 0xd9dcd8, 0xe3d3b8, 0xcfd8d6, 0xdcc9b6}, ROOFS = {0xb8694a, 0xa65a42, 0x8c5a48, 0x7c7f86}, SIGNS = {0x2f6fae, 0xb8432f, 0x2f8a5b, 0xd9a22e};

    /** Lit windows look into a warm room. */
    private void window(Random r, float m, float y, float half, float high, float f, int out) {
        glow = r.nextInt(5) < 2 ? 120 + r.nextInt(90) : 0;
        color = 0xffffff;
        if (out != 0) quad(new float[]{m - half, y, f}, new float[]{m - half, y + high, f}, new float[]{m + half, y + high, f}, new float[]{m + half, y, f}, 0, 0, -out, RoadsideArt.WINDOW);
        else quad(new float[]{f, y, m - half}, new float[]{f, y + high, m - half}, new float[]{f, y + high, m + half}, new float[]{f, y, m + half}, -1, 0, 0, RoadsideArt.WINDOW);
        glow = 0;
    }

    /** One slope of a roof from the eaves a-b up to c-d, tiles in as many pieces as it is wide. */
    private void slope(float[] a, float[] b, float[] c, float[] d, float nx, float ny, float nz) {
        double wide = Math.hypot(b[0] - a[0], b[2] - a[2]);
        int n = Math.max(1, (int) Math.round(wide / 2.6)), from = count;
        for (int i = 0; i <= n; i++) for (int k = 0; k < 2; k++) {
            // Straight up from the eaves, and along the hip where there is no roof above; so the tiles do not lean.
            float t = i / (float) n;
            float[] p = k == 0 ? a : c, q = k == 0 ? b : d;
            point(Mat.lerp(p[0], q[0], t), p[1], Mat.lerp(p[2], q[2], t), nx, ny, nz, u(RoadsideArt.ROOF, i % 2), v(RoadsideArt.ROOF, 1 - k));
        }
        for (int i = 0; i < n; i++) {
            int p = from + 2 * i;
            face(p, p + 1, p + 2);
            face(p + 2, p + 1, p + 3);
        }
    }

    private void house(Random r, float at, int out, float away) {
        x = at;
        z = out * away;
        if (r.nextInt(3) == 0) shop(r, out);
        else home(r, out);
    }

    /** With a hipped roof of tiles, a porch and a low wall to the street. */
    private void home(Random r, int out) {
        float half = 2.6f + 1.1f * r.nextFloat(), deep = 2.1f + .6f * r.nextFloat(), high = r.nextInt(3) == 0 ? 4.9f : 2.7f, front = -out * deep;
        disc(.5f, .4f, half * 1.6f, deep * 1.75f, false, 1);
        int wall = WALLS[r.nextInt(WALLS.length)], tiles = ROOFS[r.nextInt(ROOFS.length)];
        color = wall;
        box(-half, 0, -deep, half, high, deep, RoadsideArt.WALL);
        color = shade(wall, .62f);
        box(-half - .03f, 0, -deep - .03f, half + .03f, .34f, deep + .03f, RoadsideArt.PLAIN);
        // The roof reaches over the walls; its white board, then the four slopes.
        float over = .5f, x1 = half + over, z1 = deep + over, y0 = high - .08f, y1 = high + .06f, top = high + .06f + z1 * .62f, ridge = Math.max(.3f, half - deep * .55f);
        color = 0xe2e0da;
        box(-x1, y0, -z1, x1, y1, z1, RoadsideArt.PLAIN);
        color = tiles;
        float lift = .85f, tilt = .53f;
        slope(new float[]{-x1, y1, -z1}, new float[]{x1, y1, -z1}, new float[]{-ridge, top, 0}, new float[]{ridge, top, 0}, 0, lift, -tilt);
        slope(new float[]{-x1, y1, z1}, new float[]{x1, y1, z1}, new float[]{-ridge, top, 0}, new float[]{ridge, top, 0}, 0, lift, tilt);
        slope(new float[]{-x1, y1, -z1}, new float[]{-x1, y1, z1}, new float[]{-ridge, top, 0}, new float[]{-ridge, top, 0}, -tilt, lift, 0);
        slope(new float[]{x1, y1, -z1}, new float[]{x1, y1, z1}, new float[]{ridge, top, 0}, new float[]{ridge, top, 0}, tilt, lift, 0);
        color = shade(tiles, .82f);
        box(-ridge - .06f, top - .06f, -.09f, ridge + .06f, top + .05f, .09f, RoadsideArt.PLAIN);
        float f = front - out * .025f;
        for (float y = 1; y < high - 1.2f; y += 2.35f) {
            window(r, -half * .58f, y, .62f, 1.15f, f, out);
            window(r, half * .58f, y, .62f, 1.15f, f, out);
            if (y > 2) window(r, 0, y, .5f, 1.15f, f, out);
            window(r, -deep * .42f, y, .5f, 1.1f, -half - .025f, 0);
            window(r, deep * .42f, y, .5f, 1.1f, -half - .025f, 0);
        }
        color = 0xffffff;
        quad(new float[]{-.48f, 0, f}, new float[]{-.48f, 2.1f, f}, new float[]{.48f, 2.1f, f}, new float[]{.48f, 0, f}, 0, 0, -out, RoadsideArt.DOOR);
        // The porch.
        float px = 1.15f, pz = front - out * 1.15f;
        color = 0xdcd9d2;
        box(-px, 2.28f, Math.min(front, pz), px, 2.42f, Math.max(front, pz), RoadsideArt.PLAIN);
        for (int i = -1; i < 2; i += 2) box(i * (px - .1f) - .07f, 0, pz + out * .1f - .07f, i * (px - .1f) + .07f, 2.28f, pz + out * .1f + .07f, RoadsideArt.PLAIN);
        // The wall to the street with its gate.
        float w = front - out * 2.0f;
        color = shade(wall, .92f);
        for (int i = -1; i < 2; i += 2) {
            box(Math.min(i * .9f, i * (half + .8f)), 0, w - .07f, Math.max(i * .9f, i * (half + .8f)), .72f, w + .07f, RoadsideArt.WALL);
            box(i * .9f - .14f, 0, w - .14f, i * .9f + .14f, 1, w + .14f, RoadsideArt.WALL);
        }
        color = 0x4a4f57;
        box(-.76f, .12f, w - .02f, .76f, .84f, w + .02f, RoadsideArt.SHUTTER);
    }

    /** Two storeys with a flat roof, below it a steel door and a sign. */
    private void shop(Random r, int out) {
        float half = 2.3f + .5f * r.nextFloat(), deep = 2.4f + .5f * r.nextFloat(), high = 5.6f, front = -out * deep, f = front - out * .03f;
        int doors = r.nextInt(2) + 1, wall = WALLS[r.nextInt(WALLS.length)], sign = SIGNS[r.nextInt(SIGNS.length)];
        disc(.5f, .4f, half * 1.65f, deep * 1.6f, false, 1);
        color = wall;
        box(-half, 0, -deep, half, high, deep, RoadsideArt.WALL);
        color = shade(wall, .80f); // the roof lies behind a low rim
        box(-half - .05f, high - .45f, -deep - .05f, half + .05f, high, deep + .05f, RoadsideArt.PLAIN);
        color = 0x8d9095;
        quad(new float[]{-half + .15f, high + .004f, -deep + .15f}, new float[]{-half + .15f, high + .004f, deep - .15f}, new float[]{half - .15f, high + .004f, deep - .15f}, new float[]{half - .15f, high + .004f, -deep + .15f}, 0, 1, 0, RoadsideArt.WALL);
        color = 0xb4b8be;
        box(-half * .55f, high, deep * -.1f, -half * .55f + .9f, high + .75f, deep * -.1f + .9f, RoadsideArt.PLAIN); // the water tank
        for (int i = 0; i < doors; i++) {
            float m = doors == 1 ? 0 : (i - .5f) * half, w = doors == 1 ? half * .8f : half * .44f;
            color = 0xc9ced4;
            quad(new float[]{m - w, 0, f}, new float[]{m - w, 2.3f, f}, new float[]{m + w, 2.3f, f}, new float[]{m + w, 0, f}, 0, 0, -out, RoadsideArt.SHUTTER);
        }
        color = shade(wall, .75f);
        float o = front - out * 1.05f;
        box(-half, 2.42f, Math.min(front, o), half, 2.52f, Math.max(front, o), RoadsideArt.PLAIN);
        color = sign;
        glow = r.nextInt(2) * 60;
        float s = front - out * .12f;
        box(-half * .86f, 2.66f, Math.min(front, s), half * .86f, 3.30f, Math.max(front, s), RoadsideArt.PLAIN);
        glow = 0;
        for (int i = -1; i < 2; i++) window(r, i * half * .60f, 3.55f, .52f, 1.2f, f, out);
        for (int i = -1; i < 2; i += 2) window(r, i * deep * .42f, 3.55f, .5f, 1.15f, -half - .025f, 0);
    }

    /** The grass and the kerb go along with every bend, so each of their points has its own place at the road. */
    private void ground(Random r) {
        float[] at = {5.92f, 7.4f, 9.2f, 11.4f, 13.6f, 16.5f}, seen = {1, 1, .95f, .8f, .5f, 0}, edge = {5.66f, 5.70f, 5.92f}, high = {0, .13f, .14f};
        int[] kerb = {0x9a9b98, 0xb4b4b0, 0xb4b4b0};
        int steps = CELLS * 2;
        float[] tone = new float[steps * at.length];
        for (int i = 0; i < tone.length; i++) tone[i] = .86f + .28f * r.nextFloat();
        for (int out = -1; out < 2; out += 2) for (int i = 0; i < steps; i++) {
            float x0 = i * LENGTH / steps, x1 = (i + 1) * LENGTH / steps;
            kind = GRASS;
            for (int k = 0; k < at.length - 1; k++) {
                int from = count;
                for (int e = 0; e < 4; e++) {
                    int n = k + e / 2;
                    x = e % 2 == 0 ? x0 : x1;
                    z = out * at[n];
                    color = shade(0x7b8861, tone[(i + e % 2) % steps * at.length + n] * (n == 0 ? .82f : 1));
                    cover = Math.round(255 * seen[n]);
                    point(0, 0, 0, 0, 1, 0, 0, 0);
                }
                x = x0;
                face(from, from + 1, from + 2);
                face(from + 1, from + 3, from + 2);
            }
            cover = 255;
            kind = SOLID;
            for (int k = 0; k < 4; k++) {
                int from = count, half = k / 2;
                for (int e = 0; e < 4; e++) {
                    x = (e % 2 == 0 ? x0 : x1) * .5f + (half == 0 ? x0 : x1) * .5f;
                    z = out * edge[k % 2 + e / 2];
                    color = shade(kerb[k % 2], half == 0 ? 1.34f : .26f);
                    point(0, high[k % 2 + e / 2], 0, 0, k % 2 == 0 ? .25f : 1, k % 2 == 0 ? -out : 0, u(RoadsideArt.WALL, e % 2), v(RoadsideArt.WALL, .25f + .5f * (e / 2)));
                }
                x = half == 0 ? x0 : (x0 + x1) / 2;
                face(from, from + 1, from + 2);
                face(from + 1, from + 3, from + 2);
            }
        }
    }

    private void plant() {
        for (int i = 0; i < KINDS; i++) faces.add(new ArrayList<>());
        Random r = new Random(11);
        for (int out = -1; out < 2; out += 2) for (int i = 0; i < 5; i++) lamps.add(new float[]{8 + i * 30 + (out > 0 ? 15 : 0), out * 4.65f});
        ground(r);
        for (int out = -1; out < 2; out += 2) {
            for (int i = 0; i < 5; i++) lamp(8 + i * 30 + (out > 0 ? 15 : 0), out);
            if (much == 0) continue;
            float wide = much == 1 ? 1.9f : 1; // fewer of all
            for (float at = 2 + r.nextFloat() * 3; at < LENGTH - 2; at += wide * (6.8f + 5 * r.nextFloat())) tree(r, at, out * (8.0f + 1.2f * r.nextFloat()));
            for (float at = 4 + r.nextFloat() * 3; at < LENGTH - 2; at += wide * (5 + 9 * r.nextFloat())) bush(r, at, out * (6.85f + .4f * r.nextFloat()));
            for (float at = 6 + r.nextFloat() * 4; at < LENGTH - 5; at += wide * (11 + 6 * r.nextFloat())) house(r, at, out, 14.6f + 1.2f * r.nextFloat());
            if (much > 1) for (float at = 3; at < LENGTH - 2; at += 10 + 8 * r.nextFloat()) tree(r, at, out * (20f + 3 * r.nextFloat()));
        }
    }

    private static int picture(ByteBuffer rgba, int size, int wrap) {
        int[] t = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, size, size, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, rgba);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap);
        return t[0];
    }

    /** Working it all out takes a while on the head unit, so that happens beside everything else; until then there is only the road. */
    void create() {
        for (int i = 0; i < KINDS; i++) program[i] = CarScene.program("#version 300 es\n#define KIND " + i + "\n" + VS, "#version 300 es\n#define KIND " + i + "\n" + FS);
        maker = new Thread(this::make, "roadside");
        maker.setPriority(Thread.NORM_PRIORITY - 1);
        maker.start();
    }

    private void make() {
        long began = System.nanoTime();
        thingsArt = RoadsideArt.things();
        lawnArt = RoadsideArt.lawn();
        points = ByteBuffer.allocateDirect(60_000 * STRIDE).order(ByteOrder.nativeOrder());
        plant();
        int sum = 0;
        for (List<int[]> f : faces) sum += f.size();
        all = ByteBuffer.allocateDirect(sum * 12).order(ByteOrder.nativeOrder()).asIntBuffer();
        for (int i = 0; i < KINDS; i++) sort(faces.get(i), all, first[i]);
        faces.clear();
        took = (System.nanoTime() - began) / 1_000_000;
        made = true;
        if (ready != null) ready.run();
    }

    /** For the tests, which want to see it in the first picture. */
    void await() throws InterruptedException { maker.join(); }

    /** The picture of the grass; 0, which is black, until it is there. */
    int lawn() { return lawn; }

    /** Hands it to the graphics chip as soon as it is made; true the one time that happens. */
    boolean arrives() {
        if (!made || vao != 0) return false;
        things = picture(thingsArt, RoadsideArt.SIZE, GLES30.GL_CLAMP_TO_EDGE);
        lawn = picture(lawnArt, RoadsideArt.LAWN, GLES30.GL_REPEAT);
        int[] v = new int[1], b = new int[2];
        GLES30.glGenVertexArrays(1, v, 0);
        GLES30.glGenBuffers(2, b, 0);
        vao = v[0];
        GLES30.glBindVertexArray(vao);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[0]);
        points.rewind();
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, count * STRIDE, points, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, b[1]);
        all.rewind();
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, all.capacity() * 4, all, GLES30.GL_STATIC_DRAW);
        for (int i = 0; i < 5; i++) GLES30.glEnableVertexAttribArray(i);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, STRIDE, 0);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, STRIDE, 8);
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_BYTE, true, STRIDE, 20);
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_UNSIGNED_BYTE, true, STRIDE, 24);
        GLES30.glVertexAttribPointer(4, 2, GLES30.GL_UNSIGNED_SHORT, true, STRIDE, 28);
        GLES30.glBindVertexArray(0);
        points = thingsArt = lawnArt = null;
        all = null;
        return true;
    }

    /** Along the road, so that only the part in view has to be drawn. */
    private static void sort(List<int[]> faces, java.nio.IntBuffer to, int[] first) {
        for (int cell = 0; cell < CELLS; cell++) {
            first[cell] = to.position();
            for (int[] f : faces) if (f[0] == cell) to.put(f, 1, 3);
        }
        first[CELLS] = to.position();
    }

    // ---- every picture

    /** ground: what lies flat, with blending on and writing no depth; otherwise all that stands on it. x, w, h: the car's panel. */
    void draw(CarScene.Frame f, RoadScene road, float[] camera, int x, int w, int h, boolean ground) {
        if (vao == 0) return;
        GLES30.glBindVertexArray(vao);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        if (ground) {
            draw(GRASS, f, road, camera, x, w, h);
            draw(FLAT, f, road, camera, x, w, h);
            return;
        }
        draw(SOLID, f, road, camera, x, w, h);
        // How much of a pixel the leaves cover is told by its samples; the picture itself stays opaque.
        GLES30.glEnable(GLES30.GL_SAMPLE_ALPHA_TO_COVERAGE);
        GLES30.glColorMask(true, true, true, false);
        draw(LEAVES, f, road, camera, x, w, h);
        GLES30.glColorMask(true, true, true, true);
        GLES30.glDisable(GLES30.GL_SAMPLE_ALPHA_TO_COVERAGE);
    }

    private void draw(int kind, CarScene.Frame f, RoadScene road, float[] camera, int x, int w, int h) {
        int p = program[kind];
        float at = f.road % LENGTH;
        if (at < 0) at += LENGTH;
        GLES30.glUseProgram(p);
        CarScene.backdrop(p, x, w, h);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, kind == GRASS ? lawn : things);
        GLES30.glUniform1i(CarScene.at(p, "uTex"), 0);
        CarScene.set(p, "uCamera", camera);
        CarScene.set(p, "uNight", f.night);
        road.way(p);
        CarScene.set(p, "uToll", f.lay.at(10, Lay.GUARD));
        CarScene.set(p, "uRise", Mat.smooth(Mat.clamp(f.drive * 2 - 1, 0, 1)));
        CarScene.set(p, "uHead", Math.min(f.head, 1.6f));
        calm(p, f);
        int[] first = this.first[kind];
        for (int lap = -1; lap < 2; lap++) {
            int from = Math.max(0, (int) Math.floor((at - BEHIND - lap * LENGTH) / CELL)), to = Math.min(CELLS, (int) Math.ceil((at + AHEAD - lap * LENGTH) / CELL));
            if (from >= to) continue;
            CarScene.set(p, "uShift", lap * LENGTH - at);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, first[to] - first[from], GLES30.GL_UNSIGNED_INT, first[from] * 4);
        }
    }

    /** Where it has to be quiet, see CALM. */
    static void calm(int p, CarScene.Frame f) {
        // The small map in the corner, as MapPane draws it; heights are counted from below here.
        GLES30.glUniform4f(CarScene.at(p, "uMap"), 0, f.height, 1 / (Stage.CORNER * f.scale), 1 - Mat.clamp(f.mapped * 7, 0, 1));
    }

    /** Triangles in one picture at most, for the test. */
    int most() {
        int most = 0, n = (int) (BEHIND + AHEAD) / CELL + 1;
        for (int i = 0; i < CELLS; i++) {
            int sum = 0;
            for (int[] f : first) for (int k = i; k < i + n; k++) sum += f[k % CELLS + 1] - f[k % CELLS];
            most = Math.max(most, sum / 3);
        }
        return most;
    }
}
