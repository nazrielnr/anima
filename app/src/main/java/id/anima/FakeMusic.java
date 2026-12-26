package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaDescription;
import android.media.session.MediaSession;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/** Some made-up songs for the played car of the demo: they make no sound, but the keys, the line and the list do what they do in the car. */
final class FakeMusic {
    private static final String[][] SONG = {{"Lampu Kota", "Senja Utara", "Jalan Pulang", "214"}, {"Hujan di Tol", "Senja Utara", "Jalan Pulang", "187"}, {"Kilometer Nol", "Senja Utara", "Jalan Pulang", "243"},
            {"Pagi di Dago", "Ruang Tengah", "Lantai Dua", "201"}, {"Rambu Biru", "Ruang Tengah", "Lantai Dua", "226"}, {"Peta Lama", "Ruang Tengah", "Lantai Dua", "258"}};
    private static final int PICTURE = 480;

    private final CarState state;
    private final Bitmap[] picture = new Bitmap[SONG.length];
    final List<MediaSession.QueueItem> queue = new ArrayList<>();
    int now;
    private long base, since;

    FakeMusic(CarState s) {
        state = s;
        for (int i = 0; i < SONG.length; i++) queue.add(new MediaSession.QueueItem(new MediaDescription.Builder().setMediaId("" + i).setTitle(SONG[i][0]).setSubtitle(SONG[i][1]).build(), i));
        base = 61_000;
    }

    void tell() {
        String[] s = SONG[now];
        state.title = s[0];
        state.artist = s[1];
        state.album = s[2];
        state.duration = Integer.parseInt(s[3]) * 1000L;
        if (picture[now] == null) picture[now] = paint(s[2].hashCode());
        state.art = picture[now];
        advance();
    }

    void advance() {
        state.position = state.playing ? base + SystemClock.elapsedRealtime() - since : base;
        if (state.position < state.duration) return;
        go(now + 1);
    }

    void toggle() {
        advance();
        base = state.position;
        since = SystemClock.elapsedRealtime();
        state.playing = !state.playing;
    }

    void go(int to) {
        now = Math.floorMod(to, SONG.length);
        seek(0);
        tell();
    }

    void seek(long ms) {
        base = state.position = ms;
        since = SystemClock.elapsedRealtime();
    }

    /** A cover: rings on a dark ground, another place for each album. */
    private static Bitmap paint(int seed) {
        Bitmap b = Bitmap.createBitmap(PICTURE, PICTURE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        java.util.Random any = new java.util.Random(seed);
        c.drawColor(0xff15181d);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.4f);
        float x = PICTURE * (.25f + .5f * any.nextFloat()), y = PICTURE * (.3f + .5f * any.nextFloat());
        for (int i = 0; i < 26; i++) {
            p.setColor(0xffd9dee6);
            p.setAlpha(Math.max(12, 210 - i * 8));
            c.drawCircle(x, y, 14 + i * i * .62f + i * 5, p);
        }
        return b;
    }
}
