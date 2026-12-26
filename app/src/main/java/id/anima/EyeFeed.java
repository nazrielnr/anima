package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Opens the car's cameras as long as somebody looks at them, and draws them: one by itself with its bend taken out, or all laid on the road as seen from above.
 *
 * Three rules, all from a unit whose 360 box froze: pictures are always taken away from the camera, also when nothing is drawn, for a full queue can stop those
 * who fill it; a camera that somebody else takes is given up and not fought for; and a picture that has stopped is taken off the screen, because it would show
 * an empty road where there is a motorcycle by now.
 */
final class EyeFeed {
    /** All of them from above, instead of one. */
    static final int ABOVE = 9;
    private static final long FROZEN_MS = 700, FIRST_MS = 3000, TICK_MS = 200, IDLE_MS = 2500, AGAIN_MS = 15_000;
    private static final int COLS = 28, ROWS = 20;

    /** Somewhere a picture is drawn to. Changed on any thread, read by the one that draws. */
    static final class Out {
        final Surface surface;
        volatile int wide, high, eye;
        /** Between which parts of the width it is seen, and how much of the bend is taken out: 0 none, for the calibration, to 1. */
        volatile float from = 0, to = 1, straight = .75f;
        /** What is seen from above: the middle of the car on the picture, pixels, and how many pixels a metre has; and the size of the car. */
        volatile float x, y, metre = 60, length = 4.26f, width = 1.8f, reach = 2.6f;
        private EGLSurface egl = EGL14.EGL_NO_SURFACE;
        private boolean blank;
        private String shape = "";
        private final List<Mesh> meshes = new ArrayList<>();

        Out(Surface s, int wide, int high, int eye) {
            surface = s;
            this.wide = wide;
            this.high = high;
            this.eye = eye;
        }
    }

    private static final class Mesh {
        int eye, count;
        FloatBuffer data;
    }

    /** A camera of the unit that is open, or about to be. */
    private final class Source {
        final String id;
        int texture;
        SurfaceTexture input;
        Surface surface;
        CameraDevice device;
        final float[] matrix = Mat.identity();
        float aspect = 16 / 9f;
        long opened = SystemClock.elapsedRealtime(), last, failed;
        boolean closed;

        Source(String id) { this.id = id; }

        boolean fresh(long now) { return last != 0 ? now - last < FROZEN_MS : failed == 0 && now - opened < FIRST_MS; }

        void close() {
            closed = true;
            try {
                if (device != null) device.close();
            } catch (RuntimeException e) {
                Log.w(HomeActivity.TAG, "camera " + id + ": " + e);
            }
            device = null;
            if (surface != null) surface.release();
            if (input != null) input.release();
            if (texture != 0) GLES20.glDeleteTextures(1, new int[]{texture}, 0);
            texture = 0;
        }
    }

    private static final String VS = "attribute vec4 p; attribute vec3 t; varying highp vec2 raw; varying highp vec2 at; varying mediump float much; uniform mat4 m;\n"
            + "void main() { gl_Position = vec4(p.xy, 0., 1.); at = p.zw; raw = (m * vec4(t.x, 1. - t.y, 0., 1.)).xy; much = t.z; }";
    private static final String FS = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying highp vec2 raw; varying highp vec2 at; varying mediump float much; uniform samplerExternalOES s;\n"
            + "void main() { gl_FragColor = vec4(texture2D(s, raw).rgb, clamp(much, 0., 1.)); }";
    /** What a played car sees: a car park at night, worked out for each point from where its camera sits. */
    private static final String PLAYED = "precision highp float; varying highp vec2 raw; varying highp vec2 at; varying mediump float much; uniform vec3 o, r, d, f; uniform vec2 lens; uniform float t0;\n"
            + "float line(float v, float w) { return smoothstep(w, w * .6, abs(v)); }\n"
            + "float noise(vec2 p) { return fract(sin(dot(floor(p), vec2(12.99, 78.23))) * 43758.5); }\n"
            + "void main() { float g = length(vec2(lens.x, 1.)); vec2 q = vec2((2. * at.x - 1.) * lens.x, 2. * at.y - 1.) / g; float l = length(q), a = min(l * lens.y, 1.52);\n"
            + " vec3 ray = f * cos(a) + (l < 1e-4 ? vec3(0.) : (r * q.x + d * q.y) / l * sin(a)); vec3 c = mix(vec3(.10, .115, .14), vec3(.03, .035, .05), clamp(ray.z * 2.2, 0., 1.));\n"
            + " if (ray.z < -.01) { vec2 g2 = o.xy + ray.xy * (o.z / -ray.z); float far = length(g2 - o.xy);\n"
            + "  c = vec3(.17, .18, .195) + .025 * noise(g2 * 26.) + .02 * noise(g2 * 5.);\n"
            + "  float bay = line(mod(g2.x + 1.35, 2.7) - 1.35 + 0., .055); bay = line(mod(g2.x, 2.7) - 1.35, .055);\n"
            + "  float in1 = step(g2.y, 1.9) * step(-3.6, g2.y); c = mix(c, vec3(.82, .84, .86), max(bay * in1, line(g2.y + 3.6, .055)) * .9);\n"
            + "  c = mix(c, vec3(.30, .31, .33), step(g2.y, -4.4)); c = mix(c, vec3(.86, .72, .25), step(-4.4, g2.y) * step(g2.y, -4.2) * step(.5, fract(g2.x * 1.2)));\n"
            + "  float arrow = line(g2.x + 1.2, .07) * step(3.2, g2.y) * step(g2.y, 5.4); c = mix(c, vec3(.8), arrow * .8);\n"
            + "  c *= mix(1.25, .35, smoothstep(0., 9., far)); }\n"
            + " vec3 p2 = o - vec3(-2.75, -1.1, .55); vec3 half2 = vec3(.88, 2.05, .62); vec3 inv = 1. / (ray + vec3(1e-5)); vec3 n1 = (-half2 - p2) * inv, n2 = (half2 - p2) * inv, lo = min(n1, n2), hi = max(n1, n2);\n"
            + " float near2 = max(max(lo.x, lo.y), lo.z), far2 = min(min(hi.x, hi.y), hi.z); if (near2 > .05 && near2 < far2) { vec3 h = p2 + ray * near2; float top = step(half2.z - .02, h.z);\n"
            + "  c = mix(vec3(.17, .21, .27), vec3(.33, .38, .45), top) * (h.z > .1 && top < .5 ? .45 : 1.) + .05; }\n"
            + " gl_FragColor = vec4(c, clamp(much, 0., 1.)); }";

    @SuppressLint("StaticFieldLeak") // the application's context
    private static EyeFeed one;

    static synchronized EyeFeed get(Context c) {
        if (one == null) one = new EyeFeed(c.getApplicationContext());
        return one;
    }

    private final Context context;
    private final Handler gl;
    private final Map<String, Source> sources = new HashMap<>();
    private final List<Out> outs = new ArrayList<>();
    /** A bit for each eye whose picture is live now. */
    private volatile int live;
    /** Why a camera does not open, for the user; null if all is well. */
    volatile String trouble;
    /** Called on the main thread when a camera begins or ends to send. */
    volatile Runnable news;
    private final Handler main = new Handler(Looper.getMainLooper());

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext egl;
    private EGLConfig config;
    private EGLSurface idle;
    private int real, played;
    private long needed;
    private boolean ticking, dead;

    private EyeFeed(Context c) {
        context = c;
        HandlerThread t = new HandlerThread("eyes", android.os.Process.THREAD_PRIORITY_DISPLAY);
        t.start();
        gl = new Handler(t.getLooper());
    }

    /** Width to height of what each eye shows. */
    final float[] aspects = {16 / 9f, 16 / 9f, 16 / 9f, 16 / 9f};

    private final Map<String, Size> sizes = new HashMap<>();

    /** Width to height of what an eye shows, and how many pixels of its camera it is wide: known before the camera is opened. */
    float[] measure(int eye) {
        Eyes.Eye e = eye < 0 || eye >= Eyes.now.length ? null : Eyes.now[eye];
        Size s = e == null ? null : sizes.get(e.camera);
        if (e != null && s == null) {
            s = new Size(1280, 720);
            if (!e.camera.equals(Eyes.PLAYED)) try {
                s = size(((CameraManager) context.getSystemService(Context.CAMERA_SERVICE)).getCameraCharacteristics(e.camera));
            } catch (CameraAccessException | RuntimeException x) {
                Log.w(HomeActivity.TAG, "camera " + e.camera + ": " + x);
            }
            sizes.put(e.camera, s);
        }
        return e == null ? new float[]{16 / 9f, 1280} : new float[]{e.aspect(s.getWidth() / (float) s.getHeight()), e.pixels(s.getWidth(), s.getHeight())};
    }

    boolean live(int eye) { return (live & 1 << eye) != 0; }

    void show(Out o) {
        gl.post(() -> {
            if (!begin() || !o.surface.isValid()) return;
            try {
                o.egl = EGL14.eglCreateWindowSurface(display, config, o.surface, new int[]{EGL14.EGL_NONE}, 0);
            } catch (IllegalArgumentException e) {
                return; // it has gone already
            }
            if (o.egl == EGL14.EGL_NO_SURFACE || o.egl == null) return;
            outs.add(o);
            tick();
        });
    }

    /** after: called when nothing is drawn there any more. */
    void hide(Out o, Runnable after) {
        gl.post(() -> {
            if (outs.remove(o)) {
                EGL14.eglMakeCurrent(display, idle, idle, egl);
                EGL14.eglDestroySurface(display, o.egl);
            }
            after.run();
        });
    }

    // ---- everything below: the thread that draws

    private boolean begin() {
        if (egl != null || dead) return !dead;
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2], n = new int[1];
            EGL14.eglInitialize(display, v, 0, v, 1);
            EGLConfig[] all = new EGLConfig[1];
            EGL14.eglChooseConfig(display, new int[]{EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE}, 0, all, 0, 1, n, 0);
            if (n[0] == 0) throw new IllegalStateException("no config");
            config = all[0];
            egl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            idle = EGL14.eglCreatePbufferSurface(display, config, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(display, idle, idle, egl)) throw new IllegalStateException("no context");
            real = CarScene.program(VS, FS);
            played = CarScene.program(VS, PLAYED);
        } catch (RuntimeException e) {
            Log.e(HomeActivity.TAG, "cameras cannot be drawn", e);
            dead = true;
        }
        return !dead;
    }

    private void tick() {
        if (ticking) return;
        ticking = true;
        gl.post(this::beat);
    }

    /** Opens and closes what is needed, and draws where no camera sets the pace. */
    private void beat() {
        long now = SystemClock.elapsedRealtime();
        Eyes.Eye[] eyes = Eyes.now;
        if (!outs.isEmpty()) needed = now;
        boolean fake = false;
        int is = 0;
        java.util.Set<String> want = new java.util.HashSet<>();
        for (Out o : outs) for (int i = 0; i < eyes.length; i++) if (eyes[i] != null && (o.eye == i || o.eye == ABOVE && eyes[i].laid())) want.add(eyes[i].camera);
        for (String id : want) {
            if (id.equals(Eyes.PLAYED)) {
                fake = true;
                continue;
            }
            Source s = sources.get(id);
            if (s != null && s.failed != 0 && now - s.failed > AGAIN_MS) {
                s.close();
                sources.remove(id);
                s = null;
            }
            if (s == null) {
                sources.put(id, s = new Source(id));
                open(s);
            }
        }
        for (Source s : new ArrayList<>(sources.values())) if (!want.contains(s.id) && now - needed > IDLE_MS) {
            s.close();
            sources.remove(s.id);
        }
        for (int i = 0; i < eyes.length; i++) if (eyes[i] != null) {
            aspects[i] = aspect(eyes[i]);
            Source s = sources.get(eyes[i].camera);
            if (eyes[i].camera.equals(Eyes.PLAYED) || s != null && s.last != 0 && s.fresh(now)) is |= 1 << i;
        }
        if (is != live) {
            live = is;
            Runnable r = news;
            if (r != null) main.post(r);
        }
        boolean stopped = false;
        for (Source s : sources.values()) stopped |= !s.fresh(now);
        if (fake || stopped) draw(null);
        if (outs.isEmpty() && sources.isEmpty()) {
            ticking = false;
            live = 0;
            return;
        }
        gl.postDelayed(this::beat, fake ? 50 : TICK_MS);
    }

    @SuppressLint("MissingPermission") // asked for just before
    private void open(Source s) {
        if (context.checkPermission(android.Manifest.permission.CAMERA, android.os.Process.myPid(), android.os.Process.myUid()) != PackageManager.PERMISSION_GRANTED) {
            fail(s, "Izin kamera belum diberikan");
            return;
        }
        CameraManager m = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        try {
            Size size = size(m.getCameraCharacteristics(s.id));
            s.aspect = size.getWidth() / (float) size.getHeight();
            int[] name = new int[1];
            EGL14.eglMakeCurrent(display, idle, idle, egl);
            GLES20.glGenTextures(1, name, 0);
            s.texture = name[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, s.texture);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            s.input = new SurfaceTexture(s.texture);
            s.input.setDefaultBufferSize(size.getWidth(), size.getHeight());
            s.input.setOnFrameAvailableListener(t -> arrived(s), gl);
            s.surface = new Surface(s.input);
            m.openCamera(s.id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (s.closed) {
                        d.close();
                        return;
                    }
                    s.device = d;
                    begin(s);
                }
                @Override public void onDisconnected(CameraDevice d) {
                    d.close();
                    if (s.device == d) s.device = null;
                    fail(s, "Kamera dipakai aplikasi lain");
                }
                @Override public void onError(CameraDevice d, int why) {
                    d.close();
                    if (s.device == d) s.device = null;
                    fail(s, why == ERROR_MAX_CAMERAS_IN_USE ? "Head unit tidak bisa membuka kamera sebanyak ini sekaligus" : why == ERROR_CAMERA_IN_USE ? "Kamera dipakai aplikasi lain" : "Kamera tidak mau dibuka");
                }
            }, gl);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "camera " + s.id + ": " + e);
            fail(s, "Kamera tidak ada atau tidak mau dibuka");
        }
    }

    private void fail(Source s, String why) {
        if (s.closed) return;
        s.failed = SystemClock.elapsedRealtime();
        s.last = 0;
        trouble = why;
        Log.w(HomeActivity.TAG, "camera " + s.id + ": " + why);
        Runnable r = news;
        if (r != null) main.post(r);
    }

    @SuppressWarnings("deprecation") // the newer way needs Android 9
    private void begin(Source s) {
        try {
            CaptureRequest.Builder b = s.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(s.surface);
            s.device.createCaptureSession(Collections.singletonList(s.surface), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession c) {
                    if (s.closed || s.device == null) return;
                    try {
                        c.setRepeatingRequest(b.build(), null, gl);
                        s.opened = SystemClock.elapsedRealtime();
                        trouble = null;
                    } catch (CameraAccessException | RuntimeException e) {
                        fail(s, "Kamera tidak mau dibuka");
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession c) { fail(s, "Kamera tidak mau dibuka"); }
            }, gl);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "camera " + s.id + ": " + e);
            fail(s, "Kamera tidak mau dibuka");
        }
    }

    /** As fine as is needed: four pictures in one want more than a single one. */
    private static Size size(CameraCharacteristics c) {
        StreamConfigurationMap m = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] all = m == null ? null : m.getOutputSizes(SurfaceTexture.class);
        if (all == null || all.length == 0) return new Size(1280, 720);
        Size best = null;
        for (Size s : all) if (s.getWidth() <= 1920 && s.getHeight() <= 1200 && (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight())) best = s;
        return best == null ? all[0] : best;
    }

    private void arrived(Source s) {
        if (s.closed) return;
        try {
            EGL14.eglMakeCurrent(display, idle, idle, egl);
            s.input.updateTexImage();
            s.input.getTransformMatrix(s.matrix);
        } catch (RuntimeException e) {
            fail(s, "Kamera berhenti mengirim gambar");
            return;
        }
        s.last = SystemClock.elapsedRealtime();
        s.failed = 0;
        draw(s.id);
    }

    private final int[] size = new int[2];

    /** All that shows something of this camera; null: everything. */
    private void draw(String camera) {
        Eyes.Eye[] eyes = Eyes.now;
        long now = SystemClock.elapsedRealtime();
        for (Out o : new ArrayList<>(outs)) {
            boolean mine = camera == null;
            for (int i = 0; i < eyes.length && !mine; i++) mine = eyes[i] != null && eyes[i].camera.equals(camera) && (o.eye == i || o.eye == ABOVE && eyes[i].laid());
            if (!mine || !EGL14.eglMakeCurrent(display, o.egl, o.egl, egl)) continue;
            EGL14.eglSwapInterval(display, 0); // never wait for the display
            shape(o, eyes);
            // As large as this very picture is: after a change of the view's size a few still have the old one, and are stretched to it.
            EGL14.eglQuerySurface(display, o.egl, EGL14.EGL_WIDTH, size, 0);
            EGL14.eglQuerySurface(display, o.egl, EGL14.EGL_HEIGHT, size, 1);
            GLES20.glViewport(0, 0, size[0] > 0 ? size[0] : o.wide, size[1] > 0 ? size[1] : o.high);
            GLES20.glClearColor(0, 0, 0, 0);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            boolean any = false;
            for (Mesh m : o.meshes) {
                Eyes.Eye e = eyes[m.eye];
                if (e == null) continue;
                boolean fake = e.camera.equals(Eyes.PLAYED);
                Source s = sources.get(e.camera);
                if (!fake && (s == null || s.last == 0 || !s.fresh(now))) continue;
                any = true;
                int p = fake ? played : real;
                GLES20.glUseProgram(p);
                if (fake) sit(p, m.eye, e, o);
                else {
                    GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "m"), 1, false, s.matrix, 0);
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, s.texture);
                    GLES20.glUniform1i(GLES20.glGetUniformLocation(p, "s"), 0);
                }
                attribute(p, "p", 4, 0, m.data);
                attribute(p, "t", 3, 4, m.data);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, m.count);
            }
            if (!any && o.blank) continue;
            o.blank = !any;
            if (!EGL14.eglSwapBuffers(display, o.egl)) {
                EGL14.eglMakeCurrent(display, idle, idle, egl);
                EGL14.eglDestroySurface(display, o.egl);
                outs.remove(o);
            }
        }
        EGL14.eglMakeCurrent(display, idle, idle, egl);
    }

    /** Tells the painted car park where its camera sits. */
    private void sit(int p, int eye, Eyes.Eye e, Out o) {
        float[][] at = EyeMath.pose(eye, o.length, o.width);
        String[] name = {"o", "r", "d", "f"};
        for (int i = 0; i < 4; i++) GLES20.glUniform3f(GLES20.glGetUniformLocation(p, name[i]), at[i][0], at[i][1], at[i][2]);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(p, "lens"), e.aspect(16 / 9f), EyeMath.half(Eyes.BEND_PLAYED));
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "m"), 1, false, Mat.identity(), 0);
    }

    private static void attribute(int program, String name, int size, int from, FloatBuffer data) {
        int i = GLES20.glGetAttribLocation(program, name);
        if (i < 0) return;
        data.position(from);
        GLES20.glEnableVertexAttribArray(i);
        GLES20.glVertexAttribPointer(i, size, GLES20.GL_FLOAT, false, 28, data);
    }

    // ---- which point of a camera's picture comes where; worked out again only when something of it changes

    private float aspect(Eyes.Eye e) {
        Source s = sources.get(e.camera);
        return e.aspect(s == null ? 16 / 9f : s.aspect);
    }

    private void shape(Out o, Eyes.Eye[] eyes) {
        StringBuilder b = new StringBuilder().append(o.wide).append('x').append(o.high).append(' ').append(o.eye).append(' ').append(o.from).append(' ').append(o.to).append(' ').append(o.straight);
        if (o.eye == ABOVE) b.append(' ').append(o.x).append(' ').append(o.y).append(' ').append(o.metre).append(' ').append(o.length).append(' ').append(o.width).append(' ').append(o.reach);
        for (int i = 0; i < eyes.length; i++) if (eyes[i] != null && (o.eye == i || o.eye == ABOVE)) b.append(' ').append(System.identityHashCode(eyes[i])).append(aspect(eyes[i]));
        if (o.shape.equals(b.toString())) return;
        o.shape = b.toString();
        o.meshes.clear();
        if (o.eye != ABOVE) {
            if (eyes[o.eye] != null) o.meshes.add(alone(o, o.eye, eyes[o.eye]));
            return;
        }
        for (int i = 0; i < eyes.length; i++) if (eyes[i] != null && eyes[i].laid()) {
            Mesh m = laid(o, i, eyes);
            if (m != null) o.meshes.add(m);
        }
    }

    private static final class Grid {
        final float[] all = new float[(COLS + 1) * (ROWS + 1) * 7];
        void set(int col, int row, float x, float y, float qx, float qy, float u, float v, float much) {
            int i = (row * (COLS + 1) + col) * 7;
            all[i] = x; all[i + 1] = y; all[i + 2] = qx; all[i + 3] = qy; all[i + 4] = u; all[i + 5] = v; all[i + 6] = much;
        }
        Mesh mesh(int eye) {
            Mesh m = new Mesh();
            m.eye = eye;
            m.count = COLS * ROWS * 6;
            m.data = ByteBuffer.allocateDirect(m.count * 28).order(ByteOrder.nativeOrder()).asFloatBuffer();
            for (int row = 0; row < ROWS; row++) for (int col = 0; col < COLS; col++) for (int k : new int[]{0, 1, 2, 2, 1, 3}) m.data.put(all, ((row + (k >> 1)) * (COLS + 1) + col + (k & 1)) * 7, 7);
            m.data.position(0);
            return m;
        }
    }

    /** One camera fills its place; its bend is taken out as far as wanted. */
    private Mesh alone(Out o, int eye, Eyes.Eye e) {
        Grid g = new Grid();
        float aspect = aspect(e), want = o.wide / (float) o.high / Math.max(.05f, Math.abs(o.to - o.from));
        float[] q = new float[2], raw = new float[2];
        for (int row = 0; row <= ROWS; row++) for (int col = 0; col <= COLS; col++) {
            EyeMath.take(Mat.lerp(o.from, o.to, col / (float) COLS), row / (float) ROWS, aspect, e.bend, o.straight, want, q);
            e.raw(Mat.clamp(q[0], 0, 1), Mat.clamp(q[1], 0, 1), raw);
            g.set(col, row, 2f * col / COLS - 1, 1 - 2f * row / ROWS, q[0], q[1], raw[0], raw[1], 1);
        }
        return g.mesh(eye);
    }

    /** One camera laid on the road at its side of the car; the sides lie over front and rear, and fade out towards them. */
    private Mesh laid(Out o, int eye, Eyes.Eye[] eyes) {
        Eyes.Eye e = eyes[eye];
        float aspect = aspect(e), l = o.length / 2, w = o.width / 2;
        float[] h = EyeMath.road(eye, e.spots, aspect, e.bend, o.length, o.width), q = new float[2], raw = new float[2];
        if (h == null) return null;
        Grid g = new Grid();
        boolean side = eye >= EyeMath.LEFT, alone = !side && !(eyes[EyeMath.LEFT] != null && eyes[EyeMath.LEFT].laid() && eyes[EyeMath.RIGHT] != null && eyes[EyeMath.RIGHT].laid());
        float most = side ? 1.2f : alone ? 1.7f : 1.2f;
        for (int row = 0; row <= ROWS; row++) for (int col = 0; col <= COLS; col++) {
            float out = row / (float) ROWS * o.reach, s = (2f * col / COLS - 1) * most, much = 1;
            float along = s * ((side ? l : w) + out), away = (side ? w : l) + out;
            float x = eye == EyeMath.LEFT ? -away : eye == EyeMath.RIGHT ? away : along, y = eye == EyeMath.FRONT ? away : eye == EyeMath.REAR ? -away : along;
            if (side || alone) much = Mat.smooth(Mat.clamp((most - Math.abs(s)) / (most - .84f), 0, 1));
            much *= Mat.smooth(Mat.clamp((o.reach - out) / (o.reach * .22f), 0, 1));
            if (!EyeMath.see(h, x, y, aspect, e.bend, q)) much = 0;
            else much *= Mat.smooth(Mat.clamp(Math.min(Math.min(q[0], 1 - q[0]), Math.min(q[1], 1 - q[1])) / .05f, 0, 1));
            e.raw(Mat.clamp(q[0], 0, 1), Mat.clamp(q[1], 0, 1), raw);
            g.set(col, row, 2 * (o.x + x * o.metre) / o.wide - 1, 1 - 2 * (o.y - y * o.metre) / o.high, q[0], q[1], raw[0], raw[1], much);
        }
        return g.mesh(eye);
    }
}
