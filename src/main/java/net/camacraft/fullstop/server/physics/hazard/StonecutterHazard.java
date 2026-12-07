package net.camacraft.fullstop.server.physics.hazard;

import com.mojang.logging.LogUtils;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

import static net.camacraft.fullstop.FullStopConfig.SERVER;

/**
 * The stonecutter's saw cuts what stands on it (2.0.11; the owner's wish: the cutter hurts, slows, sounds like a saw and
 * gives Majrusz's bleeding). Vanilla's stonecutter has no entity hook of its own, so {@code StonecutterSawMixin} gives
 * it an {@code entityInside} that comes here: it runs only for bodies whose box overlaps a stonecutter's cell (the game
 * calls a block's {@code entityInside} for every block a moving body overlaps), and returns at once unless the body
 * stands on the blade.
 *
 * <p>The blade is where the saw is drawn: a strip a pixel thick across the middle of the cutter's top, from pixel 1 to 15
 * along its length (vanilla's model: the saw at z 8 for a cutter facing north or south, at x 8 facing east or west),
 * standing from the top of the 9/16-high base to the top of the block. A body is on it when its feet rest on the base
 * (its box's bottom within a twentieth of a block of the top, and under the block's top) and its box crosses the
 * strip, widened by {@link #BLADE_HALF_WIDTH} each way. The edges of the top are safe.
 *
 * <p>A body on the blade is cut every {@code intervalTicks} (its last cut is kept on its FullStop capability): the
 * stonecutter damage type ({@code fullstop:stonecutter}, "was cut up by a stonecutter"; in {@code #fullstop:impact_speed},
 * so a fall onto the saw names its speed), Slowness, the saw's sound at the block, and the configured effects
 * ({@code <id>:<amplifier>:<ticks>}; an effect whose mod is missing is skipped, logged once). Creative and spectator
 * players, armor stands and bodies that can't be hurt are never cut; mobs only with {@code hurtsMobs}. Everything is in
 * the server config's {@code Hazards.stonecutter} section; {@code enabled} switches it off.
 *
 * <p>The effects are given without particles (2.0.12, {@code effectParticles} off by default): no swirls round the body,
 * the icon still shows. Majrusz's bleeding throws blood drops of its own from every bleeding body; those stay.
 */
public final class StonecutterHazard {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final ResourceKey<DamageType> STONECUTTER =
            ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(FullStop.MODID, "stonecutter"));

    /** The height of the cutter's base: its top, where a body stands. */
    public static final double TOP = 9.0 / 16.0;
    /** How far (blocks) from the saw's plane a body's box still meets the blade. */
    public static final double BLADE_HALF_WIDTH = 1.0 / 16.0;
    /** The saw's ends: a pixel in from each side of the block. */
    public static final double BLADE_END = 1.0 / 16.0;
    /** How far under the base's top a body's feet may read and still count as standing on it (a step's rounding). */
    private static final double FEET_SLACK = 0.05;

    /** One effect of the configured list, resolved. */
    public record Given(MobEffect effect, int amplifier, int ticks) {
    }

    private static List<? extends String> parsedFrom;
    private static List<Given> parsed = List.of();
    private static String soundId;
    @Nullable
    private static SoundEvent sound;

    private StonecutterHazard() {
    }

    /** The stonecutter's {@code entityInside} (from {@code StonecutterSawMixin}). */
    public static void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (level.isClientSide || !(level instanceof ServerLevel serverLevel)) return;
        if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand) return;
        if (!FullStopConfig.SERVER_SPEC.isLoaded() || !SERVER.stonecutterHazard.get()) return;
        if (!living.isAlive() || living.isInvulnerable()) return;
        if (entity instanceof Player player) {
            if (player.isCreative() || player.isSpectator()) return;
        } else if (!SERVER.stonecutterHurtsMobs.get()) {
            return;
        }
        if (!onBlade(state, pos, entity.getBoundingBox())) return;

        long now = level.getGameTime();
        FullStopCapability cap = FullStopCapability.grabCapability(entity);
        if (cap != null) {
            long last = cap.lastStonecutterCut();
            // (never cut is Long.MIN_VALUE: a plain difference from it overflows)
            if (last != Long.MIN_VALUE && now - last < SERVER.stonecutterIntervalTicks.get()) return;
            cap.noteStonecutterCut(now);
        } else if (living.invulnerableTime > 10) {
            return;
        }
        cut(serverLevel, pos, living);
    }

    /**
     * Whether a body with the box {@code box} stands on the blade of the stonecutter {@code state} at {@code pos}: its
     * feet on the base's top, under the block's top, and its box across the saw's strip.
     */
    public static boolean onBlade(BlockState state, BlockPos pos, AABB box) {
        double top = pos.getY() + TOP;
        if (box.minY < top - FEET_SLACK || box.minY >= pos.getY() + 1.0) return false;
        Direction facing = state.hasProperty(StonecutterBlock.FACING) ? state.getValue(StonecutterBlock.FACING) : Direction.NORTH;
        if (facing.getAxis() == Direction.Axis.Z) {
            // facing north or south: the saw runs along x, in the plane z = 0.5
            double plane = pos.getZ() + 0.5;
            return box.minZ <= plane + BLADE_HALF_WIDTH && box.maxZ >= plane - BLADE_HALF_WIDTH
                    && box.maxX >= pos.getX() + BLADE_END && box.minX <= pos.getX() + 1.0 - BLADE_END;
        }
        double plane = pos.getX() + 0.5;
        return box.minX <= plane + BLADE_HALF_WIDTH && box.maxX >= plane - BLADE_HALF_WIDTH
                && box.maxZ >= pos.getZ() + BLADE_END && box.minZ <= pos.getZ() + 1.0 - BLADE_END;
    }

    /** One cut of {@code living} by the saw at {@code pos}: the damage, and when it landed, the slow, the sound and the effects. */
    private static void cut(ServerLevel level, BlockPos pos, LivingEntity living) {
        double amount = SERVER.stonecutterDamage.get();
        if (amount > 0 && !living.hurt(source(living), (float) amount)) return;

        int slowTicks = SERVER.stonecutterSlownessTicks.get();
        if (slowTicks > 0) {
            living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, slowTicks,
                    SERVER.stonecutterSlownessAmplifier.get(), false, false, true));
        }
        SoundEvent saw = sound();
        if (saw != null) {
            float volume = SERVER.stonecutterSoundVolume.get().floatValue();
            if (volume > 0) level.playSound(null, pos, saw, SoundSource.BLOCKS, volume, 0.9f + level.random.nextFloat() * 0.2f);
        }
        boolean particles = SERVER.stonecutterEffectParticles.get();
        for (Given given : effects()) {
            living.addEffect(new MobEffectInstance(given.effect(), given.ticks(), given.amplifier(), false, particles, true));
        }
    }

    /** The saw's damage source: {@code fullstop:stonecutter}, with vanilla's death message for it. */
    public static DamageSource source(LivingEntity victim) {
        Holder<DamageType> type = victim.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(STONECUTTER);
        return new DamageSource(type);
    }

    /** The configured sound, resolved once per setting; null for none or an unknown id. */
    @Nullable
    public static SoundEvent sound() {
        String id = SERVER.stonecutterSound.get();
        if (!id.equals(soundId)) {
            ResourceLocation key = id.isBlank() ? null : ResourceLocation.tryParse(id.trim());
            SoundEvent found = key == null ? null : ForgeRegistries.SOUND_EVENTS.getValue(key);
            if (found == null && key != null) LOGGER.warn("[FullStop] the stonecutter's sound {} is no sound event: silent", id);
            sound = found;
            soundId = id;
        }
        return sound;
    }

    /** The configured effects, parsed and resolved once per list ({@code <id>:<amplifier>:<ticks>}; the missing skipped). */
    public static List<Given> effects() {
        List<? extends String> list = SERVER.stonecutterEffects.get();
        if (list == parsedFrom) return parsed;
        List<Given> out = new ArrayList<>(list.size());
        for (String entry : list) {
            Given given = parse(entry);
            if (given != null) out.add(given);
        }
        parsed = List.copyOf(out);
        parsedFrom = list;
        return parsed;
    }

    /** One entry of the list, or null when it is malformed or names an effect that isn't registered. */
    @Nullable
    static Given parse(String entry) {
        String[] parts = entry.trim().split(":");
        if (parts.length < 3) {
            LOGGER.warn("[FullStop] the stonecutter effect \"{}\" is not <effect id>:<amplifier>:<ticks>: skipped", entry);
            return null;
        }
        String id = String.join(":", java.util.Arrays.copyOf(parts, parts.length - 2));
        ResourceLocation key = ResourceLocation.tryParse(id);
        MobEffect effect = key == null ? null : ForgeRegistries.MOB_EFFECTS.getValue(key);
        if (effect == null) {
            LOGGER.info("[FullStop] the stonecutter effect {} is not registered (its mod is not installed): skipped", id);
            return null;
        }
        try {
            int amplifier = Math.max(0, Integer.parseInt(parts[parts.length - 2].trim()));
            int ticks = Integer.parseInt(parts[parts.length - 1].trim());
            if (ticks <= 0) return null;
            return new Given(effect, amplifier, ticks);
        } catch (NumberFormatException e) {
            LOGGER.warn("[FullStop] the stonecutter effect \"{}\" has no readable amplifier or ticks: skipped", entry);
            return null;
        }
    }

    /** Forgets the parsed list and sound (a test that changes the setting). */
    public static void reset() {
        parsedFrom = null;
        parsed = List.of();
        soundId = null;
        sound = null;
    }
}
