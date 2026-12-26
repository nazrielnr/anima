package id.anima;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Makes films of a minute each out of the dashcam's pictures, with the head unit's own video chip, and keeps their folder within its size. */
final class Recorder {
    interface Listener {
        /** It cannot go on: no room, the stick is gone, or the chip has given up. Called on any thread. */
        void onFailed(String why);
    }

    private static final String TAG = "AnimaDashcam", KIND = "video/avc";
    private static final int BITS = 5_000_000, RATE = 20;
    static final long FILM_MS = 60_000;
    /** What was filmed longer ago survives a loss of power. */
    private static final long SAVE_MS = 2000;
    /** A film that is broken off sooner has nothing on it; so no two get the same name. */
    private static final long LEAST_MS = 2000;
    /** So many pictures may wait for a slow stick, about 10 s; then some are left out. */
    private static final int WAITING = 200;

    private final File folder;
    private final long most, spare;
    private final Listener listener;
    private final HandlerThread chipThread = new HandlerThread("dashcam-chip"), fileThread = new HandlerThread("dashcam-file");
    private final Handler file;
    private final MediaCodec chip;
    private final Surface in;
    private final AtomicInteger waiting = new AtomicInteger();
    /** For the pictures on their way to the disk, used again and again. */
    private final ArrayBlockingQueue<byte[]> spares = new ArrayBlockingQueue<>(8);
    private final Paint plain = new Paint();
    private volatile boolean stopped;
    /** Used by the file thread only. */
    private Mp4 film;
    private String name;
    private long begun, beganUs, savedAt;
    private byte[] config;
    private boolean cut, lost;
    private CountDownLatch cutDone;

    /** folder: where the films go; most: bytes they may take, of which spare stay free on the disk in any case. */
    Recorder(File folder, long most, long spare, Listener listener) throws IOException {
        this.folder = folder;
        this.most = most;
        this.spare = spare;
        this.listener = listener;
        MediaFormat f = MediaFormat.createVideoFormat(KIND, DashFrame.WIDE, DashFrame.HIGH);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, BITS);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, RATE);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileMain); // every phone plays it
        f.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31);
        chipThread.start();
        fileThread.start();
        file = new Handler(fileThread.getLooper());
        MediaCodec c = null;
        try {
            c = MediaCodec.createEncoderByType(KIND);
            c.setCallback(new Out(), new Handler(chipThread.getLooper()));
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            in = c.createInputSurface();
            c.start();
        } catch (IllegalStateException | IllegalArgumentException e) { // CodecException is one, too
            if (c != null) c.release();
            chipThread.quit();
            fileThread.quit();
            throw new IOException("no video chip: " + e);
        }
        chip = c;
        Log.i(TAG, "films to " + folder + " with " + chip.getName());
    }

    /** The next picture. Not from two threads at once, and not after stop(). */
    void picture(Bitmap b) {
        try {
            Canvas c = in.lockHardwareCanvas();
            c.drawBitmap(b, 0, 0, plain);
            in.unlockCanvasAndPost(c);
        } catch (IllegalStateException | IllegalArgumentException e) {
            fail("picture: " + e);
        }
    }

    /** Ends the film that is being made, so that it can be watched, and goes on with the next one. Waits for it a moment. */
    void cut() {
        CountDownLatch done = new CountDownLatch(1);
        file.post(() -> {
            if (film == null || film.length() < LEAST_MS) {
                done.countDown();
                return;
            }
            cut = true;
            cutDone = done;
            key();
        });
        try {
            done.await(1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** No more pictures for now: what there is becomes a film. */
    void rest() { file.post(this::end); }

    /** Remembers that something has happened. */
    void incident(long at, int kind, int kmh) {
        file.post(() -> {
            File f = new File(folder, Shelf.incident(at, kind, kmh));
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.getFD().sync();
                Log.i(TAG, "incident " + f.getName());
            } catch (IOException e) {
                fail("incident: " + e);
            }
        });
    }

    /** Ends it for good; the last film is whole when this returns, unless the disk is very slow. */
    void stop() {
        if (stopped) return;
        stopped = true;
        try {
            chip.stop();
        } catch (IllegalStateException e) {
            Log.w(TAG, "stop: " + e);
        }
        chip.release();
        in.release();
        chipThread.quitSafely();
        file.post(this::end);
        fileThread.quitSafely();
        try {
            fileThread.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void fail(String why) {
        if (stopped) return;
        Log.w(TAG, why);
        listener.onFailed(why);
    }

    private void key() {
        Bundle b = new Bundle();
        b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
        try {
            if (!stopped) chip.setParameters(b);
        } catch (IllegalStateException e) { /* it ends just now */ }
    }

    /** Takes from the chip what it has made. */
    private final class Out extends MediaCodec.Callback {
        @Override public void onInputBufferAvailable(MediaCodec c, int n) { }

        @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat f) {
            ByteBuffer a = f.getByteBuffer("csd-0"), b = f.getByteBuffer("csd-1");
            if (a == null || b == null) return;
            byte[] both = new byte[a.remaining() + b.remaining()];
            int n = a.remaining();
            a.get(both, 0, n);
            b.get(both, n, both.length - n);
            file.post(() -> config = both);
        }

        @Override public void onOutputBufferAvailable(MediaCodec c, int n, MediaCodec.BufferInfo i) {
            try {
                ByteBuffer b = c.getOutputBuffer(n);
                if (b != null && i.size > 0 && (i.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    int size = i.size;
                    byte[] p = spares.poll();
                    if (p == null || p.length < size) p = new byte[Math.max(1 << 17, 2 * size)];
                    b.position(i.offset);
                    b.get(p, 0, size);
                    byte[] full = p;
                    boolean key = (i.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                    long us = i.presentationTimeUs, at = System.currentTimeMillis() - (System.nanoTime() / 1000 - us) / 1000;
                    boolean room = waiting.incrementAndGet() < WAITING;
                    file.post(() -> {
                        waiting.decrementAndGet();
                        write(room ? full : null, size, key, us, at);
                        spares.offer(full);
                    });
                }
                c.releaseOutputBuffer(n, false);
            } catch (IllegalStateException e) {
                fail("chip: " + e);
            }
        }

        @Override public void onError(MediaCodec c, MediaCodec.CodecException e) { fail("chip: " + e); }
    }

    // ---- on the file thread

    /** p: null if there was no room for it to wait. at: when it was taken. */
    private void write(byte[] p, int size, boolean key, long us, long at) {
        if (p == null) {
            if (!lost) Log.w(TAG, "the disk is too slow, pictures are left out");
            lost = true; // those after it need it, up to the next one that stands alone
            return;
        }
        if (lost && !key) return;
        lost = false;
        try {
            if (film != null && key && (cut || us - beganUs >= FILM_MS * 1000)) end();
            if (film == null) {
                if (!key || config == null) {
                    key();
                    return;
                }
                begin(us, at);
            }
            film.add(p, size, key, us);
            if (us - savedAt >= SAVE_MS * 1000) {
                film.save();
                savedAt = us;
            }
        } catch (IOException e) {
            broken(e);
        }
    }

    private void begin(long us, long at) throws IOException {
        room();
        if (!folder.isDirectory()) throw new IOException("no folder " + folder);
        begun = at;
        beganUs = savedAt = us;
        name = Shelf.name(at);
        film = new Mp4(folder, name, DashFrame.WIDE, DashFrame.HIGH, config);
    }

    private void end() {
        if (film != null) try {
            film.save();
            film.close();
            film = null;
            long from = begun;
            File f = Mp4.finish(folder, name, ms -> Shelf.film(from, ms));
            if (f != null) Log.i(TAG, "film " + f.getName() + " " + (f.length() >> 10) + " KB");
        } catch (IOException e) {
            broken(e);
        }
        cut = false;
        if (cutDone != null) cutDone.countDown();
        cutDone = null;
    }

    private void broken(IOException e) {
        Mp4 f = film;
        film = null;
        if (f != null) try { f.close(); } catch (IOException again) { Log.i(TAG, "close: " + again); }
        fail("file: " + e);
    }

    /** Makes room for the next film. */
    private void room() {
        Shelf s = Shelf.read(folder);
        long used = 0;
        for (Shelf.Film f : s.films) used += f.bytes;
        List<File> go = s.tooMuch(Math.max(0, Math.min(most, used + folder.getUsableSpace() - spare)));
        for (File f : go) if (!f.delete()) Log.w(TAG, "cannot delete " + f.getName());
        if (!go.isEmpty()) Log.i(TAG, "made room: " + go.size() + " files");
    }

    /** Makes films of what a loss of power has left behind. */
    static void repair(File folder) {
        String[] all = folder.list();
        if (all != null) for (String n : all) {
            if (!n.endsWith(Mp4.PART) && !n.endsWith(Mp4.INDEX)) continue;
            String name = n.substring(0, n.lastIndexOf('.'));
            long from = Shelf.time(name);
            if (from < 0 || n.endsWith(Mp4.INDEX) && new File(folder, name + Mp4.PART).exists()) continue;
            try {
                if (n.endsWith(Mp4.INDEX)) { // its film is done already
                    new File(folder, n).delete();
                    continue;
                }
                File f = Mp4.finish(folder, name, ms -> Shelf.film(from, ms));
                Log.i(TAG, "repaired " + (f == null ? name + ": nothing in it" : f.getName()));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "repair " + name + ": " + e);
            }
        }
    }
}
