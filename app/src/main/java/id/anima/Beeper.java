package id.anima;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** The tones for parking, for cars whose sensors have none of their own: faster the nearer, and in the end without a break. Main thread. */
final class Beeper {
    private static final int RATE = 22050, TONE_MS = 70;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AudioTrack track;
    private boolean rear;
    /** See Park.beat. */
    private int beat = -1;
    private final Runnable next = this::sound;

    void set(int beat, boolean rear) {
        if (beat == this.beat && (rear == this.rear || beat < 0)) return;
        boolean was = this.beat >= 0 && this.beat != 0 && beat > 0 && rear == this.rear; // only the pace changes
        this.beat = beat;
        this.rear = rear;
        if (was) return;
        main.removeCallbacks(next);
        end();
        if (beat >= 0) sound();
    }

    private void sound() {
        end();
        if (beat < 0) return;
        int ms = beat == 0 ? 250 : TONE_MS, n = RATE * ms / 1000;
        double pitch = rear ? 880 : 1320;
        pitch = Math.round(pitch * n / RATE) * (double) RATE / n; // whole waves, so that it can go on without a click
        short[] wave = new short[n];
        for (int i = 0; i < n; i++) {
            double soft = beat == 0 ? 1 : Math.min(1, Math.min(i, n - 1 - i) / (RATE * .004));
            wave[i] = (short) (Math.sin(2 * Math.PI * pitch * i / RATE) * soft * 9000);
        }
        try {
            track = new AudioTrack(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(), n * 2, AudioTrack.MODE_STATIC, android.media.AudioManager.AUDIO_SESSION_ID_GENERATE);
            track.write(wave, 0, n);
            if (beat == 0) track.setLoopPoints(0, n, -1);
            track.play();
        } catch (RuntimeException e) {
            Log.w(HomeActivity.TAG, "tone: " + e);
            end();
        }
        if (beat > 0) main.postDelayed(next, beat);
    }

    private void end() {
        if (track != null) track.release();
        track = null;
    }
}
