package net.camacraft.fullstop.common.physics.math;

import net.camacraft.camafy.compat.gravity.Gravity;
import net.camacraft.camafy.physics.Impacts;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

import static net.camacraft.fullstop.FullStopConfig.SERVER;

public class VelocityMath {

    /** Entity velocity in m/s: the capability's measured value when present, else deltaMovement. */
    public static Vec3 entityVelocity(Entity entity) {
        FullStopCapability cap = FullStopCapability.grabCapability(entity);
        if (cap != null) {
            return cap.getCurrentScaledVelocity();
        }
        // deltaMovement may be in the entity's local frame (Gravity Unbound).
        // a body Pehkui resized moves by its motion scale's share of its deltaMovement
        return net.camacraft.camafy.compat.scale.EntityScale.realVelocity(entity, Gravity.getWorldVelocity(entity, FullStopCapability.currentFrame(entity))).scale(20);
    }

    /** The attacker's velocity as the approach speed counts it (a projectile's scaled by projectileMultiplier), m/s. */
    private static Vec3 attackerVelocity(Entity attacker) {
        return attacker instanceof Projectile projectile
                ? entityVelocity(projectile).subtract(entityVelocity(projectile).scale(SERVER.projectileMultiplier.get()))
                : entityVelocity(attacker);
    }

    /** The attacker's motion seen from the target (m/s, world axes): the side a speed-scaled hit comes from. */
    public static Vec3 relativeVelocity(Entity attacker, Entity target) {
        return attackerVelocity(attacker).subtract(entityVelocity(target));
    }

    public static double calculateApproachVelocity(Entity attacker, Entity target) {
        Vec3 attackerVelocity = attackerVelocity(attacker);
        Vec3 targetVelocity = entityVelocity(target);

        if (attackerVelocity.length() == 0 && targetVelocity.length() == 0) {
            return 0;
        }

        Vec3 attackerPosition = attacker.position();
        Vec3 targetPosition = target.position();

        if (targetVelocity.y() >= attackerVelocity.y() && target.position().y() > attacker.position().y()) {
            attackerPosition = attacker.getEyePosition();
        }
        if (targetVelocity.y() <= attackerVelocity.y() && target.position().y() < attacker.position().y()) {
            targetPosition = target.getEyePosition();
        }

        return Impacts.closingSpeed(attackerPosition, attackerVelocity, targetPosition, targetVelocity);
    }

    public static boolean velocitiesAreSimilar(Vec3 v1, Vec3 v2, double threshold) {
        return v1.distanceTo(v2) < threshold;
    }
}
