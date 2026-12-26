package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.AnimationUtils;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;

/** The navigation cards on the screen, with the text field for the car's keyboard. */
@SuppressLint("ViewConstructor")
final class NavView extends FrameLayout {
    interface Actions {
        void openMaps(NavState.Place to);
        void showRoute();
        void wake();
    }

    private final Navigator nav;
    private final Stage stage;
    private final Actions actions;
    private final NavPainter painter = new NavPainter(new Icons());
    private final NavMorph cards = new NavMorph(painter);
    /** When the last position came and when the picture was drawn, and the turn it showed. */
    private long placedAt, drawnAt;
    private float placedFar, pace;
    private Route.Step shown;
    private final EditText field;
    private Theme theme;
    private int pressed, mode = NavState.IDLE;
    private Shortcut kind;
    /** The list of further turns is open. */
    private boolean turns;
    /** How large the cards are drawn: smaller where the map is narrower than they are. */
    private float scale = 1;
    /** Holding home or work sets it anew. */
    private final Runnable held = () -> {
        Shortcut s = Shortcut.shown().get(pressed - NavPainter.TILE);
        pressed = NavPainter.NOTHING;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        NavView.this.nav.set(s);
    };

    NavView(Context c, Navigator nav, Stage stage, Theme theme, Glass glass, Actions actions) {
        super(c);
        this.nav = nav;
        this.stage = stage;
        this.actions = actions;
        setWillNotDraw(false);
        painter.glass = glass;
        field = new EditText(c);
        field.setBackground(null);
        field.setPadding(0, 0, 0, 0);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24);
        field.setTypeface(Theme.regular);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setVisibility(GONE);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { if (mode == NavState.SEARCH) NavView.this.nav.type(s.toString()); }
        });
        field.setOnEditorActionListener((v, id, e) -> {
            keyboard(false);
            return true;
        });
        addView(field);
        setTheme(theme);
    }

    void setTheme(Theme t) {
        theme = t;
        field.setTextColor(t.ink);
        field.setHintTextColor(t.second);
        cards.changed();
        invalidate();
    }

    void setInset(int px) {
        LayoutParams p = new LayoutParams((int) NavPainter.WIDE - 76 - 24, (int) NavPainter.FIELD_HEIGHT);
        p.leftMargin = (int) NavPainter.LEFT + 76;
        p.topMargin = px + (int) NavPainter.TOP;
        field.setLayoutParams(p);
    }

    /** The map has become wider or narrower. This view reaches further down than the screen, as far as the smallest cards need it. */
    void fit() {
        CarScene.Frame f = stage.frame;
        lay(f);
        float s = getScaleX(), l = f.flip ? f.width - f.seen[1] : f.seen[0], r = f.flip ? f.width - f.seen[0] : f.seen[1];
        cut.set((int) Math.floor((l - painter.pushed) / s), 0, (int) Math.ceil((r - painter.pushed) / s), Math.max(1, getHeight()));
        if (f.seen[1] - f.seen[0] < 1) cut.set(-2, -2, -1, -1); // nothing: an empty clip would count as none
        if (f.seen[0] <= 0 && f.seen[1] >= f.width) setClipBounds(null);
        else if (!cut.equals(getClipBounds())) setClipBounds(cut);
    }

    private final android.graphics.Rect cut = new android.graphics.Rect();

    private void lay(CarScene.Frame f) {
        float to = Mat.lerp(1, Mat.clamp((f.mapWide - NavPainter.LEFT / 2) / (NavPainter.LEFT + NavPainter.WIDE), .5f, 1), NavMorph.way(f.mapped));
        float large = Mat.smooth(Mat.clamp((f.mapWide - 600) / 700f, 0, 1));
        if (large != JunctionPainter.large) {
            JunctionPainter.large = large;
            cards.changed();
            invalidate();
        }
        float at = f.flip ? f.width - f.mapAt() - (2 * NavPainter.LEFT + NavPainter.WIDE) * to : f.mapAt();
        if (painter.pushed != at) {
            setTranslationX(painter.pushed = at);
            invalidate();
        }
        if (to == scale) return;
        scale = painter.scale = to;
        setPivotX(0);
        setPivotY(f.bar);
        setScaleX(scale);
        setScaleY(scale);
        cards.changed(); // what fits beside one another may be another thing now
        invalidate();
    }

    /** The state has changed. */
    void changed() {
        int now = nav.state.mode;
        if (now != mode || nav.state.kind != kind) {
            mode = now;
            kind = nav.state.kind;
            turns = false;
            boolean typing = now == NavState.SEARCH && !nav.state.nearby();
            if (typing) field.setText("");
            field.setHint(nav.state.setting() ? Lang.f("Cari alamat %s", Lang.t(kind.label).toLowerCase(Lang.locale())) : Lang.t("Cari tempat atau alamat"));
            field.setVisibility(typing ? VISIBLE : GONE);
            keyboard(typing);
        }
        cards.changed();
        invalidate();
    }

    private void keyboard(boolean on) {
        InputMethodManager m = getContext().getSystemService(InputMethodManager.class);
        if (on) {
            field.requestFocus();
            field.post(() -> m.showSoftInput(field, 0));
        } else {
            m.hideSoftInputFromWindow(getWindowToken(), 0);
            field.clearFocus();
        }
    }

    /** Moves the car on in the picture of the turn between two positions. True as long as it moves. */
    private boolean approach(long now) {
        NavState s = nav.state;
        if (s.junction == null) {
            shown = null;
            return false;
        }
        if (s.toTurn != placedFar) {
            placedFar = s.toTurn;
            placedAt = now;
        }
        boolean rolling = s.speed > .5f && now - placedAt < 1500;
        float want = Math.max(0, s.toTurn - s.speed * Math.min(1500, now - placedAt) / 1000f), dt = Math.min(100, now - drawnAt) / 1000f;
        if (shown != s.at || now - drawnAt > 1000) {
            painter.far = want;
            pace = s.speed;
        } else {
            // It drives on at the car's own speed, and what a new position says otherwise is made up for little by little:
            // so neither the place nor the speed ever jumps, and it does not roll backwards.
            pace += ((rolling ? s.speed : 0) - pace) * (1 - (float) Math.exp(-dt / .4f));
            float next = painter.far - pace * dt;
            next += (want - next) * (1 - (float) Math.exp(-dt / .7f));
            painter.far = Math.max(0, rolling && want - next < 40 ? Math.min(painter.far, next) : next);
        }
        shown = s.at;
        drawnAt = now;
        return stage.split > .5f && NavPainter.picture(s, false, turns) > 0 && (rolling || pace > .2f || Math.abs(want - painter.far) > .1f);
    }

    @Override protected void onDraw(Canvas c) {
        ends();
        if (painter.glass != null) painter.glass.begin(this);
        boolean approaching = approach(AnimationUtils.currentAnimationTimeMillis());
        c.save(); // the text field is drawn after this, at its own place
        c.translate(0, stage.frame.bar);
        boolean moving = cards.draw(c, nav.state, theme, stage.split, turns, pressed, AnimationUtils.currentAnimationTimeMillis());
        c.restore();
        if (field.getVisibility() == VISIBLE) {
            field.setTranslationY(cards.top - NavPainter.TOP);
            field.setAlpha(cards.clear);
        }
        if (moving || approaching) postInvalidateOnAnimation();
    }

    /** How far down the cards may reach: to the foot of the row of cards beside them; on an upright screen to that of the map, or on the first layout to the row itself. */
    private void ends() {
        CarScene.Frame f = stage.frame;
        float low = f.height - f.bar - CardPainter.UNDER;
        NavPainter.foot = f.tall ? low - CardPainter.HEIGHT - CardPainter.GAP : low;
        NavPainter.bottom = (f.tall ? Math.max(f.deep, stage.rest()) - CardPainter.UNDER : low) / scale;
    }

    /** Whether the map is seen at this place of the screen. */
    private boolean onMap(float x) {
        CarScene.Frame f = stage.frame;
        if (f.flip) x = f.width - x;
        return x >= f.mapFrom && x < f.map && x >= f.seen[0] && x < f.seen[1];
    }

    private int at(MotionEvent e) {
        boolean home = stage.split < .5f;
        if (home ? stage.split > .15f : stage.split < .8f) return NavPainter.NOTHING;
        ends();
        float x = e.getX() * scale + painter.pushed, real = stage.frame.flip ? stage.frame.width - x : x;
        if (real < stage.frame.seen[0] || real > stage.frame.seen[1]) return NavPainter.NOTHING;
        return NavPainter.at(nav.state, home, turns, e.getX(), e.getY() - stage.frame.bar);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        int at = at(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (at == NavPainter.NOTHING) {
                    if (mode != NavState.SEARCH || nav.state.nearby() || !onMap(e.getX() * scale + painter.pushed) || e.getY() < stage.frame.bar) return false;
                    nav.close(); // a touch beside the list ends the search
                    return true;
                }
                pressed = at;
                if (at >= NavPainter.TILE && at < NavPainter.google() && Shortcut.shown().get(at - NavPainter.TILE).own()) postDelayed(held, ViewConfiguration.getLongPressTimeout() + 200);
                break;
            case MotionEvent.ACTION_MOVE:
                if (at == pressed) return true;
                removeCallbacks(held);
                pressed = NavPainter.NOTHING;
                break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                removeCallbacks(held);
                int what = pressed;
                pressed = NavPainter.NOTHING;
                if (at == what && e.getActionMasked() == MotionEvent.ACTION_UP) tap(what);
                break;
        }
        invalidate();
        return true;
    }

    private void tap(int what) {
        if (what == NavPainter.google()) {
            actions.openMaps(null);
            return;
        }
        if (what >= NavPainter.TILE) {
            nav.shortcut(Shortcut.shown().get(what - NavPainter.TILE));
            return;
        }
        if (what >= NavPainter.RESULT) {
            nav.pick(what - NavPainter.RESULT);
            return;
        }
        switch (what) {
            case NavPainter.FIELD:
                nav.open();
                break;
            case NavPainter.CLOSE: case NavPainter.STOP: nav.close(); break;
            case NavPainter.START: nav.start(); break;
            case NavPainter.TOLL: nav.toggleToll(); break;
            case NavPainter.MUTE: nav.mute(); break;
            case NavPainter.PICTURE: nav.hidePicture(); break;
            case NavPainter.TURNS: turns = !turns; break;
            case NavPainter.WHOLE: actions.showRoute(); break;
            case NavPainter.OTHER_APP: actions.openMaps(nav.state.goal); break;
        }
    }
}