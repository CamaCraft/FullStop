package net.camacraft.fullstop.gametest;

import com.mojang.logging.LogUtils;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.server.physics.hazard.StonecutterHazard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The stonecutter's saw cuts what stands on it (2.0.11, {@link StonecutterHazard}; mixin {@code StonecutterSawMixin}):
 * a villager stood on the blade of a cutter facing north loses health over three seconds, is slowed and carries the
 * configured effects (the list set here to Weakness and an effect of a mod that isn't installed, which is skipped); a
 * chicken on the cutter's edge, clear of the blade, loses nothing; the same on a cutter facing east, where the blade
 * runs the other way; a villager with 1 health dies of it with the saw's own message and no speed; with the switch off
 * nothing is cut; and the blade's geometry itself ({@code onBlade}). 2.0.12: the saw's effects show no particles (no
 * swirls) but their icon. Opt-in with the rest of FullStop's game tests:
 * {@code gradlew runGameTestServer -PshipTests -PtestOnly=StonecutterTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class StonecutterTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLAT = "flat_48x8x48";
    private static final String BATCH = "fullstop_stonecutter";
    /** The switch-off test has a batch of its own: it flips the server config, and a batch's tests run at once. */
    private static final String BATCH_OFF = "fullstop_stonecutter_off";
    private static final int TIMEOUT = 400;
    private static final List<String> EFFECTS = List.of("minecraft:weakness:0:200", "nosuchmod:nothing:1:100", "broken");

    /** The death message of each body as it died, by its id. */
    private static final Map<UUID, Component> MESSAGES = new ConcurrentHashMap<>();
    private static boolean listening;

    private StonecutterTests() {
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aVillagerOnTheBladeIsCutSlowedAndGivenTheEffects(GameTestHelper helper) {
        withEffects(EFFECTS);
        stand(helper, 0, Direction.NORTH, EntityType.VILLAGER, 0.5, 0.5, 20.0f, 60, villager -> {
            double lost = villager.getMaxHealth() - villager.getHealth();
            LOGGER.info("[FullStop gametest] a villager on the saw for 3 s: {} lost, slowness {}, weakness {}", round(lost),
                    villager.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), villager.hasEffect(MobEffects.WEAKNESS));
            helper.assertTrue(lost >= 3.0, String.format(Locale.ROOT, "three seconds on the saw cost only %.1f (1 a cut, a cut every 10 ticks)", lost));
            helper.assertTrue(lost <= 8.0, String.format(Locale.ROOT, "three seconds on the saw cost %.1f: it cuts too often", lost));
            helper.assertTrue(villager.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "the saw didn't slow the villager");
            helper.assertTrue(villager.hasEffect(MobEffects.WEAKNESS), "the configured Weakness wasn't given");
            // 2.0.12: the saw's effects show no particles (no swirls) but keep their icon
            net.minecraft.world.effect.MobEffectInstance weakness = villager.getEffect(MobEffects.WEAKNESS);
            LOGGER.info("[FullStop gametest] the saw's Weakness: particles {}, icon {}", weakness.isVisible(), weakness.showIcon());
            helper.assertTrue(!weakness.isVisible(), "the saw's Weakness shows particles");
            helper.assertTrue(weakness.showIcon(), "the saw's Weakness lost its icon");
        });
    }

    /** A chicken (0.4 wide) 0.35 blocks off the saw's line: its box ends 0.15 before the blade's strip. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aChickenOnTheCuttersEdgeIsNotCut(GameTestHelper helper) {
        stand(helper, 1, Direction.NORTH, EntityType.CHICKEN, 0.5, 0.15, 20.0f, 60, chicken -> {
            double lost = chicken.getMaxHealth() - chicken.getHealth();
            LOGGER.info("[FullStop gametest] a chicken on the cutter's edge for 3 s: {} lost", round(lost));
            helper.assertTrue(lost == 0.0, String.format(Locale.ROOT, "the cutter's edge cut the chicken: %.1f lost", lost));
            helper.assertTrue(!chicken.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "the cutter's edge slowed the chicken");
        });
    }

    /** Facing east the saw runs along z: a chicken off the line in x is clear, one on it is cut. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void theBladeFollowsTheCuttersFacing(GameTestHelper helper) {
        stand(helper, 2, Direction.EAST, EntityType.CHICKEN, 0.15, 0.5, 20.0f, 60, chicken -> {
            double lost = chicken.getMaxHealth() - chicken.getHealth();
            LOGGER.info("[FullStop gametest] a chicken beside an east-facing saw for 3 s: {} lost", round(lost));
            helper.assertTrue(lost == 0.0, String.format(Locale.ROOT, "beside the east-facing blade the chicken was cut: %.1f lost", lost));
        });
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aChickenOnAnEastFacingBladeIsCut(GameTestHelper helper) {
        stand(helper, 3, Direction.EAST, EntityType.CHICKEN, 0.5, 0.5, 20.0f, 60, chicken -> {
            double lost = chicken.getMaxHealth() - chicken.getHealth();
            LOGGER.info("[FullStop gametest] a chicken on an east-facing saw for 3 s: {} lost", round(lost));
            helper.assertTrue(lost >= 3.0, String.format(Locale.ROOT, "the east-facing blade cut the chicken only %.1f", lost));
        });
    }

    /** The saw's death: its own message, without a speed (the body stood on it; nothing slammed). */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aVillagerCutToDeathHasTheSawsMessage(GameTestHelper helper) {
        listen();
        stand(helper, 4, Direction.NORTH, EntityType.VILLAGER, 0.5, 0.5, 1.0f, 60, villager -> {
            Component message = MESSAGES.remove(villager.getUUID());
            helper.assertTrue(message != null, "the villager with 1 health is still alive after 3 s on the saw");
            String text = message.getString();
            LOGGER.info("[FullStop gametest] cut to death: \"{}\" ({})", text, key(message));
            helper.assertTrue(key(message).equals("death.attack.fullstop.stonecutter"), "not the saw's message: " + key(message));
            helper.assertTrue(!text.contains("(going "), "a body standing on the saw died with a speed: " + text);
        });
    }

    @GameTest(template = FLAT, batch = BATCH_OFF, timeoutTicks = TIMEOUT)
    public static void withTheSwitchOffTheSawCutsNothing(GameTestHelper helper) {
        FullStopConfig.SERVER.stonecutterHazard.set(false);
        stand(helper, 5, Direction.NORTH, EntityType.VILLAGER, 0.5, 0.5, 20.0f, 40, villager -> {
            FullStopConfig.SERVER.stonecutterHazard.set(true);
            double lost = villager.getMaxHealth() - villager.getHealth();
            helper.assertTrue(lost == 0.0, String.format(Locale.ROOT, "with the switch off the saw cut %.1f", lost));
        });
    }

    /** The geometry alone: where a box must be to meet the blade. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = 40)
    public static void theBladeIsTheStripAcrossTheMiddleOfTheTop(GameTestHelper helper) {
        BlockPos pos = new BlockPos(100, 64, 100);
        BlockState north = Blocks.STONECUTTER.defaultBlockState().setValue(StonecutterBlock.FACING, Direction.NORTH);
        BlockState east = Blocks.STONECUTTER.defaultBlockState().setValue(StonecutterBlock.FACING, Direction.EAST);
        double top = 64 + 9.0 / 16.0;
        AABB centre = box(100.5, top, 100.5, 0.6, 1.95);
        helper.assertTrue(StonecutterHazard.onBlade(north, pos, centre), "a player's box on the middle of a north-facing cutter misses the blade");
        helper.assertTrue(StonecutterHazard.onBlade(east, pos, centre), "a player's box on the middle of an east-facing cutter misses the blade");
        helper.assertTrue(!StonecutterHazard.onBlade(north, pos, box(100.5, top, 100.1, 0.6, 1.95)), "a box at the north edge meets a north-facing blade");
        helper.assertTrue(StonecutterHazard.onBlade(east, pos, box(100.5, top, 100.1, 0.6, 1.95)), "a box at the north edge misses an east-facing blade (which runs along z)");
        helper.assertTrue(!StonecutterHazard.onBlade(east, pos, box(100.1, top, 100.5, 0.6, 1.95)), "a box at the west edge meets an east-facing blade");
        helper.assertTrue(!StonecutterHazard.onBlade(north, pos, box(100.5, 65.0, 100.5, 0.6, 1.95)), "a box standing a block higher (on a neighbour) meets the blade");
        helper.assertTrue(!StonecutterHazard.onBlade(north, pos, box(100.5, 64.0, 100.5, 0.6, 1.95)), "a box with its feet under the cutter's top meets the blade");
        helper.assertTrue(StonecutterHazard.onBlade(north, pos, box(100.5, top + 0.3, 100.5, 0.6, 1.95)), "a box hopping 0.3 over the top (still within the blade's height) misses the blade");
        helper.succeed();
    }

    // ------------------------------------------------------------------
    // Rigs
    // ------------------------------------------------------------------

    private static AABB box(double x, double feetY, double z, double width, double height) {
        return new AABB(x - width / 2, feetY, z - width / 2, x + width / 2, feetY + height, z + width / 2);
    }

    private static void withEffects(List<String> effects) {
        FullStopConfig.SERVER.stonecutterEffects.set(effects);
        StonecutterHazard.reset();
    }

    private static synchronized void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, false, LivingDeathEvent.class, event -> {
            if (!event.getEntity().level().isClientSide) {
                MESSAGES.put(event.getEntity().getUUID(), event.getEntity().getCombatTracker().getDeathMessage());
            }
        });
    }

    /**
     * A body of {@code type} stood on a stonecutter facing {@code facing} at ({@code dx}, {@code dz}) within its block,
     * with {@code health}; {@code check} after {@code ticks}.
     */
    private static void stand(GameTestHelper helper, int laneIndex, Direction facing, EntityType<? extends Mob> type,
                              double dx, double dz, float health, int ticks, Consumer<LivingEntity> check) {
        ServerLevel level = helper.getLevel();
        BlockPos o = FallTableTests.lane(helper, 60 + laneIndex);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, -2, -3), o.offset(3, -1, 3))) {
            level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, 0, -3), o.offset(3, 4, 3))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        // the cutter at o, its top at o.y + 9/16; walls of glass round it so the body can't step off
        level.setBlock(o, Blocks.STONECUTTER.defaultBlockState().setValue(StonecutterBlock.FACING, facing), Block.UPDATE_ALL);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-1, 0, -1), o.offset(1, 2, 1))) {
            if (p.getX() != o.getX() || p.getZ() != o.getZ()) level.setBlock(p, Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
        }
        Mob[] body = new Mob[1];
        FallTableTests.whenTicking(helper, o)
                .thenExecute(() -> {
                    Mob mob = type.create(level);
                    if (mob == null) throw new IllegalStateException("no " + type);
                    mob.moveTo(o.getX() + dx, o.getY() + 9.0 / 16.0, o.getZ() + dz, 0.0f, 0.0f);
                    mob.goalSelector.removeAllGoals(g -> true);
                    if (mob instanceof net.minecraft.world.entity.npc.Villager villager) villager.getBrain().removeAllBehaviors();
                    mob.setPersistenceRequired();
                    mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20.0);
                    mob.setHealth(health);
                    mob.setCustomName(Component.literal("Saw Test " + laneIndex));
                    level.addFreshEntity(mob);
                    body[0] = mob;
                })
                .thenExecuteAfter(ticks, () -> {
                    Mob mob = body[0];
                    LOGGER.info("[FullStop gametest] lane {}: {} at ({}, {}) after {} ticks: y {} health {}", laneIndex,
                            type.toShortString(), dx, dz, ticks, round(mob.getY() - o.getY()), round(mob.getHealth()));
                    try {
                        check.accept(mob);
                    } finally {
                        mob.discard();
                    }
                })
                .thenSucceed();
    }

    static String key(Component message) {
        return message.getContents() instanceof TranslatableContents t ? t.getKey() : message.getString();
    }

    static String round(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
