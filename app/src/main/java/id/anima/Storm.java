package id.anima;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;

/**
 * Tries what no hand would have the patience for: opens, closes, pulls and turns back, one upon the other in any order and much faster than it can move, and
 * looks each time whether all is where it belongs once it has come to rest. In the demo of a debug build only:
 * am start -n id.anima/.HomeActivity --ez demo true --ei storm ROUNDS [--ei seed N] [--es with PACKAGE]; what it finds stands in the log under AnimaStorm.
 */
final class Storm {
    static final String TAG = "AnimaStorm";
    /** The motion has this many seconds to come to rest, by its own time: a unit that draws slowly is not wrong. But at some time it has to be over. */
    private static final float REST = 3.5f;
    private static final long MOST_MS = 20_000;

    interface Home {
        Stage stage();
        void open(Intent i, GuestView.Put put);
        /** From the drawer, as if it had been touched there. */
        void choose(String id);
        void drawer(boolean beside);
        void settings(String page);
        void touch(int what);
        int tabs();
        void home();
        void back();
        void car(Intent as);
        /** What still moves, or null. */
        String moves();
        /** What is not as it should be, or null. */
        String wrong();
    }

    private final Home home;
    private final View root;
    private final Random r;
    private final String with;
    private final int rounds;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Deque<String> did = new ArrayDeque<>();
    private int round, left, bad;
    private long since;
    private float passed;
    boolean over;
    /** A finger on the screen: where it is, where it goes, in how many steps. */
    private float x, y, toX, toY;
    private int steps;
    private long down;

    Storm(Home home, View root, int rounds, int seed, String with) {
        this.home = home;
        this.root = root;
        this.rounds = rounds;
        this.with = with;
        r = new Random(seed);
        next();
    }

    private void next() {
        if (round++ >= rounds) {
            Log.i(TAG, "over: " + rounds + " rounds, " + bad + " wrong");
            over = true;
            return;
        }
        did.clear();
        left = 3 + r.nextInt(14);
        main.post(this::act);
    }

    private long pause() { return r.nextInt(5) == 0 ? 300 + r.nextInt(500) : r.nextInt(3) == 0 ? 0 : r.nextInt(220); }

    private void act() {
        if (steps > 0) {
            finger();
            main.postDelayed(this::act, 12);
            return;
        }
        if (left-- <= 0) {
            since = SystemClock.uptimeMillis();
            passed = home.stage().passed;
            main.postDelayed(this::look, 300);
            return;
        }
        String what = one();
        did.add(what);
        main.postDelayed(this::act, steps > 0 ? 12 : pause());
    }

    private String one() {
        String id = Rooms.ID[r.nextInt(Rooms.ID.length)];
        switch (r.nextInt(20)) {
            case 0: case 1: home.open(Rooms.intent(id), GuestView.Put.THERE); return "open " + id;
            case 2: home.open(Rooms.intent(id), GuestView.Put.BESIDE); return "beside " + id;
            case 3: home.drawer(r.nextInt(4) == 0); return "drawer";
            case 4: case 5: home.choose(r.nextInt(4) == 0 ? AppsView.MAP : id); return "choose " + id;
            case 6: home.settings(r.nextBoolean() ? "looks" : "units"); return "settings";
            case 7: case 8: home.touch(GuestPainter.CLOSE); return "close";
            case 9: home.touch(GuestPainter.MAP); return "map";
            case 10: {
                int n = r.nextInt(Math.max(1, home.tabs()));
                if (home.tabs() > 0) home.touch(GuestPainter.TAB + n);
                return "tab " + n;
            }
            case 11: home.back(); return "back";
            case 12: home.home(); return "home";
            case 13: {
                boolean drives = r.nextBoolean();
                home.car(new Intent().putExtra("gear", drives ? "d" : r.nextBoolean() ? "p" : "r").putExtra("drive", drives ? "yes" : "no"));
                return drives ? "drive" : "park";
            }
            case 14: case 15: {
                String lit = new String[]{"left", "right", "low"}[r.nextInt(3)];
                home.car(new Intent().putExtra("lamps", lit));
                return "lamps " + lit;
            }
            case 16: {
                boolean near = r.nextBoolean();
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < 16; i++) all.append(i == 0 ? "" : ",").append(near ? 20 + r.nextInt(200) : 250);
                home.car(new Intent().putExtra("park", all.toString()));
                return near ? "something near" : "nothing near";
            }
            case 17:
                if (with != null) {
                    Intent i = root.getContext().getPackageManager().getLaunchIntentForPackage(with);
                    if (i != null) home.open(i, r.nextBoolean() ? GuestView.Put.BESIDE : GuestView.Put.THERE);
                    return "app";
                }
            default: return pull();
        }
    }

    /** A finger on the edge to the car or on a border between two views, or anywhere from the left over the drawer. */
    private String pull() {
        Stage s = home.stage();
        CarScene.Frame f = s.frame;
        float from = -1, across = f.width * (r.nextFloat() - .5f);
        String what = "edge";
        if (s.panes.count > 1 && r.nextBoolean()) {
            int b = s.panes.border(1 + r.nextInt(s.panes.count - 1));
            if (b > 0) {
                from = s.panes.edge[b] + 5;
                what = "border";
            }
        }
        if (from < 0) from = f.tall ? f.width / 2f : Mat.clamp(f.left + 11, 11, f.width - 11);
        float k = Theme.scale, high = f.tall && what.equals("edge") ? Mat.clamp(f.inset - 11, 11, f.height - 11) : f.bar + HudPainter.middle(f);
        boolean up = f.tall && what.equals("edge");
        x = from * k;
        y = high * k;
        toX = up ? x : Mat.clamp(from + across, 0, f.width) * k;
        toY = up ? Mat.clamp(high + f.height * (r.nextFloat() - .5f), 0, f.height) * k : y;
        if (f.flip) {
            x = f.width * k - x;
            toX = f.width * k - toX;
        }
        steps = 2 + r.nextInt(24);
        down = SystemClock.uptimeMillis();
        send(MotionEvent.ACTION_DOWN);
        return what + " to " + Math.round((up ? toY : toX) / k);
    }

    private void finger() {
        x += (toX - x) / steps;
        y += (toY - y) / steps;
        if (r.nextInt(30) == 0) { // meanwhile something opens by itself, as the parking view does
            home.open(Rooms.intent(Rooms.PARKING), GuestView.Put.MEANWHILE);
            did.add("(parking comes)");
        }
        steps--;
        send(steps == 0 ? r.nextInt(12) == 0 ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE);
    }

    private void send(int action) {
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        root.dispatchTouchEvent(e);
        e.recycle();
    }

    private void look() {
        String wrong = home.moves();
        if (wrong == null) wrong = home.wrong();
        else wrong = "never comes to rest: " + wrong;
        if (wrong != null && home.stage().passed - passed < REST && SystemClock.uptimeMillis() - since < MOST_MS) {
            main.postDelayed(this::look, 200);
            return;
        }
        if (wrong != null) {
            bad++;
            Log.w(TAG, "round " + round + ": " + wrong + " after " + did);
        }
        next();
    }
}
