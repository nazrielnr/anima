package id.anima;

import android.opengl.GLES30;

import java.nio.ByteBuffer;

/**
 * Draws the car among hills (parked) or on a lane (driving). Plain GL ES 3 calls only, so the PC
 * preview can run exactly this class.
 */
final class CarScene {
    /** Everything one picture depends on. Filled on the UI thread, copied for the GL thread. */
    static final class Frame {
        /** 0 = showroom, 1 = seen from behind on the road. */
        float drive;
        /** Stage.split, and the pixel where the car's part of the screen begins. On an upright screen it always has the whole width, as with 0. */
        float split;
        int left;
        /** An upright screen: the map lies above the car. mapped: Stage.split whatever the screen, for the map and all that lies on it. */
        boolean tall;
        float mapped;
        /** The driver sits at the left: everything lies the other way round, and the traffic keeps to the right. All that is worked out here is for a driver at the right; only where it is drawn and touched it is turned over. */
        boolean flip;
        /** The height of the status bar, and that of the map below it. */
        int bar, deep;
        /** Pixels of the screen for one unit; 1 as long as this is measured in units itself. */
        float scale = 1;
        /** 1 = the user has put the cards beside the map away; low: how far the car has taken their place, in step with the map's edge. */
        float tuck, low;
        /** The part of a pixel that the edge really lies right of left, so that the car glides instead of going in steps. */
        float slip;
        /** How far another app covers the whole screen, see GuestView: then there is no room for speed and cards. */
        float over;
        /** 0 = day colours, 1 = night colours. */
        float night;
        float yaw, pitch, distance;
        /** Metres driven, moves the lane marks and turns the wheels. */
        float road;
        /** How much the road ahead turns to the left, 1 / metres. */
        float bend;
        /** What the map knows about the road there. */
        final Lay lay = new Lay();
        /** tail: 0 dark, about half for the small lamps, 1 and more when braking. head: light on the road ahead. */
        float lampLeft, lampRight, tail, head, brake;
        /** Front wheels to the left, radians. */
        float steer;
        /** The left border of the car's panel beside the map, and the size of the screen. inset: what lies above the car's part, the status bar and on an upright screen the map. */
        int panelLeft, width, height, inset;
        /** The room for map and apps, how wide the map is in it, and where it ends. */
        float room, mapWide, map;
        /** Where the map begins, and whether a view stands at its left. */
        float mapFrom;
        boolean mapLater;
        /** How far the car is seen from above; where its middle stands then, from the left and from the upper edge of its part; and the pixels of a metre there. */
        float above, midX, midY, metre;
        /** So far to the left and down the standing car makes way for a card above it, as large as it is. */
        float asideBy, down;
        /** How far something else than the usual picture is there, see Stage.look; how far the cards have left for it; and how far speed and arrows are there, whatever is looked at. */
        float looks, away, going;
        final float[] open = new float[128];
        /** Body colour: Black Meet Kettle Metallic, GB8 / WA384A (#272B2F), the only black the 2017 Trax was sold in here. */
        final float[] paint = {.153f, .169f, .184f};

        /** Width of the car's part. Past the panel it slides out instead of getting narrower. */
        int across() { return width - Math.min(left, panelLeft); }
        /** Where that part really begins on the screen. */
        int at() { return flip ? width - left - across() : left; }

        /** The cards beside the small map and on the whole one have a fixed place, the pages in the car's panel go with it. */
        int cardsLeft() { return tall ? Math.round(CardPainter.EACH * slots()) : usual(width); }
        /** So many cards stand beside the music. */
        int slots() { return Math.min(Math.max(1, Deck.size() - 1), tall ? width < UPRIGHT_TWO ? 1 : 2 : (int) Mat.clamp((usual(width) + CardPainter.MARGIN - SEARCH) / CardPainter.EACH, 1, 6)); }
        /** Where the search ends that lies at the left of the cards; and the least width on which two cards and the music find room without it. */
        private static final float SEARCH = NavPainter.LEFT + NavPainter.WIDE + CardPainter.GAP;
        private static final int UPRIGHT_TWO = 1250;
        /** Where the car's part begins as long as nobody has moved it: 636 of 1024 pixels. */
        static int usual(int width) { return Math.round(width * .6213f); }
        /** How far what lies in the car's panel still is from the panel's own place. */
        float late;
        int pagesLeft() { return tall ? Math.round(StatusPainter.center(width) * (1 - Mat.clamp(mapped, 0, 1))) : Math.round(Mat.lerp(panelLeft + late, cardsLeft(), Mat.clamp(split - 1, 0, 1))); }

        /** How far the small map in the corner is there, and with it the reason for the car to stand aside. */
        float aside() { return 1 - Mat.clamp(mapped, 0, 1); }
        /** The height of the car's part in units. */
        float high() { return room() / scale; }
        /** Pixels of the picture below what is laid out: there it goes on behind the bar at the foot. Only while it is drawn, height counts them, too. */
        int below;
        /** So high is the car's part. */
        int room() { return height - inset - below; }

        /** How far the map has been pushed out at the left by a view beside it, 0 or less. */
        float pushed() { return mapped < 1 || mapLater ? 0 : Math.min(0, map - mapFrom - mapWide); }
        /** Where the cards on the map have their zero. */
        float mapAt() { return mapped >= 1 ? mapFrom + pushed() : tall ? mapFrom * NavMorph.way(mapped) : Math.max(0, mapFrom); } // on the way there a view beside the map pushes them along
        /** From where to where the cards and buttons of the map can be seen: never beside it, nor over a panel that slides over it. In the measure of a driver at the right. */
        final float[] seen = new float[2];
        /** The map is so narrow that the cards of a route take all of its width. */
        boolean narrow() { return mapWide < 640; }

        /** How far the car may use the place of the cards. */
        float free() { return low; }

        /** Whether the 3D picture is the same for both. A card that is turned over or a list that opens leaves the car as it is, and that is the most work by far. */
        boolean same(Frame f) {
            if (flip != f.flip || width != f.width || height != f.height || inset != f.inset || night != f.night || aside() != f.aside()) return false;
            if (asideBy != f.asideBy || down != f.down) return false;
            if (above != f.above || above > 0 && (midX != f.midX || midY != f.midY || metre != f.metre)) return false;
            if (left >= width && f.left >= width) return true; // nothing but map
            return left == f.left && slip == f.slip && split == f.split && low == f.low && drive == f.drive && panelLeft == f.panelLeft
                    && yaw == f.yaw && pitch == f.pitch && distance == f.distance && road == f.road && bend == f.bend && steer == f.steer
                    && lampLeft == f.lampLeft && lampRight == f.lampRight && tail == f.tail && head == f.head && brake == f.brake
                    && (drive == 0 || lay.news == f.lay.news) && java.util.Arrays.equals(open, f.open) && java.util.Arrays.equals(paint, f.paint);
        }

        /** Takes over the other one, measured in the real pixels of the screen instead of those of the layout. */
        void copy(Frame f, float scale) {
            split = f.split; over = f.over; tuck = f.tuck; low = f.low; drive = f.drive; night = f.night; yaw = f.yaw; pitch = f.pitch; distance = f.distance;
            lay.copy(f.lay);
            road = f.road; bend = f.bend; lampLeft = f.lampLeft; lampRight = f.lampRight; tail = f.tail; head = f.head; brake = f.brake; steer = f.steer;
            above = f.above; looks = f.looks; away = f.away; going = f.going; midX = f.midX * scale; midY = f.midY * scale; metre = f.metre * scale; asideBy = f.asideBy * scale; down = f.down * scale; flip = f.flip; tall = f.tall; mapped = f.mapped; bar = Math.round(f.bar * scale); deep = Math.round(f.deep * scale); this.scale = f.scale * scale;
            float exact = (f.left + f.slip) * scale;
            left = Math.round(exact);
            slip = exact - left;
            panelLeft = Math.round(f.panelLeft * scale); width = Math.round(f.width * scale); height = Math.round(f.height * scale); inset = Math.round(f.inset * scale);
            System.arraycopy(f.open, 0, open, 0, open.length);
            System.arraycopy(f.paint, 0, paint, 0, 3);
        }
    }

    /** So many pixels the ground goes on under the map: the two are drawn apart, and a moving edge may be a picture ahead of the other. */
    private static final int UNDER = 90;

    // Studio colours: above, at and below the horizon.
    static final float[] DAY_PANEL = rgb(Edges.DAY_BAR), NIGHT_PANEL = rgb(Edges.NIGHT_BAR);
    private static final float[][] DAY = {DAY_PANEL, {.965f, .968f, .970f}, DAY_PANEL};
    private static final float[][] NIGHT = {NIGHT_PANEL, {.078f, .087f, .108f}, NIGHT_PANEL};

    /** Places are worked out exactly, colours at half that: this graphics chip does twice as many of those at a time. */
    static final String BACKDROP =
            "uniform mediump sampler2D uBack; uniform highp vec4 uView;\n"
            // Soft enough for a small table, see studio(); working it out for every pixel took a fifth of the whole picture's time.
            + "vec3 backdrop(highp vec2 p) { return texture(uBack, p * uView.xy + uView.zw).rgb; }\n";
    private static final int BACK_WIDE = 64, BACK_HIGH = 128, BACK_UNIT = 2;

    private static final String QUAD_VS = "#version 300 es\nout vec2 vP;\n"
            + "void main() { vP = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4. - 1.; gl_Position = vec4(vP, 1., 1.); }\n";
    private static final String BACK_FS = "#version 300 es\nprecision mediump float;\nout vec4 o;\n" + BACKDROP
            + "void main() { vec3 c = backdrop(gl_FragCoord.xy);\n"
            // a little noise hides the steps in the long dark gradient
            + "  highp float n = fract(52.98292 * fract(dot(gl_FragCoord.xy, vec2(.0671106, .0058372))));\n"
            + "  o = vec4(c + (n - .5) / 255., 1.); }\n";

    /**
     * What a part of the car is drawn as. The graphics chip has a sixtieth of a second for all of it, so each kind has a program of its own
     * that works out only what it needs. INNER: what is seen through the dark panes only, as long as all doors are shut.
     */
    private static final int BODY = 0, LIGHT = 1, GLASS = 2, INNER = 3;
    private static final String CAR_VS = "layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in float aShade; layout(location=3) in vec4 aCol; layout(location=4) in vec3 aMat;\n"
            + "uniform mat4 uPlace, uModel; uniform vec3 uEye; uniform mediump vec3 uPaint; uniform float uLampOn, uSeen;\n"
            + "out mediump vec3 vEye, vNrm; out mediump vec4 vInk, vMat; out mediump float vMore;\n"
            + "void main() { vec3 w = (uModel * vec4(aPos, 1.)).xyz; vEye = uEye - w; vNrm = mat3(uModel) * aNrm; vInk = vec4(mix(aCol.rgb, uPaint, aCol.a), aCol.a); vMat = vec4(aMat, aShade);\n"
            + "#if MIRROR\n"
            // Wet floor: the reflection fades with height and is a touch weaker by day. The road has none.
            + "  vMore = exp(-w.y * 1.5) * uSeen;\n"
            + "#endif\n"
            + "#if KIND == 1\n"
            + "  vMat.y = min(uLampOn * aMat.y, 1.);\n"
            + "#endif\n"
            + "  gl_Position = uPlace * vec4(aPos, 1.); }\n";
    /** vInk: colour and how much of it is the car's paint. vMat: gloss, whether it lights up with its lamp, metal, how open the place is to the light. */
    private static final String CAR_FS = "precision mediump float;\n"
            + "in vec3 vEye, vNrm; in vec4 vInk, vMat; in float vMore; out vec4 o; uniform vec3 uLamp; uniform float uNight; uniform mediump sampler2D uStudio;\n" + BACKDROP
            + "vec3 studio(vec3 r) { float side = abs(r.z); return texture(uStudio, vec2(side / (side + max(r.y, 0.) + .12), r.y * .5 + .5)).rgb; }\n"
            + "void main() {\n"
            + "  vec3 v = normalize(vEye), n = normalize(vNrm); float d = dot(n, v);\n"
            + "  if (d < 0.) { n = -n; d = -d; }\n"
            + "  float f = 1. - d, a = 1.; f *= f; f *= f;\n"
            + "#if KIND != 3\n"
            + "  vec3 mirror = studio(2. * d * n - v) * mix(.25, 1., vMat.w);\n"
            + "#endif\n"
            + "#if KIND == 2\n"
            + "  vec3 c = mix(mix(vec3(.10, .115, .135), vec3(.022, .026, .034), uNight), mirror, .10 + .62 * f); a = mix(.80, .96, f);\n"
            + "#else\n"
            // The flakes in the paint send light back to where it is looked at from: lighter face on, deeper towards the edges.
            // By day the lacquer adds much of the bright studio, by night little: scaled so that the doors come out as the paint's sample.
            + "  float key = .5 + .5 * n.y;\n"
            + "  vec3 c = vInk.rgb * mix(1., (.62 + .56 * d) * mix(.42, 1.3, uNight), vInk.a) * mix(vec3(.74 + .32 * key), mix(vec3(.40, .43, .50), vec3(.92, .95, 1.), key * key), uNight) * mix(.35, 1., vMat.w);\n"
            + "#if KIND != 3\n"
            // Clear lacquer over the paint: black shows its shape only by what it mirrors.
            + "  float shine = vMat.x * (.07 + .09 * vInk.a + .70 * f) * mix(1.1, 1.25, uNight);\n"
            + "  c = mix(c, mirror, clamp(max(shine, vMat.z * .72), 0., .85));\n"
            + "#endif\n"
            + "#if KIND == 1\n"
            + "  c = mix(c, uLamp * (.55 + 1.2 * dot(vInk.rgb, vec3(.3, .59, .11))), vMat.y);\n"
            + "#endif\n#endif\n"
            + "#if MIRROR\n"
            + "  c = mix(backdrop(gl_FragCoord.xy), c, vMore * a); a = 1.;\n"
            + "#endif\n"
            + "  o = vec4(c, a);\n"
            + "}\n";
    /** What the paint mirrors, as a table: across how far to the side, up how high. */
    private static final int STUDIO_WIDE = 256, STUDIO_HIGH = 128, STUDIO_UNIT = 3;

    private static final String FLOOR_VS = "#version 300 es\nuniform mat4 uCamera; uniform vec4 uReach; out vec2 vAt;\n"
            // Only as far as there is something to see: behind, then beside the car, and ahead to where the lamps end.
            + "void main() { int row = gl_VertexID >> 1; float side = float(gl_VertexID & 1) * 2. - 1.;\n"
            + "  vec2 vP = row == 0 ? vec2(uReach.x, side * uReach.z) : row == 1 ? vec2(4.1, side * uReach.z) : vec2(uReach.y, side * uReach.w);\n"
            + "  vAt = vP; gl_Position = uCamera * vec4(vP.x, 0., vP.y, 1.); }\n";
    private static final String FLOOR_FS = "#version 300 es\nprecision mediump float;\nin highp vec2 vAt; out vec4 o;\n"
            + "uniform float uNight; uniform vec2 uLights; uniform highp vec2 uCar;\n"
            + "float box(highp vec2 p, vec2 b, float r) { vec2 d = abs(p) - b + r; return length(max(d, 0.)) + min(max(d.x, d.y), 0.) - r; }\n"
            // Lays a colour over what is already there.
            + "vec4 over(vec4 c, vec3 ink, float a) { float s = a + c.a * (1. - a); return vec4((ink * a + c.rgb * c.a * (1. - a)) / max(s, .001), s); }\n"
            + "void main() {\n  highp vec2 vP = vAt * uCar;\n"
            + "  float d = box(vP - vec2(.03, 0.), vec2(2.06, .82), .45);\n"
            + "  float contact = 1. - smoothstep(-.35, .16, d);\n"
            + "  float wide = exp(-max(d, 0.) * 2.6) * .42;\n"
            + "  float shade = max(contact * mix(.62, .86, uNight), wide * mix(.62, 1., uNight));\n"
            + "  vec4 c = vec4(mix(vec3(.20, .21, .23), vec3(0.), uNight), shade);\n"
            // Head lamps light the floor ahead, brake lamps colour it behind.
            + "  if (uLights.x > 0.) {\n"
            + "    float ahead = vP.x - 2.1, spread = (abs(abs(vP.y) - .55 - ahead * .03) ) / (.34 + max(ahead, 0.) * .15);\n"
            + "    c = over(c, vec3(1., .96, .84), uLights.x * smoothstep(0., 1.1, ahead) * exp(-max(ahead, 0.) * .38 - min(spread * spread, 30.)) * mix(.55, .42, uNight));\n"
            + "  }\n"
            + "  if (uLights.y > 0.) {\n"
            + "    float behind = -2.05 - vP.x;\n"
            + "    c = over(c, vec3(.95, .10, .12), uLights.y * smoothstep(-.15, .15, behind) * exp(-max(behind, 0.) * 1.5 - vP.y * vP.y * 1.4) * .55);\n"
            + "  }\n"
            + "  o = c;\n"
            + "}\n";

    /**
     * Hills around the car, made once in hills(): a smooth, nearly invisible body that hides what is behind it,
     * and over it a fine grid of pixels that shows its shape. Only the directions in view are drawn, side by side.
     */
    private static final int RINGS = 54, SIDES = 480, DOT_RINGS = 120, DOTS = 960;
    /** The part of the circle that can be in view. */
    private static final float VIEW = .36f;
    /** The points are small and the body is fine enough: all but the backdrop is worked out where the points are, not for every pixel. */
    private static final String HILLS_VS = "precision highp float;\n"
            + "layout(location=0) in vec3 aPos; layout(location=1) in float aGlow; uniform mat4 uCamera; uniform float uPixel, uHigh, uTop, uNight, uShow; out mediump vec4 vCol; out mediump float vFar;\n"
            + "void main() {\n"
            + "  gl_Position = uCamera * vec4(aPos, 1.);\n"
            + "  float d = length(aPos.xz), up = clamp(aPos.y / 8.5, 0., 1.), near = smoothstep(18., 40., d), far = smoothstep(60., 108., d);\n"
            + "  near *= smoothstep(-66., 0., uTop - (gl_Position.y / gl_Position.w * .5 + .5) * uHigh / uPixel);\n" // the peaks dissolve only behind the clock and icons at the top
            + "#if DOTS\n"
            + "  gl_PointSize = floor(uPixel * mix(3.4, 2.2, smoothstep(25., 85., d)) + .5);\n"
            + "  gl_Position.z -= .0011 * gl_Position.w;\n" // in front of the body, which is coarser
            + "  vCol = vec4(mix(mix(vec3(.60, .62, .65), vec3(.36, .39, .44), up), mix(vec3(.21, .235, .285), vec3(.66, .74, .90), up), uNight), uShow * near * aGlow * mix(.30, .95, sqrt(up)) * (1. - .75 * far));\n"
            + "#else\n"
            + "  vCol = vec4(mix(mix(vec3(.925, .930, .935), vec3(.862, .870, .880), up), mix(vec3(.031, .035, .044), vec3(.054, .062, .080), up), uNight), uShow * near); vFar = .25 + .55 * far;\n"
            + "#endif\n"
            + "}\n";
    private static final String HILLS_FS = "precision mediump float;\nin vec4 vCol; in float vFar; out vec4 o;\n" + BACKDROP
            + "void main() {\n"
            + "#if DOTS\n"
            + "  o = vCol;\n"
            + "#else\n"
            + "  o = vec4(mix(vCol.rgb, backdrop(gl_FragCoord.xy), vFar), vCol.a);\n"
            + "#endif\n"
            + "}\n";

    private Model model;
    private final RoadScene road = new RoadScene();
    final Roadside beside = new Roadside();
    private final Streets streets = new Streets();
    private final Gantry gantry = new Gantry();
    /** Rings nearer than this lie under the soft edge of the hills and cannot be seen, metres. */
    private static final float HILLS_FROM = 18;
    private int hills, dots, floor, back, vao, backTable, studioTable, bodyVao, dotVao, bodyRings, dotRings;
    /** The programs for the car: on the floor in front, and mirrored in it. */
    private final int[][] car = new int[2][4];
    /** For what works out its points by itself. */
    static int emptyVao;
    private final java.nio.FloatBuffer table = ByteBuffer.allocateDirect(BACK_WIDE * BACK_HIGH * 12).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
    private final java.nio.FloatBuffer mirrored = ByteBuffer.allocateDirect(STUDIO_WIDE * STUDIO_HIGH * 12).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[] tableOf = new float[9];
    private float studioOf = -1;
    /** The solid parts of the car in the order they are drawn: what hides others first. */
    private Model.Node[] order;
    private final float[] projection = new float[16], camera = new float[16], view = new float[16];
    private final float[] eye = new float[3];
    private final float[] top = new float[3], mid = new float[3], low = new float[3];

    /** Milliseconds for one picture of the showroom with all that belongs to it, on the surface as it is now. */
    float measure(int width, int height) {
        Quality before = Quality.now;
        Quality.now = new Quality(Quality.HIGH);
        Frame f = new Frame();
        f.width = f.panelLeft = f.left = width;
        f.left = 0;
        f.height = height;
        f.scale = Theme.scale;
        f.bar = f.inset = Math.round(Screen.bar * Theme.scale);
        f.yaw = CarCamera.PARK_YAW;
        f.pitch = CarCamera.PARK_PITCH;
        f.distance = CarCamera.parkDistance(f);
        long least = Long.MAX_VALUE;
        for (int i = 0; i < 7; i++) {
            long began = System.nanoTime();
            f.yaw += 2;
            draw(f);
            GLES30.glFinish();
            GLES30.glReadPixels(0, 0, 1, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, one); // some drivers finish only what is asked for
            if (i > 1) least = Math.min(least, System.nanoTime() - began); // the first ones get things ready
        }
        Quality.now = before;
        return least / 1e6f;
    }

    private final ByteBuffer one = ByteBuffer.allocateDirect(4);

    void create(Model m) {
        model = m;
        for (int i = 0; i < 2; i++) for (int k = BODY; k <= (i == 0 ? INNER : GLASS); k++) car[i][k] = program(CAR_VS, CAR_FS, "KIND " + k, "MIRROR " + i);
        floor = program(FLOOR_VS, FLOOR_FS);
        back = program(QUAD_VS, BACK_FS);
        hills = program(HILLS_VS, HILLS_FS, "DOTS 0");
        dots = program(HILLS_VS, HILLS_FS, "DOTS 1");
        road.create();
        beside.create();
        streets.create();
        gantry.create();
        int[] id = new int[1];
        GLES30.glGenVertexArrays(1, id, 0);
        emptyVao = id[0];
        put(m);
        hills();
        backTable = table();
        studioTable = table();
        tableOf[0] = studioOf = -1;
        warm();
    }

    /** What the car's shape takes up in the graphics chip, to give it back when another car comes. */
    private final int[] shape = new int[2];

    /** Another car takes the place of the one that stands there. */
    void swap(Model m) {
        GLES30.glDeleteVertexArrays(1, new int[]{vao}, 0);
        GLES30.glDeleteBuffers(2, shape, 0);
        put(m);
    }

    private void put(Model m) {
        model = m;
        int[] id = new int[2];
        GLES30.glGenVertexArrays(1, id, 0);
        vao = id[0];
        GLES30.glGenBuffers(2, shape, 0);
        System.arraycopy(shape, 0, id, 0, 2);
        GLES30.glBindVertexArray(vao);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, m.vertices.capacity(), rewound(m.vertices), GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, id[1]);
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.indices.capacity(), rewound(m.indices), GLES30.GL_STATIC_DRAW);
        for (int i = 0; i < 5; i++) GLES30.glEnableVertexAttribArray(i);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0);
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_BYTE, true, 24, 12);
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_UNSIGNED_BYTE, true, 24, 15);
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_UNSIGNED_BYTE, true, 24, 16);
        GLES30.glVertexAttribPointer(4, 3, GLES30.GL_UNSIGNED_BYTE, true, 24, 20);
        GLES30.glBindVertexArray(0);
        order = m.nodes.clone();
        java.util.Arrays.sort(order, (a, b) -> a.inside != b.inside ? a.inside ? 1 : -1 : a.material == Model.LAMP != (b.material == Model.LAMP) ? a.material == Model.LAMP ? 1 : -1 : b.count - a.count);
    }

    /**
     * The driver of the graphics chip gets a program ready only when something is first drawn with it. That is done here, behind the opening,
     * for all that the showroom does not show; otherwise it would hold up the first drive in the middle of its first turn.
     */
    private void warm() {
        Frame f = new Frame();
        f.width = f.height = 64;
        f.split = f.drive = f.head = 1;
        f.pitch = CarCamera.DRIVE_PITCH;
        f.distance = CarCamera.DRIVE_DISTANCE;
        draw(f);
    }

    /** A picture for a table of colours, between whose places it passes softly. */
    private static int table() {
        int[] id = new int[1];
        GLES30.glGenTextures(1, id, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        return id[0];
    }

    // ---- the hills, once

    private static float fract(float v) { return v - (float) Math.floor(v); }

    private static float hash(float x, float y) {
        x = fract(x * .1031f);
        y = fract(y * .1030f);
        float d = x * (y + 33.33f) + y * (x + 33.33f);
        x += d;
        y += d;
        return fract((x + y) * x);
    }

    private static float noise(float x, float y) {
        float i = (float) Math.floor(x), j = (float) Math.floor(y), f = x - i, g = y - j;
        f = f * f * (3 - 2 * f);
        g = g * g * (3 - 2 * g);
        return Mat.lerp(Mat.lerp(hash(i, j), hash(i + 1, j), f), Mat.lerp(hash(i, j + 1), hash(i + 1, j + 1), f), g);
    }

    private static float ridge(float x, float y) {
        float n = noise(x, y) * 2 - 1;
        return 1 - (float) Math.sqrt(n * n + .012f);
    }

    private static float step(float a, float b, float v) {
        v = Mat.clamp((v - a) / (b - a), 0, 1);
        return v * v * (3 - 2 * v);
    }

    /** The ground at a part of the full circle and between the innermost ring (0) and the outermost (1). */
    private static void ground(java.nio.FloatBuffer to, float turn, float ring) {
        double a = turn * 2 * Math.PI;
        float d = 15 * (float) Math.pow(7, ring), x = (float) Math.cos(a) * d, z = (float) Math.sin(a) * d, u = x + 200, v = z + 200;
        float peak = ridge(u * .052f, v * .052f), h = peak * peak * (3 + 8.5f * noise(u * .027f + 3, v * .027f + 3)) + ridge(u * .14f, v * .14f) * 1.3f * peak;
        to.put(x).put(step(20, 58, d) * h * Mat.lerp(.62f, .92f, step(45, 100, d))).put(z);
    }

    /** The first ring of n that can be seen. */
    private static int seen(int n) { return (int) (n * Math.log(HILLS_FROM / 15) / Math.log(7)); }

    private static java.nio.FloatBuffer floats(int n) { return ByteBuffer.allocateDirect(n * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(); }

    private void hills() {
        int from = seen(RINGS), rings = RINGS + 1 - from, dotFrom = seen(DOT_RINGS);
        java.nio.FloatBuffer body = floats(SIDES * rings * 3), dots = floats(DOTS * (DOT_RINGS - dotFrom) * 4);
        for (int s = 0; s < SIDES; s++) for (int r = from; r <= RINGS; r++) ground(body, s / (float) SIDES, r / (float) RINGS);
        for (int s = 0; s < DOTS; s++) for (int r = dotFrom; r < DOT_RINGS; r++) {
            ground(dots, (s + .5f * (r % 2)) / DOTS, r / (float) DOT_RINGS);
            dots.put(.72f + .28f * hash(s, r));
        }
        java.nio.ShortBuffer faces = ByteBuffer.allocateDirect(SIDES * (rings - 1) * 12).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer();
        for (int s = 0; s < SIDES; s++) for (int r = 0; r < rings - 1; r++) {
            int a = s * rings + r, b = (s + 1) % SIDES * rings + r;
            faces.put((short) a).put((short) (a + 1)).put((short) b).put((short) (a + 1)).put((short) (b + 1)).put((short) b);
        }
        bodyRings = rings - 1;
        dotRings = DOT_RINGS - dotFrom;
        int[] v = new int[2], b = new int[3];
        GLES30.glGenVertexArrays(2, v, 0);
        GLES30.glGenBuffers(3, b, 0);
        bodyVao = v[0];
        dotVao = v[1];
        for (int i = 0; i < 2; i++) {
            java.nio.FloatBuffer data = i == 0 ? body : dots;
            data.rewind();
            GLES30.glBindVertexArray(v[i]);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[i]);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.capacity() * 4, data, GLES30.GL_STATIC_DRAW);
            GLES30.glEnableVertexAttribArray(0);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, i == 0 ? 12 : 16, 0);
            if (i == 0) continue;
            GLES30.glEnableVertexAttribArray(1);
            GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, 16, 12);
        }
        GLES30.glBindVertexArray(bodyVao);
        faces.rewind();
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, b[2]);
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, faces.capacity() * 2, faces, GLES30.GL_STATIC_DRAW);
        GLES30.glBindVertexArray(0);
    }

    /** The hills that can be in view: a part of the circle, which may go over its end. */
    private void hills(Frame f, int x, int w, int h) {
        GLES30.glEnable(GLES30.GL_BLEND);
        double first = Math.atan2(-eye[2], -eye[0]) / (2 * Math.PI) - VIEW / 2 + 1;
        hills(hills, f, x, w, h);
        GLES30.glBindVertexArray(bodyVao);
        int from = (int) (first * SIDES) % SIDES, n = (int) (SIDES * VIEW), one = Math.min(n, SIDES - from), each = bodyRings * 6;
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, one * each, GLES30.GL_UNSIGNED_SHORT, from * each * 2);
        if (one < n) GLES30.glDrawElements(GLES30.GL_TRIANGLES, (n - one) * each, GLES30.GL_UNSIGNED_SHORT, 0);
        hills(dots, f, x, w, h);
        GLES30.glBindVertexArray(dotVao);
        from = (int) (first * DOTS) % DOTS;
        n = (int) (DOTS * VIEW);
        one = Math.min(n, DOTS - from);
        int step = Quality.now.dots;
        if (step == 1) {
            GLES30.glDrawArrays(GLES30.GL_POINTS, from * dotRings, one * dotRings);
            if (one < n) GLES30.glDrawArrays(GLES30.GL_POINTS, 0, (n - one) * dotRings);
        } else for (int i = from + from % step; i < from + n; i += step) GLES30.glDrawArrays(GLES30.GL_POINTS, i % DOTS * dotRings, dotRings); // DOTS is even, so the same rows stay

        GLES30.glDisable(GLES30.GL_BLEND);
    }

    private void hills(int p, Frame f, int x, int w, int h) {
        GLES30.glUseProgram(p);
        backdrop(p, x, w, h);
        set(p, "uCamera", camera);
        set(p, "uNight", f.night);
        set(p, "uShow", 1 - Mat.clamp(f.drive * 2, 0, 1));
        set(p, "uPixel", f.scale);
        set(p, "uTop", f.high() + f.below / f.scale);
        set(p, "uHigh", f.height);
    }

    private static float strip(float v, float at, float w) { return step(w + .10f, w - .02f, Math.abs(v - at)); }

    /**
     * An invisible studio, which the paint mirrors: soft ceiling, two long light strips over the car, dark walls. By day its floor is bright, and between
     * floor and ceiling runs the dark line that gives black paint its shape. Looking it up takes the graphics chip a tenth of the time of working it out for each pixel.
     */
    private final float[] twin = new float[16], twinEye = new float[3];

    private void mirrored(float night) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + STUDIO_UNIT);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, studioTable);
        if (studioOf != night) {
            studioOf = night;
            mirrored.rewind();
            for (int j = 0; j < STUDIO_HIGH; j++) {
                float y = (j + .5f) / STUDIO_HIGH * 2 - 1, high = step(.04f, .22f, y), day = step(.02f, y > .06f ? .85f : .5f, Math.abs(y - .06f)), dark = step(-.1f, .9f, y);
                for (int i = 0; i < STUDIO_WIDE; i++) {
                    float t = (i + .5f) / STUDIO_WIDE, side = t / (1 - t), lights = high == 0 ? 0 : (strip(side, 1.25f, .30f) + .55f * strip(side, 0, .22f)) * high;
                    for (int c = 0; c < 3; c++) mirrored.put(Mat.lerp(Mat.lerp(DAY_WALL[c], y > .06f ? DAY_CEILING[c] : DAY_FLOOR[c], day) + lights * DAY_LIGHTS[c],
                            Mat.lerp(NIGHT_WALL[c], NIGHT_CEILING[c], dark) + lights * NIGHT_LIGHTS[c], night));
                }
            }
            mirrored.rewind();
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGB16F, STUDIO_WIDE, STUDIO_HIGH, 0, GLES30.GL_RGB, GLES30.GL_FLOAT, mirrored);
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
    }

    private static final float[] DAY_WALL = {.10f, .12f, .15f}, DAY_CEILING = {.62f, .69f, .79f}, DAY_FLOOR = {.74f, .77f, .81f}, DAY_LIGHTS = {1.15f, 1.18f, 1.22f},
            NIGHT_WALL = {.03f, .036f, .05f}, NIGHT_CEILING = {.17f, .20f, .27f}, NIGHT_LIGHTS = {1.05f, 1.10f, 1.18f};

    /** The colours behind everything as a small table: across from one width left of the picture to its right end, up to a tenth above it. */
    private void studio() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + BACK_UNIT);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, backTable);
        boolean same = true;
        for (int i = 0; i < 9; i++) {
            float v = i < 3 ? top[i] : i < 6 ? mid[i - 3] : low[i - 6];
            same &= tableOf[i] == v;
            tableOf[i] = v;
        }
        if (!same) {
            table.rewind();
            for (int j = 0; j < BACK_HIGH; j++) {
                float y = (j + .5f) / BACK_HIGH * 1.1f - .52f, up = step(-.34f, .2f, y), out = y > 0 ? step(0, .5f, y) : step(0, .34f, -y);
                for (int i = 0; i < BACK_WIDE; i++) {
                    float x = (i + .5f) / BACK_WIDE * 2 - 1.5f, glow = .35f + .65f * (float) Math.exp(-x * x * 6);
                    for (int c = 0; c < 3; c++) table.put(Mat.lerp(Mat.lerp(low[c], top[c], up), Mat.lerp(mid[c], y > 0 ? top[c] : low[c], out), glow));
                }
            }
            table.rewind();
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGB16F, BACK_WIDE, BACK_HIGH, 0, GLES30.GL_RGB, GLES30.GL_FLOAT, table);
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
    }

    private static ByteBuffer rewound(ByteBuffer b) { b.position(0); return b; }

    private static float[] rgb(int color) { return new float[]{Edges.channel(color, 0), Edges.channel(color, 1), Edges.channel(color, 2)}; }

    /** Colour at the upper edge, one channel. */
    static float top(int i, float night, float drive) {
        return Mat.lerp(Mat.lerp(DAY[0][i], NIGHT[0][i], night), Mat.lerp(DAY_PANEL[i], NIGHT_PANEL[i], night), drive);
    }

    void draw(Frame f) {
        if (beside.arrives()) warm(); // into this picture, which is only then begun
        float k = f.drive;
        int x = f.at(), w = f.across(), h = f.room();
        GLES30.glClearColor(Mat.lerp(DAY_PANEL[0], NIGHT_PANEL[0], f.night), Mat.lerp(DAY_PANEL[1], NIGHT_PANEL[1], f.night), Mat.lerp(DAY_PANEL[2], NIGHT_PANEL[2], f.night), 1);
        if (f.left >= f.width) { // nothing but map
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            return;
        }
        GLES30.glViewport(0, 0, f.width, f.height);
        for (int i = 0; i < 3; i++) {
            float flat = Mat.lerp(DAY_PANEL[i], NIGHT_PANEL[i], f.night);
            top[i] = top(i, f.night, k);
            mid[i] = Mat.lerp(Mat.lerp(DAY[1][i], NIGHT[1][i], f.night), flat, k);
            low[i] = Mat.lerp(Mat.lerp(DAY[2][i], NIGHT[2][i], f.night), flat, k);
        }
        studio();
        mirrored(f.night);
        CarCamera.matrix(f, w, h, projection, view, camera, eye);
        spread(f, camera);
        under = f.below;
        model.pose(f.open, f.road / Vehicle.now.wheel, f.steer);
        boolean road = k > .5f;

        GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glDepthMask(true);
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT | GLES30.GL_COLOR_BUFFER_BIT);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glViewport(x, 0, w, f.height);
        // What is in front comes first, so that nothing is painted behind the car only to be covered.
        parts(f, x, w, h, 1, false);
        if (!road && Quality.now.mirror && wet(f) > 0) {
            parts(f, x, w, h, -1, false);
            parts(f, x, w, h, -1, true);
        }
        GLES30.glDepthFunc(GLES30.GL_LEQUAL);
        GLES30.glDepthMask(false);
        GLES30.glViewport(0, 0, f.width, f.height);
        if (f.split >= 1 && f.left > UNDER) { // the map covers all that lies beyond its edge
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
            GLES30.glScissor(f.flip ? 0 : f.left - UNDER, 0, f.width - f.left + UNDER, f.height);
        } else if (f.tall && f.mapped >= 1) { // or above it
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
            GLES30.glScissor(0, 0, f.width, Math.min(f.height, f.height - f.bar - f.deep + UNDER));
        }
        GLES30.glBindVertexArray(emptyVao);
        GLES30.glUseProgram(back);
        backdrop(back, x, w, h);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
        GLES30.glDepthFunc(GLES30.GL_LESS);
        GLES30.glDepthMask(true);
        GLES30.glViewport(x, 0, w, f.height);
        if (!road && f.above < .7f) hills(f, x, w, h);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE);
        GLES30.glDepthMask(false);
        GLES30.glBindVertexArray(emptyVao);
        float[] way = camera, at = eye;
        if (road && !Country.now.left) { // the road lies there as in a mirror, see Twin
            Twin.camera(camera, way = twin);
            at = twinEye;
            for (int i = 0; i < 3; i++) at[i] = i == 2 ? -eye[i] : eye[i];
        }
        if (road) {
            this.road.lay(f);
            this.road.draw(f, way, x, w, h, beside.lawn());
        }
        GLES30.glUseProgram(floor);
        set(floor, "uCamera", camera);
        set(floor, "uNight", f.night);
        GLES30.glUniform4f(at(floor, "uReach"), f.brake > 0 ? -5.9f : road ? -4.8f : -4.2f, f.head > 0 ? 18 : 4.1f, 2.9f, f.head > 0 ? 8 : 2.9f);
        GLES30.glUniform2f(at(floor, "uLights"), Math.min(f.head, 1.6f), f.brake);
        GLES30.glUniform2f(at(floor, "uCar"), 1 / CarCamera.size[0], 1 / CarCamera.size[2]);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, f.head > 0 ? 6 : 4);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);

        if (road) {
            this.road.walls(f, way, x, w, h);
            streets.draw(f, this.road, way, at, x, w, h);
            beside.draw(f, this.road, way, x, w, h, false);
            // The ground last: where a tree or a house stands before it, nothing has to be painted.
            GLES30.glEnable(GLES30.GL_BLEND);
            GLES30.glDepthMask(false);
            beside.draw(f, this.road, way, x, w, h, true);
            streets.shadows();
            GLES30.glDepthMask(true);
            streets.high();
            gantry.draw(f, this.road, way, h);
        }
        GLES30.glEnable(GLES30.GL_BLEND);
        parts(f, x, w, h, 1, true);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glViewport(0, 0, f.width, f.height);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glBindVertexArray(0);
    }

    /** The picture stays where it is and only continues further up and down, behind the bars there. */
    static void spread(Frame f, float[] camera) {
        float s = f.room() / (float) f.height, up = s - 1 + 2f * f.below / f.height;
        for (int i = 0; i < 16; i += 4) camera[i + 1] = camera[i + 1] * s + camera[i + 3] * up;
    }

    /** See Frame.below, of the picture that is drawn now. */
    private static int under;

    static void backdrop(int p, int x, int w, int h) {
        GLES30.glUniform1i(at(p, "uBack"), BACK_UNIT);
        GLES30.glUniform4f(at(p, "uView"), .5f / w, 1 / (1.1f * h), .5f - .5f * x / w, -under / (1.1f * h));
    }

    /** How far the floor still mirrors the car: it dries with the hills, before the road comes. */
    private static float wet(Frame f) { return 1 - Mat.clamp(f.drive * 2, 0, 1); }

    private void parts(Frame f, int x, int w, int h, float mirror, boolean glass) {
        GLES30.glBindVertexArray(vao);
        boolean shut = true;
        for (float o : f.open) shut &= o == 0;
        float turned = f.lay.yaw * f.drive;
        // The floor mirrors what is above it.
        for (int i = 0; i < 16; i++) floorward[i] = mirror < 0 && i / 4 == 1 ? -camera[i] : camera[i];
        int used = 0;
        for (Model.Node n : glass ? model.nodes : order) { // the panes keep the order in which they show through one another
            if (n.count == 0 || (n.material == Model.WINDOW) != glass || mirror < 0 && n.inside) continue;
            boolean light = n.material == Model.LAMP;
            int p = car[mirror < 0 ? 1 : 0][glass ? GLASS : light ? LIGHT : n.inside && shut ? INNER : BODY];
            if (used != p) {
                used = p;
                GLES30.glUseProgram(p);
                if (mirror < 0) backdrop(p, x, w, h);
                GLES30.glUniform1i(at(p, "uStudio"), STUDIO_UNIT);
                set(p, "uEye", eye);
                set(p, "uNight", f.night);
                set(p, "uSeen", Mat.lerp(.26f, .42f, f.night) * wet(f));
                set(p, "uPaint", f.paint);
            }
            if (light) {
                boolean tail = n.name.endsWith("Tail_Lights"), head = n.name.endsWith("Head_Light");
                set(p, "uLampOn", tail ? f.tail : head ? f.head : n.name.charAt(0) == 'L' ? f.lampLeft : f.lampRight);
                set(p, "uLamp", tail ? RED : head ? WHITE : AMBER);
            }
            float[] world = turned == 0 ? n.world : turned(n.world, turned);
            Mat.mul(place, floorward, world);
            set(p, "uModel", world);
            set(p, "uPlace", place);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, n.count, GLES30.GL_UNSIGNED_INT, n.first * 4);
        }
    }

    /** The camera for what stands on the floor or is mirrored in it, and with a part's own place. */
    private final float[] floorward = new float[16], place = new float[16];
    private final float[] turn = new float[16], turned = new float[16];

    /** With the nose so far to the right, radians. */
    private float[] turned(float[] world, float yaw) {
        java.util.Arrays.fill(turn, 0);
        turn[0] = turn[10] = (float) Math.cos(yaw);
        turn[2] = (float) Math.sin(yaw);
        turn[8] = -turn[2];
        turn[5] = turn[15] = 1;
        Mat.mul(turned, turn, world);
        return turned;
    }

    private static final float[] RED = {1, .13f, .11f}, WHITE = {1, .98f, .93f}, AMBER = {1, .60f, .10f};

    /** Where the uniforms of each program lie: asking the driver every time costs more than setting them. */
    private static java.util.Map<String, Integer>[] places = maps(0);

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Integer>[] maps(int n) { return new java.util.HashMap[n]; }

    static int at(int p, String name) {
        java.util.Map<String, Integer> of = places[p];
        Integer i = of.get(name);
        if (i == null) of.put(name, i = GLES30.glGetUniformLocation(p, name));
        return i;
    }

    static void set(int p, String name, float v) { GLES30.glUniform1f(at(p, name), v); }

    static void set(int p, String name, float[] v) {
        int at = at(p, name);
        if (v.length == 16) GLES30.glUniformMatrix4fv(at, 1, false, v, 0);
        else GLES30.glUniform3f(at, v[0], v[1], v[2]);
    }

    /** Two programs from one text, or more: each with other values for the names it asks for. */
    static int program(String vs, String fs, String... names) {
        String head = "#version 300 es\n";
        for (String n : names) head += "#define " + n + "\n";
        return program(head + vs, head + fs);
    }

    static int program(String vs, String fs) {
        int p = GLES30.glCreateProgram();
        if (p >= places.length) places = java.util.Arrays.copyOf(places, p + 8);
        places[p] = new java.util.HashMap<>();
        GLES30.glAttachShader(p, shader(GLES30.GL_VERTEX_SHADER, vs));
        GLES30.glAttachShader(p, shader(GLES30.GL_FRAGMENT_SHADER, fs));
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("link: " + GLES30.glGetProgramInfoLog(p));
        return p;
    }

    private static int shader(int type, String src) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("shader: " + GLES30.glGetShaderInfoLog(s));
        return s;
    }
}
