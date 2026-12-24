package net.camacraft.fullstop.client.physics;

import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import static net.camacraft.fullstop.FullStopConfig.SERVER;

/**
 * A jump over a Valkyrien Skies deck ({@code jumpsRideTheDeck}, 2.0.22).
 *
 * <p>Letting go of a jumper at once and flying it on the deck's motion is right in the world's frame, but not what one sees
 * from the deck. The ship is drawn along its own smoothed path, the player along his: a jump on a ship going steadily
 * trembled against the deck, and any difference between the motion it was handed and the ship's own (a ship that speeds up,
 * turns, or whose steps come late over the network) carried it away from where it took off. Here Valkyrien Skies goes on
 * carrying the player while a block of the deck is under it, so that it moves and is drawn with the ship, and what a
 * free flight adds is put into the player's own velocity over the deck:
 * <ul>
 *   <li><b>Inside</b> (a roof over the head, walls round it: the air and everything in it move with the ship) nothing is
 *   added. A jump comes down where it began, whatever the ship does.</li>
 *   <li><b>In the open</b> the player keeps the momentum it left with. What the deck's velocity under it changes by is
 *   taken from the player's velocity over the deck, eased over a few ticks since a client's ships move by uneven steps: a
 *   ship that speeds up leaves it behind, one that stops lets it fly on, a turning one curves away under it. In the world
 *   it flies straight, as before.</li>
 *   <li><b>The wind</b> of the ship's speed pulls it back: 9.8 m/s² at {@value #FALL_SPEED} m/s, a falling body's highest
 *   speed, and by the square of the speed below that (a tenth of a block over a jump at 13 m/s, a block at 40). A
 *   block of the ship close ahead shelters from it.</li>
 * </ul>
 * Past the deck's edge, or higher than two blocks over it, Camafy's ship carry lets go as ever, and
 * {@link ClientShipRelease} keeps the momentum from there.
 */
final class DeckJump {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** A falling player's highest speed (m/s): where the air's drag is as strong as gravity. */
    static final double FALL_SPEED = 55.0;
    private static final double GRAVITY = 9.8;
    /** The share of the deck's change taken over each tick. */
    private static final double EASE = 0.45;
    /** Vanilla's air friction, put back for the part of the velocity that is not the player's own effort. */
    private static final double AIR_FRICTION = 0.91, AIR_DRAG_Y = 0.98;
    /** A deck that changes speed by more than this in one tick (blocks a tick) was moved, not accelerated. */
    private static final double MOVED = 5.0;
    private static final double ROOF = 6.0, WALL = 10.0, WINDBREAK = 4.0;

    private static long ship = ShipRef.NO_ID;
    /** The deck's velocity the player is taken to fly with (blocks a tick, world). */
    private static Vec3 deck = Vec3.ZERO;
    /** What has been added to the player's velocity over the deck so far (blocks a tick, world). */
    private static Vec3 slip = Vec3.ZERO;
    private static int ticks;
    private static boolean inside, windbreak;

    private DeckJump() {
    }

    /** The ship a jump is under way over, or {@code ShipRef.NO_ID}. */
    static long ship() {
        return ship;
    }

    static boolean active(long shipId) {
        return ship == shipId && shipId != ShipRef.NO_ID;
    }

    /** The velocity the player's flight is reckoned by (blocks a tick): what it keeps if the deck ends under it. */
    static Vec3 momentum() {
        return deck;
    }

    /** The player left the deck of {@code of} upward: Valkyrien Skies carries it on. */
    static void begin(LocalPlayer player, ShipRef of) {
        ship = of.id();
        deck = velocity(of, player.position());
        slip = Vec3.ZERO;
        ticks = 0;
        look(player, of);
        log(of, player, "begins");
        // the deck's jolts don't throw what isn't standing on it
        ClientShipRelease.tellServer();
    }

    /** One tick in the air over the deck, after the player's move. */
    static void tick(LocalPlayer player, ShipRef of) {
        if (++ticks % 4 == 0) look(player, of);
        Vec3 now = velocity(of, player.position());
        Vec3 change = now.subtract(deck);
        log(of, player, "goes on");
        if (inside || change.lengthSqr() > MOVED * MOVED) {
            deck = now;
            slip = Vec3.ZERO;
            return;
        }
        change = change.scale(EASE);
        deck = deck.add(change);
        // what ran into something stops along that way
        if (player.horizontalCollision) slip = new Vec3(0.0, slip.y, 0.0);
        if (player.verticalCollision) slip = new Vec3(slip.x, 0.0, slip.z);
        Vec3 before = slip;
        slip = slip.subtract(change).add(windbreak ? Vec3.ZERO : wind(deck.add(slip)));
        Vec3 v = player.getDeltaMovement();
        // the tick's move took its friction off the whole velocity: the momentum's part is put back
        player.setDeltaMovement(v.x + slip.x - before.x * AIR_FRICTION, v.y + slip.y - before.y * AIR_DRAG_Y, v.z + slip.z - before.z * AIR_FRICTION);
    }

    /** The air's drag on a body going through it at {@code v} (blocks a tick): its change of velocity over one tick, level only. */
    static Vec3 wind(Vec3 v) {
        double strength = SERVER.deckWind.get();
        double level = Math.sqrt(v.x * v.x + v.z * v.z);
        if (!(strength > 0.0) || !(level > 1.0e-4)) return Vec3.ZERO;
        double mps = level * 20.0;
        double pull = Math.min(level * 0.25, strength * GRAVITY * (mps / FALL_SPEED) * (mps / FALL_SPEED) / 400.0);
        return new Vec3(-v.x / level * pull, 0.0, -v.z / level * pull);
    }

    /** Whether the player is inside the ship, and whether something of it stands close ahead. */
    private static void look(LocalPlayer player, ShipRef of) {
        Vec3 eye = player.getEyePosition();
        Vec3 up = of.dirToShip(new Vec3(0.0, 1.0, 0.0));
        Vec3 from = of.toShip(eye);
        if (up == null || from == null) {
            inside = false;
            windbreak = false;
        } else {
            boolean roof = blocked(player, from, up, ROOF);
            Vec3 a = of.dirToShip(new Vec3(1.0, 0.0, 0.0)), b = of.dirToShip(new Vec3(0.0, 0.0, 1.0));
            int walls = 0;
            if (roof && a != null && b != null) {
                if (blocked(player, from, a, WALL)) walls++;
                if (blocked(player, from, a.scale(-1.0), WALL)) walls++;
                if (blocked(player, from, b, WALL)) walls++;
                if (blocked(player, from, b.scale(-1.0), WALL)) walls++;
            }
            Vec3 level = new Vec3(deck.x, 0.0, deck.z);
            Vec3 ahead = level.lengthSqr() > 1.0e-4 ? of.dirToShip(level.normalize()) : null;
            windbreak = ahead == null || blocked(player, from, ahead, WINDBREAK);
            inside = roof && walls >= 3 && (ahead == null || windbreak || blocked(player, from, ahead, WALL));
        }
    }

    /** Whether a block of the ship with something to bump into lies along {@code dir} (ship space, a unit long) within {@code reach} blocks. */
    private static boolean blocked(LocalPlayer player, Vec3 from, Vec3 dir, double reach) {
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        long last = Long.MIN_VALUE;
        for (double d = 0.4; d <= reach; d += 0.4) {
            cell.set(from.x + dir.x * d, from.y + dir.y * d, from.z + dir.z * d);
            if (cell.asLong() == last) continue;
            last = cell.asLong();
            if (!player.level().isLoaded(cell)) return false;
            BlockState state = player.level().getBlockState(cell);
            if (!state.isAir() && !state.getCollisionShape(player.level(), cell).isEmpty()) return true;
        }
        return false;
    }

    /**
     * The deck's velocity at a place of the world, in blocks a tick: what the server says of the ship, as long as the ship
     * moves here at about that speed (over the last {@value #SEEN} ticks), else how it moved over the last two ticks. Over a
     * slow connection the ship's places come unevenly, none for a tick and then two at once: read off them, a ship at a
     * steady 20 m/s did 10 as the player took off, and that error stayed with the flight, two blocks of a jump.
     */
    private static Vec3 velocity(ShipRef of, Vec3 at) {
        Vec3 posed = ClientShipContacts.steadyHullVelocity(of, at);
        Vec3 told = of.velocityAt(at);
        note(of, at);
        if (told == null || seen == 0) return posed.scale(0.05);
        Vec3 mean = Vec3.ZERO;
        for (int i = 0; i < seen; i++) mean = mean.add(SEEN_MPS[i]);
        mean = mean.scale(1.0 / seen);
        boolean agrees = told.distanceTo(mean) <= AGREES_MPS + AGREES_SHARE * mean.length();
        return (agrees ? told : posed).scale(0.05);
    }

    /** How the ship moved here over the last ticks (m/s), one entry a tick. */
    private static final int SEEN = 10;
    private static final Vec3[] SEEN_MPS = new Vec3[SEEN];
    private static final double AGREES_MPS = 3.0, AGREES_SHARE = 0.3;
    private static long seenShip = ShipRef.NO_ID, seenTick = Long.MIN_VALUE;
    private static int seen, seenHead;

    private static void note(ShipRef of, Vec3 at) {
        long tick = net.minecraft.client.Minecraft.getInstance().level == null ? 0L : net.minecraft.client.Minecraft.getInstance().level.getGameTime();
        if (of.id() == seenShip && tick == seenTick) return;
        if (of.id() != seenShip || tick - seenTick > 20 || tick < seenTick) {
            seen = 0;
            seenHead = 0;
        }
        seenShip = of.id();
        seenTick = tick;
        Vec3 before = of.currentToPrevTick(at);
        SEEN_MPS[seenHead] = before == null ? Vec3.ZERO : at.subtract(before).scale(20.0);
        seenHead = (seenHead + 1) % SEEN;
        seen = Math.min(SEEN, seen + 1);
    }

    /** Looks at the ship once a tick while the player stands on it, so its velocity is known as the player jumps. */
    static void standing(ShipRef of, Vec3 feet) {
        velocity(of, feet);
    }

    /** The flight is over: the player landed, or was let go of. */
    static void end() {
        if (ship == ShipRef.NO_ID) return;
        ship = ShipRef.NO_ID;
        slip = Vec3.ZERO;
        ticks = 0;
        ClientShipRelease.tellServer();
    }

    private static void log(ShipRef of, LocalPlayer player, String what) {
        if (!SERVER.debugShipContactLog.get()) return;
        LOGGER.info("[FullStop] client: deck jump {}: {}, told {}, posed {}", what, describe(), of.velocityAt(player.position()),
                ClientShipContacts.steadyHullVelocity(of, player.position()));
    }

    private static String describe() {
        return ship + (inside ? " inside" : windbreak ? " sheltered" : " open") + " deck " + deck + " slip " + slip + " ticks " + ticks;
    }
}
