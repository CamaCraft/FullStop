package net.camacraft.fullstop.server.events;

import net.camacraft.camafy.physics.PhysicsAspect;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.camacraft.fullstop.common.physics.math.VelocityMath;
import net.camacraft.fullstop.common.physics.rules.PhysicsClaims;
import net.camacraft.fullstop.common.compat.trials.TrialsMace;
import net.camacraft.fullstop.common.registry.ModAttributes;
import net.camacraft.fullstop.common.registry.ModEnchantments;
import net.camacraft.fullstop.common.util.EnchantmentUtils;
import net.camacraft.fullstop.server.physics.damage.FullStopDamageSources;
import net.camacraft.fullstop.server.physics.damage.KineticProtection;
import net.camacraft.fullstop.server.physics.damage.VelocityBonusRules;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

import static net.camacraft.fullstop.FullStopConfig.SERVER;
import static net.camacraft.fullstop.common.capability.FullStopCapability.grabCapability;

/**
 * Scales attack damage by attacker/victim approach velocity and applies FullStop's
 * damage-mitigation layers (Kinetic Dampening attribute, Kinetic Protection and
 * Reflective enchantments).
 *
 * FullStop's own collision damage ({@link FullStopDamageSources.KineticSource})
 * gets the mitigation layers but NOT the approach-velocity scaling — it is already
 * velocity-derived, so re-scaling would double-dip.
 *
 * Kinetic Protection takes its share of FullStop's own kinetic damage and, on an
 * attack, only of the part the approach speed added (by the side the attacker came
 * from), never of the weapon's own damage (2.0.16; before, it took a share of any
 * blow while the wearer itself moved, and none of a charging attacker's speed).
 * A mace smash's fall bonus is softened where the smash is priced, in
 * {@link TrialsMace}.
 */
@Mod.EventBusSubscriber
public class KineticDamageEventHandler {

    /** Kinetic Dampening granted per leather armor piece (fraction of damage removed). */
    private static final double LEATHER_DAMPENING_PER_PIECE = 0.05;

    private static final UUID[] LEATHER_DAMPENING_UUIDS = {
            UUID.fromString("0d6890a5-3ac4-43f5-b273-2ffa4bbc8c1a"), // FEET
            UUID.fromString("70a02f1e-6dd6-4bdf-92a7-1a4c53bcd9b6"), // LEGS
            UUID.fromString("2d4a9a20-52bb-45f5-a3b0-9df01e9f0c4d"), // CHEST
            UUID.fromString("b3a706e3-3a52-4cd8-8f31-5a3312cf62d7"), // HEAD
    };

    /** Leather armor automatically grants a bit of Kinetic Dampening. */
    @SubscribeEvent
    public static void onItemAttributeModifiers(ItemAttributeModifierEvent event) {
        if (!(event.getItemStack().getItem() instanceof ArmorItem armor)) return;
        if (armor.getMaterial() != ArmorMaterials.LEATHER) return;
        if (event.getSlotType() != armor.getEquipmentSlot()) return;

        event.addModifier(ModAttributes.KINETIC_DAMPENING.get(), new AttributeModifier(
                LEATHER_DAMPENING_UUIDS[event.getSlotType().getIndex()],
                "fullstop.leather_dampening",
                LEATHER_DAMPENING_PER_PIECE,
                AttributeModifier.Operation.ADDITION));
    }

    // Lowest priority so other mods have a chance to change the damage prior to this
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingHurt(LivingHurtEvent event) {
        if (event.isCanceled()) return;
        if (event.getEntity().level().isClientSide) return;

        boolean fullstopKinetic = event.getSource() instanceof FullStopDamageSources.KineticSource;
        Entity direct = event.getSource().getDirectEntity();

        if (direct == null && !fullstopKinetic) return;

        // Arrows outside wild mode keep their vanilla damage (no velocity
        // re-scaling) but still pass through the mitigation layers below — the
        // old early return skipped dampening/reflective entirely (Kinetic
        // Protection has no speed part of theirs to soften).
        boolean skipVelocityScaling = direct instanceof AbstractArrow && !SERVER.wildMode.get();

        // Nor is a hit re-scaled when either body's contacts belong to another
        // mod (MKW's hazards and karts, their drivers): its speed is that mod's
        // to price in, and a scripted kart speed would multiply it wildly.
        if (!fullstopKinetic && !skipVelocityScaling
                && (PhysicsClaims.handsOff(event.getEntity(), PhysicsAspect.CONTACT)
                        || PhysicsClaims.handsOff(direct, PhysicsAspect.CONTACT))) {
            skipVelocityScaling = true;
        }

        // Weapons that price their own speed in (spears, maces), other mods' guns, and hits from beyond the attacker's
        // reach keep their own damage (velocityBonusExemptions, VelocityBonusRules).
        if (!fullstopKinetic && !skipVelocityScaling
                && VelocityBonusRules.exempt(event.getSource(), direct, event.getEntity())) {
            skipVelocityScaling = true;
        }

        float ownDamage = event.getAmount();
        float newDamage = (fullstopKinetic || skipVelocityScaling) ? ownDamage : calcNewDamage(event);
        // The part of an attack Full Stop added for the bodies' approach speed: Kinetic Protection's to soften, the
        // weapon's own damage is not.
        float speedPart = fullstopKinetic ? 0.0F : Math.max(0.0F, newDamage - ownDamage);

        // Apply Kinetic Dampening Attribute (leather armor grants it; see above)
        var dampeningAttr = event.getEntity().getAttribute(ModAttributes.KINETIC_DAMPENING.get());
        if (dampeningAttr != null && dampeningAttr.getValue() > 0) {
            float kept = (float) (1.0 - dampeningAttr.getValue());
            newDamage *= kept;
            speedPart *= kept;
        }

        if (fullstopKinetic) {
            newDamage = applyKineticProtection(event.getEntity(), event.getSource(), true, newDamage);
        } else if (speedPart > 0.0F && direct != null) {
            newDamage -= speedPart * (float) KineticProtection.ofAttackSpeed(event.getEntity(), direct);
        }

        // Reflective absorbs hits delivered BY another entity (velocity-transfer
        // collisions and attacks) — plain wall/ground impacts are not reflected.
        if (event.getSource().getEntity() != null && event.getSource().getEntity() != event.getEntity()) {
            newDamage = applyReflective(event.getEntity(), newDamage);
        }

        event.setAmount(newDamage);
        // Trials Chambers' Breach works its damage out again from the amount its own hurt listener saw, which undid every
        // layer above on a mace hit: it starts from Full Stop's amount now.
        TrialsMace.afterFullStopLayers(event, newDamage);
    }

    private static float applyKineticProtection(LivingEntity entity, net.minecraft.world.damagesource.DamageSource source,
                                                boolean fullstopKinetic, float damage) {
        KineticProtection.Worn worn = KineticProtection.worn(entity);
        if (worn.levels() == 0) return damage;

        boolean mostlyDownward;
        boolean mostlyUpward;
        boolean mostlyHorizontal;

        // The body that physically struck (the boat, not the player steering it):
        // the responsible player is only the source's causing entity.
        Entity attacker = source.getDirectEntity() != null ? source.getDirectEntity() : source.getEntity();
        if (source instanceof FullStopDamageSources.ShipSource shipHit) {
            // A ship's hull: the side it came from, not the pilot's own motion.
            mostlyDownward = shipHit.hullBelow();
            mostlyUpward = shipHit.hullAbove();
            mostlyHorizontal = !mostlyDownward && !mostlyUpward;
        } else if (fullstopKinetic && attacker != null && attacker != entity) {
            // Rammed by a mover: the hit direction is the attacker's motion, seen
            // from the victim's frame — something falling ON you strikes your head
            // (helmet), something rising from below strikes your feet (boots).
            FullStopCapability attackerCap = grabCapability(attacker);
            if (attackerCap == null) return damage;
            mostlyDownward = attackerCap.isMostlyUpward();
            mostlyUpward = attackerCap.isMostlyDownward();
            mostlyHorizontal = attackerCap.isMostlyHorizontal();
        } else {
            FullStopCapability cap = grabCapability(entity);
            if (cap == null) return damage;
            mostlyDownward = cap.isMostlyDownward();
            mostlyUpward = cap.isMostlyUpward();
            mostlyHorizontal = cap.isMostlyHorizontal();
        }

        // 4% a level, the levels of every piece summed, the slots by the side (KineticProtection), 80% at the most
        double reduction = KineticProtection.share(worn, mostlyDownward, mostlyUpward, mostlyHorizontal, KineticProtection.PER_LEVEL);
        return damage * (float) (1.0 - reduction);
    }

    /**
     * Reflective's damage absorption. The physical "reflection" (keeping/returning
     * momentum) is owned by BodyCollisions — applying it here too was
     * double-dipping, and pushing projectile "attackers" after impact did nothing.
     */
    private static float applyReflective(LivingEntity entity, float damage) {
        int reflectiveLevel = EnchantmentUtils.totalArmorLevel(entity, ModEnchantments.REFLECTIVE.get());
        if (reflectiveLevel == 0) return damage;

        float absorption = Math.min(reflectiveLevel * 0.05f, 0.5f);
        return damage * (1.0f - absorption);
    }

    public static float calculateNewDamage(float approachVelocity, float originalDamage) {
        if (approachVelocity == 0) {
            return originalDamage;
        }

        float arbitraryVelocity = Math.abs(approachVelocity) / SERVER.velocityIncrement.get().floatValue();
        float multiplier = (float) (Math.pow(arbitraryVelocity, SERVER.exponentiationConstant.get().floatValue()) / 2F);
        float percentageBonus = originalDamage * multiplier;

        if (approachVelocity < 0) {
            float minDamage = originalDamage * SERVER.minDamagePercent.get().floatValue();
            return Math.max(minDamage, originalDamage - percentageBonus);
        }

        float maxDamage = originalDamage * SERVER.maxDamagePercent.get().floatValue();
        return Math.min(maxDamage, originalDamage + percentageBonus);
    }

    public static float calcNewDamage(LivingHurtEvent event) {
        Entity entity = event.getEntity();
        Entity attacker = event.getSource().getDirectEntity();

        float originalDamage = event.getAmount();

        double approachVelocity = VelocityMath.calculateApproachVelocity(attacker, event.getEntity());
        float newDamage = calculateNewDamage((float) approachVelocity, originalDamage);

        // Velocity-boosted melee hits cost extra weapon durability.
        if (attacker instanceof LivingEntity living && originalDamage > 0) {
            int extraWear = Math.round(newDamage / originalDamage) - 1;
            if (extraWear > 0) {
                ItemStack item = living.getItemInHand(InteractionHand.MAIN_HAND);
                if (item.isDamageableItem()) {
                    // hurtAndBreak respects Unbreaking and handles item breaking properly.
                    item.hurtAndBreak(extraWear, living, e -> e.broadcastBreakEvent(EquipmentSlot.MAINHAND));
                }
            }
        }

        // Only bother nearby players with the crit sound when a player is involved
        // AND the velocity bonus is meaningful — any forward-moving swing has a
        // tiny bonus, and dinging on every hit was noise.
        boolean playerInvolved = entity instanceof Player || attacker instanceof Player
                || event.getSource().getEntity() instanceof Player;
        if (newDamage > originalDamage * 1.15f && playerInvolved) {
            entity.level().playSound(null, entity.blockPosition(),
                    SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 0.6F, 0.9F);
        }
        return newDamage;
    }
}
