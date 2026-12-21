package net.camacraft.fullstop.common.physics.rules;

import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.minigame.MechanicGates;
import net.camacraft.camafy.minigame.MechanicRules;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * What a match (or any other host of Camafy's {@code MatchPolicies}: a minigame, a safe area) can switch off of Full
 * Stop for the bodies it holds (2.0.21), asked the way Grapple Unbound and WallJump Unbound ask for their moves:
 * <ul>
 *   <li>{@link #PHASING} ({@code fullstop:phasing}, rule {@code block_phasing}): a fast body passes through loose
 *   blocks ({@code #fullstop:phaseable}: snow, sand, gravel, leaves). Off: they stay solid at any speed. The player's own
 *   client decides its collisions, so the refusal is sent to it (Camafy's {@code MechanicGates});</li>
 *   <li>{@link #BLOCK_BREAKING} ({@code fullstop:block_breaking}, rule {@code impact_block_breaking}): impacts break,
 *   crack and crater blocks (the body's landing or crash, what a player steers, throws or shoots). Off: no block is
 *   changed by an impact the body answers for; doors still fly open and bells still ring;</li>
 *   <li>{@link #IMPACT_DAMAGE} ({@code fullstop:impact_damage}, rule {@code impact_damage}): the body's own impacts
 *   hurt it (landings, crashes into walls and ceilings). Off: none of that damage, the landing's included (Full Stop
 *   replaces vanilla's fall damage). What another body does to it is the host's {@code canHarm}.</li>
 * </ul>
 * A game of Spleef switches the first two off: a fall onto the next snow floor ends there. A player is asked about as
 * a player; any other body (a bot's) through {@code MatchPolicies.mayUse(Entity, id)} (Camafy 0.1.161). With no host
 * registered nothing here costs more than one field read.
 */
public final class MatchSwitches {
    private MatchSwitches() {}

    public static final ResourceLocation PHASING = new ResourceLocation("fullstop", "phasing");
    public static final ResourceLocation BLOCK_BREAKING = new ResourceLocation("fullstop", "block_breaking");
    public static final ResourceLocation IMPACT_DAMAGE = new ResourceLocation("fullstop", "impact_damage");

    /** How long a server-side answer about phasing stands for one body (ticks): the question sits in a collision query. */
    private static final int ANSWER_TICKS = 5;

    /** Names the rules for every host and has the server tell clients about {@link #PHASING}. At setup, either side. */
    public static void init() {
        MechanicRules.define("block_phasing", "A fast body passes through loose blocks: snow, sand, gravel, leaves (Full Stop)", PHASING.toString());
        MechanicRules.define("impact_block_breaking", "Full Stop's impacts break, crack and crater blocks", BLOCK_BREAKING.toString());
        MechanicRules.define("impact_damage", "A body's own impacts hurt it: landings, crashes (Full Stop)", IMPACT_DAMAGE.toString());
        MechanicGates.clientDecides(PHASING);
    }

    /**
     * Whether a host refuses {@code living} the pass through loose blocks. On a client: what the server told it, for its
     * own player (other bodies are moved by the server). On the server: the hosts' answer, kept for a few ticks on the
     * body's capability; never asked off the server thread (a collision query from a path finder's thread reads the
     * last answer).
     */
    public static boolean phasingRefused(LivingEntity living, @Nullable FullStopCapability cap) {
        if (living.level().isClientSide) {
            return living instanceof Player player && player.isLocalPlayer() && MechanicGates.refusedHere(PHASING);
        }
        if (!MatchPolicies.any()) return false;
        if (cap == null) return false;
        int now = living.tickCount;
        if (cap.phasingAnswerFresh(now, ANSWER_TICKS)) return cap.phasingRefused();
        MinecraftServer server = living.getServer();
        if (server == null || !server.isSameThread()) return cap.phasingRefused();
        boolean refused = !MatchPolicies.mayUse((Entity) living, PHASING);
        cap.notePhasingAnswer(now, refused);
        return refused;
    }

    /** Whether the impacts {@code body} answers for may change blocks (the server thread). */
    public static boolean breakingAllowed(@Nullable Entity body) {
        return body == null || !MatchPolicies.any() || MatchPolicies.mayUse(body, BLOCK_BREAKING);
    }

    /** Whether {@code body}'s own impacts may hurt it (the server thread). */
    public static boolean damageAllowed(@Nullable Entity body) {
        return body == null || !MatchPolicies.any() || MatchPolicies.mayUse(body, IMPACT_DAMAGE);
    }
}
