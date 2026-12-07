package net.camacraft.fullstop.server.physics.effects;

import net.camacraft.fullstop.common.registry.ModEffects;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

import static net.camacraft.fullstop.FullStopConfig.SERVER;

/**
 * A head-first impact that hurt concusses the body (2.0.11; {@code StatusEffectApplier.applyDamageEffects}, the
 * counterpart of a landing's sprain): the {@link ModEffects#CONCUSSED Concussed} effect for 2 seconds a point of damage
 * (3 seconds at least, a minute at most), at level II from 6 damage and III from 12; nausea at once (the effect keeps it
 * up while it lasts); and Blindness for half a second plus 0.15 s a point, 3 seconds at most. {@code concussionStrength}
 * scales the two durations; {@code concussions} switches it off. Kinetic Protection on the helmet has already taken its
 * share of the damage this is worked out from, so a protected head is concussed less.
 */
public final class Concussions {
    /** Ticks of Concussed per point of damage, and its bounds. */
    public static final double TICKS_PER_DAMAGE = 40.0;
    public static final int MIN_TICKS = 60;
    public static final int MAX_TICKS = 1200;
    /** Blindness at the blow: a base, a share per point, a cap (ticks). */
    public static final double BLIND_BASE_TICKS = 10.0;
    public static final double BLIND_TICKS_PER_DAMAGE = 3.0;
    public static final int BLIND_MAX_TICKS = 60;
    /** Damage from which the concussion is level II and III. */
    public static final double LEVEL_II_DAMAGE = 6.0;
    public static final double LEVEL_III_DAMAGE = 12.0;
    /** Nausea given at the blow (the effect's own tick keeps it up after). */
    private static final int NAUSEA_TICKS = 140;

    private Concussions() {
    }

    /** Whether concussions are on. */
    public static boolean enabled() {
        return SERVER.concussions.get();
    }

    /** Concusses {@code living} for a head-first impact that dealt {@code damage}; nothing when the switch is off. */
    public static void concuss(LivingEntity living, double damage) {
        if (!enabled() || damage <= 0) return;
        double strength = SERVER.concussionStrength.get();
        int duration = durationTicks(damage, strength);
        if (duration <= 0) return;
        int amplifier = amplifier(damage);
        // a longer or stronger concussion replaces a running one; a weaker one leaves it (vanilla's addEffect rule)
        living.addEffect(new MobEffectInstance(ModEffects.CONCUSSED.get(), duration, amplifier, false, false, true));
        living.addEffect(new MobEffectInstance(MobEffects.CONFUSION, NAUSEA_TICKS, 0, true, false));
        int blind = blindnessTicks(damage, strength);
        if (blind > 0) living.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, blind, 0, true, false));
    }

    /** How long a concussion from {@code damage} lasts (ticks), at {@code strength}. */
    public static int durationTicks(double damage, double strength) {
        if (strength <= 0) return 0;
        return Mth.clamp((int) Math.round(damage * TICKS_PER_DAMAGE * strength), MIN_TICKS, MAX_TICKS);
    }

    /** The Concussed level (amplifier, from 0) a blow of {@code damage} gives. */
    public static int amplifier(double damage) {
        return damage >= LEVEL_III_DAMAGE ? 2 : damage >= LEVEL_II_DAMAGE ? 1 : 0;
    }

    /** How long the blow blinds (ticks), at {@code strength}. */
    public static int blindnessTicks(double damage, double strength) {
        if (strength <= 0) return 0;
        return Mth.clamp((int) Math.round((BLIND_BASE_TICKS + damage * BLIND_TICKS_PER_DAMAGE) * strength), 0, BLIND_MAX_TICKS);
    }
}
