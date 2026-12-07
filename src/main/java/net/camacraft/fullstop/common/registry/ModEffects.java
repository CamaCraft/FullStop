package net.camacraft.fullstop.common.registry;

import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.common.effect.AcclimationEffect;
import net.camacraft.fullstop.common.effect.ClarityEffect;
import net.camacraft.fullstop.common.effect.ConcussedEffect;
import net.camacraft.fullstop.common.effect.SprainEffect;
import net.camacraft.fullstop.common.effect.VertigoEffect;
import net.minecraft.world.effect.MobEffect;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModEffects {
    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, FullStop.MODID);

    public static final RegistryObject<MobEffect> SPRAIN =
            MOB_EFFECTS.register("sprain", SprainEffect::new);

    /** A blow to the head (2.0.11): nausea while it lasts, and g-forces felt as under Vertigo ({@code GForceThresholds}). */
    public static final RegistryObject<MobEffect> CONCUSSED =
            MOB_EFFECTS.register("concussed", ConcussedEffect::new);

    public static final RegistryObject<MobEffect> CLARITY =
            MOB_EFFECTS.register("clarity", ClarityEffect::new);

    public static final RegistryObject<MobEffect> VERTIGO =
            MOB_EFFECTS.register("vertigo", VertigoEffect::new);

    public static final RegistryObject<MobEffect> ACCLIMATION =
            MOB_EFFECTS.register("acclimation", AcclimationEffect::new);

    public static void register(IEventBus eventBus) {
        MOB_EFFECTS.register(eventBus);
    }
}
