package id.anima;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Android Automotive's car service, which some makers of cars have in their own head units too. Each rule names a property and an area.
 * Reached by reflection: ordinary head units do not have these classes. Only the reading half of it is used.
 * Option: all (true: hears every property that the car lets it read, for those who look for signals).
 */
final class PropertySource extends Source {
    private static final long AGAIN_MS = 4000;
    private Object car, manager;
    private int tries;
    /** What 100 percent are, for rules with percentOf. */
    private final java.util.Map<Integer, Double> full = new java.util.HashMap<>();

    PropertySource(CarSignals hub, int number, Profile.Source s) { super(hub, number, s); }

    static boolean here() {
        try {
            Class.forName("android.car.Car");
            return true;
        } catch (ClassNotFoundException | LinkageError none) {
            return false;
        }
    }

    @Override void start() {
        if (!here()) {
            is(BLOCKED, "android.car");
            return;
        }
        hub.main.post(this::connect);
    }

    @Override void stop() {
        if (car != null) try { car.getClass().getMethod("disconnect").invoke(car); } catch (ReflectiveOperationException | RuntimeException ignored) { }
        car = manager = null;
    }

    private void connect() {
        if (stopped || manager != null) return;
        try {
            Class<?> type = Class.forName("android.car.Car");
            if (car == null) car = type.getMethod("createCar", Context.class).invoke(null, hub.context);
            try {
                type.getMethod("connect").invoke(car);
            } catch (InvocationTargetException e) {
                if (!(e.getCause() instanceof IllegalStateException)) throw e; // already connected is fine
            }
            Object m = type.getMethod("getCarManager", String.class).invoke(car, "property");
            if (m == null) throw new IllegalStateException("property manager not ready");
            manager = m;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (tries++ == 0) Log.w(HomeActivity.TAG, "car service not ready: " + root(e));
            is(FAILED, String.valueOf(root(e).getMessage()));
            hub.main.postDelayed(this::connect, Math.min(60_000, AGAIN_MS * tries));
            return;
        }
        Set<Integer> ids = new LinkedHashSet<>();
        for (Rule r : what.rules) if (r.property != 0) ids.add(r.property);
        int there = 0;
        if (what.options.optBoolean("all", false)) ids.addAll(everything());
        for (int id : ids) if (watch(id)) there++;
        hub.steady(this, there > 0);
        is(there > 0 ? SPEAKS : BLOCKED, there + "/" + ids.size());
        Log.i(HomeActivity.TAG, "car service: " + there + " of " + ids.size() + " properties");
    }

    /** Every property that this car has and lets us read. */
    private Set<Integer> everything() {
        Set<Integer> out = new LinkedHashSet<>();
        try {
            for (Object o : (java.util.List<?>) manager.getClass().getMethod("getPropertyList").invoke(manager)) out.add((Integer) o.getClass().getMethod("getPropertyId").invoke(o));
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(HomeActivity.TAG, "properties: " + root(e));
        }
        return out;
    }

    /** One signal that this car lacks, or does not let us read, must not take the others down. */
    private boolean watch(int id) {
        try {
            Class<?> cb = Class.forName("android.car.hardware.property.CarPropertyManager$CarPropertyEventCallback");
            Object callback = Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb}, (self, method, args) -> event(id, self, method, args));
            Object done = manager.getClass().getMethod("registerCallback", cb, int.class, float.class).invoke(manager, callback, id, 5f);
            if (Boolean.FALSE.equals(done)) return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.i(HomeActivity.TAG, "no property 0x" + Integer.toHexString(id) + ": " + root(e));
            return false;
        }
        read(id);
        return true;
    }

    private void read(int id) {
        for (Rule r : what.rules) if (r.property == id) try {
            take(r, value(id, r.area));
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.i(HomeActivity.TAG, "no value of 0x" + Integer.toHexString(id) + "/" + Integer.toHexString(r.area) + ": " + root(e));
        }
    }

    private Object value(int id, int area) throws ReflectiveOperationException {
        Object v;
        try {
            v = manager.getClass().getMethod("getProperty", int.class, int.class).invoke(manager, id, area);
        } catch (NoSuchMethodException older) {
            v = manager.getClass().getMethod("getProperty", Class.class, int.class, int.class).invoke(manager, Integer.class, id, area);
        }
        return v == null ? null : v.getClass().getMethod("getValue").invoke(v);
    }

    private void take(Rule r, Object v) {
        if (v instanceof Object[]) v = ((Object[]) v).length > r.index ? ((Object[]) v)[r.index] : null;
        if (v == null) return;
        if (r.percentOf != 0 && v instanceof Number) {
            Double all = full.get(r.percentOf);
            if (all == null) try {
                full.put(r.percentOf, all = ((Number) value(r.percentOf, 0)).doubleValue());
            } catch (ReflectiveOperationException | RuntimeException e) {
                full.put(r.percentOf, all = 0d);
            }
            if (all <= 0) return;
            v = ((Number) v).doubleValue() / all * 100;
        }
        float to = v instanceof Boolean ? r.of((Boolean) v ? 1 : 0) : v instanceof Number ? r.of(((Number) v).doubleValue()) : r.of(v.toString());
        hub.value(this, r, to, "0x" + Integer.toHexString(r.property) + "/" + Integer.toHexString(r.area), v.toString());
    }

    private Object event(int id, Object self, Method method, Object[] args) throws ReflectiveOperationException {
        switch (method.getName()) {
            case "onChangeEvent": {
                Object v = args[0];
                if (v == null) return null;
                Class<?> t = v.getClass();
                int area = (Integer) t.getMethod("getAreaId").invoke(v);
                Object value = t.getMethod("getValue").invoke(v);
                hub.main.post(() -> {
                    if (stopped || manager == null) return;
                    boolean again = false, asked = false;
                    for (Rule r : what.rules) if (r.property == id) {
                        asked |= r.area == area;
                        if (r.reread) again = true;
                        else if (r.area == area) take(r, value);
                    }
                    if (!asked && value != null) hub.unasked(PropertySource.this, "0x" + Integer.toHexString(id) + "/0x" + Integer.toHexString(area), value instanceof Object[] ? java.util.Arrays.toString((Object[]) value) : value.toString());
                    if (again) read(id);
                });
                return null;
            }
            case "hashCode": return System.identityHashCode(self);
            case "equals": return self == args[0];
            case "toString": return "Anima";
            default: return null;
        }
    }

    private static Throwable root(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t;
    }
}
