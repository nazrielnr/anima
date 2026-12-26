package id.anima;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.util.Log;

import java.io.IOException;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

/** Shows CarScene. Draws only when a new frame is handed over, so a still screen costs nothing. */
final class CarView extends GLSurfaceView implements GLSurfaceView.Renderer {
    interface Ready {
        /** Model part numbers: the doors in CarState order. */
        void onModel(int[] parts);
    }

    static final String[] PARTS = {"LFront_Door", "RFront_Door", "LRear_Door", "RRear_Door", "Trunk_Lid", "Bonnet"};

    private final Ready ready;
    /** shown: what was handed over last, in the measure of the layout. */
    private final CarScene.Frame shown = new CarScene.Frame(), next = new CarScene.Frame(), drawing = new CarScene.Frame();
    private CarScene scene;
    private boolean loading;
    /** Pictures handed over and really drawn since the count began; slow: the graphics chip cannot do each one, for this drive. */
    private static final int COUNT = 120;
    private int asked, bad;
    private volatile int drawn;
    private boolean counts, slow;

    /** How smooth its edges are, which cannot be changed any more. */
    final int samples;
    private final Tuner tuner;
    /** Pixels of this picture for one of the screen, see Quality; and the size of the screen. */
    private float share = 1;
    private int wide, high;

    CarView(Context c, Tuner tuner, Ready ready) {
        super(c);
        this.tuner = tuner;
        this.ready = ready;
        setEGLContextClientVersion(3);
        samples = Quality.now.samples;
        setEGLConfigChooser(new Smooth());
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    /** Only what looks different is drawn. */
    void show(CarScene.Frame f) {
        if (shown.same(f)) return;
        if (shown.drive < 1 && f.drive == 1) { // another drive, another try
            counts = slow = false;
            bad = 0;
        }
        shown.copy(f, 1);
        synchronized (next) {
            next.copy(f, Theme.scale * share);
            next.below = Math.round(below * share);
            next.height += next.below;
        }
        asked++;
        requestRender();
    }

    /** So many pixels at the foot lie behind the bar there. */
    private int below;

    void setBelow(int px) {
        if (below == px) return;
        below = px;
        shown.width = 0; // draw it anew
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        wide = w;
        high = h;
        resize();
    }

    /** The picture gets as many pixels as the chip can fill; the display's own hardware stretches it, which costs nothing. */
    void resize() {
        if (wide == 0) return;
        float to = Quality.now.scale(wide, high);
        if (to == share && getHolder().getSurfaceFrame().width() == Math.round(wide * to)) return;
        share = to;
        if (to == 1) getHolder().setSizeFromLayout();
        else getHolder().setFixedSize(Math.round(wide * to), Math.round(high * to));
        shown.width = 0; // draw it anew
    }

    /** On the open road, where nothing but the road moves: finds out by the way whether every picture can be kept up. */
    boolean keepsUp() {
        if (slow) return false;
        if (counts && asked < COUNT) return true;
        if (counts) {
            bad = drawn < asked * .85f ? bad + 1 : 0;
            slow = bad > 1; // once may have had another reason
            if (slow) Log.i(HomeActivity.TAG, "road at half rate: " + drawn + " of " + asked + " pictures");
            if (slow && Quality.now.fps <= 30) { // even that is too much for it
                slow = false;
                bad = 0;
                tuner.tooSlow();
            }
        }
        counts = true;
        asked = drawn = 0;
        return !slow;
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        scene = null;
        loading = false;
    }

    private String own() {
        String s = Prefs.text(getContext(), Prefs.MODEL, "");
        return s.isEmpty() ? Vehicle.now.model : s;
    }

    /** Another car takes the place of this one; until it has been read, this one stays. UI thread. */
    @android.annotation.SuppressLint("ThreadConstraint") // queueEvent may be called from anywhere
    void change() {
        String name = own();
        Context c = getContext();
        new Thread(() -> {
            try {
                Model m = Cars.load(c, name);
                queueEvent(() -> {
                    if (scene == null) return; // it will find the new one by itself
                    try {
                        scene.swap(m);
                        CarCamera.car(m.reach());
                        tell(m);
                    } catch (RuntimeException e) {
                        Log.e(HomeActivity.TAG, "3D car", e);
                    }
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.e(HomeActivity.TAG, "3D car", e);
            }
        }, "model").start();
    }

    /** Finds out what the graphics chip can do, unless that is known. */
    private void measure(CarScene s) {
        String chip = GLES30.glGetString(GLES30.GL_RENDERER);
        android.graphics.Rect all = getHolder().getSurfaceFrame();
        if (tuner.wanted(chip, wide, high) && all.width() > 0) tuner.measured(s.measure(all.width(), all.height()) / (share * share));
    }

    void measure() {
        queueEvent(() -> {
            if (scene != null) measure(scene);
            requestRender();
        });
    }

    private void tell(Model m) {
        int[] parts = new int[PARTS.length];
        for (int i = 0; i < parts.length; i++) parts[i] = m.index(PARTS[i]);
        requestRender();
        post(() -> {
            shown.width = 0; // draw it anew
            ready.onModel(parts);
        });
    }

    /** Takes a third of a second, and some seconds the first time after an installation. */
    private void load() {
        try {
            Model m = Cars.load(getContext(), own());
            CarCamera.car(m.reach());
            CarScene s = new CarScene();
            s.beside.ready = this::requestRender; // it is handed to the graphics chip with the next picture
            s.create(m);
            measure(s);
            scene = s;
            tell(m);
        } catch (IOException | RuntimeException | OutOfMemoryError e) { // the rest of the screen still works without the car
            Log.e(HomeActivity.TAG, "3D car", e);
        }
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) { }

    @Override public void onDrawFrame(GL10 gl) {
        drawn++;
        synchronized (next) {
            drawing.copy(next, 1);
            drawing.below = next.below;
        }
        if (scene == null || drawing.width == 0) {
            float v = Mat.lerp(CarScene.DAY_PANEL[0], CarScene.NIGHT_PANEL[0], drawing.night);
            GLES30.glClearColor(v, v, v, 1);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            // The whole window waits until this first, empty picture is done. Asked for from there, the rest comes after it and the opening is seen meanwhile.
            if (!loading) post(() -> queueEvent(this::load));
            loading = true;
        } else scene.draw(drawing);
    }

    /** Multisampling for clean edges, as much as the level wants; plain if the device has none. */
    private static final class Smooth implements EGLConfigChooser {
        @Override public EGLConfig chooseConfig(EGL10 egl, EGLDisplay d) {
            for (int samples = Quality.now.samples; samples >= 0; samples = samples > 2 ? 2 : samples > 0 ? 0 : -1) for (int depth = 24; depth >= 16; depth -= 8) {
                int[] want = {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, depth,
                        EGL10.EGL_RENDERABLE_TYPE, 0x40 /* ES3 */, EGL10.EGL_SAMPLE_BUFFERS, samples > 0 ? 1 : 0,
                        EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE};
                EGLConfig[] found = new EGLConfig[1];
                int[] n = new int[1];
                if (egl.eglChooseConfig(d, want, found, 1, n) && n[0] > 0) return found[0];
            }
            throw new IllegalArgumentException("no EGL config");
        }
    }
}
