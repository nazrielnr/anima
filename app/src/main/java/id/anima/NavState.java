package id.anima;

import java.util.ArrayList;
import java.util.List;

/** What the navigation cards show. Written and read on the UI thread only. */
final class NavState {
    static final int IDLE = 0, SEARCH = 1, PREVIEW = 2, DRIVING = 3;

    static final class Place {
        String name, detail;
        double lat, lon;
        /** Straight distance from the car in metres, or negative. */
        float away = -1;
        /** From the list of earlier destinations. */
        boolean known;
    }

    int mode = IDLE;
    String query = "";
    /** Set while the list shows a kind of place nearby, or while the user looks for their home or work. */
    Shortcut kind;
    /** Which of Shortcut's own places are set. */
    final boolean[] own = new boolean[2];
    final List<Place> found = new ArrayList<>();
    /** Something is being looked up. */
    boolean busy;
    /** Shown instead of a result: what went wrong, or null. */
    String trouble;
    Place goal;

    /** Of the whole route while choosing, of the rest of it while driving. */
    float metres, seconds;
    /** Part of the route that is driven, 0 to 1. */
    float share;
    /** Clock time of arrival, "18:42". */
    String arrival = "";
    boolean noToll, hasToll, hasRoute;

    int turn, exit;
    float toTurn;
    String instruction = "", road = "";
    /** The turn after the next one when it follows at once, or -1. */
    int then = -1, thenExit;
    /** What to do there ("belok kanan"), onto which road or "", and how far behind the next turn it is. */
    String thenText = "", thenRoad = "";
    float thenMetres;
    /** The turns after the next one, and the metres each lies behind the one before. */
    static final int AHEAD = 5;
    final int[] nextTurn = new int[AHEAD], nextExit = new int[AHEAD];
    final String[] nextText = new String[AHEAD];
    final float[] nextMetres = new float[AHEAD];
    int next;
    boolean muted, arrived;

    /** The picture of the turn ahead while it is near enough, and the turn it shows; or null. */
    Junction junction;
    Route.Step at;
    /** Metres per second, for what moves between two positions. */
    float speed;

    /** The user is choosing a place for a shortcut, not a destination. */
    boolean setting() { return kind != null && kind.own(); }
    /** The list shows places nearby; there is nothing to type. */
    boolean nearby() { return kind != null && !kind.own(); }
}