package net.camacraft.fullstop.common.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * A blow to the head (2.0.11): what a hard landing's sprain is to the legs. Given by a head-first impact that hurt (a
 * ceiling flown or bounced into, a launch into a roof: {@code server.physics.effects.Concussions}), for longer and at a
 * higher level the harder the blow. While it lasts the body is dizzy (vanilla's nausea, kept up by this effect's own
 * tick so it never fades early), and every g-force is felt as under Vertigo of the same level
 * ({@code GForceThresholds.netEffectLevel}); the blow itself blinds for a moment (a separate, short Blindness).
 */
public class ConcussedEffect extends MobEffect {

    /** Nausea's wobble only builds while its duration is over 60 ticks: keep it well above that while concussed. */
    private static final int NAUSEA_REFRESH_BELOW = 80;
    private static final int NAUSEA_TICKS = 140;

    public ConcussedEffect() {
        super(MobEffectCategory.HARMFUL, 0x7B5EA7);
    }

    @Override
    public void applyEffectTick(LivingEntity entity, int amplifier) {
        if (entity.level().isClientSide) return;
        MobEffectInstance nausea = entity.getEffect(MobEffects.CONFUSION);
        if (nausea == null || nausea.getDuration() < NAUSEA_REFRESH_BELOW) {
            entity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, NAUSEA_TICKS, 0, true, false));
        }
    }

    @Override
    public boolean isDurationEffectTick(int duration, int amplifier) {
        return duration % 10 == 0;
    }
}
