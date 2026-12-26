package id.anima;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;

/**
 * One film of the dashcam: an MP4 file with H.264 pictures that any player shows. Android's own writer leaves nothing that can be
 * read when the power goes in the middle, and that is just when a film matters. So the pictures go into NAME.part, a line for each
 * of them into NAME.idx, and only the last step puts the table of contents behind the pictures; where that step is missing, repair()
 * does it later. No Android classes, so the PC can test it.
 */
final class Mp4 implements AutoCloseable {
    static final String PART = ".part", INDEX = ".idx", DONE = ".mp4";
    /** In front of the pictures: what kind of file it is, and the head of the box that holds them, with room for 8 bytes of length. */
    private static final int HEAD = 24 + 16;
    /** One line: length, 1 for a picture that needs no other, microseconds since the first one, and a sum that shows a torn line. */
    private static final int LINE = 20, SUM = 0x54524158;
    private static final int SCALE = 90_000;

    private final File part, index;
    private final RandomAccessFile film, lines;
    private long at = HEAD, first = -1, last;
    private int count;

    /** config: the stream's SPS and PPS as the encoder gives them, each behind a start code. */
    Mp4(File folder, String name, int wide, int high, byte[] config) throws IOException {
        part = new File(folder, name + PART);
        index = new File(folder, name + INDEX);
        film = new RandomAccessFile(part, "rw");
        lines = new RandomAccessFile(index, "rw");
        film.setLength(0);
        lines.setLength(0);
        film.write(head(0));
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        d.writeInt(SUM);
        d.writeInt(wide);
        d.writeInt(high);
        d.writeInt(config.length);
        d.write(config);
        lines.write(b.toByteArray());
        save();
    }

    private static byte[] head(long pictures) {
        Box b = new Box();
        b.open("ftyp").text("isom").i32(0x200).text("isom").text("avc1").close();
        b.i32(1).text("mdat").i64(16 + pictures);
        return b.bytes();
    }

    /**
     * One picture as the encoder gives it, with start codes, in the first n bytes; they are changed. us: when, by any clock.
     * Twenty a second for hours: so nothing is copied, or the head unit's memory fills with what is left of them.
     */
    void add(byte[] picture, int n, boolean key, long us) throws IOException {
        if (first < 0) first = us;
        long t = Math.max(us - first, count == 0 ? 0 : last + 1);
        byte[] p = picture;
        if (!inPlace(picture, n)) { // rare
            p = lengths(java.util.Arrays.copyOf(picture, n));
            n = p.length;
        }
        film.seek(at);
        film.write(p, 0, n);
        lines.write(line(n, key, t));
        at += n;
        last = t;
        count++;
    }

    /** Milliseconds from the first picture to the last. */
    long length() { return last / 1000; }

    int count() { return count; }

    /** What has been written so far survives a loss of power. The pictures first: no line may speak of one that is not there. */
    void save() throws IOException {
        film.getChannel().force(false);
        lines.getChannel().force(false);
    }

    /** Leaves the parts for repair(). */
    @Override public void close() throws IOException {
        try { film.close(); } finally { lines.close(); }
    }

    private static byte[] line(int size, boolean key, long t) {
        byte[] b = new byte[LINE];
        put(b, 0, size);
        put(b, 4, key ? 1 : 0);
        put(b, 8, (int) (t >> 32));
        put(b, 12, (int) t);
        put(b, 16, size ^ (key ? 1 : 0) ^ (int) (t >> 32) ^ (int) t ^ SUM);
        return b;
    }

    private static void put(byte[] b, int at, int v) { for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >> 24 - 8 * i); }

    private static int get(byte[] b, int at) { return (b[at] & 255) << 24 | (b[at + 1] & 255) << 16 | (b[at + 2] & 255) << 8 | b[at + 3] & 255; }

    /** Writes the length of each part over its start code, where all of those have four bytes, too; false if not, and then nothing has changed. */
    static boolean inPlace(byte[] b, int n) {
        if (n < 5 || b[0] != 0 || b[1] != 0 || b[2] != 0 || b[3] != 1) return false;
        int from = 4;
        for (int round = 0; round < 2; round++) { // first only looks
            from = 4;
            for (int i = 4; i + 2 < n; i++) {
                if (b[i + 2] > 1 || b[i + 2] < 0) { // most of the time three steps at once
                    i += 2;
                    continue;
                }
                if (b[i] != 0 || b[i + 1] != 0 || b[i + 2] != 1) continue;
                if (round == 0 && (i <= from || b[i - 1] != 0)) return false;
                if (round == 1) put(b, from - 4, i - 1 - from);
                from = i + 3;
                i += 2;
            }
        }
        put(b, from - 4, n - from);
        return true;
    }

    /** The parts of a picture, each behind its length instead of a start code. */
    static byte[] lengths(byte[] b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(b.length + 16);
        for (int[] n : parts(b)) {
            byte[] size = new byte[4];
            put(size, 0, n[1] - n[0]);
            o.write(size, 0, 4);
            o.write(b, n[0], n[1] - n[0]);
        }
        return o.toByteArray();
    }

    /** From where to where each part goes, without its start code. */
    private static java.util.List<int[]> parts(byte[] b) {
        java.util.List<int[]> all = new java.util.ArrayList<>();
        int from = -1;
        for (int i = 0; i + 2 < b.length; i++) {
            if (b[i + 2] > 1 || b[i + 2] < 0) { // most of the time three steps at once
                i += 2;
                continue;
            }
            if (b[i] != 0 || b[i + 1] != 0 || b[i + 2] != 1) continue;
            if (from >= 0) all.add(new int[]{from, i > from && b[i - 1] == 0 ? i - 1 : i});
            from = i + 3;
            i += 2;
        }
        if (from >= 0) all.add(new int[]{from, b.length});
        else if (b.length > 0) all.add(new int[]{0, b.length});
        return all;
    }

    /**
     * Turns the parts of a film into the film. to: its name without the ending, or null to have it named by its length.
     * Returns it, or null if there was not one whole picture; the parts are gone in any case.
     */
    static File finish(File folder, String name, Namer to) throws IOException {
        File part = new File(folder, name + PART), index = new File(folder, name + INDEX);
        Table t = Table.read(index, part.length());
        if (t != null) t.trim(part);
        if (t == null || t.count == 0) {
            part.delete();
            index.delete();
            return null;
        }
        try (RandomAccessFile f = new RandomAccessFile(part, "rw")) {
            f.setLength(HEAD + t.bytes); // what came after the last whole picture; also when this was begun before
            f.seek(HEAD + t.bytes);
            f.write(t.contents());
            f.seek(0);
            f.write(head(t.bytes));
            FileChannel c = f.getChannel();
            c.force(true);
        }
        File done = new File(folder, to.name(t.length()) + DONE);
        if (!part.renameTo(done)) throw new IOException("cannot name " + done);
        index.delete();
        return done;
    }

    interface Namer { String name(long ms); }

    /** What the lines say. */
    private static final class Table {
        int wide, high, count;
        byte[] config;
        int[] size = new int[2048];
        boolean[] key = new boolean[2048];
        long[] at = new long[2048];
        long bytes;

        /** Null without a whole beginning. all: how long the file with the pictures is. */
        static Table read(File index, long all) throws IOException {
            byte[] b = new byte[(int) Math.min(index.length(), 1 << 24)];
            try (RandomAccessFile f = new RandomAccessFile(index, "r")) { f.readFully(b); }
            if (b.length < 16 || get(b, 0) != SUM) return null;
            Table t = new Table();
            t.wide = get(b, 4);
            t.high = get(b, 8);
            int n = get(b, 12);
            if (n < 1 || n > 1024 || b.length < 16 + n) return null;
            t.config = java.util.Arrays.copyOfRange(b, 16, 16 + n);
            for (int i = 16 + n; i + LINE <= b.length; i += LINE) {
                int size = get(b, i), key = get(b, i + 4), high = get(b, i + 8), low = get(b, i + 12);
                if ((size ^ key ^ high ^ low ^ SUM) != get(b, i + 16) || size <= 0 || HEAD + t.bytes + size > all) break;
                long at = (long) high << 32 | low & 0xffffffffL;
                if (t.count > 0 && at <= t.at[t.count - 1]) break;
                if (t.count == t.size.length) {
                    t.size = java.util.Arrays.copyOf(t.size, 2 * t.count);
                    t.key = java.util.Arrays.copyOf(t.key, 2 * t.count);
                    t.at = java.util.Arrays.copyOf(t.at, 2 * t.count);
                }
                t.size[t.count] = size;
                t.key[t.count] = key == 1;
                t.at[t.count++] = at;
                t.bytes += size;
            }
            return t;
        }

        /** Some disks keep a file's length and lose its end, which is all zeros then: such pictures at the end do not count. */
        void trim(File part) throws IOException {
            try (RandomAccessFile f = new RandomAccessFile(part, "r")) {
                while (count > 0) {
                    f.seek(HEAD + bytes - size[count - 1]);
                    int first = size[count - 1] < 5 ? 0 : f.readInt();
                    if (first > 0 && first <= size[count - 1] - 4) return;
                    bytes -= size[--count];
                }
            }
        }

        /** Milliseconds, the last picture included. */
        long length() { return (units(count - 1) + gap(count - 1)) * 1000 / SCALE; }

        private long units(int i) { return at[i] * SCALE / 1_000_000; }

        /** How long a picture stays; the last one as long as the one before it. */
        private long gap(int i) { return i + 1 < count ? units(i + 1) - units(i) : i > 0 ? units(i) - units(i - 1) : SCALE / 20; }

        /** The table of contents. */
        byte[] contents() {
            long all = units(count - 1) + gap(count - 1);
            Box b = new Box();
            b.open("moov");
            b.open("mvhd").i32(0).i32(0).i32(0).i32(SCALE).i32((int) all).i32(0x10000).i16(0x100).i16(0).i64(0).matrix();
            for (int i = 0; i < 6; i++) b.i32(0);
            b.i32(2).close();
            b.open("trak");
            b.open("tkhd").i32(3).i32(0).i32(0).i32(1).i32(0).i32((int) all).i64(0).i32(0).i32(0).matrix().i32(wide << 16).i32(high << 16).close();
            b.open("mdia");
            b.open("mdhd").i32(0).i32(0).i32(0).i32(SCALE).i32((int) all).i16(0x55c4).i16(0).close();
            b.open("hdlr").i32(0).i32(0).text("vide").i32(0).i32(0).i32(0).text("Dashcam").i8(0).close();
            b.open("minf");
            b.open("vmhd").i32(1).i64(0).close();
            b.open("dinf").open("dref").i32(0).i32(1).open("url ").i32(1).close().close().close();
            b.open("stbl");
            b.open("stsd").i32(0).i32(1).open("avc1").i32(0).i16(0).i16(1).i64(0).i64(0).i16(wide).i16(high).i32(0x480000).i32(0x480000).i32(0).i16(1);
            for (int i = 0; i < 8; i++) b.i32(0);
            b.i16(0x18).i16(0xffff);
            avcC(b);
            b.close().close();
            b.open("stts").i32(0);
            int runs = b.size(), n = 0;
            b.i32(0);
            for (int i = 0; i < count; ) {
                int from = i;
                long gap = gap(i);
                while (i < count && gap(i) == gap) i++;
                b.i32(i - from).i32((int) gap);
                n++;
            }
            b.set(runs, n).close();
            b.open("stss").i32(0);
            int keys = b.size();
            n = 0;
            b.i32(0);
            for (int i = 0; i < count; i++) if (key[i]) {
                b.i32(i + 1);
                n++;
            }
            b.set(keys, n).close();
            b.open("stsc").i32(0).i32(1).i32(1).i32(1).i32(1).close(); // each picture is a chunk of its own
            b.open("stsz").i32(0).i32(0).i32(count);
            for (int i = 0; i < count; i++) b.i32(size[i]);
            b.close();
            b.open("stco").i32(0).i32(count);
            long at = HEAD;
            for (int i = 0; i < count; i++) {
                b.i32((int) at); // a film of a minute stays far below 4 GB
                at += size[i];
            }
            b.close();
            b.close().close().close().close().close();
            return b.bytes();
        }

        private void avcC(Box b) {
            byte[] sps = null, pps = null;
            for (int[] n : parts(config)) {
                byte[] p = java.util.Arrays.copyOfRange(config, n[0], n[1]);
                if ((p[0] & 31) == 7) sps = p;
                else if ((p[0] & 31) == 8) pps = p;
            }
            if (sps == null || pps == null || sps.length < 4) return;
            b.open("avcC").i8(1).i8(sps[1]).i8(sps[2]).i8(sps[3]).i8(0xff).i8(0xe1).i16(sps.length).raw(sps).i8(1).i16(pps.length).raw(pps).close();
        }
    }

    /** Writes the boxes that such a file is made of. */
    private static final class Box {
        private byte[] b = new byte[4096];
        private int n;
        private final int[] open = new int[16];
        private int deep;

        Box open(String kind) {
            open[deep++] = n;
            return i32(0).text(kind);
        }

        Box close() {
            int from = open[--deep];
            put(b, from, n - from);
            return this;
        }

        int size() { return n; }
        Box set(int at, int v) { put(b, at, v); return this; }
        Box i8(int v) {
            if (n + 8 > b.length) b = java.util.Arrays.copyOf(b, 2 * b.length);
            b[n++] = (byte) v;
            return this;
        }
        Box i16(int v) { return i8(v >> 8).i8(v); }
        Box i32(int v) { return i16(v >> 16).i16(v); }
        Box i64(long v) { return i32((int) (v >> 32)).i32((int) v); }
        Box text(String s) { for (int i = 0; i < s.length(); i++) i8(s.charAt(i)); return this; }
        Box raw(byte[] a) { for (byte x : a) i8(x); return this; }
        /** Not turned, not scaled. */
        Box matrix() { return i32(0x10000).i32(0).i32(0).i32(0).i32(0x10000).i32(0).i32(0).i32(0).i32(0x40000000); }
        byte[] bytes() { return java.util.Arrays.copyOf(b, n); }
    }
}
