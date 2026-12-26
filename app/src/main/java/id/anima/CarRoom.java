package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How the car is doing: from each of its parts a line to what is known of it, just as from an open door. A sensor of a profile shows up here by itself when it
 * names its "spot". The car is the one that is always there; Stage brings it near and turns it, and this view only lies over it. So it goes with the edge to the
 * map, with a finger that turns the car, and with everything else that moves it.
 */
@SuppressLint("ViewConstructor")
final class CarRoom extends Room {
    /** What is looked at. */
    private static final int ALL = 0, TYRES = 1, ENGINE = 2, ENERGY = 3;
    private static final String[] MODE = {"Umum", "Ban", "Mesin", "Energi"};
    /** From where: degrees around the car, degrees up, and how near. */
    private static final float[][] VIEW = {{128, 30, 1.13f}, {90, 62, 1.02f}, {146, 27, .98f}, {52, 24, 1.05f}};

    /** The parts, what they are called, and where a line touches the car, metres: ahead, up, to the right. NEAR: at the side that is seen. */
    private static final float NEAR = 9;
    private static final Object[][] SPOT = {
            {"wheel_fl", "Ban kiri depan", 1.28f, .52f, -.93f}, {"wheel_fr", "Ban kanan depan", 1.28f, .52f, .93f}, {"wheel_rl", "Ban kiri belakang", -1.28f, .52f, -.93f}, {"wheel_rr", "Ban kanan belakang", -1.28f, .52f, .93f},
            {"engine", "Mesin", 1.5f, 1.05f, 0f}, {"battery", "Aki", 1.72f, .98f, -.45f}, {"gearbox", "Transmisi", .72f, .34f, NEAR}, {"tank", "BBM", -1.42f, .98f, NEAR}, {"pack", "Baterai", -.1f, .26f, NEAR},
            {"cabin", "Kabin", -.25f, 1.7f, 0f}, {"front", "Depan", 2.08f, .62f, 0f}, {"rear", "Belakang", -2.05f, .95f, 0f}};
    /** For the parts that stand open, in CarState's order. */
    private static final float[][] LID = {{.45f, 1.05f, -.95f}, {.45f, 1.05f, .95f}, {-.6f, 1.05f, -.95f}, {-.6f, 1.05f, .95f}, {-1.95f, 1.5f, 0}, {1.6f, 1.2f, 0}};
    private static final String[] LID_NAME = {"Pintu depan kiri", "Pintu depan kanan", "Pintu belakang kiri", "Pintu belakang kanan", "Bagasi", "Kap mesin"};
    /** The first of these that are known stand in the summary. */
    private static final List<String> FIRST = Arrays.asList("coolant", "oil_life", "oil_temp", "gearbox", "volts", "fuel", "battery", "range", "outside", "tyre_fl", "tyre_fr", "tyre_rl", "tyre_rr");
    private static final float LINE = 27, GAP = 24, FOOT = 82;

    /** One name with its line, and what stands below it. */
    private static final class Label {
        final String id;
        /** Where its line ends on the car, and where it stands: eased. */
        float px, py, x, y, wide, high, seen;
        boolean up, there, placed;
        String title;
        final List<Reading> rows = new ArrayList<>();
        /** Instead of readings, for a door. */
        String word;
        int warns;
        Label(String id) { this.id = id; }
    }

    private final Stage stage;
    private final Runnable done;
    private final CarScene.Frame f;
    private final float[] camera = new float[16], at = new float[2];
    private final Map<String, Label> labels = new HashMap<>();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int mode = ALL;
    private boolean settling;

    /** done: the user has seen enough. */
    CarRoom(Context c, Theme theme, Host host, Stage stage, Runnable done) {
        super(c, theme, host);
        this.stage = stage;
        this.done = done;
        f = stage.frame;
        look(ALL);
    }

    private static float near(float v, float to, float k, float end) { return Math.abs(to - v) < end ? to : v + (to - v) * k; }

    private void look(int to) {
        mode = to;
        stage.view(VIEW[to][0], VIEW[to][1], VIEW[to][2]);
        invalidate();
        host.wake();
    }

    /** All but its few buttons is the car itself, which the finger turns as always. */
    @Override boolean takes(float x, float y) { return stage.look == Stage.CONDITION && onSpot(x, y); }

    // ---- what is known

    /** Beside other views there is only room for what matters: healthy tyres have a page of their own. */
    private boolean small() { return f.across() < 600; }

    private Label label(String id) {
        Label l = labels.get(id);
        if (l == null) labels.put(id, l = new Label(id));
        return l;
    }

    private void gather(CarState s) {
        for (Label l : labels.values()) {
            l.there = false;
            l.rows.clear();
            l.warns = 0;
            l.word = null;
        }
        for (Reading r : Reading.all()) {
            String spot = r.spot();
            if (spot == null || !r.known(s) || spot.startsWith("wheel") && r.raw(s) <= 0) continue;
            int warns = r.warns(s);
            boolean wheel = spot.startsWith("wheel"), energy = spot.equals("tank") || spot.equals("pack");
            boolean wanted = warns > 0 || (mode == ALL ? FIRST.contains(r.id) && !(wheel && small()) : mode == TYRES ? wheel : mode == ENERGY ? energy : !wheel && !energy && !spot.equals("cabin"));
            if (!wanted) continue;
            Label l = label(spot);
            if (l.rows.size() >= (mode == ALL ? small() ? 1 : 2 : 6)) continue;
            l.there = true;
            l.rows.add(r);
            l.warns = Math.max(l.warns, warns);
        }
        for (Object[] o : SPOT) {
            Label l = labels.get((String) o[0]);
            if (l == null || !l.there) continue;
            l.title = Lang.t((String) o[1]);
            float side = Math.sin(Math.toRadians(f.yaw)) >= 0 ? 1 : -1, z = (Float) o[4];
            touch(l, (Float) o[2], (Float) o[3], z == NEAR ? .9f * side : z, z == NEAR || z * side > .8f);
        }
        for (int i = 0; i < CarState.PARTS; i++) {
            if (!s.open[i] && !labels.containsKey(LID_NAME[i])) continue;
            Label l = label(LID_NAME[i]);
            l.there = s.open[i];
            l.title = Lang.t(LID_NAME[i]);
            l.word = Lang.t("Terbuka");
            l.warns = 2;
            touch(l, LID[i][0], LID[i][1], LID[i][2], false);
        }
    }

    /** near: at the lower edge of the car as it is seen, so its name stands below. */
    private void touch(Label l, float x, float y, float z, boolean near) {
        float[] car = CarCamera.size;
        if (!CarCamera.project(f, camera, x * car[0], y * car[1], z * car[2], at)) return;
        l.px = at[0] - begins;
        l.py = at[1];
        l.up = !near;
    }

    // ---- the picture

    @Override protected void paint(Canvas c, float all, float down) {
        float show = Mat.smooth(Mat.clamp((stage.doing - .3f) / .7f, 0, 1));
        if (f.width == 0 || show == 0) return;
        float cut = stage.cutSide(), under = stage.cutAbove(), w = f.across() - cut, h = f.height - f.inset; // a card with a camera has its place there
        int layer = show < 1 ? c.saveLayerAlpha(null, Math.round(255 * show)) : c.save();
        begins = f.at() + (f.flip ? cut : 0);
        c.translate(begins, f.inset);
        from(begins, f.inset);
        CarState s = host.state();
        CarCamera.look(f, camera);
        gather(s);
        settling = false;
        List<Label> up = new ArrayList<>(), low = new ArrayList<>();
        for (Label l : labels.values()) {
            if (l.up && under > .1f) l.there = false;
            float to = l.there ? 1 : 0;
            if (l.seen != to) {
                l.seen = near(l.seen, to, .18f, .02f);
                settling = true;
            }
            if (l.seen == 0) l.placed = false;
            if (l.there) (l.up ? up : low).add(l);
        }
        boolean named = !small() && f.going < .5f && (f.tall || f.split > .9f); // with the car alone the map has that corner
        stand(up, w, named ? 66 : 16 + Math.max(40, 104 * f.going) * (1 - cut / f.width), true, h);
        stand(low, w, h - FOOT, false, h);
        for (Label l : labels.values()) if (l.seen > 0) lead(c, l);
        for (Label l : labels.values()) if (l.seen > 0) draw(c, s, l);
        if (named && under < 1) {
            type(23, true, Theme.alpha(theme.ink, 1 - under), Paint.Align.LEFT);
            c.drawText(fit(Vehicle.now.name == null ? Lang.t("Kondisi mobil") : Vehicle.now.name, w - 2 * PAD), PAD, 40, text);
        }
        foot(c, w, h);
        if (up.isEmpty() && low.isEmpty()) nothing(c, w, h);
        c.restoreToCount(layer);
        if (settling) postInvalidateOnAnimation();
    }

    /** Where the room for the names begins on the screen. */
    private float begins;
    private final float[] middle = new float[2];

    private void foot(Canvas c, float w, float h) {
        String[] words = new String[MODE.length];
        for (int i = 0; i < words.length; i++) words[i] = Lang.t(MODE[i]);
        float room = Math.min(520, w - 2 * PAD);
        CarCamera.project(f, camera, 0, .5f, 0, middle);
        float left = Mat.clamp(middle[0] - begins - room / 2, PAD, w - PAD - room); // below the car
        choice(c, left, h - 62, left + room - 54, h - 18, words, mode, this::look);
        button(c, left + room - 46, h - 62, left + room, h - 18, Icons.CLOSE, null, false, done);
    }

    private void nothing(Canvas c, float w, float h) {
        type(20, false, theme.second, Paint.Align.CENTER);
        c.drawText(fit(Lang.t(mode == TYRES ? "Mobil ini belum mengirim tekanan ban" : "Belum ada angka untuk bagian ini"), w - 2 * PAD), w / 2, h - 156, text);
        button(c, w / 2 - 120, h - 138, w / 2 + 120, h - 86, Icons.WAVE, Lang.t("Petakan sensor"), false, () -> host.settings(SettingsView.SENSORS));
    }

    /** Names side by side in the order of the places they point to, so that no two lines cross; two rows where one has no room for all. */
    private void stand(List<Label> all, float w, float edge, boolean up, float h) {
        if (all.isEmpty()) return;
        java.util.Collections.sort(all, (a, b) -> Float.compare(a.px, b.px));
        for (Label l : all) measure(l);
        int rows = 0;
        float most;
        do { // as few rows as have room for all
            most = 0;
            rows++;
            for (int row = 0; row < rows; row++) {
                float sum = -GAP;
                for (int i = row; i < all.size(); i += rows) sum += all.get(i).wide + GAP;
                most = Math.max(most, sum);
            }
        } while (most > w - 2 * PAD && rows < Math.min(4, all.size()));
        float first = 0;
        for (int row = 0; row < rows; row++) {
            List<Label> here = new ArrayList<>();
            for (int i = row; i < all.size(); i += rows) here.add(all.get(i));
            float high = 0, x = PAD;
            for (Label l : here) high = Math.max(high, l.high);
            float[] to = new float[here.size()];
            for (int i = 0; i < to.length; i++) {
                to[i] = Math.max(x, here.get(i).px);
                x = to[i] + here.get(i).wide + GAP;
            }
            x = w - PAD;
            for (int i = to.length - 1; i >= 0; i--) {
                to[i] = Math.max(PAD, Math.min(to[i], x - here.get(i).wide));
                x = to[i] - GAP;
            }
            for (int i = 0; i < to.length; i++) {
                Label l = here.get(i);
                float y = up ? edge + first : edge - first - l.high;
                if (!l.placed) {
                    l.x = to[i];
                    l.y = y;
                    l.placed = true;
                }
                settling |= Math.abs(l.x - to[i]) > .5f || Math.abs(l.y - y) > .5f;
                l.x = near(l.x, to[i], .25f, .5f);
                l.y = near(l.y, y, .25f, .5f);
            }
            first += high + 14;
        }
    }

    private void measure(Label l) {
        type(17, false, 0, Paint.Align.LEFT);
        l.wide = text.measureText(l.title);
        boolean many = l.rows.size() > 1;
        for (Reading r : l.rows) {
            type(25, true, 0, Paint.Align.LEFT);
            float a = text.measureText(String.valueOf(r.text(host.state())));
            type(16, false, 0, Paint.Align.LEFT);
            l.wide = Math.max(l.wide, a + (many ? 9 + text.measureText(r.brief()) : 0));
        }
        if (l.word != null) {
            type(25, true, 0, Paint.Align.LEFT);
            l.wide = Math.max(l.wide, text.measureText(l.word));
        }
        l.wide += 14;
        l.high = 18 + LINE * Math.max(1, l.rows.size()) + 4;
    }

    /** Its line: down along the name, then straight to its place on the car, behind the names of others. */
    private void lead(Canvas c, Label l) {
        float a = l.seen, x = l.x, end = l.up ? Math.max(l.py, l.y + l.high) : Math.min(l.py, l.y);
        int ink = l.warns == 2 ? theme.red : l.warns == 1 ? theme.amber : theme.night ? 0xffb9c0cc : 0xff4a4f58;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1.6f);
        line.setColor(Theme.alpha(ink, a * .85f));
        float bend = l.up ? Math.max(l.y + l.high + 4, end - Math.abs(l.px - x) * 1.1f) : Math.min(l.y - 4, end + Math.abs(l.px - x) * 1.1f);
        path.reset();
        path.moveTo(x, l.up ? l.y : l.y + l.high);
        path.lineTo(x, bend);
        path.lineTo(l.px, end);
        c.save();
        for (Label o : labels.values()) if (o != l && o.seen > .5f) c.clipRect(o.x - 7, o.y - 4, o.x + o.wide + 6, o.y + o.high + 2, android.graphics.Region.Op.DIFFERENCE);
        if (!theme.night) { // else a dark line would be lost on a dark car
            line.setStrokeWidth(4.6f);
            line.setColor(Theme.alpha(0xffffffff, a * .7f));
            c.drawPath(path, line);
            line.setStrokeWidth(1.6f);
            line.setColor(Theme.alpha(ink, a));
        }
        c.drawPath(path, line);
        c.restore();
        line.setStyle(Paint.Style.FILL);
        line.setColor(theme.night ? Theme.alpha(ink, a * .22f) : Theme.alpha(0xffffffff, a * .8f));
        c.drawCircle(l.px, end, theme.night ? 10 : 8, line);
        line.setColor(Theme.alpha(ink, a));
        c.drawCircle(l.px, end, 4.5f, line);
    }

    private void draw(Canvas c, CarState s, Label l) {
        float a = l.seen, x = l.x;
        type(17, false, Theme.alpha(theme.second, a), Paint.Align.LEFT);
        c.drawText(l.title, x + 14, l.y + 15, text);
        float y = l.y + 18 + LINE - 4;
        if (l.word != null) {
            type(25, true, Theme.alpha(theme.red, a), Paint.Align.LEFT);
            c.drawText(l.word, x + 14, y, text);
            return;
        }
        for (Reading r : l.rows) {
            int warns = r.warns(s);
            type(25, true, Theme.alpha(warns == 2 ? theme.red : warns == 1 ? theme.amber : theme.ink, a), Paint.Align.LEFT);
            String v = String.valueOf(r.text(s));
            c.drawText(v, x + 14, y, text);
            if (l.rows.size() > 1) {
                float past = text.measureText(v);
                type(16, false, Theme.alpha(theme.second, a), Paint.Align.LEFT);
                c.drawText(r.brief(), x + 23 + past, y - 1, text);
            }
            y += LINE;
        }
    }
}
