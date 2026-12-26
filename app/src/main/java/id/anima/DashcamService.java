package id.anima;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Films what the dashcam sees, watches for incidents, and draws the picture into one of the launcher's windows. It goes on while other
 * apps are in front. It has a process of its own, because Android ends every process that still has a file open on a memory stick when
 * that is pulled out, and the launcher must not go with it. From the dashcam it only reads: nothing is ever written to it.
 */
public final class DashcamService extends Service {
    /** Takes a binder that is told the state, the colour around the picture, and a surface or 0 for none. */
    static final int SHOW = 1;
    /** To that binder: what is known now, see DashFrame; and that something has happened, see Shelf. */
    static final int STATE = 2, HAPPENED = 3;
    /** Keep what is seen now; end the film that is being made, and wait for it; film or not (0, 1); to the unit or to a stick (0, 1). */
    static final int MARK = 4, CUT = 5, RECORD = 6, PLACE = 7;

    static final String TAG = "AnimaDashcam", CHANNEL = "dashcam";
    /** Linux' O_DIRECT, which Android has no name for: past the cache, or the same picture would come again and again. */
    private static final int DIRECT = Build.SUPPORTED_ABIS[0].startsWith("arm") ? 0x10000 : 0x4000;
    /** So much is asked for at once. */
    private static final int PIECE = 0x10000;
    /** How long to wait before the dashcam is looked for again, for the next picture, and until a picture counts as old. */
    private static final int LOOK_MS = 1000, NEXT_MS = 6, OLD_MS = 2500;
    /** In a window no wider than this the picture is read at half its size, as long as it is not filmed, which takes less than half the time. */
    private static final int HALF = 800;
    /** After a film could not be written. */
    private static final long AGAIN_MS = 5000;
    /** The unit says that it goes to sleep, a moment before it ends all apps, and that it is awake. */
    private static final String UNIT = "com.nwd.action.ACTION_MCU_STATE_CHANGE", UNIT_STATE = "extra_mcu_state", ASLEEP = "3";

    /** Guards what the launcher has given; whoever draws holds it, so nothing is drawn once the surface has been taken back. */
    private final Object lock = new Object();
    private Surface surface;
    private IBinder told;
    private int ground, said = -1;
    private Thread reader;
    private volatile int wide;
    /** The window shows the empty ground. */
    private volatile boolean empty;
    /** The stick has failed: the films go to the unit until another one comes. */
    private volatile boolean badStick;
    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF at = new RectF();

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences kept;
    private volatile boolean ended, asleep, films, onStick, stickThere;
    /** Used by the thread that draws; also asked by others, who only ever pass something on to it. */
    private volatile Recorder recorder;
    private volatile long failedAt = -AGAIN_MS;
    private volatile String failed;
    /** What the dashcam says of itself. */
    private volatile int seen = DashFrame.WAITS;

    private final CarState car = new CarState();
    private CarSignals signals;
    private final Shocks shocks = new Shocks();
    private long shocksToldAt;

    // ---- its life

    @Override public void onCreate() {
        super.onCreate();
        Helper.borrows = true;
        kept = getSharedPreferences("dashcam", MODE_PRIVATE); // used by this process only
        films = kept.getBoolean("films", true);
        onStick = kept.getBoolean("stick", false);
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, "Dashcam", NotificationManager.IMPORTANCE_LOW));
        registerReceiver(unit, new IntentFilter(UNIT));
        if (!Prefs.on(this, Prefs.DEMO, false)) {
            Profile profile = Garage.now(this);
            Vehicle.now = profile.vehicle;
            signals = new CarSignals(this, car, Garage.sources(this, profile), true, shown -> { });
            signals.watch(new Fusion.Watcher() {
                @Override public void onSpeed(float kmh, long now) { happened(shocks.speed(kmh, now)); }
                @Override public void onWheel(float degrees, float kmh, long now) { happened(shocks.steering(degrees, kmh, now)); }
            });
            signals.start();
        }
        SensorManager m = getSystemService(SensorManager.class);
        Sensor s = m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (s != null) m.registerListener(feels, s, 20_000);
        Log.i(TAG, "shock sensor: " + (s == null ? "none" : s.getName() + " up to " + s.getMaximumRange()));
        synchronized (lock) {
            reader = new Thread(this::read, "dashcam");
            reader.start();
        }
        new Thread(this::draws, "dashcam-draw").start();
    }

    /** It goes on after the launcher's window is gone, and says so in the status bar. */
    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(1, sign());
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return door; }

    @Override public void onDestroy() {
        ended = true;
        show(null, null, 0);
        unregisterReceiver(unit);
        getSystemService(SensorManager.class).unregisterListener(feels);
        if (signals != null) signals.stop();
        super.onDestroy();
    }

    private Notification sign() {
        return (Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this)).setSmallIcon(R.drawable.dashcam).setContentTitle("Dashcam").setContentText(Lang.t(recorder != null ? "Merekam" : films ? "Menunggu gambar" : "Tidak merekam"))
                .setOngoing(true).setShowWhen(false).setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, HomeActivity.class), 0)).build();
    }

    private final BroadcastReceiver unit = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Object state = i.getExtras() == null ? null : i.getExtras().get(UNIT_STATE);
            asleep = state != null && ASLEEP.equals(state.toString());
            Log.i(TAG, "unit " + state);
            synchronized (lock) { lock.notifyAll(); }
        }
    };

    // ---- the launcher

    private final Binder door = new Binder() {
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
            if (getCallingUid() != Process.myUid()) return false;
            if (code == SHOW) {
                IBinder to = in.readStrongBinder();
                int color = in.readInt();
                show(in.readInt() == 0 ? null : Surface.CREATOR.createFromParcel(in), to, color);
            } else if (code == MARK) main.post(() -> keep(Shelf.MARK, Float.isNaN(car.kmh) ? 0 : car.kmh));
            else if (code == CUT) {
                Recorder r = recorder;
                if (r != null) r.cut();
            } else if (code == RECORD) {
                films = in.readInt() != 0;
                kept.edit().putBoolean("films", films).apply();
                failedAt = -AGAIN_MS;
            } else if (code == PLACE) {
                onStick = in.readInt() != 0;
                kept.edit().putBoolean("stick", onStick).apply();
                badStick = false;
                failedAt = -AGAIN_MS;
            } else return false;
            synchronized (lock) { lock.notifyAll(); }
            return true;
        }
    };

    private void show(Surface s, IBinder to, int color) {
        synchronized (lock) {
            if (surface != null) surface.release(); // or the new one, which is the same window, could not be drawn on
            surface = s;
            if (to != null || s == null) told = to;
            ground = color;
            said = -1;
            empty = false;
            lock.notifyAll();
        }
        if (to != null) tell();
    }

    /** What the launcher shows: about the dashcam, and about the films. */
    private void tell() {
        int s = seen & ~(DashFrame.FILMS | DashFrame.OFF | DashFrame.STICK | DashFrame.TO_STICK | DashFrame.FAILS);
        if (recorder != null) s |= DashFrame.FILMS;
        if (!films) s |= DashFrame.OFF;
        if (stickThere) s |= DashFrame.STICK;
        if (onStick) s |= DashFrame.TO_STICK;
        if (failed != null) s |= DashFrame.FAILS;
        synchronized (lock) { if (said == s) return; }
        say(STATE, s);
        synchronized (lock) { said = s; }
        main.post(() -> { if (!ended) getSystemService(NotificationManager.class).notify(1, sign()); });
    }

    private void say(int code, int what) {
        synchronized (lock) {
            if (told == null) return;
            Parcel p = Parcel.obtain();
            p.writeInt(what);
            try {
                told.transact(code, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                told = null;
            } finally {
                p.recycle();
            }
        }
    }

    // ---- incidents

    private final SensorEventListener feels = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            long now = SystemClock.elapsedRealtime();
            happened(shocks.felt(e.values[0], e.values[1], e.values[2], car.driving && car.kmh > 5, now));
            if (now - shocksToldAt < 60_000) return;
            shocksToldAt = now;
            float most = shocks.most();
            if (car.driving) Log.i(TAG, "strongest shock in a minute: " + most + " g at " + car.kmh + " km/h");
        }
        @Override public void onAccuracyChanged(Sensor s, int to) { }
    };

    private void happened(int kind) {
        if (kind == Shocks.NOTHING) return;
        Log.i(TAG, Shelf.NAMES[kind] + ": " + shocks.force + " m/s2 at " + shocks.kmh + " km/h");
        keep(kind, shocks.kmh);
    }

    private void keep(int kind, float kmh) {
        Recorder r = recorder;
        if (r == null) return; // there is no film to keep
        r.incident(System.currentTimeMillis(), kind, Math.round(kmh));
        say(HAPPENED, kind);
    }

    // ---- the pictures: one thread reads and decodes them, the other draws them for the film and the window

    /** Pictures that can be used again, and the one that is to be drawn next. */
    private final ArrayBlockingQueue<Bitmap> free = new ArrayBlockingQueue<>(3), next = new ArrayBlockingQueue<>(1);

    private boolean wanted() { return !asleep && (films || surface != null); }

    /** Waits; for longer as long as nobody wants pictures. False when all is over. */
    private boolean rest(long ms) {
        synchronized (lock) {
            try {
                if (ms > 0) lock.wait(ms);
                while (!ended && !wanted()) lock.wait(LOOK_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            return !ended;
        }
    }

    private void read() {
        SharedMemory memory = null;
        ByteBuffer b = null;
        FileDescriptor file = null;
        try {
            if (Build.VERSION.SDK_INT >= 27) { // begins where a page does, as reading past the cache needs it
                memory = SharedMemory.create("dashcam", DashFrame.HEAD + DashFrame.MOST);
                b = memory.mapReadWrite();
            } else b = ByteBuffer.allocateDirect(DashFrame.HEAD + DashFrame.MOST);
            b.order(ByteOrder.LITTLE_ENDIAN);
            byte[] jpeg = new byte[DashFrame.MOST];
            BitmapFactory.Options how = new BitmapFactory.Options();
            how.inMutable = true;
            int last = -1; // kept when the file is opened again: the picture that stood still is not a new one
            long newAt = 0;
            while (rest(0)) {
                if (file == null) {
                    file = open();
                    newAt = SystemClock.uptimeMillis();
                    if (file == null) {
                        seen = DashFrame.ABSENT;
                        if (!rest(LOOK_MS)) return;
                        continue;
                    }
                }
                try {
                    fill(file, 0, b, 0, DashFrame.HEAD);
                    int size = DashFrame.size(b), number = DashFrame.number(b);
                    if (size == 0 || number == last) {
                        if (SystemClock.uptimeMillis() - newAt > OLD_MS) {
                            seen = DashFrame.WAITS;
                            file = close(file); // it may have begun anew
                            if (!rest(LOOK_MS)) return;
                        } else if (!rest(NEXT_MS)) return;
                        continue;
                    }
                    fill(file, DashFrame.PICTURE, b, DashFrame.HEAD, DashFrame.blocks(size));
                    last = number;
                    if (!DashFrame.whole(b, b, DashFrame.HEAD, size)) continue;
                    b.clear();
                    b.position(DashFrame.HEAD);
                    b.get(jpeg, 0, size);
                    how.inSampleSize = films || wide > HALF ? 1 : 2;
                    Bitmap old = free.poll();
                    how.inBitmap = old != null && old.getAllocationByteCount() >= 4 * DashFrame.WIDE * DashFrame.HIGH / how.inSampleSize / how.inSampleSize ? old : null;
                    Bitmap p = BitmapFactory.decodeByteArray(jpeg, 0, size, how);
                    if (p == null) continue;
                    newAt = SystemClock.uptimeMillis();
                    seen = DashFrame.state(b);
                    while (!next.offer(p, 100, TimeUnit.MILLISECONDS)) if (ended) return;
                } catch (ErrnoException | InterruptedIOException | IllegalArgumentException e) {
                    Log.i(TAG, "gone: " + e);
                    file = close(file);
                    if (!rest(LOOK_MS / 4)) return;
                }
            }
        } catch (ErrnoException e) {
            Log.w(TAG, "no memory: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close(file);
            if (Build.VERSION.SDK_INT >= 27 && memory != null) {
                if (b != null) SharedMemory.unmap(b);
                memory.close();
            }
        }
    }

    private void draws() {
        long lookedAt = -LOOK_MS;
        Recorder.repair(Disks.unit());
        while (!ended) {
            Bitmap p;
            try {
                p = next.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                break;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lookedAt >= LOOK_MS) {
                lookedAt = now;
                File s = Disks.stick();
                if (s != null && !stickThere) Recorder.repair(s);
                stickThere = s != null;
                if (s == null) badStick = false;
                if (recorder != null && toStick != (onStick && stickThere && !badStick)) finish(); // it goes on elsewhere
            }
            if (p == null) {
                boolean none = (seen & DashFrame.SEEN) == 0;
                if (recorder != null && (none || !films || asleep)) finish();
                if (none && !empty) empty = draw(null) > 0;
                tell();
                continue;
            }
            if (!films || asleep) finish();
            else if (recorder == null && p.getWidth() == DashFrame.WIDE && now - failedAt >= AGAIN_MS) begin();
            if (recorder != null && p.getWidth() == DashFrame.WIDE) recorder.picture(p);
            int drawn = draw(p);
            if (drawn > 0) wide = drawn;
            empty = false;
            free.offer(p);
            if (failed != null && recorder != null) {
                finish();
                failedAt = now;
                badStick |= toStick;
            }
            tell();
        }
        finish();
    }

    /** Where the films go now. */
    private boolean toStick;

    private void begin() {
        File stick = onStick && stickThere && !badStick ? Disks.stick() : null, to = stick != null ? stick : Disks.unit(); // without the stick rather there than not at all
        toStick = stick != null;
        try {
            if (!Disks.ready(to)) throw new IOException("cannot write to " + to);
            failed = null;
            recorder = new Recorder(to, stick != null ? Long.MAX_VALUE : Disks.MOST, stick != null ? Disks.STICK_SPARE : Disks.SPARE, why -> failed = why);
        } catch (IOException e) {
            failed = e.toString();
            failedAt = SystemClock.elapsedRealtime();
            badStick |= toStick;
            Log.w(TAG, "no film: " + e);
        }
    }

    private void finish() {
        Recorder r = recorder;
        recorder = null;
        if (r != null) r.stop();
    }

    /** picture: or null for none. Returns how wide the picture is in the window, 0 without one. */
    private int draw(Bitmap picture) {
        synchronized (lock) {
            if (surface == null || !surface.isValid()) return 0;
            Canvas c;
            try {
                c = surface.lockHardwareCanvas();
            } catch (IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "window: " + e);
                return 0;
            }
            try {
                c.drawColor(ground);
                DashPainter.fit(c.getWidth(), c.getHeight(), at);
                if (picture != null) c.drawBitmap(picture, null, at, smooth);
                return Math.round(at.width());
            } finally {
                surface.unlockCanvasAndPost(c);
            }
        }
    }

    /** Reads this many bytes of the file from this place on. */
    private static void fill(FileDescriptor file, int from, ByteBuffer b, int to, int many) throws ErrnoException, InterruptedIOException {
        Os.lseek(file, from, OsConstants.SEEK_SET);
        for (int done = 0; done < many; ) {
            b.clear();
            b.limit(to + Math.min(many, done + PIECE));
            b.position(to + done);
            int n = Os.read(file, b);
            if (n <= 0) throw new ErrnoException("read", OsConstants.EIO);
            done += n;
        }
    }

    /** The dashcam's file on one of the memory sticks, or null. */
    private static FileDescriptor open() {
        File[] sticks = new File("/storage").listFiles();
        if (sticks != null) for (File s : sticks) {
            File f = new File(s, DashFrame.FILE);
            if (f.length() == 0) continue;
            try {
                FileDescriptor d = Os.open(f.getPath(), OsConstants.O_RDONLY | (Build.VERSION.SDK_INT >= 27 ? OsConstants.O_CLOEXEC | DIRECT : 0), 0);
                Log.i(TAG, "found " + f);
                return d;
            } catch (ErrnoException e) {
                Log.w(TAG, f + ": " + e);
            }
        }
        return null;
    }

    private static FileDescriptor close(FileDescriptor d) {
        if (d != null) try {
            Os.close(d);
        } catch (ErrnoException e) {
            Log.i(TAG, "close: " + e);
        }
        return null;
    }
}
