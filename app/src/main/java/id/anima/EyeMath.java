package id.anima;

/**
 * How a camera at the car sees the road. A point of its picture is given as it is shown, 0 to 1 from the upper left; one on the road in metres
 * from the car's middle, x to the right and y ahead. Between the two lie the bend of the lens and a homography from four points that the user has laid
 * on their places. No Android classes, so the PC can test it.
 */
final class EyeMath {
    static final int FRONT = 0, REAR = 1, LEFT = 2, RIGHT = 3, COUNT = 4;
    /** The rectangle for the calibration: how far from the car it begins and ends, and half its length; metres. */
    static final float NEAR = .4f, FAR = 2.4f, HALF = 1.25f, HALF_SIDE = 1.5f;

    private EyeMath() { }

    /** Half of what the lens sees from corner to corner, radians. bend 0 to 1. */
    static float half(float bend) { return .01f + Mat.clamp(bend, 0, 1) * 1.42f; }

    /** From the picture to where a lens without a bend would show it, counted from the middle in half diagonals. Beyond the lens' edge: false. */
    static boolean straight(float x, float y, float aspect, float bend, float[] out) {
        float d = (float) Math.hypot(aspect, 1), px = (2 * x - 1) * aspect / d, py = (2 * y - 1) / d, r = (float) Math.hypot(px, py), w = half(bend);
        if (r * w > 1.52f) return false;
        float k = r < 1e-5f ? 1 : (float) Math.tan(r * w) / (w * r);
        out[0] = px * k;
        out[1] = py * k;
        return true;
    }

    /** The other way round. */
    static void bent(float ux, float uy, float aspect, float bend, float[] out) {
        float d = (float) Math.hypot(aspect, 1), r = (float) Math.hypot(ux, uy), w = half(bend), k = r < 1e-5f ? 1 : (float) Math.atan(r * w) / (w * r);
        out[0] = (ux * k * d / aspect + 1) / 2;
        out[1] = (uy * k * d + 1) / 2;
    }

    /**
     * What a camera's picture shows at a place of the frame it is seen in. Both 0 to 1 from the upper left. want: width to height of the frame; what would not fit is
     * cut off evenly. flat: how much of the bend is taken out, 0 to 1.
     */
    static void take(float x, float y, float aspect, float bend, float flat, float want, float[] q) {
        x = .5f + (x - .5f) * Math.min(1, want / aspect);
        y = .5f + (y - .5f) * Math.min(1, aspect / want);
        q[0] = x;
        q[1] = y;
        float rest = bend * (1 - flat);
        if (bend * flat < .001f || !straight(x, y, aspect, rest, q)) return;
        float k = zoom(aspect, bend, rest);
        bent(q[0] * k, q[1] * k, aspect, bend, q);
    }

    /** The other way: where in the frame a point of the camera's picture is seen. False if it is not. */
    static boolean shown(float qx, float qy, float aspect, float bend, float flat, float want, float[] out) {
        out[0] = qx;
        out[1] = qy;
        float rest = bend * (1 - flat);
        if (bend * flat >= .001f) {
            if (!straight(qx, qy, aspect, bend, out)) return false;
            float k = zoom(aspect, bend, rest);
            bent(out[0] / k, out[1] / k, aspect, rest, out);
        }
        out[0] = .5f + (out[0] - .5f) / Math.min(1, want / aspect);
        out[1] = .5f + (out[1] - .5f) / Math.min(1, aspect / want);
        return true;
    }

    /** The upper and the lower edge stay where they are when the bend is taken out. */
    private static float zoom(float aspect, float bend, float rest) {
        float[] a = new float[2], b = new float[2];
        return straight(.5f, 0, aspect, bend, a) && straight(.5f, 0, aspect, rest, b) && b[1] != 0 ? a[1] / b[1] : 1;
    }

    /** The four corners on the road, x and y in turn: far left, far right, near right, near left, as seen by the driver who looks that way; for the sides far front, far rear, near rear, near front. */
    static float[] corners(int eye, float length, float width) {
        float a = eye < LEFT ? length / 2 : width / 2, n = a + NEAR, f = a + FAR;
        switch (eye) {
            case FRONT: return new float[]{-HALF, f, HALF, f, HALF, n, -HALF, n};
            case REAR: return new float[]{-HALF, -f, HALF, -f, HALF, -n, -HALF, -n};
            case LEFT: return new float[]{-f, HALF_SIDE, -f, -HALF_SIDE, -n, -HALF_SIDE, -n, HALF_SIDE};
            default: return new float[]{f, HALF_SIDE, f, -HALF_SIDE, n, -HALF_SIDE, n, HALF_SIDE};
        }
    }

    /** Where a camera usually sits: its place, and which way in the car its picture's right, lower edge and depth point. The rear one shows its picture as a mirror does. */
    static float[][] pose(int eye, float length, float width) {
        float down = (float) Math.toRadians(eye == FRONT ? 34 : eye == REAR ? 38 : 58), c = (float) Math.cos(down), s = (float) Math.sin(down);
        switch (eye) {
            case FRONT: return new float[][]{{0, length / 2, .72f}, {1, 0, 0}, {0, -s, -c}, {0, c, -s}};
            case REAR: return new float[][]{{0, -length / 2, .98f}, {1, 0, 0}, {0, s, -c}, {0, -c, -s}};
            case LEFT: return new float[][]{{-width / 2, .7f, 1.05f}, {0, 1, 0}, {s, 0, -c}, {-c, 0, -s}};
            default: return new float[][]{{width / 2, .7f, 1.05f}, {0, -1, 0}, {-s, 0, -c}, {c, 0, -s}};
        }
    }

    /** Where such a camera would show the four corners: the beginning for the user, and what a played car sees. */
    static float[] usual(int eye, float length, float width, float aspect, float bend) {
        float[] g = corners(eye, length, width), out = new float[8], q = new float[2];
        float[][] p = pose(eye, length, width);
        for (int i = 0; i < 4; i++) {
            float dx = g[2 * i] - p[0][0], dy = g[2 * i + 1] - p[0][1], dz = -p[0][2];
            float x = dx * p[1][0] + dy * p[1][1] + dz * p[1][2], y = dx * p[2][0] + dy * p[2][1] + dz * p[2][2], z = dx * p[3][0] + dy * p[3][1] + dz * p[3][2];
            float flat = (float) Math.hypot(x, y), w = half(bend), k = flat < 1e-5f ? 0 : (float) Math.tan(Math.min(1.5f, Math.atan2(flat, z))) / (w * flat);
            bent(x * k, y * k, aspect, bend, q);
            out[2 * i] = q[0];
            out[2 * i + 1] = q[1];
        }
        return out;
    }

    /** From the road to the straight picture; null if the four points cannot be right: three in one line, or crossed. */
    static float[] road(int eye, float[] spots, float aspect, float bend, float length, float width) {
        float[] to = new float[8], q = new float[2];
        for (int i = 0; i < 4; i++) {
            if (!straight(spots[2 * i], spots[2 * i + 1], aspect, bend, q)) return null;
            to[2 * i] = q[0];
            to[2 * i + 1] = q[1];
        }
        if (!convex(to)) return null;
        return homography(corners(eye, length, width), to);
    }

    private static boolean convex(float[] p) {
        int turns = 0;
        for (int i = 0; i < 4; i++) {
            int a = 2 * i, b = 2 * ((i + 1) % 4), c = 2 * ((i + 2) % 4);
            float t = (p[b] - p[a]) * (p[c + 1] - p[b + 1]) - (p[b + 1] - p[a + 1]) * (p[c] - p[b]);
            if (Math.abs(t) < 1e-5f) return false;
            turns += t > 0 ? 1 : -1;
        }
        return Math.abs(turns) == 4;
    }

    /** The nine numbers that lead four points to four others; null if there are none. */
    static float[] homography(float[] from, float[] to) {
        double[][] m = new double[8][9];
        for (int i = 0; i < 4; i++) {
            double x = from[2 * i], y = from[2 * i + 1], u = to[2 * i], v = to[2 * i + 1];
            m[2 * i] = new double[]{x, y, 1, 0, 0, 0, -u * x, -u * y, u};
            m[2 * i + 1] = new double[]{0, 0, 0, x, y, 1, -v * x, -v * y, v};
        }
        for (int c = 0; c < 8; c++) {
            int best = c;
            for (int r = c + 1; r < 8; r++) if (Math.abs(m[r][c]) > Math.abs(m[best][c])) best = r;
            if (Math.abs(m[best][c]) < 1e-9) return null;
            double[] row = m[best];
            m[best] = m[c];
            m[c] = row;
            for (int r = 0; r < 8; r++) if (r != c) {
                double k = m[r][c] / row[c];
                if (k != 0) for (int i = c; i < 9; i++) m[r][i] -= k * row[i];
            }
        }
        float[] h = new float[9];
        for (int i = 0; i < 8; i++) h[i] = (float) (m[i][8] / m[i][i]);
        h[8] = 1;
        // Which side of the camera the road lies on: in front of it the third number has to be above 0.
        if (h[6] * from[0] + h[7] * from[1] + 1 < 0) for (int i = 0; i < 9; i++) h[i] = -h[i];
        return h;
    }

    /** Where the picture shows a place on the road; false if behind the camera. */
    static boolean see(float[] h, float x, float y, float aspect, float bend, float[] out) {
        float w = h[6] * x + h[7] * y + h[8];
        if (w < 1e-3f) return false;
        bent((h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w, aspect, bend, out);
        return true;
    }

    /**
     * Where the car's corner comes to while it goes back or ahead with the wheels turned like this: at way metres from its bumper. side -1 left, 1 right;
     * wheel: degrees of the steering wheel, left is positive.
     */
    static void path(boolean rear, float side, float way, float wheel, float length, float width, float[] out) {
        float base = length * .61f, axle = -length * .30f, turned = (float) Math.toRadians(Mat.clamp(wheel / 15.5f, -36, 36)), x = side * width / 2, y = rear ? -length / 2 : length / 2;
        if (Math.abs(turned) < .01f) {
            out[0] = x;
            out[1] = y + (rear ? -way : way);
            return;
        }
        double radius = -base / Math.tan(turned); // its middle lies beside the rear axle; to the right is positive
        double a = (rear ? -way : way) / radius, cx = radius, dx = x - cx, dy = y - axle;
        out[0] = (float) (cx + dx * Math.cos(a) + dy * Math.sin(a));
        out[1] = (float) (axle - dx * Math.sin(a) + dy * Math.cos(a));
    }
}
