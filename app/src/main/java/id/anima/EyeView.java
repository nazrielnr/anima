package id.anima;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.view.Surface;
import android.view.TextureView;

/** Where the picture of one of the car's cameras is seen, or of all from above. As long as it is on the screen the cameras are open. */
@SuppressLint("ViewConstructor")
final class EyeView extends TextureView implements TextureView.SurfaceTextureListener {
    private final EyeFeed feed;
    private EyeFeed.Out out;
    private int eye;

    EyeView(Context c, int eye) {
        super(c);
        this.eye = eye;
        feed = EyeFeed.get(c);
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    int eye() { return eye; }

    void look(int at) {
        eye = at;
        if (out != null) out.eye = at;
    }

    /** What part of its width is seen, and how much of the lens' bend is taken out. */
    private float from = 0, to = 1, straight = .75f;

    void part(float from, float to, float straight) {
        this.from = from;
        this.to = to;
        this.straight = straight;
        if (out == null) return;
        out.from = from;
        out.to = to;
        out.straight = straight;
    }

    private float x, y, metre, length, width;

    /** From above: the middle of the car and the pixels of a metre, both in those of this view; and the car's size in metres. */
    void lay(float x, float y, float metre, float length, float width) {
        this.x = x;
        this.y = y;
        this.metre = metre;
        this.length = length;
        this.width = width;
        if (out == null || metre <= 0) return;
        out.x = x;
        out.y = y;
        out.metre = metre;
        out.length = length;
        out.width = width;
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        out = new EyeFeed.Out(new Surface(t), w, h, eye);
        part(from, to, straight);
        lay(x, y, metre, length, width);
        feed.show(out);
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
        if (out == null) return;
        out.wide = w;
        out.high = h;
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
        EyeFeed.Out gone = out;
        out = null;
        if (gone == null) return true;
        feed.hide(gone, () -> {
            gone.surface.release();
            t.release();
        });
        return false; // released there, when nothing is drawn any more
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) { }
}
