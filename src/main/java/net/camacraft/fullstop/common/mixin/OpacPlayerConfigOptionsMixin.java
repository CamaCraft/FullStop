package net.camacraft.fullstop.common.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Map;

/**
 * Adds Full Stop's player config option {@code claims.protection.ownImpacts} to Open Parties and Claims' options: OpenPAC's
 * {@code PlayerConfigOptions} builds every option into a map in its class initialiser and then makes the map
 * unmodifiable; the option is built into the same map just before (by {@code common.compat.opac.OpacOwnClaims}, which this
 * mixin only names by its static call, so nothing of OpenPAC is touched without it). {@code @Pseudo} and not required:
 * idle without OpenPAC, and a later OpenPAC that builds its options otherwise leaves the option out (the rule is then
 * off, nothing else changes).
 */
@Pseudo
@Mixin(targets = "xaero.pac.common.server.player.config.api.v2.PlayerConfigOptions", remap = false)
public abstract class OpacPlayerConfigOptionsMixin {
    @ModifyArg(method = "<clinit>", remap = false, require = 0,
            at = @At(value = "INVOKE", remap = false,
                    target = "Ljava/util/Collections;unmodifiableMap(Ljava/util/Map;)Ljava/util/Map;"))
    private static Map<?, ?> fullstop$addOwnImpactsOption(Map<?, ?> options) {
        net.camacraft.fullstop.common.compat.opac.OpacOwnClaims.addOption(options);
        return options;
    }
}
