package net.camacraft.fullstop.common.compat.trials;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.camacraft.fullstop.common.physics.rules.PhysicsClaims;
import net.camacraft.fullstop.server.physics.damage.KineticProtection;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The pack's mace (Trials Chambers, the 1.20.1 backport of the trial chambers: {@code trials:mace}) beside Kinetic
 * Protection. Nothing of Trials Chambers is a build dependency: its mace class and its Density enchantment are found by
 * name.
 *
 * <p><b>The smash.</b> Trials Chambers prices a smash in Forge's {@code CriticalHitEvent}: on a vanilla critical hit by a
 * player holding the mace that has fallen more than a block, it adds {@code 0.1 x (blocks fallen - 1) x (Density + 1)}
 * to the hit's damage multiplier (vanilla's critical 1.5 stays) and sets the attacker's fall distance to 0. So the smash's
 * fall bonus is the weapon's damage times that addition, and Kinetic Protection softens it there, after Trials
 * Chambers has added it: the addition is cut by the victim's share ({@code kineticProtectionMaceSmash} a level, the
 * helmet's, as for any blow from above; see {@link KineticProtection#ofMaceSmash}). The mace's own damage, vanilla's
 * critical and an enchantment's bonus are not touched; armour, Protection and Breach then work on the hit as before.
 *
 * <p><b>Breach.</b> Trials Chambers' Breach works the hit's damage out again in {@code LivingDamageEvent} from the amount
 * its own hurt listener saw (at the normal priority), which threw away every layer Full Stop puts on a hit at the lowest
 * priority (Kinetic Dampening, Reflective). {@link #afterFullStopLayers} hands it Full Stop's amount instead (its
 * public {@code MaceItem.setMaceDamage}, by a method handle).
 *
 * <p><b>The smasher's own fall</b> (2.0.17, {@code maceSmashSparesTheFall}). In vanilla 1.21 a smash that lands takes
 * the smasher's fall: {@code MaceItem.hurtEnemy}, called only when the hit dealt damage, sets the attacker's vertical
 * speed to 0.01 and sends it to its client, and {@code postHurtEnemy} resets its fall distance, so what is left is a
 * fall from where the blow landed (a smash needs a fall of more than 1.5 blocks and no elytra flight; a miss costs the
 * whole fall). Trials Chambers only sets the fall distance to 0, in the critical hit's event, before the hit is known to
 * land, and leaves the speed alone, which saved the smasher from vanilla's fall damage and nothing from Full Stop's,
 * which bills a landing by its speed. So when the smash Trials Chambers priced has dealt its damage (the victim's
 * {@code LivingDamageEvent} of the same attack, not cancelled) and the smasher is not gliding, Full Stop does what
 * vanilla 1.21 does: it stops the smasher's fall (vertical speed 0.01, sent to its client) and measures the rest as a
 * fall from there ({@link FullStopCapability#beginSmashFall}, which also covers the ticks until the client has heard).
 * With Wind Burst the mace's own launch replaces the fall's speed on the client, so nothing is sent; the bounce takes the
 * smasher above the blow, where the forgiveness ends, and the fall from the top of the bounce is billed whole: vanilla
 * 1.21 does the same (its Wind Burst explosion clears the fall protection the smash gave, and the fall distance counts
 * afresh from the top), and so does Trials Chambers under vanilla's fall damage.
 */
@Mod.EventBusSubscriber
public final class TrialsMace {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final boolean LOADED = ModList.get().isLoaded("trials");
    private static final String MACE_CLASS = "net.salju.trialstowers.item.MaceItem";
    private static final ResourceLocation DENSITY = new ResourceLocation("trials", "density");

    @Nullable private static Class<?> maceClass;
    @Nullable private static MethodHandle setMaceDamage;
    @Nullable private static Enchantment density;
    private static boolean lookedUp;

    /** The smash being priced (one attack at a time on the server thread): who, from how high, the multiplier before. */
    @Nullable private static Player smasher;
    private static float smashFall;
    private static float smashMultiplierBefore;

    /** The last smash softened (read by tests): the fall bonus Trials added to the multiplier, and the share taken off. */
    public static volatile float lastSmashBonus;
    public static volatile double lastSmashShare;

    private static final ResourceLocation WIND_BURST = new ResourceLocation("trials", "wind_burst");
    /** The vertical speed vanilla 1.21 leaves a smasher with (blocks a tick, upward). */
    private static final double SMASH_STOP_SPEED = 0.01;
    @Nullable private static Enchantment windBurst;

    /** The smash priced in the attack under way, until its hit is seen to land (or the next attack). */
    @Nullable private static Player landingSmasher;
    @Nullable private static LivingEntity landingVictim;
    private static long landingTick;
    private static boolean landingWindBurst;

    /** How many smashes have spared their smasher's fall since the game started (read by tests). */
    public static volatile int fallsSpared;

    private TrialsMace() {}

    private static void lookUp() {
        if (lookedUp) return;
        lookedUp = true;
        try {
            maceClass = Class.forName(MACE_CLASS, false, TrialsMace.class.getClassLoader());
            setMaceDamage = MethodHandles.publicLookup().findVirtual(maceClass, "setMaceDamage",
                    MethodType.methodType(void.class, float.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOGGER.warn("[Full Stop] Trials Chambers is installed but its mace ({}) wasn't found as expected; Kinetic Protection"
                    + " leaves its smash alone: {}", MACE_CLASS, e.toString());
            maceClass = null;
            setMaceDamage = null;
        }
        density = ForgeRegistries.ENCHANTMENTS.getValue(DENSITY);
        windBurst = ForgeRegistries.ENCHANTMENTS.getValue(WIND_BURST);
    }

    /** Whether {@code stack} is Trials Chambers' mace (false without the mod). */
    public static boolean isMace(ItemStack stack) {
        if (!LOADED || stack.isEmpty()) return false;
        lookUp();
        return maceClass != null && maceClass.isInstance(stack.getItem());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeTheSmash(CriticalHitEvent event) {
        // the server's attack only: in singleplayer the client's own copy of the event runs on another thread, and must
        // not clear what the server's attack has noted
        Player player = event.getEntity();
        if (player.level().isClientSide) return;
        smasher = null;
        landingSmasher = null;
        landingVictim = null;
        if (!LOADED || !FullStopConfig.SERVER_SPEC.isLoaded()) return;
        if (!isMace(player.getMainHandItem())) return;
        // Trials Chambers sets the fall distance to 0 when it adds the smash: note it first
        smasher = player;
        smashFall = player.fallDistance;
        smashMultiplierBefore = event.getDamageModifier();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void softenTheSmash(CriticalHitEvent event) {
        if (event.getEntity().level().isClientSide) return;
        Player player = smasher;
        smasher = null;
        if (player == null || player != event.getEntity()) return;
        if (!event.isVanillaCritical() || smashFall <= 1.0F) return;
        if (!(event.getTarget() instanceof LivingEntity victim)) return;
        float added = event.getDamageModifier() - smashMultiplierBefore;
        if (added <= 0.0F) return;
        int densityLevel = density == null ? 0 : EnchantmentHelper.getItemEnchantmentLevel(density, player.getMainHandItem());
        // what Trials Chambers adds for the fall; anything another mod added beside it is left alone
        float bonus = Math.min(added, 0.1F * (smashFall - 1.0F) * (densityLevel + 1));
        double share = KineticProtection.ofMaceSmash(victim);
        lastSmashBonus = bonus;
        lastSmashShare = share;
        // the smash counts: once this attack's hit lands, the smasher's fall is the blow's (theSmashLanded). Not while
        // gliding: vanilla 1.21 has no smash in elytra flight.
        if (!player.isFallFlying()) {
            landingSmasher = player;
            landingVictim = victim;
            landingTick = player.level().getGameTime();
            landingWindBurst = windBurst != null && EnchantmentHelper.getItemEnchantmentLevel(windBurst, player.getMainHandItem()) > 0;
        }
        if (share <= 0.0) return;
        event.setDamageModifier(event.getDamageModifier() - (float) (bonus * share));
    }

    /**
     * The hit of the attack whose smash was priced above has dealt its damage (it got past invulnerability, a shield and
     * every cancellation): the smasher's fall is spent in the blow, as in vanilla 1.21.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void theSmashLanded(LivingDamageEvent event) {
        Player player = landingSmasher;
        if (player == null || event.getEntity() != landingVictim) return;
        landingSmasher = null;
        landingVictim = null;
        if (player.level().isClientSide || player.level().getGameTime() != landingTick) return;
        // the mace's own blow (a player's attack), not a body collision with the same victim in the same tick
        if (event.getSource().getDirectEntity() != player || !event.getSource().is(DamageTypes.PLAYER_ATTACK)) return;
        if (!FullStopConfig.SERVER_SPEC.isLoaded() || !FullStopConfig.SERVER.maceSmashSparesTheFall.get()) return;
        spareTheFall(player, landingWindBurst);
    }

    private static void spareTheFall(Player player, boolean windBurstLaunch) {
        FullStopCapability cap = FullStopCapability.grabCapability(player);
        if (cap == null) return;
        cap.beginSmashFall(player);
        fallsSpared++;
        // Wind Burst: the mace's own packet replaces a falling smasher's vertical speed with its launch; a stop sent
        // after it would take the launch away. Another mod that owns the smasher's motion keeps it.
        if (windBurstLaunch || PhysicsClaims.handsOff(player, PhysicsAspect.MOTION)) return;
        // deltaMovement is the body's own frame's (Gravity Unbound): y is along its up
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, SMASH_STOP_SPEED, motion.z);
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.connection != null) {
            // a player's motion is its client's: the server's own copy of it across is stale, so none is sent
            serverPlayer.connection.send(new ClientboundSetEntityMotionPacket(player.getId(), new Vec3(0.0, SMASH_STOP_SPEED, 0.0)));
        }
    }

    /**
     * Called at the end of Full Stop's hurt layers with the amount they set: a hit by a player holding the mace hands it
     * to the mace, so that Breach's second reckoning starts from it.
     */
    public static void afterFullStopLayers(LivingHurtEvent event, float amount) {
        if (!LOADED) return;
        Entity direct = event.getSource().getDirectEntity();
        if (!(direct instanceof LivingEntity attacker)) return;
        ItemStack held = attacker.getMainHandItem();
        if (!isMace(held) || setMaceDamage == null) return;
        try {
            setMaceDamage.invoke(held.getItem(), amount);
        } catch (Throwable t) {
            LOGGER.warn("[Full Stop] couldn't hand Trials Chambers' mace its damage after Full Stop's layers: {}", t.toString());
            setMaceDamage = null;
        }
    }
}
