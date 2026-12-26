package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** The small card under the status bar's icons: Wi-Fi, Bluetooth and the volume. Drawn from its own upper left corner. */
final class QuickPainter {
    static final int WIDE = 440, HIGH = 252;
    static final int NOTHING = -1, WIFI = 0, WIFI_SWITCH = 1, BLUETOOTH = 2, BLUETOOTH_SWITCH = 3, MUTE = 4, SLIDER = 5;
    private static final float PAD = 8, ROW = 78, DOT = 16, SWITCH = 60, KNOB = 17;
    private static final float BAR_LEFT = 76, BAR_RIGHT = WIDE - 20, BAR_HIGH = 46;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Icons icons;
    /** The map behind it, or null, and where it lies on the screen below the status bar. */
    Glass glass;
    float left, top;

    QuickPainter(Icons icons) { this.icons = icons; }

    static int at(float x, float y) {
        if (x < 0 || y < 0 || x > WIDE || y > HIGH) return NOTHING;
        int row = (int) ((y - PAD) / ROW);
        boolean end = x > WIDE - 24 - SWITCH - 20;
        if (row <= 0) return end ? WIFI_SWITCH : WIFI;
        if (row == 1) return end ? BLUETOOTH_SWITCH : BLUETOOTH;
        return x < BAR_LEFT - 8 ? MUTE : SLIDER;
    }

    /** What the finger points at on the slider, 0 to 1. */
    static float part(float x) { return Mat.clamp((x - BAR_LEFT - BAR_HIGH / 2) / (BAR_RIGHT - BAR_LEFT - BAR_HIGH), 0, 1); }

    /** wifi and blue: eased places of the two switches. pressed: what lies under the finger. */
    void draw(Canvas c, CarState s, Theme t, float wifi, float blue, int pressed) {
        r.set(0, 0, WIDE, HIGH);
        fill.setColor(t.card);
        if (glass != null) glass.plate(c, r, t, 1, left, top, 1, 1);
        else c.drawRoundRect(r, Theme.ROUND, Theme.ROUND, fill);
        Glass.rim(c, r, t, 1);
        row(c, t, 0, "Wi-Fi", !s.wifiOn ? Lang.t("Mati") : s.network != null ? s.network : Lang.t("Tidak tersambung"), wifi, pressed == WIFI, true);
        icons.wifi(c, s.wifiOn ? 3 : -1, 24 + DOT, PAD + ROW / 2, 32, mix(t.second, t.ink, wifi), t.faint);
        row(c, t, 1, "Bluetooth", !s.blueOn ? Lang.t("Mati") : s.phoneName != null ? s.phoneName : Lang.t(s.phone ? "Tersambung" : "Tidak tersambung"), blue, pressed == BLUETOOTH, s.blueSwitch);
        icons.bluetooth(c, s.blueOn ? 1 : -1, 24 + DOT, PAD + ROW * 1.5f, 30, mix(t.second, t.ink, blue), t.second);

        float y = PAD + ROW * 2.5f, part = s.volumeMax > 0 && s.volume >= 0 ? s.volume / (float) s.volumeMax : 0;
        if (pressed == MUTE) {
            fill.setColor(t.line);
            r.set(PAD, y - BAR_HIGH / 2, BAR_LEFT - 8, y + BAR_HIGH / 2);
            c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        }
        icons.volume(c, part, 24 + DOT, y, 32, t.ink);
        fill.setColor(t.line);
        r.set(BAR_LEFT, y - BAR_HIGH / 2, BAR_RIGHT, y + BAR_HIGH / 2);
        c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        float end = Mat.lerp(BAR_LEFT + BAR_HIGH, BAR_RIGHT, part);
        if (part > 0) {
            fill.setColor(t.blue);
            r.set(BAR_LEFT, y - BAR_HIGH / 2, end, y + BAR_HIGH / 2);
            c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        }
        type(20, Theme.medium, part > .16f ? 0xffffffff : t.ink, Paint.Align.CENTER);
        if (s.volume >= 0) c.drawText(String.valueOf(s.volume), part > .16f ? end - BAR_HIGH / 2 : part > 0 ? end + 18 : BAR_LEFT + 26, y + 7.3f, text);
    }

    private void row(Canvas c, Theme t, int i, String name, String what, float on, boolean pressed, boolean knob) {
        float top = PAD + i * ROW, y = top + ROW / 2, x = knob ? WIDE - 24 - SWITCH : WIDE - 6;
        if (pressed) {
            fill.setColor(t.line);
            r.set(PAD, top + 2, x - 14, top + ROW - 2);
            c.drawRoundRect(r, Theme.INNER, Theme.INNER, fill);
        }
        type(22, Theme.medium, t.ink, Paint.Align.LEFT);
        c.drawText(name, BAR_LEFT + 4, y - 5, text);
        type(18, Theme.regular, t.second, Paint.Align.LEFT);
        c.drawText(cut(what, x - 46 - BAR_LEFT), BAR_LEFT + 4, y + 20, text);
        // The row itself leads on to the car's page with networks and phones.
        fill.setColor(t.faint);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(2.2f);
        fill.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - 32, y - 7, x - 25, y, fill);
        c.drawLine(x - 25, y, x - 32, y + 7, fill);
        fill.setStyle(Paint.Style.FILL);
        if (!knob) return;
        fill.setColor(mix(Theme.alpha(t.ink, .18f), t.blue, on));
        r.set(x, y - KNOB, x + SWITCH, y + KNOB);
        c.drawRoundRect(r, KNOB, KNOB, fill);
        fill.setColor(0xffffffff);
        c.drawCircle(Mat.lerp(x + KNOB, x + SWITCH - KNOB, on), y, KNOB - 4, fill);
    }

    private String cut(String s, float room) {
        if (text.measureText(s) <= room) return s;
        int n = s.length();
        while (n > 1 && text.measureText(s.substring(0, n) + "…") > room) n--;
        return s.substring(0, n).trim() + "…";
    }

    private static int mix(int a, int b, float k) {
        int out = 0;
        for (int i = 0; i < 32; i += 8) out |= Math.round(Mat.lerp(a >>> i & 255, b >>> i & 255, k)) << i;
        return out;
    }

    private void type(float size, android.graphics.Typeface face, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setTypeface(face);
        text.setColor(color);
        text.setTextAlign(align);
    }
}
