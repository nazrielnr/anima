package id.anima;

/** Fills the colours into assets/map_style.json: one layout, a day and a night palette. */
final class MapStyle {
    private static final String[][] COLOURS = {
            // token, day, night
            {"@land", "#e4e6e8", "#0c0d10"}, {"@green", "#d9e3d8", "#0e1512"}, {"@water", "#bfd3e2", "#0b1926"},
            {"@casing", "#d0d3d6", "#08090b"}, {"@minor", "#ffffff", "#20232a"}, {"@major", "#ffffff", "#383d47"},
            {"@motorway", "#fbe3a6", "#544b36"}, {"@building", "#dadde0", "#13151a"},
            {"@routeEdge", "#3159cc", "#3159cc"}, {"@route", "#3e6ae1", "#4c7dff"}, {"@behind", "#a9b0ba", "#343943"},
            {"@label", "#5c6065", "#9399a4"}, {"@faint", "#777c82", "#747a85"}, {"@strong", "#222427", "#e4e7ec"}};

    static String fill(String style, boolean night) {
        for (String[] c : COLOURS) style = style.replace(c[0], c[night ? 2 : 1]);
        return style;
    }

    private MapStyle() { }
}
