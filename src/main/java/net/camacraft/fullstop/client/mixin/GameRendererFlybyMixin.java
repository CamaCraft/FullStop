package net.camacraft.fullstop.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.fullstop.client.physics.FlybyTilt;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the fly-by tilt after vanilla's own hurt tilt (they stack). At every return: vanilla returns early when the
 * player isn't hurt, which a TAIL inject would miss. */
@Mixin(GameRenderer.class)
public abstract class GameRendererFlybyMixin {

    @Inject(method = "bobHurt", at = @At("RETURN"))
    private void fullstop$flybyTilt(PoseStack poseStack, float partialTicks, CallbackInfo ci) {
        FlybyTilt.apply(poseStack, partialTicks);
    }
}
