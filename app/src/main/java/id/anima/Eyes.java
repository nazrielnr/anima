package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Which of the unit's cameras looks where, and how its picture has to be turned. Set by the user, else by the car's profile ("cameras"). */
final class Eyes {
    static final String[] ID = {"front", "rear", "left", "right"}, NAME = {"Kamera depan", "Kamera belakang", "Kamera kiri", "Kamera kanan"};
    /** What part of the picture is meant: units with a 360 box often send all four in one. */
    static final String[] PART = {"whole", "top_left", "top_right", "bottom_left", "bottom_right", "left", "right", "top", "bottom"};
    static final String[] PART_NAME = {"Utuh", "Kiri atas", "Kanan atas", "Kiri bawah", "Kanan bawah", "Paruh kiri", "Paruh kanan", "Paruh atas", "Paruh bawah"};
    private static final float[][] AREA = {{0, 0, 1, 1}, {0, 0, .5f, .5f}, {.5f, 0, 1, .5f}, {0, .5f, .5f, 1}, {.5f, .5f, 1, 1}, {0, 0, .5f, 1}, {.5f, 0, 1, 1}, {0, 0, 1, .5f}, {0, .5f, 1, 1}};
    /** The camera of a played car: a painted car park instead of a real one. */
    static final String PLAYED = "played";

    /** One camera at the car. It is never changed, only replaced: the thread that draws reads it at any time. */
    static final class Eye {
        final String camera;
        final int part, turn;
        final boolean mirror;
        final float bend;
        /** Where the four corners of EyeMath are in its picture; null: not calibrated. */
        final float[] spots;

        Eye(String camera, int part, int turn, boolean mirror, float bend, float[] spots) {
            this.camera = camera;
            this.part = part;
            this.turn = turn;
            this.mirror = mirror;
            this.bend = bend;
            this.spots = spots;
        }

        Eye camera(String to) { return new Eye(to, part, turn, mirror, bend, spots); }
        Eye part(int to) { return new Eye(camera, to, turn, mirror, bend, spots); }
        Eye turn(int to) { return new Eye(camera, part, to, mirror, bend, spots); }
        Eye mirror(boolean to) { return new Eye(camera, part, turn, to, bend, spots); }
        Eye bend(float to) { return new Eye(camera, part, turn, mirror, to, spots); }
        Eye spots(float[] to) { return new Eye(camera, part, turn, mirror, bend, to); }

        /** Width to height of what is shown, from that of the camera's whole picture. */
        float aspect(float whole) {
            float[] a = AREA[part];
            float k = whole * (a[2] - a[0]) / (a[3] - a[1]);
            return turn % 180 == 0 ? k : 1 / k;
        }

        /** How many of the camera's pixels it is wide. */
        float pixels(int wide, int high) {
            float[] a = AREA[part];
            return turn % 180 == 0 ? wide * (a[2] - a[0]) : high * (a[3] - a[1]);
        }

        /** From the shown picture to the camera's, both 0 to 1 from the upper left. */
        void raw(float x, float y, float[] out) {
            if (mirror) x = 1 - x;
            float u = x, v = y;
            switch (turn) {
                case 90: u = y; v = 1 - x; break;
                case 180: u = 1 - x; v = 1 - y; break;
                case 270: u = 1 - y; v = x; break;
                default:
            }
            float[] a = AREA[part];
            out[0] = Mat.lerp(a[0], a[2], u);
            out[1] = Mat.lerp(a[1], a[3], v);
        }

        /** Seen from above it can be shown. */
        boolean laid() { return spots != null; }
    }

    static final float BEND = .8f, BEND_PLAYED = .97f;

    /** By EyeMath's numbers; null where there is none. */
    static volatile Eye[] now = new Eye[EyeMath.COUNT];

    /** The car is a played one, and so are its cameras. */
    static boolean demo;
    private static float fits;

    /** The car park of a played car is painted for a car of this size. */
    static void fit(float length, float width) {
        if (!demo || fits == length + 100 * width) return;
        fits = length + 100 * width;
        now = played(length, width);
    }

    private Eyes() { }

    static boolean any() {
        for (Eye e : now) if (e != null) return true;
        return false;
    }

    /** How many can be laid on the road. */
    static int laid() {
        int n = 0;
        for (Eye e : now) if (e != null && e.laid()) n++;
        return n;
    }

    static Eye[] read(JSONObject profile, String user) {
        Eye[] all = new Eye[EyeMath.COUNT];
        JSONObject mine = null;
        try {
            if (user != null) mine = new JSONObject(user);
        } catch (JSONException e) {
            mine = null;
        }
        for (int i = 0; i < all.length; i++) {
            JSONObject o = mine != null && mine.has(ID[i]) ? mine.optJSONObject(ID[i]) : profile == null ? null : profile.optJSONObject(ID[i]);
            if (o != null) all[i] = one(o);
        }
        return all;
    }

    private static Eye one(JSONObject o) {
        String camera = o.optString("camera");
        if (camera.isEmpty()) return null;
        int part = Math.max(0, java.util.Arrays.asList(PART).indexOf(o.optString("part", PART[0])));
        float[] spots = null;
        JSONArray a = o.optJSONArray("points");
        if (a != null && a.length() == 8) {
            spots = new float[8];
            for (int i = 0; i < 8; i++) spots[i] = (float) Mat.clamp((float) a.optDouble(i, .5), -.5f, 1.5f);
        }
        return new Eye(camera, part, Math.floorMod(o.optInt("turn"), 360) / 90 * 90, o.optBoolean("mirror"), Mat.clamp((float) o.optDouble("bend", BEND), 0, 1), spots);
    }

    /** All that the user has chosen; one that is not there is named too, so that the profile's does not come back. */
    static String write(Eye[] all) {
        JSONObject out = new JSONObject();
        try {
            for (int i = 0; i < all.length; i++) {
                JSONObject o = new JSONObject();
                Eye e = all[i];
                if (e != null) {
                    o.put("camera", e.camera).put("part", PART[e.part]).put("turn", e.turn).put("mirror", e.mirror).put("bend", Math.round(e.bend * 1000) / 1000.);
                    if (e.spots != null) {
                        JSONArray a = new JSONArray();
                        for (float f : e.spots) a.put(Math.round(f * 10000) / 10000.);
                        o.put("points", a);
                    }
                }
                out.put(ID[i], o);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return out.toString();
    }

    /** The four of a played car. */
    static Eye[] played(float length, float width) {
        Eye[] all = new Eye[EyeMath.COUNT];
        for (int i = 0; i < all.length; i++) all[i] = new Eye(PLAYED, 0, 0, false, BEND_PLAYED, EyeMath.usual(i, length, width, 16 / 9f, BEND_PLAYED));
        return all;
    }
}
