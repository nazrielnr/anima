package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/**
 * A view of the launcher's own that stands beside the car just as the map and other apps do: it is opened from the list of apps or the dock,
 * shares the room, is pulled wider, and has its sign in the status bar. What there is, Rooms says. A subclass draws itself in paint(), in the
 * measure of the layout, and names there with spot() and slide() what can be touched. It is as large as the whole room for other apps; the
 * part of it that counts is given by frame().
 */
@SuppressLint("ViewConstructor")
abstract class Room extends FrameLayout {
    interface Host {
        CarState state();
        /** What the car's own part of the screen shows. */
        CarScene.Frame frame();
        Media media();
        /** A finger comes down on it. */
        void touched(Room r);
        /** Something has to move. */
        void wake();
        /** to: how loud; -1: silent, or loud again. */
        void volume(int to);
        void open(Intent i);
        void settings(String page);
        /** The user has laid a camera on the road. */
        void eyes(Eyes.Eye[] all);
        /** The head unit's own app for the air conditioning; false if none has been chosen. */
        boolean climateApp(boolean open);
    }

    interface Drag {
        /** Where the finger is between the two ends, 0 to 1; let: it is gone. */
        void to(float part, boolean let);
    }

    interface Pick { void at(int i); }

    interface Pull {
        /** A finger that came down on it is here now. */
        void to(float x, float y, boolean let);
    }

    private static final class Spot {
        final RectF at = new RectF();
        Runnable tap;
        Drag drag;
        Pull pull;
    }

    static final float PAD = 26, ROUND = 12;

    protected final Host host;
    protected final Icons icons = new Icons();
    protected final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    protected final RectF r = new RectF();
    protected Theme theme;
    /** How far a long list has been pushed up, and how far it can be. */
    protected float scroll, most;
    private final List<Spot> spots = new ArrayList<>();
    private final OverScroller scroller;
    private final VelocityTracker speed = VelocityTracker.obtain();
    private final int slop;
    private Spot held;
    private int heldAt = -1;
    private float wide, high, downX, downY, lastX, lastY;
    private boolean moved;

    Room(Context c, Theme theme, Host host) {
        super(c);
        this.host = host;
        this.theme = theme;
        scroller = new OverScroller(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setWillNotDraw(false);
    }

    void setTheme(Theme t) {
        theme = t;
        invalidate();
    }

    /** Where it begins, also outside of what is seen of it, in pixels of the screen. */
    float left;
    float wide() { return wide; }

    /** Where it is seen, in pixels. full: how wide it is when all has come to rest. Of a narrower frame it is seen as far as it has come in, so that nothing in it is squeezed; toLeft: it goes out there. */
    void frame(float left, float top, float w, float h, float full, boolean toLeft) {
        float seen = w;
        w = Math.max(full > 0 ? full : w, Panes.LEAST * Theme.scale - 14); // as it will be, so that it is laid out only once
        this.left = toLeft ? left + Math.min(0, seen - w) : left;
        setTranslationX(this.left);
        setTranslationY(top);
        if (wide == w && high == h) return;
        wide = w;
        high = h;
        invalidate();
    }

    /** The key back; false if there is nothing to go back to. */
    boolean back() { return false; }

    protected abstract void paint(Canvas c, float w, float h);

    /** A finger that is on nothing else moves so far. */
    protected void turn(float dx, float dy) { }

    @Override protected final void onDraw(Canvas c) {
        float k = Theme.scale;
        c.save();
        c.clipRect(0, 0, wide, high);
        c.scale(k, k);
        spots.clear();
        from(0, 0);
        if (scroller.computeScrollOffset()) {
            scroll = scroller.getCurrY() / k;
            postInvalidateOnAnimation();
        }
        scroll = Mat.clamp(scroll, 0, Math.max(0, most));
        paint(c, wide / k, high / k);
        c.restore();
    }

    /** What lies over the views within, such as a camera's picture; the same measure as in paint(). */
    protected void over(Canvas c, float w, float h) { }

    @Override protected final void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        float k = Theme.scale;
        c.save();
        c.clipRect(0, 0, wide, high);
        c.scale(k, k);
        over(c, wide / k, high / k);
        c.restore();
    }

    /** Puts a view within to this place. */
    protected final void put(android.view.View v, float l, float t, float r, float b) {
        float k = Theme.scale;
        int left = Math.round(l * k), top = Math.round(t * k), w = Math.max(1, Math.round((r - l) * k)), h = Math.max(1, Math.round((b - t) * k));
        LayoutParams p = (LayoutParams) v.getLayoutParams();
        if (p.leftMargin == left && p.topMargin == top && p.width == w && p.height == h) return;
        p.leftMargin = left;
        p.topMargin = top;
        p.width = w;
        p.height = h;
        post(() -> v.setLayoutParams(p)); // not while something is drawn
    }

    // ---- what can be touched, named while it is drawn

    /** What is named from now on is counted from here. */
    private float fromX, fromY;
    protected final void from(float x, float y) {
        fromX = x;
        fromY = y;
    }

    /** Whether a finger at this place is for this view; what lies below it gets the others. In the measure of the layout. */
    boolean takes(float x, float y) { return true; }

    protected final boolean onSpot(float x, float y) {
        for (Spot s : spots) if (s.at.contains(x, y)) return true;
        return false;
    }

    /** True while a finger is on it. */
    protected final boolean spot(float l, float t, float r, float b, Runnable tap) {
        Spot s = new Spot();
        s.at.set(l + fromX, t + fromY, r + fromX, b + fromY);
        s.tap = tap;
        spots.add(s);
        return heldAt == spots.size() - 1;
    }

    protected final boolean slide(float l, float t, float r, float b, Drag drag) {
        boolean on = spot(l, t, r, b, null);
        spots.get(spots.size() - 1).drag = drag;
        return on;
    }

    /** Something that goes with the finger wherever it is drawn. */
    protected final boolean pull(float l, float t, float r, float b, Pull pull) {
        boolean on = spot(l, t, r, b, null);
        spots.get(spots.size() - 1).pull = pull;
        return on;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        float k = Theme.scale, x = e.getX() / k, y = e.getY() / k;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (e.getX() < 0 || e.getY() < 0 || e.getX() > wide || e.getY() > high || !takes(x, y)) return false;
                host.touched(this);
                scroller.forceFinished(true);
                speed.clear();
                speed.addMovement(e);
                downX = lastX = x;
                downY = lastY = y;
                moved = false;
                held = null;
                heldAt = -1;
                for (int i = spots.size() - 1; i >= 0 && held == null; i--) if (spots.get(i).at.contains(x, y)) {
                    held = spots.get(i);
                    heldAt = i;
                }
                if (held != null && held.drag != null) held.drag.to(part(x), false);
                break;
            case MotionEvent.ACTION_MOVE:
                speed.addMovement(e);
                if (held != null && held.pull != null) {
                    held.pull.to(x, y, false);
                    break;
                }
                if (held != null && held.drag != null) {
                    held.drag.to(part(x), false);
                    break;
                }
                if (!moved && Math.hypot(x - downX, y - downY) * k > slop) {
                    moved = true;
                    held = null;
                    heldAt = -1;
                }
                if (moved) {
                    if (most > 0) scroll = Mat.clamp(scroll + lastY - y, 0, most);
                    turn(x - lastX, y - lastY);
                }
                lastX = x;
                lastY = y;
                break;
            case MotionEvent.ACTION_UP:
                if (held != null && held.pull != null) held.pull.to(x, y, true);
                else if (held != null && held.drag != null) held.drag.to(part(x), true);
                else if (held != null && held.tap != null) held.tap.run();
                else if (moved && most > 0) {
                    speed.computeCurrentVelocity(1000);
                    scroller.fling(0, Math.round(scroll * k), 0, Math.round(-speed.getYVelocity()), 0, 0, 0, Math.round(most * k));
                }
                held = null;
                heldAt = -1;
                break;
            case MotionEvent.ACTION_CANCEL:
                if (held != null && held.drag != null) held.drag.to(part(lastX), true);
                held = null;
                heldAt = -1;
                break;
        }
        invalidate();
        return true;
    }

    private float part(float x) { return Mat.clamp((x - held.at.left - ENDS) / Math.max(1, held.at.width() - 2 * ENDS), 0, 1); }

    // ---- parts that look the same everywhere

    /** So much wider than its line a slider can be touched at each end. */
    protected static final float ENDS = 14;

    protected final void type(float size, boolean strong, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(strong ? Theme.medium : Theme.regular);
        text.setColor(color);
        text.setTextAlign(align);
    }

    protected final String fit(String s, float room) { return s == null ? "" : TextUtils.ellipsize(s, text, Math.max(0, room), TextUtils.TruncateAt.END).toString(); }

    /** The colour of a plain field on the ground, and of one that is on or held. */
    protected final int field(boolean on) { return theme.night ? on ? 0xff2b2f38 : 0xff1b1e25 : on ? 0xffd3d7dd : 0xffffffff; }

    protected final void plate(Canvas c, float l, float t, float right, float b, int color) {
        r.set(l, t, right, b);
        fill.setColor(color);
        c.drawRoundRect(r, ROUND, ROUND, fill);
    }

    /** A field with a sign, a word below it or behind it, or only one of the two. icon -1: none. */
    protected final void button(Canvas c, float l, float t, float right, float b, int icon, String word, boolean on, Runnable tap) {
        boolean down = tap != null && spot(l, t, right, b, tap);
        plate(c, l, t, right, b, on ? down ? theme.blue & 0xffdddddd | 0xff000000 : theme.blue : field(down));
        int ink = on ? 0xffffffff : tap == null ? theme.faint : theme.ink;
        float x = (l + right) / 2, y = (t + b) / 2;
        if (word == null) {
            icons.draw(c, icon, x, y, Math.min(34, (b - t) * .5f), ink);
            return;
        }
        type(18, on, ink, Paint.Align.CENTER);
        if (icon < 0 && right - l < 90) text.setTextSize(Math.min(18, 18 * (right - l - 10) / Math.max(1, text.measureText(word)))); // rather small than cut off
        String s = fit(word, right - l - (icon < 0 ? 8 : 14) - (icon >= 0 && b - t < 70 ? 36 : 0));
        if (icon < 0) c.drawText(s, x, y + 6.5f, text);
        else if (b - t < 70) {
            float w = text.measureText(s);
            icons.draw(c, icon, x - w / 2 - 6, y, 25, ink);
            c.drawText(s, x + 16, y + 6.5f, text);
        } else {
            icons.draw(c, icon, x, y - 11, 31, ink);
            type(16, on, on ? ink : theme.second, Paint.Align.CENTER);
            c.drawText(fit(word, right - l - 10), x, b - 14, text);
        }
    }

    /** Several of which one is chosen. */
    protected final void choice(Canvas c, float l, float t, float right, float b, String[] words, int now, Pick tap) {
        plate(c, l, t, right, b, field(false));
        float each = (right - l) / words.length, size = 18;
        type(size, true, 0, Paint.Align.CENTER);
        for (String w : words) size = Math.min(size, 18 * (each - 10) / Math.max(1, text.measureText(w))); // rather small than cut off
        size = Math.max(13, size);
        for (int i = 0; i < words.length; i++) {
            int n = i;
            boolean down = spot(l + each * i, t - 6, l + each * (i + 1), b + 6, () -> tap.at(n));
            if (i == now || down) {
                r.set(l + each * i + 3, t + 3, l + each * (i + 1) - 3, b - 3);
                fill.setColor(theme.night ? 0xff3b404b : 0xffffffff);
                c.drawRoundRect(r, ROUND - 2, ROUND - 2, fill);
            }
            type(size, i == now, i == now ? theme.ink : theme.second, Paint.Align.CENTER);
            c.drawText(fit(words[i], each - 10), l + each * (i + .5f), (t + b) / 2 + 6.5f, text);
        }
    }

    /** A line that can be drawn along; k below 0: it cannot be told. */
    protected final void slider(Canvas c, float l, float right, float y, float k, Drag drag) {
        boolean down = drag != null && slide(l - ENDS, y - 26, right + ENDS, y + 26, drag);
        float half = down ? 5.5f : 4;
        r.set(l, y - half, right, y + half);
        fill.setColor(Theme.alpha(theme.ink, .16f)); // seen on a plain ground and on the colours of a picture alike
        c.drawRoundRect(r, half, half, fill);
        if (k < 0) return;
        float x = Mat.lerp(l, right, Mat.clamp(k, 0, 1));
        r.set(l, y - half, x, y + half);
        fill.setColor(theme.ink);
        c.drawRoundRect(r, half, half, fill);
        if (drag != null) c.drawCircle(x, y, down ? 13 : 9.5f, fill);
    }
}
