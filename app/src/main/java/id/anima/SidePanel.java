package id.anima;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.OverScroller;

/**
 * Something that comes in from the side and stands beside the car as the map or an app does: one of the views in Panes, with a border to
 * pull on. At its side a list of what there is, beside that one page of it. A push back to the side closes it. The apps and the settings are such panels.
 */
@SuppressLint("ViewConstructor")
abstract class SidePanel extends FrameLayout {
    private static final int SLOP = 12;
    private static final long COMES_MS = 340, GOES_MS = 230;

    /** Makes room for it, and gives the room back. */
    interface Frame {
        void came(SidePanel p);
        void went(SidePanel p);
        void touched(SidePanel p);
        /** One of them is somewhere else now. */
        void moved();
    }

    private static final float FLICK = 700;
    /** The list at the side: with names, or on a narrow panel only signs. */
    private static final float WIDE = 232, NARROW = 88, NAMES_FROM = 690;
    /** The margins of a page: as much air as its width allows. */
    private static final float LEAST_PAD = 30, MOST_PAD = 52;
    /** Above and below the list at the side. */
    private static final float AIR = 18;
    private boolean reveal;

    final Sheet ui = new Sheet();
    final Body body;
    final EditText field;
    Theme theme;
    private final Frame frame;
    private boolean open;
    /** How far it has come in, 0 to 1, how far a finger has pushed it back, and how wide and high it is. */
    private float in = 1, pull;
    float wide = 600, high = 700;
    /** Its place among the views in the measure of the layout, and whether it goes out to the left. */
    private final RectF at = new RectF();
    private boolean toLeft = true;
    private final android.graphics.Paint ground = new android.graphics.Paint();
    private ValueAnimator motion;
    private final OverScroller fling;
    private float scroll, tall, headHigh, railScroll, railTall;
    private final RectF fieldAt = new RectF();
    private boolean fieldSeen;

    /** While the picture of a camera lies over it there is nothing to be touched. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) { return getAlpha() == 1 && super.dispatchTouchEvent(e); }

    final class Body extends FrameLayout {
        private final Path path = new Path();
        private VelocityTracker velocity;
        private Sheet.Hit touched;
        private boolean moving, pushing, inRail;
        private float downX, downY, lastX, lastY;
        private final Runnable held = () -> {
            Sheet.Hit h = touched;
            if (h == null || h.hold == null) return;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            touched = null;
            ui.pressed = null;
            h.hold.run();
            invalidate();
        };

        Body(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        float x() { return lastX; }
        float y() { return lastY; }

        @Override protected void onDraw(Canvas c) {
            if (fling.computeScrollOffset()) {
                scroll = fling.getCurrY();
                postInvalidateOnAnimation();
            }
            float r = getWidth(), h = getHeight();
            ui.begin(c, theme);
            path.reset();
            path.addRoundRect(0, 0, r, h, GuestPainter.ROUND, GuestPainter.ROUND, Path.Direction.CW);
            c.save();
            c.clipPath(path);
            c.drawColor(ground());
            float rail = rail() ? names() ? WIDE : NARROW : 0;
            if (rail > 0) {
                ui.box(0, 0, rail, h, 0, Sheet.side(theme.night));
                railScroll = Mat.clamp(railScroll, 0, Math.max(0, railTall - h));
                ui.area(14, rail - 14, 0, h, railScroll);
                c.save();
                c.translate(0, ui.dy);
                ui.y = AIR;
                list(ui, names());
                railTall = ui.y + AIR;
                if (reveal) { // the chosen one, if another page has been opened from elsewhere
                    reveal = false;
                    float to = Mat.clamp(railScroll, ui.chosenAt + Sheet.ENTRY + AIR - h, ui.chosenAt - AIR);
                    if (to != railScroll) postInvalidateOnAnimation();
                    railScroll = to;
                }
                c.restore();
            }
            float pad = Math.max(Mat.clamp((r - rail) * .085f, LEAST_PAD, MOST_PAD), (r - rail - widest()) / 2), left = rail + pad, right = r - pad;
            ui.area(left, right, 0, h, 0);
            fieldSeen = false;
            ui.y = 26;
            head(ui);
            headHigh = ui.y;
            float top = headHigh, room = h - top;
            scroll = Mat.clamp(scroll, 0, Math.max(0, tall - room));
            ui.area(left, right, top, h, scroll);
            c.save();
            c.clipRect(rail, top, r, h);
            c.translate(0, ui.dy);
            page(ui);
            ui.close();
            tall = ui.y + 40;
            c.restore();
            if (scroll > 0) ui.box(rail, top - 1.5f, r, top, 0, Theme.alpha(theme.ink, .1f * Math.min(1, scroll / 30)));
            if (tall > room + 1) { // where in the page this is
                float part = room / tall, y = top + 8 + (room - 16) * (1 - part) * scroll / (tall - room);
                ui.box(r - 9, y, r - 5, y + (room - 16) * part, 2, Theme.alpha(theme.ink, .18f));
            }
            ui.area(0, r, 0, h, 0);
            ui.dy = 0;
            ui.menu(r, h);
            above(ui, new RectF(rail, 0, r, h));
            c.restore();
            if ((field.getVisibility() == VISIBLE) != fieldSeen) post(() -> field.setVisibility(fieldSeen ? VISIBLE : GONE));
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            Sheet.Hit h = ui.at(e.getX(), e.getY());
            return !(fieldSeen && fieldAt.contains(e.getX(), e.getY()) && (h == null || h.id.equals("field")));
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            if (dragging()) {
                lastX = x;
                lastY = y;
                float across = x + getX(), down = y + getY();
                if (e.getActionMasked() == MotionEvent.ACTION_UP) drop(across, down, true);
                else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) drop(across, down, false);
                else drag(across, down);
                return true;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!open) return false;
                    frame.touched(SidePanel.this);
                    moving = !fling.isFinished();
                    fling.forceFinished(true);
                    pushing = false;
                    if (velocity != null) velocity.recycle();
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(e);
                    downX = lastX = x;
                    downY = lastY = y;
                    inRail = rail() && x < (names() ? WIDE : NARROW);
                    touched = moving ? null : ui.at(x, y);
                    ui.pressed = touched == null ? null : touched.id;
                    if (touched != null && touched.slide != null) touched.slide.at(x, false);
                    else if (touched != null && touched.hold != null) postDelayed(held, ViewConfiguration.getLongPressTimeout());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (velocity == null) return true;
                    velocity.addMovement(e);
                    if (touched != null && touched.slide != null) touched.slide.at(x, false);
                    else if (!moving && !pushing && Math.hypot(x - downX, y - downY) > SLOP) {
                        release();
                        if (Math.abs(y - downY) >= Math.abs(x - downX)) {
                            moving = true;
                            keyboard(false);
                        } else pushing = true;
                    }
                    if (moving && inRail) railScroll -= y - lastY;
                    else if (moving) scroll -= y - lastY;
                    else if (pushing) {
                        pull = Math.max(0, (toLeft ? -1 : 1) * (x + getX() - downX - place()));
                        put();
                    }
                    if (moving) {
                        lastX = x;
                        lastY = y;
                    }
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (velocity == null) return true;
                    velocity.computeCurrentVelocity(1000);
                    float vx = velocity.getXVelocity() * (toLeft ? -1 : 1), vy = velocity.getYVelocity();
                    velocity.recycle();
                    velocity = null;
                    Sheet.Hit h = touched;
                    release();
                    if (h != null && h.slide != null) h.slide.at(x, true);
                    else if (pushing) {
                        if (vx > FLICK || pull > wide * .3f && vx > -FLICK) close();
                        else come(true);
                    } else if (moving) {
                        if (!inRail) fling.fling(0, Math.round(scroll), 0, Math.round(-vy), 0, 0, 0, Math.round(Math.max(0, tall - (getHeight() - headHigh))));
                        invalidate();
                    } else if (h != null && h.tap != null && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK);
                        h.tap.run();
                        invalidate();
                    }
                    return true;
                default:
                    return true;
            }
        }

        private void release() {
            removeCallbacks(held);
            touched = null;
            ui.pressed = null;
            invalidate();
        }
    }

    SidePanel(Context c, Theme theme, Frame frame) {
        super(c);
        this.theme = theme;
        this.frame = frame;
        fling = new OverScroller(c);
        body = new Body(c);
        addView(body, new LayoutParams(1, 1));
        field = new EditText(c);
        field.setBackground(null);
        field.setPadding(0, 0, 0, 0);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22);
        field.setTypeface(Theme.regular);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setVisibility(GONE);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) { }
            @Override public void afterTextChanged(Editable s) {
                typed(s.toString());
                body.invalidate();
            }
        });
        field.setOnEditorActionListener((v, id, e) -> {
            entered(field.getText().toString());
            body.invalidate();
            return true;
        });
        body.addView(field, new LayoutParams(1, 1));
        setTheme(theme);
        setFocusableInTouchMode(true); // and not the field, until it is touched
        setVisibility(GONE);
    }

    // ---- what a panel shows

    boolean rail() { return true; }
    void list(Sheet s, boolean names) { }
    /** Stands still above the page. */
    void head(Sheet s) { }
    abstract void page(Sheet s);
    /** Over all else. at: the page's place. */
    void above(Sheet s, RectF at) { }
    void typed(String s) { }
    void entered(String s) { keyboard(false); }
    boolean dragging() { return false; }
    /** Where the finger is, on the screen. */
    void drag(float x, float y) { }
    void drop(float x, float y, boolean let) { }
    /** It can no longer be seen. */
    void gone() { }
    /** It is about to go. */
    void closed() { }
    /** One step back within it; false if there is none. */
    boolean back() { return false; }

    /** No row gets longer than this: a name and what it says at the other end belong together at a glance. */
    float widest() { return 860; }

    int ground() { return Sheet.ground(theme.night); }
    private boolean names() { return wide >= NAMES_FROM; }

    // ----

    boolean open() { return open; }

    void setTheme(Theme t) {
        theme = t;
        field.setTextColor(t.ink);
        field.setHintTextColor(t.second);
        body.invalidate();
        invalidate();
    }

    /** A place to type in, drawn by the page itself: between l and r of the sheet. */
    void field(Sheet s, float l, float t, float r, float b) {
        fieldSeen = true;
        RectF at = new RectF(l + s.dx, t + s.dy, r + s.dx, b + s.dy);
        if (at.equals(fieldAt) && field.getWidth() > 1) return;
        fieldAt.set(at);
        post(() -> {
            LayoutParams p = new LayoutParams(Math.round(at.width()), Math.round(at.height()));
            p.leftMargin = Math.round(at.left);
            p.topMargin = Math.round(at.top);
            field.setLayoutParams(p);
        });
    }

    void top() {
        reveal = true;
        fling.forceFinished(true);
        scroll = 0;
        body.invalidate();
    }

    void show() {
        if (open) return;
        open = true;
        top();
        frame.came(this);
    }

    void close() {
        if (!open) return;
        ended();
        frame.went(this);
    }

    /** Something else takes its place; what is seen of it, Panes says. */
    void over() {
        if (!open) return;
        ended();
        if (motion != null) come(false); // it was still on its way
    }

    boolean moving() { return motion != null; }

    /** So far it is dissolved. */
    void shade(float k) {
        if (!dragging() && body.getAlpha() != 1 - k) body.setAlpha(1 - k);
    }

    private void ended() {
        open = false;
        ui.open = null;
        body.release();
        keyboard(false);
        closed();
    }

    /** It is where its place among the views is. */
    void still() {
        if (motion != null) motion.cancel();
        motion = null;
        in = 1;
        pull = 0;
        put();
    }

    /** It slides in or out over what stands in the same place. */
    void come(boolean on) {
        if (motion != null) motion.cancel();
        float in = on && this.pull == 0 && getVisibility() != VISIBLE ? 0 : this.in, pull = this.pull;
        this.in = in;
        motion = ValueAnimator.ofFloat(0, 1);
        motion.setDuration(on ? COMES_MS : GOES_MS);
        motion.setInterpolator(on ? new PathInterpolator(.05f, .7f, .1f, 1) : new PathInterpolator(.3f, .1f, .7f, 1));
        motion.addUpdateListener(a -> {
            float k = (float) a.getAnimatedValue();
            this.in = Mat.lerp(in, on ? 1 : 0, k);
            this.pull = Mat.lerp(pull, 0, k);
            put();
            if (k < 1) return;
            motion = null;
            if (!open) hide();
        });
        motion.start();
    }

    /** Its place among the views; full: how wide it is when all has come to rest, first: it is the outermost of them. */
    void frame(float l, float t, float w, float h, float full, boolean first, boolean flip) {
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        toLeft = first != flip;
        float wide = Math.max(full > 0 ? full : w, Panes.LEAST); // narrower only where it is pushed out: then it slides as it is
        if (this.wide != wide || high != h || body.getWidth() <= 1) {
            this.wide = wide;
            high = h;
            body.setLayoutParams(new LayoutParams(Math.round(wide), Math.round(h)));
            body.invalidate();
        }
        at.set(l, t, l + w, t + h);
        put();
    }

    /** It is not among the views any more. */
    void hide() {
        if (getVisibility() != VISIBLE || dragging() || motion != null && !open) return;
        setVisibility(GONE);
        pull = 0;
        in = 1;
        body.setAlpha(1);
        gone();
    }

    /** Takes what it covers out of a stretch of the screen, both in the measure of a driver at the right: the larger rest stays. */
    void cut(float[] seen, float width, boolean flip) {
        if (getVisibility() != VISIBLE) return;
        float x = away(), l = Math.max(at.left, at.left + x), r = Math.min(at.right, at.right + x);
        if (flip) {
            float was = l;
            l = width - r;
            r = width - was;
        }
        if (r <= l || r <= seen[0] || l >= seen[1]) return;
        if (l <= seen[0] && r >= seen[1]) seen[1] = seen[0];
        else if (l - seen[0] > seen[1] - r) seen[1] = l;
        else seen[0] = r;
    }

    /** Where it stands when nobody moves it: of a place narrower than itself it is seen as far as it has come in. */
    private float place() { return toLeft ? Math.min(at.left, at.right - wide) : at.left; }
    private float away() { return (toLeft ? -1 : 1) * ((1 - in) * wide + pull); }

    private void put() {
        body.setTranslationX(place() + away());
        body.setTranslationY(at.top);
        invalidate();
        frame.moved();
    }

    @Override protected boolean drawChild(Canvas c, View child, long time) {
        float x = away();
        c.save();
        if (!open) { // nothing else draws the ground around it then
            ground.setColor(GuestPainter.ground(theme.night));
            if (Math.abs(x) < at.width()) c.drawRect(at.left - 6 + Math.max(0, x), 0, at.right + 6 + Math.min(0, x), at.bottom + 6, ground); // but not that of its neighbours
        }
        c.clipRect(at);
        boolean more = super.drawChild(c, child, time);
        c.restore();
        return more;
    }

    void keyboard(boolean on) {
        InputMethodManager m = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (on) {
            field.requestFocus();
            m.showSoftInput(field, 0);
        } else if (field.hasFocus()) {
            m.hideSoftInputFromWindow(getWindowToken(), 0);
            requestFocus();
        }
    }
}
