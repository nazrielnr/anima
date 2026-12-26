package id.anima;

/** What a key of the steering wheel or a place in the dock can do. HomeActivity.act() does it. "app:" and an app's key opens that app. */
final class Act {
    static final String HOME = "home", MAP = "map", APPS = "apps", MUSIC = "music", NEXT = "next", PREVIOUS = "previous", LOUDER = "volume_up", SOFTER = "volume_down", MUTE = "mute", VOLUME = "volume",
            VOICE = "voice", BACK = "back", PLAYER = "player", CLIMATE = "climate", CONDITION = "condition", DASHCAM = "dashcam", PARKING = "parking", SETTINGS = "settings", NIGHT = "night", GO_HOME = "go_home", GO_WORK = "go_work", APP = "app:";
    /** For a key: without the ones that only make sense where they can be seen. */
    static final String[] KEYS = {NEXT, PREVIOUS, MUSIC, LOUDER, SOFTER, MUTE, VOICE, HOME, BACK, MAP, GO_HOME, GO_WORK, PLAYER, CLIMATE, CONDITION, PARKING, DASHCAM, APPS, SETTINGS, NIGHT};
    static final String[] DOCK = {HOME, MAP, APPS, PLAYER, MUSIC, PREVIOUS, NEXT, VOLUME, CLIMATE, CONDITION, PARKING, DASHCAM, VOICE, NIGHT, SETTINGS};

    private Act() { }

    static String name(String id) {
        switch (id) {
            case HOME: return Lang.t("Mobil layar penuh");
            case MAP: return Lang.t("Peta");
            case APPS: return Lang.t("Semua aplikasi");
            case MUSIC: return Lang.t("Putar dan jeda musik");
            case NEXT: return Lang.t("Lagu berikutnya");
            case PREVIOUS: return Lang.t("Lagu sebelumnya");
            case LOUDER: return Lang.t("Volume naik");
            case SOFTER: return Lang.t("Volume turun");
            case MUTE: return Lang.t("Bisukan");
            case VOLUME: return Lang.t("Volume");
            case VOICE: return Lang.t("Asisten suara");
            case BACK: return Lang.t("Kembali");
            case PLAYER: return Lang.t("Panel musik");
            case CLIMATE: return Lang.t("Panel AC");
            case CONDITION: return Lang.t("Panel kondisi mobil");
            case DASHCAM: return "Dashcam";
            case PARKING: return Lang.t("Parkir dan 360");
            case NIGHT: return Lang.t("Ganti siang dan malam");
            case GO_HOME: return Lang.t("Rute ke rumah");
            case GO_WORK: return Lang.t("Rute ke kantor");
            default: return Lang.t("Setelan");
        }
    }

    static int icon(String id, CarState s) {
        switch (id) {
            case HOME: return Icons.CAR;
            case MAP: return Icons.MAPS;
            case APPS: return Icons.APPS;
            case MUSIC: return s != null && s.playing ? Icons.PAUSE : Icons.PLAY;
            case NEXT: return Icons.NEXT;
            case PREVIOUS: return Icons.PREVIOUS;
            case LOUDER: case VOLUME: return Icons.SOUND;
            case SOFTER: return Icons.MINUS;
            case MUTE: return Icons.QUIET;
            case VOICE: return Icons.MIC;
            case BACK: return Icons.BACK;
            case PLAYER: return Icons.NOTE;
            case CLIMATE: return Icons.FAN;
            case CONDITION: return Icons.TYRE;
            case DASHCAM: return Icons.CAMERA;
            case PARKING: return Icons.VIEW_360;
            case NIGHT: return Icons.PALETTE;
            case GO_HOME: return Icons.HOUSE;
            case GO_WORK: return Icons.WORK;
            default: return Icons.GEAR;
        }
    }
}
