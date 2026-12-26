package id.anima;

import android.annotation.TargetApi;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.Os;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * A small process of its own beside the launcher: an app may not show other apps on a display that is not a screen, nor pass touches on
 * to them; the unit's system user may, and on newer versions adb's shell. GuestView starts it through Adb, root or Shizuku. It obeys the
 * launcher alone, and it ends with the launcher. On Android 8 to 10 it works itself, as the system; from 11 on Valet does, as the shell.
 */
@TargetApi(26)
public final class Butler extends Binder {
    static final String NAME = "id.anima.butler";
    /** Takes a binder that lives as long as the launcher. */
    static final int HELLO = 1;
    /** All from here to END begin with the number of a window; each window has a display of its own. Takes width, height, dots per inch and a surface, or 0 for none: then its apps rest. */
    static final int SURFACE = 2;
    /** Takes an intent; returns once the app can be seen, with 0 or more if that went well. */
    static final int START = 3;
    /** Takes a touch in the display's own pixels. */
    static final int TOUCH = 4;
    /** The app in front goes one step back. */
    static final int BACK = 5;
    /** The display's apps are ended. */
    static final int END = 6;
    /** Returns for each window the number of tasks and, unless that is 0, the package in front and whether it is seen. */
    static final int LIST = 7;
    /** Takes 1 or 0: whether Android and its apps are to be dark. The unit has no switch for it. */
    static final int NIGHT = 8;

    /** Takes a name in the system's log or none, how each line is to look, 1 for only what is there already, and a file into which the log is written from then on. */
    static final int LOG = 9;

    private static final String TAG = "AnimaButler";
    /** Public, only what is started on it, touchable, and its apps end with it instead of coming to the screen. */
    private static final int FLAGS = 1 | 1 << 3 | 1 << 6 | 1 << 8;
    private static final int SYSTEM = 1000;

    /** The launcher's user id; -1: that of the first who says hello, whom Shizuku has let in. */
    private int owner;
    /** Does all the work on newer versions. */
    private final Valet valet;
    private final Object displays, tasks, input, windows;
    private final Method toDisplay;
    private final Window[] all = new Window[Panes.ROOM];
    /** Kept, or its end would not be told. */
    private IBinder launcher;

    /** Argument: the launcher's user id. */
    public static void main(String[] a) {
        try {
            Looper.prepareMainLooper();
            int owner = Integer.parseInt(a[0]);
            boolean old = Build.VERSION.SDK_INT < 30, root = Os.getuid() == 0;
            Butler b;
            if (old) {
                b = new Butler(owner, null);
                if (root) Class.forName("android.os.ServiceManager").getMethod("addService", String.class, IBinder.class).invoke(null, NAME, b);
            } else b = null;
            if (root) {
                Os.setgid(old ? SYSTEM : Valet.UID);
                Os.setuid(old ? SYSTEM : Valet.UID);
            }
            if (!old) {
                b = new Butler(owner, new Valet());
                b.valet.user = owner / 100_000;
            }
            if (a.length > 1) try {
                Valet.hand(b, a[1], owner / 100_000);
            } catch (Exception e) {
                if (!old) throw e;
                Log.w(TAG, "door: " + e); // the list of services has it
            }
            Log.i(TAG, "ready for " + a[0] + " as " + Os.getuid());
            Looper.loop();
        } catch (Exception e) {
            Log.e(TAG, "not started", e);
            System.exit(1);
        }
    }

    /** Shizuku makes it so. */
    public Butler() throws Exception { this(-1, new Valet()); }

    private Butler(int owner, Valet valet) throws Exception {
        this.owner = owner;
        this.valet = valet;
        if (valet != null) {
            displays = tasks = input = windows = null;
            toDisplay = null;
            return;
        }
        displays = service("display", "android.hardware.display.IDisplayManager");
        tasks = Build.VERSION.SDK_INT >= 29 ? service("activity_task", "android.app.IActivityTaskManager") : service("activity", "android.app.IActivityManager");
        input = service("input", "android.hardware.input.IInputManager");
        windows = service("window", "android.view.IWindowManager");
        for (int i = 0; i < all.length; i++) all[i] = new Window(i);
        toDisplay = Build.VERSION.SDK_INT >= 29 ? InputEvent.class.getMethod("setDisplayId", int.class) : null;
    }

    static Object service(String name, String type) throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        return Class.forName(type + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    static Object call(Object on, String name, Object... with) throws Exception {
        for (Method m : on.getClass().getMethods()) if (m.getName().equals(name) && m.getParameterTypes().length == with.length) {
            try {
                return m.invoke(on, with);
            } catch (InvocationTargetException e) {
                throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
            }
        }
        throw new NoSuchMethodException(name);
    }

    @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
        if (code == 16777114) System.exit(0); // Shizuku ends it
        if (owner < 0 && code == HELLO) {
            owner = getCallingUid();
            if (valet != null) valet.user = owner / 100_000;
        }
        if (getCallingUid() != owner) return false;
        if (code == LOG) {
            log(in.readString(), in.readString(), in.readInt() != 0, ParcelFileDescriptor.CREATOR.createFromParcel(in));
            return true;
        }
        try {
            if (valet != null && code != HELLO) return valet(code, in, out);
            switch (code) {
                case HELLO:
                    hello(in.readStrongBinder());
                    return true;
                case SURFACE:
                    all[in.readInt()].surface(in.readInt(), in.readInt(), in.readInt(), in.readInt() == 0 ? null : Surface.CREATOR.createFromParcel(in));
                    return true;
                case START:
                    out.writeInt(all[in.readInt()].start(Intent.CREATOR.createFromParcel(in)));
                    return true;
                case TOUCH:
                    Window w = all[in.readInt()];
                    MotionEvent e = MotionEvent.CREATOR.createFromParcel(in);
                    e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    w.send(e);
                    e.recycle();
                    return true;
                case BACK: all[in.readInt()].back(); return true;
                case END:
                    int of = all[in.readInt()].display;
                    if (of >= 0) for (Task t : tasks()) if (t.display == of) call(tasks, "removeTask", t.id);
                    return true;
                case LIST:
                    List<Task> open = tasks();
                    for (Window v : all) {
                        Task front = null;
                        int n = 0;
                        for (Task t : open) if (v.display >= 0 && t.display == v.display && n++ == 0) front = t;
                        out.writeInt(n);
                        if (n == 0) continue;
                        out.writeString(front.packageName);
                        out.writeInt(front.seen ? 1 : 0);
                    }
                    return true;
                case NIGHT:
                    boolean dark = in.readInt() != 0;
                    call(service("uimode", "android.app.IUiModeManager"), "setNightMode", dark ? 2 : 1); // UiModeManager's yes and no
                    Log.i(TAG, dark ? "dark" : "light");
                    return true;
                default: return false;
            }
        } catch (Exception e) {
            Log.w(TAG, "request " + code, e);
            return false;
        }
    }

    /** From Android 13 on every app that reads the log makes Android ask the user, each time anew; this process need not ask. */
    private static void log(String tag, String look, boolean past, ParcelFileDescriptor to) {
        new Thread(() -> {
            Process p = null;
            try (FileOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(to)) {
                p = new ProcessBuilder(LogSource.command(tag, look, past)).redirectErrorStream(true).start();
                InputStream in = p.getInputStream();
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            } catch (IOException e) { // the launcher does not want it any more
                Log.i(TAG, "log: " + e.getMessage());
            } finally {
                if (p != null) p.destroy();
            }
        }, "log").start();
    }

    private boolean valet(int code, Parcel in, Parcel out) throws Exception {
        switch (code) {
            case SURFACE:
                valet.surface(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt() == 0 ? null : Surface.CREATOR.createFromParcel(in));
                return true;
            case START:
                out.writeInt(valet.start(in.readInt(), Intent.CREATOR.createFromParcel(in)));
                return true;
            case TOUCH: {
                int n = in.readInt();
                MotionEvent e = MotionEvent.CREATOR.createFromParcel(in);
                e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                valet.touch(n, e);
                e.recycle();
                return true;
            }
            case BACK: valet.back(in.readInt()); return true;
            case END: valet.end(in.readInt()); return true;
            case LIST: {
                List<Task> open = valet.tasks();
                for (int i = 0; i < Panes.ROOM; i++) {
                    int of = valet.display(i), n = 0;
                    Task front = null;
                    for (Task t : open) if (of > 0 && t.display == of && n++ == 0) front = t;
                    out.writeInt(n);
                    if (n == 0) continue;
                    out.writeString(front.packageName);
                    out.writeInt(front.seen ? 1 : 0);
                }
                return true;
            }
            case NIGHT: valet.night(in.readInt() != 0); return true;
            default: return false;
        }
    }

    private synchronized void hello(IBinder launcher) throws Exception {
        if (this.launcher != null) return;
        this.launcher = launcher;
        launcher.linkToDeath(() -> {
            Log.i(TAG, "the launcher has gone");
            System.exit(0); // the displays go with this process
        }, 0);
    }

    /** One of the launcher's windows, and the display that is seen in it. */
    private final class Window {
        final int number;
        /** Tells the system's displays apart. */
        final Object callback;
        volatile int display = -1;
        private int width, height, dpi;
        /** Passes touches on before Android 10. */
        private Object forwarder;
        private Surface surface;

        Window(int number) throws Exception {
            this.number = number;
            Constructor<?> c = Class.forName("android.hardware.display.DisplayManagerGlobal$VirtualDisplayCallback").getDeclaredConstructors()[0];
            c.setAccessible(true);
            callback = c.newInstance(null, null);
        }

        /** Made when it is needed first. */
        synchronized void surface(int w, int h, int dots, Surface s) throws Exception {
            if (s == null && display < 0) return;
            if (display < 0) {
                width = w;
                height = h;
                dpi = dots;
                display = (int) call(displays, "createVirtualDisplay", callback, null, "android", "Anima " + number, w, h, dots, null, FLAGS, null);
                if (toDisplay == null) forwarder = call(input, "createInputForwarder", display);
                // Some phone apps stand upright only; the display does not turn with them.
                try { call(windows, "freezeDisplayRotation", display, Surface.ROTATION_0); } catch (Exception e) { Log.w(TAG, "rotation: " + e); }
                Log.i(TAG, "window " + number + ": display " + display);
            }
            if (s != null && (w != width || h != height || dots != dpi)) {
                width = w;
                height = h;
                dpi = dots;
                call(displays, "resizeVirtualDisplay", callback, w, h, dots);
            }
            call(displays, "setVirtualDisplaySurface", callback, s);
            call(displays, "setVirtualDisplayState", callback, s != null); // off, its apps are stopped
            if (surface != null) surface.release();
            surface = s;
        }

        int start(Intent i) throws Exception {
            int result = begin(i);
            return result < 0 ? begin(i) : result; // it was just being closed when it was called for again: then there was nothing to bring to the front
        }

        private int begin(Intent i) throws Exception {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String name = i.getComponent() == null ? i.getPackage() : i.getComponent().getPackageName();
            fetch(name);
            Task open = null;
            for (Task t : tasks()) if (open == null && t.display == display && t.packageName.equals(name)) open = t;
            int result = 0;
            // Started again, an open app would leave the display for the screen: it is only brought to the front.
            if (open == null || !Intent.ACTION_MAIN.equals(i.getAction())) {
                ActivityOptions to = ActivityOptions.makeBasic().setLaunchDisplayId(display);
                if (open != null) ActivityOptions.class.getMethod("setLaunchTaskId", int.class).invoke(to, open.id);
                Object done = call(tasks, "startActivityAndWait", null, "android", i, null, null, null, 0, 0, null, to.toBundle(), 0);
                result = done.getClass().getField("result").getInt(done);
                fetch(name);
            }
            if (open != null) front(open.id);
            boolean here = name == null;
            for (Task t : tasks()) here |= t.display == display && t.packageName.equals(name);
            Log.i(TAG, "window " + number + ": start " + i.getComponent() + ": " + result + (here ? "" : ", not on the display"));
            return here ? result : -1;
        }

        /** Returns once the task can be seen, or after a second. */
        private void front(int id) throws Exception {
            if (Build.VERSION.SDK_INT >= 29) call(tasks, "moveTaskToFront", null, "android", id, 0, null);
            else call(tasks, "moveTaskToFront", id, 0, null);
            for (int n = 0; n < 20; n++) {
                for (Task t : tasks()) if (t.id == id && t.seen) return;
                Thread.sleep(50);
            }
        }

        /** An app that is open on the screen or in another window would come to the front there: it moves over first, just as it is. */
        private void fetch(String name) throws Exception {
            for (Task t : tasks()) if (t.display != display && t.packageName.equals(name)) {
                try {
                    if (t.alone) {
                        call(tasks, "moveStackToDisplay", t.stack, display);
                        Log.i(TAG, name + " moved from display " + t.display);
                        continue;
                    }
                } catch (Exception e) { Log.w(TAG, name + " does not move: " + e); }
                call(tasks, "removeTask", t.id);
                Log.i(TAG, name + " ended on display " + t.display);
            }
        }

        void send(InputEvent e) throws Exception {
            if (display < 0) return;
            if (toDisplay == null) {
                call(forwarder, "forwardEvent", e);
                return;
            }
            toDisplay.invoke(e, display);
            call(input, "injectInputEvent", e, 0);
        }

        /** A key goes to the window that has the focus, and that is only on the display that was used last. */
        void back() throws Exception {
            for (Task t : tasks()) if (t.display == display && t.seen) {
                call(tasks, "setFocusedStack", t.stack);
                Thread.sleep(80);
                break;
            }
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
                send(new KeyEvent(now, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                        KeyEvent.FLAG_FROM_SYSTEM | KeyEvent.FLAG_VIRTUAL_HARD_KEY, InputDevice.SOURCE_KEYBOARD));
        }
    }

    static final class Task {
        int id, stack, display;
        String packageName;
        /** Alone: no other task in its stack. */
        boolean seen, alone;
    }

    /** The tasks on every display, the front one of each first. */
    private List<Task> tasks() throws Exception {
        List<Task> all = new ArrayList<>();
        for (Object s : (List<?>) call(tasks, "getAllStackInfos")) {
            Class<?> c = s.getClass();
            int[] ids = (int[]) c.getField("taskIds").get(s);
            String[] names = (String[]) c.getField("taskNames").get(s);
            for (int i = ids.length - 1; i >= 0; i--) { // the last one lies on top
                ComponentName n = ComponentName.unflattenFromString(names[i]);
                if (n == null) continue;
                Task t = new Task();
                t.id = ids[i];
                t.stack = c.getField("stackId").getInt(s);
                t.display = c.getField("displayId").getInt(s);
                t.alone = ids.length == 1;
                t.packageName = n.getPackageName();
                t.seen = i == ids.length - 1 && c.getField("visible").getBoolean(s);
                all.add(t);
            }
        }
        return all;
    }
}
