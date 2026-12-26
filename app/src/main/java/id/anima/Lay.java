package id.anima;

/**
 * How the road under the driving car lies: its lanes, the half for the traffic that comes the other way, ramps, bridges
 * and bends, at places a few metres apart from behind the car to where the road fades out. The places are fixed to the
 * road and come towards the car with it, so a third lane begins where it really begins. Without anything known it is a
 * plain road of three lanes. No Android classes.
 */
final class Lay {
    /** The places, metres between them, and where the first one is when the car stands exactly on one. */
    static final int N = 17;
    static final float STEP = 5, FIRST = -15;
    /**
     * What is known of each. Metres to the right of the car's middle: the outer lines of the own lanes, of those that come
     * towards the car (equal if there are none), and the inner and outer line of a ramp at the left and at the right.
     */
    static final int L = 0, R = 1, A = 2, B = 3, SINK = 4, WALL = 5, MID = 6, RAIL = 7, LP = 8, LQ = 9, RP = 10, RQ = 11,
            /** 0: no lines, .5: only at the edges, 1: also between the lanes. */
            PAINT = 12,
            /** 1 / metres to the left as the map has it, and how far that is to be believed. */
            TURN = 13, TRUST = 14,
            /** 1: there are trees and houses; 0 in a tunnel. SINK: metres that the land lies below, WALL: height of the parapet, MID, RAIL: of the kerb and the barrier between the two halves. */
            OPEN = 15,
            /** 1: street lamps stand there; a toll road has them only where roads part or meet. */
            LIT = 16,
            /** Metres above the land; below 0 on the way into a tunnel. */
            HIGH = 17,
            /** 0: the ramp at the left or right has become a street of its own there, see Strip. */
            LV = 18, RV = 19,
            /** 1: a toll road, with a steel barrier at its edges instead of a painted kerb. */
            GUARD = 20, F = 21;
    static final float LANE = 3.5f, EDGE = 5.2f;
    /** All that are metres to the right. */
    static final int[] ACROSS = {L, R, A, B, LP, LQ, RP, RQ};
    private static final float[] PLAIN = {-EDGE, EDGE, EDGE, EDGE, 0, 0, 0, 0, -EDGE, -EDGE, EDGE, EDGE, 1, 0, 0, 1, 1, 0, 1, 1, 0};

    /** Everything about all places, F numbers each. */
    final float[] v = new float[N * F];
    /** How far the car is past the place at FIRST, 0 to STEP. */
    float past;
    /** The next place where a ramp has come clear of the road: metres to it or not a number, at which side (-1 left), how clearly its signs are seen, and what they say, if known. */
    float noseAt = Float.NaN, nose;
    int noseSide = -1;
    /** Whether what they say belongs to that place, and not to a ramp before or behind it. */
    boolean named;
    Board fork;
    float forkAt;
    /** How far the camera looks up to the signs, and how far it has come down because the road leads below another one or below signs. */
    float look, under, sign;
    /** The other streets nearby. */
    private final java.util.Map<Long, Strip> strips = new java.util.LinkedHashMap<>();
    /** All of them as they are to be drawn, see Strip.HEAD and Strip.EACH: heads and places, one street after the other. */
    float[] street = new float[4096];
    int streets;
    /** What stands at the edge of the road by itself. */
    final Thing[] things = new Thing[6];
    /** Metres between road and ramp from which on something stands between them; before that it is painted with chevrons. */
    static final float GORE = 2.4f;
    /** Seconds in which the road takes on what has just been found out about it: far ahead, and where everybody sees it. */
    private static final float SOON = .45f, SEEN = 1.6f;
    private Lanes.Plan plan;
    /** Metres for which the road stays as it was when suddenly nobody knows where the car is. */
    private static final float HOLD = 70;
    /** Metres driven since the plan was made. */
    private float gone;
    /** Metres driven at all; begins again before the steps get too coarse. */
    float driven;
    private boolean fresh = true;
    /** Another number as soon as anything here has changed. */
    int news;
    /**
     * Changing lanes: the road keeps its shape, and the car moves over it. Everything lies so many metres further right than v says,
     * until the car has reached its new lane; yaw is how far its nose points to the right meanwhile, radians.
     */
    float shift, yaw;
    /** Where the car wants to be, coming gently, and how fast it moves; so it also turns back gently halfway. */
    private float aim, slide;
    private float aside, until = 9999;

    Lay() { for (int i = 0; i < N; i++) plain(v, i * F); }

    static void plain(float[] to, int at) { System.arraycopy(PLAIN, 0, to, at, F); }

    void copy(Lay o) {
        System.arraycopy(o.v, 0, v, 0, v.length);
        news = o.news;
        past = o.past;
        noseAt = o.noseAt;
        nose = o.nose;
        noseSide = o.noseSide;
        named = o.named;
        fork = o.fork;
        look = o.look;
        under = o.under;
        sign = o.sign;
        sight = o.sight;
        shift = o.shift;
        yaw = o.yaw;
        if (street.length < o.streets) street = new float[o.street.length];
        System.arraycopy(o.street, 0, street, 0, streets = o.streets);
        for (int i = 0; i < things.length; i++) {
            if (o.things[i] == null) things[i] = null;
            else {
                if (things[i] == null) things[i] = new Thing();
                things[i].copy(o.things[i]);
            }
        }
    }

    float x(int i) { return FIRST - past + i * STEP; }

    /** What is known now, or null for nothing. now: at once, because nobody has seen the road yet. at: driven, when the car was where the plan was made for. */
    void plan(Lanes.Plan p, boolean now, float at) {
        news++;
        if (p == null && plan != null && !now && gone < HOLD) return; // for a moment nobody knows: it stays as it was
        plan = p;
        gone = driven - at;
        fresh |= now;
        if (p != null) lane(p);
        for (int i = 0; i < things.length; i++) if (things[i] != null && things[i].at > sight) things[i] = null;
        for (Strip s : strips.values()) s.wanted = false;
        if (p == null) return;
        for (Strip s : p.strips) {
            for (int i = 0; i < s.n; i++) s.x[i] -= gone;
            strips.put(s.id, s.after(strips.get(s.id), fresh));
        }
        if (p.board != null && p.boardAt - gone < 140) {
            fork = p.board;
            forkAt = p.boardAt - gone;
        }
        // What is in sight stays where it stands, however GPS wavers.
        for (Thing t : p.things) {
            t.at -= gone;
            int free = -1;
            for (int i = 0; i < things.length; i++) {
                if (things[i] == null) free = free < 0 ? i : free;
                else if (things[i].same(t) || t.kind == Thing.OVER && things[i].kind == Thing.OVER && Math.abs(things[i].at - t.at) < 70) free = 99; // one over the road at a time
            }
            if (free < 0 || free > things.length || t.at < 25) continue;
            things[free] = t;
        }
    }

    /** Another lane than before: at first nothing is seen of it, see shift. */
    private void lane(Lanes.Plan p) {
        float d = until > 0 && !fresh ? aside - p.aside : 0; // behind the exit it is another road
        aside = p.aside;
        until = p.until - gone;
        if (Math.abs(d) > .1f) {
            shift -= d;
            aim -= d;
            for (int i = 0; i < N; i++) for (int f : ACROSS) v[i * F + f] += d;
            for (Strip s : strips.values()) for (int i = 0; i < s.n; i++) s.cz[i] += d;
        }
        // The lane to an exit is the road's own or the ramp's; that is only another name for it.
        for (int i = 0; i < N; i++) {
            int o = i * F;
            target(i);
            renamed(o, L, LP, LQ, LV, -1);
            renamed(o, R, RP, RQ, RV, 1);
        }
    }

    private void renamed(int o, int e, int in, int out, int seen, int side) {
        if (v[o + seen] < .8f || Math.abs(want[in] - want[e]) > .01f || Math.abs(v[o + in] - v[o + e]) > .01f || Math.abs(want[out] - v[o + out]) > .5f || Math.abs(want[e] - v[o + e]) < 1) return;
        float outer = v[o + out];
        v[o + e] = v[o + in] = Math.abs(want[out] - want[e]) < .01f ? outer : side < 0 ? Math.max(want[e], outer) : Math.min(want[e], outer);
    }

    /** How quickly the car sets off to another lane and gets there, 1 / seconds, and metres per second to the side at most; below 14 m/s it is slower, and when it stands it stays. */
    private static final float SETS_OFF = 1.7f, GETS_THERE = 2.1f, ASIDE = 1.9f, FLOWS = 14;

    /** Seconds that it takes to another lane, and how far the nose turns at most, radians. */
    private static final float TAKES = 3.4f, MOST_YAW = .13f;
    /** From the middle of the car to the edge of the road at least, metres. */
    private static final float WITHIN = 1.55f;

    /** Whatever is known late: the car is never seen beside its road. */
    private void stay(float v) {
        float least = -99, most = 99;
        for (float x = -2; x < 40; x += 2) { // in time for what comes
            float later = 1.5f * Math.max(0, x) / Math.max(v, 4);
            least = Math.max(least, WITHIN - Math.max(at(x, R), Mat.lerp(at(x, R), at(x, RQ), at(x, RV))) - later);
            most = Math.min(most, -WITHIN - Math.min(at(x, L), Mat.lerp(at(x, L), at(x, LQ), at(x, LV))) + later);
        }
        if (least > most) least = most = (least + most) / 2;
        float to = Mat.clamp(shift, Math.min(0, least), Math.max(0, most));
        aim = Mat.clamp(aim, Math.min(0, least), Math.max(0, most));
        if (to == shift) return;
        shift = to;
        slide = 0;
    }

    private boolean slide(float metres, float dt) {
        if (fresh) shift = aim = slide = yaw = 0;
        if (dt <= 0 || shift == 0 && aim == 0) return false;
        // Slower at low speed, but done before the road divides.
        float v = Math.max(0, metres / dt), t = dt * Mat.clamp(Math.max(v / FLOWS, until > 0 && until < 200 ? TAKES * v / Math.max(until - 12, 6) : 0), 0, v > FLOWS ? 1.6f : 1);
        if (v <= 0) t = 0;
        aim -= Mat.clamp(aim * (1 - (float) Math.exp(-SETS_OFF * t)), -ASIDE * t, ASIDE * t);
        float e = shift - aim, k = (slide + GETS_THERE * e) * t, less = (float) Math.exp(-GETS_THERE * t);
        shift = aim + (e + k) * less;
        slide = (slide - GETS_THERE * k) * less;
        yaw = Mat.clamp(-slide * t / dt / Math.max(v, 4), -MOST_YAW, MOST_YAW);
        stay(v);
        if (Math.abs(shift) < .004f && Math.abs(aim) < .004f && Math.abs(slide) < .01f) shift = aim = slide = yaw = 0;
        return true;
    }

    /** Metres from which on something at the road can be seen. */
    private static final float SEEN_FROM = 58, FARTHEST = 104;
    /** How fast it goes, metres per second, and from how far what stands or leads over the road is seen: the faster the farther, so that there is time to read it. */
    private float pace;
    float sight = SEEN_FROM;

    private void sight(float metres, float dt) {
        if (dt <= 0) return;
        pace += (Math.max(0, metres / dt) - pace) * (1 - (float) Math.exp(-dt / .8f));
        sight = Mat.clamp(SEEN_FROM + (pace - 12) * 2.6f, SEEN_FROM, FARTHEST);
    }

    private final float[] want = new float[F];

    /** One that nobody knows of any more fades where it is, and a new one comes up in its place: none is drawn in or pushed out of the road. */
    private void ramp(int o, int e, int in, int out, int seen) {
        boolean is = Math.abs(v[o + out] - v[o + e]) > .3f, will = Math.abs(want[out] - want[e]) > .3f;
        // Lanes that change hands between the road and its ramp stay where they are, and so does the ramp the car is on.
        if (is == will || Math.abs(want[e] - v[o + e]) > 1 || Math.abs(shift) > .1f) return;
        if (is && v[o + seen] > .02f) {
            want[in] = v[o + in] + want[e] - v[o + e];
            want[out] = v[o + out] + want[e] - v[o + e];
            want[seen] = 0;
            return;
        }
        // The rest of one that is there already grows out of the road.
        if (will && (goes(o - F, e, out, seen) || goes(o + F, e, out, seen))) return;
        v[o + in] = v[o + e] + want[in] - want[e];
        v[o + out] = v[o + e] + want[out] - want[e];
        v[o + seen] = 0;
    }

    private boolean goes(int o, int e, int out, int seen) {
        return o >= 0 && o < N * F && v[o + seen] > .1f && Math.abs(v[o + out] - v[o + e]) > .3f;
    }

    /** The car has moved on. True if anything of the road has changed its shape. */
    boolean move(float metres, float dt) {
        gone += metres;
        driven += metres;
        past += metres;
        while (past >= STEP) {
            past -= STEP;
            System.arraycopy(v, F, v, 0, v.length - F);
            target(N - 1);
            System.arraycopy(want, 0, v, v.length - F, F); // far ahead, where nothing is seen of it yet
        }
        while (past < 0) {
            past += STEP;
            System.arraycopy(v, 0, v, F, v.length - F);
            target(0);
            System.arraycopy(want, 0, v, 0, F);
        }
        until -= metres;
        sight(metres, dt);
        boolean moves = slide(metres, dt);
        for (int i = 0; i < N; i++) {
            float k = fresh ? 1 : 1 - (float) Math.exp(-dt / Mat.lerp(SEEN, SOON, Mat.clamp((x(i) - 25) / 30, 0, 1)));
            target(i);
            ramp(i * F, L, LP, LQ, LV);
            ramp(i * F, R, RP, RQ, RV);
            for (int f = 0; f < F; f++) {
                float d = want[f] - v[i * F + f];
                if (Math.abs(d) < (f == TURN ? 1e-6f : .002f)) v[i * F + f] = want[f];
                else {
                    v[i * F + f] += d * k;
                    moves |= Math.abs(d) > (f == TURN ? 2e-5f : .002f);
                }
            }
        }
        moves |= streets(metres, dt);
        fresh = false;
        for (int i = 0; i < things.length; i++) if (things[i] != null) {
            things[i].at -= metres;
            if (things[i].at < -15) things[i] = null;
            else if (things[i].at < sight + 4) moves |= things[i].show < 1 && (things[i].show = Math.min(1, things[i].show + dt / .5f)) > 0;
        }
        moves |= nose(metres, dt);
        // On a toll road it always looks that far, elsewhere only when there is something to read.
        boolean read = nose > 0 && named || plan != null && plan.sure >= Lanes.SIGN && plan.way.size == Route.Way.MOTORWAY && gone < 330;
        for (Thing t : things) read |= t != null && t.kind == Thing.OVER && t.at < sight + 22;
        float was = look;
        look = Mat.clamp(look + (read ? dt / .8f : -dt / 1.2f), 0, 1);
        moves |= look != was;
        if (moves || metres != 0) news++;
        return moves;
    }

    /** Brings the other streets to their places, and writes down those in sight. */
    private boolean streets(float metres, float dt) {
        boolean moves = false, over = false;
        streets = 0;
        for (java.util.Iterator<Strip> all = strips.values().iterator(); all.hasNext(); ) {
            Strip s = all.next();
            boolean seen = false;
            int head = streets;
            for (int i = 0; i < s.n; i++) {
                s.x[i] -= metres;
                s.cx[i] -= metres;
                float k = 1 - (float) Math.exp(-dt / Mat.lerp(SEEN, SOON, Mat.clamp((s.cx[i] - 25) / 30, 0, 1)));
                s.cx[i] += (s.x[i] - s.cx[i]) * k;
                s.cz[i] += (s.z[i] - s.cz[i]) * k;
                s.ch[i] += (s.h[i] - s.ch[i]) * k;
                float to = s.wanted && gone < 330 ? s.a[i] : 0, d = to - s.ca[i];
                // What becomes a ramp of this road stays until that is there.
                boolean left = s.cz[i] < 0;
                float ramp = left ? at(s.cx[i], L) - at(s.cx[i], LQ) : at(s.cx[i], RQ) - at(s.cx[i], R);
                if (d < 0 && s.wanted && ramp > 1 && at(s.cx[i], left ? LV : RV) < .88f) d = 0;
                s.ca[i] = Mat.clamp(s.ca[i] + Mat.clamp(d, -dt / .5f, dt / .5f), 0, 1);
                seen |= s.ca[i] > 0 && s.cx[i] > -16 && s.cx[i] < reach(s, i);
                moves |= Math.abs(s.x[i] - s.cx[i]) + Math.abs(s.z[i] - s.cz[i]) > .01f || d != 0;
            }
            if (!s.wanted && !seen) {
                all.remove();
                continue;
            }
            if (!seen) continue;
            if (street.length < streets + Strip.HEAD + s.n * Strip.EACH) street = java.util.Arrays.copyOf(street, street.length * 2 + s.n * Strip.EACH);
            streets += Strip.HEAD;
            int n = 0;
            for (int i = 0; i < s.n; i++) {
                // One place more than is seen at each end.
                boolean here = false;
                for (int k = Math.max(0, i - 1); k <= Math.min(s.n - 1, i + 1); k++) here |= s.cx[k] > -16 && s.cx[k] < reach(s, k);
                float y = s.ch[i] - at(s.cx[i], HIGH);
                street[streets++] = s.cx[i];
                street[streets++] = s.cz[i];
                street[streets++] = y;
                street[streets++] = here ? s.ca[i] : 0;
                n++;
                over |= y > 3.6f && s.ca[i] > .5f && s.cx[i] > -5 && s.cx[i] < sight && s.cz[i] > at(s.cx[i], L) - 2 && s.cz[i] < at(s.cx[i], R) + 2;
            }
            street[head] = n;
            street[head + 1] = s.half;
            street[head + 2] = s.lanes;
            street[head + 3] = s.size;
            street[head + 4] = s.oneway ? 1 : 0;
            street[head + 5] = s.from * s.step;
            street[head + 6] = s.step;
        }
        boolean hangs = false;
        for (Thing t : things) if (t != null && t.at < sight + 20) {
            hangs |= t.kind == Thing.OVER;
            over |= t.kind == Thing.GATE;
        }
        over |= hangs;
        float was = under, before = sign;
        float down = dt / Mat.clamp(1.4f - pace * .02f, .8f, 1.1f);
        sign = Mat.clamp(sign + (hangs ? down : -dt / 1.4f), 0, 1);
        under = Mat.clamp(under + (over ? down : -dt / 1.4f), 0, 1);
        return moves | under != was | sign != before;
    }

    /** Metres ahead up to which a place of a street can be seen: those above from farther away. */
    private float reach(Strip s, int i) { return s.ch[i] - at(s.cx[i], HIGH) > 1.2f ? sight + 8 : 66; }

    /** Finds where the ramp has come clear of the road. */
    private boolean nose(float metres, float dt) {
        forkAt -= metres;
        if (forkAt < -150) fork = null;
        noseAt = Float.NaN;
        for (int i = 0; i < N - 1 && Float.isNaN(noseAt); i++) for (int side = -1; side < 2; side += 2) {
            float a = gap(i, side), b = gap(i + 1, side), at;
            if (a >= GORE || b < GORE || (at = x(i) + STEP * (GORE - a) / (b - a)) < -9) continue;
            noseAt = at;
            noseSide = side;
            break;
        }
        named = fork != null && fork.left == (noseSide < 0) != fork.takes && Math.abs(noseAt - forkAt - 55) < 75;
        float was = nose;
        boolean sure = plan != null && plan.sure >= Lanes.SIGN && plan.way.size >= Route.Way.LARGE && gone < 330;
        nose = Float.isNaN(noseAt) ? 0 : Mat.clamp(nose + (sure ? dt / .5f : -dt / .5f), 0, 1);
        return nose != was;
    }

    private float gap(int i, int side) { return side < 0 ? v[i * F + L] - v[i * F + LP] : v[i * F + RP] - v[i * F + R]; }

    private void target(int i) {
        if (plan == null || gone > 330) { // without GPS nobody knows for long
            plain(want, 0);
            return;
        }
        float s = Mat.clamp((gone + x(i) - Lanes.Plan.FROM) / STEP, 0, plan.n - 1.001f), t = s - (int) s;
        int a = (int) s * F;
        for (int f = 0; f < F; f++) want[f] = Mat.lerp(plan.v[a + f], plan.v[a + F + f], t);
    }

    // ---- for drawing

    /** Of each place: metres ahead and to the left, the direction of the road there, and how much it turns. */
    final float[] line = new float[N * 4];

    /**
     * Works out where the road goes. bend: what the front wheels say, 1 / metres to the left. Near the car they are right, further on
     * the map is, as far as it is sure; in a tight turn only the wheels count.
     */
    void bend(float bend) {
        float tight = Mat.smooth(Mat.clamp((Math.abs(bend) - .012f) / .012f, 0, 1));
        for (int i = 0; i < N; i++) {
            float x = x(i), wheels = Math.max(tight, (float) Math.exp(-Math.max(0, x) / 14));
            line[i * 4 + 3] = Mat.lerp(bend, v[i * F + TURN], v[i * F + TRUST] * (1 - wheels));
        }
        for (int way = -1; way < 2; way += 2) {
            // From the car on, half a metre at a time: x ahead, z to the right, the angle to the left.
            float x = 0, z = 0, a = 0, at = 0;
            int i = way > 0 ? (int) Math.ceil((-FIRST + past) / STEP) : (int) Math.floor((-FIRST + past) / STEP);
            if (way < 0 && x(i) == 0) i--;
            for (; i >= 0 && i < N; i += way) {
                float to = x(i), all = Math.abs(to - at);
                int n = Math.max(1, (int) Math.ceil(all));
                float d = (to - at) / n;
                for (int k = 0; k < n; k++) {
                    float turn = Math.abs(a) >= 1.3f ? 0 : turn(at + (k + .5f) * d), half = a + turn * d / 2;
                    x += Math.cos(half) * d;
                    z -= Math.sin(half) * d;
                    a += turn * d;
                }
                at = to;
                line[i * 4] = x;
                line[i * 4 + 1] = z;
                line[i * 4 + 2] = a;
            }
        }
    }

    private float turn(float x) {
        float s = Mat.clamp((x - x(0)) / STEP, 0, N - 1.001f), t = s - (int) s;
        int i = (int) s * 4;
        return Mat.lerp(line[i + 3], line[i + 7], t);
    }

    /** One of the numbers at a place that many metres ahead. */
    float at(float x, int f) {
        float s = Mat.clamp((x - x(0)) / STEP, 0, N - 1.001f), t = s - (int) s;
        int i = (int) s * F + f;
        return Mat.lerp(v[i], v[i + F], t);
    }

    /** The outer line at the left and at the right. */
    static float left(float[] v, int i) { return v[i + LV] > .5f ? Math.min(v[i + L], v[i + LQ]) : v[i + L]; }
    static float right(float[] v, int i) { return Math.max(Math.max(v[i + R], v[i + B]), v[i + RV] > .5f ? v[i + RQ] : v[i + R]); }

    /** Another street, as places a few metres apart, always the same ones: metres ahead and to the right, above the land, and whether it is shown. */
    static final class Strip {
        /** Numbers before each street: how many places, half its width, lanes, kind, one way, metres at the first place and between two. And of each place. */
        static final int HEAD = 7, EACH = 4;
        long id;
        /** Which place of the street the first one is. */
        int from;
        final int n;
        float half, step;
        int lanes, size;
        boolean oneway, wanted = true;
        /** As it is known, and as it is seen now. */
        final float[] x, z, h, a, cx, cz, ch, ca;

        Strip(int n) {
            this.n = n;
            x = new float[n];
            z = new float[n];
            h = new float[n];
            a = new float[n];
            cx = new float[n];
            cz = new float[n];
            ch = new float[n];
            ca = new float[n];
        }

        /** Begins where it was seen last. now: nobody has seen the road yet. */
        Strip after(Strip o, boolean now) {
            for (int i = 0; i < n; i++) {
                int k = o == null ? -1 : i + from - o.from;
                boolean was = k >= 0 && k < o.n && Math.abs(o.cx[k] - x[i]) < 15 && Math.abs(o.cz[k] - z[i]) < 15;
                cx[i] = was ? o.cx[k] : x[i];
                cz[i] = was ? o.cz[k] : z[i];
                ch[i] = was ? o.ch[k] : h[i];
                ca[i] = was ? o.ca[k] : now || x[i] > 58 ? a[i] : 0;
            }
            return this;
        }
    }

    /** What is written over a fork: where the ramp leads, and where the road goes on. */
    static final class Board {
        Route.Sign ramp, on;
        /** The exit's name and number, and what comes along the road behind it; null if not known. */
        String exit, number;
        String[] next;
        /** Lanes that go straight on. */
        int lanes = 2;
        /** A toll road: its exits have their own way of being written. */
        boolean toll;
        /** The ramp leaves to the left; there is a route, and it takes the ramp. */
        boolean left, guided, takes;
        /** Painted, see SignPainter. */
        java.nio.ByteBuffer art;

        boolean same(Board o) {
            return o != null && left == o.left && guided == o.guided && takes == o.takes && java.util.Objects.equals(exit, o.exit) && java.util.Objects.equals(number, o.number) && text(ramp).equals(text(o.ramp)) && text(on).equals(text(o.on));
        }
        private static String text(Route.Sign s) { return s == null ? "" : String.join(";", s.places); }
    }

    /** A kilometre post, a railway that crosses the road (km 1: with gates), a toll gate (way: its name), the sign where a toll road begins, or the signs over the road before it divides. */
    static final class Thing {
        static final int POST = 0, TOLL = 1, OVER = 2, WARN = 3, GATE = 4, RAILS = 5;
        /** What a yellow sign warns of: another road joins, or gets a lane of its own, this one joins another, the road gets narrower, a railway with gates or without. Below 0: the same from the right. */
        static final int MERGES = 1, ADDED = 2, JOINS = 3, NARROW = 4, TRAINS = 5, TRAIN = 6;
        /** The kilometre, metres to the fork, or what it warns of. */
        int kind, km;
        /** A away from where the kilometres are counted from, B towards it; of a yellow sign its place, so that it is known again. */
        String way = "";
        /** Metres ahead, and how clearly it is seen. */
        float at, show;
        /** Of a toll gate: how far it reaches to the left and right of the middle of this road, where others pass below the same roof. */
        float from, to;
        java.nio.ByteBuffer art;
        Board board;

        void copy(Thing o) { kind = o.kind; km = o.km; way = o.way; at = o.at; show = o.show; art = o.art; board = o.board; from = o.from; to = o.to; }
        boolean same(Thing o) { return kind == o.kind && km == o.km && way.equals(o.way) && (board == null || board.same(o.board)); }
    }
}
