package id.anima;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads a car from a .glb file, as Blender and most others write it. Only the names say what a part is (door, wheel, glass, head light: docs/MODELS.md);
 * which door or wheel it is, how large the car is and where its front lies is found by looking at the shape. A model that is too heavy for a head unit is made lighter.
 */
final class Glb {
    /** So many triangles are drawn at most; a file may have MANY of them, more would not find room in the memory. */
    static final int MOST = 110_000, MANY = 900_000;

    /** Turns a picture inside the file into colours. */
    interface Pictures { Picture read(byte[] b, int at, int length); }

    static final class Picture {
        final int wide, high;
        final int[] argb;
        Picture(int wide, int high, int[] argb) { this.wide = wide; this.high = high; this.argb = argb; }
        int at(float u, float v) {
            u -= Math.floor(u);
            v -= Math.floor(v);
            return argb[Math.min(high - 1, (int) (v * high)) * wide + Math.min(wide - 1, (int) (u * wide))];
        }
    }

    private static final int BODY = 0, DOOR = 1, TRUNK = 5, HOOD = 6, WHEEL = 7, PARTS = 11; // four doors and four wheels, each: left front, right front, left rear, right rear
    private static final int SOLID = 0, GLASS = 1, INSIDE = 2, HEAD = 3, TAIL = 5, TURN = 7, LOOKS = 9; // lamps at the left and at the right
    private static final String[] CORNERS = {"LFront", "RFront", "LRear", "RRear"};

    /** A set of triangles with one material, placed in the car as a whole. */
    private static final class Piece {
        float[] p, n, uv, c;
        int[] t;
        int node, material;
        String name;
        final float[] box = none();
    }

    private static final class Material {
        String name = "";
        final float[] rgb = {.8f, .8f, .8f};
        float alpha = 1, gloss = .45f, metal, area;
        boolean clear, glows;
        Picture picture;
    }

    private JSONObject json;
    private byte[] file;
    private int bin, binLength;
    private final Pictures pictures;
    private Material[] materials;
    private int[] parent;
    private String[] names;
    private float[][] boxes;
    private final List<Piece> pieces = new ArrayList<>();
    private int triangles;

    private final int turned;

    private Glb(Pictures pictures, int turned) {
        this.pictures = pictures;
        this.turned = turned;
    }

    static Model read(InputStream in, int turned) throws IOException { return read(in, Glb::decode, turned); }

    /** turned: so many quarter turns, where the front has not been found by itself. */
    static Model read(InputStream in, Pictures pictures, int turned) throws IOException {
        try {
            Glb g = new Glb(pictures, turned);
            g.open(all(in));
            return g.model();
        } catch (JSONException | RuntimeException e) {
            throw new IOException(Lang.t("Berkas .glb ini rusak atau tidak dikenal"), e);
        }
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
        byte[] b = new byte[1 << 16];
        for (int n; (n = in.read(b)) > 0; ) {
            out.write(b, 0, n);
            if (out.size() > Cars.LARGEST) throw new IOException(Lang.t("Berkas terlalu besar"));
        }
        return out.toByteArray();
    }

    // ---- the file

    private void open(byte[] b) throws IOException, JSONException {
        file = b;
        ByteBuffer in = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        if (b.length < 20 || in.getInt() != 0x46546C67) throw new IOException(Lang.t("Pilih berkas .glb"));
        if (in.getInt() != 2) throw new IOException(Lang.t("Hanya .glb versi 2 yang bisa dibaca"));
        in.getInt();
        while (in.remaining() >= 8) {
            int length = in.getInt(), kind = in.getInt(), at = in.position();
            if (length < 0 || length > in.remaining()) throw new IOException(Lang.t("Berkas .glb ini terpotong"));
            if (kind == 0x4E4F534A) json = new JSONObject(new String(b, at, length, StandardCharsets.UTF_8));
            else if (kind == 0x004E4942) {
                bin = at;
                binLength = length;
            }
            in.position(at + length);
        }
        if (json == null) throw new IOException(Lang.t("Berkas .glb ini rusak atau tidak dikenal"));
        String needs = String.valueOf(json.optJSONArray("extensionsRequired"));
        if (needs.contains("draco") || needs.contains("meshopt")) throw new IOException(Lang.t("Model ini dipadatkan (Draco atau meshopt). Simpan ulang tanpa pemadatan."));
        materials();
        JSONArray nodes = list(json, "nodes"), scenes = list(json, "scenes");
        parent = new int[nodes.length()];
        names = new String[nodes.length()];
        java.util.Arrays.fill(parent, -2); // not reached yet
        JSONObject scene = scenes.length() == 0 ? null : scenes.getJSONObject(json.optInt("scene", 0));
        float[] one = new float[16];
        one[0] = one[5] = one[10] = one[15] = 1;
        if (scene != null) for (int i = 0; i < list(scene, "nodes").length(); i++) node(nodes, list(scene, "nodes").getInt(i), -1, one);
        else for (int i = 0; i < nodes.length(); i++) if (parent[i] == -2) node(nodes, i, -1, one);
        if (pieces.isEmpty()) throw new IOException(Lang.t("Tidak ada bentuk 3D di berkas ini"));
    }

    private static JSONArray list(JSONObject o, String key) {
        JSONArray a = o.optJSONArray(key);
        return a == null ? new JSONArray() : a;
    }

    private void materials() throws JSONException {
        JSONArray list = list(json, "materials");
        materials = new Material[list.length() + 1];
        Picture[] seen = new Picture[list(json, "images").length()];
        for (int i = 0; i < list.length(); i++) {
            Material m = materials[i] = new Material();
            JSONObject o = list.getJSONObject(i), pbr = o.optJSONObject("pbrMetallicRoughness"), more = o.optJSONObject("extensions");
            m.name = o.optString("name").toLowerCase(Locale.ROOT);
            if (pbr == null) pbr = new JSONObject();
            JSONArray c = pbr.optJSONArray("baseColorFactor");
            for (int k = 0; k < 3; k++) m.rgb[k] = c == null ? 1 : (float) Math.pow(Math.max(0, c.getDouble(k)), 1 / 2.2);
            m.alpha = c == null || c.length() < 4 ? 1 : (float) c.getDouble(3);
            boolean mixed = pbr.has("metallicRoughnessTexture");
            m.metal = mixed ? .2f : (float) pbr.optDouble("metallicFactor", 0);
            m.gloss = mixed ? .5f : 1 - (float) pbr.optDouble("roughnessFactor", .55);
            m.clear = "BLEND".equals(o.optString("alphaMode")) && (m.alpha < .95f || pbr.has("baseColorTexture")) || more != null && more.has("KHR_materials_transmission");
            JSONArray glow = o.optJSONArray("emissiveFactor");
            if (glow != null) m.glows = glow.getDouble(0) + glow.getDouble(1) + glow.getDouble(2) > .3;
            JSONObject t = pbr.optJSONObject("baseColorTexture");
            if (t == null || pictures == null) continue;
            JSONObject texture = list(json, "textures").optJSONObject(t.optInt("index", -1));
            int image = texture == null ? -1 : texture.optInt("source", -1);
            if (image < 0 || image >= seen.length) continue;
            JSONObject from = list(json, "images").getJSONObject(image);
            if (seen[image] == null && from.has("bufferView")) {
                JSONObject v = list(json, "bufferViews").getJSONObject(from.getInt("bufferView"));
                seen[image] = pictures.read(file, bin + v.optInt("byteOffset"), v.getInt("byteLength"));
            }
            m.picture = seen[image];
        }
        materials[list.length()] = new Material(); // for what has none
    }

    private void node(JSONArray nodes, int i, int above, float[] world) throws JSONException, IOException {
        if (parent[i] != -2) return; // a ring would never end
        parent[i] = above;
        JSONObject o = nodes.getJSONObject(i);
        float[] own = new float[16], at = new float[16];
        JSONArray m = o.optJSONArray("matrix"), t = o.optJSONArray("translation"), r = o.optJSONArray("rotation"), s = o.optJSONArray("scale");
        if (m != null) for (int k = 0; k < 16; k++) own[k] = (float) m.getDouble(k);
        else {
            Mat.trs(own, number(t, 0, 0), number(t, 1, 0), number(t, 2, 0), number(r, 0, 0), number(r, 1, 0), number(r, 2, 0), number(r, 3, 1));
            for (int k = 0; k < 12; k++) own[k] *= number(s, k / 4, 1);
        }
        Mat.mul(at, world, own);
        JSONObject mesh = o.has("mesh") ? list(json, "meshes").getJSONObject(o.getInt("mesh")) : null;
        names[i] = (o.optString("name") + (mesh == null ? "" : " " + mesh.optString("name"))).toLowerCase(Locale.ROOT);
        if (mesh != null) for (int k = 0; k < list(mesh, "primitives").length(); k++) piece(list(mesh, "primitives").getJSONObject(k), i, at);
        for (int k = 0; k < list(o, "children").length(); k++) node(nodes, list(o, "children").getInt(k), i, at);
    }

    private static float number(JSONArray a, int i, float otherwise) throws JSONException { return a == null ? otherwise : (float) a.getDouble(i); }

    private void piece(JSONObject o, int node, float[] world) throws JSONException, IOException {
        JSONObject has = o.getJSONObject("attributes");
        int mode = o.optInt("mode", 4);
        if (!has.has("POSITION") || mode < 4) return; // points and lines
        Piece p = new Piece();
        p.node = node;
        p.material = Math.min(materials.length - 1, o.optInt("material", materials.length - 1));
        float[] v = floats(has.getInt("POSITION"), 3);
        int count = v.length / 3;
        int[] list;
        if (o.has("indices")) {
            float[] f = floats(o.getInt("indices"), 1); // exact up to 16 million
            list = new int[f.length];
            for (int i = 0; i < f.length; i++) list[i] = (int) f[i];
        } else {
            list = new int[count];
            for (int i = 0; i < count; i++) list[i] = i;
        }
        if (mode > 4) { // a strip or a fan
            int[] all = new int[Math.max(0, list.length - 2) * 3];
            for (int i = 0; i + 2 < list.length; i++) {
                boolean odd = mode == 5 && i % 2 == 1;
                all[i * 3] = list[mode == 6 ? 0 : i];
                all[i * 3 + 1] = list[odd ? i + 2 : i + 1];
                all[i * 3 + 2] = list[odd ? i + 1 : i + 2];
            }
            list = all;
        }
        p.t = list;
        triangles += list.length / 3;
        if (triangles > MANY) throw new IOException(Lang.f("Model terlalu rinci: paling banyak %s segitiga", String.valueOf(MANY)));
        p.n = has.has("NORMAL") ? floats(has.getInt("NORMAL"), 3) : normals(v, list);
        p.uv = materials[p.material].picture != null && has.has("TEXCOORD_0") ? floats(has.getInt("TEXCOORD_0"), 2) : null;
        p.p = new float[count * 3];
        for (int i = 0; i < count; i++) for (int k = 0; k < 3; k++) p.p[i * 3 + k] = world[k] * v[i * 3] + world[4 + k] * v[i * 3 + 1] + world[8 + k] * v[i * 3 + 2] + world[12 + k];
        // a normal goes with the inverse of the scale; the columns of the matrix across one another are just that, but for the length
        float[] a = new float[9];
        for (int c = 0; c < 3; c++) for (int k = 0; k < 3; k++) {
            int d = (c + 1) % 3 * 4, e = (c + 2) % 3 * 4, f = (k + 1) % 3, g = (k + 2) % 3;
            a[c * 3 + k] = world[d + f] * world[e + g] - world[d + g] * world[e + f];
        }
        float turned = Math.signum(world[0] * a[0] + world[1] * a[1] + world[2] * a[2]); // mirrored
        for (int i = 0; i < count; i++) {
            float x = p.n[i * 3], y = p.n[i * 3 + 1], z = p.n[i * 3 + 2], l = 0;
            for (int k = 0; k < 3; k++) l += (p.n[i * 3 + k] = turned * (a[k] * x + a[3 + k] * y + a[6 + k] * z)) * p.n[i * 3 + k];
            l = Math.max(1e-20f, (float) Math.sqrt(l));
            for (int k = 0; k < 3; k++) p.n[i * 3 + k] /= l;
        }
        for (int i : list) grow(p.box, p.p[i * 3], p.p[i * 3 + 1], p.p[i * 3 + 2]);
        StringBuilder s = new StringBuilder();
        for (int i = node; i >= 0; i = parent[i]) s.append(names[i]).append('|');
        p.name = s.toString();
        if (list.length > 0) pieces.add(p);
    }

    /** All numbers of an accessor, whatever they are stored as. */
    private float[] floats(int accessor, int size) throws JSONException, IOException {
        JSONObject a = list(json, "accessors").getJSONObject(accessor);
        int count = a.getInt("count"), type = a.getInt("componentType"), wide = type == 5126 || type == 5125 ? 4 : type >= 5122 ? 2 : 1, has = "SCALAR".equals(a.getString("type")) ? 1 : a.getString("type").charAt(3) - '0';
        if (count < 0 || (long) count * size > 4L * 3 * MANY) throw new IOException(Lang.t("Berkas terlalu besar"));
        float[] out = new float[count * size];
        if (!a.has("bufferView")) return out;
        JSONObject v = list(json, "bufferViews").getJSONObject(a.getInt("bufferView"));
        if (v.optInt("buffer") != 0) throw new IOException(Lang.t("Berkas .glb ini tidak lengkap"));
        int stride = v.optInt("byteStride", has * wide), at = v.optInt("byteOffset") + a.optInt("byteOffset");
        if (at < 0 || count > 0 && at + (long) stride * (count - 1) + (long) has * wide > binLength) throw new IOException(Lang.t("Berkas .glb ini terpotong"));
        boolean parts = a.optBoolean("normalized");
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) for (int k = 0; k < Math.min(size, has); k++) {
            int q = bin + at + i * stride + k * wide;
            float f;
            switch (type) {
                case 5120: f = parts ? Math.max(-1, b.get(q) / 127f) : b.get(q); break;
                case 5121: f = (b.get(q) & 255) / (parts ? 255f : 1); break;
                case 5122: f = parts ? Math.max(-1, b.getShort(q) / 32767f) : b.getShort(q); break;
                case 5123: f = (b.getShort(q) & 65535) / (parts ? 65535f : 1); break;
                case 5125: f = b.getInt(q); break;
                default: f = b.getFloat(q);
            }
            out[i * size + k] = f;
        }
        return out;
    }

    private static float[] normals(float[] v, int[] t) {
        float[] n = new float[v.length];
        for (int i = 0; i + 2 < t.length; i += 3) {
            int a = t[i] * 3, b = t[i + 1] * 3, c = t[i + 2] * 3;
            float ux = v[b] - v[a], uy = v[b + 1] - v[a + 1], uz = v[b + 2] - v[a + 2], wx = v[c] - v[a], wy = v[c + 1] - v[a + 1], wz = v[c + 2] - v[a + 2];
            float x = uy * wz - uz * wy, y = uz * wx - ux * wz, z = ux * wy - uy * wx;
            for (int k : new int[]{a, b, c}) {
                n[k] += x;
                n[k + 1] += y;
                n[k + 2] += z;
            }
        }
        return n;
    }

    @SuppressWarnings("unused") // not on the PC that tests it
    private static Picture decode(byte[] b, int at, int length) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(b, at, length, o);
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 512) o.inSampleSize *= 2;
        android.graphics.Bitmap p = android.graphics.BitmapFactory.decodeByteArray(b, at, length, o);
        if (p == null) return null;
        int[] c = new int[p.getWidth() * p.getHeight()];
        p.getPixels(c, 0, p.getWidth(), 0, 0, p.getWidth(), p.getHeight());
        Picture out = new Picture(p.getWidth(), p.getHeight(), c);
        p.recycle();
        return out;
    }

    // ---- what is what

    private static boolean any(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static boolean wheel(String s) { return any(s, "wheel", "tyre", "tire", "rim_", "velg", "roda") && !any(s, "steering", "setir", "wheelhouse", "arch", "wheel well", "wheel_well", "wheelwell", "liner", "spare", "entire"); }
    private static boolean door(String s) { return any(s, "door", "pintu") && !any(s, "indoor", "outdoor"); }
    private static boolean trunk(String s) { return any(s, "trunk", "tailgate", "liftgate", "boot_lid", "bootlid", "bagasi", "tail_gate", "rear_hatch", "reardoor_back"); }
    private static boolean hood(String s) { return any(s, "hood", "bonnet", "kap_mesin", "kapmesin"); }
    private static boolean inside(String s) { return any(s, "interior", "inside", "seat", "dashboard", "steering", "cabin", "kursi", "jok", "engine"); }
    /** SOLID, or which lamp by its name; without a side. */
    private static int lamp(String s) {
        if (any(s, "turn_l", "turn_r", "turnlight", "turn_light", "turn light", "turnsignal", "turn_signal", "indicator", "blinker", "sein")) return TURN;
        if (any(s, "head_light", "headlight", "head light", "headlamp", "head_lamp", "low_beam", "lowbeam", "high_beam", "highbeam", "drl", "lampu_depan")) return HEAD;
        if (any(s, "tail_light", "taillight", "tail light", "taillamp", "tail_lamp", "brake_light", "brakelight", "stop_light", "stoplight", "rear_light", "rearlight", "lampu_belakang")) return TAIL;
        return SOLID;
    }

    /** Which way of the file is the front of the car: 0 +x, 1 +z, 2 -x, 3 -z. */
    private int front(float[] whole) {
        float[] f = new float[3], r = new float[3];
        for (Piece p : pieces) {
            String s = p.name + materials[p.material].name;
            int lamp = lamp(s);
            boolean ahead = hood(s) || lamp == HEAD || any(s, "wheel_f", "front_wheel", "frontwheel", "windshield", "grille", "bumper_f", "front_bumper"), behind = trunk(s) || lamp == TAIL || any(s, "wheel_r", "rear_wheel", "rearwheel", "wheel_b", "bumper_r", "rear_bumper");
            if (ahead == behind) continue;
            float[] to = ahead ? f : r;
            to[0] += (p.box[0] + p.box[3]) / 2;
            to[1] += (p.box[2] + p.box[5]) / 2;
            to[2]++;
        }
        float w = whole[3] - whole[0], d = whole[5] - whole[2], x = w, z = d;
        if (f[2] > 0 || r[2] > 0) { // seen from the other end, or from the middle if only one of them has a name
            x = (f[2] > 0 ? f[0] / f[2] : (whole[0] + whole[3]) / 2) - (r[2] > 0 ? r[0] / r[2] : (whole[0] + whole[3]) / 2);
            z = (f[2] > 0 ? f[1] / f[2] : (whole[2] + whole[5]) / 2) - (r[2] > 0 ? r[1] / r[2] : (whole[2] + whole[5]) / 2);
        }
        return w > d * 1.15f || w > d / 1.15f && Math.abs(x) > Math.abs(z) ? x >= 0 ? 0 : 2 : z >= 0 ? 1 : 3; // a car is longer than wide
    }

    private static float[] none() { return new float[]{1e9f, 1e9f, 1e9f, -1e9f, -1e9f, -1e9f}; }

    private static void grow(float[] box, float x, float y, float z) {
        box[0] = Math.min(box[0], x);
        box[1] = Math.min(box[1], y);
        box[2] = Math.min(box[2], z);
        box[3] = Math.max(box[3], x);
        box[4] = Math.max(box[4], y);
        box[5] = Math.max(box[5], z);
    }

    private static void grow(float[] box, float[] by) {
        grow(box, by[0], by[1], by[2]);
        grow(box, by[3], by[4], by[5]);
    }

    /** Turns, moves and scales everything: the front at +x, on the ground, its middle at zero, in metres. */
    private void settle() {
        float[] whole = none();
        for (java.util.Iterator<Piece> i = pieces.iterator(); i.hasNext(); ) {
            Piece p = i.next();
            boolean flat = p.box[4] - p.box[1] < .02f * Math.max(p.box[3] - p.box[0], p.box[5] - p.box[2]);
            if (pieces.size() > 1 && (any(p.name, "ground", "shadow", "backdrop", "environment", "studio") || flat && any(p.name, "plane", "floor"))) i.remove(); // what it stood on for its picture
            else grow(whole, p.box);
        }
        int way = front(whole) + turned & 3;
        float along = way % 2 == 0 ? whole[3] - whole[0] : whole[5] - whole[2], scale = 1;
        if (along < 2.2f || along > 8) {
            scale = 4.4f / along;
            for (float unit : new float[]{.01f, .001f, .0254f, 10}) if (along * unit >= 2.2f && along * unit <= 8) scale = unit;
        }
        float mx = (whole[0] + whole[3]) / 2, mz = (whole[2] + whole[5]) / 2;
        boxes = new float[parent.length][];
        for (Piece p : pieces) {
            java.util.Arrays.fill(p.box, 0, 3, 1e9f);
            java.util.Arrays.fill(p.box, 3, 6, -1e9f);
            for (int i = 0; i < p.p.length; i += 3) {
                float x = (p.p[i] - mx) * scale, z = (p.p[i + 2] - mz) * scale, nx = p.n[i], nz = p.n[i + 2];
                p.p[i] = way == 0 ? x : way == 1 ? z : way == 2 ? -x : -z;
                p.p[i + 1] = (p.p[i + 1] - whole[1]) * scale;
                p.p[i + 2] = way == 0 ? z : way == 1 ? -x : way == 2 ? -z : x;
                p.n[i] = way == 0 ? nx : way == 1 ? nz : way == 2 ? -nx : -nz;
                p.n[i + 2] = way == 0 ? nz : way == 1 ? -nx : way == 2 ? -nz : nx;
            }
            for (int i : p.t) grow(p.box, p.p[i * 3], p.p[i * 3 + 1], p.p[i * 3 + 2]);
            for (int n = p.node; n >= 0; n = parent[n]) grow(boxes[n] == null ? boxes[n] = none() : boxes[n], p.box);
        }
    }

    private static int corner(float x, float z) { return (x > 0 ? 0 : 2) + (z < 0 ? 0 : 1); }

    /** Which part of the car a piece moves with: the outermost of its groups that is one door, one lid. WHEEL: it depends on the place. */
    private int part(Piece p) {
        int found = BODY;
        for (int n = p.node; n >= 0; n = parent[n]) {
            String s = names[n];
            float[] b = boxes[n];
            float mx = (b[0] + b[3]) / 2, mz = (b[2] + b[5]) / 2;
            if (wheel(s)) return WHEEL;
            if (trunk(s) && b[3] < 0) found = TRUNK;
            else if (hood(s) && b[0] > 0) found = HOOD;
            else if (door(s) && b[2] * b[5] > 0 && b[3] - b[0] < 1.9f) found = DOOR + corner(any(s, "front", "door_f", "door_l_f", "door_r_f", "depan") ? 1 : any(s, "rear", "back", "door_r_", "door_rl", "door_rr", "door_b", "belakang") ? -1 : mx + .1f, mz);
        }
        return found;
    }

    private int look(Piece p, float[] at) {
        Material m = materials[p.material];
        String own = names[p.node] + "|" + m.name;
        int lamp = lamp(own);
        if (lamp == SOLID && m.glows && !inside(p.name) && Math.abs(at[0]) > 1.2f) lamp = at[0] > 0 ? HEAD : TAIL;
        if (lamp != SOLID) return lamp + (at[2] < 0 ? 0 : 1);
        if (m.clear || any(own, "glass", "window", "windshield", "windscreen", "kaca")) return GLASS;
        return inside(p.name + m.name) ? INSIDE : SOLID;
    }

    // ---- the car

    /** Triangles of one part with one look; their corners lie in all[] as a car's measures, colours follow the format of Model. */
    private static final class Bag {
        int[] t = new int[96];
        int count;
        final float[] box = none();
        void add(int i) {
            if (count == t.length) t = java.util.Arrays.copyOf(t, count * 2);
            t[count++] = i;
        }
    }

    private float[] all = new float[1 << 14];
    private byte[] looks = new byte[1 << 14];
    private int points;

    private Model model() throws IOException {
        settle();
        for (Piece p : pieces) {
            Material m = materials[p.material];
            if (part(p) == WHEEL || look(p, middle(p.box)) != SOLID || p.uv != null) continue;
            for (int i = 0; i + 2 < p.t.length; i += 3) m.area += area(p.p, p.t[i] * 3, p.t[i + 1] * 3, p.t[i + 2] * 3);
        }
        Material paint = null; // the one with that name, or else the one that most of the car has
        for (Material m : materials) if (any(m.name, "paint", "cat_mobil") && !any(m.name, "unpaint", "black") && (paint == null || m.area > paint.area)) paint = m;
        if (paint == null) for (Material m : materials) if (m.area > 0 && (paint == null || m.area > paint.area)) paint = m;

        Bag[] bags = new Bag[PARTS * LOOKS];
        for (Piece p : pieces) {
            int part = part(p), look = look(p, middle(p.box));
            boolean each = part == WHEEL || look >= HEAD; // one piece may be all four wheels or both lamps
            if (part == WHEEL) look = SOLID;
            int[][] seen = new int[8][];
            for (int i = 0; i + 2 < p.t.length; i += 3) {
                int a = p.t[i] * 3, b = p.t[i + 1] * 3, c = p.t[i + 2] * 3, to = part, how = look, k = 0;
                if (each) {
                    float x = p.p[a] + p.p[b] + p.p[c], z = p.p[a + 2] + p.p[b + 2] + p.p[c + 2];
                    k = corner(x, z);
                    if (part == WHEEL) to += k;
                    else how = look - (look - HEAD) % 2 + k % 2;
                }
                if (seen[k] == null) java.util.Arrays.fill(seen[k] = new int[p.p.length / 3], -1);
                Bag bag = bags[to * LOOKS + how] == null ? bags[to * LOOKS + how] = new Bag() : bags[to * LOOKS + how];
                for (int q = 0; q < 3; q++) {
                    int v = p.t[i + q];
                    if (seen[k][v] < 0) seen[k][v] = point(p, v, how, materials[p.material] == paint && how == SOLID && part != WHEEL);
                    bag.add(seen[k][v]);
                    grow(bag.box, p.p[v * 3], p.p[v * 3 + 1], p.p[v * 3 + 2]);
                }
            }
        }
        pieces.clear();
        lighter(bags);
        return tree(bags);
    }

    private static float[] middle(float[] b) { return new float[]{(b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2}; }

    private static float area(float[] v, int a, int b, int c) {
        float ux = v[b] - v[a], uy = v[b + 1] - v[a + 1], uz = v[b + 2] - v[a + 2], wx = v[c] - v[a], wy = v[c + 1] - v[a + 1], wz = v[c + 2] - v[a + 2];
        float x = uy * wz - uz * wy, y = uz * wx - ux * wz, z = ux * wy - uy * wx;
        return (float) Math.sqrt(x * x + y * y + z * z) / 2;
    }

    private static byte part(float x) { return (byte) Math.round(Mat.clamp(x, 0, 1) * 255); }

    private int point(Piece p, int v, int look, boolean paint) {
        if (points * 3 + 3 > all.length) all = java.util.Arrays.copyOf(all, all.length * 2);
        if (points * 12 + 12 > looks.length) looks = java.util.Arrays.copyOf(looks, looks.length * 2);
        System.arraycopy(p.p, v * 3, all, points * 3, 3);
        Material m = materials[p.material];
        float r = m.rgb[0], g = m.rgb[1], b = m.rgb[2], gloss = m.gloss, metal = m.metal * .5f, y = p.p[v * 3 + 1];
        if (p.uv != null && m.picture != null) {
            int c = m.picture.at(p.uv[v * 2], p.uv[v * 2 + 1]);
            r *= (c >> 16 & 255) / 255f;
            g *= (c >> 8 & 255) / 255f;
            b *= (c & 255) / 255f;
        }
        if (paint) {
            r = g = b = .8f; // the colour comes from the settings
            gloss = 1;
            metal = 0;
        } else if (look == GLASS) {
            r = .05f;
            g = .06f;
            b = .07f;
            gloss = 1;
        } else if (look >= HEAD) gloss = 1;
        float open = look == INSIDE ? Mat.clamp(.25f + .4f * y, 0, .85f) : Mat.clamp(.35f + y * 1.6f, 0, 1) * Mat.clamp(1 + .55f * Math.min(0, p.n[v * 3 + 1]), 0, 1);
        int at = points * 12;
        for (int k = 0; k < 3; k++) looks[at + k] = (byte) Math.round(p.n[v * 3 + k] * 127);
        looks[at + 3] = part(open);
        looks[at + 4] = part(r);
        looks[at + 5] = part(g);
        looks[at + 6] = part(b);
        looks[at + 7] = part(paint ? 1 : 0);
        looks[at + 8] = part(gloss);
        looks[at + 9] = part(look >= HEAD ? 1 : 0);
        looks[at + 10] = part(metal);
        looks[at + 11] = 0;
        return points++;
    }

    /** Points that lie close together, look the same way and have the same colour become one, over larger and larger distances until there are few enough. */
    private void lighter(Bag[] bags) {
        int n = 0;
        for (Bag b : bags) if (b != null) n += b.count / 3;
        int size = Integer.highestOneBit(Math.max(16, points)) * 4;
        long[] keys = new long[n > MOST ? size : 0];
        int[] first = new int[keys.length], to = new int[keys.length == 0 ? 0 : points];
        for (float cell = .004f; n > MOST && cell < .2f; cell *= 1.35f) {
            n = 0;
            for (int part = 0; part < bags.length; part++) {
                Bag b = bags[part];
                if (b == null) continue;
                java.util.Arrays.fill(first, -1);
                java.util.Arrays.fill(to, -1);
                int kept = 0;
                for (int i = 0; i < b.count; i += 3) {
                    for (int q = 0; q < 3; q++) {
                        int v = b.t[i + q];
                        if (to[v] >= 0) continue;
                        int l = v * 12, ax = Math.abs(looks[l]) >= Math.abs(looks[l + 1]) && Math.abs(looks[l]) >= Math.abs(looks[l + 2]) ? 0 : Math.abs(looks[l + 1]) >= Math.abs(looks[l + 2]) ? 1 : 2;
                        long key = (long) Math.floor((all[v * 3] + 8) / cell) << 42 | (long) Math.floor(all[v * 3 + 1] / cell) << 29 | (long) Math.floor((all[v * 3 + 2] + 8) / cell) << 15
                                | (ax * 2 + (looks[l + ax] < 0 ? 1 : 0)) << 12 | (looks[l + 4] & 0xf0) << 4 | looks[l + 5] & 0xf0 | (looks[l + 6] & 0xf0) >> 4;
                        int h = (int) ((key * 0x9E3779B97F4A7C15L) >>> 32) & keys.length - 1;
                        while (first[h] >= 0 && keys[h] != key) h = h + 1 & keys.length - 1;
                        if (first[h] < 0) {
                            first[h] = v;
                            keys[h] = key;
                        }
                        to[v] = first[h];
                    }
                    int x = to[b.t[i]], y = to[b.t[i + 1]], z = to[b.t[i + 2]];
                    if (x == y || y == z || z == x) continue;
                    b.t[kept] = x;
                    b.t[kept + 1] = y;
                    b.t[kept + 2] = z;
                    kept += 3;
                }
                b.count = kept;
                n += kept / 3;
            }
        }
    }

    private final List<Model.Node> nodes = new ArrayList<>();

    /** at: its place in the car. Points are written from there. */
    private int node(String name, int above, float[] at, int material) {
        Model.Node n = new Model.Node();
        n.name = name;
        n.parent = above;
        for (int k = 0; k < 3; k++) n.t[k] = at[k]; // made relative at the end
        n.r[3] = 1;
        n.material = material;
        n.inside = name.endsWith("_hide");
        nodes.add(n);
        return nodes.size() - 1;
    }

    private Model tree(Bag[] bags) {
        Model m = new Model();
        float[] zero = new float[3];
        int root = node("RootNode", -1, zero, -1);
        int[] own = new int[PARTS];
        for (int p = 0; p < PARTS; p++) {
            float[] box = none();
            int many = 0;
            for (int l = 0; l < LOOKS; l++) if (bags[p * LOOKS + l] != null && bags[p * LOOKS + l].count > 0) {
                grow(box, bags[p * LOOKS + l].box);
                many++;
            }
            if (many == 0) {
                own[p] = -1;
                continue;
            }
            if (p == BODY) own[p] = node("Body", root, zero, -1);
            else if (p < TRUNK) { // hinged at its front edge
                boolean left = (p - DOOR) % 2 == 0;
                own[p] = node(CORNERS[p - DOOR] + "_Door", root, new float[]{box[3] - .02f, .7f, left ? box[2] + .06f : box[5] - .06f}, -1);
                turns(m, own[p], 1, left ? -58 : 58);
            } else if (p == TRUNK) { // a lid that lies, or a gate that stands
                boolean gate = box[4] - box[1] > .45f;
                own[p] = node("Trunk_Lid", root, new float[]{box[3] - .02f, box[4] - .02f, 0}, -1);
                turns(m, own[p], 2, gate ? -78 : -64);
            } else if (p == HOOD) {
                own[p] = node("Bonnet", root, new float[]{box[0] + .03f, box[4] - .02f, 0}, -1);
                turns(m, own[p], 2, 46);
            } else {
                float[] c = middle(box);
                own[p] = node(CORNERS[p - WHEEL] + "_Wheel_Roll", node(CORNERS[p - WHEEL] + "_Wheel", root, c, -1), c, -1);
            }
        }
        int count = 0;
        for (Bag b : bags) if (b != null) count += b.count;
        int[] at = new int[points];
        java.util.Arrays.fill(at, -1);
        ByteBuffer vertices = ByteBuffer.allocateDirect(points * 24).order(ByteOrder.nativeOrder()), indices = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder());
        int written = 0, first = 0;
        for (int i = 0; i < bags.length; i++) {
            Bag b = bags[i];
            if (b == null || b.count == 0) continue;
            int p = i / LOOKS, l = i % LOOKS;
            String side = l >= HEAD && (l - HEAD) % 2 == 1 ? "R" : "L", name = nodes.get(own[p]).name;
            if (l >= HEAD) name = side + name + (l < TAIL ? "_Head_Light" : l < TURN ? "_Tail_Lights" : "_Turn_Light");
            else name += l == GLASS ? "_Window" : l == INSIDE ? "_Inside_hide" : "_01";
            if (p >= WHEEL) name = CORNERS[p - WHEEL] + "_Wheel_01";
            float[] from = nodes.get(own[p]).t;
            Model.Node n = nodes.get(node(name, own[p], from, l == GLASS ? Model.WINDOW : l >= HEAD ? Model.LAMP : 1));
            n.first = first;
            n.count = b.count;
            for (int k = 0; k < b.count; k++) {
                int v = b.t[k];
                if (at[v] < 0) {
                    at[v] = written++;
                    for (int q = 0; q < 3; q++) vertices.putFloat(all[v * 3 + q] - from[q]);
                    vertices.put(looks, v * 12, 12);
                }
                indices.putInt(at[v]);
            }
            first += b.count;
        }
        for (int i = nodes.size() - 1; i > 0; i--) { // from the end, so that what they stand in still has its place in the car
            Model.Node n = nodes.get(i), above = nodes.get(n.parent);
            for (int k = 0; k < 3; k++) n.t[k] -= above.t[k];
        }
        m.nodes = nodes.toArray(new Model.Node[0]);
        vertices.position(0);
        ByteBuffer used = ByteBuffer.allocateDirect(written * 24).order(ByteOrder.nativeOrder());
        vertices.limit(written * 24);
        used.put(vertices).position(0);
        m.vertices = used;
        indices.position(0);
        m.indices = indices;
        return m;
    }

    private static void turns(Model m, int node, int axis, float degrees) {
        Model.Track t = new Model.Track();
        t.node = node;
        t.rotation = true;
        t.values = new float[20];
        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(degrees) / 2 * i / 4;
            t.values[i * 4 + axis] = (float) Math.sin(a);
            t.values[i * 4 + 3] = (float) Math.cos(a);
        }
        m.tracks.add(t);
    }
}
