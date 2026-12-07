package net.camacraft.fullstop.gametest;

import com.mojang.logging.LogUtils;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.physics.rules.GForceThresholds;
import net.camacraft.fullstop.common.registry.ModEffects;
import net.camacraft.fullstop.server.physics.effects.Concussions;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * A head-first impact concusses (2.0.11, {@link Concussions}, {@code ConcussedEffect}): a villager launched at 24 m/s
 * into a stone ceiling 5 blocks up is hurt, Concussed, dizzy and blind for a moment, and not sprained; one dropped 12
 * blocks onto stone is sprained and not concussed; with the switch off the ceiling leaves the head clear; the numbers
 * of a blow (duration, level, blindness); and a concussed body's g-force thresholds are Vertigo's. Opt-in with the rest
 * of FullStop's game tests: {@code gradlew runGameTestServer -PshipTests -PtestOnly=ConcussionTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class ConcussionTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLAT = "flat_48x8x48";
    private static final String BATCH = "fullstop_concussion";
    private static final String BATCH_OFF = "fullstop_concussion_off";
    private static final int TIMEOUT = 400;
    private static final float HEALTH = 100.0f;
    /** The launch, blocks a tick (24 m/s). */
    private static final double LAUNCH = 1.2;
    private static final int CEILING = 5;

    private ConcussionTests() {
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aVillagerLaunchedIntoACeilingIsConcussed(GameTestHelper helper) {
        ceiling(helper, 0, true, (villager, lost) -> {
            MobEffectInstance concussed = villager.getEffect(ModEffects.CONCUSSED.get());
            LOGGER.info("[FullStop gametest] into the ceiling: {} lost, concussed {}, nausea {}, blindness {}, sprain {}", round(lost),
                    concussed == null ? "no" : (concussed.getAmplifier() + 1) + " for " + concussed.getDuration(),
                    villager.hasEffect(MobEffects.CONFUSION), villager.hasEffect(MobEffects.BLINDNESS), villager.hasEffect(ModEffects.SPRAIN.get()));
            helper.assertTrue(lost >= 1.0, String.format(Locale.ROOT, "the ceiling at 24 m/s cost only %.1f", lost));
            helper.assertTrue(concussed != null, "the head-first stop didn't concuss");
            helper.assertTrue(villager.hasEffect(MobEffects.CONFUSION), "no nausea with the concussion");
            helper.assertTrue(villager.hasEffect(MobEffects.BLINDNESS), "no moment of blindness at the blow");
            helper.assertTrue(!villager.hasEffect(ModEffects.SPRAIN.get()), "a head-first stop sprained the legs");
            int expected = Concussions.durationTicks(lost, 1.0);
            helper.assertTrue(concussed.getDuration() >= Math.min(expected, Concussions.MAX_TICKS) - 25 && concussed.getDuration() <= expected,
                    String.format(Locale.ROOT, "a %.1f blow should concuss for about %d ticks, not %d", lost, expected, concussed.getDuration()));
        });
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aLandingSprainsAndDoesNotConcuss(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos o = FallTableTests.lane(helper, 71);
        floor(level, o);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-2, 0, -2), o.offset(2, 14, 2))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        Mob[] body = new Mob[1];
        FallTableTests.whenTicking(helper, o)
                .thenExecute(() -> body[0] = villager(level, o.getX() + 0.5, o.getY() + 12.0, o.getZ() + 0.5))
                .thenWaitUntil(() -> helper.assertTrue(body[0].onGround() && body[0].getY() <= o.getY() + 0.01, "not landed yet"))
                .thenExecuteAfter(5, () -> {
                    Mob v = body[0];
                    double lost = v.getMaxHealth() - v.getHealth();
                    LOGGER.info("[FullStop gametest] a 12-block landing: {} lost, sprain {}, concussed {}", round(lost),
                            v.hasEffect(ModEffects.SPRAIN.get()), v.hasEffect(ModEffects.CONCUSSED.get()));
                    helper.assertTrue(lost >= 1.0, String.format(Locale.ROOT, "the 12-block landing cost only %.1f", lost));
                    helper.assertTrue(v.hasEffect(ModEffects.SPRAIN.get()), "the landing didn't sprain");
                    helper.assertTrue(!v.hasEffect(ModEffects.CONCUSSED.get()), "a landing concussed");
                    v.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = FLAT, batch = BATCH_OFF, timeoutTicks = TIMEOUT)
    public static void withTheSwitchOffTheCeilingLeavesTheHeadClear(GameTestHelper helper) {
        FullStopConfig.SERVER.concussions.set(false);
        ceiling(helper, 2, true, (villager, lost) -> {
            FullStopConfig.SERVER.concussions.set(true);
            helper.assertTrue(lost >= 1.0, String.format(Locale.ROOT, "the ceiling at 24 m/s cost only %.1f", lost));
            helper.assertTrue(!villager.hasEffect(ModEffects.CONCUSSED.get()), "with the switch off the ceiling concussed");
        });
    }

    /** The numbers of a blow. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 40)
    public static void aBlowsConcussionGrowsWithItsDamage(GameTestHelper helper) {
        helper.assertTrue(Concussions.durationTicks(1.0, 1.0) == Concussions.MIN_TICKS, "a 1-point blow should concuss for the least time");
        helper.assertTrue(Concussions.durationTicks(5.0, 1.0) == 200, "a 5-point blow should concuss for 200 ticks, not " + Concussions.durationTicks(5.0, 1.0));
        helper.assertTrue(Concussions.durationTicks(100.0, 1.0) == Concussions.MAX_TICKS, "a huge blow should concuss for a minute at most");
        helper.assertTrue(Concussions.durationTicks(5.0, 0.0) == 0, "strength 0 should concuss for nothing");
        helper.assertTrue(Concussions.amplifier(5.0) == 0 && Concussions.amplifier(6.0) == 1 && Concussions.amplifier(12.0) == 2, "the levels are off");
        helper.assertTrue(Concussions.blindnessTicks(5.0, 1.0) == 25, "a 5-point blow should blind for 25 ticks, not " + Concussions.blindnessTicks(5.0, 1.0));
        helper.assertTrue(Concussions.blindnessTicks(50.0, 1.0) == Concussions.BLIND_MAX_TICKS, "blindness should cap at 3 seconds");
        helper.succeed();
    }

    /** Concussed I lowers the g thresholds as Vertigo I does; Clarity I cancels it. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 40)
    public static void aConcussedBodyFeelsGAsUnderVertigo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Mob villager = EntityType.VILLAGER.create(level);
        if (villager == null) throw new IllegalStateException("no villager");
        GForceThresholds.Range plain = GForceThresholds.configured(villager);
        villager.addEffect(new MobEffectInstance(ModEffects.CONCUSSED.get(), 600, 0));
        GForceThresholds.Range concussed = GForceThresholds.configured(villager);
        villager.removeEffect(ModEffects.CONCUSSED.get());
        villager.addEffect(new MobEffectInstance(ModEffects.VERTIGO.get(), 600, 0));
        GForceThresholds.Range vertigo = GForceThresholds.configured(villager);
        villager.addEffect(new MobEffectInstance(ModEffects.CONCUSSED.get(), 600, 0));
        villager.addEffect(new MobEffectInstance(ModEffects.CLARITY.get(), 600, 1));
        GForceThresholds.Range balanced = GForceThresholds.configured(villager);
        LOGGER.info("[FullStop gametest] g thresholds plain {} concussed {} vertigo {} concussed+vertigo+clarity II {}", plain, concussed, vertigo, balanced);
        helper.assertTrue(concussed.max() < plain.max() && Math.abs(concussed.max() - vertigo.max()) < 1e-9, "Concussed I should lower the blackout threshold as Vertigo I does");
        helper.assertTrue(Math.abs(balanced.max() - plain.max()) < 1e-9, "Clarity II should cancel Concussed I and Vertigo I");
        villager.discard();
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Rigs
    // ------------------------------------------------------------------

    private interface Check {
        void check(LivingEntity villager, double lost);
    }

    /** A villager launched straight up at {@link #LAUNCH} under a stone ceiling {@link #CEILING} blocks up; {@code check} once hurt (or after 60 ticks). */
    private static void ceiling(GameTestHelper helper, int laneIndex, boolean roof, Check check) {
        ServerLevel level = helper.getLevel();
        BlockPos o = FallTableTests.lane(helper, 70 + laneIndex);
        floor(level, o);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-2, 0, -2), o.offset(2, CEILING + 2, 2))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        if (roof) {
            for (BlockPos p : BlockPos.betweenClosed(o.offset(-2, CEILING, -2), o.offset(2, CEILING, 2))) {
                level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        Mob[] body = new Mob[1];
        int[] launched = {-1};
        FallTableTests.whenTicking(helper, o)
                .thenExecute(() -> body[0] = villager(level, o.getX() + 0.5, o.getY(), o.getZ() + 0.5))
                .thenExecuteAfter(10, () -> {
                    Mob v = body[0];
                    v.setDeltaMovement(0.0, LAUNCH, 0.0);
                    v.hasImpulse = true;
                    launched[0] = v.tickCount;
                })
                .thenWaitUntil(() -> {
                    Mob v = body[0];
                    boolean hurt = v.getHealth() < HEALTH - 0.01f;
                    helper.assertTrue(hurt || v.tickCount - launched[0] >= 60, "not hurt yet");
                })
                .thenExecuteAfter(2, () -> {
                    Mob v = body[0];
                    double lost = v.getMaxHealth() - v.getHealth();
                    try {
                        check.check(v, lost);
                    } finally {
                        v.discard();
                    }
                })
                .thenSucceed();
    }

    private static void floor(ServerLevel level, BlockPos o) {
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-2, -2, -2), o.offset(2, -1, 2))) {
            level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static Mob villager(ServerLevel level, double x, double y, double z) {
        Mob villager = EntityType.VILLAGER.create(level);
        if (villager == null) throw new IllegalStateException("no villager");
        villager.moveTo(x, y, z, 0.0f, 0.0f);
        villager.goalSelector.removeAllGoals(g -> true);
        if (villager instanceof net.minecraft.world.entity.npc.Villager vb) vb.getBrain().removeAllBehaviors();
        villager.setPersistenceRequired();
        villager.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
        villager.setHealth(HEALTH);
        villager.setCustomName(Component.literal("Concussion Test"));
        level.addFreshEntity(villager);
        return villager;
    }

    static String round(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
