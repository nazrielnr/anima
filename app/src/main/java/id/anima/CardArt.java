package id.anima;

import android.graphics.Bitmap;


/** The cover of a song as the music card shows it. */
final class CardArt {
    static final int HEIGHT = 140;

    static Bitmap square(Bitmap cover) {
        int side = Math.min(cover.getWidth(), cover.getHeight());
        Bitmap middle = Bitmap.createBitmap(cover, (cover.getWidth() - side) / 2, (cover.getHeight() - side) / 2, side, side);
        return Bitmap.createScaledBitmap(middle, HEIGHT, HEIGHT, true);
    }

    private CardArt() { }
}
