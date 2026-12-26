package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * A bar along the lower edge, if the user wants one: the car, the map, the apps they use most, volume and what the air conditioning says. It has no ground of
 * its own, see Foot.
 */
@SuppressLint("ViewConstructor")
final class Dock extends View {
    interface Actions {
        /** One of Act's. */
        void act(String what);
        void open(AppsView.App a);
        /** All apps, to find the ones that are in the bar. */
        List<AppsView.App> all();
    }

    static final int HEIGHT = 88;
    static final String VOLUME = Act.VOLUME, CLIMATE = Act.CLIMATE, APP = Act.APP;
    static final String USUAL = "home,climate,map,apps,player,condition,volume,settings";
    static final int MOST = 12;

    static List<String> items = new ArrayList<>();

    private final CarState state;
    private final Actions actions;
    private Theme theme;
    private final Icons icons = new Icons();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();
    /** The right end of each part, and what a touch on it does: the item's number, and for the volume louder or softer. */
    private final List<float[]> parts = new ArrayList<>();
    private int pressed = -1;
    /** Pixels for one unit. */
    float scale = 1;

    Dock(Context c, CarState state, Theme theme, Actions actions) {
        super(c);
        this.state = state;
        this.theme = theme;
        this.actions = actions;
    }

    static List<String> read(String s) {
        List<String> all = new ArrayList<>();
        for (String i : (s == null ? USUAL : s).split(",")) if (!i.isEmpty() && !all.contains(i) && all.size() < MOST) all.add(i);
        return all;
    }

    void setTheme(Theme t) {
        theme = t;
        invalidate();
    }

    private AppsView.App app(String item) {
        for (AppsView.App a : actions.all()) if (item.equals(APP + a.key())) return a;
        return null;
    }

    private static float wide(String item) { return item.equals(VOLUME) ? 208 : item.equals(CLIMATE) ? 190 : 96; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth() / scale, mid = HEIGHT / 2f, all = 0;
        c.scale(scale, scale);
        parts.clear();
        for (String i : items) all += wide(i);
        float k = Math.min(1, (w - 16) / Math.max(1, all)), extra = Math.min(34, Math.max(0, (w - 60 - all) / Math.max(1, items.size()))), x = (w - all * k - extra * items.size()) / 2;
        for (int i = 0; i < items.size(); i++) {
            String item = items.get(i);
            float wide = wide(item) * k + extra, cx = x + wide / 2;
            if (item.equals(VOLUME)) {
                part(c, i, -1, x, x + wide / 3, mid);
                part(c, i, 0, x + wide / 3, x + wide * 2 / 3, mid);
                part(c, i, 1, x + wide * 2 / 3, x + wide, mid);
                icons.draw(c, Icons.MINUS, x + wide / 6, mid, 27, theme.second);
                icons.volume(c, state.volume < 0 ? 1 : state.volume / (float) Math.max(1, state.volumeMax), cx, state.volume < 0 ? mid : mid - 8, 34, theme.ink);
                if (state.volume >= 0) {
                    type(16, theme.second);
                    c.drawText(String.valueOf(state.volume), cx, mid + 30, text);
                }
                icons.draw(c, Icons.PLUS, x + wide * 5 / 6, mid, 27, theme.second);
            } else if (item.equals(CLIMATE)) {
                part(c, i, 0, x, x + wide, mid);
                String l = Reading.of("ac_left").text(state), rr = Reading.of("ac_right").text(state);
                if (l == null) l = Reading.of("cabin_temp").text(state);
                type(27, l == null ? theme.second : theme.ink);
                if (l == null) {
                    icons.draw(c, Icons.FAN, cx, mid, 34, theme.ink);
                } else if (rr == null || rr.equals(l)) c.drawText(l, cx, mid + 10, text);
                else {
                    c.drawText(l, x + wide * .28f, mid + 10, text);
                    c.drawText(rr, x + wide * .72f, mid + 10, text);
                }
            } else {
                part(c, i, 0, x, x + wide, mid);
                AppsView.App a = item.startsWith(APP) ? app(item) : null;
                if (a != null && a.icon != null) {
                    src.set(0, 0, a.icon.getWidth(), a.icon.getHeight());
                    r.set(cx - 36, mid - 24, cx + 36, mid + 24);
                    c.drawBitmap(a.icon, src, r, image);
                } else if (!item.startsWith(APP)) icons.draw(c, Act.icon(item, state), cx, mid, 36, theme.ink);
            }
            x += wide;
        }
    }

    private void part(Canvas c, int item, int by, float l, float right, float mid) {
        if (pressed == parts.size()) {
            r.set(l + 4, mid - 34, right - 4, mid + 34);
            fill.setColor(Theme.alpha(theme.ink, .12f));
            c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
        }
        parts.add(new float[]{l, right, item, by});
    }

    private void type(float size, int color) {
        text.setTextSize(size);
        text.setTypeface(Theme.medium);
        text.setColor(color);
        text.setTextAlign(Paint.Align.CENTER);
    }

    private int at(float x) {
        for (int i = 0; i < parts.size(); i++) if (x >= parts.get(i)[0] && x < parts.get(i)[1]) return i;
        return -1;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        int at = e.getY() < 0 ? -1 : at(e.getX() / scale);
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) pressed = at;
        else if (pressed != at) pressed = -1;
        if (e.getActionMasked() == MotionEvent.ACTION_UP && pressed >= 0) {
            float[] p = parts.get(pressed);
            if ((int) p[2] < items.size()) act(items.get((int) p[2]), (int) p[3]);
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) pressed = -1;
        invalidate();
        return true;
    }

    private void act(String item, int by) {
        if (item.equals(VOLUME)) actions.act(by == 0 ? Act.MUTE : by > 0 ? Act.LOUDER : Act.SOFTER);
        else if (!item.startsWith(APP)) actions.act(item);
        else {
            AppsView.App a = app(item);
            if (a != null) actions.open(a);
        }
    }
}
