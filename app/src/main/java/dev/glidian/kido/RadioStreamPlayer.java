package dev.glidian.kido;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Small platform-only streaming decoder. Uses MediaExtractor for HTTP demuxing,
 * MediaCodec for decoding, and AudioTrack for output; no bundled player library.
 */
final class RadioStreamPlayer implements Runnable {
    interface Listener {
        void onReady();
        void onError(String message, Throwable error);
    }

    private static final String TAG = "KidoRadio";
    private final String url;
    private final Listener listener;
    private final Object lock = new Object();
    private volatile boolean stopped;
    private volatile boolean paused;
    private volatile boolean ready;
    private Thread thread;
    private MediaExtractor extractor;
    private MediaCodec decoder;
    private AudioTrack audioTrack;

    RadioStreamPlayer(String url, Listener listener) {
        this.url = url;
        this.listener = listener;
    }

    void start() {
        if (thread != null) return;
        thread = new Thread(this, "KidoRadioDecoder");
        thread.start();
    }

    void pause() {
        paused = true;
        synchronized (lock) {
            if (audioTrack != null) {
                try { audioTrack.pause(); } catch (RuntimeException ignored) {}
            }
        }
    }

    void resume() {
        paused = false;
        synchronized (lock) {
            if (audioTrack != null) {
                try { audioTrack.play(); } catch (RuntimeException ignored) {}
            }
            lock.notifyAll();
        }
    }

    void stop() {
        stopped = true;
        synchronized (lock) {
            lock.notifyAll();
        }
        Thread t = thread;
        if (t != null) t.interrupt();
        release();
    }

    @Override public void run() {
        boolean inputEnded = false;
        boolean outputEnded = false;
        boolean readySent = false;
        try {
            extractor = new MediaExtractor();
            Map<String, String> headers = new HashMap<>();
            headers.put("Icy-MetaData", "0");
            extractor.setDataSource(url, headers);

            int audioTrackIndex = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIndex = i;
                    format = candidate;
                    break;
                }
            }
            if (audioTrackIndex < 0 || format == null) {
                throw new IOException("No audio track found in stream");
            }

            String mime = format.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, null, null, 0);
            decoder.start();
            extractor.selectTrack(audioTrackIndex);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!stopped && !outputEnded) {
                waitWhilePaused();
                if (stopped) break;

                if (!inputEnded) {
                    int inputIndex = decoder.dequeueInputBuffer(10000);
                    if (inputIndex >= 0) {
                        ByteBuffer input = decoder.getInputBuffer(inputIndex);
                        if (input == null) throw new IOException("Decoder input buffer unavailable");
                        input.clear();
                        int size = extractor.readSampleData(input, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEnded = true;
                        } else {
                            long pts = extractor.getSampleTime();
                            decoder.queueInputBuffer(inputIndex, 0, size, Math.max(0, pts), 0);
                            extractor.advance();
                        }
                    }
                }

                int outputIndex = decoder.dequeueOutputBuffer(info, 10000);
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    configureOutput(decoder.getOutputFormat());
                    if (!readySent) {
                        readySent = true;
                        ready = true;
                        listener.onReady();
                    }
                } else if (outputIndex >= 0) {
                    ByteBuffer output = decoder.getOutputBuffer(outputIndex);
                    if (output != null && info.size > 0) {
                        output.position(info.offset);
                        output.limit(info.offset + info.size);
                        writeAudio(output, info.size);
                    }
                    outputEnded = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    decoder.releaseOutputBuffer(outputIndex, false);
                }
            }
        } catch (Exception e) {
            if (!stopped) {
                Log.e(TAG, "Native extractor playback failed: " + url, e);
                listener.onError(e.getMessage() == null ? "Stream playback failed" : e.getMessage(), e);
            }
        } finally {
            release();
        }
    }

    private void configureOutput(MediaFormat outputFormat) throws IOException {
        int sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        int channelMask = channels == 1
                ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minBuffer = AudioTrack.getMinBufferSize(sampleRate, channelMask,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) throw new IOException("Unsupported decoded audio format");

        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .build())
                .setBufferSizeInBytes(Math.max(minBuffer * 4, sampleRate / 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        synchronized (lock) {
            audioTrack = track;
            if (!paused && !stopped) track.play();
        }
    }

    private void writeAudio(ByteBuffer pcm, int size) throws IOException {
        byte[] data = new byte[size];
        pcm.get(data);
        int offset = 0;
        while (offset < size && !stopped) {
            waitWhilePaused();
            if (stopped) return;
            AudioTrack track;
            synchronized (lock) { track = audioTrack; }
            if (track == null) throw new IOException("Audio output is not ready");
            int written = track.write(data, offset, size - offset, AudioTrack.WRITE_BLOCKING);
            if (written < 0) throw new IOException("AudioTrack write failed: " + written);
            offset += written;
        }
    }

    private void waitWhilePaused() {
        if (!paused || stopped) return;
        synchronized (lock) {
            while (paused && !stopped) {
                try { lock.wait(); } catch (InterruptedException e) {
                    if (stopped) return;
                }
            }
        }
    }

    private void release() {
        synchronized (lock) {
            if (audioTrack != null) {
                try { audioTrack.pause(); } catch (RuntimeException ignored) {}
                try { audioTrack.flush(); } catch (RuntimeException ignored) {}
                try { audioTrack.release(); } catch (RuntimeException ignored) {}
                audioTrack = null;
            }
        }
        if (decoder != null) {
            try { decoder.stop(); } catch (RuntimeException ignored) {}
            try { decoder.release(); } catch (RuntimeException ignored) {}
            decoder = null;
        }
        if (extractor != null) {
            try { extractor.release(); } catch (RuntimeException ignored) {}
            extractor = null;
        }
    }
}
