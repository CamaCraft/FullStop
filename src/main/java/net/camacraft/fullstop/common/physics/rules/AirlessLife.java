package net.camacraft.fullstop.common.physics.rules;

import net.camacraft.fullstop.FullStopConfig;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * What a vacuum does not harm (2.0.21, {@code airlessLifeSpared}): Full Stop's vacuum (no air, the cold) killed
 * everything that breathes by vanilla's measure, the Moon's own creatures and a spell's summoned swords among them.
 * Spared are
 * <ul>
 *   <li>what does not breathe: {@code #fullstop:needs_no_air} (golems, armor stands, summoned weapons and spirits; each
 *   entry of another mod optional), which Full Stop's data also puts into Ad Astra's {@code can_survive_in_space}, so Ad
 *   Astra's own oxygen and temperature rules spare the same things;</li>
 *   <li>what another mod already lists as living there: Ad Astra's {@code lives_without_oxygen} and
 *   {@code can_survive_in_space} for the missing air, its {@code can_survive_extreme_cold} and
 *   {@code can_survive_in_space} for the cold (the star crawler, the lunarians, the martian raptor);</li>
 *   <li>what an airless place spawned itself: a mob that came into the world by the world's own spawning (natural
 *   spawns, the land's generation, structures, spawners, patrols, reinforcements, events) where there was nothing to
 *   breathe is marked ({@link #NATIVE_KEY} in its persistent data) and belongs there for good. A spawn egg, a command, a
 *   breeding, a conversion or a mob brought in from elsewhere is not: a cow carried to the Moon suffocates.</li>
 * </ul>
 * The same list spares a mob the thin air of the overworld's heights ({@code altitudePressureAffectsMobs}). Asked only
 * for a body that stands in a vacuum or in thin air, never for every body every tick.
 */
public final class AirlessLife {
    private AirlessLife() {}

    public static final TagKey<EntityType<?>> NEEDS_NO_AIR = tag("fullstop", "needs_no_air");
    private static final TagKey<EntityType<?>> AD_ASTRA_NO_OXYGEN = tag("ad_astra", "lives_without_oxygen");
    private static final TagKey<EntityType<?>> AD_ASTRA_SPACE = tag("ad_astra", "can_survive_in_space");
    private static final TagKey<EntityType<?>> AD_ASTRA_COLD = tag("ad_astra", "can_survive_extreme_cold");

    /** A mob's persistent data: the world spawned it where there was nothing to breathe. */
    public static final String NATIVE_KEY = "fullstop_airless_native";

    private static TagKey<EntityType<?>> tag(String namespace, String path) {
        return TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(namespace, path));
    }

    /** Whether a vacuum's missing air (and thin air) leaves {@code living} alone. */
    public static boolean needsNoAir(LivingEntity living) {
        if (!FullStopConfig.SERVER.airlessLifeSpared.get()) return false;
        EntityType<?> type = living.getType();
        return type.is(NEEDS_NO_AIR) || type.is(AD_ASTRA_NO_OXYGEN) || type.is(AD_ASTRA_SPACE) || isNative(living);
    }

    /** Whether a vacuum's cold leaves {@code living} alone. */
    public static boolean bearsTheCold(LivingEntity living) {
        if (!FullStopConfig.SERVER.airlessLifeSpared.get()) return false;
        EntityType<?> type = living.getType();
        return type.is(NEEDS_NO_AIR) || type.is(AD_ASTRA_COLD) || type.is(AD_ASTRA_SPACE) || isNative(living);
    }

    /** Whether the world itself spawned {@code living} where there was nothing to breathe. */
    public static boolean isNative(LivingEntity living) {
        return living instanceof Mob && living.getPersistentData().getBoolean(NATIVE_KEY);
    }

    /** Marks the mobs an airless place spawns itself. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (event.isCanceled() || event.isSpawnCancelled()) return;
        if (!worldsOwn(event.getSpawnType())) return;
        Mob mob = event.getEntity();
        net.minecraft.world.level.Level level = mob.level();
        if (level.isClientSide) return;
        // A spawn while the land generates runs on a worker thread: there only the world's own answer is asked (an
        // oxygen distributor's bubble is the server thread's to read, and no base stands in land that is being made).
        net.minecraft.server.MinecraftServer server = level.getServer();
        boolean air = server != null && server.isSameThread()
                ? net.camacraft.camafy.compat.space.Air.breathable(level, net.minecraft.core.BlockPos.containing(event.getX(), event.getY() + mob.getEyeHeight(), event.getZ()))
                : net.camacraft.camafy.compat.space.Air.breathableWorld(level);
        if (air) return;
        mob.getPersistentData().putBoolean(NATIVE_KEY, true);
    }

    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> AD_ASTRA_OXYGEN =
            net.minecraft.resources.ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation("ad_astra", "oxygen"));

    /**
     * A mob the airless place spawned itself is spared by Ad Astra's own rules as well: its oxygen damage, the
     * drowning on dry land that follows it, and the freezing it deals where there is nothing to breathe (Ad Astra knows only its tags; a creature another mod spawns
     * on the Moon is in none of them). The damage type is looked at first: nothing else is read for any other hurt.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        net.minecraft.world.damagesource.DamageSource source = event.getSource();
        boolean oxygen = source.is(AD_ASTRA_OXYGEN);
        boolean drown = !oxygen && source.is(net.minecraft.world.damagesource.DamageTypes.DROWN);
        if (!oxygen && !drown && !source.is(net.minecraft.world.damagesource.DamageTypes.FREEZE)) return;
        LivingEntity living = event.getEntity();
        if (living.level().isClientSide || !(living instanceof Mob) || !FullStopConfig.SERVER.airlessLifeSpared.get()) return;
        if (!isNative(living)) return;
        // Ad Astra leaves a body it found without oxygen at -80 air, and the game's own breathing then deals drowning
        // damage on dry land (measured: a native pig died of it while the oxygen damage itself was turned away). Out of
        // any liquid a native's drowning is that; in water it drowns as anywhere.
        if (drown) {
            if (!living.getEyeInFluidType().isAir()) return;
            living.setAirSupply(living.getMaxAirSupply());
        }
        // the cold and the drowning only where they are the vacuum's (powder snow still freezes a native)
        if (!oxygen && ((!drown && living.isInPowderSnow) || net.camacraft.camafy.compat.space.Air.breathable(living.level(), living.blockPosition()))) return;
        event.setCanceled(true);
    }

    private static boolean worldsOwn(MobSpawnType type) {
        return switch (type) {
            case NATURAL, CHUNK_GENERATION, STRUCTURE, SPAWNER, PATROL, REINFORCEMENT, EVENT, JOCKEY -> true;
            default -> false;
        };
    }
}
