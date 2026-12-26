package id.anima;

/**
 * What stands beside the car, side by side: the map, other apps, or both, and how they share the room.
 * How many of them there may be, the width of the screen says. No Android classes, so the PC can test it.
 */
final class Panes {
    /** So many the widest screen has room for; how many this one has, and how many beside the car. */
    static final int ROOM = 6;
    static int most = 3, beside = 2;
    private static final int EACH = 460;
    /** The map; all other numbers are GuestView's windows. */
    static final int MAP = -1, NOTHING = -2;
    /** GuestView's numbers behind those of the apps: the dashcam, the launcher's own views (see Rooms), and the two panels. */
    static final int ROOMS = 2, CAMERA = ROOM, OWN = CAMERA + 1, APPS = OWN + ROOMS, SETTINGS = APPS + 1;
    /** The least width of one, in the measure of the layout: what a phone's app needs to look right. Pulled further it does not get narrower but slides out of the picture. */
    static final int LEAST = 420;
    /** What a panel needs beside others: the names in its list, and a page that is not cramped. */
    static final int PANEL = 720;
    /** Of a view in the hand so little is left that it counts as closed, and pixels a second from which a movement is a flick. */
    private static final float GONE = 40, FLICK = 700;

    final int[] view = new int[ROOM];
    int count = 1;
    /** The borders, with both ends, as parts of the room: where they belong. Where they are seen, see below. */
    final float[] to = new float[ROOM + 1];
    /** The app that was touched last: it is closed, goes back, or makes room for another one. MAP if there is none. */
    int active = MAP;
    /** The border in the hand, or 0. */
    int held;
    /** The pull of the spring on them, and on the edge to the car, so that all of them move together: from rest without a jerk, and without going too far. */
    static final float PULL = 17;

    Panes() {
        java.util.Arrays.fill(view, NOTHING);
        view[0] = seen[0] = MAP;
        to[1] = at[1] = 1;
    }

    /** width: that of the screen in the measure of the layout; own: what the user wants at most, or 0. Three is what every screen gets, more only where each stays usable. */
    static void fit(int width, boolean tall, int own) {
        most = tall ? 3 : Math.max(3, Math.min(ROOM, width / EACH));
        if (own > 0) most = Math.max(2, Math.min(most, own));
        beside = tall ? most - 1 : Math.max(1, Math.min(most - 1, width * 2 / 3 / LEAST));
    }

    int index(int v) {
        for (int i = 0; i < count; i++) if (view[i] == v) return i;
        return -1;
    }

    boolean has(int v) { return index(v) >= 0; }
    boolean map() { return has(MAP); }
    boolean apps() { return count > 1 || !map(); }

    private void touched(int v) {
        if (v != MAP) active = v;
        else if (active == MAP || !has(active)) {
            active = view[count - 1];
            if (active == MAP && count > 1) active = view[count - 2];
        }
        held = 0;
    }

    private void equal() {
        for (int i = 0; i <= count; i++) to[i] = i / (float) count;
    }

    /** v gets all the room. */
    void only(int v) {
        view[0] = v;
        count = 1;
        equal();
        active = v;
        held = 0;
    }

    /** v comes in the place of another one. */
    void show(int v) {
        if (!has(v)) swap(count == 1 || active == MAP ? view[count - 1] : active, v);
        touched(v);
    }

    /** v comes beside the others; all get the same room. The map comes first, an app last. */
    void add(int v) { insert(v, v == MAP ? 0 : count); }

    /** The same with v as the i-th from the left; one that is there already moves to that place. */
    void insert(int v, int i) {
        if (has(v)) {
            move(v, i);
            return;
        }
        if (count >= most) {
            show(v);
            return;
        }
        i = Math.max(0, Math.min(count, i));
        count++;
        for (int b = count - 1; b > i; b--) view[b] = view[b - 1];
        view[i] = v;
        equal();
        touched(v);
    }

    private void move(int v, int to) {
        int from = index(v);
        if (to > from) to--; // counted while it still stood there
        to = Math.max(0, Math.min(count - 1, to));
        for (int i = from; i != to; i += to > from ? 1 : -1) view[i] = view[i + (to > from ? 1 : -1)];
        view[to] = v;
        touched(v);
    }

    /** v takes the place of old. */
    void replace(int old, int v) {
        if (old == v) return;
        if (!has(old)) {
            show(v);
            return;
        }
        if (has(v)) { // both are seen: they change places
            int a = index(old), b = index(v);
            view[a] = v;
            view[b] = old;
        } else swap(old, v);
        touched(v);
    }

    private void swap(int old, int v) { view[index(old)] = v; }

    /** v goes. False if nothing else is there. */
    boolean remove(int v) {
        int i = index(v);
        if (i < 0) return true;
        if (count == 1) return false;
        for (int b = i; b < count - 1; b++) view[b] = view[b + 1];
        count--;
        equal();
        touched(MAP);
        return true;
    }

    /** What had to make way for a view that takes all the room for a while, such as the one for parking. */
    private int[] kept;
    private int keptActive;

    void alone(int v) {
        kept = has(v) ? null : java.util.Arrays.copyOf(view, count);
        keptActive = active;
        only(v);
    }

    /** It goes, and what stood there before comes again. False if that has changed meanwhile. */
    boolean back(int v) {
        int[] k = kept;
        kept = null;
        if (k == null || count != 1 || view[0] != v || k.length > most) return false;
        count = k.length;
        System.arraycopy(k, 0, view, 0, count);
        equal();
        active = keptActive;
        return true;
    }

    /** What stood there before a panel came. */
    private int[] was;
    private float[] wasTo;
    private int wasActive;
    /** The panel has taken the place of all of it. */
    private boolean covers;

    static boolean panel(int v) { return v >= APPS; }

    /** Which of the panels is there, or NOTHING. */
    int panel() { return has(APPS) ? APPS : has(SETTINGS) ? SETTINGS : NOTHING; }

    /** A panel lies in the place of all that stood there; that comes back when it goes. */
    boolean covers() { return covers && panel() != NOTHING; }

    /** A panel comes at the outer side, or if there is no room for it beside the others in the place of all of them. True if they have moved together for it. */
    boolean enter(int v, boolean fits) {
        if (has(v)) {
            active = v;
            return false;
        }
        int old = panel();
        if (old == NOTHING) {
            was = java.util.Arrays.copyOf(view, count);
            wasTo = to.clone();
            wasActive = active;
            covers = !(fits &= count < most);
        } else fits = false;
        if (old != NOTHING) swap(old, v);
        else if (fits) insert(v, 0);
        else only(v);
        touched(v);
        return fits;
    }

    /** The first of them gets this part of the room, the others share the rest as they did before. */
    void give(float part) {
        for (int i = 1; i < count; i++) to[i] = part + (1 - part) * (wasTo != null && was.length == count - 1 ? wasTo[i - 1] : (i - 1f) / (count - 1));
    }

    /** A panel goes: what stood there before it is back, as far as nobody has changed it since. */
    void leave(int v) {
        if (!has(v)) return;
        if (covers && count == 1 && was != null) {
            count = Math.min(was.length, most);
            System.arraycopy(was, 0, view, 0, count);
            equal();
        } else if (!remove(v)) only(MAP);
        held = 0;
        if (was != null && java.util.Arrays.equals(was, java.util.Arrays.copyOf(view, count))) System.arraycopy(wasTo, 0, to, 0, to.length);
        active = was != null && has(wasActive) ? wasActive : active == v || !has(active) ? view[count - 1] : active;
        was = null;
        covers = false;
    }

    /** An app has been closed, so that it cannot come back. */
    void forget(int v) {
        if (was == null || !covers) return;
        int n = 0;
        int[] left = new int[was.length];
        for (int w : was) if (w != v) left[n++] = w;
        if (n == was.length) return;
        if (n == 0) left[n++] = MAP;
        was = java.util.Arrays.copyOf(left, n);
        for (int i = 0; i <= n; i++) wasTo[i] = i / (float) n;
    }

    /** The one that goes when there are too many. */
    int spare() {
        for (int i = count - 1; i > 0; i--) if (view[i] != active && view[i] != MAP) return view[i];
        return view[count - 1] == active ? view[count - 2] : view[count - 1];
    }

    /** A finger holds border i at x; room: what all of them share, in the same measure. */
    void pull(int i, float x, float room) {
        held = i;
        to[i] = Mat.clamp(x / room, to[i - 1], to[i + 1]);
    }

    /** Let go at vx: returns the view that has been pushed out by more than half or with a flick, or NOTHING; then the border goes back to where both have what they need. */
    int letGo(float room, float vx) {
        int i = held;
        held = 0;
        if (i == 0 || i >= count) return NOTHING;
        float l = (to[i] - to[i - 1]) * room, r = (to[i + 1] - to[i]) * room;
        if (l < LEAST && l <= r && (vx < -FLICK || l < LEAST / 2f && vx < FLICK)) return view[i - 1];
        return r < LEAST && (vx > FLICK || r < LEAST / 2f && vx > -FLICK) ? view[i] : NOTHING;
    }

    /** The finger has pushed a view out completely. */
    boolean gone(float room) { return held > 0 && held < count && Math.min(to[held] - to[held - 1], to[held + 1] - to[held]) * room < GONE; }

    /** The room that they need beside the car. */
    int least() { return Math.min(count, beside) * LEAST; }

    // ---- what is seen of all that: it follows, whatever is wanted meanwhile, and never by itself stays behind

    private static final int MOST = 2 * ROOM + 3;
    /** Seconds in which what changes is covered by the ground, and in which the new comes out of it. */
    private static final float COVER = .09f, BARE = .2f;
    /** So much a border may lie beside its place for a view to count as the same as before. */
    private static final float NEAR = .002f;

    /** What stands on the screen, from the left to the right, those on their way out included, and the borders between them with both ends. */
    int shown = 1;
    int[] seen = new int[MOST];
    float[] at = new float[MOST + 1];
    /** Where they lie on the screen, in the measure of the layout; Stage puts them there. */
    final float[] edge = new float[MOST + 1];
    /** It closes: its neighbours take its room. */
    private boolean[] goes = new boolean[MOST];
    private float[] speed = new float[MOST + 1];
    private final float[] aim = new float[MOST + 1];
    /** How far the ground covers a view, by its number + 1. */
    private final float[] shade = new float[SETTINGS + 2];
    /** All stands still until what is to change is covered; then the new stands there at once. */
    boolean fades;
    private boolean dissolve;
    /** A panel that slides over what it takes the place of; that stays seen until it is there. */
    int comes = NOTHING;

    /** What is wanted from now on comes by fading, not by sliding: nobody has pushed it there. */
    void fade() { dissolve = true; }

    /** Its place on the screen, or -1. */
    int sees(int v) {
        for (int j = 0; j < shown; j++) if (seen[j] == v) return j;
        return -1;
    }

    float shade(int v) { return shade[v + 1]; }

    /** Anything else than the map alone. */
    boolean busy() { return shown > 1 || seen[0] != MAP || shade[MAP + 1] > 0 || comes != NOTHING; }

    /** What is seen, without those that go, is what is wanted. */
    private boolean same() {
        int i = 0;
        for (int j = 0; j < shown; j++) {
            if (goes[j] && index(seen[j]) < 0) continue;
            if (goes[j] || i >= count || view[i++] != seen[j]) return false;
        }
        return i == count;
    }

    /** The border on the left of the i-th view as it is seen now, among at and edge; 0 while there is none to take hold of. */
    int border(int i) { return i > 0 && i < count && !fades && comes == NOTHING && same() ? sees(view[i]) : 0; }

    /** All is where it belongs. */
    boolean still() {
        if (held != 0 || fades || comes != NOTHING || shown != count || !same()) return false;
        for (int i = 0; i <= count; i++) if (at[i] != to[i]) return false;
        return true;
    }

    /** For Storm: how it stands. */
    String moves() {
        return java.util.Arrays.toString(java.util.Arrays.copyOf(seen, shown)) + " at " + java.util.Arrays.toString(java.util.Arrays.copyOf(at, shown + 1)) + " to " + java.util.Arrays.toString(java.util.Arrays.copyOf(view, count)) + " at " + java.util.Arrays.toString(java.util.Arrays.copyOf(to, count + 1))
                + (held != 0 ? " held " + held : "") + (fades ? " fades" : "") + (comes != NOTHING ? " comes " + comes : "");
    }

    /** It stands where it is to stand. */
    private boolean stays(int j) {
        int i = goes[j] ? -1 : index(seen[j]);
        return i >= 0 && Math.abs(at[j] - to[i]) < NEAR && Math.abs(at[j + 1] - to[i + 1]) < NEAR;
    }

    /** What is wanted stands there from now on. covered: what was not there before comes out of the ground. */
    void land(boolean covered) {
        for (int i = 0; i < count; i++) {
            int j = sees(view[i]);
            if (j < 0 || !stays(j)) shade[view[i] + 1] = covered ? 1 : 0;
        }
        shown = count;
        System.arraycopy(view, 0, seen, 0, count);
        System.arraycopy(to, 0, at, 0, count + 1);
        java.util.Arrays.fill(goes, false);
        java.util.Arrays.fill(speed, 0);
        fades = dissolve = false;
        comes = NOTHING;
    }

    /** Puts those that come between the others, without any width yet, and lets go those that are not wanted any more. False if this cannot be done by sliding: one takes the place of another, or they change places. */
    private boolean merge() {
        if (dissolve) return false;
        int stay = 0, gone = 0, last = -1;
        for (int j = 0; j < shown; j++) {
            int i = index(seen[j]);
            if (i < 0) gone += goes[j] ? 0 : 1;
            else if (i < last) return false;
            else {
                last = i;
                stay++;
            }
        }
        if (stay == 0 || gone > 0 && count > stay || shown + count - stay > MOST) return false;
        int[] s = new int[MOST];
        boolean[] g = new boolean[MOST];
        float[] a = new float[MOST + 1], v = new float[MOST + 1];
        int n = 0, next = 0;
        for (int j = 0; j <= shown; j++) {
            int i = j < shown ? index(seen[j]) : count;
            for (; i >= 0 && next < i; next++) {
                s[n++] = view[next];
                shade[view[next] + 1] = 0;
                a[n] = a[n - 1];
                v[n] = v[n - 1];
            }
            if (j == shown) break;
            s[n] = seen[j];
            g[n++] = i < 0;
            a[n] = at[j + 1];
            v[n] = speed[j + 1];
            if (i >= 0) next = i + 1;
        }
        seen = s;
        goes = g;
        at = a;
        speed = v;
        shown = n;
        return true;
    }

    /** The j-th is closed. */
    private void drop(int j) {
        for (int b = Math.max(j, 1); b < shown; b++) {
            at[b] = at[b + 1];
            speed[b] = speed[b + 1];
        }
        for (int k = j; k < shown - 1; k++) {
            seen[k] = seen[k + 1];
            goes[k] = goes[k + 1];
        }
        goes[--shown] = false;
    }

    private boolean calm(float dt) {
        boolean moving = false;
        for (int k = 0; k < shade.length; k++) if (shade[k] > 0) {
            shade[k] = Math.max(0, shade[k] - dt / BARE);
            moving = true;
        }
        return moving;
    }

    /**
     * One step towards what is wanted; true as long as anything moves. room: what the views share; home: the car gets the whole screen, and all of this goes out
     * with the edge as it is; away: nothing of it can be seen.
     */
    boolean step(float dt, float room, boolean home, boolean away) {
        float least = LEAST / room;
        if (held == 0 && count * least <= 1) for (int i = 1; i < count; i++) to[i] = Math.max(to[i - 1] + least, Math.min(to[i], 1 - (count - i) * least)); // in this order: where they just fit, both ends may differ by a rounding
        if (away) {
            boolean news = !still();
            land(false);
            return calm(1) | news;
        }
        if (same()) {
            fades = dissolve = false;
            comes = NOTHING;
        } else {
            if (comes != NOTHING && (!has(comes) || sees(comes) >= 0)) comes = NOTHING;
            if (comes != NOTHING || home) {
                fades = false;
                calm(dt);
                return true;
            }
            if (!fades) fades = !merge();
        }
        if (fades) {
            boolean covered = true;
            for (int j = 0; j < shown; j++) {
                int k = seen[j] + 1;
                shade[k] = stays(j) ? Math.max(0, shade[k] - dt / BARE) : Math.min(1, shade[k] + dt / COVER);
                covered &= stays(j) || shade[k] == 1;
            }
            if (covered) land(true);
            return true;
        }
        boolean moving = calm(dt) | held > 0;
        aim[0] = 0;
        for (int j = 0; j < shown; j++) aim[j + 1] = goes[j] ? aim[j] : to[index(seen[j]) + 1];
        aim[shown] = 1;
        float k = (float) Math.exp(-dt * PULL);
        int hand = held > 0 ? sees(view[held]) : 0; // that border is where the finger is
        for (int j = 0; j <= shown; j++) {
            if (at[j] == aim[j]) continue;
            moving = true;
            float d = at[j] - aim[j], v = speed[j], p = v + PULL * d;
            d = (d + p * dt) * k;
            speed[j] = (v - PULL * p * dt) * k;
            boolean there = hand > 0 && j == hand || Math.abs(d) < .0008f && Math.abs(speed[j]) < .02f;
            if (there) speed[j] = 0;
            at[j] = there ? aim[j] : Mat.clamp(aim[j] + d, 0, 1);
        }
        for (int j = hand - 1; j > 0; j--) at[j] = Math.min(at[j], at[j + 1]);
        for (int j = hand + 1; j <= shown; j++) at[j] = Math.max(at[j], at[j - 1]);
        for (int j = shown - 1; j >= 0; j--) if (goes[j] && (at[j + 1] - at[j]) * room < 1) drop(j);
        return moving;
    }
}
