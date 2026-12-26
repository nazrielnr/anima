package id.anima;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** A car as a tree of parts, read from assets/cars (made by tools/model). */
final class Model {
    static final int WINDOW = 0, LAMP = 2;

    static final class Node {
        String name;
        int parent, material, first, count;
        final float[] t = new float[3], r = new float[4];
        final float[] world = new float[16];
        /** Seen only through the windows or with a door open. */
        boolean inside;
    }

    static final class Track {
        int node;
        boolean rotation;
        float[] values;
    }

    Node[] nodes;
    List<Track> tracks = new ArrayList<>();
    ByteBuffer vertices, indices;
    private final float[] local = new float[16];
    private final float[] q = new float[4];

    static Model read(InputStream raw) throws IOException {
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(raw, 1 << 16))) {
            if (in.readInt() != 0x54525831) throw new IOException("not a model file");
            Model m = new Model();
            m.nodes = new Node[in.readInt()];
            for (int i = 0; i < m.nodes.length; i++) {
                Node n = m.nodes[i] = new Node();
                n.name = in.readUTF();
                n.parent = in.readInt();
                for (int k = 0; k < 3; k++) n.t[k] = in.readFloat();
                for (int k = 0; k < 4; k++) n.r[k] = in.readFloat();
                n.material = in.readInt();
                n.first = in.readInt();
                n.count = in.readInt();
                n.inside = n.name.endsWith("_hide");
            }
            int tracks = in.readInt();
            for (int i = 0; i < tracks; i++) {
                Track t = new Track();
                t.node = in.readInt();
                t.rotation = in.readByte() == 1;
                t.values = new float[in.readInt() * (t.rotation ? 4 : 3)];
                for (int k = 0; k < t.values.length; k++) t.values[k] = in.readFloat();
                m.tracks.add(t);
            }
            int vertices = in.readInt(), indices = in.readInt();
            m.vertices = bytes(in, vertices * 24);
            m.indices = bytes(in, indices * 4);
            return m;
        }
    }

    private static ByteBuffer bytes(DataInputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        in.readFully(b);
        ByteBuffer d = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder());
        d.put(b).position(0);
        return d;
    }

    int index(String name) {
        for (int i = 0; i < nodes.length; i++) if (nodes[i].name.equals(name)) return i;
        return -1;
    }

    /** How far it reaches at most in each direction from its middle on the ground, metres: along, up, across. */
    float[] reach() {
        pose(new float[nodes.length], 0, 0);
        float[] out = {.5f, .5f, .5f};
        for (Node n : nodes) if (!n.inside) for (int i = n.first; i < n.first + n.count; i += 3) {
            int at = indices.getInt(i * 4) * 24;
            float x = vertices.getFloat(at), y = vertices.getFloat(at + 4), z = vertices.getFloat(at + 8);
            for (int k = 0; k < 3; k++) out[k] = Math.max(out[k], Math.abs(n.world[k] * x + n.world[4 + k] * y + n.world[8 + k] * z + n.world[12 + k]));
        }
        return out;
    }

    /**
     * Places every part. open[i] is how far part i is open (0..1), following the maker's own
     * animation; roll is the wheel angle and steer that of the front wheels to the left, in radians.
     */
    void pose(float[] open, float roll, float steer) {
        for (int i = 0; i < nodes.length; i++) { // parents always come before their children
            Node n = nodes[i];
            float tx = n.t[0], ty = n.t[1], tz = n.t[2];
            System.arraycopy(n.r, 0, q, 0, 4);
            if (open[i] > 0) {
                for (Track t : tracks) {
                    if (t.node != i) continue;
                    int size = t.rotation ? 4 : 3, keys = t.values.length / size;
                    float at = Mat.clamp(open[i], 0, 1) * (keys - 1);
                    int k = Math.min(keys - 2, (int) at);
                    float f = at - k, len = 0;
                    if (!t.rotation) {
                        tx = Mat.lerp(t.values[k * 3], t.values[k * 3 + 3], f);
                        ty = Mat.lerp(t.values[k * 3 + 1], t.values[k * 3 + 4], f);
                        tz = Mat.lerp(t.values[k * 3 + 2], t.values[k * 3 + 5], f);
                        continue;
                    }
                    for (int c = 0; c < 4; c++) {
                        q[c] = Mat.lerp(t.values[k * 4 + c], t.values[k * 4 + 4 + c], f);
                        len += q[c] * q[c];
                    }
                    len = (float) Math.sqrt(len);
                    for (int c = 0; c < 4; c++) q[c] /= len;
                }
            }
            if (roll != 0 && n.name.endsWith("Wheel_Roll")) {
                q[0] = q[1] = 0;
                q[2] = (float) Math.sin(-roll / 2);
                q[3] = (float) Math.cos(-roll / 2);
            }
            if (steer != 0 && n.name.endsWith("Front_Wheel")) {
                q[0] = q[2] = 0;
                q[1] = (float) Math.sin(steer / 2);
                q[3] = (float) Math.cos(steer / 2);
            }
            Mat.trs(local, tx, ty, tz, q[0], q[1], q[2], q[3]);
            if (n.parent < 0) System.arraycopy(local, 0, n.world, 0, 16);
            else Mat.mul(n.world, nodes[n.parent].world, local);
        }
    }
}
