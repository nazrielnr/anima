package id.anima;

/** One place from which the car's signals come. It listens only: nothing here ever writes to the car. Made, started and stopped on the UI thread. */
abstract class Source {
    final int number;
    final Profile.Source what;
    final CarSignals hub;
    volatile boolean stopped;
    /** What it is doing, for the settings: one of these, and more about it or null. */
    static final int WAITS = 0, SPEAKS = 1, BLOCKED = 2, FAILED = 3;
    volatile int state = WAITS;
    volatile String about;

    Source(CarSignals hub, int number, Profile.Source what) {
        this.hub = hub;
        this.number = number;
        this.what = what;
    }

    abstract void start();
    abstract void stop();

    /** Once a second. */
    void tick(long now) { }

    void is(int state, String about) {
        this.state = state;
        this.about = about;
    }

    static Source make(CarSignals hub, int number, Profile.Source s) {
        switch (s.type) {
            case "log": return new LogSource(hub, number, s);
            case "settings": return new SettingsSource(hub, number, s);
            case "broadcast": return new BroadcastSource(hub, number, s);
            case "nwd": return new NwdSource(hub, number, s);
            case "fyt": return new FytSource(hub, number, s);
            case "property": return new PropertySource(hub, number, s);
            case "obd": return new ObdSource(hub, number, s);
            case "network": return new NetworkSource(hub, number, s);
            default: return null;
        }
    }
}
