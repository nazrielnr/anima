package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * The camera at the side to which the car is about to turn. It comes down above the car, at the driver's side, and the car and all that stands with it goes down
 * for it, see Stage.peek; or, if the user likes that better, it slides in over everything at a side. It goes with a tap or a push.
 */
@SuppressLint("ViewConstructor")
final class TurnCard {
    private static final long COMES_MS = 220, GOES_MS = 160, TRY_MS = 7000;
    /** Width as a part of the shorter side of the screen, small to large; and its height to that. */
    private static final float[] SIZE = {.62f, .82f, 1.04f};
    private static final float SHAPE = .625f, MARGIN = 14;

    interface Host {
        /** Something has to be looked at again soon. */
        void again();
        CarState state();
        void wake();
    }

    /** Above the car. */
    static final String DRIVER = "driver";

    private final Context context;
    private final FrameLayout over;
    private final Host host;
    private final TurnWatch watch = new TurnWatch();
    private final Stage stage;
    /** The one that is seen, and one above the car that is on its way out. */
    private Card card, goes;
    /** Tried out from the settings: which side, and until when. */
    private int tried;
    private long until;

    TurnCard(Context c, FrameLayout over, Stage stage, Host host) {
        context = c;
        this.stage = stage;
        this.over = over;
        this.host = host;
    }

    void rehearse(int side) {
        tried = side;
        until = SystemClock.elapsedRealtime() + TRY_MS;
        host.again();
    }

    /** With every picture: the one above the car goes with the stage. */
    void step(float dt) {
        if (card != null && card.above) card.place(dt);
        if (goes == null) return;
        if (stage.peeks > 0) goes.place(dt);
        else {
            over.removeView(goes);
            goes = null;
        }
    }

    /** With every change of the car's state, and again as long as this says true. busy: the cameras are needed for something else. */
    boolean look(boolean visible, boolean busy) {
        CarState s = host.state();
        SharedPreferences p = Prefs.of(context);
        long now = SystemClock.elapsedRealtime();
        watch.look(s.leftLit, s.rightLit, now);
        int side = tried != 0 && now < until ? tried : TurnWatch.NONE;
        if (side == TurnWatch.NONE) {
            tried = 0;
            if (p.getBoolean(Prefs.TURN, true)) side = watch.wanted(s.kmh, p.getInt(Prefs.TURN_FROM, 0), p.getInt(Prefs.TURN_TO, 0), now);
        }
        int eye = side == TurnWatch.LEFT ? EyeMath.LEFT : EyeMath.RIGHT;
        if (side != TurnWatch.NONE && Eyes.now[eye] == null) side = TurnWatch.NONE;
        boolean outside = !visible && (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context));
        if (!visible && !outside || busy) side = TurnWatch.NONE;
        boolean above = !outside && p.getString(Prefs.TURN_WHERE, DRIVER).equals(DRIVER);
        if (card != null && (side == TurnWatch.NONE || card.above != above || !above && card.eye != eye || card.window != null != outside)) {
            leave();
        }
        if (side != TurnWatch.NONE && card == null) {
            if (above && goes != null) { // it had not gone yet
                card = goes;
                goes = null;
            } else card = new Card(eye, above, outside, p);
        }
        if (above && card != null) {
            card.look(eye, p);
            stage.peekSize = p.getInt(Prefs.TURN_SIZE, 1);
            coarse(stage, context, eye, Mat.clamp(p.getInt("turn_zoom", 100) / 100f, 1, 4));
            if (!stage.peek) host.wake();
            stage.peek = true;
        }
        if (card != null) card.invalidate();
        return card != null || watch.side(now) != TurnWatch.NONE;
    }

    /** Tells the stage how the picture of a camera wants to be seen: in its own shape, and each of its pixels no larger than this many of the screen. */
    static void coarse(Stage stage, Context c, int eye, float zoom) {
        float[] m = EyeFeed.get(c).measure(eye);
        stage.peekShape = Mat.clamp(m[0], .8f, 2.6f);
        stage.peekWide = Math.max(240, m[1] / zoom * 2.5f / Theme.scale);
    }

    private void leave() {
        if (card.above) {
            stage.peek = false;
            goes = card;
            host.wake();
        } else card.go(0, 0);
        card = null;
    }

    private void put(Card c) {
        if (c != card) return;
        if (c.above) stage.peek = false;
        host.wake();
        tried = 0;
        watch.refuse(SystemClock.elapsedRealtime());
        card = null;
    }

    private final class Card extends FrameLayout {
        int eye;
        final boolean above;
        final WindowManager window;
        private final EyeView view;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Icons icons = new Icons();
        private int wide, high;
        private final int slop = ViewConfiguration.get(TurnCard.this.context).getScaledTouchSlop();
        private float downX, downY;
        private boolean pulled, left;

        Card(int eye, boolean above, boolean outside, SharedPreferences p) {
            super(TurnCard.this.context);
            this.eye = eye;
            this.above = above;
            android.util.DisplayMetrics m = getResources().getDisplayMetrics();
            int w = outside || over.getWidth() == 0 ? m.widthPixels : over.getWidth(), h = outside || over.getHeight() == 0 ? m.heightPixels : over.getHeight();
            wide = Math.round(Math.min(Math.min(w, h) * SIZE[Math.max(0, Math.min(2, p.getInt(Prefs.TURN_SIZE, 1)))], w * .94f));
            high = Math.round(wide * SHAPE);
            String where = p.getString(Prefs.TURN_WHERE, DRIVER);
            left = where.equals(DRIVER) ? stage.frame.flip : where.equals("side") ? eye == EyeMath.LEFT : where.equals("left");
            int margin = Math.round(MARGIN * Theme.scale), top = Math.round((Screen.bar + 4) * Theme.scale);
            view = new EyeView(TurnCard.this.context, eye);
            part(p);
            addView(view, new LayoutParams(-1, -1));
            setWillNotDraw(false);
            setBackgroundColor(0xff0b0d10);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 14 * Theme.scale); }
            });
            if (above) {
                window = null;
                over.addView(this, new LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
                place(0);
                return;
            }
            WindowManager wm = null;
            if (outside) {
                WindowManager.LayoutParams q = new WindowManager.LayoutParams(wide, high, Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
                q.gravity = Gravity.TOP | (left ? Gravity.LEFT : Gravity.RIGHT);
                q.x = margin;
                q.y = margin;
                q.setTitle("Anima");
                wm = (WindowManager) TurnCard.this.context.getSystemService(Context.WINDOW_SERVICE);
                try {
                    wm.addView(this, q);
                } catch (RuntimeException e) {
                    Log.w(HomeActivity.TAG, "camera over other apps: " + e);
                    wm = null;
                }
            } else {
                LayoutParams q = new LayoutParams(wide, high, Gravity.TOP | (left ? Gravity.LEFT : Gravity.RIGHT));
                q.leftMargin = q.rightMargin = margin;
                q.topMargin = top;
                over.addView(this, q);
            }
            window = wm;
            setTranslationX(away());
            animate().translationX(0).setDuration(COMES_MS).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }

        void look(int eye, SharedPreferences p) {
            if (this.eye == eye) return;
            this.eye = eye;
            view.look(eye);
            part(p);
        }

        private void part(SharedPreferences p) {
            float zoom = Mat.clamp(p.getInt("turn_zoom", 100) / 100f, 1, 4), middle = Mat.clamp(p.getInt("turn_pan", 50) / 100f, 0, 1);
            boolean mirror = p.getBoolean(Prefs.TURN_MIRROR, false);
            if (eye == EyeMath.RIGHT) middle = 1 - middle;
            float from = Mat.clamp(middle - .5f / zoom, 0, 1 - 1 / zoom), to = from + 1 / zoom;
            view.part(mirror ? to : from, mirror ? from : to, .8f);
        }

        /** A finger has moved it so far. */
        private float pullX, pullY;
        private boolean pulls;
        private final android.graphics.Rect seen = new android.graphics.Rect();

        /** Above the car, as far as it has come out from below the status bar. */
        void place(float dt) {
            float k = Theme.scale;
            float[] at = stage.card;
            int w = Math.max(1, Math.round(stage.cardTo[0] * k)), h = Math.max(1, Math.round(stage.cardTo[1] * k));
            if (w != wide || h != high || getLayoutParams().width != w) {
                wide = w;
                high = h;
                getLayoutParams().width = w;
                getLayoutParams().height = h;
                post(this::requestLayout); // not while a picture is made
            }
            if (!pulls && (pullX != 0 || pullY != 0)) {
                float slow = (float) Math.exp(-dt * 14);
                pullX = Math.abs(pullX) < 1 ? 0 : pullX * slow;
                pullY = Math.abs(pullY) < 1 ? 0 : pullY * slow;
                host.wake();
            }
            float up = (1 - Mat.smooth(stage.peeks)) * (at[3] + 8) * k;
            fit();
            setTranslationX((stage.frame.flip ? stage.frame.width - at[0] - at[2] : at[0]) * k + pullX);
            setTranslationY(at[1] * k - up + pullY);
            seen.set(-w, Math.max(-h, Math.round(up - 4 * k)), 2 * w, 2 * h);
            setClipBounds(up > 0 ? seen : null);
        }

        /** On the way from one size to another the picture is only drawn larger or smaller: to lay it out anew each time would come one picture late, and shake it. */
        private void fit() {
            if (getWidth() <= 1 || getHeight() <= 1) return;
            setPivotX(0);
            setPivotY(0);
            setScaleX(stage.card[2] * Theme.scale / getWidth());
            setScaleY(stage.card[3] * Theme.scale / getHeight());
        }

        @Override protected void onSizeChanged(int w, int h, int was, int before) {
            super.onSizeChanged(w, h, was, before);
            if (above) fit();
        }

        private float away() { return (left ? -1 : 1) * (wide + MARGIN * 2 * Theme.scale); }

        /** To its edge, or on in the direction in which it was pushed. */
        void go(float dx, float dy) {
            animate().cancel();
            android.view.ViewPropertyAnimator a = animate().setDuration(GOES_MS).setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f));
            if (Math.abs(dy) > Math.abs(dx)) a.translationY(getTranslationY() + (dy < 0 ? -high * 1.3f : high * 1.3f)).alpha(0);
            else if (above) a.translationX(getTranslationX() + Math.signum(dx) * wide * 1.3f).alpha(0);
            else a.translationX(dx == 0 ? away() : Math.signum(dx) * wide * 1.3f).alpha(dx == 0 || dx < 0 == left ? 1 : 0);
            a.withEndAction(() -> {
                if (window != null) window.removeViewImmediate(this);
                else over.removeView(this);
            }).start();
        }

        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            float k = Theme.scale, w = getWidth() / k, h = getHeight() / k;
            boolean leftEye = eye == EyeMath.LEFT, live = EyeFeed.get(TurnCard.this.context).live(eye);
            c.save();
            c.scale(k, k);
            if (!live) {
                paint.setTextSize(19);
                paint.setTypeface(Theme.regular);
                paint.setColor(0xffa7adb8);
                paint.setTextAlign(Paint.Align.CENTER);
                String why = EyeFeed.get(TurnCard.this.context).trouble;
                c.drawText(Lang.t(why == null ? "Menunggu gambar kamera…" : why), w / 2, h / 2 + 7, paint);
            }
            // Which way, and what the car's own radar at that side says.
            float x = leftEye ? 34 : w - 34;
            paint.setColor(0x99000000);
            c.drawCircle(x, 34, 22, paint);
            path.reset();
            float d = leftEye ? -1 : 1;
            path.moveTo(x + d * 11, 34);
            path.lineTo(x - d * 1, 23);
            path.lineTo(x - d * 1, 29.5f);
            path.lineTo(x - d * 11, 29.5f);
            path.lineTo(x - d * 11, 38.5f);
            path.lineTo(x - d * 1, 38.5f);
            path.lineTo(x - d * 1, 45);
            path.close();
            paint.setColor(0xff33c768);
            c.drawPath(path, paint);
            float beside = host.state().more[Extra.of(leftEye ? "blind_left" : "blind_right").slot];
            if (beside >= 1) {
                int color = beside >= 2 ? 0xffff5348 : 0xffffb627;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(5);
                paint.setColor(color);
                c.drawRoundRect(2.5f, 2.5f, w - 2.5f, h - 2.5f, 13, 13, paint);
                paint.setStyle(Paint.Style.FILL);
                icons.draw(c, Icons.CAR, leftEye ? 84 : w - 84, 34, 32, color);
            }
            c.restore();
        }

        private final android.graphics.Path path = new android.graphics.Path();

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return true; }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    pulled = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    pulled |= Math.hypot(dx, dy) > slop;
                    if (!pulled) break;
                    if (above) {
                        pulls = true;
                        pullX = Math.abs(dx) > Math.abs(dy) ? dx : 0;
                        pullY = pullX == 0 ? dy : 0;
                        host.wake();
                        break;
                    }
                    animate().cancel();
                    if (Math.abs(dx) > Math.abs(dy)) {
                        setTranslationX(dx);
                        setTranslationY(0);
                    } else {
                        setTranslationX(0);
                        setTranslationY(dy);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!pulled || Math.max(Math.abs(dx), Math.abs(dy)) > wide * .2f) {
                        put(this);
                        go(pulled ? dx : 0, pulled ? dy : above ? -1 : 0);
                        break;
                    }
                case MotionEvent.ACTION_CANCEL:
                    pulls = false;
                    if (above) {
                        host.wake();
                        break;
                    }
                    animate().translationX(0).translationY(0).setDuration(150).start();
                    break;
            }
            return true;
        }
    }
}
