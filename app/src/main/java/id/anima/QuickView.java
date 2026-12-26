package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;

/** Shows the card for Wi-Fi, Bluetooth and volume over everything else. A touch beside it, or some seconds without one, closes it. */
@SuppressLint("ViewConstructor")
final class QuickView extends View {
    interface Actions {
        void wifi(boolean on);
        void bluetooth(boolean on);
        /** The car's own page with all networks, or with all phones. */
        void page(boolean bluetooth);
        void volume(int to);
        void mute();
    }

    private static final long ALONE_MS = 7000, MOVE_MS = 170;
    private static final float BELOW = 4;

    private final CarState state;
    private final Actions actions;
    private final QuickPainter painter = new QuickPainter(new Icons());
    private final Runnable close = this::close;
    private Theme theme;
    private float x, y, top, wifi, blue;
    private int pressed = QuickPainter.NOTHING;
    private boolean open;

    QuickView(Context c, CarState state, Theme theme, Glass glass, Actions actions) {
        super(c);
        painter.glass = glass;
        this.state = state;
        this.theme = theme;
        this.actions = actions;
        setVisibility(GONE);
    }

    boolean open() { return open; }

    void setTheme(Theme t) {
        theme = t;
        invalidate();
    }

    /** Opens it under this place of the status bar, or closes it. from, to: between which edges of the map or the screen it stays. */
    void toggle(float middle, float from, float to, int top) {
        if (open) {
            close();
            return;
        }
        open = true;
        x = Mat.clamp(middle - QuickPainter.WIDE / 2f, from + NavPainter.LEFT, Math.max(from + NavPainter.LEFT, to - NavPainter.LEFT - QuickPainter.WIDE));
        this.top = top;
        y = top + BELOW;
        wifi = state.wifiOn ? 1 : 0;
        blue = state.blueOn ? 1 : 0;
        pressed = QuickPainter.NOTHING;
        animate().cancel();
        setVisibility(VISIBLE);
        setAlpha(0);
        setTranslationY(-14);
        animate().alpha(1).translationY(0).setDuration(MOVE_MS).withEndAction(null);
        alone();
        invalidate();
    }

    void close() {
        if (!open) return;
        open = false;
        removeCallbacks(close);
        animate().cancel();
        animate().alpha(0).translationY(-10).setDuration(MOVE_MS).withEndAction(() -> setVisibility(GONE));
    }

    private void alone() {
        removeCallbacks(close);
        postDelayed(close, ALONE_MS);
    }

    @Override protected void onDraw(Canvas c) {
        float w = state.wifiOn ? 1 : 0, b = state.blueOn ? 1 : 0;
        if (painter.glass != null) painter.glass.begin(this);
        wifi = ease(wifi, w);
        blue = ease(blue, b);
        c.translate(x, y);
        painter.left = x;
        painter.top = y - top;
        painter.draw(c, state, theme, wifi, blue, pressed);
        if (wifi != w || blue != b) postInvalidateOnAnimation();
    }

    private static float ease(float from, float to) { return Math.abs(to - from) < .02f ? to : from + (to - from) * .28f; }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!open) return false;
        float px = e.getX() - x, py = e.getY() - y;
        int at = QuickPainter.at(px, py);
        if (at == QuickPainter.BLUETOOTH_SWITCH && !state.blueSwitch) at = QuickPainter.BLUETOOTH;
        alone();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (at == QuickPainter.NOTHING) {
                    close();
                    return true;
                }
                pressed = at;
                if (at == QuickPainter.SLIDER) slide(px);
                break;
            case MotionEvent.ACTION_MOVE:
                if (pressed == QuickPainter.SLIDER) slide(px);
                else if (at != pressed) pressed = QuickPainter.NOTHING;
                break;
            case MotionEvent.ACTION_UP:
                int what = pressed;
                pressed = QuickPainter.NOTHING;
                if (what == QuickPainter.WIFI_SWITCH) actions.wifi(!state.wifiOn);
                else if (what == QuickPainter.BLUETOOTH_SWITCH) actions.bluetooth(!state.blueOn);
                else if (what == QuickPainter.MUTE) actions.mute();
                else if (what == QuickPainter.WIFI || what == QuickPainter.BLUETOOTH) {
                    close();
                    actions.page(what == QuickPainter.BLUETOOTH);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                pressed = QuickPainter.NOTHING;
        }
        invalidate();
        return true;
    }

    private void slide(float px) { if (state.volumeMax > 0) actions.volume(Math.round(QuickPainter.part(px) * state.volumeMax)); }
}
