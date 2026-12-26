package id.anima;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

/** What stands beside the car: that it always ends as it was wanted, however quickly one thing follows another, and that nothing jumps on the way. */
public class PanesTest {
    private static final float DT = 1 / 60f, ROOM = 1400;

    @Before public void wide() { Panes.fit(3000, false, 0); }

    private static int[] views(Panes p) { return Arrays.copyOf(p.view, p.count); }
    private static int[] seen(Panes p) { return Arrays.copyOf(p.seen, p.shown); }

    private static boolean bare(Panes p) {
        for (int v : seen(p)) if (p.shade(v) > 0) return false;
        return true;
    }

    /** Until all rests; every picture is looked at. */
    private static int rest(Panes p, boolean home, boolean away) {
        for (int i = 0; i < 600; i++) {
            step(p, home, away);
            if (p.still() && bare(p)) return i;
        }
        throw new AssertionError("never comes to rest: " + Arrays.toString(views(p)) + " is wanted, seen is " + Arrays.toString(seen(p)));
    }

    private static void step(Panes p, boolean home, boolean away) {
        int[] was = seen(p);
        float[] at = Arrays.copyOf(p.at, p.shown + 1), dark = new float[p.shown];
        boolean hand = p.held > 0;
        for (int j = 0; j < was.length; j++) dark[j] = p.shade(was[j]);
        p.step(DT, ROOM, home, away);
        assertEquals("the first border is the end of the room", 0, p.at[0], 0);
        assertEquals("so is the last", 1, p.at[p.shown], 0);
        for (int j = 0; j < p.shown; j++) {
            assertTrue("views never overlap", p.at[j] <= p.at[j + 1]);
            for (int k = 0; k < j; k++) assertTrue("nothing is there twice", p.seen[j] != p.seen[k]);
        }
        if (away || hand) return; // a finger may squeeze out at once what is just closing beside it
        for (int j = 0; j < was.length; j++) if (dark[j] < .5f && (at[j + 1] - at[j]) * ROOM > 40) { // what can be seen neither vanishes nor jumps
            int now = p.sees(was[j]);
            assertTrue("view " + was[j] + " is gone all at once: " + Arrays.toString(was) + Arrays.toString(at) + " dark " + Arrays.toString(dark) + ", then " + Arrays.toString(seen(p)) + Arrays.toString(p.at) + ", wanted " + Arrays.toString(views(p)) + Arrays.toString(p.to), now >= 0);
            assertTrue("view " + was[j] + " jumps", Math.abs(p.at[now] - at[j]) < .16f && Math.abs(p.at[now + 1] - at[j + 1]) < .16f);
        }
    }

    @Test public void opensByFading() {
        Panes p = new Panes();
        p.show(0);
        p.fade();
        step(p, false, false);
        assertArrayEquals("the map stays until it is covered", new int[]{Panes.MAP}, seen(p));
        assertTrue(p.fades);
        int n = 0;
        while (p.fades && n++ < 20) step(p, false, false);
        assertArrayEquals(new int[]{0}, seen(p));
        assertEquals("the app comes out of the ground", 1, p.shade(0), 0);
        assertTrue("within a tenth of a second", n <= 7);
        rest(p, false, false);
        assertFalse(p.map());
    }

    @Test public void closesBySliding() {
        Panes p = new Panes();
        p.add(0);
        p.fade();
        rest(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP, 0}, seen(p));
        p.remove(0);
        step(p, false, false);
        assertArrayEquals("it is still seen while it goes", new int[]{Panes.MAP, 0}, seen(p));
        assertFalse(p.fades);
        float last = p.at[1];
        for (int i = 0; i < 20 && p.shown > 1; i++) {
            step(p, false, false);
            assertTrue(p.at[1] >= last);
            last = p.at[1];
        }
        rest(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP}, seen(p));
    }

    /** The one in the middle closes between its neighbours, and none of them jumps over its place. */
    @Test public void theMiddleCloses() {
        Panes p = new Panes();
        p.add(0);
        p.add(1);
        p.fade();
        rest(p, false, false);
        p.remove(0);
        step(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP, 0, 1}, seen(p));
        rest(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP, 1}, seen(p));
    }

    @Test public void changedMindWhileItGoes() {
        Panes p = new Panes();
        p.add(0);
        p.fade();
        rest(p, false, false);
        p.remove(0);
        for (int i = 0; i < 4; i++) step(p, false, false);
        p.add(0);
        for (int i = 0; i < 3; i++) step(p, false, false);
        assertFalse("it turns round where it is", p.fades);
        rest(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP, 0}, seen(p));
    }

    /** The last app is closed and the car gets the whole screen back: what was there goes out with the edge, and the map does not flash up. */
    @Test public void outWithTheEdge() {
        Panes p = new Panes();
        p.show(0);
        p.fade();
        rest(p, false, false);
        p.only(Panes.MAP);
        for (int i = 0; i < 30; i++) {
            step(p, true, false);
            assertArrayEquals(new int[]{0}, seen(p));
        }
        step(p, true, true);
        assertArrayEquals(new int[]{Panes.MAP}, seen(p));
        assertFalse(p.busy());
    }

    /** The same, but the user pulls the edge back before it has arrived: once this left the map covered for good. */
    @Test public void pulledBackOnTheWayOut() {
        Panes p = new Panes();
        p.show(0);
        p.fade();
        rest(p, false, false);
        p.only(Panes.MAP);
        for (int i = 0; i < 6; i++) step(p, true, false);
        rest(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP}, seen(p));
        assertEquals(0, p.shade(Panes.MAP), 0);
        assertFalse(p.busy());
    }

    @Test public void panelComesOverAndGoes() {
        Panes.fit(1024, false, 0);
        Panes p = new Panes();
        assertFalse("there is no room beside the map", p.enter(Panes.APPS, false));
        p.comes = Panes.APPS;
        for (int i = 0; i < 10; i++) {
            step(p, false, false);
            assertArrayEquals("the map is seen below it", new int[]{Panes.MAP}, seen(p));
        }
        p.land(false);
        assertArrayEquals(new int[]{Panes.APPS}, seen(p));
        p.leave(Panes.APPS);
        p.land(false);
        rest(p, false, false);
        assertArrayEquals(new int[]{Panes.MAP}, seen(p));
    }

    /** A panel that takes the place of two: both come back as they were, but not one that has been closed meanwhile. */
    @Test public void panelCoversAll() {
        Panes.fit(1365, false, 0);
        Panes p = new Panes();
        p.add(0);
        p.to[1] = .4f;
        assertFalse(p.enter(Panes.SETTINGS, false));
        assertTrue(p.covers());
        assertEquals(1, p.count);
        p.leave(Panes.SETTINGS);
        assertArrayEquals(new int[]{Panes.MAP, 0}, java.util.Arrays.copyOf(p.view, p.count));
        assertEquals(.4f, p.to[1], 0);
        p.enter(Panes.SETTINGS, false);
        p.forget(0);
        p.leave(Panes.SETTINGS);
        assertArrayEquals(new int[]{Panes.MAP}, java.util.Arrays.copyOf(p.view, p.count));
        assertEquals(1, p.to[1], 0);
        assertFalse(p.covers());
    }

    /** What a hand may do at any moment, in any order, much faster than all of it can move. */
    private static void anything(Panes p, Random r) {
        int v = r.nextInt(10) - 1;
        if (v >= 6) v = Panes.CAMERA + v - 6;
        switch (r.nextInt(12)) {
            case 0: p.show(v); p.fade(); break;
            case 1: p.add(v); p.fade(); break;
            case 2: p.insert(v, r.nextInt(p.count + 1)); p.fade(); break;
            case 3: p.only(v); p.fade(); break;
            case 4: if (p.has(v)) p.only(v); break;
            case 5: case 6: {
                int gone = p.view[r.nextInt(p.count)];
                p.forget(gone);
                if (!p.remove(gone)) p.only(Panes.MAP);
                break;
            }
            case 7: {
                int panel = r.nextBoolean() ? Panes.APPS : Panes.SETTINGS;
                boolean there = p.panel() != Panes.NOTHING, seen = p.sees(panel) >= 0;
                if (p.enter(panel, p.count < Panes.beside)) p.give(.4f);
                else if (!there && !seen && p.covers()) p.comes = panel;
                break;
            }
            case 8: p.leave(p.panel()); break;
            case 9: if (p.count > 1) p.pull(1 + r.nextInt(p.count - 1), r.nextFloat() * ROOM, ROOM); break;
            case 10: {
                int out = p.letGo(ROOM, (r.nextFloat() - .5f) * 3000);
                if (Panes.panel(out)) p.leave(out);
                else if (out != Panes.NOTHING && !p.remove(out)) p.only(Panes.MAP);
                break;
            }
            case 11: if (p.apps() && r.nextBoolean()) p.alone(Panes.OWN + 3); else p.back(Panes.OWN + 3); p.fade(); break;
        }
    }

    @Test public void storm() {
        for (int width : new int[]{1024, 1422, 3000}) for (int seed = 0; seed < 1500; seed++) {
            Panes.fit(width, false, 0);
            Random r = new Random(seed);
            Panes p = new Panes();
            boolean home = false, away = false;
            try {
                for (int i = 0; i < 60; i++) {
                    anything(p, r);
                    if (r.nextInt(6) == 0) {
                        home = r.nextBoolean();
                        away = home && r.nextBoolean();
                    }
                    for (int k = r.nextInt(14); k > 0; k--) step(p, home, away);
                    if (p.comes != Panes.NOTHING && r.nextInt(3) == 0) p.land(false); // the panel has arrived
                }
                p.held = 0;
                for (int k = 0; k < 30; k++) step(p, false, false);
                if (p.comes != Panes.NOTHING) p.land(false);
                rest(p, false, false);
                assertArrayEquals(views(p), seen(p));
                assertEquals("where the map is wanted it is seen, and nowhere else", p.map(), p.sees(Panes.MAP) >= 0);
                for (int v : seen(p)) assertEquals("and nothing lies over it", 0, p.shade(v), 0);
            } catch (AssertionError e) {
                throw new AssertionError("width " + width + ", seed " + seed + ": " + e.getMessage(), e);
            }
        }
    }
}
