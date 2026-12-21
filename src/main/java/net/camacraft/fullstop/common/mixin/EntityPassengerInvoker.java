package net.camacraft.fullstop.common.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Whether an entity takes a passenger ({@code Entity.canAddPassenger}, protected; a boat counts its seats, SecurityCraft's
 * sea boat asks who it is): Entity Riding mounts with force, which skips this question, so {@code RideBlacklist} asks it
 * first.
 */
@Mixin(Entity.class)
public interface EntityPassengerInvoker {

    @Invoker("canAddPassenger")
    boolean fullstop$canAddPassenger(Entity passenger);
}
