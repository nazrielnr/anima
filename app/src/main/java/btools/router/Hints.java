package btools.router;

/** Reads the turn hints of a track, whose fields BRouter keeps to its own package. */
public final class Hints {
    public static int count(OsmTrack t) { return t.voiceHints == null ? 0 : t.voiceHints.list.size(); }
    public static int index(OsmTrack t, int i) { return t.voiceHints.list.get(i).indexInTrack; }
    public static int command(OsmTrack t, int i) { return t.voiceHints.list.get(i).cmd; }
    public static int exit(OsmTrack t, int i) { return Math.abs(t.voiceHints.list.get(i).roundaboutExit); }
    /** Tags of the road used from point i on, such as "highway=primary toll=yes". */
    public static String way(OsmTrack t, int i) {
        MessageData m = t.nodes.get(i).message;
        return m == null || m.wayKeyValues == null ? "" : m.wayKeyValues;
    }

    /** The other roads at a turn, each as degrees from the direction of travel (right is positive), and their tags. */
    public static float[] otherAngles(OsmTrack t, int i) {
        java.util.List<MessageData> bad = t.voiceHints.list.get(i).badWays;
        float[] a = new float[bad == null ? 0 : bad.size()];
        for (int k = 0; k < a.length; k++) a[k] = bad.get(k).turnangle;
        return a;
    }
    public static String otherWay(OsmTrack t, int i, int k) {
        String s = t.voiceHints.list.get(i).badWays.get(k).wayKeyValues;
        return s == null ? "" : s;
    }

    private Hints() { }
}
