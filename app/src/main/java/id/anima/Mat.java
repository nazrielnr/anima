package id.anima;

/** Column-major 4x4 matrices. Kept free of Android classes so the PC preview runs the same code. */
final class Mat {
    static float[] identity() {
        float[] m = new float[16];
        m[0] = m[5] = m[10] = m[15] = 1;
        return m;
    }

    static void mul(float[] out, float[] a, float[] b) {
        for (int c = 0; c < 4; c++)
            for (int r = 0; r < 4; r++) {
                float s = 0;
                for (int k = 0; k < 4; k++) s += a[k * 4 + r] * b[c * 4 + k];
                out[c * 4 + r] = s;
            }
    }

    /** Translation times unit quaternion (x y z w). */
    static void trs(float[] m, float tx, float ty, float tz, float x, float y, float z, float w) {
        m[0] = 1 - 2 * (y * y + z * z); m[1] = 2 * (x * y + z * w); m[2] = 2 * (x * z - y * w); m[3] = 0;
        m[4] = 2 * (x * y - z * w); m[5] = 1 - 2 * (x * x + z * z); m[6] = 2 * (y * z + x * w); m[7] = 0;
        m[8] = 2 * (x * z + y * w); m[9] = 2 * (y * z - x * w); m[10] = 1 - 2 * (x * x + y * y); m[11] = 0;
        m[12] = tx; m[13] = ty; m[14] = tz; m[15] = 1;
    }

    static void perspective(float[] m, float fovYDeg, float aspect, float near, float far) {
        float f = (float) (1 / Math.tan(Math.toRadians(fovYDeg) / 2));
        java.util.Arrays.fill(m, 0);
        m[0] = f / aspect;
        m[5] = f;
        m[10] = (far + near) / (near - far);
        m[11] = -1;
        m[14] = 2 * far * near / (near - far);
    }

    static void lookAt(float[] m, float ex, float ey, float ez, float cx, float cy, float cz) {
        float fx = cx - ex, fy = cy - ey, fz = cz - ez;
        float l = 1 / (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx *= l; fy *= l; fz *= l;
        float sx = -fz, sz = fx; // forward x up, with up = +y
        l = 1 / (float) Math.sqrt(sx * sx + sz * sz);
        sx *= l; sz *= l;
        float ux = -sz * fy, uy = sz * fx - sx * fz, uz = sx * fy;
        m[0] = sx; m[1] = ux; m[2] = -fx; m[3] = 0;
        m[4] = 0; m[5] = uy; m[6] = -fy; m[7] = 0;
        m[8] = sz; m[9] = uz; m[10] = -fz; m[11] = 0;
        m[12] = -(sx * ex + sz * ez); m[13] = -(ux * ex + uy * ey + uz * ez); m[14] = fx * ex + fy * ey + fz * ez; m[15] = 1;
    }

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    static float clamp(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }

    /** Ease in and out, for moves that start and end at rest. */
    static float smooth(float t) {
        t = clamp(t, 0, 1);
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    private Mat() { }
}
