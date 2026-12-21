package net.camacraft.fullstop.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.camacraft.fullstop.common.compat.trials.TrialsMace;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * A mace smash that lands spares the smasher the fall, as in vanilla 1.21 (2.0.17, {@code maceSmashSparesTheFall},
 * {@link TrialsMace}). Only with Trials Chambers on the runtime ({@code -PmaceTests}).
 *
 * <p>Each case is a player the test moves as its client would (vanilla's fall: the move, then {@code (v - 0.08) x 0.98}),
 * one position a server tick, beside a husk it never lands on; the player can be hurt (a fake player can't), has 1000
 * health, and what its landing cost is the health it lost. A striker hits the husk once its feet are 0.65 blocks over
 * the husk's head (2.6 over the floor). After a smash Full Stop spared, an "obedient" player stops falling as the
 * server's motion packet tells its client (0.01 upward); a "late" one never hears and lands at its fall's speed.</p>
 * <ul>
 *   <li>a miss from 10 blocks (the mace held, never swung) and an iron sword's critical hit from 10 blocks cost the
 *   same, a plain 10-block landing;</li>
 *   <li>a smash from 10 and from 40 blocks costs nothing, obedient or late;</li>
 *   <li>the next fall of a smasher (10 blocks, no hit) costs the plain landing again;</li>
 *   <li>a smash against a husk on a 10-block pillar after a 10-block fall: the drop from the blow to the floor is
 *   billed, about a plain drop from there, far under the whole fall's;</li>
 *   <li>a smash in elytra flight is no smash for the fall: billed;</li>
 *   <li>Wind Burst: the bounce's fall is billed as a plain drop from the top of the bounce;</li>
 *   <li>with the switch off a smash from 10 blocks costs the plain 10-block landing (2.0.16).</li>
 * </ul>
 * {@code gradlew runGameTestServer -PshipTests -PmaceTests -PtestOnly=MaceSmashLandingTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class MaceSmashLandingTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLAT = "flat_48x8x48";
    private static final String BATCH = "fullstop_mace_smash_landing";
    private static final int TIMEOUT = 1200;
    private static final float HEALTH = 1000.0f;
    private static final int SPACING = 5;
    private static final ResourceLocation MACE = new ResourceLocation("trials", "mace");
    /** A striker hits once its feet are this far over the block the husk stands on (0.65 over the husk's head). */
    private static final double STRIKE_HEIGHT = 2.6;
    /** The pillar of the "high" cases. */
    private static final int PILLAR = 10;
    /** Trials Chambers' Wind Burst I launch for the smasher: (4 + 3 x level) x 0.15 blocks a tick. */
    private static final double WIND_BURST_LAUNCH = 7 * 0.15;
    /** With the environment variable FULLSTOP_SMASH_TRACE set: one case's player and its capability every tick. */
    private static final boolean TRACE = System.getenv("FULLSTOP_SMASH_TRACE") != null;

    private MaceSmashLandingTests() {
    }

    /** A fake player that can be hurt (Forge's is invulnerable). */
    private static final class Faller extends FakePlayer {
        Faller(ServerLevel level, String name) {
            super(level, new GameProfile(UUID.nameUUIDFromBytes(("fullstop-smash-landing-" + name).getBytes()), "[FS " + name + "]"));
            // a player can't be hurt for its first 60 ticks (spawnInvulnerableTime), which only its own tick counts down
            ObfuscationReflectionHelper.setPrivateValue(ServerPlayer.class, this, 0, "f_8921_");
        }

        @Override
        public boolean isInvulnerableTo(DamageSource source) {
            return false;
        }
    }

    private enum Weapon { NONE, MACE, MACE_WIND_BURST, SWORD }

    /** One falling player: where it starts over the floor, what it holds, whether it strikes, and how its client behaves. */
    private static final class Case {
        final String name;
        final double height;
        final Weapon weapon;
        final boolean strikes;
        final boolean obedient;
        final boolean gliding;
        final int pillar;
        final boolean fallsAgain;

        Faller player;
        Mob husk;
        double floor;
        double vy;
        boolean struck;
        boolean spared;
        boolean landed;
        int sinceLanding;
        boolean done;
        double strikeY = Double.NaN;
        double top;
        float healthAtStart;
        double billed = Double.NaN;
        /** The first landing's bill, for a case that falls again. */
        double firstBilled = Double.NaN;
        boolean second;

        Case(String name, double height, Weapon weapon, boolean strikes, boolean obedient, boolean gliding, int pillar, boolean fallsAgain) {
            this.name = name;
            this.height = height;
            this.weapon = weapon;
            this.strikes = strikes;
            this.obedient = obedient;
            this.gliding = gliding;
            this.pillar = pillar;
            this.fallsAgain = fallsAgain;
        }
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aSmashThatLandsSparesTheSmashersFall(GameTestHelper helper) {
        if (!ModList.get().isLoaded("trials")) {
            LOGGER.warn("[FullStop gametest] Trials Chambers isn't on the runtime (gradlew runGameTestServer -PshipTests -PmaceTests):"
                    + " the mace smash landing test is skipped");
            helper.succeed();
            return;
        }
        // the top of a Wind Burst I bounce over the strike, for the plain drop it is compared with
        double bounce = 0;
        for (double v = WIND_BURST_LAUNCH; v > 0; v = (v - 0.08) * 0.98) bounce += v;
        double bounceTop = STRIKE_HEIGHT + bounce;

        List<Case> first = new ArrayList<>();
        first.add(new Case("miss 10", 10, Weapon.MACE, false, true, false, 0, false));
        first.add(new Case("sword 10", 10, Weapon.SWORD, true, true, false, 0, false));
        first.add(new Case("smash 10", 10, Weapon.MACE, true, true, false, 0, true));
        first.add(new Case("smash 40", 40, Weapon.MACE, true, true, false, 0, false));
        first.add(new Case("smash 10 late", 10, Weapon.MACE, true, false, false, 0, false));
        first.add(new Case("smash 40 late", 40, Weapon.MACE, true, false, false, 0, false));
        first.add(new Case("smash 10 gliding", 10, Weapon.MACE, true, true, true, 0, false));
        first.add(new Case("smash 10 wind burst", 10, Weapon.MACE_WIND_BURST, true, true, false, 0, false));
        first.add(new Case("drop bounce top", bounceTop, Weapon.NONE, false, true, false, 0, false));
        first.add(new Case("smash high", PILLAR + 10 + STRIKE_HEIGHT, Weapon.MACE, true, true, false, PILLAR, false));
        first.add(new Case("smash high late", PILLAR + 10 + STRIKE_HEIGHT, Weapon.MACE, true, false, false, PILLAR, false));
        first.add(new Case("drop from high blow", PILLAR + STRIKE_HEIGHT, Weapon.NONE, false, true, false, 0, false));
        first.add(new Case("miss high", PILLAR + 10 + STRIKE_HEIGHT, Weapon.MACE, false, true, false, 0, false));
        List<Case> off = new ArrayList<>();
        off.add(new Case("switch off: smash 10", 10, Weapon.MACE, true, true, false, 0, false));
        off.add(new Case("switch off: miss 10", 10, Weapon.MACE, false, true, false, 0, false));

        ServerLevel level = helper.getLevel();
        BlockPos o = FallTableTests.lane(helper, 94);
        int width = Math.max(first.size(), off.size()) * SPACING + 4;
        for (int cx = (o.getX() - 16) >> 4; cx <= (o.getX() + width + 16) >> 4; cx++) {
            for (int cz = (o.getZ() - 16) >> 4; cz <= (o.getZ() + 16) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, -3, -3), o.offset(width, -1, 3))) {
            level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, 0, -3), o.offset(width, 48, 3))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }

        List<Case>[] running = new List[]{null};
        boolean[] offStarted = {false};
        boolean[] finished = {false};
        helper.onEachTick(() -> {
            if (running[0] == null) return;
            for (Case c : running[0]) tick(level, c);
        });
        FallTableTests.whenTicking(helper, o)
                .thenExecute(() -> {
                    for (int i = 0; i < first.size(); i++) place(level, o, i, first.get(i));
                })
                // the husks' attributes and the lane's entities settle
                .thenExecuteAfter(5, () -> {
                    FullStopConfig.SERVER.debugImpactLog.set(true);
                    running[0] = first;
                })
                .thenWaitUntil(() -> {
                    for (Case c : first) helper.assertTrue(c.done, c.name + " hasn't landed yet");
                })
                .thenExecute(() -> {
                    running[0] = null;
                    for (Case c : first) remove(level, c);
                    FullStopConfig.SERVER.maceSmashSparesTheFall.set(false);
                    offStarted[0] = true;
                    for (int i = 0; i < off.size(); i++) place(level, o, i, off.get(i));
                })
                .thenExecuteAfter(5, () -> running[0] = off)
                .thenWaitUntil(() -> {
                    for (Case c : off) helper.assertTrue(c.done, c.name + " hasn't landed yet");
                })
                .thenExecute(() -> {
                    running[0] = null;
                    FullStopConfig.SERVER.maceSmashSparesTheFall.set(true);
                    FullStopConfig.SERVER.debugImpactLog.set(false);
                    finished[0] = true;
                    for (Case c : off) remove(level, c);
                    List<String> lines = new ArrayList<>();
                    for (Case c : first) lines.add(line(c));
                    for (Case c : off) lines.add(line(c));
                    LOGGER.info("[FullStop gametest] the smasher's landing (bounce top {} over the floor):\n  {}",
                            String.format(Locale.ROOT, "%.2f", bounceTop), String.join("\n  ", lines));

                    List<String> problems = new ArrayList<>();
                    double plain10 = by(first, "miss 10").billed;
                    if (!(plain10 >= 3.0)) problems.add("a plain 10-block landing cost only " + plain10 + ": the test's players aren't billed");
                    near(problems, by(first, "sword 10"), plain10, 0.05, "a sword's critical hit changed the landing");
                    for (String name : new String[]{"smash 10", "smash 40", "smash 10 late", "smash 40 late"}) {
                        Case c = by(first, name);
                        if (!c.struck || !c.spared) problems.add(name + ": the smash wasn't counted (struck " + c.struck + ", spared " + c.spared + ")");
                        double cost = c.fallsAgain ? c.firstBilled : c.billed;
                        if (!(cost < 0.01)) problems.add(name + ": the landing after the smash cost " + cost);
                    }
                    near(problems, by(first, "smash 10"), plain10, 0.05, "the fall after a smash isn't billed as a plain one");
                    Case glide = by(first, "smash 10 gliding");
                    if (glide.spared) problems.add("a smash in elytra flight spared the fall");
                    if (!(glide.billed >= 1.0)) problems.add("a gliding smasher's landing cost " + glide.billed);
                    Case wind = by(first, "smash 10 wind burst");
                    double bounceDrop = by(first, "drop bounce top").billed;
                    if (!wind.spared) problems.add("the Wind Burst smash wasn't counted");
                    if (!(wind.top > wind.strikeY + 4.0)) problems.add("the Wind Burst smasher didn't bounce: top " + wind.top + ", struck at " + wind.strikeY);
                    if (!(bounceDrop >= 1.0)) problems.add("a plain drop from the bounce's top cost " + bounceDrop);
                    // the strike comes up to a tick's fall under 2.6, so the bounce tops out up to a block lower
                    if (!(wind.billed >= 1.0 && wind.billed <= bounceDrop + 0.05 && wind.billed >= bounceDrop - 1.6)) {
                        problems.add("the landing after a Wind Burst bounce cost " + wind.billed + ", a plain drop from its top " + bounceDrop);
                    }
                    double fromBlow = by(first, "drop from high blow").billed;
                    double whole = by(first, "miss high").billed;
                    for (String name : new String[]{"smash high", "smash high late"}) {
                        Case c = by(first, name);
                        if (!c.spared) problems.add(name + ": the smash wasn't counted");
                        // struck up to a tick's fall under the pillar's 2.6: up to 1.2 blocks less to drop
                        if (!(c.billed >= fromBlow - 1.8 && c.billed <= fromBlow + 0.3)) {
                            problems.add(name + ": the drop from the blow cost " + c.billed + ", a plain drop from there " + fromBlow);
                        }
                        if (!(c.billed < whole - 5.0)) problems.add(name + ": " + c.billed + " is not far under the whole fall's " + whole);
                    }
                    Case offSmash = by(off, "switch off: smash 10");
                    double offPlain = by(off, "switch off: miss 10").billed;
                    if (offSmash.spared) problems.add("the switch didn't switch the forgiveness off");
                    near(problems, offSmash, offPlain, 0.05, "with the switch off a smasher's landing isn't the plain one");
                    if (Math.abs(offPlain - plain10) > 0.05) problems.add("a plain landing differs between the passes: " + plain10 + " and " + offPlain);
                    helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                })
                .thenSucceed();
        // whatever happens, the switch goes back on
        helper.onEachTick(() -> {
            if (offStarted[0] && !finished[0] && helper.getTick() > TIMEOUT - 5) FullStopConfig.SERVER.maceSmashSparesTheFall.set(true);
        });
    }

    private static void near(List<String> problems, Case c, double expected, double tolerance, String what) {
        if (!(Math.abs(c.billed - expected) <= tolerance)) problems.add(what + ": " + c.name + " cost " + c.billed + ", expected " + expected);
    }

    private static Case by(List<Case> cases, String name) {
        for (Case c : cases) if (c.name.equals(name)) return c;
        throw new IllegalArgumentException(name);
    }

    private static String line(Case c) {
        return String.format(Locale.ROOT, "%s: from %.2f blocks, %s%s%s, landing cost %.2f%s", c.name, c.height,
                c.struck ? String.format(Locale.ROOT, "struck at %.2f over the floor", c.strikeY - c.floor) : "no hit",
                c.struck ? (c.spared ? ", fall spared" : ", fall not spared") : "",
                c.struck && c.spared ? (c.obedient ? " (client stopped)" : " (client never heard)") : "",
                c.fallsAgain ? c.firstBilled : c.billed,
                c.fallsAgain ? String.format(Locale.ROOT, ", its next 10-block fall %.2f", c.billed) : "");
    }

    private static void place(ServerLevel level, BlockPos o, int index, Case c) {
        double x = o.getX() + index * SPACING + 0.5;
        double z = o.getZ() + 0.5;
        c.floor = o.getY();
        if (c.strikes) {
            for (int y = 0; y < c.pillar; y++) level.setBlock(BlockPos.containing(x, c.floor + y, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            Mob husk = EntityType.HUSK.create(level);
            if (husk == null) throw new IllegalStateException("no husk");
            husk.moveTo(x, c.floor + c.pillar, z, 0.0f, 0.0f);
            husk.setNoAi(true);
            husk.setPersistenceRequired();
            husk.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
            husk.setHealth(HEALTH);
            level.addFreshEntity(husk);
            c.husk = husk;
        }
        Faller player = new Faller(level, c.name);
        // 1.4 blocks beside the husk and its pillar: it falls past them and lands on the floor
        player.moveTo(x + 1.4, c.floor + c.height, z, 90.0f, 60.0f);
        player.setDeltaMovement(0, 0, 0);
        player.setOnGround(false);
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
        player.setHealth(HEALTH);
        ItemStack held = switch (c.weapon) {
            case NONE -> ItemStack.EMPTY;
            case SWORD -> new ItemStack(Items.IRON_SWORD);
            default -> {
                Item mace = ForgeRegistries.ITEMS.getValue(MACE);
                if (mace == null || mace == Items.AIR) throw new IllegalStateException("no trials:mace");
                ItemStack stack = new ItemStack(mace);
                if (c.weapon == Weapon.MACE_WIND_BURST) {
                    Enchantment wind = ForgeRegistries.ENCHANTMENTS.getValue(new ResourceLocation("trials", "wind_burst"));
                    if (wind == null) throw new IllegalStateException("no trials:wind_burst");
                    stack.enchant(wind, 1);
                }
                yield stack;
            }
        };
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        // the fake player never ticks, so its held item's attack damage is put in its base value
        double weapon = 0;
        for (AttributeModifier m : held.getAttributeModifiers(EquipmentSlot.MAINHAND).get(Attributes.ATTACK_DAMAGE)) {
            if (m.getOperation() == AttributeModifier.Operation.ADDITION) weapon += m.getAmount();
        }
        player.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1.0 + weapon);
        if (c.gliding) player.startFallFlying();
        level.addFreshEntity(player);
        c.player = player;
        c.healthAtStart = player.getHealth();
        c.top = player.getY();
    }

    private static void remove(ServerLevel level, Case c) {
        if (c.player != null) c.player.discard();
        if (c.husk != null) c.husk.discard();
        if (c.strikes && c.pillar > 0) {
            for (int y = 0; y < c.pillar; y++) {
                level.setBlock(BlockPos.containing(c.husk.getX(), c.floor + y, c.husk.getZ()), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    /** One client tick of the case's player, run after the server's tick has measured the last one. */
    private static void tick(ServerLevel level, Case c) {
        if (c.done) return;
        Faller p = c.player;
        if (TRACE && c.name.equals("miss 10")) {
            FullStopCapability cap = FullStopCapability.grabCapability(p);
            LOGGER.info("[FullStop gametest] trace {}: y {} tick {} onGround {} health {} | cap {} v {} stop {} immune {} jumped {} fresh {} lastTick {} claims {} alive {} removed {}",
                    c.name, String.format(Locale.ROOT, "%.2f", p.getY() - c.floor), p.tickCount, p.onGround(), p.getHealth(), cap != null,
                    cap == null ? null : cap.getCurrentScaledVelocity(), cap == null ? null : cap.getVerticalStoppingForce(),
                    cap == null ? null : cap.getIsDamageImmune(), cap == null ? null : cap.jumpedLately(), cap == null ? null : cap.hasFreshSample(),
                    cap == null ? null : cap.getLastTick(), cap == null ? null : cap.getClaims(), p.isAlive(), p.isRemoved());
        }
        // the player never ticks itself (the level counts its ticks): its hurt cooldown is moved here
        p.invulnerableTime = 0;
        if (c.landed) {
            if (++c.sinceLanding < 8) return;
            double cost = c.healthAtStart - p.getHealth();
            if (c.fallsAgain && !c.second) {
                // up again for a plain 10-block fall, no hit this time
                c.firstBilled = cost;
                c.second = true;
                c.landed = false;
                c.sinceLanding = 0;
                c.vy = 0;
                c.healthAtStart = p.getHealth();
                p.setPos(p.getX(), c.floor + 10, p.getZ());
                p.setOnGround(false);
                p.verticalCollision = false;
                p.verticalCollisionBelow = false;
                p.fallDistance = 0;
                return;
            }
            c.billed = cost;
            c.done = true;
            return;
        }
        double y = p.getY() + c.vy;
        boolean lands = y <= c.floor;
        if (lands) y = c.floor;
        if (c.vy < 0) p.fallDistance += (float) (p.getY() - y);
        p.setPos(p.getX(), y, p.getZ());
        p.setDeltaMovement(0, c.vy, 0);
        c.top = Math.max(c.top, y);
        if (lands) {
            p.setOnGround(true);
            p.verticalCollision = true;
            p.verticalCollisionBelow = true;
            p.fallDistance = 0;
            c.landed = true;
            return;
        }
        c.vy = (c.vy - 0.08) * 0.98;
        if (c.strikes && !c.struck && !c.second && y - (c.floor + c.pillar) <= STRIKE_HEIGHT) {
            int sparedBefore = TrialsMace.fallsSpared;
            setAttackStrengthTicker(p, 200);
            p.setSprinting(false);
            p.attack(c.husk);
            c.struck = true;
            c.strikeY = y;
            c.spared = TrialsMace.fallsSpared > sparedBefore;
            boolean smash = c.weapon == Weapon.MACE || c.weapon == Weapon.MACE_WIND_BURST;
            if (smash && c.weapon == Weapon.MACE_WIND_BURST) {
                // Trials Chambers' own packet: a falling smasher's vertical speed becomes the launch
                c.vy = WIND_BURST_LAUNCH;
            } else if (c.spared && c.obedient) {
                // Full Stop's motion packet, heard at once
                c.vy = 0.01;
            }
        }
    }

    private static Field attackStrengthTicker;

    private static void setAttackStrengthTicker(LivingEntity body, int ticks) {
        try {
            if (attackStrengthTicker == null) {
                attackStrengthTicker = ObfuscationReflectionHelper.findField(LivingEntity.class, "f_20922_");
            }
            attackStrengthTicker.setInt(body, ticks);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
