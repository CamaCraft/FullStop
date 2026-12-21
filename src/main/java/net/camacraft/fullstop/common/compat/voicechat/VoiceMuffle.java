package net.camacraft.fullstop.common.compat.voicechat;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * The blackout's muffle on the voices a player hears through Simple Voice Chat ({@code voiceChatMuffle}, client
 * config). The client tick ({@code AudioFilterManager}) sets the {@link #target cutoff} it gives game sound; Full Stop's
 * voice plugin hands every voice frame the player is about to hear to {@link #onFrame}, which filters it with that
 * speaker's {@link VoiceLowPass}. What the player says is never touched (Simple Voice Chat's microphone events are not
 * listened to).
 *
 * <p>Cost: with no muffle and no speaker still easing out of one, a frame costs one volatile read and one map size
 * check. While muffled, one filter pass over the frame's 960 samples (a few microseconds) per speaker every 20 ms.
 * Plain Java (no game classes): Simple Voice Chat loads the plugin, and with it this class, on a dedicated server too,
 * where nothing ever calls it.
 */
public final class VoiceMuffle {
    /** More speakers than this at once is a leak, not a crowd: start over. */
    private static final int MAX_SPEAKERS = 256;

    private static volatile float target = 1.0F;
    private static final Map<UUID, VoiceLowPass> SPEAKERS = new ConcurrentHashMap<>();
    private static final LongAdder FILTERED = new LongAdder();
    private static final LongAdder PASSED = new LongAdder();

    private VoiceMuffle() {}

    /** The cutoff voices should be muffled to (1 open, 0 fully muffled); the client tick sets it. */
    public static void setTarget(float cutoff) {
        target = Float.isNaN(cutoff) ? 1.0F : Math.max(0.0F, Math.min(1.0F, cutoff));
    }

    public static float target() {
        return target;
    }

    /** Forgets every speaker (leaving a server). */
    public static void reset() {
        target = 1.0F;
        SPEAKERS.clear();
    }

    /** Frames filtered so far (read by tests). */
    public static long framesFiltered() {
        return FILTERED.sum();
    }

    /** Frames left as they were so far (read by tests). */
    public static long framesPassed() {
        return PASSED.sum();
    }

    /** Speakers being filtered now (read by tests). */
    public static int speakers() {
        return SPEAKERS.size();
    }

    /**
     * One decoded frame of what the player hears from the audio channel {@code channel}, on that channel's thread.
     * Filters it in place while muffled (or while the speaker eases out of a muffle) and returns it; an empty frame
     * (the end of a stream) forgets the speaker.
     */
    public static short[] onFrame(UUID channel, short[] pcm) {
        if (pcm == null || channel == null) return pcm;
        float to = target;
        if (to >= VoiceLowPass.OPEN && SPEAKERS.isEmpty()) {
            PASSED.increment();
            return pcm;
        }
        VoiceLowPass speaker = SPEAKERS.get(channel);
        if (speaker == null) {
            if (to >= VoiceLowPass.OPEN || pcm.length == 0) {
                PASSED.increment();
                return pcm;
            }
            if (SPEAKERS.size() >= MAX_SPEAKERS) SPEAKERS.clear();
            speaker = new VoiceLowPass();
            SPEAKERS.put(channel, speaker);
        }
        if (pcm.length == 0) {
            SPEAKERS.remove(channel);
            return pcm;
        }
        boolean settled = speaker.process(pcm, to, System.nanoTime());
        FILTERED.increment();
        if (settled) SPEAKERS.remove(channel);
        return pcm;
    }
}
