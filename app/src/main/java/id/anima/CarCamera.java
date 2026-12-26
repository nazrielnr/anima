package id.anima;

/**
 * Where the camera stands. Yaw 0 looks from straight behind the car, 90 from its right side, 180
 * from the front. Used by the GL thread to draw and by the UI thread to place the part labels.
 */
final class CarCamera {
    static final float PARK_YAW = 142, PARK_PITCH = 7f;
    static final float DRIVE_YAW = 0, DRIVE_PITCH = 21, DRIVE_DISTANCE = 21.5f;
    /** From above, with the nose up; and how many metres of the road around the car are seen then. */
    static final float ABOVE_YAW = 0, ABOVE_PITCH = 89, AROUND = 2.5f;
    static final float MIN_PITCH = 3, MAX_PITCH = 78, MIN_ZOOM = .62f, MAX_ZOOM = 1.5f;

    /** How far the car moves to the right when it has the whole screen, as a part of half its width. */
    private static final float ASIDE = .3f;

    /** Without cards the car comes down into the middle of its part, and nearer. */
    private static final float LOWER = .17f, NEARER = .13f;

    /** In a narrow panel it stands further back instead, so that the lanes beside the car can be seen. */
    private static final float BACK = .22f;

    /** So near that the car just fills the space above the cards, metres. */
    private static final float NEAREST = 10.4f;

    /** Vertical field of view, degrees: a long lens keeps the car's proportions natural. */
    private static final float FOV = 26;

    /** Degrees that it looks further up while there are signs over the road; and metres above the car's middle where the road leads below another one: the camera has to fit below it too, however far back it stands; and below a sign, which hangs lower than a bridge. */
    private static final float LOOKS_UP = 6, BELOW = 3.35f, BELOW_SIGN = 2.2f;

    /** Half the car's length and width with mirrors, metres, and what stays free at each side of it, pixels. */
    private static final float LONG = 2.13f, BROAD = 1.07f, FREE = 34;
    /** How much longer, higher and broader the car is than the one for which all this was measured; CarView sets it with the model. */
    static volatile float[] size = {1, 1, 1};
    private static final float HIGH = 1.76f;

    static void car(float[] reach) { size = new float[]{Mat.clamp(reach[0] / LONG, .6f, 1.6f), Mat.clamp(reach[1] / HIGH, .6f, 1.6f), Mat.clamp(reach[2] / BROAD, .7f, 1.4f)}; }

    /** Between the layouts the car gets smaller evenly with the way of the map's edge, so that it goes straight from place to place. */
    static float parkDistance(CarScene.Frame f) {
        if (f.width == 0) return NEAREST;
        return 1 / Mat.lerp(1 / fit(f, f.width), 1 / fit(f, f.width - f.panelLeft), Mat.clamp(f.split, 0, 1));
    }

    /** Far enough that the car fits a part of the screen of this width, from whichever side it is seen. */
    private static float fit(CarScene.Frame f, int across) {
        double yaw = Math.toRadians(f.yaw), round = 1.4; // its corners are round, so it is less wide than a box
        float[] car = size;
        double half = Math.pow(Math.pow(LONG * car[0] * Math.abs(Math.sin(yaw)), round) + Math.pow(BROAD * car[2] * Math.abs(Math.cos(yaw)), round), 1 / round);
        double narrow = BROAD * car[2] + half / Math.tan(Math.toRadians(FOV / 2)) * (f.height - f.inset) / (across - 2 * FREE * f.scale);
        double near = NEAREST * Math.max(1, .5 * car[1] + .5 * car[0]) * free(USUAL) / free(f.high());
        return (float) Math.pow(Math.pow(near, 8) + Math.pow(narrow, 8), .125);
    }

    /** The height of the car's part for which all distances here were found, and what part of a height the cards leave free. */
    private static final float USUAL = 728;
    private static float free(float high) { return Mat.clamp((high - CardPainter.HEIGHT - 20) / high, .2f, 1); }

    /** The car's own length and breadth without its mirrors, metres. */
    static float length() { return 2 * LONG * size[0]; }
    static float breadth() { return 1.82f * size[2]; }

    /** From above: how far away it has to be for its sills to be as large as the frame says. */
    static float aboveDistance(CarScene.Frame f) { return (f.height - f.inset) / (2 * f.metre * (float) Math.tan(Math.toRadians(FOV / 2))) + .1f; }

    static void matrix(CarScene.Frame f, int w, int h, float[] projection, float[] view, float[] camera, float[] eye) {
        double yaw = Math.toRadians(f.yaw), pitch = Math.toRadians(Math.max(MIN_PITCH, f.pitch - LOOKS_UP * Math.max(Mat.smooth(f.lay.look), Mat.smooth(f.lay.under)) * f.drive));
        // From behind, look past the car so the road ahead fills the panel. Only from nearly behind: seen from the side it would push the car across the screen.
        float from = (float) Math.max(0, Math.cos(yaw)), behind = from * from * from * f.drive;
        float cx = 2.6f * behind, cy = .78f - .35f * behind, narrow = 1 - Mat.smooth(Mat.clamp((w / (float) h - .72f) / .75f, 0, 1)), distance = f.distance * (1 + (BACK * narrow - NEARER * f.free()) * f.drive);
        pitch = Mat.lerp((float) pitch, (float) Math.min(pitch, Math.asin(Math.min(1, Mat.lerp(BELOW, BELOW_SIGN, Mat.smooth(f.lay.sign)) / distance))), Mat.smooth(f.lay.under) * f.drive);
        eye[0] = cx - (float) (Math.cos(yaw) * Math.cos(pitch)) * distance;
        eye[1] = cy + (float) Math.sin(pitch) * distance;
        eye[2] = (float) (Math.sin(yaw) * Math.cos(pitch)) * distance;
        Mat.perspective(projection, FOV, w / (float) h, .5f, 160);
        // Beside the small map, in the middle of what it leaves free; counted from the edge's exact place.
        float lift = Mat.clamp(USUAL / f.high(), .3f, 1.7f), aside = f.tall ? 0 : ASIDE * f.aside(), exact = f.left < f.panelLeft ? w - f.slip : w;
        projection[8] = (1 - 2 * (f.slip + (.5f + aside / 2) * exact) / w) * (f.flip ? -1 : 1);
        projection[9] = -Mat.lerp(.20f, .11f, f.drive) * lift + Mat.lerp(LOWER, .11f, f.drive) * lift * f.free(); // above the cards
        projection[8] += 2 * f.asideBy / w * (f.flip ? -1 : 1);
        projection[9] += 2 * f.down / h;
        if (f.above > 0) { // the middle of the car goes to its place there
            projection[8] = Mat.lerp(projection[8], (1 - 2 * (f.midX - f.left) / w) * (f.flip ? -1 : 1), f.above);
            projection[9] = Mat.lerp(projection[9], 2 * f.midY / h - 1, f.above);
        }
        Mat.lookAt(view, eye[0], eye[1], eye[2], cx, cy, 0);
        Mat.mul(camera, projection, view);
    }

    /** The camera of this picture, for project. */
    static void look(CarScene.Frame f, float[] camera) {
        matrix(f, f.across(), f.height - f.inset, new float[16], new float[16], camera, new float[3]);
    }

    /** Position of a point on the car, in pixels from the lower edge of the top bar. c: see look. False if behind the camera. */
    static boolean project(CarScene.Frame f, float[] c, float x, float y, float z, float[] out) {
        int left = f.at(), w = f.across(), h = f.height - f.inset;
        float cw = c[3] * x + c[7] * y + c[11] * z + c[15];
        if (cw <= 0) return false;
        out[0] = left + ((c[0] * x + c[4] * y + c[8] * z + c[12]) / cw * .5f + .5f) * w;
        out[1] = (.5f - (c[1] * x + c[5] * y + c[9] * z + c[13]) / cw * .5f) * h;
        return true;
    }

    private static final float[] MATRIX = new float[16], SPARE = new float[16], EYE = new float[3], SPOT = new float[2];

    /**
     * How the standing car makes way for a card (left, top, width, height, from the corner of the screen) without getting smaller: a little down, as far as
     * there is room above what lies at floor, and if that is not enough and aside allows it, to the left. out: to the left, down.
     */
    static void clear(CarScene.Frame f, float[] card, float floor, float aside, float[] out) {
        float below = card[1] + card[3] + 10 - f.inset, from = card[0] - 10;
        unmoved(f);
        float high = Float.MAX_VALUE, low = 0;
        for (int i = 0; i < 12; i++) if (corner(f, i)) {
            if (SPOT[0] > from) high = Math.min(high, SPOT[1]);
            low = Math.max(low, SPOT[1]);
        }
        out[1] = Mat.clamp(Math.min(below - high, floor - low), 0, MOST_DOWN);
        out[0] = 0;
        if (aside > 0) for (int i = 0; i < 12; i++) if (corner(f, i) && SPOT[1] + out[1] < below) out[0] = Math.max(out[0], SPOT[0] - from);
        out[0] = Math.min(out[0], MOST_ASIDE) * aside;
        out[2] = 1;
    }

    /** The same while the car's condition is looked at: into the middle between two edges, by its breadth or by its height, and only a little smaller where it has to be. out[2]: how large. */
    static void into(CarScene.Frame f, float from, float to, boolean across, float[] out) {
        int k = across ? 0 : 1;
        float least = Float.MAX_VALUE, most = 0;
        unmoved(f);
        for (int i = 0; i < 12; i++) if (corner(f, i)) {
            least = Math.min(least, SPOT[k]);
            most = Math.max(most, SPOT[k]);
        }
        out[2] = Mat.clamp((to - from) / Math.max(1, most - least), LEAST, 1);
        float distance = f.distance;
        f.distance /= out[2];
        unmoved(f);
        f.distance = distance;
        least = Float.MAX_VALUE;
        most = 0;
        for (int i = 0; i < 12; i++) if (corner(f, i)) {
            least = Math.min(least, SPOT[k]);
            most = Math.max(most, SPOT[k]);
        }
        out[k] = ((from + to) - (least + most)) / (across ? -2 : 2);
        out[1 - k] = 0;
    }

    /** Where the room for the car begins beside the small map. */
    static float begins(CarScene.Frame f) { return f.tall ? 0 : f.left + ASIDE * f.aside() * f.across(); }

    /** Its picture as it is when nothing is in its way. */
    private static void unmoved(CarScene.Frame f) {
        float left = f.asideBy, down = f.down;
        f.asideBy = f.down = 0;
        matrix(f, f.across(), f.height - f.inset, SPARE, VIEW, MATRIX, EYE);
        f.asideBy = left;
        f.down = down;
    }

    private static final float MOST_DOWN = 110, MOST_ASIDE = 130, LEAST = .72f;
    private static final float[] VIEW = new float[16];

    /** The car as a flat body with a shorter roof on it: eight corners and four. */
    private static boolean corner(CarScene.Frame f, int i) {
        float half = length() / 2, wide = breadth() / 2, x = i < 8 ? (i & 1) == 0 ? half : -half : (i & 1) == 0 ? half * .3f : -half * .9f, y = i < 4 ? 0 : i < 8 ? .62f * HIGH * size[1] : HIGH * size[1];
        if (!project(f, MATRIX, x, y, (i & 2) == 0 ? wide : -wide, SPOT)) return false;
        if (f.flip) SPOT[0] = f.width - SPOT[0]; // as the layout counts
        return true;
    }

    private CarCamera() { }
}
