package com.gathin.tvhome;

/**
 * The navigation sounds, made from numbers (no sound files, nothing copied): plain Java, no Android, so the same
 * sounds can be written to WAV files on a computer to listen to (main).
 *
 *   Pebble   a tiny dry tick, a pebble set down on stone
 *   Soft     a muted, low thump, felt more than heard
 *   Drop     a water droplet: a quick rising "plip"
 *   Felt     a soft piano-like key, the hammer wrapped in felt
 *   Chime    a very small bell, quiet, with a short ring
 *   Air      a breath of air, a soft swish
 *   Marimba  a wooden bar struck gently
 *   Switch   a tactile double click, like a good light switch
 */
public final class NavSynth {
    private NavSynth() {
    }

    public static final int RATE = 44100;
    public static final String[] NAMES = {"Pebble", "Soft", "Drop", "Felt", "Chime", "Air", "Marimba", "Switch"};
    /** Length in ms of each. */
    private static final int[] MS = {22, 45, 34, 90, 200, 48, 80, 24};
    /** Loudest point of each (share of full scale): tones sound louder than clicks at the same peak. */
    private static final double[] PEAK = {0.20, 0.22, 0.12, 0.11, 0.07, 0.10, 0.12, 0.18};

    public static short[] samples(int style) {
        int n = RATE * MS[style] / 1000;
        double[] v = new double[n];
        java.util.Random r = new java.util.Random(11);
        switch (style) {
            case 0: {          // Pebble: a 0.6 ms grain through two stone-like resonances
                double[] a = resonator(3600, 0.972), b = resonator(1150, 0.96);
                double a1 = 0, a2 = 0, b1 = 0, b2 = 0;
                int burst = RATE * 6 / 10000;
                for (int i = 0; i < n; i++) {
                    double x = i < burst ? (r.nextDouble() * 2 - 1) * (1 - i / (double) burst) : 0;
                    double ya = x + a[0] * a1 + a[1] * a2;
                    a2 = a1;
                    a1 = ya;
                    double yb = x + b[0] * b1 + b[1] * b2;
                    b2 = b1;
                    b1 = yb;
                    v[i] = (ya + yb * 0.5) * Math.exp(-i / (double) RATE * 230);
                }
                break;
            }
            case 1: {          // Soft: 170 Hz falling to 110, soft attack
                double ph = 0;
                for (int i = 0; i < n; i++) {
                    double t = i / (double) RATE, f = 110 + 60 * Math.exp(-t * 80);
                    ph += 2 * Math.PI * f / RATE;
                    v[i] = Math.sin(ph) * Math.exp(-t * 85) * Math.min(1, t / 0.002);
                }
                break;
            }
            case 2: {          // Drop: rising 700 to 1700 Hz, rounded
                double ph = 0;
                for (int i = 0; i < n; i++) {
                    double t = i / (double) RATE, f = 700 + 1000 * Math.min(1, t / 0.018);
                    ph += 2 * Math.PI * f / RATE;
                    v[i] = Math.sin(ph) * Math.min(1, t / 0.0015) * Math.exp(-t * 110);
                }
                break;
            }
            case 3: {          // Felt: G4 with slightly stretched partials
                for (int i = 0; i < n; i++) {
                    double t = i / (double) RATE, f = 392;
                    double s = Math.sin(2 * Math.PI * f * t) + 0.30 * Math.sin(2 * Math.PI * f * 2.01 * t) * Math.exp(-t * 30)
                            + 0.12 * Math.sin(2 * Math.PI * f * 3.02 * t) * Math.exp(-t * 60);
                    v[i] = s * Math.min(1, t / 0.004) * Math.exp(-t * 42);
                }
                break;
            }
            case 4: {          // Chime: A6 with bell partials
                for (int i = 0; i < n; i++) {
                    double t = i / (double) RATE, f = 1760;
                    double s = Math.sin(2 * Math.PI * f * t) * Math.exp(-t * 22)
                            + 0.35 * Math.sin(2 * Math.PI * f * 2.76 * t) * Math.exp(-t * 40)
                            + 0.15 * Math.sin(2 * Math.PI * f * 5.40 * t) * Math.exp(-t * 70);
                    double tail = Math.min(1, (n - i) / (RATE * 0.02));           // no click at the end
                    v[i] = s * Math.min(1, t / 0.001) * tail;
                }
                break;
            }
            case 5: {          // Air: noise through a wide band near 2.4 kHz, swelling and fading
                double[] c = resonator(2400, 0.90);
                double y1 = 0, y2 = 0;
                for (int i = 0; i < n; i++) {
                    double t = i / (double) RATE, x = r.nextDouble() * 2 - 1;
                    double y = x + c[0] * y1 + c[1] * y2;
                    y2 = y1;
                    y1 = y;
                    double e = Math.sin(Math.PI * t / (MS[5] / 1000.0));
                    v[i] = y * e * e;
                }
                break;
            }
            case 6: {          // Marimba: C5 with its fourth partial, which fades first
                for (int i = 0; i < n; i++) {
                    double t = i / (double) RATE, f = 523.25;
                    double s = Math.sin(2 * Math.PI * f * t) + 0.25 * Math.sin(2 * Math.PI * f * 3.99 * t) * Math.exp(-t * 140);
                    v[i] = s * Math.min(1, t / 0.001) * Math.exp(-t * 55);
                }
                break;
            }
            default: {         // Switch: two short clicks 7 ms apart, the second softer
                double[] c = resonator(2800, 0.95);
                double y1 = 0, y2 = 0;
                int burst = RATE * 4 / 10000, second = RATE * 7 / 1000;
                for (int i = 0; i < n; i++) {
                    double x = 0;
                    if (i < burst) x = (r.nextDouble() * 2 - 1) * (1 - i / (double) burst);
                    else if (i >= second && i < second + burst) x = 0.55 * (r.nextDouble() * 2 - 1) * (1 - (i - second) / (double) burst);
                    double y = x + c[0] * y1 + c[1] * y2;
                    y2 = y1;
                    y1 = y;
                    v[i] = y;
                }
                for (int i = 0; i < n; i++) v[i] *= Math.exp(-((i < second ? i : i - second) / (double) RATE) * 400);
                break;
            }
        }
        // To each sound's own peak, with a 1 ms fade at the end so it never clicks off.
        double max = 1e-9;
        for (double x : v) max = Math.max(max, Math.abs(x));
        int fade = RATE / 1000;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double g = Math.min(1, (n - 1 - i) / (double) fade);
            out[i] = (short) Math.round(v[i] / max * PEAK[style] * g * Short.MAX_VALUE);
        }
        return out;
    }

    /** A two-pole resonance at `f` Hz, `q` close to 1 for a narrow ring: the feedback terms. */
    private static double[] resonator(double f, double q) {
        return new double[]{2 * q * Math.cos(2 * Math.PI * f / RATE), -q * q};
    }

    /** Writes every sound as a WAV into the folder given (to listen to them on a computer). */
    public static void main(String[] a) throws Exception {
        java.io.File dir = new java.io.File(a.length > 0 ? a[0] : ".");
        dir.mkdirs();
        for (int s = 0; s < NAMES.length; s++) {
            short[] x = samples(s);
            // Each sound three times with a gap, as moving along a row would play it.
            int gap = RATE * 45 / 100;
            short[] seq = new short[gap * 3];
            for (int k = 0; k < 3; k++) System.arraycopy(x, 0, seq, k * gap, Math.min(x.length, gap));
            java.io.File f = new java.io.File(dir, (s + 1) + "-" + NAMES[s] + ".wav");
            try (java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.FileOutputStream(f))) {
                int bytes = seq.length * 2;
                o.writeBytes("RIFF");
                o.writeInt(Integer.reverseBytes(36 + bytes));
                o.writeBytes("WAVEfmt ");
                o.writeInt(Integer.reverseBytes(16));
                o.writeShort(Short.reverseBytes((short) 1));
                o.writeShort(Short.reverseBytes((short) 1));
                o.writeInt(Integer.reverseBytes(RATE));
                o.writeInt(Integer.reverseBytes(RATE * 2));
                o.writeShort(Short.reverseBytes((short) 2));
                o.writeShort(Short.reverseBytes((short) 16));
                o.writeBytes("data");
                o.writeInt(Integer.reverseBytes(bytes));
                for (short v : seq) o.writeShort(Short.reverseBytes(v));
            }
            System.out.println(f);
        }
    }
}
