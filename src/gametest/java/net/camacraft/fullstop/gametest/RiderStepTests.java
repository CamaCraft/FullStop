package net.camacraft.fullstop.gametest;

import com.mojang.authlib.GameProfile;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.camacraft.fullstop.common.physics.rules.GForceThresholds;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Locale;
import java.util.UUID;

/**
 * Steps are no g-force (2.0.18). A horse galloping up a staircase of one-block ledges (vanilla lifts it a whole block in
 * one tick, its rider with it), a player whose Step Height attribute was raised to 1.1 walking up the same ledges, and,
 * to show that a real landing is still felt, a horse with its rider dropped 8 blocks onto a floor.
 *
 * <p>The horse is moved as its rider's client moves it (vanilla's fall, {@code move(MoverType.PLAYER, ...)}, then the
 * sample the server's vehicle-move packet records), so its rider replays its steps as on a server; the walker is moved
 * with {@code move(MoverType.SELF, ...)} and its moves recorded as a player's. Both players can be hurt. Each case logs the rider's or walker's highest
 * smoothed g-force ({@code peak}), the vignette threshold (2.5) and the blackout (7.0).</p>
 * <p>Measured (2026-12-13, twice): the gallop peaked at 7.47 with 2.0.17's reading (blinded and nauseous) and 0.00
 * with 2.0.18; the walker at 0.11 under both (a player's own raised step was not felt before either: the case stays as
 * a guard); the landing on horseback at 0.83 and 0.74 with 2.0.18 against 1.09 and 0.95 with the old reading, the
 * horse and its rider hurt the same.</p>
 * <ul>
 *   <li>{@code stepsAreNoGForce} (batch {@code fullstop_rider_steps}): ten ledges at a gallop of 14 m/s and the same
 *   ten walked at a sprint: the peak stays under the vignette's threshold, no blindness or nausea; the landing is felt
 *   (its peak over 0.3) and the horse is hurt by it.</li>
 *   <li>{@code stepsUnderTheOldRule} (batch {@code fullstop_rider_steps_control}): the same three cases with 2.0.17's
 *   reading put back (system property {@code fullstop.steps.oldRule}), for the record: what the gallop and the walk
 *   read before (the log), the landing as with the new rule.</li>
 * </ul>
 * {@code gradlew runGameTestServer -PshipTests -PtestOnly=RiderStepTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class RiderStepTests {

    private static final String FLAT = ShipMaterialTests.FLAT;
    private static final int TIMEOUT = 900;
    private static final int LEDGES = 10;
    private static final int LEDGE_DEPTH = 3;
    /** A fast horse's gallop, blocks a tick (14 m/s). */
    private static final double GALLOP = 0.7;
    /** A sprint, blocks a tick (5.6 m/s). */
    private static final double SPRINT = 0.28;
    private static final double DROP = 8.0;

    private RiderStepTests() {
    }

    @GameTest(template = FLAT, batch = "fullstop_rider_steps", timeoutTicks = TIMEOUT)
    public static void stepsAreNoGForce(GameTestHelper helper) {
        run(helper, false, 0);
    }

    @GameTest(template = FLAT, batch = "fullstop_rider_steps_control", timeoutTicks = TIMEOUT)
    public static void stepsUnderTheOldRule(GameTestHelper helper) {
        System.setProperty("fullstop.steps.oldRule", "true");
        run(helper, true, 3);
    }

    @AfterBatch(batch = "fullstop_rider_steps_control")
    public static void afterControl(ServerLevel level) {
        System.clearProperty("fullstop.steps.oldRule");
    }

    /** A fake player that can be hurt (Forge's is invulnerable). */
    private static final class Body extends FakePlayer {
        Body(ServerLevel level, String name) {
            super(level, new GameProfile(UUID.nameUUIDFromBytes(("fullstop-rider-steps-" + name).getBytes()), "[FS " + name + "]"));
            ObfuscationReflectionHelper.setPrivateValue(ServerPlayer.class, this, 0, "f_8921_");
        }

        @Override
        public boolean isInvulnerableTo(DamageSource source) {
            return false;
        }
    }

    /** One moving case: the body moved each tick, the one whose g-force is read, and what was seen. */
    private static final class Course {
        final String name;
        final LivingEntity mover;
        final LivingEntity reader;
        final boolean horse;
        final double speed;
        final double endX;
        double vy;
        double peak;
        double rawPeak;
        int lifts;
        int ticks;
        boolean done;
        float moverHealth;
        float readerHealth;
        boolean blinded;
        boolean nauseous;
        double landedAt = Double.NaN;

        Course(String name, LivingEntity mover, LivingEntity reader, boolean horse, double speed, double endX) {
            this.name = name;
            this.mover = mover;
            this.reader = reader;
            this.horse = horse;
            this.speed = speed;
            this.endX = endX;
            this.moverHealth = mover.getHealth();
            this.readerHealth = reader.getHealth();
        }

        void tick() {
            if (done) return;
            ticks++;
            double y0 = mover.getY();
            vy = (vy - 0.08) * 0.98;
            mover.move(horse ? MoverType.PLAYER : MoverType.SELF, new Vec3(speed, vy, 0.0));
            if (mover.onGround() && vy < 0) {
                if (Double.isNaN(landedAt) && speed == 0.0) landedAt = ticks;
                vy = 0.0;
            }
            if (mover.getY() - y0 > 0.9) lifts++;
            // what the server's move packet records: the horse's vehicle move, the walker's own (a player on a server is
            // measured from its client's moves)
            FullStopCapability cap = FullStopCapability.grabCapability(mover);
            if (cap != null) cap.recordMoveSample(mover.position(), mover.onGround(), mover.getYRot());
            FullStopCapability read = FullStopCapability.grabCapability(reader);
            if (read != null) {
                peak = Math.max(peak, read.getRunningAverageDelta());
                rawPeak = Math.max(rawPeak, read.getRawRunningAverageDelta());
            }
            blinded |= reader.hasEffect(MobEffects.BLINDNESS);
            nauseous |= reader.hasEffect(MobEffects.CONFUSION);
            boolean through = speed > 0 ? mover.getX() >= endX : !Double.isNaN(landedAt) && ticks - landedAt > 30;
            if (through || ticks > 400) done = true;
        }

        String describe() {
            return String.format(Locale.ROOT, "%s: %d ticks, %d lifts of a block or more, peak g %.2f (raw %.2f), blinded %s, nauseous %s, "
                            + "mover lost %.2f, reader lost %.2f, at x %.1f y %.1f%s",
                    name, ticks, lifts, peak, rawPeak, blinded, nauseous, moverHealth - mover.getHealth(), readerHealth - reader.getHealth(),
                    mover.getX(), mover.getY(), reader.getVehicle() != null ? " riding" : "");
        }
    }

    private static void run(GameTestHelper helper, boolean oldRule, int laneBase) {
        ServerLevel level = helper.getLevel();
        // lanes 380.. (other test classes hold 16 to 340)
        BlockPos gallopAt = lane(helper, laneBase);
        BlockPos walkAt = lane(helper, laneBase + 1);
        BlockPos dropAt = lane(helper, laneBase + 2);
        double gallopEnd = staircase(level, gallopAt);
        double walkEnd = staircase(level, walkAt);
        ShipCollisionTests.fill(level, dropAt.offset(-4, 0, -4), dropAt.offset(4, 0, 4), Blocks.STONE.defaultBlockState());

        Course[] courses = new Course[3];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(gallopAt.above(4))
                        && level.isPositionEntityTicking(walkAt.above(4)) && level.isPositionEntityTicking(dropAt.above(4)), "the lanes don't tick entities yet"))
                .thenExecute(() -> {
                    courses[0] = mounted(level, gallopAt, "gallop", 0.0, GALLOP, gallopEnd);
                    courses[1] = walker(level, walkAt, walkEnd);
                    courses[2] = mounted(level, dropAt, "drop", DROP, 0.0, 0.0);
                    helper.onEachTick(() -> {
                        for (Course c : courses) if (c != null) c.tick();
                    });
                })
                .thenWaitUntil(() -> helper.assertTrue(courses[0].done && courses[1].done && courses[2].done, "still running"))
                .thenExecute(() -> {
                    try {
                        String rule = oldRule ? "2.0.17's rule" : "2.0.18";
                        for (Course c : courses) ShipCollisionTests.report("steps, " + rule, c.describe());
                        Course gallop = courses[0], walk = courses[1], drop = courses[2];
                        GForceThresholds.Range range = GForceThresholds.configured(gallop.reader);
                        helper.assertTrue(gallop.lifts >= LEDGES - 1, "the horse didn't climb the ledges: " + gallop.describe());
                        helper.assertTrue(walk.lifts >= LEDGES - 1, "the walker didn't step up the ledges: " + walk.describe());
                        helper.assertTrue(drop.peak > 0.3, "the landing on horseback was not felt: " + drop.describe());
                        helper.assertTrue(drop.moverHealth - drop.mover.getHealth() > 0.5f, "the 8-block landing didn't hurt the horse: " + drop.describe());
                        // the old rule's readings are the control's record (the log), not a pass mark
                        if (!oldRule) {
                            helper.assertTrue(gallop.peak < range.min() && !gallop.blinded && !gallop.nauseous,
                                    "the gallop up the ledges was felt: " + gallop.describe());
                            helper.assertTrue(walk.peak < range.min() && !walk.blinded && !walk.nauseous,
                                    "the walker's raised steps were felt: " + walk.describe());
                        }
                    } finally {
                        if (oldRule) System.clearProperty("fullstop.steps.oldRule");
                        for (Course c : courses) {
                            if (c == null) continue;
                            c.reader.stopRiding();
                            c.reader.discard();
                            c.mover.discard();
                        }
                    }
                })
                .thenSucceed();
    }

    private static BlockPos lane(GameTestHelper helper, int lane) {
        BlockPos o = ShipCollisionTests.origin(helper, ShipCollisionTests.AWAY + 3072 + (380 + lane) * 256);
        // the course runs 50 blocks east: keep its chunks loaded
        ServerLevel level = helper.getLevel();
        for (int cx = (o.getX() - 8) >> 4; cx <= (o.getX() + 56) >> 4; cx++) {
            for (int cz = (o.getZ() - 8) >> 4; cz <= (o.getZ() + 8) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
        return o;
    }

    /** A stone floor and LEDGES one-block ledges LEDGE_DEPTH apart going east; the x where the run is through. */
    private static double staircase(ServerLevel level, BlockPos o) {
        int end = o.getX() + 6 + LEDGES * LEDGE_DEPTH + 8;
        ShipCollisionTests.fill(level, new BlockPos(o.getX() - 4, o.getY(), o.getZ() - 3), new BlockPos(end, o.getY(), o.getZ() + 3), Blocks.STONE.defaultBlockState());
        for (int k = 1; k <= LEDGES; k++) {
            int from = o.getX() + 6 + (k - 1) * LEDGE_DEPTH;
            ShipCollisionTests.fill(level, new BlockPos(from, o.getY() + k, o.getZ() - 3), new BlockPos(end, o.getY() + k, o.getZ() + 3), Blocks.STONE.defaultBlockState());
        }
        return end - 4;
    }

    /** A tame, saddled horse with no goals and a player on it, {@code dy} over the floor at o. */
    private static Course mounted(ServerLevel level, BlockPos o, String name, double dy, double speed, double endX) {
        Horse horse = EntityType.HORSE.create(level);
        if (horse == null) throw new IllegalStateException("no horse");
        horse.moveTo(o.getX() + 0.5, o.getY() + 1.0 + dy, o.getZ() + 0.5, -90.0f, 0.0f);
        horse.goalSelector.removeAllGoals(g -> true);
        horse.setPersistenceRequired();
        horse.setTamed(true);
        horse.equipSaddle(null);
        level.addFreshEntity(horse);
        Body rider = new Body(level, name + "-" + o.getZ());
        rider.moveTo(horse.getX(), horse.getY() + 1.0, horse.getZ(), -90.0f, 0.0f);
        level.addFreshEntity(rider);
        rider.startRiding(horse, true);
        return new Course(name, horse, rider, true, speed, endX);
    }

    /** A player whose Step Height attribute is raised by 0.5 (to 1.1 blocks), standing at o. */
    private static Course walker(ServerLevel level, BlockPos o, double endX) {
        Body walker = new Body(level, "walk-" + o.getZ());
        walker.moveTo(o.getX() + 0.5, o.getY() + 1.0, o.getZ() + 0.5, -90.0f, 0.0f);
        AttributeInstance step = walker.getAttribute(ForgeMod.STEP_HEIGHT_ADDITION.get());
        if (step != null) {
            step.addPermanentModifier(new AttributeModifier(UUID.nameUUIDFromBytes("fullstop-rider-steps".getBytes()),
                    "raised step", 0.5, AttributeModifier.Operation.ADDITION));
        }
        level.addFreshEntity(walker);
        return new Course("walker, Step Height 1.1", walker, walker, false, SPRINT, endX);
    }
}
