package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The launcher's own status bar, in the place of the head unit's, which stays hidden while this app is in front.
 * No ground and no boxes. Over the map the way to all apps, clock and date, and at the map's right edge weather and
 * connections; over the car its fuel, the lamps that are lit and where the lever stands.
 */
final class StatusPainter {
    /** One and a half times the unit's own bar: high enough for a finger. */
    static final int HEIGHT = 72;
    static final float MARGIN = Bar.MARGIN;
    static final int LAMPS = 5;
    /** How wide the outline is around what stands over the road. */
    static final float OUTLINE = 3.4f;
    private static final float PILL = 46, LAMP = 46, TEXT = 24, SPACE = 22, FUEL = Bar.FUEL, APPS = 28, LETTER = 34, DIGIT = 16;
    /** At least between the map's part and the car's. */
    private static final float AIR = Bar.AIR;
    /** How wide the pictures really are, without the empty border of their grid. */
    private static final float SKY = 26, PHONE = 15, CELL = 23, WIFI = 27, SOUND = 25;
    /** From the middle of a capital letter or digit to its foot, as a part of the size. */
    private static final float MIDDLE = .364f;
    private static final int[] LAMP_ICON = {Icons.LOW_BEAM, Icons.SMALL_LAMPS, Icons.HIGH_BEAM, Icons.FOG, Icons.BELT};

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Icons icons;
    /** Where volume, Bluetooth and networks stand, and whether a finger is on them. */
    private float from, to;
    boolean held, heldApps;
    /** How much room speed and turn take behind the row, see GuestPainter.drive. */
    private float told;
    /** Where the fuel stands. */
    float fuelAt;
    /** How clearly what stands over the road has its outline, and where the road begins; the map has a calm edge of its own. */
    float outline, road;
    final GuestPainter guests;
    /** Clock, date and connections stand in Android's own bar above this one. */
    static boolean below, away;

    StatusPainter(Icons icons) {
        this.icons = icons;
        guests = new GuestPainter(icons);
    }

    /** Where everything stands. */
    final Bar bar = new Bar();

    /** Between weather and connections at its left and the fuel at its right, as long as nothing stands beside the car. */
    static float center(int width) { return width * 2 / 3f; }

    /** How clearly each letter of the lever stands out, and whether all has been put in place once. */
    private final float[] letter = new float[11];
    /** What the lever can say, and from one letter to the next. */
    private String lever = "PRND";
    private float pitch = LETTER;
    /** The same for the number of the gear, which stands behind the D. */
    private final float[] digit = new float[11];
    private boolean ready;

    /** Whatever comes or goes does so softly: one step of dt seconds, less than 0: at once. True as long as something moves. */
    boolean step(float dt, CarState s, char gear) {
        if (!ready) dt = -1;
        ready = true;
        float k = dt < 0 ? 1 : 1 - (float) Math.exp(-dt * 11);
        Vehicle car = Vehicle.now;
        lever = car.manual ? "RN" + "123456789".substring(0, car.steps) : "PRND";
        pitch = car.manual ? 27 : LETTER;
        boolean moving = guests.step(k, s.driving);
        for (int i = 0; i < lever.length(); i++) moving |= letter[i] != (letter[i] = near(letter[i], lever.charAt(i) == gear ? 1 : 0, k));
        for (int i = 1; i < digit.length; i++) moving |= digit[i] != (digit[i] = near(digit[i], gear == 'D' && s.shift == i ? 1 : 0, k));
        return moving | bar.step(k);
    }

    /** Tells the bar how wide everything is, before each step. */
    void measure(CarState s, int width, float[] lamp, String clock, String date) {
        bar.width = width;
        type(TEXT, Theme.medium, 0, Paint.Align.LEFT);
        bar.clock = MARGIN + APPS + SPACE + (below ? 0 : text.measureText(clock) + SPACE - 4);
        bar.links = below ? 0 : links(s);
        bar.weather = below ? 0 : weather(s);
        type(TEXT, Theme.regular, 0, Paint.Align.LEFT);
        bar.date = below ? 0 : text.measureText(date) + SPACE;
        bar.row = guests.wide() + SPACE / 2 + told;
        bar.calm = guests.tabs.isEmpty();
        float lit = 0;
        if (Switch.on(Switch.LAMPS)) for (float l : lamp) lit += l * LAMP;
        bar.last = width - MARGIN - levers() - lit;
    }

    /** How wide the lever is. In D there is always room for a number, so its coming and going moves nothing. */
    private float levers() { return Switch.on(Switch.GEAR) ? lever.length() * pitch + 14 + number() : 0; }
    private float number() { return Vehicle.now.manual || !Switch.on(Switch.GEAR) ? 0 : letter[lever.length() - 1] * DIGIT; }

    static float near(float v, float to, float k) { return Math.abs(to - v) < .004f ? to : v + (to - v) * k; }

    /** Whether a touch in the bar means the icons that open the card for Wi-Fi, Bluetooth and volume. */
    boolean on(float x) { return to > from && x > from - 18 && x < to + 18; }

    /** Whether a touch in the bar means the sign for all apps. */
    static boolean apps(float x) { return x < MARGIN + APPS + SPACE / 2; }

    float middle() { return (from + to) / 2; }

    /** Whether lamp i is lit. The small lamps burn with the headlight too: then both are shown, as in the instrument cluster. */
    static boolean lit(CarState s, int i) {
        return i == 0 ? s.headlight : i == 1 ? s.smallLamps : i == 2 ? s.highBeam : i == 3 ? s.fog : s.belt && s.driving;
    }

    /**
     * Draws from the bar's lower edge upwards, where all other drawing has its zero.
     * gear: its letter; geared and lamp[i]: eased visibility.
     */
    void draw(Canvas c, CarState s, Theme t, int width, char gear, float geared, float[] lamp, String clock, String date) {
        if (!ready) {
            measure(s, width, lamp, clock, date);
            step(-1, s, gear);
        }
        if (away) return;
        if (outline > 0 && road < width) {
            c.save();
            c.clipRect(road, -HEIGHT, width, HEIGHT);
            icons.outline(Theme.alpha(t.outline, outline), OUTLINE);
            all(c, s, t, width, gear, geared, lamp, clock, date);
            icons.outline(0, 0);
            c.restore();
        }
        all(c, s, t, width, gear, geared, lamp, clock, date);
    }

    private void all(Canvas c, CarState s, Theme t, int width, char gear, float geared, float[] lamp, String clock, String date) {
        float y = -HEIGHT / 2f, x = MARGIN, levers = levers(), number = number();
        boolean shown = Switch.on(Switch.GEAR), lamps = Switch.on(Switch.LAMPS), tank = Switch.on(Switch.FUEL) && !Float.isNaN(Vehicle.now.electric() ? s.battery : s.fuel);
        if (heldApps) press(c, t, x - 10, x + APPS + 10, y);
        icons.draw(c, Icons.APPS, x + APPS / 2, y, APPS + 4, t.ink);
        x += APPS + SPACE;
        type(TEXT, Theme.medium, t.ink, Paint.Align.LEFT);
        if (!below) {
            Flip.text(c, clock, x, y + TEXT * MIDDLE, text);
            x += text.measureText(clock) + SPACE - 4;
        }
        if (bar.dated > .5f) { // the row beside it covers and uncovers it
            c.save();
            c.clipRect(x - 4, y - HEIGHT, bar.row() - SPACE * .6f, y + HEIGHT);
            type(TEXT, Theme.regular, Theme.alpha(t.second, Mat.clamp(bar.dated * 2 - 1, 0, 1)), Paint.Align.LEFT);
            Flip.text(c, date, x, y + TEXT * MIDDLE, text);
            c.restore();
        }
        x = guests.row(c, t, bar.row(), y) + SPACE / 2;
        told = guests.drive(c, s, t, x, y) - x;
        x += told;
        around(c, s, t, x, y);
        fuelAt = bar.car(x);
        x = fuelAt;

        if (tank && bar.tank > .67f) x += tank(c, s, t, x, y, bar.tank * 3 - 2) + AIR;
        guests.turn(c, t, x, y, guests.hidden * (1 - guests.over)); // the card with the turn lies behind the app

        if (shown) lever(c, t, width, y, levers, number, gear, geared);

        // Before the lever: the place below it belongs to the speed.
        x = width - MARGIN + 4 - levers;
        if (lamps) for (int i = LAMPS - 1; i >= 0; i--) { // from the right to the left, they make room for one another
            if (lamp[i] > 0) icons.draw(c, LAMP_ICON[i], x - lamp[i] * LAMP / 2, y, 36 * Mat.lerp(.7f, 1, lamp[i]),
                    Theme.alpha(i == 2 ? t.blue : i == 4 ? t.red : t.green, lamp[i]));
            x -= lamp[i] * LAMP;
        }
    }

    /** What is in the tank or the battery; returns how wide it is. */
    private float tank(Canvas c, CarState s, Theme t, float x, float y, float a) {
        boolean electric = Vehicle.now.electric();
        int ink = Theme.alpha(Reading.low(s) == 2 ? t.red : t.ink, a);
        type(TEXT, Theme.medium, ink, Paint.Align.LEFT);
        String fuel = electric ? (Float.isNaN(s.battery) ? "–" : String.valueOf(Math.round(s.battery))) + "%" : (Float.isNaN(s.fuel) ? "–" : Units.volumeOf(s.fuel)) + " " + Units.volumeName(false);
        float wide = 35 + text.measureText(fuel);
        int block = Flip.back(c, x, x + wide); // sign and number read the same way on either side
        boolean over = Flip.on;
        Flip.on = false;
        icons.draw(c, electric ? Icons.BOLT : Icons.FUEL, x + 13, y, 29, ink);
        type(TEXT, Theme.medium, ink, Paint.Align.LEFT);
        c.drawText(fuel, x + 35, y + TEXT * MIDDLE, text);
        c.restoreToCount(block);
        Flip.on = over;
        return wide;
    }

    private void lever(Canvas c, Theme t, int width, float y, float levers, float number, char gear, float geared) {
        int save = Flip.back(c, width - MARGIN - levers, width - MARGIN); // reads from the left to the right on either side
        boolean turned = Flip.on;
        Flip.on = false;
        for (int i = 0; i < lever.length(); i++) {
            float on = letter[i] * geared;
            type(TEXT, Theme.medium, HudPainter.mix(HudPainter.mix(t.faint, t.second, outline), t.ink, on), Paint.Align.CENTER);
            c.drawText(lever.substring(i, i + 1), width - MARGIN - 8 - number - (lever.length() - 1 - i) * pitch, y + TEXT * MIDDLE, text);
        }
        for (int i = 1; i < digit.length; i++) if (digit[i] > 0) {
            type(TEXT, Theme.medium, Theme.alpha(t.ink, digit[i] * geared), Paint.Align.CENTER);
            c.drawText(String.valueOf(i), width - MARGIN - DIGIT / 2 + 1, y + TEXT * MIDDLE, text);
        }
        c.restoreToCount(save);
        Flip.on = turned;
    }

    private String warm(CarState s) { // the car's own thermometer knows the place better
        return !Float.isNaN(s.outside) ? Units.heat(s.outside) + Units.heatName() : !Float.isNaN(s.temperature) ? Units.heat(s.temperature) + Units.heatName() : null;
    }

    private static float links(CarState s) { return SOUND + SPACE + PHONE + SPACE + (s.cell >= 0 ? CELL + SPACE : 0) + WIFI; }

    /** How wide the weather is. */
    private float weather(CarState s) {
        String warm = Switch.on(Switch.WEATHER) ? warm(s) : null;
        text.setTextSize(TEXT);
        text.setTypeface(Theme.medium);
        return warm == null ? 0 : (Float.isNaN(s.temperature) ? 0 : SKY + 8) + text.measureText(warm) + SPACE;
    }

    /** Weather and connections, behind the row that ends at. */
    private void around(Canvas c, CarState s, Theme t, float at, float y) {
        float x = bar.group(at);
        from = to = 0;
        if (below || bar.net < .67f) return;
        float end = bar.groupEnd(at), links = links(s);
        int block = Flip.back(c, x, end); // the usual order on either side
        boolean over = Flip.on;
        Flip.on = false;
        group(c, s, t, x, y);
        Flip.on = over;
        c.restoreToCount(block);
        from = over ? x : end - links;
        to = from + links;
    }

    private void group(Canvas c, CarState s, Theme t, float x, float y) {
        type(TEXT, Theme.medium, t.ink, Paint.Align.LEFT);
        boolean sky = !Float.isNaN(s.temperature);
        String warm = Switch.on(Switch.WEATHER) ? warm(s) : null;
        if (warm != null && bar.sky > .67f) {
            float from = x;
            int save = faded(c, bar.sky);
            if (sky) {
                icons.weather(c, s.weather, s.daylight, x + SKY / 2, y - 1, 32, t);
                x += SKY + 8;
            }
            c.drawText(warm, x, y + TEXT * MIDDLE, text);
            c.restoreToCount(save);
            x = from + weather(s) * bar.sky;
        }
        int save = faded(c, bar.net);
        if (held) press(c, t, x - 12, x + links(s) + 12, y);
        icons.volume(c, s.volume < 0 ? 1 : s.volume / (float) Math.max(1, s.volumeMax), x + SOUND / 2, y, 31, t.ink);
        x += SOUND + SPACE;
        icons.bluetooth(c, s.phone ? 1 : s.blueOn ? 0 : -1, x + PHONE / 2, y, 28, t.ink, t.faint);
        x += PHONE + SPACE;
        if (s.cell >= 0) {
            icons.cell(c, s.cell, x + CELL / 2, y, 31, t.ink, t.faint);
            x += CELL + SPACE;
        }
        icons.wifi(c, s.wifi, x + WIFI / 2, y, 30, t.ink, t.faint);
        c.restoreToCount(save);
    }

    /** What leaves for want of room is gone before the others stand in its place. */
    @SuppressWarnings("deprecation")
    private static int faded(Canvas c, float a) {
        return a == 1 ? c.save() : c.saveLayerAlpha(null, Math.round(255 * Mat.clamp(a * 3 - 2, 0, 1)), Canvas.ALL_SAVE_FLAG);
    }

    private void press(Canvas c, Theme t, float left, float right, float y) {
        if (icons.outlines()) return;
        r.set(left, y - PILL / 2, right, y + PILL / 2);
        fill.setColor(Theme.alpha(t.ink, .13f));
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
    }

    private void type(float size, android.graphics.Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        icons.ink(text, size, color);
        text.setTextAlign(align);
    }
}
