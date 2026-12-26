package id.anima;

import android.graphics.Bitmap;

/** What the screen shows. Written and read on the UI thread only. NaN or negative means unknown. */
final class CarState {
    /** How many coming hours the weather card can show, two hours apart. */
    static final int HOURS = 6;
    static final int FL = 0, FR = 1, RL = 2, RR = 3, TRUNK = 4, HOOD = 5, PARTS = 6;

    /** driving: on the way, traffic lights included; see Trip. */
    boolean driving, reverse;
    /** Where the lever stands. AHEAD: in one of N, D and M, for a car that does not tell them apart. FIRST and more: a lever with a place for each gear. */
    static final int UNKNOWN = 0, PARK = 1, REVERSE = 2, AHEAD = 3, NEUTRAL = 4, DRIVE = 5, FIRST = 11;
    int lever;
    /** It stood in P when the lever was last heard of, and the car has not moved since. So it is still there, though the box has been silent or the app was closed. */
    boolean parked;
    /** The car has driven forward since the lever left P or R, so it stands in D. */
    boolean forward;
    float kmh = Float.NaN;
    int rpm = -1;
    /** The gear that is in, told by the car or worked out by Gears; 0 while it is not certain. */
    int shift;
    /** What is in the tank, litres; Vehicle knows how much it holds. */
    float fuel = Float.NaN;
    /** The battery that drives the car in percent, how far it gets with what it has, km, and what it uses now, kW (below 0: it charges). */
    float battery = Float.NaN, range = Float.NaN, power = Float.NaN;
    /** The oil of the gearbox, degrees. */
    float gearbox = Float.NaN;
    /** Coolant and outside temperature in degrees, voltage of the battery, what is left of the oil's life in percent. */
    float coolant = Float.NaN, outside = Float.NaN, volts = Float.NaN;
    int oil = -1;
    /** Pressures in kPa, FL FR RL RR; 0 until the wheels have turned. */
    final int[] tyre = new int[4];
    /** belt: the driver's belt is open. */
    boolean leftLit, rightLit, smallLamps, headlight, highBeam, fog, belt, brake;
    final boolean[] open = new boolean[PARTS];
    /** Steering wheel in degrees, left is positive; about 540 at the stop. */
    float steering;
    /** All other sensors, by Extra.slot. */
    final float[] more = new float[Extra.MOST];
    { java.util.Arrays.fill(more, Float.NaN); }
    /** Metres above the sea and the compass, from GPS. */
    float altitude = Float.NaN, heading = Float.NaN;
    final Trip trip = new Trip();
    /** What the navigation needs: nothing, a map while a place is being chosen, or a map if the user wants one beside the route. */
    static final int MAP_FREE = 0, MAP_ROUTE = 1, MAP_NEEDED = 2;
    int map;

    /** Bars of the Wi-Fi (0 to 3) and the mobile network (0 to 4), -1 without one; phone: one is connected over Bluetooth. */
    int wifi = -1, cell = -1;
    boolean phone, wifiOn, blueOn;
    /** Bluetooth can be switched on and off from here; the head unit's own is always on. */
    boolean blueSwitch = true;
    /** Their names, null without one. */
    String network, phoneName;
    /** How loud the music is and the loudest it can be; -1 unknown. */
    int volume = -1, volumeMax = -1;

    String title, artist, album;
    Bitmap art;
    boolean playing;
    /** Milliseconds. */
    long position, duration;

    /** Weather codes follow WMO, as Open-Meteo sends them. */
    int weather = -1;
    float temperature = Float.NaN, feels = Float.NaN;
    boolean daylight = true;
    final int[] hour = new int[HOURS], hourRain = new int[HOURS];
    final float[] hourTemperature = new float[HOURS];

    /** Apps that can play music, offered while nothing plays. */
    String[] sourceName = {};
    Bitmap[] sourceIcon = {};

    /** P, R, N or D, with a lever for each gear its number; 0 while it is not certain. */
    char gear() { return reverse ? 'R' : Vehicle.now.manual ? shift > 0 ? (char) ('0' + shift) : lever == NEUTRAL ? 'N' : 0 : forward ? 'D' : lever == NEUTRAL ? 'N' : lever == PARK || lever == UNKNOWN && parked ? 'P' : 0; }

    /** Nothing is known of the car any more: it is heard anew. */
    void forget() {
        CarState n = new CarState();
        kmh = n.kmh; rpm = n.rpm; lever = n.lever; shift = n.shift; reverse = n.reverse; forward = n.forward;
        fuel = n.fuel; battery = n.battery; range = n.range; power = n.power; gearbox = n.gearbox; coolant = n.coolant; outside = n.outside; volts = n.volts; oil = n.oil;
        java.util.Arrays.fill(tyre, 0);
        java.util.Arrays.fill(open, false);
        java.util.Arrays.fill(more, Float.NaN);
        leftLit = rightLit = smallLamps = headlight = highBeam = fog = belt = brake = false;
        steering = 0;
    }

    boolean anyOpen() {
        for (boolean o : open) if (o) return true;
        return false;
    }
}
