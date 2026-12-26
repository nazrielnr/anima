package id.anima;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The system's log: many head units have an app that writes there what the car's CAN box sends. Needs the permission READ_LOGS, which only adb can give,
 * or the helper (Butler), which adb, root or Shizuku start.
 * Options: tag, contains (what a line has to have in it), hex (a pattern whose first group are the bytes of a message), and wake (a broadcast that
 * makes the unit's app write, sent while it is silent).
 */
final class LogSource extends Source {
    private static final long ASK_MS = 15_000, AGAIN_MS = 4000;
    private static final int MOST_ASKED = 5;
    private final String tag, contains;
    private final Pattern hex;
    private volatile InputStream log;
    private long askedAt;
    private int asked;

    LogSource(CarSignals hub, int number, Profile.Source s) {
        super(hub, number, s);
        tag = s.options.optString("tag", "");
        contains = s.options.optString("contains", "");
        String h = s.options.optString("hex", "");
        hex = h.isEmpty() ? null : Pattern.compile(h);
    }

    static boolean allowed(android.content.Context c) { return c.checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED; }

    @Override void start() {
        askedAt = SystemClock.elapsedRealtime() - ASK_MS + AGAIN_MS; // it may still write from last time
        new Thread(this::listen, "log-" + what.id).start();
    }

    @Override void stop() {
        InputStream in = log;
        if (in != null) new Thread(() -> close(in), "log-end").start();
    }

    private static void close(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) { }
    }

    /** What the helper writes into. A pipe that is closed does not wake the one who reads from it, so it looks up now and then. */
    private static final class Pipe extends InputStream {
        private final ParcelFileDescriptor from;
        private final FileInputStream in;
        private volatile boolean closed;

        Pipe(ParcelFileDescriptor from) {
            this.from = from;
            in = new FileInputStream(from.getFileDescriptor());
        }

        @Override public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) < 1 ? -1 : b[0] & 255;
        }

        @Override public int read(byte[] b, int at, int n) throws IOException {
            StructPollfd p = new StructPollfd();
            p.fd = from.getFileDescriptor();
            p.events = (short) OsConstants.POLLIN;
            try {
                while (true) {
                    if (closed) {
                        from.close();
                        throw new IOException("closed");
                    }
                    if (Os.poll(new StructPollfd[]{p}, 500) > 0) return in.read(b, at, n);
                }
            } catch (ErrnoException e) {
                throw new IOException(e);
            }
        }

        @Override public int available() throws IOException { return in.available(); }
        @Override public void close() { closed = true; }
        /** Where nobody reads any more. */
        @Override protected void finalize() throws IOException { from.close(); }
    }

    @Override void tick(long now) {
        JSONObject wake = what.options.optJSONObject("wake");
        if (wake == null || log == null || asked >= MOST_ASKED || hub.alive(number) || now - askedAt < ASK_MS || awake(wake.optJSONObject("unless"))) return;
        askedAt = now;
        asked++;
        Intent i = new Intent(wake.optString("action"));
        JSONObject extras = wake.optJSONObject("extras");
        if (extras != null) for (Iterator<String> k = extras.keys(); k.hasNext(); ) {
            String key = k.next();
            i.putExtra(key, extras.optString(key));
        }
        hub.context.sendBroadcast(i);
    }

    /** The unit's app has been told before to write: once more could tell it to stop. */
    private boolean awake(JSONObject setting) {
        if (setting == null) return false;
        String v = SettingsSource.read(hub.context.getContentResolver(), setting.optString("table", "system"), setting.optString("key"));
        try {
            return v != null && (Rule.whole(v) & setting.optLong("mask", -1)) != 0;
        } catch (org.json.JSONException e) {
            return false;
        }
    }

    static List<String> command(String tag, String look, boolean past) {
        List<String> all = new ArrayList<>(java.util.Arrays.asList("logcat", "-v", look));
        if (past) all.add("-d");
        else all.addAll(java.util.Arrays.asList("-T", "1"));
        if (tag != null && !tag.isEmpty()) all.addAll(java.util.Arrays.asList("-s", tag));
        return all;
    }

    /** Not for the UI thread. The log from now on, or what is there already; whoever has it closes it. Null if this app may not read it. */
    static InputStream open(Context c, String tag, String look, boolean past) throws IOException {
        boolean allowed = allowed(c);
        // From Android 13 on the permission alone is not enough: the user would be asked each time.
        IBinder helper = Build.VERSION.SDK_INT >= 33 || !allowed ? Helper.start(c, false) : null;
        if (helper != null) {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            Parcel p = Parcel.obtain(), hello = Parcel.obtain();
            try {
                hello.writeStrongBinder(Helper.LIFE);
                if (!Helper.borrows) helper.transact(Butler.HELLO, hello, null, IBinder.FLAG_ONEWAY); // one from Shizuku obeys whoever comes first
                p.writeString(tag);
                p.writeString(look);
                p.writeInt(past ? 1 : 0);
                pipe[1].writeToParcel(p, 0);
                if (helper.transact(Butler.LOG, p, null, IBinder.FLAG_ONEWAY)) return new Pipe(pipe[0]);
            } catch (RemoteException e) {
                Log.w(HomeActivity.TAG, "log: " + e);
            } finally {
                p.recycle();
                hello.recycle();
                pipe[1].close();
            }
            pipe[0].close();
        }
        if (!allowed) return null;
        Process p = new ProcessBuilder(command(tag, look, past)).redirectErrorStream(true).start();
        return new FilterInputStream(p.getInputStream()) {
            @Override public void close() throws IOException {
                p.destroy();
                super.close();
            }
        };
    }

    private void listen() {
        while (!stopped) {
            try {
                InputStream raw = open(hub.context, tag, "raw", false);
                if (raw == null) {
                    is(BLOCKED, "READ_LOGS");
                    Log.w(HomeActivity.TAG, "no READ_LOGS: " + what.id + " stays silent");
                    return;
                }
                log = raw;
                if (stopped) close(raw);
                try (BufferedReader in = new BufferedReader(new InputStreamReader(raw))) {
                    for (byte[] b : before()) hub.bytes(this, -1, b); // this one is already listening, so nothing falls in between
                    for (String line; !stopped && (line = in.readLine()) != null; ) line(line);
                }
            } catch (IOException e) {
                Log.w(HomeActivity.TAG, "log: " + e);
                is(FAILED, e.getMessage());
            }
            SystemClock.sleep(AGAIN_MS);
        }
    }

    private void line(String line) {
        if (!contains.isEmpty() && !line.contains(contains)) return;
        if (hex == null) {
            hub.text(this, line);
            return;
        }
        byte[] b = read(line);
        if (b != null) hub.bytes(this, -1, b);
    }

    private byte[] read(String line) {
        Matcher m = hex.matcher(line);
        return m.find() && m.groupCount() > 0 && m.group(1) != null ? Framing.hex(m.group(1)) : null;
    }

    /** What the log still has from before of messages that hold until the next one: it reaches back a minute or less, but where the lever stands is told only when it moves. */
    private List<byte[]> before() throws IOException {
        List<byte[]> all = new ArrayList<>();
        boolean any = false;
        for (Rule r : what.rules) any |= r.recall;
        if (!any || hex == null) return all;
        InputStream raw = open(hub.context, tag, "raw", true);
        if (raw == null) return all;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(raw))) {
            for (String line; (line = in.readLine()) != null; ) {
                byte[] b = contains.isEmpty() || line.contains(contains) ? read(line) : null;
                int n = what.framing.whole(b);
                if (n > 0) for (Rule r : what.rules) if (r.recall && r.fits(b, n)) {
                    all.add(b);
                    break;
                }
            }
        }
        return all;
    }
}
