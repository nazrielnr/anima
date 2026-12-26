package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;

/** The one car and what is looked at beside it: reversing, its condition and the camera of a turn, on every screen. */
public class StageTest {
    private static final float DT = 1 / 60f;
    private long now = 1000;

    private static Stage on(int[] size, CarState s) {
        Stage stage = new Stage();
        stage.panes.show(Panes.MAP);
        stage.resize(Screen.of(size[0], size[1], 1));
        stage.settle(s, 0);
        return stage;
    }

    private static CarState parked() {
        CarState s = new CarState();
        s.map = CarState.MAP_FREE;
        return s;
    }

    private static CarState drives() {
        CarState s = parked();
        s.driving = true;
        s.kmh = 40;
        return s;
    }

    /** Until nothing but the road moves. */
    private void rest(Stage stage, CarState s, String did) {
        for (int i = 0; i < 900; i++) {
            now += 16;
            if (stage.step(DT, s, now) != Stage.MOVING && stage.rests()) return;
        }
        java.util.Map<String, String> before = values(stage);
        stage.step(DT, s, now += 16);
        java.util.Map<String, String> after = values(stage);
        after.entrySet().removeAll(before.entrySet());
        throw new AssertionError("never comes to rest after " + did + ": " + stage.moves() + "; still changing: " + after + " " + stage.rests());
    }

    /** All that a stage and its frame are made of, to say what does not come to rest. */
    private static java.util.Map<String, String> values(Stage stage) {
        java.util.Map<String, String> all = new java.util.TreeMap<>();
        for (Object o : new Object[]{stage, stage.frame, stage.panes}) for (java.lang.reflect.Field f : o.getClass().getDeclaredFields()) try {
            f.setAccessible(true);
            Object v = f.get(o);
            if (v instanceof Number || v instanceof Boolean || v instanceof float[]) all.put(o.getClass().getSimpleName() + "." + f.getName(), v instanceof float[] ? java.util.Arrays.toString((float[]) v) : "" + v);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
        return all;
    }

    private static void reverse(Stage stage, int film) {
        stage.film = film;
        stage.look(Stage.ABOVE, false);
    }

    private static void forward(Stage stage) {
        stage.film = Stage.NO_FILM;
        stage.look(Stage.PLAIN, false);
    }

    @Test public void reversingStandsBesideTheCarAndGoesAgain() {
        for (int[] size : ScreenTest.SIZES) {
            CarState s = parked();
            Stage stage = on(size, s);
            String at = size[0] + "x" + size[1];
            float before = stage.split;
            reverse(stage, Stage.BESIDE);
            rest(stage, s, "reversing on " + at);
            assertEquals(at, Stage.BOTH, stage.split, 0);
            assertEquals(at, 1, stage.filmed, 0);
            assertEquals(at, 1, stage.around, 0);
            assertEquals(at, 1, stage.frame.above, 0);
            forward(stage);
            rest(stage, s, "going on, on " + at);
            assertEquals(at + ": the edge is back", before, stage.split, 0);
            assertEquals(at, 0, stage.filmed, 0);
            assertEquals(at, 0, stage.frame.above, 0);
        }
    }

    @Test public void onlyACameraTakesTheWholeScreen() {
        for (int[] size : ScreenTest.SIZES) {
            CarState s = parked();
            Stage stage = on(size, s);
            reverse(stage, Stage.ALL);
            rest(stage, s, "one camera");
            assertEquals(Stage.MAP, stage.split, 0);
        }
    }

    /** From above the car and what is felt around it lie within the car's part, whatever its size. */
    @Test public void theCarFromAboveFits() {
        for (int[] size : ScreenTest.SIZES) {
            CarState s = parked();
            Stage stage = on(size, s);
            reverse(stage, Stage.BESIDE);
            rest(stage, s, "reversing");
            CarScene.Frame f = stage.frame;
            float along = (CarCamera.length() / 2 + 1) * f.metre, across = (CarCamera.breadth() / 2 + 1) * f.metre, from = f.tall ? 0 : f.left;
            String at = size[0] + "x" + size[1] + ", a metre has " + f.metre;
            assertTrue(at, f.metre > 10);
            assertTrue(at, f.inset + f.midY - along >= f.inset && f.inset + f.midY + along <= f.height);
            assertTrue(at, f.midX - across >= from && f.midX + across <= f.width);
        }
    }

    @Test public void theEdgeWhilePullingIsForThePictureOnly() {
        CarState s = parked();
        Stage stage = on(new int[]{1920, 1080}, s);
        reverse(stage, Stage.BESIDE);
        rest(stage, s, "reversing");
        stage.pull(800);
        stage.letGo(0);
        rest(stage, s, "pulling");
        assertEquals(800, stage.line());
        assertEquals(Stage.BOTH, stage.pulled);
        forward(stage);
        rest(stage, s, "going on");
        assertEquals("the car had the screen for itself before", Stage.HOME, stage.split, 0);
    }

    /** The camera of a turn: in its own shape, in the car's part, no wider when that part is, and never so large that the car has no room. */
    @Test public void theCardAboveTheCar() {
        for (int[] size : ScreenTest.SIZES) for (float shape : new float[]{4 / 3f, 16 / 9f, 2.4f}) {
            CarState s = drives();
            Stage stage = on(size, s);
            stage.peekShape = shape;
            stage.peek = true;
            rest(stage, s, "a turn");
            float[] c = stage.card.clone();
            CarScene.Frame f = stage.frame;
            String at = size[0] + "x" + size[1] + " " + java.util.Arrays.toString(c);
            assertEquals(at, shape, c[2] / c[3], .001f);
            assertTrue(at, c[0] >= (f.tall ? 0 : f.left) && c[0] + c[2] <= f.width);
            assertTrue(at + ": below it begins the car at " + f.inset, c[1] + c[3] <= f.inset && f.height - f.inset >= 200);
            if (f.tall) continue;
            stage.pull(0);
            stage.letGo(0);
            rest(stage, s, "all for the car");
            assertTrue(at + " and with more room " + java.util.Arrays.toString(stage.card), stage.card[2] <= c[2] + Math.max(0, f.width - CarScene.Frame.usual(f.width) - 16 - c[2]) + .01f);
            stage.peek = false;
            rest(stage, s, "the turn is over");
            assertEquals(at, f.bar, f.inset);
        }
    }

    /** In a standing car the camera of a turn changes hardly anything: the car stays as large as it was and only makes a little way. */
    @Test public void aStandingCarStaysLarge() {
        for (int[] size : ScreenTest.SIZES) {
            CarState s = parked();
            Stage stage = on(size, s);
            CarScene.Frame f = stage.frame;
            float far = f.distance;
            stage.peek = true;
            rest(stage, s, "the turn signal in P");
            String at = size[0] + "x" + size[1];
            assertEquals(at, far, f.distance, .01f);
            assertEquals(at, f.tall ? f.bar + f.deep : f.bar, f.inset);
            assertTrue(at + ": " + f.asideBy + " " + f.down, f.asideBy >= 0 && f.asideBy <= 130 && f.down >= 0 && f.down <= 110);
            stage.peek = false;
            rest(stage, s, "it is off");
            assertEquals(at, 0, f.asideBy + f.down, 0);
        }
    }

    /** What opens, closes or is pulled beside the car does not shake the camera above it: it keeps its size until all has come to rest, and then goes to another one at most once. */
    @Test public void theCameraOfATurnStandsStill() {
        Random r = new Random(3);
        for (int[] size : ScreenTest.SIZES) {
            CarState s = parked();
            Stage stage = on(size, s);
            stage.peek = true;
            rest(stage, s, "the turn signal");
            for (int round = 0; round < 12; round++) {
                switch (r.nextInt(5)) {
                    case 0: stage.guest(); stage.panes.show(r.nextInt(3)); break;
                    case 1: stage.guest(); if (stage.panes.count < Panes.beside) stage.panes.add(r.nextInt(3)); break;
                    case 2: stage.guest(); stage.enter(Panes.SETTINGS, 500); break;
                    case 3: if (stage.panes.count > 1) stage.panes.leave(Panes.SETTINGS); break;
                    default: stage.pull(r.nextInt(stage.frame.width)); stage.step(DT, s, now += 16); stage.letGo((r.nextFloat() - .5f) * 3000);
                }
                float wide = stage.card[2], high = stage.card[3], way = 0, turns = 0;
                for (int k = 0; k < 400; k++) {
                    stage.step(DT, s, now += 16);
                    float d = stage.card[2] - wide;
                    if (d != 0 && way != 0 && d * way < 0) turns++;
                    if (d != 0) way = d;
                    float most = .12f * Math.max(wide, stage.cardTo[0]); // the spring's highest speed is its pull / e of the way, a tenth of it in each picture
                    assertTrue("so much at once: " + d, Math.abs(d) < most && Math.abs(stage.card[3] - high) < most);
                    wide = stage.card[2];
                    high = stage.card[3];
                }
                assertEquals(size[0] + "x" + size[1] + ": to and fro", 0, turns, 0);
                assertTrue("it lies over an app", stage.frame.tall || stage.split != Stage.BOTH || stage.card[0] >= stage.frame.left - 1);
            }
        }
    }

    /** A panel is never squeezed into the corner: beside others only where all have room, else in the place of all of them, which then come back as they were. */
    @Test public void aPanelHasRoom() {
        for (int[] size : ScreenTest.SIZES) for (int apps = 0; apps < 2; apps++) for (int own = 0; own < 2; own++) {
            CarState s = parked();
            Stage stage = on(size, s);
            String at = size[0] + "x" + size[1] + " with " + apps;
            if (apps > 0) {
                stage.guest();
                stage.panes.add(0);
            }
            if (own > 0 && !stage.frame.tall) { // the user has made the map as narrow as it gets
                stage.pull(1);
                stage.letGo(0);
                stage.choose(Stage.BOTH);
            }
            rest(stage, s, at);
            int edge = stage.rest();
            int[] before = java.util.Arrays.copyOf(stage.panes.view, stage.panes.count);
            float[] parts = stage.panes.to.clone();
            stage.guest();
            stage.enter(Panes.SETTINGS, 334); // as narrow as an older version has let it become
            rest(stage, s, at + " and the settings");
            Panes p = stage.panes;
            assertEquals(at, Panes.SETTINGS, p.view[0]);
            assertTrue(at + ": " + stage.room() * p.to[1], stage.room() * p.to[1] >= Panes.PANEL - 1);
            assertTrue(at, p.covers() == (p.count == 1));
            stage.enter(Panes.APPS, Panes.PANEL);
            rest(stage, s, at + " and the apps in their place");
            assertTrue(at, stage.room() * p.to[1] >= Panes.PANEL - 1);
            p.leave(Panes.APPS);
            rest(stage, s, at + " again");
            org.junit.Assert.assertArrayEquals(at, before, java.util.Arrays.copyOf(p.view, p.count));
            org.junit.Assert.assertArrayEquals(at, parts, p.to, .002f);
            assertEquals(at, edge, stage.rest());
        }
    }

    /** Neither does it shrink away while its condition is looked at. */
    @Test public void aCarThatIsLookedAtStaysLarge() {
        for (int[] size : ScreenTest.SIZES) {
            CarState s = parked();
            Stage stage = on(size, s);
            CarScene.Frame f = stage.frame;
            stage.look(Stage.CONDITION, true);
            rest(stage, s, "its condition");
            float far = f.distance;
            stage.peek = true;
            rest(stage, s, "and the turn signal");
            String at = size[0] + "x" + size[1];
            assertTrue(at + " from " + far + " to " + f.distance, f.distance >= far - .01f && f.distance <= far / .7f);
            assertEquals(at, f.tall ? f.bar + f.deep : f.bar, f.inset);
            stage.peek = false;
            rest(stage, s, "it is off");
            assertEquals(at, far, f.distance, .01f);
        }
    }

    @Test public void aCoarseCameraStaysSmall() {
        CarState s = drives();
        Stage stage = on(new int[]{1920, 1080}, s);
        stage.peekWide = 300;
        stage.peek = true;
        rest(stage, s, "a turn");
        assertEquals(300, stage.card[2], .01f);
    }

    /** Whatever follows upon whatever, and however soon: it comes to rest, and then all is as wanted. */
    @Test public void anythingInAnyOrder() {
        Random r = new Random(7);
        for (int round = 0; round < 400; round++) {
            CarState s = parked();
            Stage stage = on(ScreenTest.SIZES[r.nextInt(ScreenTest.SIZES.length)], s);
            Deque<String> did = new ArrayDeque<>();
            for (int n = 2 + r.nextInt(10); n > 0; n--) {
                switch (r.nextInt(7)) {
                    case 0: reverse(stage, r.nextInt(3)); did.add("reverse " + stage.film); break;
                    case 1: forward(stage); did.add("forward"); break;
                    case 2: stage.film = Stage.NO_FILM; stage.look(Stage.CONDITION, r.nextBoolean()); did.add("condition"); break;
                    case 3: stage.peek = !stage.peek; did.add("turn " + stage.peek); break;
                    case 4: s.driving = !s.driving; s.kmh = s.driving ? 30 : 0; did.add("drives " + s.driving); break;
                    case 5: stage.pull(r.nextInt(stage.frame.width)); if (r.nextBoolean()) stage.step(DT, s, now += 16); stage.letGo((r.nextFloat() - .5f) * 3000); did.add("pull"); break;
                    default: stage.choose(r.nextInt(3)); did.add("choose " + stage.splitTo);
                }
                for (int k = r.nextInt(40); k > 0; k--) {
                    stage.step(DT, s, now += 16);
                    CarScene.Frame f = stage.frame;
                    assertTrue("" + did, stage.split >= Stage.HOME && stage.split <= Stage.MAP);
                    assertTrue("the car's part keeps some height after " + did + ": " + f.inset, f.inset >= f.bar && f.inset <= f.height + f.bar);
                    assertFalse("" + did, Float.isNaN(f.distance) || Float.isInfinite(f.distance) || f.distance <= 0);
                }
            }
            rest(stage, s, "" + did);
            CarScene.Frame f = stage.frame;
            assertEquals("" + did, stage.look == Stage.ABOVE ? 1 : 0, f.above, 0);
            assertEquals("" + did, stage.look == Stage.ABOVE ? 1 : 0, stage.around, 0);
            assertEquals("" + did, stage.film == Stage.NO_FILM ? 0 : 1, stage.filmed, 0);
            assertEquals("" + did, stage.peek ? 1 : 0, stage.peeks, 0);
            assertEquals("" + did, stage.look == Stage.CONDITION ? 1 : 0, stage.doing, 0);
        }
    }

    /** Views beside the car keep the width that an app needs, whatever the car is looked at for meanwhile. */
    @Test public void viewsStayWideEnough() {
        Random r = new Random(11);
        for (int round = 0; round < 600; round++) {
            int[] size = ScreenTest.SIZES[r.nextInt(ScreenTest.SIZES.length)];
            CarState s = parked();
            Stage stage = on(size, s);
            Deque<String> did = new ArrayDeque<>();
            for (int n = 3 + r.nextInt(12); n > 0; n--) {
                int view = r.nextInt(3);
                switch (r.nextInt(9)) {
                    case 0: case 1: forward(stage); stage.guest(); stage.panes.show(view); did.add("show " + view); break;
                    case 2: forward(stage); stage.guest(); if (stage.panes.count < Panes.beside) stage.panes.add(view); did.add("beside " + view); break;
                    case 3: forward(stage); stage.guest(); stage.enter(Panes.SETTINGS, 500); did.add("settings"); break;
                    case 4: if (stage.panes.count > 1) { stage.panes.leave(Panes.SETTINGS); did.add("settings go"); } break;
                    case 5: reverse(stage, r.nextInt(3)); did.add("reverse " + stage.film); break;
                    case 6: forward(stage); did.add("forward"); break;
                    case 7: stage.pull(r.nextInt(stage.frame.width)); stage.step(DT, s, now += 16); stage.letGo((r.nextFloat() - .5f) * 3000); did.add("pull"); break;
                    default: if (stage.panes.count > 1) {
                        stage.pullBorder(1, r.nextInt(stage.frame.width));
                        stage.step(DT, s, now += 16);
                        int out = stage.letGoBorder(0); // HomeActivity closes it then
                        if (Panes.panel(out)) stage.panes.leave(out);
                        else if (out != Panes.NOTHING) stage.panes.remove(out);
                        did.add("border");
                    }
                }
                for (int k = r.nextInt(3) == 0 ? 90 : r.nextInt(30); k > 0; k--) stage.step(DT, s, now += 16);
            }
            rest(stage, s, "" + did);
            Panes p = stage.panes;
            if (stage.split == Stage.HOME || p.count < 2 || stage.film != Stage.NO_FILM) continue;
            for (int i = 0; i < p.count; i++) {
                float wide = p.edge[i + 1] - p.edge[i];
                assertTrue(size[0] + "x" + size[1] + ": view " + i + " of " + p.count + " has " + wide + " of " + stage.frame.room + " after " + did, wide >= Math.min(Panes.LEAST, stage.frame.room / p.count) - 1);
            }
        }
    }
}
