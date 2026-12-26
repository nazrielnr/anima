package id.anima;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Speaks directions: from recorded sentences in Indonesian (assets/voice, 22050 Hz mono), for which no speech engine is needed, or with the engine of the
 * head unit in any language that it has. Music gets quieter meanwhile.
 */
final class Voice {
    private static final int RATE = 22050, HEADER = 44;

    private final Context context;
    private final AudioManager audio;
    private final Handler worker;
    private final AudioAttributes use = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    /** An AudioFocusRequest, which Android has from version 8 on. */
    private final Object focus = Build.VERSION.SDK_INT < 26 ? null : new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(use).build();
    private static final AudioManager.OnAudioFocusChangeListener NOBODY = change -> { };
    /** Made when it is needed first; it takes a moment until it can speak, or finds out that it cannot. */
    private TextToSpeech engine;
    private boolean ready, broken;
    private String[] waiting;
    private AudioTrack track;
    private final Runnable end = this::finish;

    Voice(Context c) {
        context = c;
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        HandlerThread t = new HandlerThread("voice");
        t.start();
        worker = new Handler(t.getLooper());
    }

    void say(String... clips) {
        worker.post(() -> {
            String kind = Prefs.text(context, Prefs.VOICE, "auto");
            boolean own = Lang.code.equals("id");
            if (broken || kind.equals("recorded") || kind.equals("auto") && own) {
                if (own || kind.equals("recorded")) play(clips); // in another language silence is better than words nobody understands
            } else speak(clips);
        });
    }

    void stop() {
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            waiting = null;
            if (engine != null && ready) engine.stop();
            finish();
        });
    }

    void quit() {
        stop();
        worker.post(() -> {
            if (engine != null) engine.shutdown();
            engine = null;
        });
        worker.getLooper().quitSafely();
    }

    private void speak(String[] clips) {
        if (engine == null) {
            waiting = clips;
            engine = new TextToSpeech(context, how -> worker.post(() -> {
                if (engine == null) return;
                ready = how == TextToSpeech.SUCCESS;
                broken = !ready;
                String[] now = waiting;
                waiting = null;
                if (broken) Log.w(HomeActivity.TAG, "voice: no speech engine");
                else engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { worker.post(end); }
                    @Override public void onError(String id) { worker.post(end); }
                });
                if (now != null) say(now);
            }));
            return;
        }
        if (!ready) {
            waiting = clips;
            return;
        }
        int can = engine.setLanguage(Lang.locale());
        if (can == TextToSpeech.LANG_MISSING_DATA || can == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(HomeActivity.TAG, "voice: the speech engine does not know " + Lang.locale());
            if (Lang.code.equals("id")) play(clips);
            return;
        }
        finish();
        StringBuilder all = new StringBuilder();
        for (String c : clips) all.append(all.length() == 0 ? "" : " ").append(Words.said(c));
        engine.setAudioAttributes(use);
        hush();
        if (engine.speak(all.toString(), TextToSpeech.QUEUE_FLUSH, new Bundle(), "way") != TextToSpeech.SUCCESS) finish();
        else worker.postDelayed(end, 15_000); // an engine that never says it is done
    }

    @SuppressWarnings("deprecation") private void hush() {
        if (Build.VERSION.SDK_INT >= 26) audio.requestAudioFocus((AudioFocusRequest) focus);
        else audio.requestAudioFocus(NOBODY, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        quiet = true;
    }
    private boolean quiet;

    private void play(String[] clips) {
        finish();
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (String clip : clips) {
            if (all.size() > 0) all.write(new byte[RATE / 3 * 2], 0, RATE / 3 * 2); // a pause between sentences
            try (InputStream in = context.getAssets().open("voice/" + clip + ".wav")) {
                for (int skip = HEADER; skip > 0; ) skip -= (int) in.skip(skip);
                for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            } catch (IOException e) {
                Log.w(HomeActivity.TAG, "voice " + clip + ": " + e);
            }
        }
        if (all.size() == 0) return;
        hush();
        track = new AudioTrack.Builder().setAudioAttributes(use).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(all.size())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
        track.write(all.toByteArray(), 0, all.size());
        track.play();
        worker.postDelayed(end, all.size() / 2 * 1000L / RATE + 250);
    }

    @SuppressWarnings("deprecation") private void finish() {
        worker.removeCallbacks(end);
        if (track != null) track.release();
        track = null;
        if (!quiet) return;
        quiet = false;
        if (Build.VERSION.SDK_INT >= 26) audio.abandonAudioFocusRequest((AudioFocusRequest) focus);
        else audio.abandonAudioFocus(NOBODY);
    }
}