package net.camacraft.fullstop.common.compat.voicechat;

/**
 * The blackout's muffle done to one speaker's voice samples: the same filter OpenAL puts on every game sound for Full
 * Stop's muffle (Camafy's {@code AudioEffects.setLowPassCutoff}), at Simple Voice Chat's 48 kHz.
 *
 * <p>OpenAL Soft's EFX low-pass is two things: a gain on the whole signal ({@code AL_LOWPASS_GAIN}) and a second-order
 * high shelf at 5 kHz whose gain at 5 kHz is the treble gain ({@code AL_LOWPASS_GAINHF}, held at -60 dB at the least),
 * slope 1 (the RBJ shelf, OpenAL Soft's {@code BiquadFilter::setParamsFromSlope}). Full Stop's curve sets them from the
 * cutoff c (1 open, 0 fully muffled): gain {@code 0.05 + 0.95c}, treble gain {@code c^3}. With a small treble gain the
 * shelf starts falling far below 5 kHz (its poles sit at 5 kHz times the square root of the treble gain: 160 Hz at the
 * -60 dB floor), so a deep muffle leaves the low hum of a voice and takes the rest.
 *
 * <p>No clicks: the cutoff moves from where the last frame left it to the new one across each frame, the coefficients
 * every {@link #BLOCK} samples and the gain every sample; a speaker taken up mid-stream starts from no muffle with its
 * filter memory primed to the frame's first sample, and is let go only after a whole frame at no muffle (the filter
 * is then exactly transparent and its memory has settled). One instance per speaker, used by one thread (Simple Voice
 * Chat's audio channel thread for that speaker). Plain Java: unit-tested without the game.
 */
public final class VoiceLowPass {
    /** Simple Voice Chat's sample rate. */
    public static final int SAMPLE_RATE = 48_000;
    /** OpenAL Soft's low-pass reference frequency ({@code LOWPASSFREQREF}). */
    public static final double REFERENCE_HZ = 5_000.0;
    /** OpenAL Soft's least shelf gain (-60 dB). */
    public static final double MIN_TREBLE_GAIN = 0.001;
    /** A cutoff at or above this is no muffle. */
    public static final float OPEN = 0.999F;
    /** Samples per coefficient update (2/3 ms at 48 kHz). */
    static final int BLOCK = 32;
    /** A frame further than this after the last one starts a new stream: the filter memory is primed again. */
    private static final long GAP_NANOS = 100_000_000L;

    private static final double COS_W0;
    private static final double ALPHA;

    static {
        double w0 = 2.0 * Math.PI * REFERENCE_HZ / SAMPLE_RATE;
        COS_W0 = Math.cos(w0);
        // alpha = sin(w0) / 2 / Q, and with slope 1 OpenAL's 1/Q is sqrt(2) for every gain
        ALPHA = Math.sin(w0) / 2.0 * Math.sqrt(2.0);
    }

    // direct form I memory
    private double x1, x2, y1, y2;
    private boolean primed;
    /** The cutoff the last sample was filtered at. */
    private float cutoff = 1.0F;
    /** Whole frames filtered at no muffle since the last muffled one. */
    private int openFrames;
    private long lastNanos;
    // the coefficients of the current block, divided by a0
    private double b0, b1, b2, a1, a2;

    /** The gain on the whole signal for a cutoff (Full Stop's curve). */
    public static double gain(float cutoff) {
        return 0.05 + 0.95 * cutoff;
    }

    /** The shelf's gain at 5 kHz for a cutoff (Full Stop's curve, held at OpenAL's floor). */
    public static double trebleGain(float cutoff) {
        double c = cutoff;
        return Math.max(c * c * c, MIN_TREBLE_GAIN);
    }

    /** The cutoff the last frame ended at. */
    public float cutoff() {
        return cutoff;
    }

    /**
     * Filters one frame in place, moving the muffle from where the last frame left it to {@code target} (a cutoff,
     * 1 open). Returns true once the speaker is open and settled, when it can be forgotten and its frames left alone.
     */
    public boolean process(short[] pcm, float target, long nowNanos) {
        int n = pcm.length;
        if (n == 0) return true;
        float to = Float.isNaN(target) ? 1.0F : Math.max(0.0F, Math.min(1.0F, target));
        if (to >= OPEN) to = 1.0F;
        if (!primed || nowNanos - lastNanos > GAP_NANOS) {
            // a new stream (or the first frame): the sound before it was either silence or played unfiltered, so the
            // memory is the steady state of the first sample, which the shelf passes unchanged (its gain at 0 Hz is 1)
            x1 = x2 = y1 = y2 = pcm[0];
            primed = true;
        }
        lastNanos = nowNanos;
        float from = cutoff;
        float step = to - from;
        for (int start = 0; start < n; start += BLOCK) {
            int end = Math.min(n, start + BLOCK);
            setCoefficients(from + step * ((start + end) * 0.5F / n));
            for (int i = start; i < end; i++) {
                double x = pcm[i];
                double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
                x2 = x1;
                x1 = x;
                y2 = y1;
                y1 = y;
                double out = y * gain(from + step * ((i + 1.0F) / n));
                pcm[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(out)));
            }
        }
        cutoff = to;
        openFrames = (from >= 1.0F && to >= 1.0F) ? openFrames + 1 : 0;
        return openFrames >= 1;
    }

    private void setCoefficients(float c) {
        double a = trebleGain(c);
        double s2a = 2.0 * Math.sqrt(a) * ALPHA;
        double nb0 = a * ((a + 1.0) + (a - 1.0) * COS_W0 + s2a);
        double nb1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * COS_W0);
        double nb2 = a * ((a + 1.0) + (a - 1.0) * COS_W0 - s2a);
        double na0 = (a + 1.0) - (a - 1.0) * COS_W0 + s2a;
        double na1 = 2.0 * ((a - 1.0) - (a + 1.0) * COS_W0);
        double na2 = (a + 1.0) - (a - 1.0) * COS_W0 - s2a;
        b0 = nb0 / na0;
        b1 = nb1 / na0;
        b2 = nb2 / na0;
        a1 = na1 / na0;
        a2 = na2 / na0;
    }
}
