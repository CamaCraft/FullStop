package net.camacraft.fullstop.client.physics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.camacraft.camafy.compat.vs.ShipEntities;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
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
 * <p>
 * A pass is judged by how the object flies, never by how far its place changed: a pet teleporting to its owner, an
 * enderman's or a chorus fruit's teleport, {@code /tp}, and the player's own teleport move a body without flying it,
 * and the client glides the body to its new place over a few ticks (a mob in three, a minecart in five, a boat in
 * ten), which looked like a flight at hundreds of blocks per second. A tick's change of place counts as flown when
 * <ul>
 *   <li>the object's own velocity accounts for it (the change lies along that velocity and is no longer than it, or,
 *       for a client copy that stood still because the client does not tick what is out of view, no longer than the
 *       ticks it stood); the pass is then judged by that velocity. A mob's velocity is always known to the client (the
 *       server sends it), so for a mob nothing else counts; or</li>
 *   <li>for anything else (a vehicle another player steers, another player, a body a mod moves), the object has not sped up
 *       all at once for {@link #CALM_TICKS} ticks, longer than any of those glides (a glide starts with a step far
 *       longer than the ones before it).</li>
 * </ul>
 * The first tick an object is seen (spawned, or come into tracking range) is never a flight.
 * <p>
 * <b>Aboard a ship</b> nothing of that ship flies past: not the ship itself (its middle, drawn a step of its own ahead of
 * or behind the player's, turned from ahead to behind and back every few ticks at speed), not what stands on it, not a
 * part that moves with it (a rotor on its bearing, a ship welded to it). Nor does anything the ship carries the player
 * past: a parked ship, a mob on the ground, a rotor's own base, which a spinning deck passes on every turn. Only what
 * flies fast itself, by its own speed over the ground, can still tilt the view there.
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

    /** Ticks a body without a velocity of its own must have gone without a sudden speed-up before its pass counts:
     * longer than the client's longest glide to a teleport's new place (a boat's ten steps; a mob's three, a
     * minecart's five). */
    static final int CALM_TICKS = 11;
    /** A step longer than the longest of the last few by this share, plus {@link #RISE} blocks (20 blocks a second
     * gained in one tick), is a sudden speed-up. A late update's catch-up stays under it. */
    private static final double RISE_SHARE = 1.25;
    private static final double RISE = 1.0;
    /** How fast the remembered longest step fades, per tick. */
    private static final double PEAK_FADE = 0.8;
    /** Ticks a client copy may stand still while its velocity says it flies: the server puts an untracked copy where
     * it is at its next update, every 20 ticks for an arrow. Past this the velocity is old news (an arrow that stuck). */
    private static final int STALE_TICKS = 20;
    /** How far past its velocity a step may reach (lerps, drag), as a share, plus blocks. */
    private static final double REACH_SHARE = 1.5;
    private static final double REACH_SLACK = 0.5;
    /** The least cosine between a step and the velocity it is flown with. */
    private static final double ALONG = 0.7;
    /** The player's own step may differ this much, blocks, from what their velocity accounts for (friction). */
    private static final double OWN_SLACK = 1.0;
    /** Ticks after leaving a ship in which it is still the player's own. */
    private static final int ABOARD_TICKS = 20;
    /** Another ship that differs by less than this (m/s) from the player's ship's motion at its middle is part of it. */
    private static final double SAME_MACHINE = 3.0;

    /** What was seen of one object: where it was last tick and how it has been moving. */
    private static final class Track {
        @Nullable
        Vec3 pos;
        /** The longest recent step, blocks, fading by {@link #PEAK_FADE} a tick. */
        double peak;
        /** Ticks since the last sudden speed-up (or the first sighting). */
        int calm;
        /** Ticks in a row it has not moved. */
        int still;
        /** The ticks it stood still before this tick's step. */
        int waited;
        /** Last tick's (relative position . relative velocity); NaN when last tick was no flight past the player. */
        double dot = Double.NaN;

        /** {@link #advance(Vec3, Vec3)} for what no ship carries. */
        @Nullable
        Vec3 advance(Vec3 at) {
            return advance(at, Vec3.ZERO);
        }

        /**
         * Moves the track to {@code at}; answers this tick's change of place, or null on the first sighting.
         *
         * @param carried how much of the change a ship did, taken out of it
         */
        @Nullable
        Vec3 advance(Vec3 at, Vec3 carried) {
            Vec3 before = pos;
            pos = at;
            if (before == null) {
                peak = 0.0;
                calm = 0;
                still = 0;
                waited = 0;
                return null;
            }
            Vec3 d = at.subtract(before).subtract(carried);
            double len = d.length();
            calm = len > peak * RISE_SHARE + RISE ? 0 : calm + 1;
            peak = Math.max(len, peak * PEAK_FADE);
            waited = still;
            still = d.lengthSqr() < 1.0E-12 ? still + 1 : 0;
            return d;
        }

        void reset() {
            pos = null;
            peak = 0.0;
            calm = 0;
            still = 0;
            waited = 0;
            dot = Double.NaN;
        }
    }

    private static final Map<Long, Track> TRACKS = new HashMap<>();
    private static final Track ROOT = new Track();
    @Nullable
    private static Entity rootEntity;
    @Nullable
    private static ClientLevel trackedLevel;
    private static final Map<Long, Long> LAST_TILT = new HashMap<>();
    private static long ticks;

    private static boolean active;
    private static long startTick;
    /** Degrees, vanilla's hurtDir: where the pass was, relative to where the player looked. */
    private static float dirDegrees;
    /** Share of the hurt tilt (before the Damage Tilt option). */
    private static double amount;

    /** Ends of a pass the maths can be read from: set by {@link #consider}. Test hook. */
    public static volatile int passes;
    /** Ticks on which an object's place changed fast enough for a pass but was not flown (a teleport). Test hook. */
    public static volatile int unflown;
    /** Ticks on which the player's own place changed without flying (their teleport), so no pass could end. Test hook. */
    public static volatile int ownJumps;
    /** The roll the last {@link #apply} added, degrees. Test hook. */
    public static volatile double lastRoll;
    /** The direction (degrees, vanilla's hurtDir) of the last roll {@link #apply} added. Test hook. */
    public static volatile double lastDir;

    private static void forget() {
        TRACKS.clear();
        ROOT.reset();
        rootEntity = null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            forget();
            trackedLevel = null;
            LAST_TILT.clear();
            active = false;
            return;
        }
        if (mc.isPaused()) return;
        ticks++;
        if (mc.level != trackedLevel) {
            forget();
            trackedLevel = mc.level;
        }
        FullStopConfig.ClientConfigValues cfg = FullStopConfig.CLIENT;
        if (!cfg.flybyTilt.get() || player.isSpectator() || !player.isAlive()) {
            forget();
            return;
        }
        boolean blocked = mc.screen != null;
        boolean ships = Ships.available();
        if (ships && Ships.managing(player) != null) { // on a ship's seat, among its blocks: no place in the world to judge by
            forget();
            return;
        }

        // the player's own motion: a teleport of theirs (or of what they ride) moves every relative position at once
        Entity root = player.getRootVehicle();
        if (root != rootEntity) {
            ROOT.reset();
            rootEntity = root;
        }
        ShipRef own = ships ? ShipEntities.aboard(player, ABOARD_TICKS) : null;
        Vec3 carry = own != null && ShipEntities.isCarried(player) ? ShipEntities.carryPerTick(player) : null;
        Vec3 rootStep = ROOT.advance(root.position(), carry == null ? Vec3.ZERO : carry);
        boolean ownJump = flight(ROOT, rootStep, root.getDeltaMovement(), false) == null;
        Vec3 pv = ownJump || rootStep == null ? Vec3.ZERO : rootStep.scale(20.0);
        if (carry != null && !ownJump) {
            Vec3 deck = own.velocityAt(root.position());
            pv = pv.add(deck == null ? carry.scale(20.0) : deck);
        }
        if (ownJump) ownJumps++;

        Vec3 eye = player.getEyePosition();
        Set<Long> seen = new HashSet<>();

        AABB box = new AABB(eye, eye).inflate(SEARCH);
        List<Entity> entities = mc.level.getEntities((Entity) null, box, e -> candidate(e, player, root));
        for (Entity e : entities) {
            if (own != null && ShipEntities.isAboard(e, own, ABOARD_TICKS)) continue; // it rides along
            long key = e.getId();
            seen.add(key);
            Track t = TRACKS.computeIfAbsent(key, k -> new Track());
            AABB bb = e.getBoundingBox();
            Vec3 centre = bb.getCenter();
            Vec3 d = t.advance(centre);
            consider(key, t, d, flight(t, d, e.getDeltaMovement(), velocityKnown(e)), centre, bb, pv, eye, own != null, blocked, player);
        }
        if (ships) {
            for (ShipRef ship : Ships.intersecting(mc.level, box.inflate(32.0))) {
                if (own != null && (ship.id() == own.id() || movesWith(own, ship))) continue;
                Vec3 c = ship.position();
                AABB bb = ship.worldAabb();
                if (c == null || bb == null) continue;
                long key = SHIP_KEY + ship.id();
                seen.add(key);
                Track t = TRACKS.computeIfAbsent(key, k -> new Track());
                Vec3 d = t.advance(c);
                Vec3 sv = ship.velocity();
                consider(key, t, d, flight(t, d, sv == null ? null : sv.scale(1.0 / 20.0), false), c, bb, pv, eye, own != null, blocked, player);
            }
        }
        TRACKS.keySet().removeIf(k -> !seen.contains(k));
        if (ownJump) {
            for (Track t : TRACKS.values()) t.dot = Double.NaN;
        }
        if (ticks % 200 == 0) LAST_TILT.values().removeIf(t -> ticks - t > 2400);
    }

    /**
     * The velocity, blocks a tick, that this tick's change of place {@code d} was flown with, or null when it was no
     * flight: the first sighting, a teleport, the client's glide to a teleport's new place.
     *
     * @param own the object's own velocity, blocks a tick, as the client knows it (null when it has none)
     * @param ownOnly whether {@code own} is all there is to go by (a mob: its velocity comes from the server)
     */
    @Nullable
    private static Vec3 flight(Track t, @Nullable Vec3 d, @Nullable Vec3 own, boolean ownOnly) {
        if (d == null) return null;
        if (own != null && own.lengthSqr() > 1.0E-4 && t.waited <= STALE_TICKS) {
            double v = own.length();
            double len = d.length();
            boolean along = len <= REACH_SLACK || d.dot(own) >= ALONG * len * v;
            if (along && len <= (t.waited + 1) * v * REACH_SHARE + REACH_SLACK) return own;
        }
        if (ownOnly) return null;
        if (t == ROOT && own != null && d.distanceTo(own) <= OWN_SLACK) return d; // the player's own step and friction
        return t.calm >= CALM_TICKS ? d : null;
    }

    /** Whether one of the two ships moves as a part of the other: a client is not told which ships joints hold together. */
    private static boolean movesWith(ShipRef own, ShipRef other) {
        if (follows(own, other) || follows(other, own)) return true;
        Vec3 a = own.velocity(), b = other.velocity(); // a base under a spinning deck goes where the deck's middle goes
        return a != null && b != null && a.distanceToSqr(b) < SAME_MACHINE * SAME_MACHINE;
    }

    private static boolean follows(ShipRef ship, ShipRef part) {
        Vec3 middle = part.position();
        Vec3 moves = part.velocity();
        Vec3 would = middle == null ? null : ship.velocityAt(middle);
        return moves != null && would != null && moves.distanceToSqr(would) < SAME_MACHINE * SAME_MACHINE;
    }

    /** A mob nobody steers whose type has the server send its velocity (all but a few, the bat and the wither among
     * them): the client's copy knows how it flies. */
    private static boolean velocityKnown(Entity e) {
        return e instanceof Mob && e.getType().trackDeltas() && !(e.getControllingPassenger() instanceof Player);
    }

    private static boolean candidate(Entity e, LocalPlayer player, Entity root) {
        if (e == player || e.isRemoved() || e instanceof ItemEntity || e instanceof ExperienceOrb) return false;
        if (e.isPassenger() || e.getRootVehicle() == root || e.isSpectator()) return false;
        // blocks and entities of a ship live in the shipyard: their world position is not theirs
        return !(Ships.available() && Ships.inShipyard(e.level(), e.getX(), e.getY(), e.getZ()));
    }

    private static void consider(long key, Track t, @Nullable Vec3 step, @Nullable Vec3 flight, Vec3 centre, AABB bounds,
                                 Vec3 playerVelocity, Vec3 eye, boolean aboard, boolean blocked, LocalPlayer player) {
        FullStopConfig.ClientConfigValues cfg = FullStopConfig.CLIENT;
        double prev = t.dot;
        t.dot = Double.NaN;
        if (flight == null) {
            if (step != null && step.scale(20.0).subtract(playerVelocity).length() >= cfg.flybyMinSpeed.get()) unflown++;
            return;
        }
        // aboard a ship the deck does the passing: only what is fast over the ground itself flies past
        if (aboard && !(flight.length() * 20.0 >= cfg.flybyMinSpeed.get())) return;
        Vec3 rel = flight.scale(20.0).subtract(playerVelocity);
        double speed = rel.length();
        if (!(speed >= cfg.flybyMinSpeed.get()) || !Double.isFinite(speed)) return;
        Vec3 r = centre.subtract(eye);
        double dot = r.dot(rel);
        t.dot = dot;
        if (!(prev < 0.0 && dot >= 0.0)) return; // NaN: last tick was no flight past the player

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
