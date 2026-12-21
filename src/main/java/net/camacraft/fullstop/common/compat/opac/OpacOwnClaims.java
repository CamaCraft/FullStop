package net.camacraft.fullstop.common.compat.opac;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import xaero.pac.common.claims.player.api.IPlayerChunkClaimAPI;
import xaero.pac.common.server.api.OpenPACServerAPI;
import xaero.pac.common.server.parties.party.api.IServerPartyAPI;
import xaero.pac.common.server.player.config.PlayerConfigOptionCategory;
import xaero.pac.common.server.player.config.PlayerConfigOptionSpec;
import xaero.pac.common.server.player.config.PlayerConfigOptionValueTypes;
import xaero.pac.common.server.player.config.api.v2.IPlayerConfigAPI;
import xaero.pac.common.server.player.config.api.v2.IPlayerConfigOptionSpecAPI;

import java.util.Map;
import java.util.UUID;

/**
 * Open Parties and Claims' side of "a claim spares its owner's own impacts" ({@code OwnClaims}): the player config option
 * that switches it per claim owner, and the question whether a block stands in a claim of the player or of their party.
 * The only class of Full Stop that names OpenPAC's classes; it is loaded only when OpenPAC is installed (the option is
 * added from OpenPAC's own class initialiser by {@code OpacPlayerConfigOptionsMixin}, and {@code OwnClaims} reaches this
 * class only after asking whether the mod is loaded).
 *
 * <p><b>The option</b> {@code claims.protection.ownImpacts} (in OpenPAC's player configs, under Block Protection; on by
 * default). OpenPAC has no API for an addon's own option, so it is built the way OpenPAC builds its own (its option
 * builder, put into the option map before OpenPAC makes the map unmodifiable). From there OpenPAC treats it as one of
 * its own: it is written to the default player config and every player's config file, synced to clients and shown in
 * the claim settings screen, can differ per sub-config, and players may change it only where the server lists it in
 * {@code playerConfigurablePlayerConfigOptions} (otherwise the default player config's value holds for everyone).</p>
 */
public final class OpacOwnClaims {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** The option's id as OpenPAC's config files and lists spell it (without the {@code playerConfig.} prefix). */
    public static final String OPTION_ID = "claims.protection.ownImpacts";

    private static volatile IPlayerConfigOptionSpecAPI<Boolean> option;
    private static boolean warned;

    private OpacOwnClaims() {
    }

    /**
     * Builds the option into OpenPAC's option map (called once, from OpenPAC's {@code PlayerConfigOptions} initialiser,
     * with the map it is about to make unmodifiable). Never throws: a failure leaves the option out and the rule idle.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void addOption(Map<?, ?> options) {
        try {
            option = PlayerConfigOptionSpec.FinalBuilder.begin(PlayerConfigOptionValueTypes.BOOLEAN)
                    .setId("playerConfig." + OPTION_ID)
                    .setDefaultValue(Boolean.TRUE)
                    .setComment("When enabled, Full Stop's impacts by the claim owner and their party members (crashes and landings of"
                            + " their bodies, what they steer, what they throw) break and crack no blocks in the claimed chunks. The"
                            + " impact still hurts them. Impacts by anyone else are judged by the other protection options.")
                    .setCategory(PlayerConfigOptionCategory.BLOCK_PROTECTION)
                    .build((Map) options);
            LOGGER.info("[Full Stop] Open Parties and Claims player config option {} added", OPTION_ID);
        } catch (Throwable t) {
            option = null;
            LOGGER.warn("[Full Stop] could not add the Open Parties and Claims option {}: own claims will not spare impacts", OPTION_ID, t);
        }
    }

    /** Whether the option was added (OpenPAC's options were built with it). */
    public static boolean optionAdded() {
        return option != null;
    }

    /**
     * Whether the block at {@code worldPos} (a world position: a ship's block already taken to where the ship is) stands
     * in a claim owned by {@code player} or by someone in {@code player}'s party, whose config (the claim's sub-config)
     * has the option on. False without the option, outside claims, in server or expired claims and in other players'.
     */
    public static boolean spares(ServerLevel level, BlockPos worldPos, Player player) {
        IPlayerConfigOptionSpecAPI<Boolean> spec = option;
        if (spec == null) return false;
        try {
            OpenPACServerAPI api = OpenPACServerAPI.get(level.getServer());
            ResourceLocation dimension = level.dimension().location();
            IPlayerChunkClaimAPI claim = api.getServerClaimsManager().get(dimension, worldPos.getX() >> 4, worldPos.getZ() >> 4);
            if (claim == null) return false;
            UUID owner = claim.getPlayerId();
            UUID who = player.getUUID();
            if (owner == null) return false;
            if (!owner.equals(who)) {
                IServerPartyAPI party = api.getPartyManager().getPartyByMember(owner);
                if (party == null || party.getMemberInfo(who) == null) return false;
            }
            IPlayerConfigAPI config = api.getChunkProtection().getConfig(claim, dimension);
            if (config == null) return false;
            Boolean on = config.getEffective(spec);
            return on == null || on;
        } catch (RuntimeException e) {
            if (!warned) {
                warned = true;
                LOGGER.warn("[Full Stop] asking Open Parties and Claims about a claim failed; impacts are judged as without it (logged once)", e);
            }
            return false;
        }
    }
}
