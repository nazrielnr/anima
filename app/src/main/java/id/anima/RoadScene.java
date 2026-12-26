package id.anima;

import android.opengl.GLES30;

/**
 * The road under the driving car as Lay knows it: its lanes with their lines, the other half behind its kerb, ramps, bridges with
 * their parapets and the walls of a tunnel. It bends as the front wheels point, further on as the map says.
 */
final class RoadScene {
    /** So many streets can come in at once. */
    private static final int OPEN = 6;
    private static final int N = Lay.N, PER = 3, ROWS = (N - 1) * PER + 1, PARTS = (N - 1) * 2;

    /** For every program that puts something at the road: x metres along it, then so many to the right. uLine: where its middle is, how it bends, and whether it has lamps. */
    static final String WAY = "uniform vec4 uLine[" + N + "], uOwn[" + N + "], uRamp[" + N + "], uMore[" + N + "]; uniform vec4 uDir[" + N + "]; uniform float uFirst; const int LOW = " + (N + 3) / 4 + "; uniform highp vec4 uBusy[" + (N + 3) / 4 * 2 + "];\n"
            + "float find(float x, out int i) { float s = clamp((x - uFirst) * .2, 0., " + (N - 1) + ". - .001); i = int(s); return s - float(i); }\n"
            // Whether another street lies there, see busy; from: 0 for any, or for those that are not on pillars.
            + "bool busy(int i, float side, int from) { int c = int(floor((side + 30.) * .4)); return c >= 0 && c < 24 && ((uint(uBusy[from + i / 4][i % 4]) >> uint(c)) & 1u) == 1u; }\n"
            // Where the middle of the lane is, and the cosine and sine of its direction.
            + "vec4 way(int i, float t) {\n"
            + "  float u = t * t, v = u * t, b = 3. * u - 2. * v; vec2 p = uDir[i].xy, q = uDir[i + 1].xy, d = normalize(mix(p, q, t)), e = vec2(1., -1.);\n"
            + "  return vec4((1. - b) * uLine[i].xy + b * uLine[i + 1].xy + 5. * ((v - 2. * u + t) * p + (v - u) * q) * e, d);\n"
            + "}\n"
            + "vec2 outer(int i) { return vec2(mix(uOwn[i].x, min(uOwn[i].x, uRamp[i].y), uDir[i].z), max(max(uOwn[i].y, uOwn[i].w), mix(uOwn[i].y, uRamp[i].w, uDir[i].w))); }\n"
            // The same, but only as far as the ramp hides all below it.
            + "vec2 whole(int i) { return vec2(uDir[i].z > .88 ? min(uOwn[i].x, uRamp[i].y) : uOwn[i].x, max(max(uOwn[i].y, uOwn[i].w), uDir[i].w > .88 ? uRamp[i].w : uOwn[i].y)); }\n";

    private static final String VS = "precision highp float;\ninvariant gl_Position;\n" + WAY
            + "uniform mat4 uCamera; uniform float uLane; out vec2 vP, vOpens, vSeen; out vec4 vOwn, vRamp; out vec3 vPart;\n"
            + "void main() {\n"
            + "  int row = gl_VertexID >> 1, i = min(row / " + PER + ", " + (N - 2) + "); float t = float(row - i * " + PER + ") / " + PER + "., x = uFirst + (float(i) + t) * 5., bend = mix(uLine[i].z, uLine[i + 1].z, t);\n"
            + "  vec2 to = mix(outer(i), outer(i + 1), t) + vec2(-1.5, 1.5); float side = (gl_VertexID & 1) == 0 ? to.x : to.y; vec4 q = way(i, t);\n"
            + "  if (side * -bend > .8) side = -.8 / bend;\n"
            + "  vP = vec2(x, side); vSeen = mix(uDir[i].zw, uDir[i + 1].zw, t); vOwn = mix(uOwn[i], uOwn[i + 1], t); vRamp = mix(uRamp[i], uRamp[i + 1], t);\n"
            // Whether the ramp leaves the road here or comes to it.
            + "  vec2 g0 = vec2(uOwn[i].x - uRamp[i].x, uRamp[i].z - uOwn[i].y), g1 = vec2(uOwn[i + 1].x - uRamp[i + 1].x, uRamp[i + 1].z - uOwn[i + 1].y); vOpens = clamp((g1 - g0) * 20. + .5, -1., 1.);\n"
            + "  vPart = vec3((1. - smoothstep(34., 56., x)) * smoothstep(-13., -6., x) * uLane, mix(uMore[i].xy, uMore[i + 1].xy, t));\n"
            + "  gl_Position = uCamera * vec4(q.x + q.w * side, 0., q.y + q.z * side, 1.);\n"
            + "}\n";
    /**
     * The surface covers much of the screen, so what a stretch of road does not have is not worked out there either. FAR: the other half,
     * RAMP: at one of its sides, OPENS: a street comes in. SHAPE: only where there is road, for what lies below a bridge.
     */
    private static final String FS = "precision mediump float;\n"
            + "in highp vec2 vP; in vec2 vOpens, vSeen; in highp vec4 vOwn, vRamp; in vec3 vPart; out vec4 o; uniform float uNight; uniform sampler2D uTex; uniform highp float uRoad; uniform highp vec4 uOpen[" + OPEN + "]; uniform int uOpens;\n" + CarScene.BACKDROP
            + "float soft(float t) { t = clamp(t, 0., 1.); return t * t * (3. - 2. * t); }\n"
            + "vec2 soft(vec2 t) { t = clamp(t, 0., 1.); return t * t * (3. - 2. * t); }\n"
            + "vec4 soft(vec4 t) { t = clamp(t, 0., 1.); return t * t * (3. - 2. * t); }\n"
            // How much of a pixel lies on a line so far away, and between two places; k: half of what a pixel measures, turned over.
            + "float line(float off, float k) { return 1. - soft(abs(off) * k + .5 - .062 * k); }\n"
            + "vec2 line(vec2 off, float k) { return 1. - soft(abs(off) * k + .5 - .062 * k); }\n"
            + "vec4 line(vec4 off, float k) { return 1. - soft(abs(off) * k + .5 - .062 * k); }\n"
            + "float in2(vec2 off, float k) { vec2 s = soft((off + .45) * k + .5); return s.x * s.y; }\n"
            + "void main() {\n"
            + "  highp float x = vP.x, z = vP.y, at = mod(x + uRoad, 7.5), L = vOwn.x, R = vOwn.y; float e = fwidth(x), ez = fwidth(z), k = .5 / ez;\n"
            + "  float road = in2(vec2(z - L, R - z), k); vec2 rim = vec2(L, R);\n"
            + "#if FAR\n"
            // What there is: the other half, whether something lies between, ramps, and whether they have left the road.
            + "  highp float A = vOwn.z, B = vOwn.w; float there = soft((B - A - .4) / .6), apart = soft((A - R - .3) / .4);\n"
            + "  road = max(road, in2(vec2(z - A, B - z), k) * there); rim.y = max(rim.y, B);\n"
            + "#endif\n"
            + "#if RAMP\n"
            // A ramp comes in below the street that it still is there, see Streets.
            + "  vec2 seen = soft(vSeen / .85), ramp = soft((vec2(L - vRamp.y, vRamp.w - R) - .2) / .4) * seen, away = soft((vec2(L - vRamp.x, vRamp.z - R) - .2) / .4) * seen;\n"
            + "  road = max(road, max(in2(vec2(z - vRamp.y, vRamp.x - z), k) * seen.x * step(.05, L - vRamp.y), in2(vec2(z - vRamp.z, vRamp.w - z), k) * seen.y * step(.05, vRamp.w - R)));\n"
            + "  rim = vec2(min(rim.x, vRamp.y), max(rim.y, vRamp.w));\n"
            // Between road and ramp chevrons, as long as there is no room for anything else; their tips point at who comes.
            + "  vec2 g = vec2(L - vRamp.x, vRamp.z - R), gore = soft((g - .25) / .35) * (1. - soft((g - " + Lay.GORE + ") * 10. + .5)) * vec2(in2(vec2(z - vRamp.x, L - z) - .45, k), in2(vec2(z - R, vRamp.z - z) - .45, k)) * seen;\n"
            + "  float paved = max(gore.x, gore.y);\n"
            + "#endif\n"
            + "  float shut = 1.;\n"
            + "#if OPENS\n"
            // Where another street comes in there is no line across it.
            + "  for (int n = 0; n < uOpens; n++) { highp vec4 p = uOpen[n]; float side = p.z < 0. ? step(z, rim.x + .15) : step(rim.y - .15, z); vec2 s = soft((vec2(x - p.x, p.y - x) + .3 + e) / (.6 + 2. * e)); shut *= 1. - p.w * side * s.x * s.y; }\n"
            + "#endif\n"
            + "  float inside = step(rim.x, z) * step(z, rim.y), all = max(road, 1. - shut);\n"
            + "#if RAMP\n"
            + "  all = max(all, paved);\n"
            + "#endif\n"
            + "  if (max(all, inside) <= 0.) discard;\n" // the land goes on there
            + "#if SHAPE\n"
            + "  o = vec4(0.);\n"
            + "#else\n"
            + "  float dash = soft(at / e) * (1. - soft((at - 3.2) / e));\n"
            + "  dash = mix(dash, .43, soft((e - 2.) * .25));\n"
            // Between the lanes, 3.5 m each.
            + "  highp float s = z < 0. ? -1. : 1., own = s * (1.75 + max(floor((abs(z) - 1.75) / 3.5 + .5), 0.) * 3.5);\n"
            + "  float m = line(z - own, k) * step(L + .7, own) * step(own, R - .7);\n"
            + "#if FAR\n"
            + "  highp float far = A + floor((z - A) / 3.5 + .5) * 3.5;\n"
            + "  m = max(m, line(z - far, k) * step(A + .7, far) * step(far, B - .7) * there);\n"
            + "#endif\n"
            // At the edges. In the middle of a road without a kerb two lines, or a broken one where only one lane leads each way.
            + "  vec2 rims = line(vec2(z - L, z - R), k), seams = vec2(1.);\n"
            + "#if RAMP\n"
            + "  seams = mix(vec2(1.), vec2(dash), ramp * (1. - away));\n"
            + "#endif\n"
            + "  float right = rims.y * seams.y;\n"
            + "#if FAR\n"
            + "  vec4 half0 = line(vec4(z - R - .16, z - R + .16, z - B, z - A), k); float two = step(5.25, R - L);\n"
            + "  right = mix(right, mix(rims.y * dash, max(half0.x, half0.y), two), there * (1. - apart));\n"
            + "  right = max(right, max(half0.z, half0.w * apart) * there);\n"
            + "#endif\n"
            + "  float edge = max(rims.x * seams.x, right);\n"
            + "#if RAMP\n"
            + "  vec4 more = line(vec4(z - vRamp.y, z - vRamp.w, z - vRamp.x, z - vRamp.z), k) * vec4(ramp, away); more.xy = max(more.xy, more.zw); edge = max(edge, max(more.x, more.y));\n"
            + "#endif\n"
            + "  edge *= shut;\n"
            + "#if RAMP\n"
            + "  highp float aside = z < 0. ? abs(z - (L + vRamp.x) * .5) * sign(vOpens.x) : abs(z - (R + vRamp.z) * .5) * sign(vOpens.y), bar = mod(x + uRoad - aside * 1.7, 2.5); float eh = e + ez;\n"
            + "  edge = max(edge, mix(soft(bar / eh) * (1. - soft((bar - .6) / eh)), .24, soft((eh - .7) / 1.3)) * paved);\n"
            + "#endif\n"
            + "  vec2 paint = soft((vec2(vPart.y) - vec2(.6, .1)) / .3);\n"
            + "  m = max(m * dash * paint.x, edge * paint.y) * vPart.x;\n"
            + "  float a = vPart.x * .85 * max(all, inside);\n"
            + "  a = m + a * (1. - m);\n"
            + "  vec3 back = backdrop(gl_FragCoord.xy), c = back + mix(vec3(-.050, -.048, -.045), vec3(.024, .027, .033), uNight);\n"
            // Beside the lanes, but within the road's edges: grass, or the shade below a bridge.
            + "#if FAR || RAMP || OPENS\n"
            + "  if (all < 1.) c = mix(mix(texture(uTex, vec2(x + uRoad, z) * .4).rgb * vec3(.48, .53, .38) * mix(vec3(1.72, 1.70, 1.64), vec3(.23, .26, .32), uNight), back * .8, soft((vPart.z - .1) / .7)), c, all);\n"
            + "#endif\n"
            + "  o = vec4(mix(c, mix(vec3(.61, .63, .66), vec3(.52, .54, .57), uNight), m / max(a, .001)), a);\n"
            + "#endif\n"
            + "}\n";

    /** What goes along the road and stands up from it: uBox has its two sides, how high it is, and how far down it goes. */
    private static final String WALL_VS = "#version 300 es\nprecision highp float;\n" + WAY
            + "uniform mat4 uCamera; uniform vec4 uBox[" + N + "]; uniform float uRise, uNight, uHead; uniform int uKind; uniform vec3 uInk; out vec4 vCol; out vec4 vX;\n"
            + "void main() {\n"
            + "  int q = gl_VertexID / 6, c = gl_VertexID % 6, part = q / 3, face = q % 3; float along = c == 1 || c == 4 || c == 5 ? 1. : 0., up = c == 2 || c == 3 || c == 5 ? 1. : 0.;\n"
            + "  float s = (float(part) + along) * .5; int i = min(int(s), " + (N - 2) + "); float t = s - float(i), x = uFirst + s * 5., bend = mix(uLine[i].z, uLine[i + 1].z, t); vec4 b = mix(uBox[i], uBox[i + 1], t), w = way(i, t);\n"
            + "  float seen = uRise * (1. - smoothstep(38., 57., x)) * smoothstep(-13., -9., x), side = face == 0 ? b.x : face == 2 ? b.y : mix(b.x, b.y, up), high = b.z * smoothstep(0., .4, seen);\n"
            + "  float y = face == 1 ? high : mix(-b.w, high, up);\n"
            // Concrete between the two halves is wider at its foot.
            + "  if (uKind == 2 && face != 1) side += (face == 0 ? -.13 : .13) * (1. - up);\n"
            + "  if (side * -bend > .8) side = -.8 / bend;\n"
            + "  gl_Position = max(uBox[i].z, uBox[i + 1].z) < .02 || b.y - b.x < .02 ? vec4(2., 2., 2., 1.) : uCamera * vec4(w.x + w.w * side, y, w.y + w.z * side, 1.);\n"
            + "  float lit = face == 1 ? 1. : face == 0 ? .66 : .80, lamps = uHead * exp(-max(x - 4., 0.) * .05) * smoothstep(1., 6., x) * (face == 1 ? .3 : .7);\n"
            + "  vCol = vec4(uInk * mix(vec3(1.18, 1.18, 1.16) * lit, vec3(.25, .285, .35) * lit + lamps * vec3(.34, .32, .28), uNight), seen); vX = vec4(x, face == 1 ? 1. : up, lamps * uNight, x);\n"
            + "}\n";
    private static final String WALL_FS = "#version 300 es\nprecision mediump float;\nin vec4 vCol; in highp vec4 vX; out vec4 o; uniform highp float uRoad; uniform highp int uKind;\n" + CarScene.BACKDROP + Roadside.CALM
            + "void main() {\n"
            + "  highp float along = vX.x + uRoad, at = abs(mod(along, 3.) - 1.5), e = fwidth(vX.x) + .02, up = vX.y; vec3 c = vCol.rgb;\n"
            + "  if (uKind == 3) {\n"
            // A beam of steel with two waves on posts two metres apart; every other one carries a reflector.
            + "    highp float post = abs(mod(along, 2.) - 1.), eye = abs(mod(along, 4.) - 1.), wave = (up - .52) / .48;\n"
            + "    if (wave < 0.) { if (post > max(.07, e * .5)) discard; c *= .62; }\n"
            + "    else {\n"
            + "      float bow = .5 - .5 * cos(wave * 12.566);\n"
            + "      c *= mix(.62, 1.34, bow) * (1. - .30 * (1. - smoothstep(.05, .05 + e, post)) * step(abs(wave - .5), .16));\n"
            + "      c = mix(c, vec3(1., .47, .10) * (.62 + 2.2 * vX.z), (1. - smoothstep(.06, .06 + e, eye)) * step(abs(wave - .5), .15) * clamp(.12 / e, 0., 1.));\n"
            + "    }\n"
            + "  } else {\n" // it is made of pieces
            + "    c *= 1. - .35 * (1. - smoothstep(0., e, at)) * .06 / max(e, .06);\n"
            // Painted black and white by turns: the kerb all over, the concrete along its upper half.
            + "    highp float turn = uKind == 1 ? 1.25 : 1.5, half0 = abs(mod(along, 2. * turn) - turn) - turn * .5;\n"
            + "    float white = smoothstep(-e * .5, e * .5, half0), far = 1. - smoothstep(turn * .35, turn * 1.2, e);\n"
            + "    float paint = uKind == 1 ? 1. : uKind == 2 ? smoothstep(.50, .53, up) : 0.;\n"
            + "    c *= mix(1., mix(.80, mix(.20, 1.40, white), far), paint);\n"
            + "  }\n"
            + "  o = vec4(mix(backdrop(gl_FragCoord.xy), c, vCol.a * calm()), 1.);\n"
            + "}\n";

    /** The programs for the surface, by what the stretch has. */
    private static final int FAR = 1, OPENS = 2, RAMP = 4;
    private final int[] road = new int[8];
    private int shape, wall;

    void create() {
        for (int i = 0; i < road.length; i++) if (surface(i) == i) road[i] = CarScene.program(VS, FS, "FAR " + (i & FAR), "OPENS " + (i & OPENS) / OPENS, "RAMP " + (i & RAMP) / RAMP, "SHAPE 0");
        shape = CarScene.program(VS, FS, "FAR 1", "OPENS 1", "RAMP 1", "SHAPE 1");
        wall = CarScene.program(WALL_VS, WALL_FS);
    }

    /** The one program that is good enough: with a ramp, which is seldom, the one that can do all. */
    private static int surface(int has) { return (has & RAMP) != 0 ? FAR | OPENS | RAMP : has; }

    /** What there is between place i and the next. */
    private int has(int i) {
        int q = 4 * i, r = q + 4, has = 0;
        float ramps = Math.max(Math.max(own[q] - ramp[q + 1], own[r] - ramp[r + 1]), Math.max(ramp[q + 3] - own[q + 1], ramp[r + 3] - own[r + 1]));
        if (ramps > .04f) has |= RAMP;
        if (Math.max(own[q + 3] - own[q + 1], own[r + 3] - own[r + 1]) > .001f || Math.max(own[q + 3] - own[q + 2], own[r + 3] - own[r + 2]) > .39f) has |= FAR;
        float from = first + i * Lay.STEP - 4, to = from + Lay.STEP + 8; // softly at both ends, and more so where a pixel is long
        for (int k = 0; k < opens; k++) if (open[4 * k + 3] > 0 && open[4 * k] < to && open[4 * k + 1] > from) has |= OPENS;
        return surface(has);
    }

    // ---- the places of this picture, for all that stands at the road

    private final float[] line = new float[N * 4], dir = new float[N * 4], own = new float[N * 4], ramp = new float[N * 4], more = new float[N * 4], box = new float[N * 4], busy = new float[LOW * 2];
    private static final int LOW = (N + 3) / 4 * 4;
    private float first, deep;

    void lay(CarScene.Frame f) {
        Lay l = f.lay;
        l.bend(Country.now.left ? f.bend : -f.bend);
        first = l.x(0);
        deep = 0;
        for (int i = 0; i < N; i++) {
            int o = i * Lay.F, q = i * 4;
            float a = l.line[q + 2];
            line[q] = l.line[q] + (float) Math.sin(a) * l.shift; // the whole road beside the car while it changes lanes
            line[q + 1] = l.line[q + 1] + (float) Math.cos(a) * l.shift;
            line[q + 2] = l.line[q + 3];
            line[q + 3] = l.v[o + Lay.LIT];
            dir[q] = (float) Math.cos(a);
            dir[q + 1] = (float) Math.sin(a);
            dir[q + 2] = l.v[o + Lay.LV];
            dir[q + 3] = l.v[o + Lay.RV];
            for (int k = 0; k < 4; k++) {
                own[q + k] = l.v[o + Lay.L + k];
                ramp[q + k] = l.v[o + Lay.LP + k];
            }
            more[q] = l.v[o + Lay.PAINT];
            more[q + 1] = l.v[o + Lay.SINK];
            more[q + 2] = l.v[o + Lay.OPEN];
            more[q + 3] = l.v[o + Lay.WALL];
            deep = Math.max(deep, more[q + 1]);
        }
        busy(l);
        open(l);
    }

    /** Where another street comes in at the edge of the road: from and up to so many metres ahead, at which side, how clearly it is seen. */
    private final float[] open = new float[OPEN * 4];
    private int opens;

    private void open(Lay l) {
        java.util.Arrays.fill(open, 0);
        final int H = Lay.Strip.HEAD, E = Lay.Strip.EACH;
        float[] s = l.street;
        int n = 0;
        // A ramp of the toll road that comes in further on: nothing stands between the two where they already touch.
        for (int head = 0; head < l.streets && n < OPEN; head += H + (int) s[head] * E) {
            if (s[head + 3] != Route.Way.MOTORWAY || s[head + 4] == 0) continue;
            float from = 99, to = -99, seen = 0;
            for (int i = 0; i < (int) s[head]; i++) {
                int a = head + H + i * E;
                float gap = rim(s[a], -1) - s[a + 1] - s[head + 1];
                if (s[a + 3] < .05f || Math.abs(s[a + 2]) > 1 || s[a] < -18 || s[a] > 62 || gap < -.5f || gap > 1.5f) continue;
                from = Math.min(from, s[a]);
                to = Math.max(to, s[a]);
                seen = Math.max(seen, s[a + 3]);
            }
            if (to <= from) continue;
            open[4 * n] = from - 4;
            open[4 * n + 1] = to + 4;
            open[4 * n + 2] = -1;
            open[4 * n++ + 3] = seen;
        }
        for (int head = 0; head < l.streets; head += H + (int) s[head] * E) for (int i = 0; i < (int) s[head] - 1 && n < OPEN && s[head + 3] != Route.Way.WATER; i++) {
            int a = head + H + i * E, b = a + E;
            float seen = Math.max(s[a + 3], s[b + 3]);
            if (seen < .05f || Math.min(s[a], s[b]) > 62 || Math.max(s[a], s[b]) < -16 || Math.abs(s[a + 2]) > 1 || Math.abs(s[b + 2]) > 1) continue;
            for (int side = -1; side < 2; side += 2) {
                float from = side * (s[a + 1] - rim(s[a], side)), to = side * (s[b + 1] - rim(s[b], side));
                if (from > 0 == to > 0 || n == OPEN) continue;
                float x = Mat.lerp(s[a], s[b], from / (from - to)), dx = s[b] - s[a], dz = s[b + 1] - s[a + 1];
                float half = Math.min(26, s[head + 1] * (float) Math.hypot(dx, dz) / Math.max(.05f, Math.abs(dz)));
                open[4 * n] = x - half;
                open[4 * n + 1] = x + half;
                open[4 * n + 2] = side;
                open[4 * n++ + 3] = seen;
            }
        }
        opens = n;
    }

    /** The outermost edge so many metres ahead. */
    private float rim(float x, int side) {
        float s = Mat.clamp((x - first) / Lay.STEP, 0, N - 1.001f), t = s - (int) s;
        int q = 4 * (int) s;
        return side < 0 ? Mat.lerp(left(q), left(q + 4), t) : Mat.lerp(Math.max(own[q + 3], right(q)), Math.max(own[q + 7], right(q + 4)), t);
    }

    /** 1 where the edge of the road goes on, 0 where a street comes in or a ramp begins, and gently from one to the other. */
    private float shut(float x, int side) {
        int q = Math.round(Mat.clamp((x - first) / Lay.STEP, 0, N - 1)) * 4;
        float ramps = dir[q + (side < 0 ? 2 : 3)], wide = side < 0 ? own[q] - ramp[q + 1] : ramp[q + 3] - own[q + 1];
        float all = 1 - Mat.clamp(Math.min(ramps, 1 - ramps) * 5, 0, 1) * Mat.clamp(wide * 2 - .5f, 0, 1);
        for (int i = 0; i < open.length; i += 4) if (open[i + 2] == side) all = Math.min(all, 1 - open[i + 3] * (1 - Mat.clamp((Math.max(open[i] - x, x - open[i + 1]) - 1) / 4, 0, 1)));
        return Mat.smooth(all);
    }

    private boolean opens(float x, int side) {
        int q = Math.round(Mat.clamp((x - first) / Lay.STEP, 0, N - 1)) * 4;
        float ramps = dir[q + (side < 0 ? 2 : 3)], wide = side < 0 ? own[q] - ramp[q + 1] : ramp[q + 3] - own[q + 1];
        if (wide > .5f && ramps > .02f && ramps < .97f) return true; // there a street turns into a ramp
        for (int i = 0; i < open.length; i += 4) if (open[i + 3] > .3f && open[i + 2] == side && x > open[i] - 1 && x < open[i + 1] + 1) return true;
        return false;
    }

    /** Where trees and houses have to make room for other streets: for each place of the road 24 pieces of 2.5 m from the left to the right, one bit each. */
    private void busy(Lay l) {
        java.util.Arrays.fill(busy, 0);
        final int H = Lay.Strip.HEAD, E = Lay.Strip.EACH;
        float[] s = l.street;
        for (int head = 0; head < l.streets; head += H + (int) s[head] * E) for (int i = 0; i < (int) s[head] - 1; i++) {
            int a = head + H + i * E, b = a + E;
            if (s[a + 3] < .1f && s[b + 3] < .1f) continue;
            float dx = Math.abs(s[b] - s[a]), dz = Math.abs(s[b + 1] - s[a + 1]), d = Math.max(.01f, (float) Math.hypot(dx, dz)), half = s[head + 1] + 1.6f, z = half * dx / d + 1.2f, x = half * dz / d + 2.6f;
            int from = Math.max(0, (int) Math.floor((Math.min(s[a + 1], s[b + 1]) - z + 30) * .4f)), to = Math.min(23, (int) Math.floor((Math.max(s[a + 1], s[b + 1]) + z + 30) * .4f));
            if (from > to) continue;
            int bits = (1 << to + 1) - (1 << from);
            for (int r = Math.max(0, (int) Math.ceil((Math.min(s[a], s[b]) - x - first) / Lay.STEP)); r < N && first + r * Lay.STEP < Math.max(s[a], s[b]) + x; r++) {
                busy[r] = (int) busy[r] | bits;
                if (s[a + 2] + l.at(s[a], Lay.SINK) < 2.4f) busy[LOW + r] = (int) busy[LOW + r] | bits;
            }
        }
    }

    /** Tells a program made with WAY where the road goes. */
    void way(int p) {
        GLES30.glUniform4fv(CarScene.at(p, "uLine"), N, line, 0);
        GLES30.glUniform4fv(CarScene.at(p, "uDir"), N, dir, 0);
        GLES30.glUniform4fv(CarScene.at(p, "uOwn"), N, own, 0);
        GLES30.glUniform4fv(CarScene.at(p, "uRamp"), N, ramp, 0);
        GLES30.glUniform4fv(CarScene.at(p, "uMore"), N, more, 0);
        GLES30.glUniform4fv(CarScene.at(p, "uBusy"), busy.length / 4, busy, 0);
        CarScene.set(p, "uFirst", first);
    }

    /** x, z, cosine and sine of the direction, the outer edge at the left that of the own lanes at the right, and where the other half begins (the same if there is none), so many metres ahead. */
    void spot(float x, float[] to) {
        float s = Mat.clamp((x - first) / Lay.STEP, 0, N - 1.001f), t = s - (int) s;
        int i = (int) s, q = 4 * i;
        for (int k = 0; k < 2; k++) {
            to[k] = Mat.lerp(line[q + k], line[q + 4 + k], t);
            to[2 + k] = Mat.lerp(dir[q + k], dir[q + 4 + k], t);
        }
        float on = Math.max(0, x - first - Lay.STEP * (N - 1)); // past what is known it goes straight on
        to[0] += to[2] * on;
        to[1] -= to[3] * on;
        to[4] = Mat.lerp(left(q), left(q + 4), t);
        to[5] = Mat.lerp(right(q), right(q + 4), t);
        to[6] = Mat.lerp(own[q + 2], own[q + 6], t);
    }

    /** The outer edge of the road with its ramp at the left, and at the right without the other half. */
    private float left(int q) { return Mat.lerp(own[q], Math.min(own[q], ramp[q + 1]), dir[q + 2]); }
    private float right(int q) { return Mat.lerp(own[q + 1], Math.max(own[q + 1], ramp[q + 3]), dir[q + 3]); }

    /** Metres to the right at which the middle between road and ramp lies where they part. */
    float nose(Lay l) {
        float s = Mat.clamp((l.noseAt - first) / Lay.STEP, 0, N - 1.001f), t = s - (int) s;
        int q = 4 * (int) s, o = l.noseSide < 0 ? 0 : 1, r = l.noseSide < 0 ? 0 : 2;
        return (Mat.lerp(own[q + o], own[q + 4 + o], t) + Mat.lerp(ramp[q + r], ramp[q + 4 + r], t)) / 2;
    }

    // ---- every picture

    /** With blending on, writing no depth, and an empty vertex array. x, w, h: the car's panel. */
    void draw(CarScene.Frame f, float[] camera, int x, int w, int h, int lawn) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lawn);
        int ready = 0;
        for (int i = 0, to; i < N - 1; i = to) {
            int has = has(i), p = road[has];
            to = i + 1;
            while (to < N - 1 && has(to) == has) to++;
            GLES30.glUseProgram(p);
            if ((ready & 1 << has) == 0) surface(p, f, camera, x, w, h);
            ready |= 1 << has;
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, i * PER * 2, ((to - i) * PER + 1) * 2);
        }
    }

    private void surface(int p, CarScene.Frame f, float[] camera, int x, int w, int h) {
        CarScene.backdrop(p, x, w, h);
        way(p);
        CarScene.set(p, "uCamera", camera);
        CarScene.set(p, "uNight", f.night);
        CarScene.set(p, "uLane", Mat.clamp(f.drive * 2 - 1, 0, 1));
        CarScene.set(p, "uRoad", f.road % 7.5f + 7.5f);
        GLES30.glUniform1i(CarScene.at(p, "uTex"), 0);
        GLES30.glUniform4fv(CarScene.at(p, "uOpen"), OPEN, open, 0);
        GLES30.glUniform1i(CarScene.at(p, "uOpens"), opens);
    }

    private static final float[] CONCRETE = {.70f, .70f, .68f};
    private static final float[] STEEL = {.60f, .63f, .67f};

    /** Solid: parapets or walls at both sides, the kerb between the two halves and the barrier on it. */
    void walls(CarScene.Frame f, float[] camera, int x, int w, int h) {
        if (deep > .05f) { // on a bridge the road hides the land below, which is drawn later
            GLES30.glUseProgram(shape);
            surface(shape, f, camera, x, w, h);
            GLES30.glBindVertexArray(CarScene.emptyVao);
            GLES30.glColorMask(false, false, false, false);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, ROWS * 2);
            GLES30.glColorMask(true, true, true, true);
        }
        boolean ready = false;
        for (int what = 0; what < 7; what++) {
            boolean any = false;
            for (int i = 0; i < N; i++) {
                int q = 4 * i, o = i * Lay.F;
                float left = left(q), right = Math.max(own[q + 3], right(q)), a = right(q) + .5f, b = own[q + 2] - .5f, high, down = 0;
                if (what < 2) {
                    a = what == 0 ? left - .85f : right + .5f;
                    b = a + .35f;
                    high = more[q + 3] > 2 || !opens(first + i * Lay.STEP, what == 0 ? -1 : 1) ? more[q + 3] : 0;
                    down = Math.min(1.2f, more[q + 1]);
                } else if (what > 4) { // the barrier of steel, where there is no wall
                    int side = what == 5 ? -1 : 1;
                    a = side < 0 ? left - .86f : right + .80f;
                    b = a + .06f;
                    high = .78f * f.lay.v[o + Lay.GUARD] * (1 - Mat.clamp(more[q + 3] / .3f, 0, 1)) * shut(first + i * Lay.STEP, side);
                } else {
                    // One kerb as wide as what lies between, or grass between two.
                    high = f.lay.v[o + (what < 4 ? Lay.MID : Lay.RAIL)] * Mat.clamp((b - a) / .4f, 0, 1);
                    float each = Mat.lerp((b - a) / 2, .26f, Mat.smooth(Mat.clamp((b - a - 1.6f) / 1.2f, 0, 1)));
                    if (what == 2) b = a + each;
                    else if (what == 3) a = b - each;
                    else {
                        a = (a + b) / 2 - .16f;
                        b = a + .32f;
                    }
                }
                box[q] = a;
                box[q + 1] = b;
                box[q + 2] = high;
                box[q + 3] = down;
                any |= high > .02f && b > a;
            }
            if (!any) continue;
            if (!ready) {
                ready = true;
                GLES30.glUseProgram(wall);
                GLES30.glBindVertexArray(CarScene.emptyVao);
                CarScene.backdrop(wall, x, w, h);
                Roadside.calm(wall, f);
                way(wall);
                CarScene.set(wall, "uCamera", camera);
                CarScene.set(wall, "uNight", f.night);
                CarScene.set(wall, "uRise", Mat.smooth(Mat.clamp(f.drive * 2 - 1, 0, 1)));
                CarScene.set(wall, "uHead", Math.min(f.head, 1.6f));
                CarScene.set(wall, "uRoad", f.road % 30 + 30);
            }
            CarScene.set(wall, "uInk", what > 4 ? STEEL : CONCRETE);
            // On a toll road the kerb is not painted.
            GLES30.glUniform1i(CarScene.at(wall, "uKind"), what < 2 ? 0 : what < 4 ? f.lay.at(10, Lay.GUARD) > .5f ? 0 : 1 : what == 4 ? 2 : 3);
            GLES30.glUniform4fv(CarScene.at(wall, "uBox"), N, box, 0);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, PARTS * 18);
        }
    }
}
