package net.camacraft.fullstop.gametest.mixin;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The test server at the game's own pace, 20 ticks a second. On its own it ticks as fast as it can (several hundred times
 * a second with a few tests), while Valkyrien Skies' physics keeps to real time: a ship then gets a fraction of a physics
 * step per tick instead of three, and everything a test waits for in ticks is over before it happened. A tick that took
 * longer is made up for, up to two seconds, as the game does. {@code -PtestTickMillis=0}: as fast as it can.
 */
@Mixin(GameTestServer.class)
public abstract class GameTestPaceMixin {
    @Unique
    private static final long FULLSTOP$TICK = Long.getLong("fullstop.test.tickMillis", 50L) * 1_000_000L;
    @Unique
    private long fullstop$due;

    @Inject(method = "waitUntilNextTick", at = @At("TAIL"))
    private void fullstop$atTheGamesPace(CallbackInfo ci) {
        MinecraftServer server = (MinecraftServer) (Object) this;
        // (not before its first tick: the world's start area is made with this wait, thousands of times over)
        if (FULLSTOP$TICK <= 0L || server.getTickCount() == 0) return;
        long now = System.nanoTime();
        if (fullstop$due == 0L || now - fullstop$due > 2_000_000_000L) fullstop$due = now;
        fullstop$due += FULLSTOP$TICK;
        long due = fullstop$due;
        server.managedBlock(() -> System.nanoTime() - due >= 0L);
    }
}
