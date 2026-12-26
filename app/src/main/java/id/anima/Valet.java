package id.anima;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * What Butler does, for Android 11 and newer: as the user "shell", which adb and Shizuku give, not as the system. From Android 12 on
 * only that one may show apps on a display of its own making, and the calls have other names. Everything Android calls differently
 * from one version to the next is looked for by its name, and what is missing is done with the command that adb has for it.
 */
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi", "WrongConstant"})
@TargetApi(30)
final class Valet {
    private static final String TAG = "AnimaButler", SHELL = "com.android.shell";
    static final int UID = 2000;
    /** Public, only what is started on it, touchable, its apps end with it; from Android 13 on trusted, from 14 on with a focus of its own. */
    private static final int FLAGS = 1 | 1 << 3 | 1 << 6 | 1 << 8, TRUSTED = 1 << 10, NO_TOUCH_SOUND = 1 << 13, OWN_FOCUS = 1 << 14;

    private final Context context;
    private final DisplayManager displays;
    private final Object tasks, input, windows;
    private final Method toDisplay;
    private final Window[] all = new Window[Panes.ROOM];

    Valet() throws Exception {
        context = new Shell(system());
        Constructor<DisplayManager> c = DisplayManager.class.getDeclaredConstructor(Context.class);
        c.setAccessible(true);
        displays = c.newInstance(context);
        tasks = Butler.service("activity_task", "android.app.IActivityTaskManager");
        input = Butler.service("input", "android.hardware.input.IInputManager");
        windows = Butler.service("window", "android.view.IWindowManager");
        toDisplay = InputEvent.class.getMethod("setDisplayId", int.class);
        for (int i = 0; i < all.length; i++) all[i] = new Window(i);
    }

    /** A context for a process that is no app. */
    private static Context system() throws Exception {
        Class<?> c = Class.forName("android.app.ActivityThread");
        Object thread = c.getMethod("currentActivityThread").invoke(null);
        if (thread == null) {
            Constructor<?> make = c.getDeclaredConstructor();
            make.setAccessible(true);
            thread = make.newInstance();
            Field now = c.getDeclaredField("sCurrentActivityThread"), system = c.getDeclaredField("mSystemThread");
            now.setAccessible(true);
            system.setAccessible(true);
            now.set(null, thread);
            system.setBoolean(thread, true);
            if (Build.VERSION.SDK_INT >= 31) try { // it is asked for the size of the screen
                Class<?> k = Class.forName("android.app.ConfigurationController"), inner = Class.forName("android.app.ActivityThreadInternal");
                Constructor<?> of = k.getDeclaredConstructor(inner);
                of.setAccessible(true);
                Field f = c.getDeclaredField("mConfigurationController");
                f.setAccessible(true);
                f.set(thread, of.newInstance(thread));
            } catch (ReflectiveOperationException e) {
                Log.w(TAG, "configuration: " + e);
            }
        }
        Method m = c.getDeclaredMethod("getSystemContext");
        m.setAccessible(true);
        return (Context) m.invoke(thread);
    }

    /** Android asks which package a user id belongs to: this is that of adb's shell. */
    private static final class Shell extends ContextWrapper {
        Shell(Context c) { super(c); }
        @Override public String getPackageName() { return SHELL; }
        @Override public String getOpPackageName() { return SHELL; }
        @Override public Context getApplicationContext() { return this; }
        @Override public Context createPackageContext(String name, int flags) { return this; }
        @Override public android.content.AttributionSource getAttributionSource() { return Build.VERSION.SDK_INT >= 31 ? new android.content.AttributionSource.Builder(UID).setPackageName(SHELL).build() : null; }
        @SuppressWarnings("unused") public int getDeviceId() { return 0; }
    }

    // ---- what Butler asks for

    void surface(int n, int w, int h, int dpi, Surface s) throws Exception { all[n].surface(w, h, dpi, s); }
    int start(int n, Intent i) throws Exception { return all[n].start(i); }
    void touch(int n, MotionEvent e) throws Exception { all[n].send(e); }
    void back(int n) throws Exception { all[n].back(); }

    void end(int n) throws Exception {
        int of = all[n].id();
        if (of > 0) for (Butler.Task t : tasks()) if (t.display == of) Butler.call(tasks, "removeTask", t.id);
    }

    int display(int n) { return all[n].id(); }

    void night(boolean dark) throws Exception {
        try {
            Butler.call(Butler.service("uimode", "android.app.IUiModeManager"), "setNightMode", dark ? 2 : 1);
        } catch (Exception e) {
            shell("cmd", "uimode", "night", dark ? "yes" : "no");
        }
    }

    /** Runs a command and returns what it says. */
    private static String shell(String... command) throws Exception {
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (java.io.InputStream in = p.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int k; (k = in.read(b)) > 0; ) out.write(b, 0, k);
            p.waitFor();
            return out.toString("UTF-8");
        }
    }

    private final class Window {
        private final int number;
        private VirtualDisplay display;
        private int width, height, dpi;
        private Surface surface;

        Window(int number) { this.number = number; }

        synchronized int id() { return display == null ? -1 : display.getDisplay().getDisplayId(); }

        /** Made when it is needed first. */
        synchronized void surface(int w, int h, int dots, Surface s) {
            if (s == null && display == null) return;
            if (display == null) {
                display = make(w, h, dots, s);
                int id = id();
                // Some phone apps stand upright only; the display does not turn with them, and they get all of it.
                tell("rotation", () -> {
                    try {
                        Butler.call(windows, "freezeDisplayRotation", id, Surface.ROTATION_0, SHELL);
                    } catch (NoSuchMethodException e) {
                        Butler.call(windows, "freezeDisplayRotation", id, Surface.ROTATION_0);
                    }
                });
                if (Build.VERSION.SDK_INT >= 31) tell("orientation", () -> Butler.call(windows, "setIgnoreOrientationRequest", id, true));
                Log.i(TAG, "window " + number + ": display " + id + ", " + w + "x" + h + " at " + dots);
            } else if (s != null && (w != width || h != height || dots != dpi)) display.resize(w, h, dots);
            if (s != null) {
                width = w;
                height = h;
                dpi = dots;
            }
            display.setSurface(s); // without one it is off, and its apps are stopped
            if (surface != null) surface.release();
            surface = s;
        }

        private VirtualDisplay make(int w, int h, int dots, Surface s) {
            int best = FLAGS;
            if (Build.VERSION.SDK_INT >= 33) best |= TRUSTED | NO_TOUCH_SOUND;
            if (Build.VERSION.SDK_INT >= 34) best |= OWN_FOCUS;
            try {
                return displays.createVirtualDisplay("Anima " + number, w, h, dots, s, best);
            } catch (SecurityException e) { // a maker who has taken a right away from the shell
                Log.w(TAG, "display: " + e);
                return displays.createVirtualDisplay("Anima " + number, w, h, dots, s, FLAGS);
            }
        }

        int start(Intent i) throws Exception {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String name = i.getComponent() == null ? i.getPackage() : i.getComponent().getPackageName();
            int id = id();
            if (id < 0) return -1;
            fetch(name, id);
            Butler.Task open = null;
            for (Butler.Task t : tasks()) if (open == null && t.display == id && t.packageName.equals(name)) open = t;
            int result = 0;
            if (open == null || !Intent.ACTION_MAIN.equals(i.getAction())) result = launch(i, id);
            else front(open.id);
            for (int n = 0; n < 30; n++) { // a slow one is not there at once
                for (Butler.Task t : tasks()) if (name == null || t.display == id && t.packageName.equals(name) && (t.seen || n > 20)) {
                    Log.i(TAG, "window " + number + ": start " + name + ": " + result);
                    return Math.max(0, result);
                }
                if (n == 8) fetch(name, id); // it came to the screen after all
                Thread.sleep(100);
            }
            Log.i(TAG, "window " + number + ": start " + name + ": " + result + ", not on the display");
            return -1;
        }

        private int launch(Intent i, int id) throws Exception {
            Bundle to = ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle();
            try { // not "AndWait": on a busy unit that takes until long after the app can be seen
                return (int) Butler.call(tasks, "startActivityAsUser", null, SHELL, null, i, null, null, null, 0, 0, null, to, user);
            } catch (NoSuchMethodException e) {
                String said = shell("cmd", "activity", "start-activity", "-W", "--display", String.valueOf(id), i.toUri(Intent.URI_INTENT_SCHEME));
                return said.contains("Error") || said.contains("Exception") ? -1 : 0;
            }
        }

        private void front(int task) throws Exception {
            try {
                Butler.call(tasks, "moveTaskToFront", null, SHELL, task, 0, null);
            } catch (NoSuchMethodException e) {
                Butler.call(tasks, "setFocusedTask", task);
            }
            for (int n = 0; n < 20; n++) {
                for (Butler.Task t : tasks()) if (t.id == task && t.seen) return;
                Thread.sleep(50);
            }
        }

        /** An app that is open on the screen or in another window moves over just as it is; if it does not, it is ended there. */
        private void fetch(String name, int id) throws Exception {
            for (Butler.Task t : tasks()) if (t.display != id && t.packageName.equals(name)) {
                try {
                    if (t.alone) {
                        try {
                            Butler.call(tasks, "moveRootTaskToDisplay", t.stack, id);
                        } catch (NoSuchMethodException e) {
                            Butler.call(tasks, "moveStackToDisplay", t.stack, id);
                        }
                        Log.i(TAG, name + " moved from display " + t.display);
                        continue;
                    }
                } catch (Exception e) { Log.w(TAG, name + " does not move: " + e); }
                Butler.call(tasks, "removeTask", t.id);
                Log.i(TAG, name + " ended on display " + t.display);
            }
        }

        void send(InputEvent e) throws Exception {
            int id = id();
            if (id < 0) return;
            toDisplay.invoke(e, id);
            Butler.call(input, "injectInputEvent", e, 0);
        }

        void back() throws Exception {
            int id = id();
            for (Butler.Task t : tasks()) if (t.display == id && t.seen) {
                tell("focus", () -> {
                    try {
                        Butler.call(tasks, "setFocusedRootTask", t.stack);
                    } catch (NoSuchMethodException e) {
                        Butler.call(tasks, "setFocusedTask", t.id);
                    }
                });
                Thread.sleep(80);
                break;
            }
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
                send(new KeyEvent(now, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM | KeyEvent.FLAG_VIRTUAL_HARD_KEY, InputDevice.SOURCE_KEYBOARD));
        }
    }

    /** Whose apps are meant, where a unit has more than one user. */
    int user;

    private interface Try { void run() throws Exception; }
    private static void tell(String what, Try t) {
        try {
            t.run();
        } catch (Exception e) {
            Log.w(TAG, what + ": " + e);
        }
    }

    /** The tasks on every display, the front one of each first. */
    List<Butler.Task> tasks() throws Exception {
        List<?> roots;
        boolean stacks = false;
        try {
            roots = (List<?>) Butler.call(tasks, "getAllRootTaskInfos");
        } catch (NoSuchMethodException e) {
            roots = (List<?>) Butler.call(tasks, "getAllStackInfos"); // Android 11
            stacks = true;
        }
        List<Butler.Task> all = new ArrayList<>();
        for (Object s : roots) {
            Class<?> c = s.getClass();
            int root = c.getField(stacks ? "stackId" : "taskId").getInt(s), display = c.getField("displayId").getInt(s);
            int[] ids = (int[]) c.getField(stacks ? "taskIds" : "childTaskIds").get(s);
            String[] names = (String[]) c.getField(stacks ? "taskNames" : "childTaskNames").get(s);
            boolean seen = c.getField("visible").getBoolean(s);
            ComponentName top = (ComponentName) c.getField("topActivity").get(s);
            int n = ids == null ? 0 : ids.length;
            for (int i = n - 1; i >= 0; i--) {
                ComponentName name = names[i] == null ? null : ComponentName.unflattenFromString(names[i]);
                if (name == null) name = top;
                if (name == null) continue;
                Butler.Task t = new Butler.Task();
                t.id = ids[i];
                t.stack = root;
                t.display = display;
                t.alone = n == 1;
                t.packageName = i == n - 1 && top != null ? top.getPackageName() : name.getPackageName();
                t.seen = i == n - 1 && seen;
                all.add(t);
            }
        }
        return all;
    }

    // ---- to the launcher

    /**
     * Hands this helper to the launcher: a process of the shell's may not enter itself into the list of the system's services, but it may call the launcher's own door
     * (see Door), as the command "content" does.
     */
    static void hand(IBinder helper, String door, int user) throws Exception {
        Object am = Butler.service("activity", "android.app.IActivityManager"), holder;
        IBinder token = new android.os.Binder();
        try {
            holder = Butler.call(am, "getContentProviderExternal", door, user, token, "*cmd*");
        } catch (NoSuchMethodException e) {
            holder = Butler.call(am, "getContentProviderExternal", door, user, token); // before Android 10
        }
        if (holder == null) throw new IllegalStateException("no door " + door);
        Field f = holder.getClass().getDeclaredField("provider");
        f.setAccessible(true);
        Object provider = f.get(holder);
        Bundle with = new Bundle();
        with.putBinder("helper", helper);
        String who = android.os.Process.myUid() == UID ? SHELL : "android";
        if (Build.VERSION.SDK_INT >= 31) Butler.call(provider, "call", new android.content.AttributionSource.Builder(android.os.Process.myUid()).setPackageName(who).build(), door, "helper", null, with);
        else if (Build.VERSION.SDK_INT == 30) Butler.call(provider, "call", who, null, door, "helper", null, with);
        else if (Build.VERSION.SDK_INT == 29) Butler.call(provider, "call", who, door, "helper", null, with);
        else Butler.call(provider, "call", who, "helper", null, with);
    }

    static Object invoke(Method m, Object on, Object... with) throws Exception {
        try {
            return m.invoke(on, with);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }
}
