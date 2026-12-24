package net.camacraft.fullstop.common.physics.rules;

import net.camacraft.camafy.world.Dimensions;
import net.camacraft.fullstop.FullStopConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * How the air thins with height. From {@code highAltitudeStartLevel} (just over the clouds) to {@code highAltitudeTopLevel}
 * (where VS Genesis hands a traveller to space) a full bar of air lasts shorter and shorter: {@code highAltitudeStartSeconds}
 * at the bottom, {@link #TOP_SECONDS} at the top, and between them every step up takes the same share of what is left, as the
 * air of a real sky does. Three minutes at 200, two and a quarter at 320, half a minute at 1000.
 */
public final class ThinAir {
    /** A full bar at the top, as in a vacuum: six of its 300 a tick. */
    public static final double TOP_SECONDS = 2.5;
    /** Breath can be seen up to this share of the way up. */
    private static final double BREATH_SEEN_TO = 0.25;
    private static final double FULL_BAR = 300.0;

    private ThinAir() {
    }

    /** 0 where the air is ordinary, 1 where there is none left; no matter which world it is. */
    public static double thinness(double y) {
        double start = FullStopConfig.SERVER.highAltitudeStartLevel.get();
        if (y <= start) return 0.0;
        double top = FullStopConfig.SERVER.highAltitudeTopLevel.get();
        return top <= start ? 1.0 : Math.min(1.0, (y - start) / (top - start));
    }

    /** How long a full bar of air lasts, seconds, where the air is as thin as that. */
    public static double secondsOfAir(double thinness, double secondsAtStart) {
        double start = Math.max(TOP_SECONDS, secondsAtStart);
        return start * Math.pow(TOP_SECONDS / start, Mth.clamp(thinness, 0.0, 1.0));
    }

    /** Air lost a tick at the usual rate (of a bar of 300), below one near the clouds. */
    public static double lossPerTick(double thinness, double secondsAtStart) {
        return FULL_BAR / (20.0 * secondsOfAir(thinness, secondsAtStart));
    }

    /**
     * How little of a body's breath can be seen at {@code pos}, 0 to 1 (Camafy's {@code Air.thinAirRule}; either side):
     * it fades above the clouds and is gone a quarter of the way up.
     */
    public static double breathLost(Level level, BlockPos pos) {
        if (!FullStopConfig.SERVER_SPEC.isLoaded() || !FullStopConfig.SERVER.enablePressureSimulation.get()
                || FullStopConfig.SERVER.highAltitudeAirLossRate.get() <= 0.0) return 0.0;
        double thin = thinness(pos.getY());
        return thin <= 0.0 || !inThinningWorld(level) ? 0.0 : Math.min(1.0, thin / BREATH_SEEN_TO);
    }

    /** Whether {@code highAltitudeDimensions} names {@code level} (Camafy's {@code Dimensions}: ids, wildcards, types, kinds). */
    public static boolean inThinningWorld(Level level) {
        return Dimensions.matches(level, FullStopConfig.SERVER.highAltitudeDimensions.get());
    }
}
