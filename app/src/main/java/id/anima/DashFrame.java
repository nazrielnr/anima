package id.anima;

import java.nio.ByteBuffer;

/**
 * What the dashcam (F-Vision, on USB) says of itself. It passes for a memory stick; one file on it holds a head with its state,
 * and behind that the picture it takes just now, as JPEG. Both change while the file stays, so nothing of it may come out of a
 * cache. How this was found out stands in docs/DASHCAM.md. No Android classes, so the PC can test it.
 */
final class DashFrame {
    static final String FILE = "VSFILE";
    /** Bytes of the head, where the picture begins, the most that it can have, and the measure in which all is read. */
    static final int HEAD = 512, PICTURE = 0x2200, MOST = 0x4b000, BLOCK = 512;
    static final int WIDE = 1280, HIGH = 720;

    /** What is known: there is none, it sends no picture, or some of the others. CARD: its memory card is there; PLAYS: its own app shows a recording. */
    static final int ABSENT = 0, WAITS = 1, SEEN = 2, RECORDS = 4, CARD = 8, PLAYS = 16;
    /** What DashcamService adds about the launcher's own films: one is being made; they are switched off; there is a memory stick; they are to go there; they cannot be written. */
    static final int FILMS = 32, OFF = 64, STICK = 128, TO_STICK = 256, FAILS = 512;

    /** Places in the head, and the bits of its state. */
    private static final int STATE = 0, SIZE = 12, NUMBER = 16, MARK = 0x2c;
    private static final int ON_CARD = 0x200, RECORDING = 0x4000, PLAYBACK = 0x8000;

    private DashFrame() { }

    /** Bytes of the picture, or 0 if there is none. head: in little endian, as all of these. */
    static int size(ByteBuffer head) {
        int n = head.getInt(SIZE);
        return n < 16 || n > MOST || head.getShort(STATE) == 0 ? 0 : n;
    }

    /** Counts the pictures. */
    static int number(ByteBuffer head) { return head.getInt(NUMBER); }

    static int state(ByteBuffer head) {
        int s = head.getShort(STATE);
        return SEEN | ((s & RECORDING) != 0 ? RECORDS : 0) | ((s & ON_CARD) != 0 ? CARD : 0) | ((s & PLAYBACK) != 0 ? PLAYS : 0);
    }

    /** So much has to be read for a picture of this size. */
    static int blocks(int size) { return (size + BLOCK - 1) / BLOCK * BLOCK; }

    /** Whether the picture that begins at from belongs to the head: the next one may have come while it was read. */
    static boolean whole(ByteBuffer head, ByteBuffer picture, int from, int size) {
        return picture.getInt(from + (size - 8) / 4 * 4) == head.getInt(MARK);
    }
}
