package net.camacraft.fullstop.gametest;

import com.mojang.logging.LogUtils;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.common.physics.rules.PointedBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import static net.camacraft.fullstop.gametest.ShipCollisionTests.Rig;
import static net.camacraft.fullstop.gametest.ShipCollisionTests.fillSet;

/**
 * Pointed blocks from data ({@code PointedBlocks}, {@code data/fullstop/fullstop/pointed_blocks}): the owner's
 * "Moving faster into the spikes should deal more damage, same as a ship with spikes moving faster when hitting an
 * entity" (2026-10-24).
 *
 * <ul>
 *   <li>The rules load: pointed dripstone is pointed (its {@code vertical_direction}), and the rule for Supplementaries'
 *   bamboo spikes is skipped without error where Supplementaries isn't (this dev run).</li>
 *   <li>Pigs (1000 health) dropped 6 and 16 blocks onto a 3x3 field of upward dripstone, and 16 onto stone: the
 *   higher fall onto the points hurts more than the lower one and more than the same fall onto stone.</li>
 *   <li>A floating 3x3x3 stone ship with an upward dripstone on its top pushed up at 12 and at 25 m/s into a pig
 *   hovering above it, and a plain stone ship at 25: the point hurts more than the plain hull, and more at 25 than
 *   at 12.</li>
 * </ul>
 * <ul>
 *   <li>2.0.13, landings on a tip and its sides: pigs dropped onto a single upward tip from 0.6 blocks above its top (a
 *   hop onto it from the floor beside it) and 1.25 (a jump on it) are hurt, by the stalagmite; 4 blocks onto the tip's
 *   edge, clear of every collision ray, hurt more than 4 onto stone; 1.25 onto the floor beside a tip, its side touching
 *   the pig, and a pig driven at 6 m/s into a tip's side, and a 1.25 drop onto stone, cost nothing.</li>
 *   <li>2.0.13, a landing on a ship's tip: a pig dropped 1.25 blocks onto an upward tip on a static ship is hurt, by the
 *   stalagmite; onto the same ship's stone, nothing.</li>
 * </ul>
 * Opt-in with the rest of Full Stop's game tests: {@code gradlew runGameTestServer -PshipTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class PointedBlockTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLAT = "flat_48x8x48";
    private static final String BATCH = "fullstop_pointed";
    private static final float HEALTH = 1000.0f;

    private PointedBlockTests() {
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 100)
    public static void theDripstoneRuleLoadsAndTheSpikesRuleIsSkippedWithoutSupplementaries(GameTestHelper helper) {
        BlockState up = upwardDripstone();
        PointedBlocks.Rule rule = PointedBlocks.ruleFor(up);
        helper.assertTrue(rule != null, "pointed dripstone has no pointed rule");
        helper.assertTrue(rule.tip(up) == Direction.UP, "the upward dripstone's point reads " + rule.tip(up));
        helper.assertTrue(PointedBlocks.ruleFor(Blocks.STONE.defaultBlockState()) == null, "stone is pointed");
        helper.assertTrue(!ForgeRegistries.BLOCKS.containsKey(new ResourceLocation("supplementaries", "bamboo_spikes"))
                        || PointedBlocks.ruleFor(ForgeRegistries.BLOCKS.getValue(new ResourceLocation("supplementaries", "bamboo_spikes"))
                        .defaultBlockState()) != null,
                "Supplementaries is here but its spikes aren't pointed");
        helper.succeed();
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 600)
    public static void aFasterFallOntoUpwardDripstoneHurtsMore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos low = lane(helper, 0), high = lane(helper, 1), stone = lane(helper, 2);
        field(level, low, true);
        field(level, high, true);
        field(level, stone, false);
        LivingEntity[] pigs = new LivingEntity[3];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(ticking(level, low) && ticking(level, high) && ticking(level, stone),
                        "the lanes don't tick entities yet"))
                .thenExecute(() -> {
                    pigs[0] = pig(level, new Vec3(low.getX() + 0.5, low.getY() + 1 + 6.0, low.getZ() + 0.5), false);
                    pigs[1] = pig(level, new Vec3(high.getX() + 0.5, high.getY() + 1 + 16.0, high.getZ() + 0.5), false);
                    pigs[2] = pig(level, new Vec3(stone.getX() + 0.5, stone.getY() + 1 + 16.0, stone.getZ() + 0.5), false);
                })
                .thenWaitUntil(() -> helper.assertTrue(landed(pigs[0], low) && landed(pigs[1], high) && landed(pigs[2], stone),
                        "the pigs haven't landed"))
                .thenExecuteAfter(20, () -> {
                    double six = lost(pigs[0]), sixteen = lost(pigs[1]), plain = lost(pigs[2]);
                    String out = String.format(Locale.ROOT, "6 blocks onto dripstone %.1f, 16 onto dripstone %.1f, 16 onto stone %.1f",
                            six, sixteen, plain);
                    LOGGER.info("[FullStop gametest] falls onto upward dripstone: {}", out);
                    helper.assertTrue(sixteen > six, "a faster fall onto the points didn't hurt more: " + out);
                    helper.assertTrue(sixteen > plain, "the points hurt no more than stone: " + out);
                    for (LivingEntity p : pigs) p.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 600)
    public static void aShipsPointHurtsMoreThanItsHullAndMoreTheFasterItStrikes(GameTestHelper helper) {
        Side slow = new Side(helper, 0, true, 12.0);
        Side fast = new Side(helper, 1, true, 25.0);
        Side plain = new Side(helper, 2, false, 25.0);
        if (slow.rig == null || fast.rig == null || plain.rig == null) return;
        Side[] sides = {slow, fast, plain};
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (Side s : sides) s.rig.demandReady();
                })
                .thenExecute(() -> {
                    for (Side s : sides) {
                        s.spawnPig();
                        s.rig.release();
                    }
                })
                .thenWaitUntil(() -> {
                    for (Side s : sides) s.rig.demandSimulated();
                })
                .thenExecute(() -> {
                    for (Side s : sides) s.rig.push(new Vec3(0.0, s.speed, 0.0));
                })
                .thenExecuteAfter(30, () -> {
                    double a = HEALTH - slow.pig.getHealth(), b = HEALTH - fast.pig.getHealth(), c = HEALTH - plain.pig.getHealth();
                    for (Side s : sides) s.rig.pin();
                    String out = String.format(Locale.ROOT, "point at 12 m/s %.1f, point at 25 m/s %.1f, plain stone at 25 m/s %.1f", a, b, c);
                    LOGGER.info("[FullStop ship test] ship points into hovering pigs: {}", out);
                    helper.assertTrue(b > a, "a faster point didn't hurt more: " + out);
                    helper.assertTrue(b > c, "the point hurt no more than the plain hull: " + out);
                    for (Side s : sides) s.pig.discard();
                    helper.succeed();
                });
    }

    /** One case of the landing test: a pig, where it started and what it should come to. */
    private record Drop(String name, BlockPos o, Vec3 at, boolean pushEast, LivingEntity[] pig) {
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 600)
    public static void aLandingOnAnUpwardTipHurtsAndItsSideDoesNot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // a single upward tip on stone in each lane (none in the stone lanes); where its point really is (the tip is
        // offset sideways by its position, up to 1/8 of a block)
        Drop[] drops = new Drop[7];
        String[] names = {"hop onto the tip (0.6 blocks)", "jump on the tip (1.25)", "4 blocks onto the tip's edge",
                "4 blocks onto stone", "1.25 beside the tip, 0.02 from its side", "driven at 6 m/s into the tip's side",
                "1.25 onto stone"};
        double[] heights = {0.6, 1.25, 4.0, 4.0, 1.25, 0.0, 1.25};
        boolean[] tips = {true, true, true, false, true, true, false};
        for (int i = 0; i < drops.length; i++) {
            BlockPos o = lane(helper, 3 + i);
            single(level, o, tips[i]);
            AABB tip = tips[i] ? level.getBlockState(o).getCollisionShape(level, o).bounds().move(o) : new AABB(o);
            double cx = tip.getCenter().x, cz = tip.getCenter().z;
            double top = tips[i] ? tip.maxY : o.getY();
            Vec3 at = switch (i) {
                // its box over the tip's edge: the tip clear of the bottom middle ray (0.22 off it) and of the corner rays
                case 2 -> new Vec3(cx - 0.22, top + heights[i], cz);
                // beside the tip on the floor, its box 0.02 clear of the tip's side
                case 4 -> new Vec3(tip.maxX + 0.45 + 0.02, o.getY() + heights[i], cz);
                // on the floor 1.5 blocks west of the tip, driven east into it
                case 5 -> new Vec3(cx - 1.5, o.getY(), cz);
                default -> new Vec3(cx, top + heights[i], cz);
            };
            drops[i] = new Drop(names[i], o, at, i == 5, new LivingEntity[1]);
        }
        int[] driven = {0};
        // what hurt each pig (the game forgets a body's last damage source 40 ticks after it)
        String[] by = new String[drops.length];
        boolean[] stalagmite = new boolean[drops.length];
        helper.onEachTick(() -> {
            for (int i = 0; i < drops.length; i++) {
                LivingEntity p = drops[i].pig()[0];
                DamageSource last = p == null ? null : p.getLastDamageSource();
                if (last == null) continue;
                by[i] = last.getMsgId();
                stalagmite[i] |= last.is(DamageTypes.STALAGMITE);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (Drop d : drops) helper.assertTrue(ticking(level, d.o()), "the lanes don't tick entities yet");
                })
                .thenExecute(() -> {
                    for (Drop d : drops) d.pig()[0] = pig(level, d.at(), false);
                })
                .thenWaitUntil(() -> {
                    for (Drop d : drops) {
                        LivingEntity p = d.pig()[0];
                        helper.assertTrue(p.onGround() && p.getY() < d.o().getY() + 1.2, d.name() + ": the pig hasn't landed");
                    }
                })
                // the driven pig: 10 ticks at 0.3 blocks a tick (a sprint and a bit) east into the tip's side
                .thenWaitUntil(() -> {
                    LivingEntity p = drops[5].pig()[0];
                    if (driven[0] < 15) p.setDeltaMovement(0.3, p.getDeltaMovement().y, 0.0);
                    driven[0]++;
                    helper.assertTrue(driven[0] >= 15, "driving the pig into the tip");
                })
                .thenExecuteAfter(30, () -> {
                    StringBuilder out = new StringBuilder();
                    double[] lost = new double[drops.length];
                    for (int i = 0; i < drops.length; i++) {
                        lost[i] = lost(drops[i].pig()[0]);
                        out.append(String.format(Locale.ROOT, "%s%s %.2f (%s)", i == 0 ? "" : ", ", drops[i].name(), lost[i],
                                by[i] == null ? "-" : by[i]));
                    }
                    LOGGER.info("[FullStop gametest] landings on a tip and its sides: {}", out);
                    for (int i : new int[]{0, 1, 2}) {
                        helper.assertTrue(lost[i] >= 1.0, drops[i].name() + " cost " + lost[i] + ", not a point or more: " + out);
                        helper.assertTrue(stalagmite[i], drops[i].name() + " wasn't the stalagmite's: " + out);
                    }
                    helper.assertTrue(lost[2] > lost[3], "4 blocks onto the tip's edge hurt no more than onto stone: " + out);
                    for (int i : new int[]{4, 5, 6}) {
                        helper.assertTrue(lost[i] == 0.0, drops[i].name() + " cost " + lost[i] + ": " + out);
                    }
                    helper.assertTrue(drops[5].pig()[0].getX() > drops[5].at().x + 0.5, "the driven pig never reached the tip: " + out);
                    for (Drop d : drops) d.pig()[0].discard();
                })
                .thenSucceed();
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 600)
    public static void aLandingOnAShipsUpwardTipHurts(GameTestHelper helper) {
        Deck tip = new Deck(helper, 3, true);
        Deck stone = new Deck(helper, 4, false);
        if (tip.rig == null || stone.rig == null) return;
        Deck[] decks = {tip, stone};
        String[] by = {null};
        helper.onEachTick(() -> {
            DamageSource last = tip.pig == null ? null : tip.pig.getLastDamageSource();
            if (last != null && by[0] == null) by[0] = last.getMsgId();
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (Deck d : decks) d.rig.demandReady();
                })
                .thenExecute(() -> {
                    for (Deck d : decks) d.dropPig();
                })
                .thenWaitUntil(() -> {
                    for (Deck d : decks) helper.assertTrue(d.pig.onGround() && d.pig.getDeltaMovement().y > -0.2, "the pigs haven't landed");
                })
                .thenExecuteAfter(30, () -> {
                    double a = lost(tip.pig), b = lost(stone.pig);
                    String out = String.format(Locale.ROOT, "a ship's tip %.2f (%s, pig at %.2f over the deck), its stone %.2f (pig at %.2f)",
                            a, by[0] == null ? "-" : by[0], tip.pig.getY() - tip.o.getY(), b, stone.pig.getY() - stone.o.getY());
                    LOGGER.info("[FullStop ship test] 1.25-block landings on a static ship: {}", out);
                    for (Deck d : decks) d.rig.pin();
                    helper.assertTrue(a >= 1.0, "the ship's tip didn't hurt a landing: " + out);
                    helper.assertTrue("stalagmite".equals(by[0]), "the ship's tip didn't hurt by the stalagmite: " + out);
                    helper.assertTrue(b == 0.0, "the ship's stone hurt a 1.25-block landing: " + out);
                    for (Deck d : decks) d.pig.discard();
                    helper.succeed();
                });
    }

    /** A static 3x1x3 stone ship with an upward tip (or a stone) on the middle of its top; a pig dropped onto it. */
    private static final class Deck {
        final ServerLevel level;
        final BlockPos o;
        final Rig rig;
        final boolean point;
        Mob pig;

        Deck(GameTestHelper helper, int lane, boolean point) {
            this.level = helper.getLevel();
            this.point = point;
            this.o = ShipCollisionTests.origin(helper, ShipCollisionTests.AWAY + 3072 + (230 + lane) * 256);
            for (int cx = (o.getX() - 16) >> 4; cx <= (o.getX() + 32) >> 4; cx++) {
                for (int cz = (o.getZ() - 16) >> 4; cz <= (o.getZ() + 32) >> 4; cz++) {
                    level.setChunkForced(cx, cz, true);
                    level.getChunk(cx, cz);
                }
            }
            Set<BlockPos> blocks = new LinkedHashSet<>(fillSet(level, o.offset(0, 1, 0), o.offset(2, 1, 2), Blocks.STONE.defaultBlockState()));
            BlockPos top = o.offset(1, 2, 1);
            level.setBlock(top, point ? upwardDripstone() : Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            blocks.add(top);
            this.rig = Rig.build(helper, blocks, Blocks.STONE, false, point ? 9 : 10);
            if (rig != null) helper.onEachTick(rig::record);
        }

        void dropPig() {
            double top = o.getY() + 2 + (point ? 11.0 / 16.0 : 1.0);
            pig = pig(level, new Vec3(o.getX() + 1.5, top + 1.25, o.getZ() + 1.5), false);
        }
    }

    /** One floating 3x3x3 stone ship, with an upward dripstone on top or without, and the pig hovering above it. */
    private static final class Side {
        final ServerLevel level;
        final BlockPos o;
        final Rig rig;
        final double speed;
        Mob pig;

        Side(GameTestHelper helper, int lane, boolean point, double speed) {
            this.level = helper.getLevel();
            this.speed = speed;
            this.o = ShipCollisionTests.origin(helper, ShipCollisionTests.AWAY + 3072 + (230 + lane) * 256);
            for (int cx = (o.getX() - 16) >> 4; cx <= (o.getX() + 32) >> 4; cx++) {
                for (int cz = (o.getZ() - 16) >> 4; cz <= (o.getZ() + 32) >> 4; cz++) {
                    level.setChunkForced(cx, cz, true);
                    level.getChunk(cx, cz);
                }
            }
            Set<BlockPos> blocks = new LinkedHashSet<>(fillSet(level, o.offset(0, 1, 0), o.offset(2, 3, 2), Blocks.STONE.defaultBlockState()));
            BlockPos top = o.offset(1, 4, 1);
            level.setBlock(top, point ? upwardDripstone() : Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            blocks.add(top);
            this.rig = Rig.build(helper, blocks, Blocks.STONE, true, point ? 27 : 28);
            if (rig != null) helper.onEachTick(rig::record);
        }

        void spawnPig() {
            pig = pig(level, new Vec3(o.getX() + 1.5, o.getY() + 8.0, o.getZ() + 1.5), true);
        }
    }

    // ------------------------------------------------------------------
    // Rigs
    // ------------------------------------------------------------------

    private static BlockState upwardDripstone() {
        return Blocks.POINTED_DRIPSTONE.defaultBlockState()
                .setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.UP)
                .setValue(PointedDripstoneBlock.THICKNESS, DripstoneThickness.TIP);
    }

    /** A stone floor with a 3x3 field of upward dripstone on it (or bare stone). */
    private static void field(ServerLevel level, BlockPos o, boolean points) {
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-2, -1, -2), o.offset(2, -1, 2))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        if (!points) return;
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-1, 0, -1), o.offset(1, 0, 1))) {
            level.setBlock(pos, upwardDripstone(), Block.UPDATE_CLIENTS);
        }
    }

    /** A stone floor with a single upward tip in its middle (or bare stone). */
    private static void single(ServerLevel level, BlockPos o, boolean tip) {
        for (BlockPos pos : BlockPos.betweenClosed(o.offset(-3, -1, -2), o.offset(2, -1, 2))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        if (tip) level.setBlock(o, upwardDripstone(), Block.UPDATE_CLIENTS);
    }

    /** A lane of its own, clear of the other suites' (WaterLandingTests use 180-184). */
    private static BlockPos lane(GameTestHelper helper, int lane) {
        ServerLevel level = helper.getLevel();
        BlockPos plot = helper.absolutePos(BlockPos.ZERO);
        int groundTop = level.getMinBuildHeight() + 4;
        BlockPos o = new BlockPos(plot.getX() + 8, groundTop, plot.getZ() + 4096 + 3072 + (240 + lane) * 256);
        for (int cx = (o.getX() - 8) >> 4; cx <= (o.getX() + 16) >> 4; cx++) {
            for (int cz = (o.getZ() - 8) >> 4; cz <= (o.getZ() + 16) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
        return o;
    }

    private static boolean ticking(ServerLevel level, BlockPos o) {
        return level.isPositionEntityTicking(o.above(2)) && level.isPositionEntityTicking(o.above(20));
    }

    private static boolean landed(LivingEntity pig, BlockPos o) {
        return pig == null || !pig.isAlive() || (pig.onGround() && pig.getY() < o.getY() + 1.5);
    }

    private static double lost(LivingEntity pig) {
        return pig == null ? 0.0 : pig.getMaxHealth() - pig.getHealth();
    }

    private static Mob pig(ServerLevel level, Vec3 at, boolean hover) {
        Mob pig = EntityType.PIG.create(level);
        if (pig == null) throw new IllegalStateException("no pig");
        pig.moveTo(at.x, at.y, at.z, -90.0f, 0.0f);
        pig.goalSelector.removeAllGoals(g -> true);
        if (hover) {
            pig.setNoGravity(true);
            pig.setNoAi(true);
        }
        pig.setPersistenceRequired();
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
        pig.setHealth(HEALTH);
        level.addFreshEntity(pig);
        return pig;
    }
}
