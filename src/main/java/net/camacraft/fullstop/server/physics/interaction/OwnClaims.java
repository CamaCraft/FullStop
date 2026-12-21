package net.camacraft.fullstop.server.physics.interaction;

import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.fullstop.FullStopConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * A claim spares its owner's own impacts (2.0.19, {@code ownClaimImpactsSpared}; Open Parties and Claims only): a block in
 * a claim of the player who answers for an impact (the player's body, what they steer, what they throw:
 * {@link BlockAlterRules#responsiblePlayer}), or of someone in that player's party, is neither broken nor cracked by it.
 * Asked from {@link BlockAlterRules#mayAlter}, the question every change Full Stop's impacts make to a block passes (a
 * body's breaks, cracks and craters, a falling stalactite snapped off by a side hit, a ship's or a contraption's crash,
 * the vegetation a ship sweeps, explosives set off by an impact), so all of them stay out of one's own claim alike. The
 * impact itself is not changed: a body stopped by a wall it could not break takes the whole impact, as against an
 * unbreakable wall.
 *
 * <p>What is "in the claim" is decided a block at a time, by where the block stands: across a claim's edge the blocks
 * outside break as before. A block of a Valkyrien Skies ship stands in the shipyard; it is judged by where the ship is in
 * the world. Impacts that no player answers for (a mob thrown into a wall, a ship nobody pilots, a falling block) are not
 * the claim owner's own and are judged by the claim's protection as before (OpenPAC is asked through the block break
 * event with Full Stop's fake player). Each claim owner switches the rule for their claims with OpenPAC's player config
 * option {@code claims.protection.ownImpacts} ({@code common.compat.opac.OpacOwnClaims}).</p>
 */
public final class OwnClaims {
    private static final boolean OPAC = ModList.get().isLoaded("openpartiesandclaims");

    private OwnClaims() {
    }

    /** Whether the block at {@code pos} (a shipyard position too) is spared an impact {@code player} answers for. */
    public static boolean spares(ServerLevel level, BlockPos pos, @Nullable Player player) {
        if (!OPAC || player == null || player instanceof FakePlayer) return false;
        if (!FullStopConfig.SERVER_SPEC.isLoaded() || !FullStopConfig.SERVER.ownClaimImpactsSpared.get()) return false;
        BlockPos at = pos;
        if (Ships.inShipyard(level, pos)) {
            Vec3 world = Ships.toWorld(level, Vec3.atCenterOf(pos));
            if (Ships.inShipyard(level, world.x, world.y, world.z)) return false; // its ship is not loaded: nowhere to ask
            at = BlockPos.containing(world);
        }
        return net.camacraft.fullstop.common.compat.opac.OpacOwnClaims.spares(level, at, player);
    }
}
