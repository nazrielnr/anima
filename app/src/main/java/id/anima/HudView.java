package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.AnimationUtils;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** The top layer: draws panel, cards, map buttons and the handle between map and car, and turns touches into actions. */
@SuppressLint("ViewConstructor")
final class HudView extends View {
    interface Actions {
        void wake();
        void previous();
        void toggle();
        void next();
        void openPlayer();
        void openSource(int i);
        /** The favourite app with this number was touched on its card. */
        void openApp(int i);
        /** The user wants other cards: one was held, or the last one was touched. */
        void editCards();
        /** One of ToolPainter's buttons. */
        void tool(int what);
        void tools(Canvas c, ToolPainter p, Theme t, int pressed);
        int toolAt(float x, float y);
        /** The user has put the cards away or brought them back. */
        void cards(boolean away);
        /** The sign for all apps was touched. */
        void apps();
        /** The icons for Wi-Fi, Bluetooth and volume were touched; their middle. */
        void quick(float x);
        /** A place in the row of open apps was touched, see GuestPainter. */
        void guest(int what);
        /** One of the views beside the car was pushed out by the others, or Panes.NOTHING. */
        void pushed(int view);
        /** The user has chosen how large the car's part is. */
        void sized();
        /** Whether what lies over the car and the map now is there for a finger at this place. */
        boolean covered(float x, float y);
        /** The large car was touched. */
        void condition();
    }

    private enum Grab { NONE, BAR, GUEST, TOOL, CARD, EDGE, BORDER, MAP, CAR, SPEED, CARDS }

    /** How near to the edge between map and car a finger takes hold of it. */
    private static final float NEAR = 30, AT_BORDER = 52;
    /** The line between two views stands this far right of their border. */
    private static final float LINE = 5;
    /** Where the line lies that stands for the cards: this far up from it a finger takes hold of them. */
    private static final float ABOVE_LINE = 74;

    private final CarState state;
    private final Stage stage;
    private final Actions actions;
    private final Icons icons = new Icons();
    private final HudPainter hud = new HudPainter(icons);
    private final CardPainter cards = new CardPainter(icons);
    private final ToolPainter tools = new ToolPainter(icons);
    private final StatusPainter status = new StatusPainter(icons);
    private final SimpleDateFormat day = new SimpleDateFormat("EEEE d MMM", Lang.locale());
    private final Date now = new Date();
    private final RectF box = new RectF();
    private final ScaleGestureDetector pinch;
    private Theme theme;

    private Grab grab = Grab.NONE;
    private VelocityTracker velocity;
    private float downX, downY, downHigh, lastX, lastY, pageAt, edgeAt, tuckAt;
    /** The border between two views in the hand, or 0. */
    private int border;
    private boolean moved;
    /** When the finger moved last; after so long without it has come to a stop. */
    private long movedAt;
    private static final long STOOD_MS = 90;
    /** The unit's status bar is there for a moment, in the same place as ours. */
    private boolean unitsBar;
    /** How much the line at the edge is in the hand, eased. */
    private float hold;
    private long holdAt;
    private int pressed = -1;

    HudView(Context c, CarState state, Stage stage, Theme theme, Glass glass, Actions actions) {
        super(c);
        cards.glass = tools.glass = glass;
        this.state = state;
        this.stage = stage;
        this.theme = theme;
        this.actions = actions;
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                HudView.this.stage.pinch(d.getScaleFactor());
                HudView.this.actions.wake();
                return true;
            }
        });
    }

    /** The open apps. */
    void guests(java.util.List<GuestPainter.Tab> tabs, NavState nav) {
        status.guests.tabs = tabs;
        status.guests.panes = stage.panes;
        status.guests.nav = nav;
        invalidate();
    }

    void setUnitsBar(boolean there) {
        unitsBar = there;
        invalidate();
    }

    void setTheme(Theme t) {
        theme = t;
        cards.changed();
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        CarScene.Frame f = stage.frame;
        if (f.width == 0) return;
        CardPainter.layout(f);
        Theme theme = stage.dimmed > .5f ? dark : this.theme;
        if (tools.glass != null) tools.glass.begin(this);
        int turned = Flip.begin(c, f);
        c.save();
        c.translate(0, f.inset); // the car's part is placed from its upper edge: that is the lower one of the status bar, or of the map above the car
        hud.page = stage.page;
        hud.lower = stage.speedDown();
        hud.draw(c, state, theme, f, stage.speed, stage.left, stage.right, stage.label);
        if (hud.settling) postInvalidateOnAnimation();
        cards.onMap = Mat.clamp(f.split - 1, 0, 1);
        float aside = Math.max(f.over, f.away);
        if (aside < 1 && Switch.on(Switch.CARDS)) {
            cards.aside = aside; // out of the way of an app, and of what else the car is looked at for
            if (cards.draw(c, state, theme, stage.row, stage.page, stage.side, f.tuck, f.pagesLeft(), f.cardsLeft(), f.width, AnimationUtils.currentAnimationTimeMillis())) postInvalidateOnAnimation();
        }
        c.restore();
        c.translate(0, f.bar); // and all else from the lower edge of the status bar
        int over = stage.veiled > 0 ? c.saveLayerAlpha(null, Math.round(255 * (1 - stage.veiled))) : c.save(); // the picture of a camera covers what belongs to the map
        actions.tools(c, tools, theme, grab == Grab.TOOL ? pressed : ToolPainter.NONE);
        if (tools.settling) postInvalidateOnAnimation();
        hold();
        for (int i = 1; i < stage.panes.count; i++) {
            int at = stage.panes.border(i);
            float x = stage.panes.edge[at];
            if (at > 0 && x > 0 && x < (f.tall ? f.deep > 0 ? f.width : 0 : f.left) - 20) hud.handle(c, theme, f, x + LINE, grab == Grab.BORDER && border == i ? hold : 0);
        }
        c.restoreToCount(over);
        if (!stage.fixed) hud.handle(c, theme, f, grab == Grab.BORDER ? 0 : hold);
        status(c, f, theme);
        Flip.end(c, turned);
    }

    private final Theme dark = Theme.dark();

    /** When the status bar was drawn last. */
    private long barAt;

    private String clock() { return Units.clock(now.getHours(), now.getMinutes()); }

    @SuppressWarnings("deprecation")
    private void status(Canvas c, CarScene.Frame f, Theme theme) {
        if (unitsBar || StatusPainter.away) return;
        now.setTime(System.currentTimeMillis());
        int goal = stage.goal();
        status.guests.opens = goal != Stage.HOME;
        status.guests.inside = stage.inside;
        status.guests.over = f.over;
        status.bar.line = stage.line();
        status.bar.parted = !f.tall && goal != Stage.HOME;
        status.bar.full = !f.tall && goal == Stage.MAP;
        String clock = clock(), date = day.format(now);
        status.measure(state, f.width, stage.lamp, clock, date);
        status.outline = HudPainter.driving(f);
        status.road = f.tall ? f.mapped > .05f ? f.width : 0 : f.left;
        long t = AnimationUtils.currentAnimationTimeMillis();
        if (status.step(Mat.clamp((t - barAt) / 1000f, 0, .034f), state, stage.gear)) postInvalidateOnAnimation();
        barAt = t;
        status.draw(c, state, theme, f.width, stage.gear, stage.geared, stage.lamp, clock, date);
    }

    /** The status bar alone: the opening shows it from its first picture on. */
    void bar(Canvas c) {
        if (stage.frame.width == 0) return;
        int turned = Flip.begin(c, stage.frame);
        c.translate(0, stage.frame.bar);
        status(c, stage.frame, theme);
        Flip.end(c, turned);
    }

    /** The line at the edge becomes a little clearer in the hand and calms down again after it, never at once. */
    private void hold() {
        long t = AnimationUtils.currentAnimationTimeMillis();
        float to = grab == Grab.EDGE || grab == Grab.BORDER || stage.splitHeld ? 1 : 0;
        hold += (to - hold) * (1 - (float) Math.exp(-Math.min(t - holdAt, 32) / 90f));
        holdAt = t;
        if (Math.abs(to - hold) < .01f) hold = to;
        else postInvalidateOnAnimation();
    }

    /** y counts from the status bar here and in borderAt. */
    private boolean onEdge(float x, float y) {
        float at = stage.frame.left;
        if (stage.frame.tall) {
            float off = y - stage.frame.deep;
            if (stage.frame.deep <= 0) return y < AT_BORDER && Math.abs(x - stage.frame.width / 2f) < 110;
            return stage.guest ? off > -26 && off < NEAR && (off >= 0 || Math.abs(x - stage.frame.width / 2f) < 80) : Math.abs(off) < NEAR;
        }
        if (y > stage.frame.deep - CardPainter.UNDER) return false;
        if (stage.guest && at > 0) { // on the app's side only on the line itself: all else belongs to the app
            if (x >= at && at < stage.frame.width) return x < at + NEAR;
            float line = Math.min(at + 11, stage.frame.width - 11), mid = HudPainter.middle(stage.frame);
            return x > line - 17 && x < line + 26 && Math.abs(y - mid) < 80;
        }
        return at <= 0 ? x < AT_BORDER : at >= stage.frame.width ? x > at - AT_BORDER : Math.abs(x - at) < NEAR;
    }

    /** The border between two views at this place, or 0: near the line, or anywhere on the strip between them. */
    private int borderAt(float x, float y) {
        if (stage.split < 1 || y < 0 || y > stage.frame.deep) return 0;
        float mid = HudPainter.middle(stage.frame);
        for (int i = 1; i < stage.panes.count; i++)
            if (stage.panes.border(i) > 0 && Math.abs(x - stage.panes.edge[stage.panes.border(i)] - LINE) < (Math.abs(y - mid) < 90 ? 28 : 11)) return i;
        return 0;
    }

    /** On the line below the cards, or near it while they are away. */
    private boolean onLine(float x, float y) {
        CarScene.Frame f = stage.frame;
        if (stage.row > .1f || !Switch.on(Switch.CARDS) || x < f.pagesLeft() || f.over > 0 || f.away > 0) return false;
        return y > CardPainter.dots() - (stage.tucked ? ABOVE_LINE : 14) && (stage.tucked || Math.abs(x - (f.pagesLeft() + f.width) / 2f) < 90);
    }

    private int cardAt(float x, float y) {
        if (stage.frame.tuck > .5f || stage.frame.over > .1f || stage.frame.away > .1f || !Switch.on(Switch.CARDS)) return -1;
        for (int i = 0; i < Deck.size(); i++) {
            CardPainter.place(i, stage.row, stage.page, stage.side, stage.frame.pagesLeft(), stage.frame.cardsLeft(), stage.frame.width, box);
            if (box.contains(x, y) && (i == CardPainter.FIRST || stage.row < .5f || x > CardPainter.slot(stage.frame.cardsLeft()))) return i;
        }
        return -1;
    }

    /** Where a finger is, as if the driver sat at the right. */
    private float x(MotionEvent e, int finger) { return stage.frame.flip ? stage.frame.width - e.getX(finger) : e.getX(finger); }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        CardPainter.layout(stage.frame);
        // high: from the status bar; y: from where the car's part begins, which on an upright screen moves with the edge.
        float x = x(e, 0), high = e.getY() - stage.frame.bar, y = e.getY() - stage.frame.inset;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = actions.toolAt(x, high);
                status.guests.pressed = high < 0 && !unitsBar ? status.guests.at(x) : GuestPainter.NONE;
                if (status.guests.pressed != GuestPainter.NONE) {
                    grab = Grab.GUEST;
                    invalidate();
                } else if (high < 0) { // also over the map
                    grab = Grab.BAR;
                    status.held = !unitsBar && status.on(x);
                    status.heldApps = !unitsBar && StatusPainter.apps(x);
                    if (status.held || status.heldApps) invalidate();
                }
                else if (stage.veiled > 0 && !stage.fixed && onEdge(x, high)) grab = Grab.EDGE;
                else if (actions.covered(e.getX(), e.getY())) return false;
                else if (pressed != ToolPainter.NONE) grab = Grab.TOOL;
                else if ((pressed = cardAt(x, y)) >= 0 && (stage.row > .5f || x >= stage.frame.pagesLeft())) grab = Grab.CARD;
                else if (onEdge(x, high)) grab = Grab.EDGE;
                else if ((border = borderAt(x, high)) > 0) {
                    grab = Grab.BORDER;
                    invalidate();
                }
                else if (onLine(x, y)) grab = Grab.CARDS;
                else if (!stage.guest && HudPainter.onSpeed(stage.frame, x, y)) grab = Grab.SPEED;
                else if (stage.frame.tall ? high < stage.frame.deep : x < stage.frame.left) return false; // the map below takes it
                else grab = stage.split < .5f && stage.lone == 0 && Math.hypot(x, e.getY()) < MapPane.CORNER * .9f ? Grab.MAP : Grab.CAR;
                if (grab == Grab.EDGE) invalidate();
                edgeAt = grab == Grab.BORDER ? stage.panes.edge[stage.panes.border(border)] : stage.frame.tall ? stage.frame.deep : stage.frame.left;
                moved = false;
                downX = lastX = x;
                downY = lastY = y;
                downHigh = high;
                pageAt = stage.row < .5f ? stage.page : stage.side;
                tuckAt = stage.frame.tuck;
                velocity = VelocityTracker.obtain();
                if (grab == Grab.CARD) postDelayed(cardHeld, 550);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                // Fingers come and go while pinching: start measuring again so the car does not jump.
                int left = e.getActionMasked() == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == 0 ? 1 : 0;
                lastX = x(e, left);
                lastY = e.getY(left) - stage.frame.inset;
                moved = true;
                break;
            case MotionEvent.ACTION_MOVE:
                movedAt = e.getEventTime();
                if (!moved && Math.hypot(x - downX, high - downHigh) > 12) {
                    moved = true;
                    removeCallbacks(cardHeld);
                    status.held = status.heldApps = false;
                    lastX = x;
                    lastY = y;
                    if (grab == Grab.TOOL && onEdge(downX, downHigh)) grab = Grab.EDGE; // the buttons lie close to the line
                    else if (grab == Grab.TOOL && (border = borderAt(downX, downHigh)) > 0) {
                        grab = Grab.BORDER;
                        edgeAt = stage.panes.edge[stage.panes.border(border)];
                    }
                    // Pages lie side by side; a finger that goes down takes the cards away.
                    if (grab == Grab.CARD && stage.row < .1f && Math.abs(y - downY) > Math.abs(x - downX)) grab = Grab.CARDS;
                }
                if (moved) drag(x - lastX, y - lastY, x, y, high, e.getPointerCount());
                lastX = x;
                lastY = y;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                end(x, y, high, e);
                break;
        }
        if (velocity != null) velocity.addMovement(e);
        if (grab == Grab.CAR) pinch.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) grab = Grab.NONE;
        return true;
    }

    private void drag(float dx, float dy, float x, float y, float high, int fingers) {
        if (grab == Grab.CAR && fingers == 1) stage.drag(stage.frame.flip ? -dx : dx, dy);
        else if (grab == Grab.EDGE || grab == Grab.MAP) stage.pull(edgeAt + (stage.frame.tall ? high - downHigh : x - downX));
        else if (grab == Grab.BORDER && border < stage.panes.count) {
            stage.pullBorder(border, edgeAt + x - downX);
            if (stage.closes()) { // also if the finger is never lifted
                grab = Grab.NONE;
                actions.pushed(stage.letGoBorder(0));
                invalidate();
            }
        }
        else if (grab == Grab.CARDS) stage.pullCards(tuckAt + (y - downY) / CardPainter.AWAY);
        else if (grab == Grab.CARD && stage.row < .5f) {
            removeCallbacks(cardHeld);
            stage.pageHeld = true;
            float p = pageAt - (x - downX) / (stage.frame.width - stage.frame.pagesLeft());
            float edge = Mat.clamp(p, 0, Deck.size() - 1);
            stage.page = edge + (p - edge) * .3f; // stiff at both ends
        } else if (grab == Grab.CARD && pressed != CardPainter.FIRST) {
            stage.sideHeld = true;
            float p = pageAt - (x - downX) / (CardPainter.SMALL + CardPainter.GAP), edge = Mat.clamp(p, 0, CardPainter.lastSide());
            stage.side = edge + (p - edge) * .3f;
        } else return;
        actions.wake();
    }

    private void end(float x, float y, float high, MotionEvent e) {
        removeCallbacks(cardHeld);
        boolean tap = !moved && e.getActionMasked() == MotionEvent.ACTION_UP;
        velocity.computeCurrentVelocity(1000);
        boolean stood = e.getEventTime() - movedAt > STOOD_MS; // it says nothing of a finger that has stopped
        float vx = stood ? 0 : velocity.getXVelocity(), vy = stood ? 0 : velocity.getYVelocity();
        velocity.recycle();
        velocity = null;
        if (stage.held) stage.release(vx, vy, SystemClock.elapsedRealtime());
        if (stage.frame.flip) vx = -vx;
        if (stage.splitHeld) {
            stage.letGo(stage.frame.tall ? vy : vx);
            actions.sized();
        }
        if (stage.panes.held > 0) actions.pushed(stage.letGoBorder(vx));
        if (stage.tuckHeld) {
            stage.letGoCards(vy);
            actions.cards(stage.tucked);
        }
        if (stage.pageHeld) {
            stage.pageHeld = false;
            int to = Math.round(stage.page);
            if (Math.abs(vx) > 500) to = Math.round(pageAt) + (vx < 0 ? 1 : -1);
            stage.pageTarget = Math.max(0, Math.min(Deck.size() - 1, to));
        }
        if (stage.sideHeld) {
            stage.sideHeld = false;
            int to = Math.abs(vx) > 500 ? Math.round(pageAt) + (vx < 0 ? 1 : -1) : Math.round(stage.side);
            stage.sideTo = Math.max(0, Math.min(CardPainter.lastSide(), to));
        }
        int guest = status.guests.pressed;
        status.guests.pressed = GuestPainter.NONE;
        if (tap && grab == Grab.GUEST && status.guests.at(x) == guest) actions.guest(guest);
        if (tap && status.held) actions.quick(status.middle());
        if (tap && status.heldApps) actions.apps();
        status.held = status.heldApps = false;
        if (tap) tap(x, y, high);
        invalidate();
        actions.wake();
    }

    /** From the card's own left end, which is never turned over. */
    private float within(float x) { return stage.frame.flip ? box.right - x : x - box.left; }

    private final Runnable cardHeld = this::cardHeld;
    private void cardHeld() {
        if (grab != Grab.CARD || moved) return;
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        grab = Grab.NONE;
        actions.editCards();
    }

    /** The favourites for their card. */
    void favourites(java.util.List<AppsView.App> all) {
        cards.face.favourites = all;
        invalidate();
    }

    /** Other cards than before. */
    void deck() {
        cards.changed();
        stage.page = stage.pageTarget = Math.max(0, Math.min(stage.pageTarget, Deck.size() - 1));
        stage.side = stage.sideTo = Math.max(0, Math.min(stage.sideTo, CardPainter.lastSide()));
        invalidate();
    }

    private void tap(float x, float y, float high) {
        if (grab == Grab.TOOL) {
            if (actions.toolAt(x, high) == pressed) actions.tool(pressed);
        } else if (grab == Grab.MAP) stage.choose(Stage.BOTH);
        else if (grab == Grab.SPEED) stage.choose(stage.splitTo == Stage.MAP ? Stage.BOTH : Stage.MAP);
        else if (grab == Grab.CARDS) {
            stage.tucked = !stage.tucked;
            actions.cards(stage.tucked);
        } else if (grab == Grab.EDGE) stage.choose(stage.splitTo == Stage.BOTH ? Stage.HOME : Stage.BOTH);
        else if (grab == Grab.CAR) {
            // On the move a stray touch changes nothing; the edge can still be pulled.
            if (state.kmh > 1) return;
            if (stage.look == Stage.CONDITION || stage.splitTo == Stage.HOME) actions.condition();
            else if (stage.splitTo == Stage.BOTH) stage.choose(Stage.HOME);
        } else if (grab == Grab.CARD && Deck.at(pressed).equals(Deck.ADD)) actions.editCards();
        else if (grab == Grab.CARD && Deck.at(pressed).equals(Deck.APPS)) {
            CardPainter.place(pressed, stage.row, stage.page, stage.side, stage.frame.pagesLeft(), stage.frame.cardsLeft(), stage.frame.width, box);
            int app = cards.face.appAt(within(x), box.width());
            if (app >= 0) actions.openApp(app);
        } else if (grab == Grab.CARD && Deck.at(pressed).equals(Deck.MUSIC)) {
            CardPainter.place(pressed, stage.row, stage.page, stage.side, stage.frame.pagesLeft(), stage.frame.cardsLeft(), stage.frame.width, box);
            int what = cards.musicAt(state, within(x), y - box.top, box.width());
            if (what >= CardPainter.SOURCE) actions.openSource(what - CardPainter.SOURCE);
            else if (what == CardPainter.OPEN) actions.openPlayer();
            else if (what == CardPainter.PREVIOUS) actions.previous();
            else if (what == CardPainter.TOGGLE) actions.toggle();
            else if (what == CardPainter.NEXT) actions.next();
        } else if (grab == Grab.CARD && stage.row > .5f) stage.sideTo = (stage.sideTo + 1) % (CardPainter.lastSide() + 1);
    }
}
