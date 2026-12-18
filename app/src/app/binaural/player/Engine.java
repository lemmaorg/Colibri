package app.binaural.player;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import org.json.JSONObject;
import java.util.Random;

/** Generates the binaural tones and background noise and streams them to an AudioTrack. */
public final class Engine {
    static final int SR = 48000;
    private static final int FRAMES = 512;

    // Settings (written by UI thread, read by audio thread)
    static volatile double carrier = 200, beat = 10, noiseLvl = 25, toneLvl = 70, vol = 30, fadeIn = 20, fadeOut = 30;
    static volatile String wave = "sine", noise = "pink", name = "Relaxation";
    static volatile int timerMin = 30;
    static volatile String settingsJson = "{}";

    // Glide state (in seconds since start)
    private static volatile boolean gliding = false;
    private static volatile double gFrom, gTo, gT0, gDur;

    // Run state
    private static volatile boolean running = false, fading = false, stopRequested = false;
    private static volatile double fadeDur = 1, requestedFade = 1;
    static volatile long startedAtMs = 0, endAtMs = 0;
    private static volatile double nowSec = 0, curBeatShown = 10;
    private static volatile Thread thread;
    private static final Object lock = new Object();

    static boolean isRunning() { return running; }
    static boolean isFading() { return fading; }
    static double shownBeat() { return running ? curBeatShown : beat; }
    static boolean isGliding() { return running && gliding; }

    static void apply(String json, boolean starting) {
        try {
            JSONObject o = new JSONObject(json);
            double oldBeat = beat;
            carrier = clamp(o.optDouble("carrier", carrier), 20, 1000);
            double nb = clamp(o.optDouble("beat", beat), 0.1, 60);
            beat = nb;
            wave = o.optString("wave", wave);
            noise = o.optString("noise", noise);
            noiseLvl = clamp(o.optDouble("noiseLvl", noiseLvl), 0, 100);
            toneLvl = clamp(o.optDouble("toneLvl", toneLvl), 0, 100);
            vol = clamp(o.optDouble("vol", vol), 0, 100);
            fadeIn = clamp(o.optDouble("fadeIn", fadeIn), 0, 600);
            fadeOut = clamp(o.optDouble("fadeOut", fadeOut), 0, 600);
            timerMin = (int) clamp(o.optDouble("timer", timerMin), 0, 1440);
            name = o.optString("name", "Custom");
            boolean glide = o.optBoolean("glide", false);
            double from = clamp(o.optDouble("from", nb), 0.1, 60);
            double mins = clamp(o.optDouble("mins", 10), 0.1, 120);
            boolean regl = o.optBoolean("regl", false);
            settingsJson = json;
            if (starting) {
                if (glide && Math.abs(from - nb) > 1e-6) { gFrom = from; gTo = nb; gT0 = 0; gDur = mins * 60; gliding = true; }
                else gliding = false;
                curBeatShown = gliding ? from : nb;
            } else if (running) {
                if (regl && glide && Math.abs(from - nb) > 1e-6) {
                    gFrom = curBeatShown; gTo = nb; gT0 = nowSec; gDur = mins * 60; gliding = true;
                } else if (!glide || Math.abs(oldBeat - nb) > 1e-6 || regl) {
                    gliding = false;
                }
                long t = startedAtMs;
                if (!fading) endAtMs = timerMin > 0 ? t + timerMin * 60000L : 0;
            }
        } catch (Exception e) { /* ignore bad input */ }
    }

    static double clamp(double v, double lo, double hi) { return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v)); }

    static void start(String json) {
        synchronized (lock) {
            if (thread != null && thread.isAlive()) {
                stopRequested = true; requestedFade = 0.02;
                try { thread.join(1000); } catch (InterruptedException ignored) {}
            }
            apply(json, true);
            stopRequested = false; fading = false; running = true; nowSec = 0;
            startedAtMs = System.currentTimeMillis();
            endAtMs = timerMin > 0 ? startedAtMs + timerMin * 60000L : 0;
            thread = new Thread(new Runnable() { public void run() { loop(); } }, "binaural-audio");
            thread.setPriority(Thread.MAX_PRIORITY);
            thread.start();
        }
    }

    static void stop(double fade) { requestedFade = Math.max(0.02, fade); stopRequested = true; }

    private static double polyblep(double t, double dt) {
        if (t < dt) { t /= dt; return t + t - t * t - 1; }
        if (t > 1 - dt) { t = (t - 1) / dt; return t * t + t + t + 1; }
        return 0;
    }

    private static double osc(String w, double p, double dt) {
        switch (w) {
            case "triangle": return 1 - 4 * Math.abs(p - 0.5);
            case "sawtooth": return (2 * p - 1 - polyblep(p, dt)) * 0.9;
            case "square": { double v = (p < 0.5 ? 1 : -1) + polyblep(p, dt) - polyblep((p + 0.5) % 1.0, dt); return v * 0.8; }
            case "warm": { double a = 2 * Math.PI * p; return (Math.sin(a) + 0.3 * Math.sin(2 * a) + 0.12 * Math.sin(3 * a) + 0.05 * Math.sin(4 * a)) / 1.3; }
            default: return Math.sin(2 * Math.PI * p);
        }
    }

    private static double waveGain(String w) {
        switch (w) { case "warm": return 0.8; case "triangle": return 0.9; case "sawtooth": return 0.5; case "square": return 0.42; default: return 1; }
    }
    private static double noiseGain(String n) {
        switch (n) { case "white": return 0.3; case "pink": return 0.55; case "brown": return 1; default: return 0; }
    }

    // Noise generator state per channel
    private static final class Noise {
        final Random r; double b0, b1, b2, b3, b4, b5, b6, last;
        Noise(long seed) { r = new Random(seed); }
        double next(String kind) {
            double w = r.nextDouble() * 2 - 1;
            switch (kind) {
                case "white": return w * 0.8;
                case "pink": {
                    b0 = .99886 * b0 + w * .0555179; b1 = .99332 * b1 + w * .0750759; b2 = .969 * b2 + w * .153852;
                    b3 = .8665 * b3 + w * .3104856; b4 = .55 * b4 + w * .5329522; b5 = -.7616 * b5 - w * .016898;
                    double v = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * .5362; b6 = w * .115926;
                    return v * 0.11 * 0.8;
                }
                case "brown": { last = (last + .02 * w) / 1.02; return Math.max(-1, Math.min(1, last * 3.5)); }
                default: return 0;
            }
        }
    }

    private static void loop() {
        int minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track;
        try {
            track = new AudioTrack(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                new AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
                Math.max(minBuf, FRAMES * 4 * 4), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
            track.play();
        } catch (Exception e) { running = false; return; }

        short[] buf = new short[FRAMES * 2];
        Noise nl = new Noise(System.nanoTime()), nr = new Noise(System.nanoTime() ^ 0x5DEECE66DL);
        double phL = 0, phR = 0.25;
        double curCarrier = carrier, curBeat = gliding ? gFrom : beat;
        double gTone = 0, gNoise = 0, gVol = 0;
        double env = 0; // 0..1 fade envelope
        double fadeStartEnv = 0, fadeElapsed = 0;
        double inSec = Math.max(0.05, fadeIn);
        String curNoise = noise.equals("none") ? "pink" : noise;
        final double bufSec = FRAMES / (double) SR;
        final double kF = 1 - Math.exp(-bufSec / 0.12);

        while (true) {
            if (Thread.currentThread() != thread) break;
            // stop / timer handling
            if (!fading) {
                double f = -1;
                if (stopRequested) f = requestedFade;
                else if (endAtMs > 0) {
                    long remain = endAtMs - System.currentTimeMillis();
                    if (remain <= fadeOut * 1000) f = Math.max(0.05, remain / 1000.0);
                }
                if (f > 0) { fading = true; fadeDur = f; fadeStartEnv = env; fadeElapsed = 0; }
            } else if (stopRequested && requestedFade < fadeDur - fadeElapsed) {
                // user pressed stop while timer fade was running: finish faster
                fadeStartEnv = env; fadeElapsed = 0; fadeDur = requestedFade;
            }

            // targets
            double tBeat;
            if (gliding) {
                double e = (nowSec - gT0) / gDur;
                if (e >= 1) { gliding = false; tBeat = beat; } else tBeat = gFrom + (gTo - gFrom) * Math.max(0, e);
                curBeat = tBeat; // glide is already smooth
            } else { tBeat = beat; curBeat += (tBeat - curBeat) * kF; }
            curCarrier += (carrier - curCarrier) * kF;
            curBeatShown = curBeat;

            String w = wave, nk = noise;
            if (!nk.equals("none")) curNoise = nk;
            double tTone = toneLvl / 100.0 * waveGain(w) * 0.5;
            double tNoise = noiseLvl / 100.0 * noiseGain(nk) * 0.5;
            double tVol = Math.pow(vol / 100.0, 2) * 1.5;
            double nTone = gTone + (tTone - gTone) * kF, nNoise = gNoise + (tNoise - gNoise) * kF, nVol = gVol + (tVol - gVol) * kF;

            // envelope at end of this buffer
            double nEnv;
            if (fading) {
                fadeElapsed += bufSec;
                nEnv = fadeStartEnv * Math.max(0, 1 - fadeElapsed / fadeDur);
            } else {
                nEnv = Math.min(1, env + bufSec / inSec);
            }

            double fL = Math.max(1, curCarrier - curBeat / 2), fR = Math.max(1, curCarrier + curBeat / 2);
            double dL = fL / SR, dR = fR / SR;
            for (int i = 0; i < FRAMES; i++) {
                double a = (i + 1) / (double) FRAMES;
                double ge = env + (nEnv - env) * a;
                double gv = (gVol + (nVol - gVol) * a) * ge;
                double gt = gTone + (nTone - gTone) * a, gn = gNoise + (nNoise - gNoise) * a;
                double l = osc(w, phL, dL) * gt + (gn > 1e-6 ? nl.next(curNoise) * gn : 0);
                double r = osc(w, phR, dR) * gt + (gn > 1e-6 ? nr.next(curNoise) * gn : 0);
                l *= gv; r *= gv;
                l = l > 0.95 ? 0.95 + 0.05 * Math.tanh((l - 0.95) * 20) : (l < -0.95 ? -0.95 + 0.05 * Math.tanh((l + 0.95) * 20) : l);
                r = r > 0.95 ? 0.95 + 0.05 * Math.tanh((r - 0.95) * 20) : (r < -0.95 ? -0.95 + 0.05 * Math.tanh((r + 0.95) * 20) : r);
                buf[2 * i] = (short) (l * 32767);
                buf[2 * i + 1] = (short) (r * 32767);
                phL += dL; if (phL >= 1) phL -= 1;
                phR += dR; if (phR >= 1) phR -= 1;
            }
            gTone = nTone; gNoise = nNoise; gVol = nVol; env = nEnv;
            nowSec += bufSec;
            track.write(buf, 0, buf.length);

            if (fading && fadeElapsed >= fadeDur) break;
        }
        try { track.stop(); } catch (Exception ignored) {}
        track.release();
        if (Thread.currentThread() == thread) { running = false; fading = false; stopRequested = false; gliding = false; endAtMs = 0; }
    }

    /** Plays a short low note in the left ear, then a higher note in the right ear. */
    static void earTest() {
        new Thread(new Runnable() { public void run() {
            try {
                int n = (int) (SR * 2.2);
                short[] b = new short[n * 2];
                for (int i = 0; i < n; i++) {
                    double t = i / (double) SR;
                    int ch = t < 1.1 ? 0 : 1;
                    double lt = ch == 0 ? t : t - 1.2;
                    if (lt < 0 || lt > 0.95) continue;
                    double e = Math.min(1, Math.min(lt / 0.05, (0.95 - lt) / 0.1));
                    double f = ch == 0 ? 392 : 523.25;
                    b[2 * i + ch] = (short) (Math.sin(2 * Math.PI * f * lt) * e * 0.12 * 32767);
                }
                AudioTrack t = new AudioTrack(
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                    new AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
                    b.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
                t.write(b, 0, b.length);
                t.play();
                Thread.sleep(2600);
                t.release();
            } catch (Exception ignored) {}
        } }).start();
    }

    static String stateJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("playing", running);
            o.put("fading", fading);
            o.put("beat", shownBeat());
            o.put("gliding", isGliding());
            long now = System.currentTimeMillis();
            o.put("remainingMs", running && endAtMs > 0 ? Math.max(0, endAtMs - now) : 0);
            o.put("elapsedMs", running ? now - startedAtMs : 0);
            o.put("timed", running && endAtMs > 0);
            o.put("settings", running ? settingsJson : "");
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }
}
