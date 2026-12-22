package io.github.stuttererchen.homeview.audio;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Synthesizes crisp, Apple/HomeKit-inspired confirmation chimes directly to PCM via AudioTrack
 * (never MediaPlayer) so M10 Allwinner firmware plays reliably with sub-20ms latency.
 */
public final class PanelChimePlayer {
    private static final String TAG = "M10Chime";
    private static final int SAMPLE_RATE = 44100;
    private static final ExecutorService AUDIO_POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "chime-audio");
        t.setDaemon(true);
        return t;
    });

    private PanelChimePlayer() {}

    public static void playOn() {
        enqueue("on");
    }

    public static void playOff() {
        enqueue("off");
    }

    public static void playError() {
        enqueue("error");
    }

    private static void enqueue(final String kind) {
        AUDIO_POOL.execute(new Runnable() {
            @Override
            public void run() {
                playSync(kind);
            }
        });
    }

    private static void playSync(String kind) {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean night = (hour >= 23 || hour < 8);
        double gain = night ? 0.32 : 0.85;

        final short[] pcm;
        final int durationMs;
        if ("off".equals(kind)) {
            durationMs = 130;
            pcm = synthesizeChime(durationMs, 880.0, 698.5, 0.030, 0.040, 0.18, 0.0, gain);
        } else if ("error".equals(kind)) {
            durationMs = 150;
            pcm = synthesizeError(durationMs, gain * 0.55);
        } else {
            durationMs = 130;
            pcm = synthesizeChime(durationMs, 1046.5, 1318.5, 0.028, 0.036, 0.26, 0.07, gain);
        }

        AudioTrack track = null;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();

            int written = track.write(pcm, 0, pcm.length);
            if (written > 0) {
                track.play();
                Thread.sleep(durationMs + 30L);
                Log.d(TAG, "played chime=" + kind + " night=" + night);
            } else {
                Log.w(TAG, "AudioTrack write failed: " + written);
            }
        } catch (Throwable t) {
            Log.w(TAG, "playSync error (" + kind + "): " + t.getMessage());
        } finally {
            if (track != null) {
                try {
                    track.stop();
                } catch (Exception ignored) {
                }
                try {
                    track.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static short[] synthesizeChime(int durationMs, double fStart, double fEnd, double glideSec,
                                           double decayTauSec, double h2Amp, double h3Amp, double gain) {
        int count = (SAMPLE_RATE * durationMs) / 1000;
        short[] out = new short[count];
        double totalSec = count / (double) SAMPLE_RATE;
        double attackSec = 0.004;
        double fadeOutSec = 0.008;
        double norm = 1.0 + h2Amp + h3Amp;
        double phase = 0.0;

        for (int i = 0; i < count; i++) {
            double t = i / (double) SAMPLE_RATE;
            double p = Math.min(1.0, t / glideSec);
            // Smoothstep interpolation for glassy shimmer pitch glide
            double s = p * p * (3.0 - 2.0 * p);
            double freq = fStart + (fEnd - fStart) * s;
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;

            double wave = Math.sin(phase);
            if (h2Amp > 0.0) {
                wave += h2Amp * Math.sin(2.0 * phase);
            }
            if (h3Amp > 0.0) {
                wave += h3Amp * Math.exp(-t / (decayTauSec * 0.5)) * Math.sin(3.0 * phase);
            }
            wave /= norm;

            double env = Math.exp(-t / decayTauSec);
            if (t < attackSec) {
                env *= (t / attackSec);
            }
            double rem = totalSec - t;
            if (rem < fadeOutSec) {
                double r = Math.max(0.0, rem / fadeOutSec);
                env *= 0.5 * (1.0 - Math.cos(Math.PI * r));
            }

            double val = wave * env * gain * 32767.0;
            if (val > 32767.0) val = 32767.0;
            else if (val < -32768.0) val = -32768.0;
            out[i] = (short) Math.round(val);
        }
        return out;
    }

    private static short[] synthesizeError(int durationMs, double gain) {
        int count = (SAMPLE_RATE * durationMs) / 1000;
        short[] out = new short[count];
        double phase = 0.0;
        for (int i = 0; i < count; i++) {
            double t = i / (double) SAMPLE_RATE;
            double freq;
            double env = 0.0;
            if (t >= 0.0 && t <= 0.055) {
                freq = 330.0;
                double u = t / 0.055;
                env = Math.sin(Math.PI * u);
            } else if (t >= 0.085 && t <= 0.145) {
                freq = 262.0;
                double u = (t - 0.085) / 0.060;
                env = Math.sin(Math.PI * u);
            } else {
                freq = 262.0;
            }
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double wave = (Math.sin(phase) + 0.12 * Math.sin(2.0 * phase)) / 1.12;
            double val = wave * env * gain * 32767.0;
            if (val > 32767.0) val = 32767.0;
            else if (val < -32768.0) val = -32768.0;
            out[i] = (short) Math.round(val);
        }
        return out;
    }
}
