package id.anima;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Other apps beside the car: windows on the displays that Butler keeps for them, one for each app. What stands where, Panes
 * says. An app that is not seen stays open and rests; the row in the status bar (GuestPainter) brings it back. Where an app
 * cannot be shown here, it opens over the whole screen as anywhere else. The dashcam has a window, too, but no app and no helper:
 * DashcamService draws in it.
 */
@SuppressLint("ViewConstructor")
final class GuestView extends FrameLayout {
    interface Listener {
        /** One of Rooms that is a look at the car itself has been asked for. */
        default void onLook(String id) { }
        /** What is open or seen has changed: one of these. */
        void onGuests(int what);
    }

    /** ENDED: the last app that was seen has been closed, and the map was not. */
    static final int CHANGED = 0, OPENED = 1, ENDED = 2;

    /** Apps that need the whole screen: the unit's own ones are drawn for exactly that, phone mirroring too; protected films stay black on any other display. */
    private static final String[] OUTSIDE = {"com.nwd.", "com.android.car.", "com.android.launcher", "com.txznet.", "com.fvision.", "com.zjinnova.", "net.easyconn", "com.netflix."};
    /** An app that has not shown itself after this long is uncovered all the same. */
    private static final long LATEST_MS = 9000;
    /** So long an app takes to fill another size. */
    private static final long SETTLE_MS = 480;
    /** How dark an app gets while its size changes. */
    private static final float VEIL = .62f;
    private static final float FADE_MS = 170;
    /** The window of the dashcam, behind those of the apps. */
    private static final int CAMERA = Panes.CAMERA;
    /** Behind it the launcher's own ones, see Rooms, and the panels. */
    private static final int OWN = Panes.OWN;

    private final Listener listener;
    private final Panes panes;
    private final Slot[] slots = new Slot[Panes.SETTINGS + 1];
    private final Handler main = new Handler(Looper.getMainLooper()), work;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    /** Dies with this process and tells Butler so. */
    private final Binder life = new Binder();

    final List<GuestPainter.Tab> tabs = new ArrayList<>();
    private int ground, top;
    private volatile boolean night;
    /** The edge to the car, in pixels. */
    private float left;
    /** Where the map is seen, and how far it is covered; and all lies the other way round, see Flip. */
    private float hole, holeEnd, shade;
    boolean flip;
    /** Where that ground ends below. */
    private int foot;
    private volatile IBinder butler;
    private final Dashcam dashcam;
    /** Lies over the dashcam's window. */
    private final DashView dash;

    /** One window. */
    private final class Slot implements SurfaceHolder.Callback {
        final int number;
        /** One of the launcher's own instead of an app, or null. */
        final Room room;
        final SurfaceView window;
        /** The panel that stands here; it is no child of this view but lies above it. */
        SidePanel panel;
        /** The app in it, or null. */
        GuestPainter.Tab tab;
        /** Where it is on the screen, and between which parts of the room; empty while it is not seen. */
        final RectF frame = new RectF();
        private float from, to;
        private boolean first;
        /** The size that the app has been given, 0 for none, and whether that is not the one of its frame. */
        private int wide, high;
        private boolean odd;
        /** How far the ground with the app's sign covers the window, and how far it should. */
        private float cover = 1, coverTo = 1;
        private long drawnAt;
        /** How far it was covered in the last picture, see Panes. */
        private float shade;
        /** Counts the starts, so that a late answer does not uncover another app. */
        private int asked, missing;
        private boolean starting;
        private long startedAt;
        private final Object lock = new Object();
        /** Guarded by lock: where the display is to be drawn. */
        private Surface surface;
        private int surfaceWide, surfaceHigh;
        /** Used by the work thread only: waits until there is something to be seen on. */
        private Runnable waiting;
        private final Runnable uncover = () -> { if (!starting && tab != null) cover(false); };

        Slot(int number) {
            this.number = number;
            if (Panes.panel(number)) {
                window = null;
                room = null;
                return;
            }
            if (number >= OWN) {
                window = null;
                room = Rooms.make(Rooms.ID[number - OWN], getContext(), night ? Theme.dark() : Theme.day(), host);
                room.setVisibility(GONE);
                addView(room, new LayoutParams(-1, -1));
                return;
            }
            room = null;
            window = new SurfaceView(getContext());
            window.setZOrderMediaOverlay(true); // over the car, below everything that is drawn here
            window.getHolder().setFormat(PixelFormat.RGBX_8888);
            window.getHolder().addCallback(this);
            window.setVisibility(INVISIBLE);
            window.setPivotX(0);
            window.setPivotY(0);
            addView(window, new LayoutParams(1, 1));
        }

        boolean seen() { return !frame.isEmpty(); }

        void hide() {
            if (Panes.panel(number)) {
                if (panel != null && !panel.moving()) panel.hide(); // else it slides off what is seen again below it
                frame.setEmpty();
                return;
            }
            if (room != null) {
                if (seen()) room.setVisibility(GONE);
                frame.setEmpty();
                return;
            }
            if (window.getVisibility() == VISIBLE) window.setVisibility(INVISIBLE); // its display goes off, and the app rests
            frame.setEmpty();
            wide = high = 0;
            if (number == CAMERA) dash.hide();
        }

        /** How far it stays away from another view, or from the end of the room: that many parts of it lie between them. */
        private float gap(int beside, float parts, float room) { return Mat.lerp(GuestPainter.FRAME, beside, Mat.clamp(parts * room / 40, 0, 1)); }

        /** Its place, as the j-th, in a room of this width that begins at off. i: which one it is of those that stay, or -1; whole: the room when all has come to rest. */
        void place(int j, int i, float off, float room, float whole, int height, boolean rests) {
            first = j == 0;
            from = panes.at[j];
            to = panes.at[j + 1];
            float l = 0, w = 0;
            if (i >= 0) {
                l = Math.round(whole * panes.to[i] + (i > 0 ? GuestPainter.AFTER : GuestPainter.FRAME));
                w = Math.round(whole * panes.to[i + 1] - (i < panes.count - 1 ? GuestPainter.BEFORE : GuestPainter.FRAME)) - l;
            }
            if (window == null) {
                if (i >= 0 && !panes.fades) wide = Math.round(w);
                move(off, room, height);
                if (panel != null) panel.shade(Mat.smooth(panes.shade(number)));
                else if (this.room.getVisibility() != VISIBLE) this.room.setVisibility(VISIBLE);
                cover = coverTo = 0;
                return;
            }
            if (wide == 0) cover = coverTo = 1;
            move(off, room, height);
            if (tab == null || i < 0 && !panes.fades) cover(true); // what it shows may be gone already, and is not to be seen getting narrower
            if (i < 0 || panes.fades) return;
            int wide = Math.max(60, Math.round(w)), high = Math.max(60, height - top - GuestPainter.FRAME);
            if (this.wide == 0 || rests && (this.wide != wide || this.high != high)) {
                this.wide = wide;
                this.high = high;
                odd = false;
                window.setLayoutParams(new LayoutParams(wide, high));
                window.setVisibility(VISIBLE);
                fit();
                settle();
            } else if (this.wide != wide || this.high != high) { // on the way to another size
                odd = true;
                if (panes.shade(number) > .9f) cover = coverTo = 1;
                else veil();
            } else if (odd && rests) {
                odd = false;
                settle();
            }
        }

        /** A panel that slides over what it takes the place of. */
        void over(float off, float room, float whole, int height) {
            int i = panes.index(number);
            first = i == 0;
            from = panes.to[i];
            to = panes.to[i + 1];
            wide = Math.round(whole * (to - from) - 2 * GuestPainter.FRAME);
            move(off, room, height);
            panel.shade(0);
        }

        void move(float off, float room, int height) {
            float l = Math.round(off + room * from + gap(GuestPainter.AFTER, from, room)), r = Math.round(off + room * to - gap(GuestPainter.BEFORE, 1 - to, room));
            float foot = Math.max(height - GuestPainter.FRAME, top + 1);
            if (flip) {
                float x = GuestView.this.getWidth() - r;
                r = GuestView.this.getWidth() - l;
                l = x;
            }
            if (panel != null) {
                float k = Theme.scale;
                frame.set(l, top, Math.max(r, l + 1), foot);
                panel.frame(l / k, top / k, frame.width() / k, frame.height() / k, wide / k, first, flip);
                return;
            }
            if (frame.left == l && frame.right == r && frame.top == top && frame.bottom == foot) return;
            frame.set(l, top, Math.max(r, l + 1), foot);
            if (this.room != null) {
                this.room.frame(l, top, frame.width(), frame.height(), wide, first != flip);
                GuestView.this.invalidate();
                return;
            }
            window.setTranslationX(l);
            window.setTranslationY(top);
            fit();
            if (number == CAMERA) {
                if (dash.getVisibility() != VISIBLE) dash.setVisibility(VISIBLE);
                dash.frame(l, top, frame.width(), frame.height());
            }
            GuestView.this.invalidate();
        }

        /** Until the app gets its new size its picture is drawn as wide as the frame: what is wider would be seen over the car, which no clipping here prevents. */
        private void fit() {
            float w = frame.width(), h = frame.height();
            window.setScaleX(wide == 0 || Math.abs(w - wide) < 2 ? 1 : w / wide);
            window.setScaleY(high == 0 || Math.abs(h - high) < 2 ? 1 : h / high); // on an upright screen the edge changes the height
        }

        /** The window shows itself again when the app has had time to draw. */
        void settle() {
            cover(true);
            if (!starting) main.postDelayed(uncover, SETTLE_MS);
        }

        void cover(boolean on) { cover(on ? 1 : 0); }

        /** While a border is pulled the app is still seen, darker and as wide as its frame. */
        private void veil() { if (coverTo < VEIL) cover(VEIL); }

        private void cover(float to) {
            if (to > 0) main.removeCallbacks(uncover);
            if (coverTo == to) return;
            coverTo = to;
            drawnAt = AnimationUtils.currentAnimationTimeMillis();
            GuestView.this.invalidate();
        }

        void draw(Canvas c, long now) {
            if (Panes.panel(number)) return; // it draws itself
            if (cover != coverTo) {
                float by = Math.min(40, now - drawnAt) / FADE_MS;
                cover = coverTo > cover ? Math.min(coverTo, cover + by) : Math.max(coverTo, cover - by);
                if (cover != coverTo) postInvalidateOnAnimation();
            }
            drawnAt = now;
            float shade = Mat.smooth(panes.shade(number)), dark = Math.max(cover, shade);
            if (dark > 0) {
                fill.setAlpha(Math.round(255 * dark));
                c.drawRect(frame.left - 1, frame.top - 1, frame.right + 1, frame.bottom + 1, fill);
                Bitmap b = tab == null ? null : tab.icon;
                if (b != null) {
                    // Pushed out, it does not get narrower but slides away, the first one to the left, others to the right.
                    float half = Math.max(frame.width(), Panes.LEAST * Theme.scale) / 2, x = first && to < 1 != flip ? frame.right - half : frame.left + half;
                    image.setAlpha(Math.round(255 * cover * (1 - shade)));
                    c.save();
                    c.clipRect(frame);
                    c.drawBitmap(b, x - b.getWidth() / 2f, frame.centerY() - b.getHeight() / 2f, image);
                    c.restore();
                }
                fill.setAlpha(255);
            }
            GuestPainter.corners(c, frame, path, fill);
        }

        @Override public void surfaceCreated(SurfaceHolder h) { }

        @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int high) {
            if (w < 50 || high < 50) return; // not laid out yet
            synchronized (lock) {
                surface = h.getSurface();
                surfaceWide = w;
                surfaceHigh = high;
            }
            work.post(() -> {
                hand();
                go();
            });
        }

        @Override public void surfaceDestroyed(SurfaceHolder h) {
            synchronized (lock) { surface = null; }
            hand();
        }

        /** Tells Butler where to draw, or the one who draws the dashcam's pictures. */
        void hand() {
            synchronized (lock) {
                if (number == CAMERA) {
                    dashcam.show(surface != null && surface.isValid() && live ? surface : null, ground);
                    return;
                }
                ask(Butler.SURFACE, p -> {
                    p.writeInt(number);
                    p.writeInt(surfaceWide);
                    p.writeInt(surfaceHigh);
                    p.writeInt(Helper.dots(getContext(), surfaceWide));
                    boolean there = surface != null && surface.isValid();
                    p.writeInt(there ? 1 : 0);
                    if (there) surface.writeToParcel(p, 0);
                }, null);
            }
        }

        boolean there() {
            synchronized (lock) { return surface != null; }
        }

        private void go() {
            if (waiting == null || !there()) return;
            waiting.run();
            waiting = null;
        }
    }

    GuestView(Context c, boolean night, Panes panes, Room.Host host, Listener l) {
        super(c);
        listener = l;
        this.host = host;
        this.night = night;
        this.panes = panes;
        setWillNotDraw(false);
        setVisibility(GONE);
        dashcam = new Dashcam(c, this::lens, () -> dash().state(), kind -> dash().happened(kind));
        HandlerThread t = new HandlerThread("guests");
        t.start();
        work = new Handler(t.getLooper());
        for (int i = 0; i < slots.length; i++) slots[i] = new Slot(i);
        dash = new DashView(c, dashcam, night, new DashView.Host() {
            @Override public boolean touched() {
                if (slots[CAMERA].cover >= .5f) return false;
                if (panes.active != CAMERA && panes.has(CAMERA)) {
                    panes.active = CAMERA;
                    listener.onGuests(CHANGED);
                }
                return true;
            }
            @Override public void live(boolean on) {
                live = on;
                lens();
            }
        });
        dash.setVisibility(GONE);
        addView(dash);
        this.night = night;
        ground = GuestPainter.ground(night);
    }

    private final Room.Host host;

    private DashView dash() { return dash; }

    // ---- the launcher's own views

    /** Something that they show has changed. */
    void changed() {
        for (Slot s : slots) if (s.room != null && s.seen()) s.room.invalidate();
    }

    void setTheme(Theme t) {
        for (Slot s : slots) if (s.room != null) s.room.setTheme(t);
    }

    /** A finger comes down on one of them. */
    void touched(Room r) {
        for (Slot s : slots) if (s.room == r && panes.active != s.number && panes.has(s.number)) {
            panes.active = s.number;
            listener.onGuests(CHANGED);
        }
    }

    void panel(int number, SidePanel p) { slots[number].panel = p; }

    /** The number in Panes of one of them. */
    int view(String id) { return OWN + Rooms.index(id); }

    Room room(String id) { return slots[view(id)].room; }

    private void room(int i, Put put) {
        Slot s = slots[OWN + i];
        if (s.tab == null) {
            room();
            s.tab = new GuestPainter.Tab(Rooms.ID[i], Rooms.sign(Rooms.ID[i]), s.number);
            tabs.add(s.tab);
        }
        into(put, s.number);
        listener.onGuests(OPENED);
    }

    /** The dashcam's window shows the live picture, not one of its films. */
    private volatile boolean live = true;

    /** Those who draw the dashcam's pictures are ready. */
    private void lens() { work.post(slots[CAMERA]::hand); }

    /** Other apps follow the launcher's day and night, wherever they are open. */
    void setNight(boolean on) {
        night = on;
        ground = GuestPainter.ground(on);
        dash.setNight(on);
        invalidate();
        work.post(() -> {
            if (slots[CAMERA].there()) slots[CAMERA].hand(); // another colour around the picture
            if (butler == null || !night()) connect();
        });
    }

    private boolean night() { return Prefs.on(getContext(), Prefs.APPS_NIGHT, true) && ask(Butler.NIGHT, p -> p.writeInt(night ? 1 : 0), null); }

    /** The height of the status bar in pixels. */
    void setInset(int px) { top = px; }

    // ---- apps

    /** Where something that is opened comes. */
    interface Put {
        void in(Panes p, int v);
        /** In the place of what was touched last, together with what is seen now, or alone. */
        Put THERE = Panes::show, BESIDE = Panes::add, ALONE = Panes::only;
        /** Alone for a while: see back(). */
        Put MEANWHILE = Panes::alone;
    }

    /** A panel makes way first, so that all is put as if it had never been there. */
    private void into(Put put, int v) {
        panes.leave(Panes.APPS);
        panes.leave(Panes.SETTINGS);
        put.in(panes, v);
        panes.fade();
    }

    /** The app an intent names, or one of Rooms; null if it names none. */
    static String id(Intent i) { return i.getComponent() == null ? null : i.getComponent().getPackageName(); }

    /** Shows the app an intent leads to. */
    void open(Intent i) { open(i, Put.THERE); }

    void open(Intent i, Put put) {
        PackageManager pm = getContext().getPackageManager();
        ComponentName to = i.getComponent() != null ? i.getComponent() : i.resolveActivity(pm);
        String p = to == null ? null : to.getPackageName();
        if (Dashcam.APP.equals(p)) {
            camera(put);
            return;
        }
        if (Rooms.look(p)) {
            listener.onLook(p);
            return;
        }
        if (Rooms.index(p) >= 0) {
            room(Rooms.index(p), put);
            return;
        }
        if (p == null || outside(p) || !Helper.wanted(getContext())) {
            outside(i);
            return;
        }
        Slot s = null;
        for (Slot o : slots) if (o.tab != null && o.tab.packageName.equals(p)) s = o;
        if (s == null) {
            s = free();
            s.tab = new GuestPainter.Tab(p, icon(pm, p), s.number);
            tabs.add(s.tab);
        }
        i = new Intent(i);
        if (i.getPackage() == null) i.setPackage(p); // Butler looks for it by its name
        show(s, i, put);
    }

    /** Makes room for one more where no more can be open: the one goes that has not been seen for the longest time, or the one in whose place it comes. */
    private void room() {
        if (tabs.size() < Math.max(3, Math.min(Panes.most, Panes.ROOM))) return;
        Slot old = null;
        for (GuestPainter.Tab t : tabs) if (old == null && !panes.has(t.window)) old = slots[t.window];
        if (old == null) old = slots[panes.active == Panes.MAP || Panes.panel(panes.active) ? tabs.get(0).window : panes.active];
        end(old);
    }

    /** A window for another app. */
    private Slot free() {
        room();
        int n = 0;
        while (slots[n].tab != null) n++; // there are as many as can be open
        for (int i = n; i < Panes.ROOM; i++) if (slots[i].tab == null && panes.sees(i) < 0) return slots[i]; // rather one that is not on its way out
        return slots[n];
    }

    /** Shows what the dashcam sees. */
    private void camera(Put put) {
        Slot s = slots[CAMERA];
        if (s.tab == null) {
            room();
            s.tab = new GuestPainter.Tab(Dashcam.APP, camera(), CAMERA);
            tabs.add(s.tab);
        }
        dashcam.open();
        into(put, CAMERA);
        s.settle();
        listener.onGuests(OPENED);
    }

    /** The dashcam's sign, here and in the list of all apps. */
    static Bitmap camera() {
        Bitmap b = AppIcon.camera();
        b.setHasMipMap(true); // the status bar shows it much smaller
        return b;
    }

    /** Shows an app of the row again. */
    void show(int n, Put put) {
        if (n >= tabs.size()) return;
        GuestPainter.Tab t = tabs.get(n);
        if (t.window == CAMERA) {
            camera(put);
            return;
        }
        if (t.window >= OWN) {
            room(t.window - OWN, put);
            return;
        }
        Intent i = getContext().getPackageManager().getLaunchIntentForPackage(t.packageName);
        if (i != null) show(slots[t.window], i, put);
    }

    private void show(Slot s, Intent i, Put put) {
        s.missing = 0;
        s.starting = true;
        int ticket = ++s.asked;
        s.cover(true);
        into(put, s.number);
        main.postDelayed(() -> started(s, ticket, i, 0), LATEST_MS);
        work.post(() -> {
            if (!connect()) {
                main.post(() -> started(s, ticket, i, -1));
                return;
            }
            s.waiting = () -> new Thread(() -> { // it answers only when the app can be seen
                int done = start(s, i);
                main.post(() -> started(s, ticket, i, done));
            }, "guest-start").start();
            s.go();
        });
        listener.onGuests(OPENED);
    }

    private void started(Slot s, int ticket, Intent i, int result) {
        if (ticket != s.asked || !s.starting) return;
        s.starting = false;
        s.startedAt = SystemClock.uptimeMillis();
        if (result >= 0) {
            s.settle();
            return;
        }
        Log.w(HomeActivity.TAG, "guest: " + i.getComponent() + " " + result);
        boolean wanted = panes.has(s.number); // else the user has gone on to something else, and nothing may cover that
        gone(s);
        if (wanted) outside(i);
    }

    private void outside(Intent i) {
        try {
            getContext().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "app: " + e);
        }
    }

    private static boolean outside(String p) {
        for (String o : OUTSIDE) if (p.startsWith(o)) return true;
        return false;
    }

    private static Bitmap icon(PackageManager pm, String p) {
        try {
            return AppsView.icon(pm.getApplicationIcon(p));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** The map is seen, beside the others or in their place; the apps stay open. */
    void map(Put put) {
        into(put, Panes.MAP);
        listener.onGuests(panes.apps() ? OPENED : CHANGED);
    }

    /** One of those that are seen gets all the room, the others rest. */
    void alone(int view) {
        panes.only(view);
        listener.onGuests(CHANGED);
    }

    /** One of those that are seen goes, but stays open. */
    void back(int view) {
        if (panes.back(view)) {
            panes.fade();
            listener.onGuests(CHANGED);
        }
        else away(view);
    }

    void away(int view) {
        if (!panes.remove(view)) panes.only(Panes.MAP);
        listener.onGuests(CHANGED);
    }

    /** Closes the app that was touched last. */
    void close() {
        if (!panes.apps() || panes.active == Panes.MAP) return;
        Slot s = slots[panes.active];
        if (s.panel != null) {
            s.panel.close();
            return;
        }
        end(s);
        gone(s);
    }

    private void end(Slot s) {
        drop(s);
        if (s.number >= CAMERA) return; // the dashcam goes on filming
        work.post(() -> {
            s.waiting = null;
            ask(Butler.END, d -> d.writeInt(s.number), null);
        });
    }

    private void drop(Slot s) {
        panes.forget(s.number);
        tabs.remove(s.tab);
        s.tab = null;
        s.starting = false;
        s.asked++;
    }

    /** The app in it is no longer there. */
    private void gone(Slot s) {
        if (s.tab != null) drop(s);
        boolean last = panes.has(s.number) && !panes.remove(s.number);
        if (last) panes.only(Panes.MAP);
        listener.onGuests(last ? ENDED : CHANGED);
    }

    void back() {
        int n = panes.active;
        if (n == Panes.MAP || !panes.has(n)) return;
        if (Panes.panel(n)) {
            if (!slots[n].panel.back()) slots[n].panel.close();
            return;
        }
        if (n >= CAMERA) {
            if (n >= OWN ? !slots[n].room.back() : !dash.back()) close();
            return;
        }
        work.post(() -> ask(Butler.BACK, p -> p.writeInt(n), null));
        main.postDelayed(this::look, 600);
        main.postDelayed(this::look, 1100);
    }

    /** Once a second: an app may have ended, or have opened another one. */
    void look() {
        if (tabs.isEmpty()) return;
        int[] ticket = new int[slots.length];
        boolean[] there = new boolean[slots.length];
        for (Slot s : slots) ticket[s.number] = s.asked;
        work.post(() -> {
            String[] front = new String[slots.length];
            boolean[] seen = new boolean[slots.length];
            boolean known = ask(Butler.LIST, null, r -> {
                for (int i = 0; i < Panes.ROOM; i++) if (r.readInt() > 0) {
                    front[i] = r.readString();
                    seen[i] = r.readInt() != 0;
                }
            });
            for (Slot s : slots) there[s.number] = s.there();
            if (known || butler == null) main.post(() -> {
                for (Slot s : slots) if (s.number < CAMERA && s.tab != null && !s.starting && ticket[s.number] == s.asked && SystemClock.uptimeMillis() - s.startedAt > 1500)
                    looked(s, there[s.number] && s.seen() && !seen[s.number] ? null : front[s.number]); // without a window none is seen
            });
        });
    }

    private void looked(Slot s, String front) {
        if (front == null) {
            if (++s.missing < 2) return; // between two apps there may be none for a moment
            end(s);
            gone(s);
            return;
        }
        s.missing = 0;
        PackageManager pm = getContext().getPackageManager();
        if (front.equals(s.tab.packageName) || pm.getLaunchIntentForPackage(front) == null) return;
        s.tab.packageName = front;
        s.tab.icon = icon(pm, front);
        listener.onGuests(CHANGED);
    }

    // ---- the windows

    /**
     * Every picture: edge is the edge to the car in pixels, room the width that the views share, which slides out at the left when it is
     * more than that, whole the room when all has come to rest, high how far down they reach: to the end of the screen, or of an upright one to the car.
     * What is seen, and where, follows from Panes alone: nothing here remembers that something is on its way.
     */
    void place(float edge, float room, float whole, int high, boolean rests) {
        if (panes.comes != Panes.NOTHING && !slots[panes.comes].panel.moving()) panes.land(false); // it covers now what it takes the place of
        if (edge <= 0 || !panes.busy()) {
            hide();
            return;
        }
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        int m = panes.sees(Panes.MAP);
        float off = Math.min(0, edge - room), shade = m < 0 ? 0 : Mat.smooth(panes.shade(Panes.MAP));
        float hole = m < 0 ? 0 : Math.max(0, Math.round(off + room * panes.at[m])), end = m < 0 ? 0 : Math.max(0, Math.round(off + room * panes.at[m + 1]));
        if (left != edge || foot != high || this.hole != hole || holeEnd != end || this.shade != shade) {
            this.hole = hole;
            holeEnd = end;
            this.shade = shade;
            left = edge;
            foot = high;
            invalidate();
        }
        for (Slot s : slots) {
            int j = panes.sees(s.number);
            if (j >= 0) {
                s.place(j, panes.index(s.number), off, room, whole, high, rests);
                if (s.shade != panes.shade(s.number)) invalidate();
                s.shade = panes.shade(s.number);
            } else if (panes.comes == s.number) s.over(off, room, whole, high);
            else s.hide();
        }
    }

    private void hide() {
        if (getVisibility() != VISIBLE) return;
        for (Slot s : slots) s.hide();
        setVisibility(GONE);
    }

    @Override protected void dispatchDraw(Canvas c) {
        long now = AnimationUtils.currentAnimationTimeMillis();
        float l = flip ? getWidth() - left : 0, r = flip ? getWidth() : left, from = flip ? getWidth() - holeEnd : hole, to = flip ? getWidth() - hole : holeEnd;
        c.save();
        c.clipRect(l, 0, r, foot);
        c.save();
        if (to > from) c.clipRect(from, 0, to, foot, android.graphics.Region.Op.DIFFERENCE);
        c.drawColor(ground);
        super.dispatchDraw(c); // cuts the windows out of the ground
        fill.setColor(ground);
        for (Slot s : slots) if (s.seen()) s.draw(c, now);
        c.restore();
        if (to > from && shade > 0) {
            fill.setAlpha(Math.round(255 * shade));
            c.drawRect(from, 0, to, foot, fill);
            fill.setAlpha(255);
        }
        c.restore();
    }

    /** Nothing of a window beyond its frame is cut out of the ground. */
    @Override protected boolean drawChild(Canvas c, View child, long time) {
        for (Slot s : slots) if (child == s.window || child == s.room) {
            c.save();
            c.clipRect(s.frame);
            boolean more = super.drawChild(c, child, time);
            c.restore();
            return more;
        }
        return super.drawChild(c, child, time);
    }

    /** For Storm: what is not as Panes wants it, or null. beside: something stands beside the car. */
    String wrong(boolean beside) {
        boolean busy = beside && panes.apps();
        if ((getVisibility() == VISIBLE) != busy) return "the views are " + (busy ? "hidden" : "still there");
        if (getAlpha() != 1 || shade > 0 && busy) return "the views are faded, the map by " + shade;
        float at = 0;
        for (int i = 0; busy && i < panes.count; i++) {
            if (panes.view[i] == Panes.MAP) {
                float l = flip ? getWidth() - holeEnd : hole, w = holeEnd - hole;
                if (w < 200) return "the map has " + w + " at " + l;
                at = holeEnd;
                continue;
            }
            Slot s = slots[panes.view[i]];
            float l = flip ? getWidth() - s.frame.right : s.frame.left, r = flip ? getWidth() - s.frame.left : s.frame.right;
            if (l < at - 1 || l > at + 20 || r - l < 200) return "view " + s.number + " lies at " + l + " to " + r + ", the one before ends at " + at;
            at = r;
        }
        if (busy && Math.abs(at - left) > 20) return "they end at " + at + " and not at the car, " + left;
        for (Slot s : slots) {
            boolean there = busy && panes.has(s.number);
            if (s.seen() != there) return "view " + s.number + (there ? " is not seen" : " is still seen");
            if (s.room != null && (s.room.getVisibility() == VISIBLE) != there) return "room " + s.number + (there ? " is hidden" : " is still there");
            if (s.window != null && (s.window.getVisibility() == VISIBLE) != there) return "window " + s.number + (there ? " is hidden" : " is still there");
            if (there && s.tab == null && s.panel == null) return "view " + s.number + " is empty";
        }
        return null;
    }

    /** The window that the fingers are on. */
    private Slot touched;

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            float x = flip ? getWidth() - e.getX() : e.getX();
            if (x > left || x >= hole && x < holeEnd || e.getY() > foot) return false; // the map, or the car
            touched = null;
            for (Slot s : slots) if (s.tab != null && s.room == null && s.cover < .5f && s.frame.contains(e.getX(), e.getY())) touched = s;
            if (touched != null && panes.active != touched.number && panes.has(touched.number)) {
                panes.active = touched.number;
                listener.onGuests(CHANGED);
            }
        }
        IBinder b = butler;
        if (touched == null || b == null) return true; // nothing below may take it
        MotionEvent m = MotionEvent.obtain(e);
        m.offsetLocation(-touched.frame.left, -touched.frame.top);
        Parcel p = Parcel.obtain();
        p.writeInt(touched.number);
        m.writeToParcel(p, 0);
        try {
            b.transact(Butler.TOUCH, p, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException gone) {
            butler = null;
        }
        p.recycle();
        m.recycle();
        return true;
    }

    /** From adb, see DashView.rehearse. */
    void dash(String what) { if (slots[CAMERA].seen()) dash.rehearse(what); }

    // ---- Butler

    private interface Writer { void write(Parcel p); }
    private interface Reader { void read(Parcel p); }

    /** False if it could not be asked. */
    private boolean ask(int what, Writer w, Reader r) {
        IBinder b = butler;
        if (b == null) return false;
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            if (w != null) w.write(in);
            boolean done = b.transact(what, in, out, 0);
            if (done && r != null) r.read(out);
            return done;
        } catch (RemoteException e) {
            Log.w(HomeActivity.TAG, "butler: " + e);
            if (butler == b) butler = null;
            return false;
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    private int start(Slot s, Intent i) {
        int[] result = {-1};
        return ask(Butler.START, p -> {
            p.writeInt(s.number);
            i.writeToParcel(p, 0);
        }, r -> result[0] = r.readInt()) ? result[0] : -1;
    }

    /** Finds the helper, or starts it. */
    private boolean connect() {
        if (butler != null && butler.pingBinder()) return true;
        long began = SystemClock.uptimeMillis();
        butler = null;
        IBinder b = Helper.get(getContext());
        if (b == null) return false;
        butler = b;
        if (!ask(Butler.HELLO, p -> p.writeStrongBinder(life), null)) {
            butler = null;
            return false;
        }
        Log.i(HomeActivity.TAG, "butler after " + (SystemClock.uptimeMillis() - began) + " ms");
        for (Slot s : slots) if (s.number < CAMERA && s.there()) s.hand();
        night();
        return true;
    }

    /** Gets the helper ready before the first app is opened, and Android into the same light. */
    void prepare() {
        dashcam.open();
        work.post(this::connect);
    }

    void quit() {
        dashcam.close();
        dash.quit();
        work.getLooper().quitSafely();
    }
}
