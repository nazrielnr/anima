package id.anima;

import android.opengl.GLES30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * The other streets around the driving car, as Lay has them: those that cross the road, go beside it, lead over it on pillars or pass
 * below its bridge, ramps once they have left it, railways and rivers. They are made anew for each picture, in two draw calls.
 */
final class Streets {
    /** Numbers of a corner: ahead, to the right, up; across and along its street; what it is, how clearly it is seen; half the width, lanes, how it is painted. */
    private static final int EACH = 10, MOST = 9000;
    private static final float ROAD = 0, WALL = 1, SHADE = 2, RAIL = 3, WATER = 4;
    /** Metres that a deck is thick, that its parapet is high, and between two pillars in places of the street. */
    private static final float THICK = 1.05f, PARAPET = .85f;
    private static final int PILLARS = 6;

    private static final String VS = "#version 300 es\nprecision highp float;\n" + RoadScene.WAY
            + "layout(location=0) in vec3 aAt; layout(location=1) in vec4 aIs; layout(location=2) in vec3 aRoad;\n"
            + "uniform mat4 uCamera; uniform float uRise, uNight, uHead; uniform vec3 uEye; out vec4 vAt, vRoad; out vec3 vRim; out float vLight;\n"
            + "void main() {\n"
            + "  int i; float x = aAt.x, t = find(x, i), side = aAt.y, bend = mix(uLine[i].z, uLine[i + 1].z, t); vec4 q = way(i, t);\n"
            + "  float seen = uRise * aIs.w * smoothstep(-13., -8., x);\n"
            + "  if (side * -bend > .8) { side = -.8 / bend; seen = 0.; }\n"
            + "  q.xy += max(x - uFirst - " + Lay.STEP * (Lay.N - 1) + ", 0.) * vec2(q.z, -q.w);\n" // past what is known of the road it goes straight on
            + "  vec3 p = vec3(q.x + q.w * side, aAt.z, q.y + q.z * side);\n  gl_Position = uCamera * vec4(p, 1.);\n"
            + "  float lamps = uHead * exp(-max(x - 4., 0.) * .05) * smoothstep(1., 6., x) * exp(-side * side * .012);\n"
            + "  vAt = vec4(aIs.xy, side, seen); vRoad = vec4(aRoad, aIs.z); vRim = vec3(mix(whole(i), whole(i + 1), t), abs(aAt.z - .05) < .9 ? 1. : 0.);\n"
            // A river lies lower than the land. It is painted on the land all the same: this is how far to the side one looks to its bottom there.
            + "  if (aIs.z > 3.5) {\n    vec2 to = p.xz - uEye.xz, across = vec2(q.z * aRoad.y + q.w * aRoad.z, q.z * aRoad.z - q.w * aRoad.y); float down = max(uEye.y - p.y, .5);\n"
            + "    vRoad.yz = vec2(dot(to, across) / down, down / length(vec3(to, down)));\n  }\n"
            + "  vLight = mix(1.16 * aIs.x, .29 * aIs.x + lamps * .22, uNight);\n"
            + "}\n";
    private static final String FS = "#version 300 es\nprecision mediump float;\nin highp vec4 vAt; in highp vec4 vRoad; in highp vec3 vRim; in float vLight; out vec4 o; uniform highp float uNight; uniform float uHigh;\n" + CarScene.BACKDROP + Roadside.CALM
            + "float line(highp float off, highp float e) { return 1. - smoothstep(.062 - e, .062 + e, abs(off)); }\n"
            + "void main() {\n"
            + "  float seen = vAt.w * calm();\n"
            + "  if (vRoad.w > 1.5 && vRoad.w < 2.5) { float d = 1. - abs(vAt.x); o = vec4(0., 0., 0., vAt.w * calm() * mix(.26, .34, uNight) * smoothstep(0., .25, d)); return; }\n"
            + "  bool within = vRim.z > .5 && vAt.z > vRim.x && vAt.z < vRim.y;\n"
            + "  if (within && (vRoad.w < 2.5 || vRoad.w > 3.5)) discard;\n" // there is the road itself; only rails lie in it
            + "  vec3 back = backdrop(gl_FragCoord.xy), c;\n"
            + "  if (vRoad.w > 3.5) {\n"
            + "    highp float u = vAt.x, inner = vRoad.x - .38, e = fwidth(u) + .01, v = vAt.y; float low = min(1.3, inner * .22), at = u + clamp(vRoad.y * low, -inner * .7, inner * .7);\n"
            + "    float wall = abs(at) - inner, far = smoothstep(.5, 2.5, fwidth(v)), wave = (sin(v * 1.9 + sin(u * 1.1 + v * .3) * 1.8) * sin(u * 2.3 - v * .7) + .6 * sin(v * .6 - u * .9)) * (1. - far), mirror = pow(1. - vRoad.z, 3.);\n"
            + "    c = mix(mix(vec3(.40, .56, .62), vec3(.035, .085, .125), uNight), mix(vec3(.80, .88, .93), vec3(.10, .15, .21), uNight), clamp(mirror * .75 + wave * .10, 0., 1.));\n"
            + "    c *= 1. - .30 * smoothstep(-1.1, 0., wall);\n" // in the shade of its bank
            + "    vec3 stone = mix(vec3(.60, .60, .57), vec3(.15, .165, .20), uNight);\n"
            + "    c = mix(c, stone * mix(.92, .62, clamp(wall / max(low * abs(vRoad.y), .05), 0., 1.)), smoothstep(-e, e, wall));\n"
            + "    c = mix(c, stone * 1.22, smoothstep(-e, e, abs(u) - inner));\n"
            + "  } else if (vRoad.w > 2.5) {\n"
            + "    highp float u = abs(vAt.x), v = vAt.y, e = fwidth(u), ev = fwidth(v), at = abs(mod(v, .62) - .31), grain = fract(sin(dot(floor(vec2(vAt.x, v) * 7.), vec2(12.9898, 78.233))) * 43758.5453);\n"
            + "    float steel = 1. - smoothstep(.055 - e * .5, .055 + e, abs(u - .54)); vec3 shine = mix(vec3(.36, .38, .41), vec3(.50, .55, .63), uNight);\n"
            + "    steel *= clamp(.11 / max(e, .11) + .25, 0., 1.);\n"
            + "    if (within) { if (u > 1.25) discard; c = mix(back * mix(.90, 1., uNight) + .02 * uNight, shine, steel); }\n"
            + "    else {\n"
            + "      if (u > vRoad.x - .1 - .35 * grain && vRim.z > .5) discard;\n" // the stones end anywhere
            + "      c = mix(vec3(.56, .53, .49), vec3(.105, .108, .118), uNight) * (1. + (grain - .5) * .34 * (1. - smoothstep(.06, .3, ev)));\n"
            + "      float beam = mix(1. - smoothstep(.12 - ev * .5, .12 + ev * .5, at), .39, smoothstep(.2, .6, ev)) * (1. - smoothstep(1.0 - e, 1.0 + e, u));\n"
            + "      c = mix(mix(c, mix(vec3(.74, .73, .70), vec3(.21, .22, .24), uNight), beam), shine, steel);\n"
            + "    }\n"
            + "  } else if (vRoad.w > .5) c = mix(vec3(.70, .70, .68), vec3(.70, .78, .92), uNight) * vLight;\n"
            + "  else {\n"
            + "    highp float u = vAt.x, half0 = vRoad.x, e = fwidth(u), ev = fwidth(vAt.y), at = mod(vAt.y, 7.5), lanes = vRoad.y, g = u + lanes * 1.75, k = floor(g / 3.5 + .5);\n"
            + "    float dash = mix(smoothstep(0., ev, at) * (1. - smoothstep(3.2, 3.2 + ev, at)), .43, smoothstep(2., 6., ev)), paint = vRoad.z;\n"
            // Its lines lead up to the edge of the road, which stops there, see RoadScene.open.
            + "    float meet = vRim.z > .5 ? smoothstep(.0, .3, max(vRim.x - vAt.z, vAt.z - vRim.y)) : 1.;\n"
            + "    float m = line(abs(u) - half0 + .28, e) * step(.5, paint);\n"
            + "    m = max(m, line(g - k * 3.5, e) * step(.5, k) * step(k, lanes - .5) * dash * step(.8, paint));\n"
            + "    c = mix(back + mix(vec3(-.043, -.041, -.038), vec3(.022, .025, .030), uNight), mix(vec3(.61, .63, .66), vec3(.42, .44, .47), uNight), m * meet);\n"
            + "  }\n"
            + "  if (seen < .004) discard;\n  o = uHigh > .5 ? vec4(c, seen) : vec4(mix(back, c, seen), 1.);\n"
            + "}\n";

    private int program, vao, points, order;
    private final float[] corner = new float[MOST * EACH];
    private final short[] face = new short[MOST * 2];
    private final FloatBuffer cornerOut = ByteBuffer.allocateDirect(corner.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final ShortBuffer faceOut = ByteBuffer.allocateDirect(face.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
    /** Those of the decks high above and of what only just appears, which are drawn after all that stands behind them: first the ones that lead over the road, then the ones along it, which fade. */
    private final short[][] tall = {new short[MOST], new short[MOST]};
    private final int[] talls = new int[2];
    private int corners, faces, solid, flat, deck;
    private boolean high;
    /** Of the street being made. */
    private float half, lanes, paint, kind;

    void create() {
        program = CarScene.program(VS, FS);
        int[] v = new int[1], b = new int[2];
        GLES30.glGenVertexArrays(1, v, 0);
        GLES30.glGenBuffers(2, b, 0);
        vao = v[0];
        points = b[0];
        order = b[1];
        GLES30.glBindVertexArray(vao);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, points);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, order);
        for (int i = 0; i < 3; i++) GLES30.glEnableVertexAttribArray(i);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, EACH * 4, 0);
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, EACH * 4, 12);
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, EACH * 4, 28);
        GLES30.glBindVertexArray(0);
    }

    // ---- making them

    private int corner(float x, float z, float y, float u, float v, float kind, float seen) {
        int o = corners * EACH;
        corner[o] = x;
        corner[o + 1] = z;
        corner[o + 2] = y;
        corner[o + 3] = u;
        corner[o + 4] = v;
        corner[o + 5] = kind;
        corner[o + 6] = seen;
        corner[o + 7] = half;
        corner[o + 8] = lanes;
        corner[o + 9] = paint;
        return corners++;
    }

    /** Between two corners of the last place and the same two of this one. */
    private void face(int a, int b, int c, int d) {
        short[] to = high ? tall[deck] : face;
        int o = high ? talls[deck] : faces;
        to[o] = (short) a;
        to[o + 1] = (short) b;
        to[o + 2] = (short) c;
        to[o + 3] = (short) b;
        to[o + 4] = (short) d;
        to[o + 5] = (short) c;
        if (high) talls[deck] += 6;
        else faces += 6;
    }

    private boolean full(int more) { return corners + more > MOST || faces + talls[0] + talls[1] + more * 3 > face.length || talls[deck] + more * 3 > MOST; }

    private static final int H = Lay.Strip.HEAD, E = Lay.Strip.EACH;
    /** Of a place: ahead, and at the left and the right edge of the street. */
    private final float[] side = new float[4];

    private void sides(float[] s, int at, int n, int i, RoadScene road) {
        int o = at + i * E, a = at + Math.max(0, i - 1) * E, b = at + Math.min(n - 1, i + 1) * E;
        float dx = s[b] - s[a], dz = s[b + 1] - s[a + 1], l = Math.max(.01f, (float) Math.hypot(dx, dz));
        dx *= half / l;
        dz *= half / l;
        side[0] = s[o] + dz;
        side[1] = s[o + 1] - dx;
        side[2] = s[o] - dz;
        side[3] = s[o + 1] + dx;
    }

    private void make(Lay l, RoadScene road) {
        corners = faces = talls[0] = talls[1] = 0;
        float[] s = l.street;
        for (int pass = 0; pass < 2; pass++) {
            for (int head = 0; head < l.streets; ) {
                int n = (int) s[head], at = head + H;
                half = s[head + 1];
                lanes = s[head + 2];
                int size = (int) s[head + 3];
                paint = size == Route.Way.SMALL ? 0 : lanes == 1 ? .6f : 1;
                kind = size == Route.Way.WATER ? WATER : size == Route.Way.RAIL ? RAIL : ROAD;
                float along = s[head + 5], step = s[head + 6];
                deck = Math.abs(s[at + (n - 1) * E] - s[at]) > 1.2f * Math.abs(s[at + (n - 1) * E + 1] - s[at + 1]) ? 1 : 0;
                if (pass == 0) street(l, road, s, at, n, along, step);
                else shade(l, road, s, at, n);
                head = at + n * E;
            }
            if (pass > 0) break;
            high = false;
            solid = faces;
        }
    }

    /**
     * How it fades into the distance. What leads over the road is seen from afar. One that goes along beside it would end there in mid-air,
     * as so many metres are only a few pixels: it fades from close by, evenly on the screen.
     */
    private static float far(Lay l, float[] s, int at, int n, int i, float up) {
        float x = s[at + i * E], low = 1 - Mat.smooth(Mat.clamp((x - 41) / 17, 0, 1)), above = Mat.clamp((up - 1.2f) / 1.5f, 0, 1);
        if (above <= 0 || x < NEAR) return low;
        int a = at + Math.max(0, i - 1) * E, b = at + Math.min(n - 1, i + 1) * E;
        float dx = s[b] - s[a], dz = s[b + 1] - s[a + 1], along = Mat.smooth(Mat.clamp((Math.abs(dx) / Math.max(.01f, (float) Math.hypot(dx, dz)) - .76f) / .22f, 0, 1));
        float over = 1 - Mat.smooth(Mat.clamp((x / l.sight - .78f) / .22f, 0, 1)), beside = Mat.smooth(Mat.clamp((1 / (x + BACK) - 1 / (l.sight + BACK)) / (1 / (NEAR + BACK) - 1 / (l.sight + BACK)), 0, 1));
        return Mat.lerp(low, Mat.lerp(over, beside, along), above);
    }

    /** Metres from which on a deck beside the road begins to fade, that the camera is behind the car, and above the land from which on a deck is one. */
    private static final float NEAR = 7, BACK = 10, HIGH = 2.2f;

    private void street(Lay l, RoadScene road, float[] s, int at, int n, float along, float step) {
        int was = -1, raised = -1;
        int first = Math.round(along / step);
        for (int i = 0; i < n; i++) {
            if (full(40)) return;
            int o = at + i * E;
            float land = -l.at(s[o], Lay.SINK), y = s[o + 2], up = y - land, seen = s[o + 3] * far(l, s, at, n, i, up);
            // What only just appears is mixed with what lies below it, not with the far background: that would be a dark band on the land.
            high = up > HIGH || s[o + 3] < .98f || i > 0 && s[o - E + 3] < .98f;
            if (seen <= 0 && (i == 0 || s[o - E + 3] <= 0) && (i == n - 1 || s[o + E + 3] <= 0)) {
                was = raised = -1;
                continue;
            }
            if (Math.abs(up) < .3f) y = Math.max(y, land);
            sides(s, at, n, i, road);
            if (kind == WATER) {
                y = land;
                up = 0;
                lanes = (side[2] - side[0]) / (2 * half);
                paint = (side[3] - side[1]) / (2 * half);
            }
            // Where a street leads over a river or a railway it lies on top.
            y += kind == WATER ? .015f : kind == RAIL ? .035f : .06f;
            float x0 = side[0], z0 = side[1], x1 = side[2], z1 = side[3], v = along + i * step;
            int c = corner(x0, z0, y, -half, v, kind, seen);
            corner(x1, z1, y, half, v, kind, seen);
            if (was >= 0) face(was, was + 1, c, c + 1);
            was = c;
            if (up < .25f) {
                raised = -1;
                continue;
            }
            // Low it stands on the ground, higher on pillars.
            float top = y + PARAPET * Mat.clamp((up - .5f) / .8f, 0, 1), low = Mat.lerp(land, y - THICK, Mat.smooth(Mat.clamp((up - 2.2f) / .5f, 0, 1)));
            c = corner(x0, z0, low, .62f, v, WALL, seen);
            corner(x0, z0, top, .74f, v, WALL, seen);
            corner(x1, z1, low, .74f, v, WALL, seen);
            corner(x1, z1, top, .86f, v, WALL, seen);
            // The top of the parapets, a hand wide, and the deck seen from below.
            float in = .32f / half / 2;
            corner(x0, z0, top, 1, v, WALL, seen);
            corner(Mat.lerp(x0, x1, in), Mat.lerp(z0, z1, in), top, 1, v, WALL, seen);
            corner(x1, z1, top, 1, v, WALL, seen);
            corner(Mat.lerp(x1, x0, in), Mat.lerp(z1, z0, in), top, 1, v, WALL, seen);
            corner(x0, z0, low, .40f, v, WALL, seen);
            corner(x1, z1, low, .40f, v, WALL, seen);
            if (raised >= 0) {
                for (int k = 0; k < 8; k += 2) face(raised + k, raised + k + 1, c + k, c + k + 1);
                if (up > 2.2f) face(raised + 8, raised + 9, c + 8, c + 9);
            }
            raised = c;
            if (up > 3.3f && seen > .3f && stands(l, road, s, at, n, i, first)) {
                float r = Math.min(.75f, half * .3f);
                for (int k = half > 5 ? -1 : 0; k < 2; k += 2) pillar(s[o] - k * half * .5f * (x0 - x1) / (2 * half), Mat.lerp(z0, z1, .5f + k * .25f), r, land, low + .1f, v, seen);
            }
        }
    }

    /** Whether there is a pillar at a place: every so often, and close to the road that it leads over, but never on a road. */
    private boolean stands(Lay l, RoadScene road, float[] s, int at, int n, int i, int first) {
        if (blocked(l, s, at, i)) return false;
        int k = Math.floorMod(first + i, PILLARS);
        boolean edge = i > 0 && blocked(l, s, at, i - 1) || i < n - 1 && blocked(l, s, at, i + 1);
        return edge || k == 0 && !(i > 1 && blocked(l, s, at, i - 2)) && !(i < n - 2 && blocked(l, s, at, i + 2));
    }

    private boolean blocked(Lay l, float[] s, int at, int i) {
        int o = at + i * E;
        float x = s[o], z = s[o + 1], y = s[o + 2];
        int row = Math.max(0, Math.min(Lay.N - 1, Math.round((x - l.x(0)) / Lay.STEP))) * Lay.F;
        if (y > 1 && z > Lay.left(l.v, row) - 1.6f && z < Lay.right(l.v, row) + 1.6f) return true;
        for (int head = 0; head < l.streets; head += H + (int) s[head] * E) {
            if (head + H == at) continue;
            float wide = s[head + 1] + 1.2f;
            for (int k = 0; k < (int) s[head]; k++) {
                int q = head + H + k * E;
                if (s[q + 3] > 0 && s[q + 2] < y - 2.5f && Math.abs(s[q] - x) < wide + 2 && Math.abs(s[q + 1] - z) < wide + 2 && Math.hypot(s[q] - x, s[q + 1] - z) < wide + 1) return true;
            }
        }
        return false;
    }

    private void pillar(float x, float z, float r, float low, float top, float v, float seen) {
        if (full(16)) return;
        float[] at = {x - r, z - r, x + r, z - r, x + r, z + r, x - r, z + r};
        float[] light = {.62f, .55f, .70f, .78f};
        for (int k = 0; k < 4; k++) {
            int a = k * 2, b = (k + 1) % 4 * 2, c = corner(at[a], at[a + 1], low, light[k] * .8f, v, WALL, seen);
            corner(at[a], at[a + 1], top, light[k] * .6f, v, WALL, seen);
            corner(at[b], at[b + 1], low, light[k] * .8f, v, WALL, seen);
            corner(at[b], at[b + 1], top, light[k] * .6f, v, WALL, seen);
            face(c, c + 1, c + 2, c + 3);
        }
    }

    /** Its shadow on what lies below. */
    private void shade(Lay l, RoadScene road, float[] s, int at, int n) {
        int was = -1;
        for (int i = 0; i < n; i++) {
            int o = at + i * E;
            float land = -l.at(s[o], Lay.SINK), up = s[o + 2] - land;
            if (up < 1.5f || s[o + 3] <= 0 || full(4)) {
                was = -1;
                continue;
            }
            sides(s, at, n, i, road);
            float seen = s[o + 3] * far(l, s, at, n, i, 0) * Mat.clamp((up - 1.5f) / 2, 0, 1);
            int c = corner(side[0], side[1], land + .07f, -1, 0, SHADE, seen);
            corner(side[2], side[3], land + .07f, 1, 0, SHADE, seen);
            if (was >= 0) face(was, was + 1, c, c + 1);
            was = c;
        }
    }

    // ---- every picture

    /** Solid things with their depth. x, w, h: the car's panel. */
    void draw(CarScene.Frame f, RoadScene road, float[] camera, float[] eye, int x, int w, int h) {
        solid = faces = flat = 0;
        if (f.lay.streets == 0) return;
        make(f.lay, road);
        flat = faces;
        for (int k = 0; k < 2; k++) {
            System.arraycopy(tall[k], 0, face, faces, talls[k]);
            faces += talls[k];
        }
        if (faces == 0) return;
        GLES30.glBindVertexArray(vao);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, points);
        cornerOut.clear();
        cornerOut.put(corner, 0, corners * EACH).flip();
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, corners * EACH * 4, cornerOut, GLES30.GL_STREAM_DRAW);
        faceOut.clear();
        faceOut.put(face, 0, faces).flip();
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, faces * 2, faceOut, GLES30.GL_STREAM_DRAW);
        GLES30.glUseProgram(program);
        CarScene.backdrop(program, x, w, h);
        Roadside.calm(program, f);
        road.way(program);
        CarScene.set(program, "uCamera", camera);
        CarScene.set(program, "uNight", f.night);
        CarScene.set(program, "uEye", eye);
        CarScene.set(program, "uHigh", 0);
        CarScene.set(program, "uRise", Mat.smooth(Mat.clamp(f.drive * 2 - 1, 0, 1)));
        CarScene.set(program, "uHead", Math.min(f.head, 1.6f));
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, solid, GLES30.GL_UNSIGNED_SHORT, 0);
        GLES30.glBindVertexArray(0);
    }

    /** Their shadows, with blending on and writing no depth. */
    void shadows() {
        if (flat <= solid) return;
        GLES30.glUseProgram(program);
        GLES30.glBindVertexArray(vao);
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, flat - solid, GLES30.GL_UNSIGNED_SHORT, solid * 2);
        GLES30.glBindVertexArray(0);
    }

    /** The decks high above and what only just appears, with blending on: what stands behind shows through as far as they have faded. First only their depth, so that one does not see through to their other side. */
    void high() {
        if (faces <= flat) return;
        GLES30.glUseProgram(program);
        GLES30.glBindVertexArray(vao);
        CarScene.set(program, "uHigh", 1);
        for (int k = 0, from = flat; k < 2; from += talls[k++]) if (talls[k] > 0) {
            GLES30.glColorMask(false, false, false, false);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, talls[k], GLES30.GL_UNSIGNED_SHORT, from * 2);
            GLES30.glColorMask(true, true, true, true);
            GLES30.glDepthFunc(GLES30.GL_LEQUAL);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, talls[k], GLES30.GL_UNSIGNED_SHORT, from * 2);
            GLES30.glDepthFunc(GLES30.GL_LESS);
        }
        GLES30.glBindVertexArray(0);
    }

    /** Triangles of the last picture, for the test. */
    int triangles() { return faces / 3; }
}
