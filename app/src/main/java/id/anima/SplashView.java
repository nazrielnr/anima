package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** Shows the opening over the launcher until the 3D car is ready, then takes itself away. A touch ends it at once. */
@SuppressLint("ViewConstructor")
final class SplashView extends View {
    /** Without the car the launcher still works, so nobody has to wait longer than this, in seconds. */
    private static final float LONGEST = 6;

    private final SplashPainter painter = new SplashPainter();
    private final SplashPainter.Bar bar;
    private boolean night, ready, skip;
    private float t, out;
    private long last;
    private final Runnable gone;

    SplashView(Context c, boolean night, SplashPainter.Bar bar, Runnable gone) {
        super(c);
        this.bar = bar;
        this.gone = gone;
        this.night = night;
        String what = Prefs.text(c, Prefs.SPLASH, "auto");
        android.graphics.Bitmap own = what.equals("own") ? android.graphics.BitmapFactory.decodeFile(Brand.picture(c).getPath()) : null;
        painter.sign(Brand.of(c, what), own);
    }

    void setNight(boolean on) {
        night = on;
        invalidate();
    }

    /** The launcher under it can be shown. */
    void ready() { ready = true; }

    /** Nobody is to be kept waiting, for instance on the road. */
    void skip() { skip = true; }

    @Override protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        // A picture that comes late, while the map is being made, must not make the light jump.
        float dt = last == 0 ? 0 : Math.min((now - last) / 1e9f, .034f);
        last = now;
        t += dt;
        if (skip || t > LONGEST || ready && t > SplashPainter.WHOLE) out = Math.min(1, out + dt / (skip ? .25f : SplashPainter.LEAVE));
        painter.draw(c, getWidth(), getHeight(), night, t, out, bar);
        if (out < 1) postInvalidateOnAnimation();
        else post(() -> {
            if (getParent() == null) return;
            ((ViewGroup) getParent()).removeView(this);
            gone.run();
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        skip = true;
        return out == 0;
    }
}
