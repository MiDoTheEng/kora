package app.kora;

import java.util.Random;

/**
 * Every sound in Kora is synthesised on the phone, fresh for each video: music bed, stadium crowd,
 * goal roar, whooshes, ticks and dings. No copyrighted music or samples, ever.
 */
final class Sfx {
    static final int SR = AudioTools.SR;

    private Sfx() {}

    // ------------------------------------------------------------------ small building blocks

    /** Simple biquad band-pass (RBJ), in place on a copy. */
    private static float[] bandpass(float[] x, double f0, double q) {
        double w = 2 * Math.PI * f0 / SR, alpha = Math.sin(w) / (2 * q), cos = Math.cos(w);
        double b0 = alpha, b2 = -alpha, a0 = 1 + alpha, a1 = -2 * cos, a2 = 1 - alpha;
        float[] y = new float[x.length];
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double v = (b0 * x[i] + b2 * x2 - a1 * y1 - a2 * y2) / a0;
            x2 = x1; x1 = x[i]; y2 = y1; y1 = v;
            y[i] = (float) v;
        }
        return y;
    }

    private static float[] noise(int n, Random r) {
        float[] o = new float[n];
        for (int i = 0; i < n; i++) o[i] = (float) (r.nextDouble() * 2 - 1);
        return o;
    }

    private static void norm(float[] x, float to) {
        float p = 0;
        for (float v : x) p = Math.max(p, Math.abs(v));
        if (p > 0) for (int i = 0; i < x.length; i++) x[i] = x[i] / p * to;
    }

    static void add(float[] dst, float[] src, int at, float gain) {
        for (int i = 0; i < src.length; i++) {
            int k = at + i;
            if (k < 0) continue;
            if (k >= dst.length) break;
            dst[k] += src[i] * gain;
        }
    }

    // ------------------------------------------------------------------ one-shots

    static float[] whoosh(Random r) {
        int n = (int) (SR * 0.55);
        float[] src = noise(n, r);
        float[] o = new float[n];
        // sweep a band-pass upward by processing in blocks
        int blk = 512;
        for (int s = 0; s < n; s += blk) {
            int e = Math.min(n, s + blk);
            float[] part = new float[e - s];
            System.arraycopy(src, s, part, 0, e - s);
            double f = 300 + 3200 * Math.pow((double) s / n, 1.4);
            float[] y = bandpass(part, f, 1.2);
            for (int i = 0; i < y.length; i++) {
                double t = (double) (s + i) / n;
                o[s + i] = (float) (y[i] * Math.sin(Math.PI * t));
            }
        }
        norm(o, 0.5f);
        return o;
    }

    static float[] ding() {
        int n = (int) (SR * 1.2);
        float[] o = new float[n];
        double[] fr = {1318.5, 1975.5, 2637, 3951};
        double[] am = {0.6, 0.3, 0.18, 0.08};
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR, v = 0;
            for (int k = 0; k < fr.length; k++) v += am[k] * Math.sin(2 * Math.PI * fr[k] * t) * Math.exp(-t * (3 + k * 2));
            o[i] = (float) v;
        }
        norm(o, 0.45f);
        return o;
    }

    static float[] pop() {
        int n = (int) (SR * 0.12);
        float[] o = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double f = 900 - 500 * t / 0.12;
            o[i] = (float) (Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 40));
        }
        norm(o, 0.4f);
        return o;
    }

    static float[] tick(boolean last) {
        int n = (int) (SR * (last ? 0.35 : 0.06));
        float[] o = new float[n];
        double f = last ? 660 : 2200;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            o[i] = (float) (Math.sin(2 * Math.PI * f * t) * Math.exp(-t * (last ? 9 : 70)));
        }
        norm(o, last ? 0.4f : 0.3f);
        return o;
    }

    /** Boot on ball. */
    static float[] kick(Random r) {
        int n = (int) (SR * 0.18);
        float[] o = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            o[i] = (float) (Math.sin(2 * Math.PI * (180 - 400 * t) * t) * Math.exp(-t * 28) + (r.nextDouble() - 0.5) * 0.6 * Math.exp(-t * 90));
        }
        norm(o, 0.45f);
        return o;
    }

    /** Deep impact for the anime goal. */
    static float[] boom() {
        int n = (int) (SR * 1.4);
        float[] o = new float[n];
        Random r = new Random(3);
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            o[i] = (float) (Math.sin(2 * Math.PI * (38 + 80 * Math.exp(-t * 6)) * t) * Math.exp(-t * 2.6)
                    + (r.nextDouble() - 0.5) * 0.5 * Math.exp(-t * 18));
        }
        norm(o, 0.9f);
        return o;
    }

    /** Rising "charge" before the special shot. */
    static float[] riser(Random r, double seconds) {
        int n = (int) (SR * seconds);
        float[] src = noise(n, r);
        float[] o = new float[n];
        int blk = 512;
        for (int s = 0; s < n; s += blk) {
            int e = Math.min(n, s + blk);
            float[] part = new float[e - s];
            System.arraycopy(src, s, part, 0, e - s);
            double u = (double) s / n;
            float[] y = bandpass(part, 200 + 4000 * u * u, 2.0);
            for (int i = 0; i < y.length; i++) {
                double t = (double) (s + i) / SR, uu = (double) (s + i) / n;
                o[s + i] = (float) (y[i] * uu * uu + 0.3 * Math.sin(2 * Math.PI * (110 + 330 * uu) * t) * uu);
            }
        }
        norm(o, 0.7f);
        return o;
    }

    /** Stadium: low murmur for `n` samples. */
    static float[] crowdBed(int n, Random r) {
        float[] a = bandpass(noise(n, r), 520, 0.6);
        float[] b = bandpass(noise(n, r), 1400, 0.9);
        float[] o = new float[n];
        double p1 = r.nextDouble() * 6, p2 = r.nextDouble() * 6;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double m = 0.7 + 0.2 * Math.sin(2 * Math.PI * 0.07 * t + p1) + 0.1 * Math.sin(2 * Math.PI * 0.23 * t + p2);
            o[i] = (float) ((a[i] + 0.5 * b[i]) * m);
        }
        norm(o, 1f);
        return o;
    }

    /** The roar when the ball hits the net. */
    static float[] roar(Random r) {
        int n = (int) (SR * 5.5);
        float[] a = bandpass(noise(n, r), 700, 0.5);
        float[] b = bandpass(noise(n, r), 1900, 0.8);
        float[] c = bandpass(noise(n, r), 260, 0.7);
        float[] o = new float[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double env = t < 0.25 ? t / 0.25 : t < 2.6 ? 1.0 : Math.exp(-(t - 2.6) * 1.1);
            double wob = 1 + 0.12 * Math.sin(2 * Math.PI * 3.1 * t) * Math.min(1, t);
            o[i] = (float) ((a[i] + 0.7 * b[i] + 0.6 * c[i]) * env * wob);
        }
        norm(o, 0.9f);
        return o;
    }

    // ------------------------------------------------------------------ music bed

    /**
     * Original loop in a random key/tempo/progression.
     * @param quiz lighter plucked arpeggios instead of a stadium beat
     */
    static float[] music(int n, long seed, boolean quiz) {
        Random r = new Random(seed);
        float[] o = new float[n];
        double bpm = quiz ? 100 + r.nextInt(16) : 112 + r.nextInt(16);
        double beat = 60.0 / bpm;
        double root = 55.0 * Math.pow(2, r.nextInt(7) / 12.0);   // A1..E2 region
        int[][] progs = {{0, 8, 3, 10}, {0, 5, 8, 7}, {0, 10, 8, 7}, {0, 3, 8, 10}, {0, 8, 5, 7}};
        int[] prog = progs[r.nextInt(progs.length)];
        int[][] chordOf = new int[12][];
        for (int k = 0; k < 12; k++) {   // minor-ish chords: minor on root and 5, major on others
            boolean minor = k == 0 || k == 5 || k == 7 && r.nextBoolean();
            chordOf[k] = new int[]{k, k + (minor ? 3 : 4), k + 7};
        }
        double hatAmt = 0.6 + r.nextDouble() * 0.4;
        Random nz = new Random(seed * 31 + 7);
        double bassLp = 0, padLp = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double bpos = t / beat;
            int beatIdx = (int) bpos;
            double inBeat = (bpos - beatIdx) * beat;          // seconds since beat
            int bar = beatIdx / 4;
            int[] ch = chordOf[prog[bar % prog.length] % 12];
            double cRoot = root * Math.pow(2, ch[0] / 12.0);
            double v = 0;
            if (!quiz) {
                // kick four on the floor
                v += 0.9 * Math.sin(2 * Math.PI * (50 + 90 * Math.exp(-inBeat * 30)) * inBeat) * Math.exp(-inBeat * 9);
                // clap on 2 and 4
                if (beatIdx % 2 == 1) v += 0.35 * (nz.nextDouble() * 2 - 1) * Math.exp(-inBeat * 22);
                // hats on off-beats
                double eighth = (bpos * 2) % 1.0 * beat / 2;
                if (((int) (bpos * 2)) % 2 == 1) v += 0.12 * hatAmt * (nz.nextDouble() * 2 - 1) * Math.exp(-eighth * 60);
                // pulsing bass on 8ths
                double env = Math.exp(-eighth * 7);
                double saw = 2 * ((cRoot * t) % 1.0) - 1;
                bassLp += 0.06 * (saw - bassLp);
                v += 0.45 * bassLp * env;
            } else {
                // plucked arpeggio on 8ths, light shaker
                int step = (int) (bpos * 2);
                double eighth = (bpos * 2 - step) * beat / 2;
                int note = ch[(step % 3)] + 12 + ((step / 3) % 2) * 12;
                double f = root * Math.pow(2, note / 12.0);
                v += 0.32 * (Math.sin(2 * Math.PI * f * t) + 0.3 * Math.sin(4 * Math.PI * f * t)) * Math.exp(-eighth * 10);
                v += 0.06 * (nz.nextDouble() * 2 - 1) * Math.exp(-eighth * 40);
                v += 0.25 * Math.sin(2 * Math.PI * cRoot * t) * (0.6 + 0.4 * Math.exp(-inBeat * 4));
            }
            // soft pad
            double pad = 0;
            for (int k = 0; k < 3; k++) pad += Math.sin(2 * Math.PI * root * 2 * Math.pow(2, ch[k] / 12.0) * t * (1 + 0.0015 * k));
            padLp += 0.02 * (pad - padLp);
            v += 0.12 * padLp;
            o[i] = (float) v;
        }
        norm(o, 1f);
        return o;
    }
}
