package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.OverScroller;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * What lies over the dashcam's window: the buttons over the live picture, which DashcamService draws, and in its place the list of
 * films and the player. It is as large as the whole room for other apps; the part of it that counts is given by frame().
 */
@SuppressLint("ViewConstructor")
final class DashView extends FrameLayout {
    interface Host {
        /** A finger comes down on it; false if it may not be touched now. */
        boolean touched();
        /** The live picture is wanted, or something else is seen in its place. */
        void live(boolean on);
    }

    private static final long NOTE_MS = 3000, SURE_MS = 3000, KEPT_MS = 4000, STEP_MS = 10_000;
    private static final int THUMB = 192;

    private final Dashcam dashcam;
    private final Host host;
    private final DashPainter painter = new DashPainter(new Icons());
    private final TextureView screen;
    private final OverScroller scroller;
    private final int slop;
    private final RectF at = new RectF();
    /** The part of it that counts, in pixels. */
    private float wide, high;
    private Theme theme;
    private int ground;
    /** Reads folders, makes small pictures, and waits for the service. */
    private final Handler work;
    private final LruCache<String, Bitmap> small = new LruCache<>(80);
    private final java.util.HashSet<String> asked = new java.util.HashSet<>();
    private Shelf shelf = new Shelf();

    private MediaPlayer player;
    private Surface surface;
    /** The film that the player has, and whether it can be told something. */
    private int film = -1;
    private boolean ready, seeking;
    /** Where it is to go when the present search is over, or -1. */
    private long wanted = -1;

    DashView(Context c, Dashcam d, boolean night, Host host) {
        super(c);
        dashcam = d;
        this.host = host;
        setWillNotDraw(false);
        setNight(night);
        scroller = new OverScroller(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        painter.pictures = this::small;
        screen = new TextureView(c);
        screen.setPivotX(0);
        screen.setPivotY(0);
        screen.setVisibility(INVISIBLE);
        screen.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
                surface = new Surface(s);
                if (painter.page == DashPainter.PLAYER) seek(painter.at);
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
                silence();
                if (surface != null) surface.release();
                surface = null;
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
        });
        addView(screen, new LayoutParams(DashFrame.WIDE / 2, DashFrame.HIGH / 2)); // drawn larger or smaller; its pictures keep their own size
        HandlerThread t = new HandlerThread("films", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        work = new Handler(t.getLooper());
    }

    void setNight(boolean on) {
        theme = on ? Theme.dark() : Theme.day();
        ground = GuestPainter.ground(on);
        invalidate();
    }

    /** Where it is seen. */
    void frame(float left, float top, float w, float h) {
        setTranslationX(left);
        setTranslationY(top);
        if (wide == w && high == h) return;
        wide = w;
        high = h;
        DashPainter.film(w / Theme.scale, h / Theme.scale, at);
        float k = (at.right - at.left) * Theme.scale / (DashFrame.WIDE / 2f);
        screen.setTranslationX(at.left * Theme.scale);
        screen.setTranslationY(at.top * Theme.scale);
        screen.setScaleX(k);
        screen.setScaleY(k);
        painter.scroll = Mat.clamp(painter.scroll, 0, painter.most(h / Theme.scale));
        invalidate();
    }

    void state() {
        painter.state = dashcam.state;
        invalidate();
    }

    void happened(int kind) {
        painter.kept = kind;
        removeCallbacks(forget);
        postDelayed(forget, KEPT_MS);
        if (painter.page == DashPainter.LIST) load();
        invalidate();
    }

    private final Runnable forget = () -> {
        painter.kept = -1;
        invalidate();
    };
    private final Runnable noNote = () -> {
        painter.note = null;
        invalidate();
    };
    private final Runnable unsure = () -> {
        painter.sure = false;
        invalidate();
    };

    private void note(String s) {
        painter.note = s;
        removeCallbacks(noNote);
        postDelayed(noNote, NOTE_MS);
        invalidate();
    }

    /** Whether the live picture is seen, not a list or a film. */
    boolean live() { return painter.page == DashPainter.LIVE; }

    /** It is no longer seen; when it is again, it begins with the live picture. */
    void hide() {
        if (getVisibility() != GONE) setVisibility(GONE);
        page(DashPainter.LIVE);
        wide = 0;
    }

    /** One step back; false if there is none. */
    boolean back() {
        if (painter.page == DashPainter.LIVE) return false;
        page(painter.page == DashPainter.PLAYER ? DashPainter.LIST : DashPainter.LIVE);
        return true;
    }

    private void page(int to) {
        int was = painter.page;
        if (was == to) return;
        if (was == DashPainter.PLAYER) {
            silence();
            painter.reel = null;
            painter.plays = false;
            removeCallbacks(tick);
        }
        painter.page = to;
        painter.pressed = DashPainter.NONE;
        painter.sure = false;
        painter.note = null;
        screen.setVisibility(to == DashPainter.PLAYER ? VISIBLE : INVISIBLE);
        if (to == DashPainter.LIST) load();
        if ((was == DashPainter.LIVE) != (to == DashPainter.LIVE)) host.live(to == DashPainter.LIVE);
        invalidate();
    }

    /** adb: am start -n id.anima/.HomeActivity --es dash live | incidents | all | first | mark | toggle | place | back | N (seconds on the film). */
    void rehearse(String what) {
        switch (what) {
            case "live": page(DashPainter.LIVE); break;
            case "incidents": case "all":
                page(DashPainter.LIST);
                touch(what.equals("all") ? DashPainter.ALL : DashPainter.INCIDENTS);
                break;
            case "first": for (int i = 0; i < painter.rows.size(); i++) if (!painter.rows.get(i).day()) { touch(DashPainter.ROW + i); break; } break;
            case "mark": touch(DashPainter.MARK); break;
            case "toggle": touch(DashPainter.TOGGLE); break;
            case "place": touch(DashPainter.PLACE); break;
            case "back": back(); break;
            default: if (what.matches("\\d{1,5}")) seek(Long.parseLong(what) * 1000);
        }
    }

    // ---- the list

    private void load() {
        boolean all = painter.all;
        work.post(() -> {
            dashcam.tell(DashcamService.CUT, 0); // what was filmed until now can be watched
            Shelf s = Shelf.read(Disks.unit(), Disks.stick());
            List<DashPainter.Row> rows = DashPainter.rows(s, all, System.currentTimeMillis());
            post(() -> {
                shelf = s;
                if (painter.all != all) return;
                painter.rows = rows;
                painter.scroll = Mat.clamp(painter.scroll, 0, painter.most(high / Theme.scale));
                invalidate();
            });
        });
    }

    private Bitmap small(DashPainter.Row r) {
        String key = r.film.file.getPath() + "@" + r.at / 1000;
        Bitmap b = small.get(key);
        if (b != null || !asked.add(key)) return b;
        work.post(() -> {
            Bitmap made = null;
            MediaMetadataRetriever m = new MediaMetadataRetriever();
            try {
                m.setDataSource(r.film.file.getPath());
                if (Build.VERSION.SDK_INT >= 27) made = m.getScaledFrameAtTime(r.at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMB, THUMB * 9 / 16);
                else {
                    Bitmap full = m.getFrameAtTime(r.at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (full != null) made = Bitmap.createScaledBitmap(full, THUMB, THUMB * 9 / 16, true);
                }
            } catch (RuntimeException e) {
                Log.w(HomeActivity.TAG, "film " + r.film.file.getName() + ": " + e);
            }
            try {
                m.release();
            } catch (IOException e) { // only from Android 13 on
                Log.w(HomeActivity.TAG, "film: " + e);
            }
            Bitmap done = made;
            post(() -> {
                if (done == null) return; // not asked for again
                asked.remove(key);
                small.put(key, done);
                invalidate();
            });
        });
        return null;
    }

    // ---- the player

    /** Another app is in front. */
    @Override protected void onWindowVisibilityChanged(int to) {
        super.onWindowVisibilityChanged(to);
        if (to != VISIBLE && painter != null && painter.plays) toggle();
    }

    private void play(DashPainter.Row r) {
        Reel reel = r.incident != null ? Reel.of(shelf, r.incident) : Reel.of(r.drive);
        if (reel == null) return;
        page(DashPainter.PLAYER);
        painter.reel = reel;
        painter.title = r.title;
        painter.plays = true;
        chosen = r;
        painter.at = 0;
        seek(0);
        removeCallbacks(tick);
        post(tick);
    }

    /** What is played, for the bin. */
    private DashPainter.Row chosen;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (painter.page != DashPainter.PLAYER || painter.reel == null) return;
            if (ready && !seeking && wanted < 0 && painter.pressed != DashPainter.LINE && player.isPlaying()) {
                painter.at = Math.max(0, painter.reel.begins(film) + player.getCurrentPosition());
                if (painter.at >= painter.reel.length) ends();
                invalidate();
            }
            postDelayed(this, 100);
        }
    };

    private void ends() {
        painter.at = painter.reel.length;
        painter.plays = false;
        if (ready && player.isPlaying()) player.pause();
        invalidate();
    }

    private void toggle() {
        painter.plays = !painter.plays;
        if (painter.plays && painter.at >= painter.reel.length - 300) seek(0);
        else if (!ready) seek(painter.at);
        else if (painter.plays) player.start();
        else player.pause();
        invalidate();
    }

    private void seek(long to) {
        Reel r = painter.reel;
        if (r == null) return;
        painter.at = Math.max(0, Math.min(r.length, to));
        invalidate();
        if (surface == null) return; // comes back here when there is one
        int f = r.film(painter.at);
        if (painter.pressed == DashPainter.LINE && player != null && !ready) return; // a finger on the line passes many films: the one that is opening looks where it is then
        if (f != film || player == null) {
            open(f);
            return;
        }
        if (!ready || seeking) {
            wanted = painter.at;
            return;
        }
        seeking = true;
        if (Build.VERSION.SDK_INT < 26) player.seekTo((int) Math.max(0, painter.at - r.begins(f)));
        else player.seekTo(Math.max(0, painter.at - r.begins(f)), painter.pressed == DashPainter.LINE ? MediaPlayer.SEEK_PREVIOUS_SYNC : MediaPlayer.SEEK_CLOSEST);
    }

    private void open(int f) {
        silence();
        film = f;
        MediaPlayer p = player = new MediaPlayer();
        p.setSurface(surface);
        p.setOnPreparedListener(x -> {
            if (p != player) return;
            ready = true;
            seek(painter.at);
        });
        p.setOnSeekCompleteListener(x -> {
            if (p != player) return;
            seeking = false;
            long next = wanted;
            wanted = -1;
            if (next >= 0) seek(next);
            else if (painter.plays && !p.isPlaying()) p.start();
        });
        p.setOnCompletionListener(x -> {
            if (p != player || !ready) return;
            if (film + 1 >= painter.reel.films.size() || painter.reel.begins(film + 1) >= painter.reel.length) ends();
            else {
                painter.at = painter.reel.begins(film + 1);
                open(film + 1);
            }
        });
        p.setOnErrorListener((x, what, extra) -> {
            if (p == player) fails(what + " " + extra);
            return true;
        });
        try {
            p.setDataSource(painter.reel.films.get(f).file.getPath());
            p.prepareAsync();
        } catch (IOException | IllegalStateException e) {
            fails(e.toString());
        }
    }

    private void fails(String why) {
        Log.w(HomeActivity.TAG, "player: " + why);
        silence();
        painter.plays = false;
        note(Lang.t("Video ini tidak bisa diputar"));
    }

    private void silence() {
        MediaPlayer p = player;
        player = null;
        film = -1;
        ready = seeking = false;
        wanted = -1;
        if (p != null) p.release();
    }

    private void delete() {
        DashPainter.Row r = chosen;
        List<File> go = new ArrayList<>();
        if (r.incident != null) go.add(r.incident.file); // its films stay until their room is needed
        else {
            for (Shelf.Film f : r.drive.films) go.add(f.file);
            for (Shelf.Incident i : r.drive.incidents) go.add(i.file);
        }
        page(DashPainter.LIST);
        work.post(() -> { for (File f : go) if (!f.delete()) Log.w(HomeActivity.TAG, "cannot delete " + f); });
        load();
    }

    // ---- fingers

    private float downX, downY, from;
    private boolean moved;
    private VelocityTracker speed;

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && (e.getX() < 0 || e.getY() < 0 || e.getX() > wide || e.getY() > high || !host.touched())) return false;
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() / Theme.scale, y = e.getY() / Theme.scale, w = wide / Theme.scale, h = high / Theme.scale;
        boolean list = painter.page == DashPainter.LIST;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                boolean flung = !scroller.isFinished();
                scroller.forceFinished(true);
                downX = e.getX();
                downY = e.getY();
                from = painter.scroll;
                moved = false;
                speed = VelocityTracker.obtain();
                painter.pressed = flung && list ? DashPainter.NONE : painter.touch(w, h, x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!moved && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                    moved = true;
                    if (painter.pressed != DashPainter.LINE) painter.pressed = DashPainter.NONE;
                }
                if (moved && list && downY / Theme.scale > 80) painter.scroll = Mat.clamp(from - (e.getY() - downY) / Theme.scale, 0, painter.most(h));
                break;
            case MotionEvent.ACTION_UP:
                int what = painter.pressed;
                if (list && moved && speed != null) {
                    speed.addMovement(e);
                    speed.computeCurrentVelocity(1000);
                    scroller.fling(0, Math.round(painter.scroll), 0, Math.round(-speed.getYVelocity() / Theme.scale), 0, 0, 0, Math.round(painter.most(h)));
                }
                painter.pressed = DashPainter.NONE;
                if (what == DashPainter.LINE) seek(painter.along(w, x));
                else if (what != DashPainter.NONE && !moved) touch(what);
                break;
            case MotionEvent.ACTION_CANCEL:
                painter.pressed = DashPainter.NONE;
                break;
        }
        if (painter.pressed == DashPainter.LINE) seek(painter.along(w, x));
        if (speed != null) {
            speed.addMovement(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                speed.recycle();
                speed = null;
            }
        }
        invalidate();
        return true;
    }

    @Override public void computeScroll() {
        if (!scroller.computeScrollOffset()) return;
        painter.scroll = Mat.clamp(scroller.getCurrY(), 0, painter.most(high / Theme.scale));
        postInvalidateOnAnimation();
    }

    private void touch(int what) {
        switch (what) {
            case DashPainter.RECORD:
                boolean on = dashcam.is(DashFrame.OFF);
                work.post(() -> dashcam.tell(DashcamService.RECORD, on ? 1 : 0));
                note(Lang.t(on ? "Merekam lagi" : "Perekaman dimatikan"));
                break;
            case DashPainter.MARK:
                if (dashcam.is(DashFrame.FILMS)) work.post(() -> dashcam.tell(DashcamService.MARK, 0));
                break;
            case DashPainter.FILMS: page(DashPainter.LIST); break;
            case DashPainter.BACK: back(); break;
            case DashPainter.INCIDENTS: case DashPainter.ALL:
                painter.all = what == DashPainter.ALL;
                painter.rows = DashPainter.rows(shelf, painter.all, System.currentTimeMillis());
                painter.scroll = 0;
                load();
                break;
            case DashPainter.PLACE:
                boolean stick = !dashcam.is(DashFrame.TO_STICK);
                if (stick && !dashcam.is(DashFrame.STICK)) {
                    note(Lang.t("Colok USB ke head unit dulu"));
                    break;
                }
                work.post(() -> dashcam.tell(DashcamService.PLACE, stick ? 1 : 0));
                note(Lang.t(stick ? "Disimpan di USB" : "Disimpan di memori internal"));
                break;
            case DashPainter.TOGGLE: if (painter.reel != null) toggle(); break;
            case DashPainter.LESS: seek(painter.at - STEP_MS); break;
            case DashPainter.MORE: seek(painter.at + STEP_MS); break;
            case DashPainter.DELETE:
                removeCallbacks(unsure);
                if (painter.sure) delete();
                else {
                    painter.sure = true;
                    postDelayed(unsure, SURE_MS);
                }
                break;
            default: if (what >= DashPainter.ROW && what - DashPainter.ROW < painter.rows.size()) play(painter.rows.get(what - DashPainter.ROW));
        }
        invalidate();
    }

    // ---- drawing

    @Override protected void dispatchDraw(Canvas c) {
        c.save();
        c.clipRect(0, 0, wide, high);
        if (painter.page != DashPainter.LIVE) c.drawColor(ground); // over the live picture
        super.dispatchDraw(c);
        c.scale(Theme.scale, Theme.scale);
        painter.draw(c, theme, wide / Theme.scale, high / Theme.scale);
        c.restore();
    }

    void quit() {
        silence();
        removeCallbacks(tick);
        work.getLooper().quitSafely();
    }
}
