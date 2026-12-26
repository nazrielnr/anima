package id.anima;

import android.opengl.GLES30;

import java.nio.ByteBuffer;

/**
 * The signs of the road: over it, before it divides, where the exit leads and what lies straight ahead; where the ramp has come clear of
 * the road, both again on one post, with the round arrows, the striped block and its light; kilometre posts, and the sign at the
 * beginning of a toll road. Only shown when it is sure enough on which road the car is, see Lanes.
 */
final class Gantry {
    /** What is ahead, up and to the side of the sign's foot turns with the road there. */
    private static final String PUT = "uniform mat4 uCamera; uniform vec4 uSpot; vec4 put(vec3 p) { return uCamera * vec4(uSpot.x + uSpot.z * p.x + uSpot.w * p.z, p.y, uSpot.y - uSpot.w * p.x + uSpot.z * p.z, 1.); }\n";
    private static final String BEAM_VS = "#version 300 es\nprecision highp float;\n" + PUT + "uniform vec3 uFrom, uTo, uInk; uniform float uNight, uShow, uGlow; out vec4 vCol;\n"
            + "void main() {\n"
            + "  int face = gl_VertexID / 6, c = gl_VertexID % 6, axis = face / 2; float s = float(face % 2), u = c == 1 || c == 4 || c == 5 ? 1. : 0., v = c == 2 || c == 3 || c == 5 ? 1. : 0.;\n"
            + "  vec3 p = axis == 0 ? vec3(s, u, v) : axis == 1 ? vec3(u, s, v) : vec3(u, v, s);\n"
            + "  float lit = axis == 1 ? 1. : axis == 0 ? .74 : .58; p = mix(uFrom, uTo, p); gl_Position = put(p);\n"
            + "  vCol = vec4(uInk * mix(lit * mix(1.1, .42, uNight), 1., uGlow), uShow);\n"
            + "}\n";
    private static final String BEAM_FS = "#version 300 es\nprecision mediump float;\nin vec4 vCol; out vec4 o;\n" + "void main() { o = vCol; }\n";
    private static final String SIGN_VS = "#version 300 es\nprecision highp float;\n" + PUT + "uniform vec3 uFrom, uTo; uniform vec4 uPart; out vec2 vUv;\n"
            + "void main() { vec2 c = vec2(gl_VertexID & 1, gl_VertexID >> 1); vUv = mix(uPart.xy, uPart.zw, c); gl_Position = put(vec3(uFrom.x, mix(uTo.y, uFrom.y, c.y), mix(uFrom.z, uTo.z, c.x))); }\n";
    private static final String SIGN_FS = "#version 300 es\nprecision mediump float;\nin highp vec2 vUv; out vec4 o; uniform sampler2D uTex; uniform float uShow, uDim;\n"
            + "void main() { vec4 c = texture(uTex, vUv, -.6); o = vec4(c.rgb * uDim, c.a) * uShow; }\n";

    private static final float[] STEEL = {.62f, .65f, .69f}, CONCRETE = {.60f, .60f, .58f}, DARK = {.09f, .10f, .11f}, AMBER = {1, .66f, .10f};
    /** Pixels of a screen 600 high: how wide a sign over the road is, what stays free around it, the least it may be, and the lamps in the corner. */
    private static final float SIGN = 180, FREE = 9, LEAST = 118, LAMPS = 96;
    /** Metres: where the signs over the road are read best; what stands between the roads, and a post. */
    private static final float NEAR = 14, LOW_WIDE = 4.9f, LOW_TOP = 4.5f, POST = .95f, CLEAR = 4.2f;

    private int beam, sign, board, fork, fixed, gate;
    private final int[] post = new int[2];
    /** Country.changes when the pictures were painted. */
    private int painted;
    private ByteBuffer onBoard, onFork;
    private final ByteBuffer[] onPost = new ByteBuffer[2];
    private int turn;
    private final float[] straight = new float[16], unused = new float[16], view = new float[16], eye = new float[3];
    private final float[] spot = new float[7], from = new float[3], to = new float[3], out = new float[2];
    private CarScene.Frame f;
    private float[] camera;
    /** How clearly what is drawn now is seen, and a sign over the road. */
    private float show, over;

    void create() {
        beam = CarScene.program(BEAM_VS, BEAM_FS);
        sign = CarScene.program(SIGN_VS, SIGN_FS);
        int[] t = new int[6];
        GLES30.glGenTextures(6, t, 0);
        board = t[0];
        fork = t[1];
        fixed = -t[2]; // not painted yet: that needs the letters, which come later
        post[0] = t[3];
        post[1] = t[4];
        gate = t[5];
    }

    private static void picture(int texture, ByteBuffer art, int wide, int high) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, wide, high, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, art);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
    }

    // ---- the two things all of it is made of; both stand at spot, metres ahead, up and to the right of it

    private void use(int p) {
        GLES30.glUseProgram(p);
        CarScene.set(p, "uCamera", camera);
        GLES30.glUniform4f(CarScene.at(p, "uSpot"), spot[0], spot[1], spot[2], spot[3]);
        CarScene.set(p, "uShow", show);
    }

    private void box(float x0, float y0, float z0, float x1, float y1, float z1) {
        from[0] = x0; from[1] = y0; from[2] = z0;
        to[0] = x1; to[1] = y1; to[2] = z1;
        CarScene.set(beam, "uFrom", from);
        CarScene.set(beam, "uTo", to);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 36);
    }

    private void boxes(float[] ink, float glow) {
        use(beam);
        CarScene.set(beam, "uNight", f.night);
        CarScene.set(beam, "uInk", ink);
        CarScene.set(beam, "uGlow", glow);
    }

    private void plates(int texture) {
        use(sign);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glUniform1i(CarScene.at(sign, "uTex"), 0);
        CarScene.set(sign, "uDim", Mat.lerp(1, .90f, f.night)); // they throw back the light of the car
        GLES30.glBlendFuncSeparate(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE);
    }

    private void plate(float[] part, float wide, float high, float x, float left, float top, float w) {
        from[0] = x; from[1] = top - w * (part[3] - part[1]) / Math.abs(part[2] - part[0]); from[2] = left;
        to[0] = x; to[1] = top; to[2] = left + w;
        CarScene.set(sign, "uFrom", from);
        CarScene.set(sign, "uTo", to);
        // In the mirror whatever is to be read has to be turned round once more; arrows and stripes are right as they are.
        boolean read = !Country.now.left && (wide != SignPainter.FIXED || part == SignPainter.TOLL || part == SignPainter.LANE);
        GLES30.glUniform4f(CarScene.at(sign, "uPart"), part[read ? 2 : 0] / wide, part[1] / high, part[read ? 0 : 2] / wide, part[3] / high);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static void usual() { GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE); }

    // ---- every picture

    /** After all that stands beside the road, with the depth of it. h: the height of the car's panel. */
    void draw(CarScene.Frame f, RoadScene road, float[] camera, int h) {
        Lay l = f.lay;
        float seen = Mat.clamp(f.drive * 4 - 3, 0, 1);
        boolean any = l.nose > 0;
        over = 0;
        sight = l.sight;
        for (Lay.Thing t : l.things) if (t != null && t.show > 0) {
            any = true;
            if (t.kind == Lay.Thing.OVER) over = Math.max(over, Mat.smooth(t.show) * passes(t.at));
        }
        if (!any || seen <= 0) return;
        this.f = f;
        this.camera = camera;
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindVertexArray(CarScene.emptyVao);
        GLES30.glEnable(GLES30.GL_BLEND);
        if (fixed < 0 || painted != Country.changes) {
            fixed = Math.abs(fixed);
            painted = Country.changes;
            picture(fixed, new SignPainter().fixed(), SignPainter.FIXED, SignPainter.FIXED);
        }
        for (Lay.Thing t : l.things) if (t != null && t.show > 0) {
            show = seen * Mat.smooth(t.show) * near(t.at);
            if (t.kind == Lay.Thing.GATE) {
                float all = seen * Mat.smooth(t.show) * passes(t.at);
                if (all > 0) gate(t, road, all, show);
            } else if (show > 0 && t.kind != Lay.Thing.OVER) thing(t, road);
        }
        if (l.nose > 0) {
            show = seen * Mat.smooth(l.nose) * near(l.noseAt);
            if (show > 0) nose(l, road);
        }
        for (Lay.Thing t : l.things) if (t != null && t.show > 0 && t.kind == Lay.Thing.OVER && t.art != null) {
            float all = seen * Mat.smooth(t.show) * passes(t.at);
            if (all > 0) over(t, road, all);
        }
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    private float far(float x) { return 1 - Mat.smooth(Mat.clamp((x / sight - .78f) / .22f, 0, 1)); }
    private float sight = 58;

    /** It comes out of the distance, and is gone before it would stand before the camera. */
    private float near(float x) { return far(x) * Mat.smooth(Mat.clamp((x + 8) / 6, 0, 1)); }

    /** One over the road passes above the car and the camera behind it. */
    private float passes(float x) { return far(x) * Mat.clamp((x + 14.5f) / 2.5f, 0, 1); }

    /** Where a place lies on the screen, pixels from its left and its upper edge. */
    private void project(float x, float y, float z) {
        float[] c = camera;
        float w = c[3] * x + c[7] * y + c[11] * z + c[15];
        out[0] = f.at() + ((c[0] * x + c[4] * y + c[8] * z + c[12]) / w * .5f + .5f) * f.across();
        out[1] = (.5f - (c[1] * x + c[5] * y + c[9] * z + c[13]) / w * .5f) * f.height;
    }

    /** The one over the road: a sign at each side of the speed, or beside the map only the exit at the right of it. */
    private void over(Lay.Thing t, RoadScene road, float all) {
        Lay.Board b = t.board;
        if (onBoard != t.art) picture(board, onBoard = t.art, SignPainter.WIDE, SignPainter.HIGH);
        float px = f.scale / .75f;
        // It hangs so that near the car, where it is read, it lies beside the speed and below the lamps.
        road.spot(NEAR, spot);
        // As seen when the camera has come down for it.
        float down = f.lay.under, below = f.lay.sign;
        f.lay.under = f.lay.sign = 1;
        CarCamera.matrix(f, f.across(), f.room(), unused, view, straight, eye);
        CarScene.spread(f, straight);
        f.lay.under = down;
        f.lay.sign = below;
        if (!Country.now.left) Twin.camera(straight.clone(), straight);
        float[] now = camera;
        camera = straight;
        project(spot[0], 3, spot[1]);
        float x0 = out[0], y0 = out[1];
        project(spot[0], 4, spot[1]);
        float up = y0 - out[1];
        project(spot[0] + spot[3], 3, spot[1] + spot[2]);
        float across = out[0] - x0, top = 3 + (y0 - f.inset - (FREE + SignPainter.TAB) * px) / up;
        camera = now;
        // Between the map and the speed, which has the corner: both signs when there is room, else only the exit; in the middle of it.
        float map = Stage.CORNER * f.scale * (1 - Mat.clamp(f.mapped * 7, 0, 1)), begin = Math.max(f.left, map) + FREE * px, end = f.width - HudPainter.SPEED_TAKES * f.scale - FREE * px;
        float rest = Math.max(end - begin, LEAST * px), other = Math.min(SIGN * px, rest), both = Mat.smooth(Mat.clamp(((rest - 2 * other) / px - FREE) / 40, 0, 1)), all2 = other + both * (other + FREE * px);
        float from = begin + (rest - all2) / 2;
        if (f.flip) from = f.width - from - all2;
        float two = 0, left = 0, w = 0, side = Math.abs(across), at = ((across < 0 ? from + all2 : from) - x0) / across, o = other / side, next = o + FREE * px / side;
        road.spot(t.at, spot);

        show = all;
        // Never so low that it would cover the car when it passes.
        top = Math.max(top, CLEAR + Math.max(two > .5f ? w : 0, o) * SignPainter.H / SignPainter.W);
        boxes(STEEL, 0);
        float a = Math.min(spot[4] - .7f, two > .5f ? left - .15f : 99), z = Math.max(spot[5] + .7f, at + both * next + o + .15f), low = top - Math.min(w > 0 && two > .5f ? w : o, o) * SignPainter.H / SignPainter.W;
        box(.12f, 0, a - .12f, .36f, top + .1f, a + .12f);
        box(.12f, 0, z - .12f, .36f, top + .1f, z + .12f);
        box(.16f, top - .34f, a, .32f, top - .20f, z);
        box(.16f, low + .16f, a, .32f, low + .28f, z);
        plates(board);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST); // no tree and no lamp before what is written there
        if (two > 0) {
            show = all * two;
            CarScene.set(sign, "uShow", show);
            over(b.left, 0, left, top, w);
            over(!b.left, 0, at, top, o);
        }
        if (two < 1) {
            show = all * (1 - two);
            CarScene.set(sign, "uShow", show);
            over(true, 0, b.left ? at : at + both * next, top, o);
            if (both > 0) {
                CarScene.set(sign, "uShow", show * both);
                over(false, 0, b.left ? at + next : at, top, o);
            }
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        usual();
    }

    private void over(boolean exit, float x, float left, float top, float w) {
        if (w <= 0) return;
        plate(exit ? SignPainter.EXIT : SignPainter.ON, SignPainter.WIDE, SignPainter.HIGH, x, left, exit ? top + w * SignPainter.TAB / SignPainter.W : top, w);
    }

    /** Between the road and the ramp. */
    private void nose(Lay l, RoadScene road) {
        road.spot(l.noseAt, spot);
        float z = road.nose(l), high = LOW_WIDE * SignPainter.LOW / SignPainter.W, half = .85f;
        Lay.Board b = l.named && l.fork.art != null ? l.fork : null;
        // One without names keeps low while another sign hangs over the road.
        float all = show, tall = b == null ? show * (1 - over) : show;
        boxes(CONCRETE, 0);
        box(.4f, 0, z - half, 2.2f, .84f, z + half);
        show = tall;
        boxes(STEEL, 0);
        box(1.0f, .8f, z - .10f, 1.2f, b == null ? 2.75f : LOW_TOP, z + .10f);
        if (b != null) {
            box(1.02f, LOW_TOP - .30f, z - .5f, 1.18f, LOW_TOP - .20f, z + .5f);
            box(1.02f, LOW_TOP - high + .20f, z - .5f, 1.18f, LOW_TOP - high + .30f, z + .5f);
        }
        boxes(DARK, 0);
        box(.86f, 1.66f, z - .17f, 1.0f, 2.02f, z + .17f);
        boxes(AMBER, 1);
        show *= (System.nanoTime() / 1_000_000) % 1000 < 520 ? 1 : .18f;
        CarScene.set(beam, "uShow", show);
        box(.80f, 1.73f, z - .11f, .86f, 1.95f, z + .11f);
        show = all;
        plates(fixed);
        fixed(SignPainter.BARRIER, .38f, z - half, .84f, 2 * half);
        show = tall;
        CarScene.set(sign, "uShow", show);
        fixed(SignPainter.CHEVRONS, .94f, z - .19f, 1.62f, .38f);
        fixed(SignPainter.TO_LEFT, .94f, z - .92f, 2.88f, .86f);
        fixed(SignPainter.TO_RIGHT, .94f, z + .06f, 2.88f, .86f);
        if (b != null) {
            if (onFork != b.art) picture(fork, onFork = b.art, SignPainter.WIDE, SignPainter.HIGH);
            plates(fork);
            for (int i = -1; i < 2; i += 2) plate(b.left == i < 0 ? SignPainter.NOSE_RAMP : SignPainter.NOSE_ON, SignPainter.WIDE, SignPainter.HIGH, .94f, i < 0 ? z - .22f - LOW_WIDE : z + .22f, LOW_TOP, LOW_WIDE);
        }
        usual();
    }

    private void fixed(float[] part, float x, float left, float top, float w) { plate(part, SignPainter.FIXED, SignPainter.FIXED, x, left, top, w); }

    private static final float[] ROOF = {.93f, .94f, .96f}, TRIM = {.07f, .32f, .66f}, BOOTH = {.80f, .82f, .84f}, GLASS = {.12f, .16f, .20f}, LIGHT = {1, .93f, .78f}, RED = {.80f, .10f, .10f};
    /** Metres: where the roof of a toll gate begins and how thick it is, how far it reaches along the road, half an island between two lanes, and the name on it. */
    private static final float ROOF_AT = 5.35f, THICK = 1.25f, DEEP = 7.5f, ISLAND = .42f, NAME = 9.6f;
    private ByteBuffer onGate;

    /** A toll gate: a roof across all of its lanes with the name on it, and between them islands with booths. */
    private void gate(Lay.Thing t, RoadScene road, float all, float low) {
        road.spot(t.at, spot);
        float l = spot[4], r = spot[5], mid = (l + r) / 2, a = Math.min(l - .5f, mid + t.from), z = Math.max(r + .5f, mid + t.to);
        int lanes = Math.max(1, Math.round((r - l) / Lay.LANE)), n = 0;
        for (int i = 0; i <= lanes; i++) islands[n++] = i == 0 ? l - .5f : i == lanes ? r + .5f : l + (r - l) * i / lanes;
        if (a < l - 2) islands[n++] = a;
        if (z > r + 2) islands[n++] = z;
        if (low > 0) {
            show = low;
            boxes(CONCRETE, 0);
            for (int i = 0; i < n; i++) box(-3.6f, 0, islands[i] - ISLAND, DEEP - .6f, .24f, islands[i] + ISLAND);
            boxes(BOOTH, 0);
            for (int i = 0; i < n; i++) {
                box(1.4f, .24f, islands[i] - ISLAND + .04f, 3.6f, 1.15f, islands[i] + ISLAND - .04f);
                box(1.3f, 2.25f, islands[i] - ISLAND, 3.7f, 2.45f, islands[i] + ISLAND);
            }
            boxes(GLASS, 0);
            for (int i = 0; i < n; i++) box(1.45f, 1.15f, islands[i] - ISLAND + .08f, 3.55f, 2.25f, islands[i] + ISLAND - .08f);
            if (f.night > 0) {
                boxes(LIGHT, 1);
                CarScene.set(beam, "uShow", low * f.night * .55f);
                for (int i = 0; i < n; i++) box(1.44f, 1.2f, islands[i] - ISLAND + .07f, 3.56f, 2.2f, islands[i] + ISLAND - .07f);
            }
            boxes(RED, 0); // the bar is up: with a card in the car nobody waits
            for (int i = 0; i < n; i++) box(.55f, 1, islands[i] - .05f, .65f, 3.6f, islands[i] + .05f);
            boxes(STEEL, 0);
            for (int i = 0; i < n; i++) {
                box(.45f, .24f, islands[i] - .14f, .75f, 1.1f, islands[i] + .14f);
                box(4.6f, .24f, islands[i] - .16f, 4.92f, ROOF_AT, islands[i] + .16f);
            }
            plates(fixed);
            for (int i = 0; i < n; i++) fixed(SignPainter.BARRIER, -3.62f, islands[i] - ISLAND, .74f, 2 * ISLAND);
            usual();
        }
        show = all;
        boxes(ROOF, 0);
        box(0, ROOF_AT, a - 1.2f, DEEP, ROOF_AT + THICK, z + 1.2f);
        boxes(TRIM, 0);
        box(-.06f, ROOF_AT + .12f, a - 1.22f, 0, ROOF_AT + THICK - .12f, z + 1.22f);
        boxes(LIGHT, 1);
        CarScene.set(beam, "uShow", all * Mat.lerp(.35f, 1, f.night));
        for (int i = 0; i < lanes; i++) {
            float at = l + (r - l) * (i + .5f) / lanes;
            box(1.5f, ROOF_AT - .04f, at - .7f, 1.8f, ROOF_AT, at + .7f);
            box(4.5f, ROOF_AT - .04f, at - .7f, 4.8f, ROOF_AT, at + .7f);
        }
        plates(fixed);
        for (int i = 0; i < lanes; i++) fixed(SignPainter.LANE, -.1f, l + (r - l) * (i + .5f) / lanes - .7f, ROOF_AT + .02f, 1.4f);
        if (t.art != null) {
            if (onGate != t.art) picture(gate, onGate = t.art, SignPainter.GATE_WIDE, SignPainter.GATE_HIGH);
            plates(gate);
            float w = Math.min(NAME, z - a + 2), high = SignPainter.GATE_HIGH / (float) SignPainter.GATE_WIDE;
            plate(new float[]{0, 0, 1, high}, 1, high, -.1f, Mat.clamp(mid - w / 2, a - 1, z + 1 - w), ROOF_AT + THICK / 2 + w * high / 2 + .04f, w);
        }
        usual();
    }
    private final float[] islands = new float[16];

    /** At the left edge of the road; the kilometre posts at the right, between the two halves. */
    private void thing(Lay.Thing t, RoadScene road) {
        road.spot(t.at, spot);
        float z = spot[4] - 1.15f;
        if (t.kind == Lay.Thing.TOLL) {
            float w = 3.9f, left = z - w + .5f;
            boxes(STEEL, 0);
            box(.05f, 0, left + .6f, .2f, 3.6f, left + .78f);
            box(.05f, 0, left + w - .78f, .2f, 3.6f, left + w - .6f);
            plates(fixed);
            GLES30.glDisable(GLES30.GL_DEPTH_TEST); // no tree before it
            fixed(SignPainter.TOLL, 0, left, 3.9f, w);
            GLES30.glEnable(GLES30.GL_DEPTH_TEST);
            usual();
            return;
        }
        if (t.kind == Lay.Thing.WARN) {
            float w = 1.7f, mid = z - .35f;
            boxes(STEEL, 0);
            box(.04f, 0, mid - .06f, .16f, 2.4f, mid + .06f);
            plates(fixed);
            GLES30.glDisable(GLES30.GL_DEPTH_TEST);
            float[] p = SignPainter.WARNS[Math.abs(t.km) - 1];
            fixed(t.km > 0 ? p : new float[]{p[2], p[1], p[0], p[3]}, 0, mid - w / 2, 3.5f, w);
            GLES30.glEnable(GLES30.GL_DEPTH_TEST);
            usual();
            return;
        }
        if (t.kind == Lay.Thing.RAILS) {
            float right = Math.max(spot[5], spot[6]) + 1.15f;
            boxes(STEEL, 0);
            box(-.05f, 0, z - .06f, .07f, 3.1f, z + .06f);
            if (t.km > 0) {
                // The gates stand open, up beside the road; the other one is behind the railway.
                for (int side = 0; side < 2; side++) box(side * 11 - .2f, 0, (side == 0 ? z + .3f : right) - .2f, side * 11 + .2f, 1.05f, (side == 0 ? z + .3f : right) + .2f);
                for (int ink = 0; ink < 2; ink++) {
                    boxes(ink == 0 ? RED : ROOF, 0);
                    for (int side = 0; side < 2; side++) for (int k = ink; k < 8; k += 2) {
                        float mid = side == 0 ? z + .3f : right;
                        box(side * 11 - .05f, .9f + k * .6f, mid - .07f, side * 11 + .05f, 1.5f + k * .6f, mid + .07f);
                    }
                }
            }
            plates(fixed);
            fixed(SignPainter.CROSS, -.1f, z - .75f, 3.35f, 1.5f);
            usual();
            return;
        }
        if (t.art == null) return;
        int i = onPost[0] == t.art ? 0 : onPost[1] == t.art ? 1 : (turn ^= 1);
        if (onPost[i] != t.art) picture(post[i], onPost[i] = t.art, SignPainter.POST_WIDE, SignPainter.POST_HIGH);
        float gap = spot[6] - spot[5];
        z = spot[5] + (gap > .3f && gap < 2.3f ? gap / 2 : 1.15f);
        boxes(STEEL, 0);
        box(.04f, 0, z - .06f, .16f, 1.7f, z + .06f);
        plates(post[i]);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        plate(new float[]{0, 0, 1, 1.5f}, 1, 1.5f, 0, z - POST / 2, 2.0f, POST);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        usual();
    }
}
