package dev.glidian.kido;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Short console beeps, synthesized only when sound is enabled so disabled sound has no startup cost.
 * Each sound is a list of {start Hz, end Hz, milliseconds} parts; a start of 0 is a gap.
 */
final class Beeps {
    private static final int RATE = 22050;

    private AudioTrack tick, section, launch, alert;
    private boolean on;

    Beeps(boolean on) {
        if (on) setOn(true);
    }

    boolean isOn() {
        return on;
    }

    void setOn(boolean on) {
        if (this.on == on) return;
        this.on = on;
        if (on) {
            initialize();
        } else {
            releaseTracks();
        }
    }

    void tick() { play(tick); }
    void section() { play(section); }
    void launch() { play(launch); }
    void alert() { play(alert); }

    void release() {
        on = false;
        releaseTracks();
    }

    private void initialize() {
        if (tick != null) return;
        tick = track(0.07f, new float[][]{{2400, 2400, 16}});
        section = track(0.09f, new float[][]{{1320, 1320, 45}, {0, 0, 25}, {1760, 1760, 60}});
        launch = track(0.09f, new float[][]{{880, 1760, 110}});
        alert = track(0.10f, new float[][]{{660, 660, 140}, {0, 0, 120}, {660, 660, 140}});
    }

    private void releaseTracks() {
        release(tick);
        release(section);
        release(launch);
        release(alert);
        tick = section = launch = alert = null;
    }

    private static void release(AudioTrack track) {
        if (track == null) return;
        try {
            track.stop();
        } catch (IllegalStateException ignored) {
        }
        track.release();
    }

    private void play(AudioTrack t) {
        if (!on || t == null) return;
        try {
            t.stop();
            t.reloadStaticData();
            t.play();
        } catch (IllegalStateException ignored) {
        }
    }

    private static AudioTrack track(float volume, float[][] parts) {
        int total = 0;
        for (float[] p : parts) total += (int) (RATE * p[2] / 1000);
        short[] pcm = new short[total];
        int at = 0;
        for (float[] p : parts) {
            int n = (int) (RATE * p[2] / 1000);
            double phase = 0;
            for (int i = 0; i < n; i++, at++) {
                if (p[0] == 0) continue;
                double f = p[0] + (p[1] - p[0]) * i / n;
                phase += 2 * Math.PI * f / RATE;
                // Quick attack and a soft tail so the beeps don't click.
                double env = Math.min(1, i / (RATE * 0.003)) * Math.min(1, (n - i) / (RATE * 0.012));
                pcm[at] = (short) (Math.sin(phase) * env * volume * Short.MAX_VALUE);
            }
        }
        try {
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
            t.write(pcm, 0, pcm.length);
            return t;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
