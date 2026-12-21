package net.camacraft.fullstop.server.physics.damage;

import net.camacraft.camafy.compat.gravity.GravityFrame;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.camacraft.fullstop.common.physics.math.VelocityMath;
import net.camacraft.fullstop.common.registry.ModEnchantments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;

/**
 * The Kinetic Protection enchantment's share of a hit. The levels of every enchanted piece add up, and which pieces must
 * carry it goes by the side the hit comes from: the boots for a hit from below (a landing, something rising into the
 * wearer), the helmet for a hit from above (a ceiling, something falling onto the wearer), all four for a hit from the
 * side. {@link #PER_LEVEL} a level, {@link #CAP} at the most.
 *
 * <p>What it takes its share of: Full Stop's own kinetic damage (all of it), the part of an attack that Full Stop adds
 * for the attacker's speed (never the weapon's own damage; {@code kineticProtectionAttackSpeed}), and the fall bonus of
 * a mace smash ({@code kineticProtectionMaceSmash} a level, the helmet).
 */
public final class KineticProtection {
    /** The share a level takes of a kinetic hit. */
    public static final double PER_LEVEL = 0.04;
    /** The most it takes of any hit. */
    public static final double CAP = 0.8;

    private KineticProtection() {}

    /** The enchanted armour a body wears: the summed level and which slots carry it. */
    public record Worn(int levels, boolean helmet, boolean chest, boolean legs, boolean boots) {
        static final Worn NONE = new Worn(0, false, false, false, false);

        boolean fullSet() {
            return helmet && chest && legs && boots;
        }
    }

    public static Worn worn(LivingEntity entity) {
        int levels = 0;
        boolean helmet = false, chest = false, legs = false, boots = false;
        for (ItemStack stack : entity.getArmorSlots()) {
            if (stack.isEmpty()) continue;
            int level = EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.KINETIC_PROTECTION.get(), stack);
            if (level <= 0) continue;
            levels += level;
            if (stack.getItem() instanceof ArmorItem armor) {
                switch (armor.getEquipmentSlot()) {
                    case HEAD -> helmet = true;
                    case CHEST -> chest = true;
                    case LEGS -> legs = true;
                    case FEET -> boots = true;
                    default -> {
                    }
                }
            }
        }
        return levels == 0 ? Worn.NONE : new Worn(levels, helmet, chest, legs, boots);
    }

    /**
     * The share taken of a hit from these sides, at {@code perLevel} a level: {@code fromBelow} counts with the boots,
     * {@code fromAbove} with the helmet, {@code fromSide} with a full set (a hit can be none of them: no share).
     */
    public static double share(Worn worn, boolean fromBelow, boolean fromAbove, boolean fromSide, double perLevel) {
        if (worn.levels() == 0) return 0.0;
        double share = 0.0;
        if (worn.boots() && fromBelow) share += worn.levels() * perLevel;
        if (worn.helmet() && fromAbove) share += worn.levels() * perLevel;
        if (worn.fullSet() && fromSide) share += worn.levels() * perLevel;
        return Math.min(share, CAP);
    }

    /**
     * The share taken of the speed part of an attack: the side is the attacker's motion relative to the victim, in the
     * victim's gravity frame (an attacker dropping onto the victim strikes the helmet, one rising strikes the boots).
     */
    public static double ofAttackSpeed(LivingEntity victim, Entity attacker) {
        if (!FullStopConfig.SERVER.kineticProtectionAttackSpeed.get()) return 0.0;
        Worn worn = worn(victim);
        if (worn.levels() == 0) return 0.0;
        Vec3 relative = VelocityMath.relativeVelocity(attacker, victim);
        GravityFrame frame = FullStopCapability.currentFrame(victim);
        double vertical = frame.vertical(relative);
        double horizontal = frame.horizontalDistance(relative);
        boolean fromAbove = -vertical > horizontal;
        boolean fromBelow = vertical > horizontal;
        boolean fromSide = horizontal > Math.abs(vertical);
        return share(worn, fromBelow, fromAbove, fromSide, PER_LEVEL);
    }

    /** The share taken of a mace smash's fall bonus: a blow from above, so the helmet must carry the enchantment. */
    public static double ofMaceSmash(LivingEntity victim) {
        double perLevel = FullStopConfig.SERVER.kineticProtectionMaceSmash.get();
        if (perLevel <= 0.0) return 0.0;
        return share(worn(victim), false, true, false, perLevel);
    }
}
