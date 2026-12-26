package id.anima;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Line icons on a 24 x 24 grid, one stroke weight, drawn as vectors so they stay sharp. */
final class Icons {
    static final int LOW_BEAM = 0, HIGH_BEAM = 1, FOG = 2, BELT = 3, PREVIOUS = 4, PLAY = 5, PAUSE = 6, NEXT = 7,
            LOCATE = 8, MAPS = 9, CAR = 10, NOTE = 11, CLOCK = 12, BOLT = 13, SEARCH = 14, BACK = 15, CLOSE = 16, SOUND = 17, QUIET = 18,
            HOUSE = 19, WORK = 20, FUEL = 21, MOSQUE = 22, FOOD = 23, SHOP = 24, PARKING = 25, TOILET = 26, PLUS = 27, MINUS = 28, WHOLE = 29, NORTH = 30, BLUETOOTH = 31, RADIO = 32, SMALL_LAMPS = 33, HEAT = 34, BATTERY = 35, OIL = 36, APPS = 37, SPLIT = 38, GEARBOX = 39, CAMERA = 40, NO_CARD = 41, STICK = 42, UNIT = 43, FILMS = 44, FLAG = 45, BIN = 46, BACK_10 = 47, ON_10 = 48, RECORD = 49, RECORDING = 50, BRAKES = 51, HIT = 52, SWERVE = 53, NO_CAMERA = 54, STAR = 55, GEAR = 56, TALK = 57, PANE_LEFT = 58, PANE_RIGHT = 59, CARDS = 60, CHIP = 61, RULER = 62, PALETTE = 63, INFO = 64, WAVE = 65, GLOBE = 66, COMPASS = 67, TYRE = 68, UP = 69, DOWN = 70, FULL = 71, CUBE = 72, SHARE = 73, DOWNLOAD = 74, PEOPLE = 75, VIEW_360 = 76,
            FAN = 77, SNOW = 78, RECIRCLE = 79, DEFROST = 80, DEFROST_REAR = 81, SEAT = 82, WHEEL = 83, QUEUE = 84, MIC = 85, AIR_FACE = 86, AIR_FEET = 87, AIR_BOTH = 88, AIR_GLASS = 89;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    /** Not 0: everything is drawn as its own outline, so far around it and in this colour. */
    private float around;
    private int rim;
    /** How large one unit of the grid is while an icon is drawn on it. */
    private float unit = 1;

    /** What stands over the road is drawn twice, first as its outline: so it can be read before trees and houses, too. wide 0: the things themselves again. */
    void outline(int color, float wide) {
        rim = color;
        around = wide;
    }

    boolean outlines() { return around > 0; }

    /** Colour of a text, which goes with the icons; large ones have a wider outline. */
    void ink(Paint text, float size, int color) {
        text.setStyle(outlines() ? Paint.Style.STROKE : Paint.Style.FILL);
        text.setStrokeWidth(2 * around * (.9f + size / 300));
        text.setStrokeJoin(Paint.Join.ROUND);
        text.setColor(rim(color));
    }

    private int rim(int color) { return outlines() ? Theme.alpha(rim, (color >>> 24) / 255f) : color; }

    private void grid(Canvas c, float cx, float cy, float size) {
        c.save();
        if (Flip.on) { // seen as it is, only its place is another one
            c.translate(2 * cx, 0);
            c.scale(-1, 1);
        }
        c.translate(cx - size / 2, cy - size / 2);
        unit = size / 24;
        c.scale(unit, unit);
    }

    private void done(Canvas c) {
        c.restore();
        unit = 1;
    }

    void draw(Canvas c, int icon, float cx, float cy, float size, int color) {
        grid(c, cx, cy, size);
        stroke(color, 1.7f);
        path.reset();
        switch (icon) {
            case LOW_BEAM: case HIGH_BEAM: case FOG: lamp(c, icon); break;
            case BELT:
                c.drawCircle(12, 5, 2.6f, paint);
                path.moveTo(6.5f, 20); path.lineTo(6.5f, 14); path.cubicTo(6.5f, 11, 8.5f, 9.8f, 12, 9.8f);
                path.cubicTo(15.5f, 9.8f, 17.5f, 11, 17.5f, 14); path.lineTo(17.5f, 20);
                path.moveTo(16.2f, 11); path.lineTo(7, 20.5f);
                c.drawPath(path, paint);
                break;
            case SMALL_LAMPS:
                for (int side = 0; side < 2; side++) { // two lamps back to back, each with its rays
                    path.moveTo(10.2f, 7.4f); path.lineTo(10.2f, 16.6f);
                    path.cubicTo(7.2f, 16.4f, 5.8f, 14.5f, 5.8f, 12); path.cubicTo(5.8f, 9.5f, 7.2f, 7.6f, 10.2f, 7.4f);
                    path.moveTo(3.4f, 12); path.lineTo(.9f, 12);
                    path.moveTo(4, 8.2f); path.lineTo(1.7f, 7);
                    path.moveTo(4, 15.8f); path.lineTo(1.7f, 17);
                    if (side == 0) c.drawPath(path, paint);
                    else { c.save(); c.translate(24, 0); c.scale(-1, 1); c.drawPath(path, paint); c.restore(); }
                    path.reset();
                }
                break;
            case PREVIOUS: skip(c, true); break;
            case NEXT: skip(c, false); break;
            case PLAY:
                fill(color);
                path.moveTo(7, 4.2f); path.lineTo(19.5f, 12); path.lineTo(7, 19.8f); path.close();
                c.drawPath(path, paint);
                break;
            case PAUSE:
                fill(color);
                bar(c, 6.4f, 4.5f, 10.2f, 19.5f, 1);
                bar(c, 13.8f, 4.5f, 17.6f, 19.5f, 1);
                break;
            case LOCATE:
                path.moveTo(20, 4); path.lineTo(13.6f, 20.2f); path.lineTo(11, 13); path.lineTo(3.8f, 10.4f); path.close();
                c.drawPath(path, paint);
                break;
            case MAPS:
                path.moveTo(12, 21); path.cubicTo(8, 16, 5.5f, 13, 5.5f, 9.6f);
                path.cubicTo(5.5f, 5.8f, 8.4f, 3, 12, 3); path.cubicTo(15.6f, 3, 18.5f, 5.8f, 18.5f, 9.6f);
                path.cubicTo(18.5f, 13, 16, 16, 12, 21); path.close();
                c.drawPath(path, paint);
                c.drawCircle(12, 9.6f, 2.4f, paint);
                break;
            case CAR:
                path.moveTo(3.5f, 17); path.lineTo(3.5f, 12.5f); path.lineTo(5.8f, 6.8f); path.cubicTo(6.1f, 6, 6.8f, 5.6f, 7.6f, 5.6f);
                path.lineTo(16.4f, 5.6f); path.cubicTo(17.2f, 5.6f, 17.9f, 6, 18.2f, 6.8f); path.lineTo(20.5f, 12.5f); path.lineTo(20.5f, 17); path.close();
                path.moveTo(4.4f, 11.6f); path.lineTo(19.6f, 11.6f);
                path.moveTo(5.5f, 17); path.lineTo(5.5f, 19); path.moveTo(18.5f, 17); path.lineTo(18.5f, 19);
                c.drawPath(path, paint);
                break;
            case CLOCK:
                c.drawCircle(12, 12, 8.8f, paint);
                path.moveTo(12, 7); path.lineTo(12, 12.4f); path.lineTo(15.6f, 14.4f);
                c.drawPath(path, paint);
                break;
            case BOLT:
                path.moveTo(13.4f, 2.8f); path.lineTo(5.2f, 13.6f); path.lineTo(11.4f, 13.6f); path.lineTo(10.4f, 21.2f);
                path.lineTo(18.8f, 10.2f); path.lineTo(12.4f, 10.2f); path.close();
                c.drawPath(path, paint);
                break;
            case BLUETOOTH:
                path.moveTo(7.2f, 7.8f); path.lineTo(16.8f, 16.2f); path.lineTo(12, 20.6f); path.lineTo(12, 3.4f); path.lineTo(16.8f, 7.8f); path.lineTo(7.2f, 16.2f);
                c.drawPath(path, paint);
                break;
            case RADIO:
                path.moveTo(12, 13); path.lineTo(12, 21);
                path.moveTo(8.6f, 14.4f); path.cubicTo(6.6f, 12.5f, 6.6f, 9.3f, 8.6f, 7.4f);
                path.moveTo(15.4f, 14.4f); path.cubicTo(17.4f, 12.5f, 17.4f, 9.3f, 15.4f, 7.4f);
                path.moveTo(5.8f, 17); path.cubicTo(2.4f, 13.6f, 2.4f, 8.2f, 5.8f, 4.8f);
                path.moveTo(18.2f, 17); path.cubicTo(21.6f, 13.6f, 21.6f, 8.2f, 18.2f, 4.8f);
                c.drawPath(path, paint);
                fill(color);
                c.drawCircle(12, 10.9f, 2.1f, paint);
                break;
            case NOTE:
                path.moveTo(9, 17.5f); path.lineTo(9, 5.5f); path.lineTo(18.5f, 3.8f); path.lineTo(18.5f, 15.8f);
                c.drawPath(path, paint);
                c.drawCircle(6.6f, 17.6f, 2.4f, paint);
                c.drawCircle(16.1f, 15.9f, 2.4f, paint);
                break;
            case SEARCH:
                c.drawCircle(10.5f, 10.5f, 6.8f, paint);
                c.drawLine(15.6f, 15.6f, 20.5f, 20.5f, paint);
                break;
            case BACK:
                path.moveTo(11, 5); path.lineTo(4.2f, 12); path.lineTo(11, 19); path.moveTo(4.6f, 12); path.lineTo(20, 12);
                c.drawPath(path, paint);
                break;
            case SPLIT:
                frame(c, 3.4f, 5, 20.6f, 19, 2.6f);
                c.drawLine(12, 5, 12, 19, paint);
                break;
            case CAMERA: case NO_CAMERA: // a dashcam under its holder; struck out
                c.drawLine(9, 4, 15, 4, paint);
                c.drawLine(12, 4, 12, 7.4f, paint);
                frame(c, 2.8f, 7.4f, 21.2f, 19.4f, 2.8f);
                c.drawCircle(12, 13.4f, 3.2f, paint);
                if (icon == NO_CAMERA) c.drawLine(3, 3, 21, 21.6f, paint);
                else c.drawLine(17.6f, 10.8f, 17.7f, 10.8f, paint);
                break;
            case NO_CARD: // a memory card, struck out
                path.moveTo(7.4f, 3.4f); path.lineTo(17, 3.4f); path.cubicTo(18, 3.4f, 18.8f, 4.2f, 18.8f, 5.2f); path.lineTo(18.8f, 15);
                path.moveTo(18.4f, 19.6f); path.cubicTo(18.1f, 20.2f, 17.6f, 20.6f, 17, 20.6f); path.lineTo(7, 20.6f); path.cubicTo(6, 20.6f, 5.2f, 19.8f, 5.2f, 18.8f); path.lineTo(5.2f, 6.2f);
                path.moveTo(10.6f, 6.4f); path.lineTo(10.6f, 7.4f); path.moveTo(14.4f, 6.4f); path.lineTo(14.4f, 9.4f);
                path.moveTo(2.8f, 3.2f); path.lineTo(21.2f, 21.4f);
                c.drawPath(path, paint);
                break;
            case STICK: // a memory stick with its plug up
                path.moveTo(9, 9); path.lineTo(9, 3.4f); path.lineTo(15, 3.4f); path.lineTo(15, 9);
                c.drawPath(path, paint);
                frame(c, 6.6f, 9, 17.4f, 20.8f, 2.2f);
                c.drawLine(12, 13, 12, 16.8f, paint);
                break;
            case UNIT: // the head unit: a wide screen on its foot
                frame(c, 2.8f, 4.6f, 21.2f, 16.6f, 2.4f);
                c.drawLine(8.4f, 20, 15.6f, 20, paint);
                break;
            case FILMS: // pictures one behind the other, the first one plays
                frame(c, 2.8f, 7.6f, 21.2f, 20.4f, 2.4f);
                c.drawLine(5.6f, 3.8f, 18.4f, 3.8f, paint);
                path.moveTo(10.2f, 11.2f); path.lineTo(15, 14); path.lineTo(10.2f, 16.8f); path.close();
                c.drawPath(path, paint);
                break;
            case FLAG:
                path.moveTo(6, 21); path.lineTo(6, 3.8f); path.lineTo(18.6f, 3.8f); path.lineTo(15.6f, 8.6f); path.lineTo(18.6f, 13.4f); path.lineTo(6, 13.4f);
                c.drawPath(path, paint);
                break;
            case BIN:
                path.moveTo(4, 6.4f); path.lineTo(20, 6.4f); path.moveTo(9, 6.2f); path.lineTo(9.6f, 3.6f); path.lineTo(14.4f, 3.6f); path.lineTo(15, 6.2f);
                path.moveTo(5.8f, 6.6f); path.lineTo(6.8f, 20.4f); path.lineTo(17.2f, 20.4f); path.lineTo(18.2f, 6.6f);
                path.moveTo(10, 10.4f); path.lineTo(10.2f, 16.6f); path.moveTo(14, 10.4f); path.lineTo(13.8f, 16.6f);
                c.drawPath(path, paint);
                break;
            case BACK_10: case ON_10: // two arrows that way
                c.save();
                if (icon == BACK_10) {
                    c.translate(24, 0);
                    c.scale(-1, 1);
                }
                path.moveTo(5, 5.6f); path.lineTo(11.4f, 12); path.lineTo(5, 18.4f); path.moveTo(12.6f, 5.6f); path.lineTo(19, 12); path.lineTo(12.6f, 18.4f);
                c.drawPath(path, paint);
                c.restore();
                break;
            case RECORD: case RECORDING: // a ring; full while it films
                c.drawCircle(12, 12, 8.6f, paint);
                if (icon == RECORDING) {
                    fill(color);
                    c.drawCircle(12, 12, 5.2f, paint);
                }
                break;
            case BRAKES: // the sign on a dashboard
                c.drawCircle(12, 12, 6.2f, paint);
                path.moveTo(5.2f, 5); path.cubicTo(1.4f, 9, 1.4f, 15, 5.2f, 19); path.moveTo(18.8f, 5); path.cubicTo(22.6f, 9, 22.6f, 15, 18.8f, 19);
                path.moveTo(12, 8.6f); path.lineTo(12, 12.6f); path.moveTo(12, 15.3f); path.lineTo(12, 15.4f);
                c.drawPath(path, paint);
                break;
            case HIT: // where it cracks
                path.moveTo(12, 2.8f); path.lineTo(14.2f, 8.2f); path.lineTo(20, 5.8f); path.lineTo(17.4f, 11.4f); path.lineTo(21.4f, 15); path.lineTo(15.8f, 15.6f); path.lineTo(14.4f, 21.2f);
                path.lineTo(10.8f, 16.6f); path.lineTo(5.4f, 19.2f); path.lineTo(7, 13.6f); path.lineTo(2.6f, 10.4f); path.lineTo(8.4f, 9); path.close();
                c.drawPath(path, paint);
                break;
            case SWERVE: // a way round something
                path.moveTo(7, 21); path.cubicTo(7, 14, 17, 14.6f, 17, 8); path.lineTo(17, 3.6f);
                path.moveTo(13.2f, 7.2f); path.lineTo(17, 3.4f); path.lineTo(20.8f, 7.2f);
                c.drawPath(path, paint);
                break;
            case CLOSE:
                c.drawLine(5.5f, 5.5f, 18.5f, 18.5f, paint);
                c.drawLine(18.5f, 5.5f, 5.5f, 18.5f, paint);
                break;
            case HOUSE:
                path.moveTo(3.4f, 11.6f); path.lineTo(12, 4); path.lineTo(20.6f, 11.6f);
                path.moveTo(5.8f, 9.8f); path.lineTo(5.8f, 20); path.lineTo(18.2f, 20); path.lineTo(18.2f, 9.8f);
                path.moveTo(9.9f, 20); path.lineTo(9.9f, 14.4f); path.lineTo(14.1f, 14.4f); path.lineTo(14.1f, 20);
                c.drawPath(path, paint);
                break;
            case WORK:
                frame(c, 3.4f, 7.6f, 20.6f, 19.6f, 2.2f);
                path.moveTo(8.6f, 7.6f); path.lineTo(8.6f, 5.2f); path.lineTo(15.4f, 5.2f); path.lineTo(15.4f, 7.6f);
                path.moveTo(3.4f, 12.8f); path.lineTo(20.6f, 12.8f); path.moveTo(12, 11.6f); path.lineTo(12, 14.2f);
                c.drawPath(path, paint);
                break;
            case FUEL:
                frame(c, 4, 3.6f, 13.2f, 20.4f, 1.8f);
                path.moveTo(2.8f, 20.4f); path.lineTo(14.4f, 20.4f);
                path.moveTo(13.2f, 12.6f); path.lineTo(15.4f, 12.6f); path.lineTo(15.4f, 16.8f); path.cubicTo(15.4f, 19.2f, 19.2f, 19.2f, 19.2f, 16.8f);
                path.lineTo(19.2f, 9.4f); path.lineTo(16.4f, 6.2f);
                path.moveTo(6.9f, 7); path.lineTo(10.3f, 7); path.lineTo(10.3f, 10.8f); path.lineTo(6.9f, 10.8f); path.close();
                c.drawPath(path, paint);
                break;
            case GEAR:
                for (int i = 0; i < 16; i++) { // eight teeth
                    double a = Math.PI / 8 * (i - .5), wide = i % 2 == 0 ? .1 : -.02;
                    float out = i % 2 == 0 ? 9.4f : 7;
                    float x0 = 12 + out * (float) Math.cos(a - wide + .06), y0 = 12 + out * (float) Math.sin(a - wide + .06), x1 = 12 + out * (float) Math.cos(a + Math.PI / 8 + wide - .06), y1 = 12 + out * (float) Math.sin(a + Math.PI / 8 + wide - .06);
                    if (i == 0) path.moveTo(x0, y0); else path.lineTo(x0, y0);
                    path.lineTo(x1, y1);
                }
                path.close();
                c.drawPath(path, paint);
                c.drawCircle(12, 12, 3.1f, paint);
                break;
            case STAR:
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI / 5 * i - Math.PI / 2;
                    float far = i % 2 == 0 ? 9.4f : 4.3f, x = 12 + far * (float) Math.cos(a), y = 12.6f + far * (float) Math.sin(a);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                c.drawPath(path, paint);
                break;
            case TALK:
                path.moveTo(4, 6.5f); path.cubicTo(4, 5, 5, 4, 6.5f, 4); path.lineTo(17.5f, 4); path.cubicTo(19, 4, 20, 5, 20, 6.5f); path.lineTo(20, 13.5f);
                path.cubicTo(20, 15, 19, 16, 17.5f, 16); path.lineTo(11, 16); path.lineTo(6.5f, 20); path.lineTo(6.5f, 16); path.cubicTo(5, 16, 4, 15, 4, 13.5f); path.close();
                c.drawPath(path, paint);
                break;
            case PANE_LEFT: case PANE_RIGHT:
                frame(c, 3.2f, 5, 20.8f, 19, 2);
                path.moveTo(12, 5); path.lineTo(12, 19);
                c.drawPath(path, paint);
                fill(color);
                c.drawRect(icon == PANE_LEFT ? 4.8f : 13.6f, 6.8f, icon == PANE_LEFT ? 10.4f : 19.2f, 17.2f, paint);
                break;
            case CARDS:
                frame(c, 3, 8, 14.5f, 20, 2);
                path.moveTo(8, 5); path.lineTo(18.5f, 5); path.cubicTo(19.6f, 5, 20.5f, 5.9f, 20.5f, 7); path.lineTo(20.5f, 16);
                c.drawPath(path, paint);
                break;
            case CHIP:
                frame(c, 6.5f, 6.5f, 17.5f, 17.5f, 1.6f);
                for (int i = 0; i < 3; i++) {
                    float at = 8.6f + i * 3.4f;
                    path.moveTo(at, 6.5f); path.lineTo(at, 3.2f); path.moveTo(at, 17.5f); path.lineTo(at, 20.8f);
                    path.moveTo(6.5f, at); path.lineTo(3.2f, at); path.moveTo(17.5f, at); path.lineTo(20.8f, at);
                }
                c.drawPath(path, paint);
                break;
            case RULER:
                frame(c, 2.6f, 8, 21.4f, 16, 1.6f);
                for (int i = 0; i < 4; i++) { path.moveTo(6.4f + i * 3.8f, 8); path.lineTo(6.4f + i * 3.8f, i % 2 == 0 ? 12.4f : 10.8f); }
                c.drawPath(path, paint);
                break;
            case PALETTE:
                c.drawCircle(12, 12, 8.8f, paint);
                fill(color);
                path.addArc(3.2f, 3.2f, 20.8f, 20.8f, 90, 180);
                c.drawPath(path, paint);
                break;
            case INFO:
                c.drawCircle(12, 12, 8.8f, paint);
                path.moveTo(12, 11); path.lineTo(12, 16.4f); path.moveTo(12, 7.6f); path.lineTo(12, 7.7f);
                c.drawPath(path, paint);
                break;
            case WAVE:
                path.moveTo(2.6f, 12); path.lineTo(6.4f, 12); path.lineTo(9, 5); path.lineTo(14, 19); path.lineTo(16.8f, 12); path.lineTo(21.4f, 12);
                c.drawPath(path, paint);
                break;
            case GLOBE:
                c.drawCircle(12, 12, 8.8f, paint);
                path.addOval(8.2f, 3.2f, 15.8f, 20.8f, Path.Direction.CW);
                path.moveTo(3.4f, 12); path.lineTo(20.6f, 12);
                c.drawPath(path, paint);
                break;
            case COMPASS:
                c.drawCircle(12, 12, 8.8f, paint);
                path.moveTo(15.8f, 8.2f); path.lineTo(13.4f, 13.4f); path.lineTo(8.2f, 15.8f); path.lineTo(10.6f, 10.6f); path.close();
                c.drawPath(path, paint);
                break;
            case TYRE:
                c.drawCircle(12, 12, 8.8f, paint);
                c.drawCircle(12, 12, 4.2f, paint);
                break;
            case UP: case DOWN:
                float to = icon == UP ? 8 : 16, foot = 24 - to;
                path.moveTo(5.5f, foot); path.lineTo(12, to); path.lineTo(18.5f, foot);
                c.drawPath(path, paint);
                break;
            case APPS:
                fill(color);
                for (int i = 0; i < 4; i++) bar(c, 4 + i % 2 * 9, 4 + i / 2 * 9, 11 + i % 2 * 9, 11 + i / 2 * 9, 2);
                break;
            case HEAT: // a thermometer in the coolant
                path.moveTo(10, 13.2f); path.lineTo(10, 4.8f); path.cubicTo(10, 2.2f, 14, 2.2f, 14, 4.8f); path.lineTo(14, 13.2f);
                path.cubicTo(17.4f, 15.2f, 16, 20.2f, 12, 20.2f); path.cubicTo(8, 20.2f, 6.6f, 15.2f, 10, 13.2f);
                path.moveTo(16.8f, 5.4f); path.lineTo(19.2f, 5.4f); path.moveTo(16.8f, 9.2f); path.lineTo(19.2f, 9.2f);
                c.drawPath(path, paint);
                fill(color);
                c.drawCircle(12, 16.4f, 1.9f, paint);
                bar(c, 11.2f, 8.4f, 12.8f, 16, .8f);
                break;
            case GEARBOX: // the gate of a gear lever
                for (int i = 0; i < 5; i++) c.drawCircle(5 + i % 3 * 7, i < 3 ? 5 : 19, 1.9f, paint);
                for (int i = 0; i < 3; i++) { path.moveTo(5 + i * 7, 7); path.lineTo(5 + i * 7, i < 2 ? 17 : 12); }
                path.moveTo(5, 12); path.lineTo(19, 12);
                c.drawPath(path, paint);
                break;
            case BATTERY:
                frame(c, 2.8f, 7.2f, 21.2f, 18.8f, 1.8f);
                path.moveTo(6, 7); path.lineTo(6, 4.8f); path.lineTo(8.8f, 4.8f); path.lineTo(8.8f, 7);
                path.moveTo(15.2f, 7); path.lineTo(15.2f, 4.8f); path.lineTo(18, 4.8f); path.lineTo(18, 7);
                path.moveTo(5.8f, 13); path.lineTo(9.4f, 13);
                path.moveTo(14.6f, 13); path.lineTo(18.2f, 13); path.moveTo(16.4f, 11.2f); path.lineTo(16.4f, 14.8f);
                c.drawPath(path, paint);
                break;
            case OIL:
                path.moveTo(12, 3.2f); path.cubicTo(14.6f, 7.2f, 18, 10.8f, 18, 14.6f); path.cubicTo(18, 18.2f, 15.4f, 20.8f, 12, 20.8f);
                path.cubicTo(8.6f, 20.8f, 6, 18.2f, 6, 14.6f); path.cubicTo(6, 10.8f, 9.4f, 7.2f, 12, 3.2f); path.close();
                path.moveTo(9.2f, 14.8f); path.cubicTo(9.2f, 16.4f, 10.3f, 17.6f, 11.8f, 17.8f);
                c.drawPath(path, paint);
                break;
            case MOSQUE:
                path.moveTo(4.2f, 20); path.lineTo(4.2f, 14.2f); path.lineTo(19.8f, 14.2f); path.lineTo(19.8f, 20); path.close();
                path.moveTo(6.2f, 14.2f); path.cubicTo(5.2f, 9.8f, 10.4f, 9.2f, 12, 5.8f); path.cubicTo(13.6f, 9.2f, 18.8f, 9.8f, 17.8f, 14.2f);
                path.moveTo(12, 5.8f); path.lineTo(12, 3.2f);
                path.moveTo(10.2f, 20); path.lineTo(10.2f, 18.4f); path.cubicTo(10.2f, 16.2f, 13.8f, 16.2f, 13.8f, 18.4f); path.lineTo(13.8f, 20);
                c.drawPath(path, paint);
                break;
            case FOOD:
                path.moveTo(5, 3.6f); path.lineTo(5, 8); path.cubicTo(5, 11.4f, 10.2f, 11.4f, 10.2f, 8); path.lineTo(10.2f, 3.6f);
                path.moveTo(7.6f, 3.6f); path.lineTo(7.6f, 20.4f);
                path.moveTo(17.6f, 20.4f); path.lineTo(17.6f, 3.6f); path.cubicTo(14, 5, 13.6f, 10, 14.2f, 13.4f); path.lineTo(17.6f, 13.4f);
                c.drawPath(path, paint);
                break;
            case SHOP:
                path.moveTo(5.2f, 8); path.lineTo(18.8f, 8); path.lineTo(19.8f, 20.2f); path.lineTo(4.2f, 20.2f); path.close();
                path.moveTo(8.6f, 10.8f); path.lineTo(8.6f, 7); path.cubicTo(8.6f, 2.4f, 15.4f, 2.4f, 15.4f, 7); path.lineTo(15.4f, 10.8f);
                c.drawPath(path, paint);
                break;
            case PARKING:
                frame(c, 3.8f, 3.8f, 20.2f, 20.2f, 3.4f);
                path.moveTo(9.6f, 16.8f); path.lineTo(9.6f, 7.4f); path.lineTo(12.6f, 7.4f); path.cubicTo(16.6f, 7.4f, 16.6f, 13.2f, 12.6f, 13.2f); path.lineTo(9.6f, 13.2f);
                c.drawPath(path, paint);
                break;
            case TOILET:
                c.drawCircle(7, 5, 1.9f, paint);
                c.drawCircle(17, 5, 1.9f, paint);
                path.moveTo(4.4f, 9.6f); path.lineTo(9.6f, 9.6f); path.lineTo(9, 14.6f); path.lineTo(8.2f, 20.4f); path.lineTo(5.8f, 20.4f); path.lineTo(5, 14.6f); path.close();
                path.moveTo(17, 9.4f); path.lineTo(20.2f, 16); path.lineTo(13.8f, 16); path.close();
                path.moveTo(16, 16); path.lineTo(16, 20.4f); path.moveTo(18, 16); path.lineTo(18, 20.4f);
                path.moveTo(12, 3.4f); path.lineTo(12, 20.6f);
                c.drawPath(path, paint);
                break;
            case PLUS: case MINUS:
                c.drawLine(5, 12, 19, 12, paint);
                if (icon == PLUS) c.drawLine(12, 5, 12, 19, paint);
                break;
            case WHOLE:
                c.drawCircle(5.8f, 18, 2.3f, paint);
                c.drawCircle(18.2f, 6, 2.3f, paint);
                path.moveTo(8.2f, 18); path.lineTo(15.4f, 18); path.cubicTo(19.6f, 18, 19.6f, 12, 15.4f, 12); path.lineTo(8.6f, 12);
                path.cubicTo(4.4f, 12, 4.4f, 6, 8.6f, 6); path.lineTo(15.8f, 6);
                c.drawPath(path, paint);
                break;
            case FULL: // corners that point outwards
                for (int i = 0; i < 4; i++) {
                    float sx = i % 2 == 0 ? -1 : 1, sy = i < 2 ? -1 : 1;
                    path.moveTo(12 + sx * 3, 12 + sy * 8); path.lineTo(12 + sx * 8, 12 + sy * 8); path.lineTo(12 + sx * 8, 12 + sy * 3);
                }
                c.drawPath(path, paint);
                break;
            case CUBE:
                path.moveTo(12, 3); path.lineTo(20, 7.4f); path.lineTo(20, 16.6f); path.lineTo(12, 21); path.lineTo(4, 16.6f); path.lineTo(4, 7.4f); path.close();
                path.moveTo(4, 7.4f); path.lineTo(12, 12); path.lineTo(20, 7.4f); path.moveTo(12, 12); path.lineTo(12, 21);
                c.drawPath(path, paint);
                break;
            case SHARE: case DOWNLOAD:
                float tip = icon == SHARE ? 3.5f : 15.5f, bend = icon == SHARE ? 8 : 11;
                path.moveTo(12, 3.5f); path.lineTo(12, 15.5f);
                path.moveTo(7.5f, bend); path.lineTo(12, tip); path.lineTo(16.5f, bend);
                path.moveTo(4.5f, 15); path.lineTo(4.5f, 20); path.lineTo(19.5f, 20); path.lineTo(19.5f, 15);
                c.drawPath(path, paint);
                break;
            case PEOPLE:
                c.drawCircle(9, 8, 3.4f, paint);
                path.moveTo(2.8f, 19.5f); path.cubicTo(2.8f, 12.6f, 15.2f, 12.6f, 15.2f, 19.5f);
                path.moveTo(15.4f, 4.9f); path.cubicTo(19.2f, 5.6f, 19.2f, 10.6f, 15.4f, 11.2f);
                path.moveTo(17.2f, 14.2f); path.cubicTo(19.8f, 14.9f, 21.2f, 16.8f, 21.2f, 19.5f);
                c.drawPath(path, paint);
                break;
            case FAN: // three blades around the middle
                for (int i = 0; i < 3; i++) {
                    c.save();
                    c.rotate(120 * i, 12, 12);
                    path.reset();
                    path.moveTo(11, 10.2f); path.cubicTo(7.4f, 7.6f, 8, 3, 11.6f, 2.8f); path.cubicTo(15.6f, 2.8f, 16, 7.4f, 13.4f, 10.4f);
                    c.drawPath(path, paint);
                    c.restore();
                }
                c.drawCircle(12, 12, 1.9f, paint);
                break;
            case SNOW:
                for (int i = 0; i < 3; i++) {
                    c.save();
                    c.rotate(60 * i, 12, 12);
                    path.reset();
                    path.moveTo(12, 2.8f); path.lineTo(12, 21.2f);
                    path.moveTo(9.4f, 4.6f); path.lineTo(12, 7.2f); path.lineTo(14.6f, 4.6f);
                    path.moveTo(9.4f, 19.4f); path.lineTo(12, 16.8f); path.lineTo(14.6f, 19.4f);
                    c.drawPath(path, paint);
                    c.restore();
                }
                break;
            case RECIRCLE: // the air goes round within the car
                path.moveTo(3, 17); path.lineTo(3, 13); path.cubicTo(3, 11.6f, 4, 11, 5.4f, 10.8f); path.lineTo(8.6f, 6.4f); path.lineTo(16.6f, 6.4f); path.lineTo(19, 10.8f);
                path.cubicTo(20.4f, 11, 21, 11.8f, 21, 13); path.lineTo(21, 17); path.close();
                path.moveTo(15, 12.4f); path.lineTo(9.4f, 12.4f); path.moveTo(11.4f, 10.4f); path.lineTo(9.2f, 12.4f); path.lineTo(11.4f, 14.4f);
                c.drawPath(path, paint);
                break;
            case DEFROST: case DEFROST_REAR:
                if (icon == DEFROST) {
                    path.moveTo(4.4f, 14.6f); path.lineTo(2.6f, 6.4f); path.cubicTo(8.6f, 3.6f, 15.4f, 3.6f, 21.4f, 6.4f); path.lineTo(19.6f, 14.6f); path.cubicTo(14.6f, 12.8f, 9.4f, 12.8f, 4.4f, 14.6f);
                } else path.addRoundRect(3, 4, 21, 14.4f, 2, 2, Path.Direction.CW);
                for (int i = 0; i < 3; i++) { // three waves of warm air rise
                    float x = 7.4f + 4.6f * i;
                    path.moveTo(x, 21.4f); path.cubicTo(x - 2.2f, 19.2f, x + 2.2f, 17, x, 14.8f); path.cubicTo(x - 1.6f, 13, x + 1.2f, 11.4f, x, 9.4f);
                }
                c.drawPath(path, paint);
                break;
            case SEAT: // a seat with warm air
                path.moveTo(4.6f, 4); path.lineTo(7.4f, 14.6f); path.cubicTo(7.8f, 16, 8.6f, 16.4f, 10, 16.4f); path.lineTo(16.4f, 16.4f); path.moveTo(9, 20.4f); path.lineTo(16.4f, 20.4f);
                for (int i = 0; i < 3; i++) {
                    float x = 11.6f + 3.4f * i;
                    path.moveTo(x, 12.8f); path.cubicTo(x - 1.8f, 10.6f, x + 1.8f, 8.4f, x, 6);
                }
                c.drawPath(path, paint);
                break;
            case WHEEL:
                c.drawCircle(12, 12, 9.2f, paint);
                c.drawCircle(12, 12, 2.6f, paint);
                path.moveTo(3, 10.8f); path.cubicTo(6, 9.8f, 8, 10.2f, 9.5f, 11.4f); path.moveTo(21, 10.8f); path.cubicTo(18, 9.8f, 16, 10.2f, 14.5f, 11.4f); path.moveTo(12, 14.6f); path.lineTo(12, 21);
                c.drawPath(path, paint);
                break;
            case QUEUE:
                path.moveTo(3.4f, 6); path.lineTo(20.6f, 6); path.moveTo(3.4f, 11.4f); path.lineTo(20.6f, 11.4f); path.moveTo(3.4f, 16.8f); path.lineTo(11, 16.8f);
                path.moveTo(15, 14.8f); path.lineTo(20.4f, 18); path.lineTo(15, 21.2f); path.close();
                c.drawPath(path, paint);
                break;
            case MIC:
                c.drawRoundRect(8.8f, 2.6f, 15.2f, 14, 3.2f, 3.2f, paint);
                path.moveTo(5, 11); path.cubicTo(5, 15.6f, 8, 17.8f, 12, 17.8f); path.cubicTo(16, 17.8f, 19, 15.6f, 19, 11); path.moveTo(12, 17.8f); path.lineTo(12, 21.4f);
                c.drawPath(path, paint);
                break;
            case AIR_FACE: case AIR_FEET: case AIR_BOTH: case AIR_GLASS: // somebody who sits, and where the air goes
                c.drawCircle(8, 4.8f, 2.4f, paint);
                path.moveTo(8, 9.4f); path.lineTo(9.2f, 15.4f); path.lineTo(15, 15.4f); path.lineTo(16.4f, 21);
                if (icon == AIR_FACE || icon == AIR_BOTH) {
                    path.moveTo(21.4f, 6.4f); path.lineTo(13.4f, 6.4f); path.moveTo(16, 3.8f); path.lineTo(13.2f, 6.4f); path.lineTo(16, 9);
                }
                if (icon == AIR_GLASS) { // the windscreen, with warm air on it
                    path.moveTo(13.6f, 3); path.cubicTo(16.4f, 1.6f, 19.6f, 1.6f, 22.4f, 3); path.lineTo(21, 10); path.lineTo(15, 10); path.close();
                    path.moveTo(18, 4.6f); path.lineTo(18, 8);
                }
                if (icon != AIR_FACE) {
                    path.moveTo(4, 12); path.lineTo(4, 20.6f); path.moveTo(1.6f, 18); path.lineTo(4, 20.8f); path.lineTo(6.4f, 18);
                }
                c.drawPath(path, paint);
                break;
            case VIEW_360: // a car from above in a ring
                c.drawCircle(12, 12, 9.4f, paint);
                c.drawRoundRect(8.8f, 6.4f, 15.2f, 17.6f, 2.4f, 2.4f, paint);
                path.moveTo(8.8f, 10); path.lineTo(15.2f, 10); path.moveTo(8.8f, 14.6f); path.lineTo(15.2f, 14.6f);
                c.drawPath(path, paint);
                break;
            case NORTH: // a compass needle, its north half solid
                path.moveTo(12, 2.6f); path.lineTo(16.4f, 12); path.lineTo(12, 21.4f); path.lineTo(7.6f, 12); path.close();
                c.drawPath(path, paint);
                fill(color);
                path.reset();
                path.moveTo(12, 2.6f); path.lineTo(16.4f, 12); path.lineTo(7.6f, 12); path.close();
                c.drawPath(path, paint);
                break;
            case SOUND: case QUIET:
                path.moveTo(3.5f, 9.5f); path.lineTo(7, 9.5f); path.lineTo(12, 5); path.lineTo(12, 19); path.lineTo(7, 14.5f); path.lineTo(3.5f, 14.5f); path.close();
                if (icon == SOUND) {
                    path.moveTo(15.2f, 9); path.cubicTo(16.8f, 10.8f, 16.8f, 13.2f, 15.2f, 15);
                    path.moveTo(18, 6.4f); path.cubicTo(21.2f, 9.6f, 21.2f, 14.4f, 18, 17.6f);
                } else {
                    path.moveTo(15.5f, 9.5f); path.lineTo(20.5f, 14.5f); path.moveTo(20.5f, 9.5f); path.lineTo(15.5f, 14.5f);
                }
                c.drawPath(path, paint);
                break;
        }
        done(c);
    }

    /** The way through a crossing, for the turns of Route, what can be seen of it exactly around cx, cy. The road that is not taken shows faintly. */
    void way(Canvas c, int turn, int exit, float cx, float cy, float size, int color, int other) {
        grid(c, cx, cy, size);
        if (turn == Route.ARRIVE) {
            done(c);
            draw(c, MAPS, cx, cy, size * .8f, color);
            return;
        }
        boolean mirror = !Country.now.left && (turn == Route.ROUNDABOUT || turn == Route.BACK);
        if (mirror || turn == Route.LEFT || turn == Route.SLIGHT_LEFT || turn == Route.SHARP_LEFT || turn == Route.KEEP_LEFT) {
            c.translate(24, 0); // everything to the left is the mirror picture of its right twin
            c.scale(-1, 1);
        }
        path.reset();
        float digit = 0;
        if (turn == Route.ROUNDABOUT) {
            c.translate(0, -.2f);
            digit = -.2f * size / 24;
            stroke(other, 2.2f);
            c.drawCircle(12, 11, 5.2f, paint);
            stroke(color, 2.4f);
            // Clockwise, as traffic runs here: in from below, out to the right or further round.
            path.moveTo(12, 22); path.lineTo(12, 16.2f);
            path.cubicTo(5.2f, 16.2f, 4.8f, 5.8f, 12, 5.8f);
            c.drawPath(path, paint);
            head(c, 12, 5.8f, 0, color);
        } else if (turn == Route.BACK) {
            c.translate(-1.85f, -.9f);
            stroke(color, 2.6f);
            path.moveTo(8, 21); path.lineTo(8, 9.5f); path.cubicTo(8, 3.2f, 17, 3.2f, 17, 9.5f); path.lineTo(17, 14);
            c.drawPath(path, paint);
            head(c, 17, 14.5f, 180, color);
        } else {
            float angle = turn == Route.LEFT || turn == Route.RIGHT ? 90 : turn == Route.SLIGHT_LEFT || turn == Route.SLIGHT_RIGHT ? 45
                    : turn == Route.SHARP_LEFT || turn == Route.SHARP_RIGHT ? 135 : turn == Route.KEEP_LEFT || turn == Route.KEEP_RIGHT ? 32 : 0;
            boolean fork = angle == 32;
            float stem = angle == 0 ? 12 : fork ? 11 : 9, bend = angle == 135 ? 8.5f : angle == 0 ? 8 : fork ? 13.5f : 10.5f;
            double a = Math.toRadians(angle);
            float s = (float) Math.sin(a), k = (float) Math.cos(a), reach = angle == 0 ? 2.5f : fork ? 9 : angle == 45 ? 8.5f : 7.5f, x = stem + s * reach, y = bend - k * reach;
            // Its edges: the round end of the stem, the head's three corners, the bend, and the other road.
            float left = Math.min(fork ? 5.5f : stem - 1.3f, x - 4 * k - .4f * s), right = Math.max(stem + 1.3f, Math.max(x + 4.6f * s, x + 4 * k - .4f * s));
            float top = Math.min(y - 4.6f * k, y - 4 * s + .4f * k), bottom = 22.3f;
            if (angle == 135) top = bend - .3f;
            c.translate(12 - (left + right) / 2, 12 - (top + bottom) / 2);
            if (fork) {
                stroke(other, 2.2f);
                path.moveTo(11, 13); path.lineTo(6.6f, 5);
                c.drawPath(path, paint);
                path.reset();
            }
            stroke(color, 2.6f);
            path.moveTo(stem, 21);
            if (angle == 0) path.lineTo(x, y);
            else {
                float soft = 2.6f;
                path.lineTo(stem, bend + soft);
                path.cubicTo(stem, bend + soft * .3f, stem + s * soft * .3f, bend - k * soft * .3f, stem + s * soft, bend - k * soft);
                path.lineTo(x, y);
            }
            c.drawPath(path, paint);
            head(c, x, y, angle, color);
        }
        done(c);
        if (turn == Route.ROUNDABOUT && exit > 0) {
            fill(color);
            paint.setTypeface(Theme.medium);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(size * .26f);
            c.drawText(String.valueOf(exit), cx, cy + size * .053f + digit, paint);
        }
    }

    /** Solid arrow head whose base sits at x, y; 0 degrees points up. */
    private void head(Canvas c, float x, float y, float angle, int color) {
        double a = Math.toRadians(angle);
        float s = (float) Math.sin(a), k = (float) Math.cos(a);
        path.reset();
        path.moveTo(x + 4.6f * s, y - 4.6f * k);
        path.lineTo(x + 4 * k - .4f * s, y + 4 * s + .4f * k);
        path.lineTo(x - 4 * k - .4f * s, y - 4 * s + .4f * k);
        path.close();
        fill(color);
        c.drawPath(path, paint);
    }

    private void lamp(Canvas c, int icon) {
        path.moveTo(12.5f, 5); path.cubicTo(18, 5, 21.5f, 8, 21.5f, 12); path.cubicTo(21.5f, 16, 18, 19, 12.5f, 19);
        path.cubicTo(11, 15, 11, 9, 12.5f, 5); path.close();
        float drop = icon == HIGH_BEAM ? 0 : 1.8f;
        for (int i = 0; i < 4; i++) {
            float y = 6.2f + i * 3.6f;
            path.moveTo(9, y); path.lineTo(2.5f, y + drop);
        }
        if (icon == FOG) { path.moveTo(5.8f, 4); path.cubicTo(4.6f, 8, 7, 12, 5.8f, 21); }
        c.drawPath(path, paint);
    }

    private void skip(Canvas c, boolean back) {
        paint.setStyle(Paint.Style.FILL);
        c.save();
        if (back) { c.translate(24, 0); c.scale(-1, 1); }
        path.moveTo(4.5f, 5); path.lineTo(15.5f, 12); path.lineTo(4.5f, 19); path.close();
        c.drawPath(path, paint);
        bar(c, 17, 5, 19.4f, 19, .8f);
        c.restore();
    }

    /** Solid direction arrow, pointing left at turn = -1 and right at 1. */
    void turn(Canvas c, float cx, float cy, float size, int direction, int color) {
        fill(color);
        path.reset();
        if (Flip.on) direction = -direction; // left stays left
        float s = size / 24 * direction;
        float a = size / 24;
        path.moveTo(cx + 11 * s, cy);
        path.lineTo(cx + 0.5f * s, cy - 9.5f * a);
        path.lineTo(cx + 0.5f * s, cy - 4.2f * a);
        path.lineTo(cx - 10 * s, cy - 4.2f * a);
        path.lineTo(cx - 10 * s, cy + 4.2f * a);
        path.lineTo(cx + 0.5f * s, cy + 4.2f * a);
        path.lineTo(cx + 0.5f * s, cy + 9.5f * a);
        path.close();
        c.drawPath(path, paint);
    }

    void battery(Canvas c, float left, float cy, float w, float h, float percent, int frame, int level) {
        stroke(frame, 1.6f);
        rect.set(left, cy - h / 2, left + w, cy + h / 2);
        c.drawRoundRect(rect, 4, 4, paint);
        fill(frame);
        bar(c, left + w + 2.4f, cy - 3.4f, left + w + 4.8f, cy + 3.4f, 1.2f);
        fill(level);
        float in = 3;
        bar(c, left + in, cy - h / 2 + in, left + in + Math.max(2, (w - 2 * in) * Mat.clamp(percent / 100, 0, 1)), cy + h / 2 - in, 1.6f);
    }

    /** level 0 to 3, or -1: no connection. */
    void wifi(Canvas c, int level, float cx, float cy, float size, int on, int off) {
        grid(c, cx, cy, size);
        for (int i = 3; i > 0; i--) {
            float r = 1.2f + i * 4.4f;
            stroke(level >= i ? on : off, 2.1f);
            rect.set(12 - r, 18.4f - r, 12 + r, 18.4f + r);
            c.drawArc(rect, 225, 90, false, paint);
        }
        fill(level >= 0 ? on : off);
        c.drawCircle(12, 17.8f, 1.7f, paint);
        if (level < 0) {
            stroke(on, 2);
            c.drawLine(5, 4.4f, 19, 20, paint);
        }
        done(c);
    }

    /** state: 1 a phone is connected, 0 none is, -1 switched off. */
    void bluetooth(Canvas c, int state, float cx, float cy, float size, int on, int off) {
        draw(c, BLUETOOTH, cx, cy, size, state > 0 ? on : off);
        if (state >= 0) return;
        float u = size / 24;
        stroke(on, 2 * u);
        c.drawLine(cx - 7 * u, cy - 7.6f * u, cx + 7 * u, cy + 8 * u, paint);
    }

    /** part: 0 silent to 1. */
    void volume(Canvas c, float part, float cx, float cy, float size, int color) {
        grid(c, cx, cy, size);
        path.reset();
        path.moveTo(3.4f, 9.3f); path.lineTo(6.8f, 9.3f); path.lineTo(11.6f, 5.2f); path.lineTo(11.6f, 18.8f); path.lineTo(6.8f, 14.7f); path.lineTo(3.4f, 14.7f);
        path.close();
        fill(color);
        c.drawPath(path, paint);
        stroke(color, 1.7f);
        c.drawPath(path, paint); // rounds its corners
        if (part <= 0) {
            c.drawLine(15.6f, 9.4f, 20.8f, 14.6f, paint);
            c.drawLine(20.8f, 9.4f, 15.6f, 14.6f, paint);
        } else for (int i = 0; i < 2; i++) if (i == 0 || part > .4f) {
            float r = 4 + i * 3.9f;
            rect.set(12.2f - r, 12 - r, 12.2f + r, 12 + r);
            c.drawArc(rect, -45, 90, false, paint);
        }
        done(c);
    }

    /** level 0 to 4. */
    void cell(Canvas c, int level, float cx, float cy, float size, int on, int off) {
        float u = size / 24;
        for (int n = 0; n < 4; n++) {
            int i = Flip.on ? 3 - n : n;
            fill(level > n ? on : off);
            float l = cx + (-8.6f + i * 4.6f) * u;
            bar(c, l, cy + (3 - n * 3.6f) * u, l + 3.2f * u, cy + 7.6f * u, 1.2f * u);
        }
    }

    /** WMO weather code as a picture. */
    void weather(Canvas c, int code, boolean day, float cx, float cy, float size, Theme t) {
        grid(c, cx, cy, size);
        boolean clear = code == 0, partly = code == 1 || code == 2, fog = code == 45 || code == 48, storm = code >= 95;
        boolean rain = code >= 51 && code <= 67 || code >= 80 && code <= 82 || storm;
        if (clear || partly) {
            float x = partly ? 15.5f : 12, y = partly ? 8.5f : 12, r = partly ? 3.6f : 4.6f;
            if (day) {
                fill(t.amber);
                c.drawCircle(x, y, r, paint);
                stroke(t.amber, 1.5f);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                    c.drawLine(x + ca * (r + 1.9f), y + sa * (r + 1.9f), x + ca * (r + 3.6f), y + sa * (r + 3.6f), paint);
                }
            } else {
                fill(t.second);
                path.reset();
                path.moveTo(x + 1, y - r); path.cubicTo(x - r * 1.5f, y - r, x - r * 1.5f, y + r * 1.1f, x + 1, y + r);
                path.cubicTo(x + r * .9f, y + r * .9f, x + r, y + r * .3f, x + r, y + r * .2f);
                path.cubicTo(x - r * .1f, y + r * .5f, x - r * .5f, y - r * .4f, x + 1, y - r); path.close();
                c.drawPath(path, paint);
            }
        }
        if (!clear) {
            float up = rain ? -3 : 1;
            fill(t.night ? 0xffd5dae2 : 0xff9aa4b1);
            path.reset();
            path.moveTo(6.6f, 17 + up); path.cubicTo(1.6f, 17 + up, 1.8f, 10.6f + up, 6.2f, 10.6f + up);
            path.cubicTo(7, 5.2f + up, 14.6f, 5.2f + up, 15.4f, 10 + up);
            path.cubicTo(20.4f, 9.6f + up, 20.8f, 17 + up, 16, 17 + up); path.close();
            c.drawPath(path, paint);
            stroke(fog ? (t.night ? 0xffd5dae2 : 0xff9aa4b1) : t.blue, 1.6f);
            if (fog) { c.drawLine(5, 20.6f, 17, 20.6f, paint); }
            if (rain) {
                c.drawLine(7.4f, 17, 6.2f, 20.6f, paint);
                if (!storm) c.drawLine(11.6f, 17, 10.4f, 20.6f, paint);
                c.drawLine(15.8f, 17, 14.6f, 20.6f, paint);
            }
            if (storm) {
                fill(t.amber);
                path.reset();
                path.moveTo(12.4f, 13.5f); path.lineTo(8.8f, 18.6f); path.lineTo(11.2f, 18.6f); path.lineTo(10, 23);
                path.lineTo(14.2f, 17); path.lineTo(11.8f, 17); path.close();
                c.drawPath(path, paint);
            }
        }
        done(c);
    }

    private void bar(Canvas c, float l, float t, float r, float b, float round) {
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, round, round, paint);
    }

    /** A rounded frame, with the brush as it is. */
    private void frame(Canvas c, float l, float t, float r, float b, float round) {
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, round, round, paint);
    }

    private void fill(int color) {
        stroke(color, 0);
        paint.setStyle(outlines() ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width + 2 * around / unit);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(rim(color));
    }
}
