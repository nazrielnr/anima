package id.anima;

/**
 * All motion on the screen, one step per frame: the edge between map and car, the camera, doors, lamps,
 * speed and card pages. No Android classes, so the PC can test it.
 */
final class Stage {
    static final int REST = 0, ROAD_ONLY = 1, MOVING = 2;
    /** Where the edge between map and car can rest: car over the whole screen, both, map over the whole screen. */
    static final int HOME = 0, BOTH = 1, MAP = 2;
    private static final float PAN = .28f, TILT = .16f;
    /** Pixels a second from which a movement counts as a flick. */
    private static final float FLICK = 700;
    /** The same where the edge can rest anywhere: there a hand often lets go while it still moves a little. */
    private static final float FREE_FLICK = 1600;
    /** How firmly the edge is drawn to its place. */
    private static final float EDGE_PULL = 10.5f;
    /** Seconds from the showroom to the road and back, and to another look at the car; and how much quicker than evenly that sets off. */
    private static final float PASSAGE = 1.2f, GLANCE = .8f, HASTE = 1.6f;
    /** How bright the front glows with the small lamps, which are all that the head unit knows of. */
    static final float SMALL_LAMPS = .45f;
    private static final long BACK_BEHIND_MS = 5000, AFTER_CLOSE_MS = 2500;

    final CarScene.Frame frame = new CarScene.Frame();
    final float[] label = new float[CarState.PARTS];
    float speed = Float.NaN, left, right, page;
    /** How far the car has turned from the showroom (0) to the road (1). */
    private float drive;
    /** Where the edge is, from HOME over BOTH to MAP, and where it is going. Follows the finger while held. */
    float split;
    int splitTo;
    /** Where it rests in a car that stands, unless the user chooses: the car over the whole screen in P and while the lever is not known, both in D and on a route. */
    int stands = HOME;
    boolean splitHeld;
    /** What stands beside the car. */
    final Panes panes = new Panes();
    /** With both on the screen the user can change the car's part: where they have put the edge, or 0, and where it is now. */
    int chosen;
    /** The same for as long as two views share that part, 0 until the user has changed it; then both get as much as an app needs. */
    private int shared;
    /** One of the two has been pushed out, and the app that is left has kept the room of both. */
    private boolean kept;
    /** How wide that part was when a finger took hold of the border between the two. */
    private int before;
    private float panel;
    /** The finger pulls the map out of its corner: up to its place the edge does not change that. */
    private boolean opens;
    /** 1: the cards lie side by side, 0: they are pages in the lower right corner. */
    float row = 1;
    /** The cards beside the map are put away: what the user wants, and how far it is, before easing. */
    boolean tucked, tuckHeld;
    float tuck;
    /** The card beside the music in the showroom: which of the others it shows, eased, and where that is going. */
    float side;
    int sideTo;
    boolean sideHeld;
    /** Status bar: the gear, how visible it is, and the lamps. */
    char gear;
    float geared;
    final float[] lamp = new float[StatusPainter.LAMPS];

    /** Where the car stands in the small map beside the large one, and how far that map reaches: a round piece around the corner of the screen. In the measure of the layout. */
    static final int CORNER_X = 230, CORNER_Y = 182, CORNER = 532;
    /** No road here is drawn more sharply bent, 1 / metres. */
    private static final float MOST_BEND = 1 / 24f;

    /** Model part numbers for FL, FR, RL, RR, TRUNK, HOOD; null until the model is read. */
    int[] node;
    boolean road, night, held;
    /** Whether the last step changed anything the panel and cards show, not just the car. */
    boolean panelMoved;
    int pageTarget;
    boolean pageHeld;

    private float zoom = 1, yaw = CarCamera.PARK_YAW, pitch = CarCamera.PARK_PITCH;
    private float yawSpeed, pitchSpeed, zoomSpeed;
    /** The user has turned the car: keep their view until it expires. */
    private boolean own;
    private long releasedAt, closedAt;
    private final float[] open = new float[CarState.PARTS];
    private float steering;
    private final boolean[] was = new boolean[CarState.PARTS];
    private boolean showDoors;
    private float lastLabels;
    private float splitSpeed, idle = 1;
    /**
     * Between the showroom and the road all goes as one movement: edge, view, distance and road set off, pass and arrive together.
     * gone: how much of its time is over, 1: none is under way. Each goes on with the speed it had then.
     */
    private float gone = 1, driveSpeed, passage = PASSAGE;
    private final float[] from = new float[6], fromSpeed = new float[6], goal = new float[6];
    private static final int DRIVE = 0, EDGE = 1, YAW = 2, PITCH = 3, UP = 4, NEAR = 5;
    /** Whether edge and view still belong to it; a finger or a door takes them out, and they go on by themselves. */
    private boolean leadsEdge, leadsView;
    /** What the user has chosen since the car set off or parked, or the use of the map changed, or -1; and what they like while driving. */
    private int choice = -1, onRoad = BOTH, map;
    /** Other apps are open beside the car, how far, how far they hide the map, and what the layout was before. */
    boolean guest;
    float apps, inside;
    private int layoutBefore, onRoadBefore;
    private boolean roadBefore;

    /**
     * What the one car is looked at for: PLAIN as always, CONDITION: from close by, with lines to what is known of its parts, ABOVE: from above, with what is around it.
     * There is never a second car on the screen: this one turns, and what stands around it comes and goes.
     */
    static final int PLAIN = 0, CONDITION = 1, ABOVE = 2;
    int look;
    /** It has the whole screen for as long as that lasts, unless the user pulls the edge. */
    private boolean whole;
    private int lookBefore;
    /** Where the edge would rest without it. */
    private int under;
    /** How far CONDITION is there, how far the car has the whole screen for it, and how far it is seen from above. */
    float doing, lone;
    private float up, upSpeed, near = 1, nearSpeed, alone;
    /** From where CONDITION is seen: degrees around the car and up, and how near. */
    private float lookYaw = 128, lookPitch = 30, lookNear = 1;
    /** What the look from above has to leave free at the foot. */
    float foot;
    /**
     * The picture of a camera stands where the map and the apps are, with the same edge to the car, which is pulled as always: BESIDE the car, or ALL of the
     * screen is its. It comes and goes with the edge if the car had the screen for itself, and fades in over what was there otherwise. How far it is there:
     */
    static final int NO_FILM = 0, BESIDE = 1, ALL = 2;
    int film;
    float filmed;
    /** How far it hides all that belongs to the map. */
    float veiled;
    /** Where the user has let the edge go while the car was seen from above: HOME, BOTH or MAP. The layout they like for map and apps stays as it is. */
    int pulled;
    /** The edge is not to be moved now. */
    boolean fixed;
    /** How far what is around the car is seen: it comes when the car stands as seen from above, and goes before it turns away. */
    float around;
    /** How far the car has the whole screen, seen from above. */
    float alone() { return Mat.smooth(alone) * Mat.clamp(1 - split, 0, 1); }
    /** How far the car's part is dark although it is day, as pictures of cameras are. */
    float dimmed;
    /** A card with a camera lies above the car, which goes down for it as long as it is there; how far; and how large the user likes it: 0, 1, 2. */
    boolean peek;
    float peeks;
    int peekSize = 1;
    /** Its place: left and upper edge from the corner of the screen, width and height. */
    final float[] card = new float[4];
    /** Width and height that it is to have. */
    final float[] cardTo = new float[2];
    private final float[] cardSpeed = new float[2];
    /** Width to height of that camera's picture, and as wide as it can be seen without getting coarse. */
    float peekShape = 16 / 9f, peekWide = 9999;
    private static final float[] PEEK = {.8f, 1, 1.3f};
    private static final float PEEK_MARGIN = 8, PEEK_MOST = .5f;
    /** With so much room at its side the card does not have to lie above the car. */
    private static final float ROOMY = 560;
    /** With less than this for the car the cards go away too. */
    private static final float TIGHT = 330;

    void look(int to, boolean whole) {
        look = to;
        this.whole = whole;
        if (to == PLAIN) splitTo = under; // what is opened now finds the layout as it was before
    }

    /** From where the car's condition is seen. */
    void view(float yaw, float pitch, float near) {
        if (yaw == lookYaw && pitch == lookPitch && near == lookNear) return;
        lookYaw = yaw;
        lookPitch = pitch;
        lookNear = near;
        own = held;
    }

    /** Whether the car has the whole screen because of what it is looked at for. */
    boolean whole() { return look != PLAIN && whole; }
    /** Where the edge rests as soon as that is over. */
    int under() { return under; }

    /** Puts everything in place without motion, for the first picture. */
    void settle(CarState s, long now) {
        for (int i = 0; i < 400; i++) step(.05f, s, now);
    }

    /** The user picks a layout by touch; it holds until the car sets off or parks, and for the next drive. */
    void choose(int layout) {
        choice = layout;
        if (road) onRoad = layout;
        own = held;
        whole = false;
        while (layout != MAP && panes.count > Panes.beside) panes.remove(panes.spare()); // so many and the car would be too much
    }

    /** The home key: the car over the whole screen, for now. What they like on the road stays as it is, so the next route or drive brings the map again. */
    void home(CarState s) {
        map = s.map; // a search that has just been closed for it must not bring the map back
        splitHeld = false;
        int liked = onRoad;
        look(PLAIN, false);
        choose(frame.tall ? BOTH : HOME);
        onRoad = liked;
    }

    /**
     * A panel comes. It stands beside the others where all of them have the room they need, and gets the width it likes, never less than is good for it; else it takes the place of all of them, so
     * that it is never squeezed into the corner of the screen. True if the others have moved together for it.
     */
    boolean enter(int panel, float likes) {
        boolean first = panes.panel() == Panes.NOTHING, whole = frame.tall || under == MAP;
        int others = panes.count * Panes.LEAST, usual = CarScene.Frame.usual(frame.width);
        boolean fits = panes.enter(panel, Panes.PANEL + others <= (whole ? frame.width : Math.max(rest(), usual)));
        if (first) wider = true;
        if (!fits) return false;
        float room = room(), least = Panes.LEAST / room;
        panes.give(Mat.clamp(Math.max(likes, Panes.PANEL) / room, least, Math.max(least, 1 - others / room)));
        return true;
    }

    /** A panel gets at least the usual part of the screen, also where the user has made the map narrower, until it goes or the edge is moved. */
    private boolean wider;

    /** What stands beside the car has a width of its own, not that of the map alone. */
    private boolean several() { return panes.count > 1 || kept || panes.covers() && shared != 0; }

    /** Another app is opened. */
    void guest() {
        if (!guest) {
            guest = true;
            layoutBefore = splitTo;
            onRoadBefore = onRoad;
            roadBefore = road;
        }
        if (splitTo == HOME) choose(BOTH);
    }

    /** The last one leaves. ended: the screen goes back to how it was before; otherwise the map takes the place as it is. */
    void alone(boolean ended) {
        if (!guest) return;
        guest = false;
        if (ended) {
            onRoad = onRoadBefore;
            choice = road == roadBefore ? layoutBefore : -1;
            splitTo = under = choice >= 0 ? choice : road ? onRoad : stands;
        } else if (choice < 0 && !road) choice = splitTo;
    }

    /** Pixels from the left where the car's part begins; on an upright screen from the status bar down. */
    static float edge(float split, int line, int span) {
        return split <= 1 ? line * split : line + (span - line) * (split - 1);
    }

    /** What the edge has to go from one end to the other. On an upright screen the row of cards with a small car always stays below the map. */
    private int span() { return frame.tall ? frame.height - frame.bar - STRIP : frame.width; }
    private static final int STRIP = 300;
    /** Where the edge lies with both on the screen: of an upright one this part belongs to the map. */
    private static final float UPPER = .52f;
    /** Where it is now, and beside the car's panel in the same place. */
    private int line;

    /** The least and the most that the car leaves for all else where both are on the screen. */
    private int least() { return frame.tall ? Math.min(460, span() / 2) : Math.max(frame.width / 3, panes.least()); }
    private int most() { return frame.tall ? Math.round(span() * .8f) : frame.width * 2 / 3; }

    /** Where the edge rests with both on the screen. */
    int rest() {
        int own = chosen != 0 ? chosen : frame.tall ? Math.round((frame.height - frame.bar) * UPPER) : CarScene.Frame.usual(frame.width);
        if (!frame.tall && several()) own = shared != 0 ? shared : Math.max(own, Math.max(2, panes.count) * Panes.LEAST);
        if (!frame.tall && wider && panes.panel() != Panes.NOTHING) own = Math.max(own, CarScene.Frame.usual(frame.width));
        return Math.max(least(), Math.min(own, most()));
    }

    /** The room for map and apps when all has come to rest; in the hand as it is. Behind a camera they keep the one that they will have again. */
    float room() { return frame.tall ? frame.width : splitHeld ? frame.room : (splitTo == BOTH && film == NO_FILM ? BOTH : under) == MAP ? frame.width : rest(); }

    /** The place to which the edge is going; in the hand the one where it would go if it were let go now. */
    int goal() { return !splitHeld ? splitTo : split < .5f ? HOME : split <= 1.5f ? BOTH : MAP; }
    /** Where it lies there with both on the screen. */
    int line() { return line; }

    /** The car has the screen for itself. The edge takes a while for the last hair's breadth, in which nothing beside the car can be seen any more. */
    boolean away() { return !splitHeld && (split == HOME || splitTo == HOME && split < NEARLY); }
    private static final float NEARLY = .01f;

    /** Seconds that the motion has had. Where a picture takes longer than a step may be, that is less than the clock says. */
    float passed;

    /** All is where it belongs. */
    boolean rests() { return !splitHeld && split == splitTo && (split != BOTH || line == rest()) && panes.still(); }

    /** For Storm: what keeps it from resting. */
    String moves() { return "edge " + split + (splitHeld ? " held" : "") + " to " + splitTo + ", at " + line + " to " + rest() + ", views " + panes.moves(); }

    private void panel(float x) {
        panel = x;
        line = Math.round(x);
        frame.panelLeft = frame.tall ? 0 : line;
    }

    /** The screen has another size: all goes to its place there. */
    void resize(Screen s) {
        if (frame.tall != s.tall) chosen = shared = 0;
        frame.tall = s.tall;
        frame.width = s.width;
        frame.height = s.height;
        frame.bar = Screen.bar;
        Panes.fit(s.width, s.tall, Settle.panes);
        while (panes.count > Panes.most) panes.remove(panes.spare());
        panes.land(false);
        panel(rest());
        place();
    }

    /** The finger moves the edge to x, on an upright screen counted from the status bar down. */
    void pull(float x) {
        if (!splitHeld) opens = split < 1;
        wider = false;
        splitHeld = true;
        leadsEdge = false;
        splitSpeed = 0;
        int w = span();
        if (opens && x >= line) opens = false;
        if (!opens) panel(Mat.clamp(x, least(), most()));
        int p = line;
        split = Mat.clamp(x <= p ? opens || x < least() ? x / p : 1 : x <= most() ? 1 : 1 + (x - p) / (w - p), HOME, MAP);
    }

    /** Let go at vx pixels a second: a flick goes on to the next place, otherwise the nearest one catches it. Between car and map the edge rests where it is. */
    void letGo(float vx) {
        splitHeld = false;
        float flick = split == 1 ? FREE_FLICK : FLICK;
        int to = vx > flick ? Math.min((int) split + 1, MAP) : vx < -flick ? Math.max((int) Math.ceil(split) - 1, HOME) : Math.round(split);
        if (look == ABOVE || film != NO_FILM) pulled = to;
        else choose(to);
        if (to == BOTH && !frame.tall && several()) shared = line;
        else if (to == BOTH) chosen = line;
        // Takes the finger's speed along, but only towards its goal and never so fast that it swings past.
        float way = Math.max(to, map == CarState.MAP_NEEDED ? BOTH : HOME) - split, most = EDGE_PULL * Math.abs(way);
        splitSpeed = Mat.clamp(vx / Math.max(1, split < 1 ? line : span() - line), way < 0 ? -most : 0, way > 0 ? most : 0);
    }

    /** The finger moves the border between two views to x. Where the right one has only what it needs, the edge to the car makes room for it. */
    void pullBorder(int i, float x) {
        if (!frame.tall && split == BOTH && splitTo == BOTH && !splitHeld && panes.count == 2) {
            if (panes.held == 0) before = line;
            shared = Math.round(Mat.clamp(x + Panes.LEAST, before, Math.max(before, most())));
            panel(shared);
            frame.room = shared;
        }
        panes.pull(i, x, frame.room);
    }

    /** The finger has pushed a view out completely. */
    boolean closes() { return panes.gone(frame.room); }

    /** Let go at vx pixels a second. Returns the view that has been pushed out, or Panes.NOTHING; what is left takes its place. */
    int letGoBorder(float vx) {
        int v = panes.letGo(frame.room, vx);
        if (!frame.tall && v != Panes.NOTHING && !Panes.panel(v) && split == BOTH && panes.count == 2) {
            if (v == Panes.MAP || !panes.map()) {
                shared = line;
                kept = true;
            } else chosen = line;
        }
        return v;
    }

    void drag(float dx, float dy) {
        own = held = true;
        leadsView = false;
        yaw -= dx * PAN;
        pitch = Mat.clamp(pitch + dy * TILT, CarCamera.MIN_PITCH, CarCamera.MAX_PITCH);
        yawSpeed = pitchSpeed = 0;
    }

    void pinch(float factor) {
        own = held = true;
        leadsView = false;
        zoom = Mat.clamp(zoom / factor, CarCamera.MIN_ZOOM, CarCamera.MAX_ZOOM);
    }

    void release(float vx, float vy, long now) {
        held = false;
        releasedAt = now;
        yawSpeed = Mat.clamp(-vx * PAN, -420, 420);
        pitchSpeed = Mat.clamp(vy * TILT, -160, 160);
    }

    /** A finger holds the cards this far away, 0 to 1. */
    void pullCards(float away) {
        tuckHeld = true;
        tuck = uneased(Mat.clamp(away, 0, 1));
    }

    /** Let go at vy pixels a second: a flick decides, otherwise the nearer end. */
    void letGoCards(float vy) {
        tuckHeld = false;
        tucked = Math.abs(vy) > FLICK ? vy > 0 : tuck > .5f;
    }

    /** What Mat.smooth turns into y. */
    private static float uneased(float y) {
        if (y <= 0 || y >= 1) return Mat.clamp(y, 0, 1);
        float lo = 0, hi = 1;
        for (int i = 0; i < 16; i++) {
            float mid = (lo + hi) / 2;
            if (Mat.smooth(mid) < y) lo = mid;
            else hi = mid;
        }
        return (lo + hi) / 2;
    }

    int step(float dt, CarState s, long now) {
        dt = Mat.clamp(dt, 0, .05f);
        passed += dt;
        boolean moving = false;

        if (s.map != map) {
            map = s.map;
            if (map == CarState.MAP_ROUTE && choice == HOME) choice = -1;
        }
        char g = s.gear();
        if (g == 'D' || g >= '1' && g <= '9' || map != CarState.MAP_FREE || frame.tall) stands = BOTH; // an upright screen has room for both
        else if (g != 'R') stands = HOME; // R changes nothing: on the way out of a parking place the lever goes to and fro
        boolean before = road;
        road = s.driving;
        if (road != before) {
            choice = -1;
            own = held;
        }
        splitTo = choice >= 0 ? choice : road ? onRoad : stands;
        if (map == CarState.MAP_NEEDED || guest && choice < 0) splitTo = Math.max(splitTo, BOTH);
        if (panes.count > Panes.beside) splitTo = MAP;
        under = splitTo;
        if (film != NO_FILM) splitTo = film == ALL ? MAP : BOTH;
        else if (whole() && map != CarState.MAP_NEEDED) splitTo = HOME;
        else if (look == ABOVE) splitTo = BOTH;
        if (road != before) {
            if (!road && pageTarget > 0) { // the card the driver had chosen goes along
                sideTo = Math.max(0, Math.min(pageTarget, Deck.size() - frame.slots()) - 1);
                if (row == 0) side = sideTo;
            }
        }
        if (road != before || look != lookBefore) {
            passage = look != lookBefore ? GLANCE : PASSAGE;
            if (look != lookBefore) own = held;
            lookBefore = look;
            depart();
        }
        kept &= panes.count == 1 && guest;
        if (!several()) shared = 0;
        moving |= gone < 1;
        if (gone < 1) {
            gone = Math.min(1, gone + dt / passage);
            float to = Mat.clamp(pass(DRIVE), 0, 1), high = Mat.clamp(pass(UP), 0, 1), close = pass(NEAR);
            if (dt > 0) {
                driveSpeed = (to - drive) / dt;
                upSpeed = (high - up) / dt;
                nearSpeed = (close - near) / dt;
            }
            drive = to;
            up = high;
            near = close;
        } else if (near != toNear()) {
            near = Math.abs(toNear() - near) < .001f ? toNear() : near + (toNear() - near) * (1 - (float) Math.exp(-dt * 6));
            moving = true;
        }
        moving |= doing != (doing = toward(doing, look == CONDITION ? 1 : 0, dt / .55f));
        moving |= lone != (lone = toward(lone, look == CONDITION || whole() ? 1 : 0, dt / .3f));
        boolean stands = look == ABOVE && up > .995f && Math.abs(yaw - CarCamera.ABOVE_YAW) < .5f && Math.abs(pitch - CarCamera.ABOVE_PITCH) < .5f;
        moving |= around != (around = toward(around, stands ? 1 : 0, dt / (stands ? .25f : .1f)));
        moving |= alone != (alone = toward(alone, look == ABOVE && whole ? 1 : 0, dt / .55f));
        boolean slides = film != NO_FILM ? split < .02f : filmed > 0 && splitTo == HOME && split > 0; // it goes with the edge
        moving |= filmed != (filmed = slides ? 1 : film == NO_FILM && split == HOME ? 0 : toward(filmed, film != NO_FILM ? 1 : 0, dt / .26f));
        moving |= veiled != (veiled = toward(veiled, film != NO_FILM || slides && split > .3f ? 1 : 0, dt / .26f));
        moving |= dimmed != (dimmed = toward(dimmed, film != NO_FILM || look == ABOVE && whole ? 1 : 0, dt / .3f));
        moving |= peeks != (peeks = toward(peeks, peek ? 1 : 0, dt / .42f));
        frame.looks = Math.max(Mat.smooth(doing), up);
        // The speed stays while the car is on the road, whatever it is looked at for.
        float going = frame.going;
        frame.going = road ? Math.max(drive, look != PLAIN ? toward(going, 1, dt / .35f) : up > 0 || doing > 0 ? going : drive) : Math.min(going, Math.max(drive, going - dt / .35f));
        if (!road && drive > frame.going) frame.going = drive;
        moving |= going != frame.going;
        if (split == HOME || split == MAP) moving |= panel(dt, rest()); // before the edge sets off, or it would arrive at the old place first
        moving |= edge(dt);
        if (!panes.fades || gone < 1 || split != splitTo) moving |= panel(dt, rest()); // first what changes is covered, then all of it moves
        float late = !frame.tall && split < BOTH && !splitHeld && splitTo == HOME ? rest() - line : 0, lag = frame.late;
        frame.late = Math.abs(late - lag) < .5f ? late : lag + (late - lag) * (1 - (float) Math.exp(-dt * 9));
        moving |= frame.late != lag;
        frame.room = frame.tall ? frame.width : Math.max(edge(split, line, span()), line);
        moving |= panes.step(dt, Math.max(1, room()), splitTo == HOME && !splitHeld, away()); // of the room to come, or borders would be pushed about on the way there
        moving |= idle != (idle = toward(idle, map == CarState.MAP_FREE && !guest ? 1 : 0, dt / .35f));
        moving |= apps != (apps = toward(apps, guest && splitTo > HOME ? 1 : 0, dt / .2f));
        int m = panes.sees(Panes.MAP);
        moving |= inside != (inside = m >= 0 ? Mat.smooth(panes.shade(Panes.MAP)) : Mat.clamp(split / .3f, 0, 1)); // on the way to the car alone the map's cards come when what hid it is nearly out
        frame.over = frame.tall ? 0 : Mat.smooth(Math.max(apps, filmed)) * Mat.smooth(Mat.clamp(split - 1, 0, 1)); // on an upright screen the row of cards always has its place
        row = frame.tall ? 1 : split < 1 ? 1 - Mat.clamp(split / .8f, 0, 1) : Mat.clamp((split - 1.3f) / .7f, 0, 1) * idle;
        moving |= tuckHeld || tuck != (tuck = toward(tuck, tucked ? 1 : 0, dt / .38f));
        frame.tuck = Mat.smooth(tuck) * (1 - Mat.smooth(row)); // side by side they are always there
        moving |= lay(dt);
        frame.away = Math.max(Math.max(frame.looks, up > 0 || look == ABOVE ? Mat.smooth(Mat.clamp(up * 2, 0, 1)) : 0), tight ? Mat.smooth(peeks) * goes : 0);
        frame.low = Math.max(frame.away, frame.tall ? 0 : Mat.smooth(tuck) * Mat.clamp(split, 0, 1));
        moving |= g != 0 && g != gear;
        if (g != 0) gear = g; // the old one fades out
        moving |= geared != (geared = toward(geared, g != 0 ? 1 : 0, dt / .2f));
        boolean aside = sideHeld;
        if (!sideHeld) {
            float p = side + (sideTo - side) * (1 - (float) Math.exp(-dt * 13));
            if (Math.abs(sideTo - p) < .002f) p = sideTo;
            aside = side != p;
            side = p;
        }
        moving |= aside;
        for (int i = 0; i < lamp.length; i++) moving |= lamp[i] != (lamp[i] = toward(lamp[i], StatusPainter.lit(s, i) ? 1 : 0, dt / .22f));
        float k = drive;
        moving |= dusk != (dusk = toward(dusk, night ? 1 : 0, dt / .7f));
        frame.night = Math.max(dusk, dimmed);
        panelMoved = moving;
        float labels = 0;

        boolean any = false, news = false;
        for (int i = 0; i < CarState.PARTS; i++) {
            boolean o = s.open[i];
            any |= o;
            news |= o && !was[i];
            was[i] = o;
            moving |= open[i] != (open[i] = toward(open[i], o ? 1 : 0, dt / .8f));
            moving |= label[i] != (label[i] = toward(label[i], o && open[i] > .55f ? 1 : 0, dt / .3f));
            if (node != null && node[i] >= 0) frame.open[node[i]] = Mat.smooth(open[i]);
            labels += label[i];
        }
        if (news) {
            showDoors = true;
            own = held;
        }
        if (any) closedAt = now;
        else if (showDoors) {
            if (now - closedAt > AFTER_CLOSE_MS) showDoors = false;
            moving = true;
        }

        boolean turned = camera(dt, now);
        moving |= turned;
        panelMoved |= labels > 0 && turned; // labels stay attached to their doors
        frame.drive = k;
        frame.yaw = yaw;
        frame.pitch = pitch;
        float exact = place(), slid = frame.tall ? 0 : Math.min(0, exact - frame.room); // on the way home all of it goes out at the left
        for (int i = 0; i <= panes.shown; i++) panes.edge[i] = slid + frame.room * panes.at[i];
        frame.mapLater = m > 0; // also while what stood before it is on its way out
        frame.mapFrom = slid + frame.room * (m >= 0 ? panes.at[m] : 0);
        float shown = frame.room * (m >= 0 ? panes.at[m + 1] - panes.at[m] : 1);
        frame.mapWide = Math.max(shown, Panes.LEAST); // with less than that it slides out as it is
        frame.map = frame.mapFrom + shown;
        frame.distance = near * zoom / Mat.lerp(1 / CarCamera.parkDistance(frame), 1 / CarCamera.DRIVE_DISTANCE, k); // so the car's size changes evenly
        frame.asideBy = frame.down = 0;
        moving |= beside != (beside = peeks == 0 ? besides() ? 1 : 0 : toward(beside, besides() ? 1 : 0, dt / .35f));
        if (peeks > 0 && goes < 1) makeWay();
        frame.above = up;
        if (up > 0) {
            overhead();
            frame.distance = 1 / Mat.lerp(1 / frame.distance, 1 / CarCamera.aboveDistance(frame), up);
        }

        boolean lamps = left != (left = toward(left, s.leftLit ? 1 : 0, dt / .09f));
        lamps |= right != (right = toward(right, s.rightLit ? 1 : 0, dt / .09f));
        frame.lampLeft = left;
        frame.lampRight = right;
        moving |= frame.brake != (frame.brake = toward(frame.brake, s.brake ? 1 : 0, dt / .10f));
        moving |= frame.head != (frame.head = toward(frame.head, s.highBeam ? 1.6f : s.headlight ? 1 : s.smallLamps ? SMALL_LAMPS : 0, dt / .2f));
        moving |= frame.tail != (frame.tail = toward(frame.tail, s.brake ? 1.5f : s.smallLamps || s.headlight ? .6f : 0, dt / .12f));

        boolean paged = pageHeld;
        if (!pageHeld) {
            float p = page + (pageTarget - page) * (1 - (float) Math.exp(-dt * 13));
            if (Math.abs(pageTarget - p) < .002f) p = pageTarget;
            paged = page != p;
            page = p;
        }
        moving |= lamps | paged;
        panelMoved |= lamps | paged | labels != lastLabels;
        lastLabels = labels;

        boolean easing = false;
        if (Float.isNaN(s.kmh)) speed = Float.NaN;
        else if (Float.isNaN(speed)) { speed = s.kmh; moving = true; }
        else if (speed != s.kmh) {
            speed += (s.kmh - speed) * (1 - (float) Math.exp(-dt * 7));
            if (Math.abs(speed - s.kmh) < .05f) speed = s.kmh;
            easing = true;
        }
        if (steering != s.steering) {
            steering += (s.steering - steering) * (1 - (float) Math.exp(-dt * 9));
            if (Math.abs(s.steering - steering) < .5f) steering = s.steering;
            frame.steer = (float) Math.toRadians(Mat.clamp(steering, -600, 600) / Vehicle.now.steering);
            easing = true;
        }
        boolean rolling = !Float.isNaN(speed) && speed > .3f;
        float metres = rolling ? speed / 3.6f * dt * (s.reverse ? -1 : 1) : 0;
        if (rolling) {
            frame.road += metres;
            if (Math.abs(frame.road) > 7500) frame.road %= Roadside.LENGTH; // keeps float steps small
        }
        // The road follows the front wheels, calmly: small corrections and tight parking turns do not throw it about.
        float want = Mat.clamp((float) Math.tan(frame.steer) / Vehicle.now.wheelbase, -MOST_BEND, MOST_BEND) * Mat.smooth(Mat.clamp(Math.abs(steering) / 8, 0, 1));
        if (drive > 0 && road && frame.bend != want) {
            frame.bend += (want - frame.bend) * (1 - (float) Math.exp(-dt * 3.2f));
            if (Math.abs(want - frame.bend) < .00005f) frame.bend = want;
            easing = true;
        } else if (!road) frame.bend = 0;
        if (road) easing |= frame.lay.move(metres, dt);
        return moving ? MOVING : rolling || easing ? ROAD_ONLY : REST;
    }

    /** Tells the frame where the edge is, and returns it exactly. */
    private float place() {
        float exact = edge(split, line, span());
        frame.mapped = split;
        if (frame.tall) {
            frame.split = frame.left = 0;
            frame.slip = 0;
            frame.deep = Math.round(exact);
            frame.inset = frame.bar + frame.deep + Math.round(drop);
        } else {
            frame.split = split;
            frame.left = Math.round(exact);
            frame.slip = exact - frame.left;
            frame.deep = frame.height - frame.bar;
            frame.inset = frame.bar + Math.round(drop);
        }
        return exact;
    }

    /** How dark it is by the hour. */
    private float dusk;
    /** So far the car's part begins lower than usual, and whether that leaves too little for the cards. */
    private float drop;
    /** 1: it is on the road, where the car goes down for the card and gets smaller, 0: it stands, and only makes a little way. */
    private float goes;
    private final float[] way = new float[3], other = new float[3];
    private boolean tight;
    /** While the car's condition is looked at: 1: the card lies beside car and names, 0: above them, and the upper names have to go. */
    private float beside;

    private boolean besides() { return !frame.tall && card[0] - 14 - CarCamera.begins(frame) > ROOMY; }

    /** What the card takes from the room for the names of the car's condition: from its side, and from above. */
    float cutSide() { return (frame.width - card[0] + 14) * Mat.smooth(beside) * Mat.smooth(peeks) * Mat.smooth(doing); }
    float cutAbove() { return (1 - Mat.smooth(beside)) * Mat.smooth(peeks) * Mat.smooth(doing); }
    /** So far down the speed goes for the card where the car itself does not. */
    float speedDown() { return (card[3] + 4 + PEEK_MARGIN) * Mat.smooth(peeks) * (1 - goes) * frame.going; }

    /** The car stands: it stays as large as it is, and only moves out of the way of the card. */
    private void makeWay() {
        float high = frame.height - frame.inset, part = Mat.smooth(peeks) * (1 - goes), looked = Mat.smooth(doing);
        CarCamera.clear(frame, card, high - Mat.lerp(CardPainter.UNDER + CardPainter.HEIGHT + 8, 24, frame.low), frame.tall ? 0 : 1 - Mat.clamp(split, 0, 1), way);
        if (looked > 0) {
            float side = Mat.smooth(beside);
            if (side > 0) {
                CarCamera.into(frame, CarCamera.begins(frame) - 30, card[0] - 24, true, other);
                for (int i = 0; i < 3; i++) way[i] = Mat.lerp(way[i], other[i], looked * side);
            }
            if (side < 1) {
                CarCamera.into(frame, card[1] + card[3] + 24 - frame.inset, high - 172, false, other);
                other[1] = Math.max(0, other[1]);
                for (int i = 0; i < 3; i++) way[i] = Mat.lerp(way[i], other[i], looked * (1 - side));
            }
        }
        frame.asideBy = way[0] * part;
        frame.down = way[1] * part;
        frame.distance /= Mat.lerp(1, way[2], part);
    }

    /**
     * The place of the card above the car, at the driver's side. It is as wide as the car's part is as long as nobody has moved the edge, and stays so when
     * the user makes more room for the car; its height comes from the camera, so that nothing is cut off. While an app opens or the edge moves it keeps its
     * size; only where it would then lie over an app, it goes to a smaller one afterwards. True while it does.
     */
    private boolean lay(float dt) {
        float top = frame.bar + (frame.tall ? frame.deep : 0);
        if (peeks == 0 || cardTo[0] == 0 || !splitHeld && split == splitTo && (split != BOTH || line == rest())) {
            float from = frame.tall ? 0 : rest(), high = frame.height - frame.bar - (frame.tall ? edge(splitTo, rest(), span()) : 0);
            float usual = frame.tall ? frame.width : frame.width - CarScene.Frame.usual(frame.width);
            cardTo[0] = Math.min(Math.min((usual - 2 * PEEK_MARGIN) * PEEK[Math.max(0, Math.min(2, peekSize))], frame.width - from - 2 * PEEK_MARGIN), Math.min(peekWide, high * PEEK_MOST * peekShape));
            cardTo[1] = cardTo[0] / peekShape;
        }
        boolean goes = false;
        for (int i = 0; i < 2; i++) {
            float d = card[2 + i] - cardTo[i], p = cardSpeed[i] + Panes.PULL * d, k = (float) Math.exp(-dt * Panes.PULL);
            if (d == 0) continue;
            d = (d + p * dt) * k;
            cardSpeed[i] = (cardSpeed[i] - Panes.PULL * p * dt) * k;
            if (peeks == 0 || Math.abs(d) < .5f && Math.abs(cardSpeed[i]) < 20) d = cardSpeed[i] = 0;
            card[2 + i] = cardTo[i] + d;
            goes = true;
        }
        float w = card[2], h = card[3];
        card[0] = frame.width - PEEK_MARGIN - w;
        card[1] = top + 4;
        this.goes = drive;
        drop = Math.min(h + 4 + PEEK_MARGIN, (frame.height - top) * .6f) * Mat.smooth(peeks) * drive; // the map may leave the car little height on its way
        tight = frame.height - top - h - 4 - PEEK_MARGIN - 150 < TIGHT;
        return goes;
    }

    /** Where the car stands and how large it is when it is seen from above: in its part of the screen, or in the middle of all of it. */
    private void overhead() {
        float from = frame.tall ? 0 : frame.left, wide = Math.max(frame.width - from, 200), high = frame.height - frame.inset;
        float head = frame.going > 0 && !whole ? 26 * frame.going : 0, below = Math.max(foot, 14);
        frame.metre = Math.min((high - head - below - 24) / (CarCamera.length() + 2 * CarCamera.AROUND), (wide - 24) / (CarCamera.breadth() + 2 * CarCamera.AROUND * .92f));
        frame.midX = from + wide / 2;
        frame.midY = head + (high - head - below) / 2;
    }

    private float toNear() { return look == CONDITION ? lookNear : 1; }

    /** The car drives now, or stands parked: everything sets off from where it is. */
    private void depart() {
        gone = 0;
        from[DRIVE] = drive;
        fromSpeed[DRIVE] = driveSpeed;
        goal[DRIVE] = road && look == PLAIN ? 1 : 0;
        from[UP] = up;
        fromSpeed[UP] = upSpeed;
        goal[UP] = look == ABOVE ? 1 : 0;
        from[NEAR] = near;
        fromSpeed[NEAR] = nearSpeed;
        goal[NEAR] = toNear();
        leadsEdge = !splitHeld;
        from[EDGE] = split;
        fromSpeed[EDGE] = splitSpeed;
        goal[EDGE] = splitTo;
        leadsView = !held;
        goal[YAW] = toYaw();
        goal[PITCH] = toPitch();
        shortWay(goal[YAW]);
        from[YAW] = yaw;
        fromSpeed[YAW] = yawSpeed;
        from[PITCH] = pitch;
        fromSpeed[PITCH] = pitchSpeed;
    }

    /** Where one of them is at this moment of the passage. */
    private float pass(int what) {
        float t = 1 - (float) Math.pow(1 - gone, HASTE), rest = 1 - t;
        return goal[what] + (from[what] - goal[what]) * (1 - Edges.ease(t)) + fromSpeed[what] * passage / HASTE * t * rest * rest * rest * (1 + 3 * t);
    }

    private float panelSpeed;

    /** The edge goes where it rests: at once where that is not seen, otherwise softly. */
    private boolean panel(float dt, int rest) {
        if (splitHeld || line == rest) {
            panelSpeed = 0;
            return false;
        }
        float d = (Math.round(panel) == line ? panel : line) - rest, w = Panes.PULL, k = (float) Math.exp(-dt * w), p = panelSpeed + w * d;
        d = (d + p * dt) * k;
        panelSpeed = (panelSpeed - w * p * dt) * k;
        int was = line;
        boolean unseen = split == HOME || split == MAP;
        panel(unseen || Math.abs(d) < .6f && Math.abs(panelSpeed) < 30 ? rest : rest + d);
        if (unseen && !frame.tall) frame.late += was - line; // the edge is not seen, but what stands in the panel is
        return true;
    }

    private boolean edge(float dt) {
        if (splitHeld) return true;
        leadsEdge &= splitTo == goal[EDGE];
        if (leadsEdge) {
            float to = Mat.clamp(pass(EDGE), HOME, MAP);
            if (dt > 0) splitSpeed = (to - split) / dt;
            split = to;
            if (gone < 1) return true;
            leadsEdge = false;
            split = splitTo;
            splitSpeed = 0;
            return true;
        }
        if (split == splitTo) return false;
        float w = EDGE_PULL, v = splitSpeed + (w * w * (splitTo - split) - 2 * w * splitSpeed) * dt, to = split + v * dt;
        splitSpeed = v;
        if (Math.abs(splitTo - to) < .0008f && Math.abs(v) < .02f || to < HOME || to > MAP) {
            to = Mat.clamp(to, HOME, MAP);
            if (Math.abs(splitTo - to) < .0008f) to = splitTo;
            splitSpeed = 0;
        }
        split = to;
        return true;
    }

    private boolean camera(float dt, long now) {
        if (held) return true;
        if (own) {
            boolean coast = Math.abs(yawSpeed) + Math.abs(pitchSpeed) > .8f;
            if (coast) {
                yaw += yawSpeed * dt;
                pitch = Mat.clamp(pitch + pitchSpeed * dt, CarCamera.MIN_PITCH, CarCamera.MAX_PITCH);
                float slow = (float) Math.exp(-dt * 3.4f);
                yawSpeed *= slow;
                pitchSpeed *= slow;
            } else yawSpeed = pitchSpeed = 0;
            // In the showroom the chosen view stays; while driving it returns behind the car.
            if (!road || look != PLAIN || now - releasedAt < BACK_BEHIND_MS) return coast || road;
            own = false;
        }
        float toYaw = toYaw(), toPitch = toPitch();
        zoomSpeed = spring(zoom, 1, zoomSpeed, dt);
        zoom += zoomSpeed * dt;
        leadsView &= toYaw == goal[YAW] && toPitch == goal[PITCH];
        if (leadsView) {
            float y = pass(YAW), p = pass(PITCH);
            if (dt > 0) {
                yawSpeed = (y - yaw) / dt;
                pitchSpeed = (p - pitch) / dt;
            }
            yaw = y;
            pitch = p;
            if (gone < 1) return true;
            leadsView = false;
            yawSpeed = pitchSpeed = 0;
        }
        shortWay(toYaw);
        yawSpeed = spring(yaw, toYaw, yawSpeed, dt);
        pitchSpeed = spring(pitch, toPitch, pitchSpeed, dt);
        yaw += yawSpeed * dt;
        pitch += pitchSpeed * dt;
        if (Math.abs(yaw - toYaw) + Math.abs(pitch - toPitch) + 50 * Math.abs(zoom - 1) < .05f
                && Math.abs(yawSpeed) + Math.abs(pitchSpeed) + 50 * Math.abs(zoomSpeed) < .2f) {
            yaw = toYaw;
            pitch = toPitch;
            zoom = 1;
            yawSpeed = pitchSpeed = zoomSpeed = 0;
            return false;
        }
        return true;
    }

    private float toYaw() { return look == CONDITION ? lookYaw : look == ABOVE ? CarCamera.ABOVE_YAW : road ? CarCamera.DRIVE_YAW : showDoors ? doorYaw() : CarCamera.PARK_YAW; }

    private float toPitch() { return look == CONDITION ? lookPitch : look == ABOVE ? CarCamera.ABOVE_PITCH : road ? CarCamera.DRIVE_PITCH : showDoors ? 10 : CarCamera.PARK_PITCH; }

    private void shortWay(float toYaw) {
        while (toYaw - yaw > 180) yaw += 360;
        while (toYaw - yaw < -180) yaw -= 360;
    }

    /** The side from which the open parts can be seen. */
    private float doorYaw() {
        boolean l = was[CarState.FL] || was[CarState.RL], r = was[CarState.FR] || was[CarState.RR];
        if (was[CarState.TRUNK]) return l && !r ? -52 : r && !l ? 52 : 38;
        if (was[CarState.HOOD]) return l && !r ? -140 : 140;
        return l && !r ? -66 : 66;
    }

    /** Critically damped: quick, and never swings past its target. */
    private static float spring(float at, float to, float v, float dt) {
        float w = 5.2f;
        return v + (w * w * (to - at) - 2 * w * v) * dt;
    }

    private static float toward(float v, float to, float by) { return v < to ? Math.min(to, v + by) : Math.max(to, v - by); }
}
