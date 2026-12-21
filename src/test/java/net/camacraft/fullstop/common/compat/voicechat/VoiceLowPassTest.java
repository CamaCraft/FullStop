package net.camacraft.fullstop.common.compat.voicechat;

import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The blackout's low-pass on voice samples ({@link VoiceLowPass}, {@link VoiceMuffle}): the same filter OpenAL gives game
 * sound (its gain at 5 kHz is the treble gain), a 4 kHz tone taken down and a 200 Hz tone kept, and no clicks when
 * the strength changes, a speaker is taken up mid-stream or let go. Frames are Simple Voice Chat's: 960 samples, 48 kHz.
 */
class VoiceLowPassTest {
    private static final int FRAME = 960;
    private static final int RATE = VoiceLowPass.SAMPLE_RATE;
    private static final double AMP = 10_000.0;

    /** A tone of {@code frames} frames, continuous across frames. */
    private static short[][] tone(double hz, int frames) {
        short[][] out = new short[frames][FRAME];
        for (int f = 0; f < frames; f++) {
            for (int i = 0; i < FRAME; i++) {
                int n = f * FRAME + i;
                out[f][i] = (short) Math.round(AMP * Math.sin(2.0 * Math.PI * hz * n / RATE));
            }
        }
        return out;
    }

    private static double rms(short[] s) {
        double sum = 0;
        for (short v : s) sum += (double) v * v;
        return Math.sqrt(sum / s.length);
    }

    /** Output over input amplitude of a steady tone at a held cutoff (frames 4 to 9, after the ramp from open). */
    private static double response(double hz, float cutoff) {
        VoiceLowPass lp = new VoiceLowPass();
        short[][] frames = tone(hz, 10);
        double in = 0, out = 0;
        long t = 0;
        for (int f = 0; f < frames.length; f++) {
            short[] copy = frames[f].clone();
            lp.process(frames[f], cutoff, t);
            t += 20_000_000L;
            if (f >= 4) {
                in += rms(copy);
                out += rms(frames[f]);
            }
        }
        return out / in;
    }

    @Test
    void theShelfMatchesOpenAlsDefinition() {
        // OpenAL Soft's low-pass: the whole signal times the gain, and at 5 kHz the treble gain on top
        for (float c : new float[]{0.8F, 0.5F, 0.3F}) {
            double measured = response(5000.0, c);
            double expected = VoiceLowPass.gain(c) * VoiceLowPass.trebleGain(c);
            System.out.printf(Locale.ROOT, "cutoff %.2f: 5 kHz passes %.4f, OpenAL's gain x treble gain %.4f%n", c, measured, expected);
            assertEquals(expected, measured, expected * 0.05 + 2e-4, "5 kHz response at cutoff " + c);
        }
    }

    @Test
    void aFourKilohertzToneIsTakenDownAndTwoHundredHertzIsKept() {
        for (float c : new float[]{0.6F, 0.4F, 0.3F, 0.2F, 0.1F, 0.02F}) {
            double g = VoiceLowPass.gain(c);
            double low = response(200.0, c);
            double high = response(4000.0, c);
            System.out.printf(Locale.ROOT, "cutoff %.2f (gain %.3f, treble %.5f): 200 Hz %.4f (%.3f of the gain), 4 kHz %.5f (%.4f of the gain), "
                    + "4 kHz %.1f dB under 200 Hz%n", c, g, VoiceLowPass.trebleGain(c), low, low / g, high, high / g, 20 * Math.log10(high / low));
            assertTrue(high < low, "4 kHz must come through weaker than 200 Hz at cutoff " + c);
            if (c >= 0.2F && c <= 0.3F) {
                // a muffle well on its way: the voice's low hum keeps the volume, its treble is gone
                assertTrue(low / g > 0.9, String.format(Locale.ROOT, "200 Hz should keep over 90%% of the gain at cutoff %.2f, kept %.3f", c, low / g));
                assertTrue(high / g < 0.1, String.format(Locale.ROOT, "4 kHz should keep under 10%% of the gain at cutoff %.2f, kept %.4f", c, high / g));
            } else if (c < 0.2F) {
                // out cold: OpenAL's shelf is at its -60 dB floor and reaches down into the hum as well (as for game sound)
                assertTrue(high / low < 0.01, String.format(Locale.ROOT, "4 kHz should be 40 dB under 200 Hz at cutoff %.2f, is %.4f", c, high / low));
            }
        }
        // open: nothing changes at all
        VoiceLowPass lp = new VoiceLowPass();
        short[] frame = tone(4000.0, 1)[0];
        short[] copy = frame.clone();
        lp.process(frame, 1.0F, 0);
        assertTrue(java.util.Arrays.equals(frame, copy), "an open filter changed the samples");
    }

    /** The largest step between neighbouring samples; a click is a step far beyond what the tone itself makes. */
    private static double maxStep(short[][] frames, short[] before) {
        double max = 0;
        int prev = before == null ? frames[0][0] : before[before.length - 1];
        for (short[] f : frames) {
            for (short v : f) {
                max = Math.max(max, Math.abs(v - prev));
                prev = v;
            }
        }
        return max;
    }

    @Test
    void noClicksWhenTheStrengthJumps() {
        double hz = 440.0;
        double toneStep = AMP * 2.0 * Math.sin(Math.PI * hz / RATE); // the largest step of the bare tone
        // the worst case: the target jumps (Full Stop eases it, 7% of the way a tick), in and out, twice
        float[] targets = {1, 1, 0.05F, 0.05F, 0.05F, 0.05F, 1, 1, 1, 0.3F, 0.3F, 0.02F, 0.02F, 0.6F, 1, 1, 1};
        short[][] frames = tone(hz, targets.length);
        UUID speaker = UUID.randomUUID();
        VoiceMuffle.reset();
        double worstBoundary = 0;
        for (int f = 0; f < frames.length; f++) {
            int prev = f == 0 ? frames[0][0] : frames[f - 1][FRAME - 1];
            VoiceMuffle.setTarget(targets[f]);
            VoiceMuffle.onFrame(speaker, frames[f]);
            worstBoundary = Math.max(worstBoundary, Math.abs(frames[f][0] - prev));
        }
        double worst = maxStep(frames, null);
        System.out.printf(Locale.ROOT, "jumping strength: largest step %.1f (worst at a frame boundary %.1f), the bare tone's %.1f%n",
                worst, worstBoundary, toneStep);
        assertTrue(worst <= toneStep * 1.1, String.format(Locale.ROOT, "a step of %.1f where the tone makes %.1f: a click", worst, toneStep));
        assertEquals(0, VoiceMuffle.speakers(), "the speaker was not let go after the muffle lifted");
        VoiceMuffle.reset();
    }

    @Test
    void noClicksAtFullStopsOwnEasing() {
        // the client tick eases the cutoff 7% of the way a tick (50 ms); a frame is 20 ms
        double hz = 1000.0;
        double toneStep = AMP * 2.0 * Math.sin(Math.PI * hz / RATE);
        int count = 200;
        short[][] frames = tone(hz, count);
        UUID speaker = UUID.randomUUID();
        VoiceMuffle.reset();
        float cutoff = 1.0F;
        long filteredBefore = VoiceMuffle.framesFiltered();
        for (int f = 0; f < count; f++) {
            float targetCutoff = (f >= 20 && f < 120) ? 0.02F : 1.0F;
            if (f % 5 < 2) cutoff += (targetCutoff - cutoff) * 0.07F; // two ticks per five frames
            VoiceMuffle.setTarget(cutoff >= 0.999F ? 1.0F : cutoff);
            VoiceMuffle.onFrame(speaker, frames[f]);
        }
        double worst = maxStep(frames, null);
        System.out.printf(Locale.ROOT, "eased strength: largest step %.1f, the bare tone's %.1f, %d frames filtered%n",
                worst, toneStep, VoiceMuffle.framesFiltered() - filteredBefore);
        assertTrue(worst <= toneStep * 1.05, "a click at the eased strength changes");
        VoiceMuffle.reset();
    }

    @Test
    void framesPassUntouchedWhenOpenAndAfterTheRelease() {
        VoiceMuffle.reset();
        UUID speaker = UUID.randomUUID();
        short[][] frames = tone(3000.0, 8);
        short[][] copies = new short[frames.length][];
        for (int f = 0; f < frames.length; f++) copies[f] = frames[f].clone();
        long passed = VoiceMuffle.framesPassed(), filtered = VoiceMuffle.framesFiltered();
        VoiceMuffle.setTarget(1.0F);
        VoiceMuffle.onFrame(speaker, frames[0]);
        assertTrue(java.util.Arrays.equals(frames[0], copies[0]), "an open frame was changed");
        assertEquals(filtered, VoiceMuffle.framesFiltered(), "an open frame was filtered");
        VoiceMuffle.setTarget(0.3F);
        VoiceMuffle.onFrame(speaker, frames[1]);
        VoiceMuffle.onFrame(speaker, frames[2]);
        assertEquals(filtered + 2, VoiceMuffle.framesFiltered());
        assertTrue(rms(frames[2]) < rms(copies[2]) * 0.2, "a 3 kHz frame at cutoff 0.3 wasn't muffled");
        VoiceMuffle.setTarget(1.0F);
        VoiceMuffle.onFrame(speaker, frames[3]); // eases back to open
        VoiceMuffle.onFrame(speaker, frames[4]); // a whole frame open: the speaker is let go after it
        assertEquals(0, VoiceMuffle.speakers());
        VoiceMuffle.onFrame(speaker, frames[5]);
        assertTrue(java.util.Arrays.equals(frames[5], copies[5]), "a frame after the release was changed");
        // the end of a stream (an empty frame) forgets a muffled speaker
        VoiceMuffle.setTarget(0.3F);
        VoiceMuffle.onFrame(speaker, frames[6]);
        assertEquals(1, VoiceMuffle.speakers());
        VoiceMuffle.onFrame(speaker, new short[0]);
        assertEquals(0, VoiceMuffle.speakers());
        assertTrue(VoiceMuffle.framesPassed() > passed);
        VoiceMuffle.reset();
    }
}
