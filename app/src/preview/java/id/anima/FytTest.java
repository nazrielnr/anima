package id.anima;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.os.Binder;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * FytSource against a stand-in for the service of FYT's units, which speaks as com.syu.ms does. Needs Android's classes, so it runs like the pictures:
 * ./gradlew testDebugUnitTest -Panima.preview --tests id.anima.FytTest
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class FytTest {
    /** One part of the service: who wants which number, and every call that it has had. */
    private static final class Part extends Binder {
        final Map<Integer, IBinder> ears = new HashMap<>();
        final Set<Integer> calls = new HashSet<>();

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            data.enforceInterface("com.syu.ipc.IRemoteModule");
            calls.add(code);
            IBinder ear = data.readStrongBinder();
            int number = data.readInt();
            if (code == 3) ears.put(number, ear);
            if (code == 4) ears.remove(number);
            return true;
        }

        void tell(int number, int... values) throws RemoteException {
            Parcel data = Parcel.obtain();
            data.writeInterfaceToken("com.syu.ipc.IModuleCallback");
            data.writeInt(number);
            data.writeIntArray(values);
            data.writeFloatArray(null);
            data.writeStringArray(null);
            ears.get(number).transact(1, data, null, IBinder.FLAG_ONEWAY);
            data.recycle();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private static final class Toolkit extends Binder {
        final Part main = new Part(), box = new Part();

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            data.enforceInterface("com.syu.ipc.IRemoteToolkit");
            int module = data.readInt();
            reply.writeNoException();
            reply.writeStrongBinder(module == 0 ? main : module == 7 ? box : null);
            return true;
        }
    }

    private static String text(String id) throws IOException { return new String(Files.readAllBytes(new File("src/main/assets/profiles", id + ".json").toPath()), StandardCharsets.UTF_8); }

    @After public void usual() { Vehicle.now = new Vehicle(); }

    @Test public void trax() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Toolkit unit = new Toolkit();
        shadowOf(app).setComponentNameAndServiceForBindService(new ComponentName("com.syu.ms", "app.ToolkitService"), unit);
        Profile p = Profile.read(text("chevrolet-trax-fyt"), FytTest::text);
        Vehicle.now = p.vehicle;
        CarState car = new CarState();
        CarSignals signals = new CarSignals(app, car, p.sources, false, shown -> { });
        signals.start();
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(unit.box.ears.containsKey(1031));
        assertTrue("the Trax's own numbers", unit.box.ears.containsKey(203));
        assertTrue("all of the box, for mapping", unit.box.ears.containsKey(777));
        assertFalse(unit.box.ears.containsKey(1019));
        assertFalse(unit.box.ears.containsKey(1024));
        assertEquals("only what the rules ask of the unit", new HashSet<>(java.util.Arrays.asList(4, 12, 40, 41)), unit.main.ears.keySet());

        unit.box.tell(1031, 47);
        assertEquals(47, signals.own(), .01f);
        unit.box.tell(1032, 2100);
        assertEquals(2100, car.rpm);
        unit.box.tell(2, 1); // the Trax's box calls its left front door the right one
        assertTrue(car.open[0]);
        assertFalse(car.open[1]);
        unit.box.tell(2, 0);
        unit.box.tell(1, 1);
        assertTrue(car.open[1]);
        assertFalse(car.open[0]);
        unit.box.tell(5, 1);
        assertTrue(car.open[4]);
        unit.box.tell(1049, 11, 1 << 4);
        assertTrue(car.leftLit);
        assertFalse(car.rightLit);
        unit.box.tell(1049, 11, 1 << 3);
        assertFalse(car.leftLit);
        assertTrue(car.rightLit);
        unit.box.tell(1049, 1, 1 << 4); // another part of the same number says nothing about the indicators
        assertTrue(car.rightLit);
        unit.main.tell(12, 1);
        assertTrue(car.reverse);
        unit.main.tell(4, 1);
        assertTrue(car.smallLamps);
        unit.main.tell(40, 1000 + 315);
        assertEquals(31.5f, car.outside, .01f);
        unit.main.tell(40, 0x10000000 | 1887); // Fahrenheit: not taken over
        assertEquals(31.5f, car.outside, .01f);
        unit.main.tell(41, 120, 160, 80); // half of the way to the right
        assertEquals(-270, car.steering, .01f);
        unit.box.tell(202, 40);
        assertEquals(40, car.fuel, .01f);
        unit.box.tell(202, 0);
        assertEquals(40, car.fuel, .01f);
        unit.box.tell(200, 130);
        assertEquals(90, car.coolant, .01f);
        unit.box.tell(203, 141);
        assertEquals(14.1f, car.volts, .01f);
        unit.box.tell(174, 55);
        assertEquals(220, car.tyre[0]);
        unit.box.tell(27, 225);
        assertEquals(22.5f, car.more[Extra.of("ac_left").slot], .01f);
        unit.box.tell(777, 3, 4); // nobody asks: only those who look for signals hear of it

        signals.stop();
        assertTrue(unit.box.ears.isEmpty());
        assertTrue(unit.main.ears.isEmpty());
        assertEquals("never call 1, which commands the car", new HashSet<>(java.util.Arrays.asList(3, 4)), unit.box.calls);
    }

    /** A rule made of a name reads again what was heard under it. */
    @Test public void names() throws Exception {
        assertEquals("{\"property\":1031}", FytSource.named("box/1031").toString());
        assertEquals("{\"table\":\"main\",\"property\":12}", FytSource.named("main/12").toString());
        assertEquals("{\"property\":200,\"index\":1}", FytSource.named("box/200/1").toString());
        assertEquals("{\"property\":1049,\"when\":\"0B\",\"byte\":1}", FytSource.named("box/1049:11").toString());
        assertEquals(null, FytSource.named("speed"));
    }
}
