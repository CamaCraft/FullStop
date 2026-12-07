package net.camacraft.fullstop.common.mixin;

import net.camacraft.fullstop.server.physics.hazard.StonecutterHazard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/**
 * The stonecutter's saw cuts what stands on it (2.0.11, {@link StonecutterHazard}). Vanilla's {@code StonecutterBlock}
 * has no {@code entityInside} of its own (and {@code BlockBehaviour}'s does nothing), so this gives it one: the game
 * calls it for every body whose box overlaps the cutter's cell, each tick the body moves, and the hazard returns at once
 * for a body that isn't on the blade. No other block pays anything.
 */
@Mixin(StonecutterBlock.class)
public abstract class StonecutterSawMixin extends Block {

    private StonecutterSawMixin(Properties properties) {
        super(properties);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        super.entityInside(state, level, pos, entity);
        StonecutterHazard.entityInside(state, level, pos, entity);
    }
}
