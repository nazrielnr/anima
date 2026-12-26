package id.anima;

/** The shortcuts under the search field: two places of the user's own, and kinds of places nearby. */
enum Shortcut {
    HOME("Rumah", Icons.HOUSE, null, null, 0),
    WORK("Kantor", Icons.WORK, null, null, 0),
    FUEL("BBM", Icons.FUEL, "amenity:fuel", null, 30),
    MOSQUE("Masjid", Icons.MOSQUE, "amenity:place_of_worship", "masjid", 15),
    FOOD("Makan", Icons.FOOD, "amenity:restaurant", null, 10),
    PARKING("Parkir", Icons.PARKING, "amenity:parking", null, 10),
    SHOP("Belanja", Icons.SHOP, "shop:convenience", null, 10),
    TOILET("Toilet", Icons.TOILET, "amenity:toilets", null, 20),
    CHARGE("SPKLU", Icons.BOLT, "amenity:charging_station", null, 40),
    HOSPITAL("Rumah sakit", Icons.PLUS, "amenity:hospital", null, 25),
    WORKSHOP("Bengkel", Icons.GEAR, "shop:car_repair", null, 15),
    COFFEE("Kopi", Icons.FOOD, "amenity:cafe", null, 10),
    ATM("ATM", Icons.PARKING, "amenity:atm", null, 10);

    final String label;
    final int icon;
    /** What to ask for: a tag of the map data, words where the tag alone says too little, and how far to look in km. */
    final String tag, words;
    final int radius;

    Shortcut(String label, int icon, String tag, String words, int radius) {
        this.label = label;
        this.icon = icon;
        this.tag = tag;
        this.words = words;
        this.radius = radius;
    }

    /** So many fit under the search. */
    static final int MOST = 8;
    private static java.util.List<Shortcut> shown = read(null, false);
    /** Which place of worship is meant: a word that has to be in the question, and what it is called; null: any. */
    static String worshipWords = "masjid", worshipName = "Masjid";

    /** As the user has chosen them, or the usual ones for this car. */
    static java.util.List<Shortcut> read(String s, boolean electric) {
        java.util.List<Shortcut> all = new java.util.ArrayList<>();
        for (String n : (s == null ? electric ? "HOME,WORK,CHARGE,MOSQUE,FOOD,PARKING,SHOP,TOILET" : "HOME,WORK,FUEL,MOSQUE,FOOD,PARKING,SHOP,TOILET" : s).split(",")) for (Shortcut k : values()) if (k.name().equals(n) && !all.contains(k) && all.size() < MOST) all.add(k);
        return all;
    }

    static void show(java.util.List<Shortcut> all) { shown = all; }
    static java.util.List<Shortcut> shown() { return shown; }

    String label() { return this == MOSQUE ? worshipName : label; }
    String words() { return this == MOSQUE ? worshipWords : words; }

    /** Whether it is a place the user has to set first. */
    boolean own() { return tag == null; }
}
