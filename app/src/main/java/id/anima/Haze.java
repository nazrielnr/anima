package id.anima;

import android.graphics.Canvas;
import android.graphics.RectF;

/** The map seen through a card, made by the graphics chip itself. */
interface Haze {
    /** This view draws its cards anew from here on. What one of them draws stays as it is until then, whatever the others do meanwhile. */
    void begin(Object view);
    /** A card at this place of the canvas; x, y, w, h: which part of the map lies behind it, from 0 to 1. */
    void plate(Canvas c, RectF at, boolean night, float alpha, float x, float y, float w, float h);
    /** A strip along the foot: sharp at its upper edge and more and more out of focus further down. */
    void melt(Canvas c, RectF at, boolean night, float alpha, float x, float y, float w, float h);
}
