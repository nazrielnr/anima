package id.anima;

/**
 * When the view for parking comes and goes by itself: with the reverse gear, and if wanted with something near the car while it creeps. What the user closes stays closed
 * until the reason for it has passed. No Android classes, so the PC can test it.
 */
final class ParkWatch {
    /** It stays so long after the reverse gear, for the turn ahead that usually follows; and goes at once from this speed on. */
    static final long STAYS_MS = 5000, COMES_MS = 1500;
    static final float GONE_KMH = 14, CREEP_KMH = 9, NEAR_CM = 70, CLEAR_CM = 110;

    /** It has been opened by this one, not by the user. */
    private boolean opened, refused, came;
    private long openedAt, since = Long.MIN_VALUE / 2;

    /** 1: open it, -1: close it, 0: leave it. seen: whether it is there now. */
    int look(CarState s, boolean reverse, boolean near, boolean seen, long now) {
        came |= seen;
        if (opened && !seen && (came || now - openedAt > COMES_MS)) { // the user has closed it
            opened = false;
            refused = true;
        }
        float cm = Park.nearest(s, -1), kmh = Float.isNaN(s.kmh) ? 0 : Math.abs(s.kmh);
        boolean reason = reverse && s.reverse || near && kmh < CREEP_KMH && s.lever != CarState.PARK && cm < (opened ? CLEAR_CM : NEAR_CM);
        if (reason) since = now;
        else if (refused && now - since > STAYS_MS) refused = false;
        if (reason && !seen && !refused && !opened) {
            opened = true;
            came = false;
            openedAt = now;
            return 1;
        }
        if (opened && !reason && (kmh > GONE_KMH || now - since > STAYS_MS)) {
            opened = false;
            return -1;
        }
        return 0;
    }

    /** Whether it has to be asked again soon although nothing changes. */
    boolean waits() { return opened || refused; }
}
