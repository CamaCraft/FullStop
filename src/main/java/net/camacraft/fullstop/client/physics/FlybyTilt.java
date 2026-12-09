package net.camacraft.fullstop.client.physics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Something that flies past the local player very fast tilts the camera a little toward the side it passed on,
 * with vanilla's hurt tilt ({@code GameRenderer.bobHurt}: roll {@code sin(t^4 pi)} over ten ticks about the
 * direction of the source, scaled by the Damage Tilt option). The pass is found on the tick the object's
 * position relative to the player turns from approaching to receding (its closest approach).
 */
@Mod.EventBusSubscriber(modid = FullStop.MODID, value = Dist.CLIENT)
public final class FlybyTilt {
    private FlybyTilt() {
    }

    /** Vanilla's {@code Player.hurtDuration}. */
    private static final float DURATION = 10.0F;
    /** Vanilla's roll at full strength, in degrees. */
    private static final double HURT_DEGREES = 14.0;
    private static final double SEARCH = 48.0;
    private static final long SHIP_KEY = 1L << 40;

    /** Last tick's (relative position . relative velocity) of every object that qualified. */
    private static final Map<Long, Double> PREV_DOT = new HashMap<>();
    private static final Map<Long, Long> LAST_TILT = new HashMap<>();
    private static final Map<Long, Vec3> PREV_SHIP_POS = new HashMap<>();
    private static long ticks;

    private static boolean active;
    private static long startTick;
    /** Degrees, vanilla's hurtDir: where the pass was, relative to where the player looked. */
    private static float dirDegrees;
    /** Share of the hurt tilt (before the Damage Tilt option). */
    private static double amount;

    /** Ends of a pass the maths can be read from: set by {@link #consider}. Test hook. */
    public static volatile int passes;
    /** The roll the last {@link #apply} added, degrees. Test hook. */
    public static volatile double lastRoll;
    /** The direction (degrees, vanilla's hurtDir) of the last roll {@link #apply} added. Test hook. */
    public static volatile double lastDir;

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            PREV_DOT.clear();
            LAST_TILT.clear();
            PREV_SHIP_POS.clear();
            active = false;
            return;
        }
        if (mc.isPaused()) return;
        ticks++;
        FullStopConfig.ClientConfigValues cfg = FullStopConfig.CLIENT;
        if (!cfg.flybyTilt.get() || player.isSpectator() || !player.isAlive()) {
            PREV_DOT.clear();
            return;
        }
        boolean blocked = mc.screen != null;
        if (Ships.available() && Ships.managing(player) != null) { // standing on a ship: relative speeds are ship-local
            PREV_DOT.clear();
            return;
        }

        double minSpeed = cfg.flybyMinSpeed.get();
        Entity root = player.getRootVehicle();
        Vec3 eye = player.getEyePosition();
        Vec3 pv = new Vec3(root.getX() - root.xo, root.getY() - root.yo, root.getZ() - root.zo).scale(20.0);
        Set<Long> seen = new HashSet<>();

        AABB box = new AABB(eye, eye).inflate(SEARCH);
        List<Entity> entities = mc.level.getEntities((Entity) null, box, e -> candidate(e, player, root));
        for (Entity e : entities) {
            Vec3 ev = new Vec3(e.getX() - e.xo, e.getY() - e.yo, e.getZ() - e.zo).scale(20.0);
            AABB bb = e.getBoundingBox();
            consider(e.getId(), bb.getCenter(), ev, bb, pv, eye, blocked, seen, player);
        }
        if (Ships.available()) {
            Set<Long> shipSeen = new HashSet<>();
            for (ShipRef ship : Ships.intersecting(mc.level, box.inflate(32.0))) {
                long id = ship.id();
                shipSeen.add(id);
                Vec3 c = ship.position();
                AABB bb = ship.worldAabb();
                if (c == null || bb == null) continue;
                Vec3 sv = ship.velocity();
                Vec3 before = PREV_SHIP_POS.put(id, c);
                if (sv == null || before == null) {
                    if (before == null) continue;
                    sv = c.subtract(before).scale(20.0);
                }
                consider(SHIP_KEY + id, c, sv, bb, pv, eye, blocked, seen, player);
            }
            PREV_SHIP_POS.keySet().removeIf(k -> !shipSeen.contains(k));
        }
        PREV_DOT.keySet().removeIf(k -> !seen.contains(k));
        if (ticks % 200 == 0) LAST_TILT.values().removeIf(t -> ticks - t > 2400);
    }

    private static boolean candidate(Entity e, LocalPlayer player, Entity root) {
        if (e == player || e.isRemoved() || e instanceof ItemEntity || e instanceof ExperienceOrb) return false;
        if (e.isPassenger() || e.getRootVehicle() == root || e.isSpectator()) return false;
        // blocks and entities of a ship live in the shipyard: their world position is not theirs
        return !(Ships.available() && Ships.inShipyard(e.level(), e.getX(), e.getY(), e.getZ()));
    }

    private static void consider(long key, Vec3 centre, Vec3 velocity, AABB bounds, Vec3 playerVelocity, Vec3 eye,
                                 boolean blocked, Set<Long> seen, LocalPlayer player) {
        FullStopConfig.ClientConfigValues cfg = FullStopConfig.CLIENT;
        Vec3 rel = velocity.subtract(playerVelocity);
        double speed = rel.length();
        if (!(speed >= cfg.flybyMinSpeed.get()) || !Double.isFinite(speed)) return;
        Vec3 r = centre.subtract(eye);
        double dot = r.dot(rel);
        seen.add(key);
        Double prev = PREV_DOT.put(key, dot);
        if (prev == null || !(prev < 0.0 && dot >= 0.0)) return;

        // closest approach now: the miss is the part of the offset across the direction of travel
        Vec3 dir = rel.scale(1.0 / speed);
        Vec3 miss = r.subtract(dir.scale(r.dot(dir)));
        double missLen = miss.length();
        double size = (bounds.getXsize() + bounds.getYsize() + bounds.getZsize()) / 3.0;
        double gap = Math.sqrt(bounds.distanceToSqr(eye)); // from the nearest point of the body, 0 inside
        double edge = Math.min(missLen, gap > 0 ? gap : missLen);
        if (missLen < 0.05 || edge > cfg.flybyMaxMiss.get()) return;
        Long last = LAST_TILT.get(key);
        if (last != null && ticks - last < cfg.flybyCooldownSeconds.get() * 20.0) return;
        if (blocked) return;

        double sizeFactor = Mth.clamp(0.6 + size / 4.0, 0.6, 2.0);
        double speedFactor = Math.sqrt(Mth.clamp(speed / cfg.flybyMinSpeed.get(), 1.0, 4.0));
        double nearFactor = 1.0 - 0.5 * Mth.clamp(edge / cfg.flybyMaxMiss.get(), 0.0, 1.0);
        double a = Math.min(cfg.flybyStrength.get() * sizeFactor * speedFactor * nearFactor, cfg.flybyMaxStrength.get());
        if (a <= 0.0) return;

        // vanilla's hurtDir: the bearing of the source from the player, minus the way the player looks
        startTick = ticks;
        dirDegrees = (float) (Mth.atan2(miss.z, miss.x) * (180.0 / Math.PI) - player.getYRot());
        amount = a;
        active = true;
        LAST_TILT.put(key, ticks);
        passes++;
    }

    /** Called after vanilla's {@code bobHurt}: the same curve and rotation, about the pass instead of a hit. */
    public static void apply(PoseStack poseStack, float partialTicks) {
        if (!active) {
            lastRoll = 0;
            return;
        }
        float f = DURATION - ((ticks - startTick) + partialTicks);
        if (f < 0.0F) {
            active = false;
            lastRoll = 0;
            return;
        }
        double strength = Minecraft.getInstance().options.damageTiltStrength().get();
        f /= DURATION;
        f = Mth.sin(f * f * f * f * (float) Math.PI);
        double roll = -f * HURT_DEGREES * amount * strength;
        lastRoll = roll;
        lastDir = dirDegrees;
        poseStack.mulPose(Axis.YP.rotationDegrees(-dirDegrees));
        poseStack.mulPose(Axis.ZP.rotationDegrees((float) roll));
        poseStack.mulPose(Axis.YP.rotationDegrees(dirDegrees));
    }
}
