package net.camacraft.fullstop.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.common.compat.trials.TrialsMace;
import net.camacraft.fullstop.common.physics.math.VelocityMath;
import net.camacraft.fullstop.common.registry.ModEnchantments;
import net.camacraft.fullstop.server.events.KineticDamageEventHandler;
import net.camacraft.fullstop.server.physics.damage.KineticProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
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
import java.util.function.Consumer;

/**
 * Kinetic Protection against attacks (2.0.16, {@link KineticProtection}).
 * <ul>
 *   <li>A husk driven at 15 m/s into a villager wearing a full set of Kinetic Protection I to IV (armour stripped of its
 *   armour points, so only the enchantment counts): the hit is its 3 plus Full Stop's speed bonus, and the set takes 16
 *   percent a level of the bonus only. A husk standing beside the villager hits for its 3 with any set. A husk dropped
 *   onto the villager's head: a helmet IV takes 16 percent of the bonus, boots IV nothing.</li>
 *   <li>Trials Chambers' mace (only with {@code -PmaceTests}, which puts the mod on the runtime): a player falling 11
 *   blocks smashes a husk; Kinetic Protection on the helmet takes 8 percent a level of the smash's fall bonus (Density's
 *   included), never the mace's own damage or vanilla's critical; Breach still strips armour, Protection still works on
 *   the rest, Feather Falling does nothing to a smash.</li>
 * </ul>
 * {@code gradlew runGameTestServer -PshipTests -PmaceTests -PtestOnly=KineticProtectionTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class KineticProtectionTests {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FLAT = "flat_48x8x48";
    private static final String BATCH = "fullstop_kinetic_protection";
    private static final int TIMEOUT = 400;
    private static final float HEALTH = 1000.0f;
    private static final int SPACING = 12;
    /** The husk's charge, blocks a tick (15 m/s). */
    private static final double CHARGE = 0.75;
    private static final float HUSK_DAMAGE = 3.0f;

    private KineticProtectionTests() {
    }

    // ---- a moving attacker -----------------------------------------------------------------------------------------

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aChargingAttackersSpeedBonusIsSoftenedByAFullSet(GameTestHelper helper) {
        int[] levels = {0, 1, 2, 3, 4};
        Consumer<Mob>[] armour = new Consumer[levels.length];
        for (int i = 0; i < levels.length; i++) {
            int level = levels[i];
            armour[i] = v -> fullSet(v, level);
        }
        charge(helper, 90, armour, CHARGE, 0.0, (i, v, lost, bonus, share) -> {
            int level = levels[i];
            double expectedShare = Math.min(0.8, 4 * level * KineticProtection.PER_LEVEL);
            double expected = HUSK_DAMAGE + bonus * (1.0 - expectedShare);
            return String.format(Locale.ROOT, "full set %d: bonus %.2f, share %.2f (expected %.2f), lost %.2f (expected %.2f)",
                    level, bonus, share, expectedShare, lost, expected)
                    + check(bonus > 1.0, "no speed bonus at 15 m/s")
                    + check(Math.abs(share - expectedShare) < 1e-6, "wrong share")
                    + check(Math.abs(lost - expected) < 0.05, "lost isn't the husk's 3 plus the softened bonus");
        });
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aStandingAttackersHitIsNotSoftened(GameTestHelper helper) {
        Consumer<Mob>[] armour = new Consumer[]{v -> fullSet((Mob) v, 0), v -> fullSet((Mob) v, 4)};
        charge(helper, 91, armour, 0.0, 0.0, (i, v, lost, bonus, share) ->
                String.format(Locale.ROOT, "standing husk, full set %d: bonus %.2f, lost %.2f", i * 4, bonus, lost)
                        + check(bonus < 0.05, "a standing husk got a speed bonus")
                        + check(Math.abs(lost - HUSK_DAMAGE) < 0.05, "the weapon's own damage was softened"));
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void anAttackerFromAboveMeetsTheHelmet(GameTestHelper helper) {
        Consumer<Mob>[] armour = new Consumer[]{
                v -> piece((Mob) v, EquipmentSlot.HEAD, 4),
                v -> piece((Mob) v, EquipmentSlot.FEET, 4),
                v -> fullSet((Mob) v, 0)};
        String[] names = {"helmet IV", "boots IV", "none"};
        double[] shares = {4 * KineticProtection.PER_LEVEL, 0.0, 0.0};
        charge(helper, 92, armour, 0.0, 8.0, (i, v, lost, bonus, share) -> {
            double expected = HUSK_DAMAGE + bonus * (1.0 - shares[i]);
            return String.format(Locale.ROOT, "husk dropped onto %s: bonus %.2f, share %.2f, lost %.2f (expected %.2f)",
                    names[i], bonus, share, lost, expected)
                    + check(bonus > 0.5, "no speed bonus for a husk falling onto the head")
                    + check(Math.abs(share - shares[i]) < 1e-6, "wrong share for a blow from above")
                    + check(Math.abs(lost - expected) < 0.05, "lost isn't the husk's 3 plus the softened bonus");
        });
    }

    interface Verdict {
        /** A line for the log, with " PROBLEM: ..." parts appended for whatever is wrong. */
        String judge(int index, Mob victim, double lost, double bonus, double share);
    }

    private static String check(boolean ok, String problem) {
        return ok ? "" : " PROBLEM: " + problem;
    }

    /**
     * One villager per armour setup in lane {@code laneIndex}, and a husk for each: driven along +z at {@code speed}
     * blocks a tick from 8 blocks off (speed 0: standing 1.5 blocks off), or dropped from {@code dropHeight} blocks
     * above the villager. The husk strikes ({@code doHurtTarget}) once it is 2.5 blocks off or less (before Full Stop's
     * own body collision could), and is taken away; the hit's speed bonus is worked out with Full Stop's formula from the
     * approach speed of that tick.
     */
    private static void charge(GameTestHelper helper, int laneIndex, Consumer<Mob>[] armour, double speed, double dropHeight,
                               Verdict verdict) {
        ServerLevel level = helper.getLevel();
        BlockPos o = FallTableTests.lane(helper, laneIndex);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-4, -3, -12), o.offset(armour.length * SPACING + 2, -1, 4))) {
            level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-4, 0, -12), o.offset(armour.length * SPACING + 2, 14, 4))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        int n = armour.length;
        Mob[] victims = new Mob[n];
        Mob[] husks = new Mob[n];
        double[] lost = new double[n];
        double[] bonus = new double[n];
        double[] share = new double[n];
        boolean[] struck = new boolean[n];
        FallTableTests.whenTicking(helper, o)
                .thenExecute(() -> {
                    for (int i = 0; i < n; i++) {
                        Vec3 at = new Vec3(o.getX() + i * SPACING + 0.5, o.getY(), o.getZ() + 0.5);
                        Mob v = EntityType.VILLAGER.create(level);
                        if (v == null) throw new IllegalStateException("no villager");
                        v.moveTo(at.x, at.y, at.z, 180.0f, 0.0f);
                        v.goalSelector.removeAllGoals(g -> true);
                        if (v instanceof Villager vb) vb.getBrain().removeAllBehaviors();
                        v.setPersistenceRequired();
                        v.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
                        v.setHealth(HEALTH);
                        armour[i].accept(v);
                        level.addFreshEntity(v);
                        victims[i] = v;
                        Mob h = EntityType.HUSK.create(level);
                        if (h == null) throw new IllegalStateException("no husk");
                        double z = dropHeight > 0 ? at.z : (speed > 0 ? at.z - 8.0 : at.z - 1.5);
                        double y = at.y + dropHeight;
                        h.moveTo(at.x, y, z, 0.0f, 0.0f);
                        h.goalSelector.removeAllGoals(g -> true);
                        h.targetSelector.removeAllGoals(g -> true);
                        h.setPersistenceRequired();
                        level.addFreshEntity(h);
                        husks[i] = h;
                    }
                })
                .thenWaitUntil(() -> {
                    for (int i = 0; i < n; i++) {
                        if (struck[i]) continue;
                        Mob h = husks[i], v = victims[i];
                        double gap = h.position().distanceTo(v.position());
                        boolean ready = dropHeight > 0 ? h.getY() - v.getY() <= 3.2 && h.tickCount > 2
                                : speed > 0 ? gap <= 2.5 : h.tickCount > 10;
                        if (ready) {
                            double approach = VelocityMath.calculateApproachVelocity(h, v);
                            bonus[i] = KineticDamageEventHandler.calculateNewDamage((float) approach, HUSK_DAMAGE) - HUSK_DAMAGE;
                            share[i] = KineticProtection.ofAttackSpeed(v, h);
                            float before = v.getHealth();
                            h.doHurtTarget(v);
                            lost[i] = before - v.getHealth();
                            struck[i] = true;
                            h.discard();
                        } else if (speed > 0 && dropHeight <= 0) {
                            h.setDeltaMovement(0.0, h.getDeltaMovement().y, speed);
                        }
                    }
                    for (boolean s : struck) helper.assertTrue(s, "not every husk has struck yet");
                })
                .thenExecute(() -> {
                    List<String> lines = new ArrayList<>();
                    List<String> problems = new ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        String line = verdict.judge(i, victims[i], lost[i], bonus[i], share[i]);
                        lines.add(line);
                        if (line.contains("PROBLEM")) problems.add(line);
                        victims[i].discard();
                    }
                    LOGGER.info("[FullStop gametest] Kinetic Protection, lane {}:{}", laneIndex, "\n  " + String.join("\n  ", lines));
                    helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                })
                .thenSucceed();
    }

    /** An armour piece with no armour points (only its enchantments count). */
    private static ItemStack bare(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.getOrCreateTag().put("AttributeModifiers", new ListTag());
        return stack;
    }

    private static void piece(LivingEntity body, EquipmentSlot slot, int kineticProtection) {
        Item item = switch (slot) {
            case HEAD -> Items.DIAMOND_HELMET;
            case CHEST -> Items.DIAMOND_CHESTPLATE;
            case LEGS -> Items.DIAMOND_LEGGINGS;
            default -> Items.DIAMOND_BOOTS;
        };
        ItemStack stack = bare(item);
        if (kineticProtection > 0) stack.enchant(ModEnchantments.KINETIC_PROTECTION.get(), kineticProtection);
        body.setItemSlot(slot, stack);
    }

    private static void fullSet(LivingEntity body, int kineticProtection) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            piece(body, slot, kineticProtection);
        }
    }

    // ---- the mace's smash (Trials Chambers) ------------------------------------------------------------------------

    private static final ResourceLocation MACE = new ResourceLocation("trials", "mace");
    /** The smasher's fall: Trials Chambers adds 0.1 x (11 - 1) = 1.0 to the hit's multiplier, times Density + 1. */
    private static final float FALL = 11.0f;

    /** One smash case: the victim's armour, the mace's enchantments, and the share Kinetic Protection should take. */
    private record Smash(String name, Consumer<Mob> armour, int density, int breach, double share, boolean realArmour) {
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void kineticProtectionSoftensAMaceSmashsFallBonus(GameTestHelper helper) {
        if (!ModList.get().isLoaded("trials")) {
            LOGGER.warn("[FullStop gametest] Trials Chambers isn't on the runtime (gradlew runGameTestServer -PshipTests -PmaceTests):"
                    + " the mace smash test is skipped");
            helper.succeed();
            return;
        }
        double perLevel = net.camacraft.fullstop.FullStopConfig.SERVER.kineticProtectionMaceSmash.get();
        List<Smash> cases = new ArrayList<>();
        for (int level = 0; level <= 4; level++) {
            int l = level;
            cases.add(new Smash("helmet " + level, v -> piece(v, EquipmentSlot.HEAD, l), 0, 0, Math.min(0.8, l * perLevel), false));
        }
        cases.add(new Smash("boots IV", v -> piece(v, EquipmentSlot.FEET, 4), 0, 0, 0.0, false));
        cases.add(new Smash("full set II", v -> fullSet(v, 2), 0, 0, Math.min(0.8, 8 * perLevel), false));
        cases.add(new Smash("full set IV", v -> fullSet(v, 4), 0, 0, Math.min(0.8, 16 * perLevel), false));
        cases.add(new Smash("Density III, no armour", v -> fullSet(v, 0), 3, 0, 0.0, false));
        cases.add(new Smash("Density III, helmet IV", v -> piece(v, EquipmentSlot.HEAD, 4), 3, 0, Math.min(0.8, 4 * perLevel), false));
        // real armour: a plain iron set, the same with Feather Falling IV boots, with Protection IV on the chest, legs and
        // boots, with the helmet's Kinetic Protection IV beside them, and that hit with a Breach IV mace
        cases.add(new Smash("iron", v -> iron(v, 0, false, 0), 0, 0, 0.0, true));
        cases.add(new Smash("iron, Feather Falling IV boots", v -> iron(v, 0, false, 4), 0, 0, 0.0, true));
        cases.add(new Smash("iron, Protection IV x3", v -> iron(v, 0, true, 0), 0, 0, 0.0, true));
        cases.add(new Smash("iron, Protection IV x3, helmet KP IV", v -> iron(v, 4, true, 0), 0, 0, Math.min(0.8, 4 * perLevel), true));
        cases.add(new Smash("iron, Protection IV x3, helmet KP IV, Breach IV", v -> iron(v, 4, true, 0), 0, 4, Math.min(0.8, 4 * perLevel), true));

        ServerLevel level = helper.getLevel();
        BlockPos o = FallTableTests.lane(helper, 93);
        int n = cases.size();
        int spacing = 4;
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, -3, -3), o.offset(n * spacing + 2, -1, 3))) {
            level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, 0, -3), o.offset(n * spacing + 2, 8, 3))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        Mob[] victims = new Mob[n];
        FallTableTests.whenTicking(helper, o)
                .thenExecute(() -> {
                    for (int i = 0; i < n; i++) {
                        Mob v = EntityType.HUSK.create(level);
                        if (v == null) throw new IllegalStateException("no husk");
                        v.moveTo(o.getX() + i * spacing + 0.5, o.getY(), o.getZ() + 0.5, 0.0f, 0.0f);
                        v.setNoAi(true);
                        v.setPersistenceRequired();
                        v.getAttribute(Attributes.MAX_HEALTH).setBaseValue(HEALTH);
                        v.setHealth(HEALTH);
                        cases.get(i).armour().accept(v);
                        level.addFreshEntity(v);
                        victims[i] = v;
                    }
                })
                // the husks' armour points come in at their next tick
                .thenExecuteAfter(5, () -> {
                    Item maceItem = ForgeRegistries.ITEMS.getValue(MACE);
                    helper.assertTrue(maceItem != null && maceItem != Items.AIR, "no trials:mace");
                    Enchantment density = ForgeRegistries.ENCHANTMENTS.getValue(new ResourceLocation("trials", "density"));
                    Enchantment breach = ForgeRegistries.ENCHANTMENTS.getValue(new ResourceLocation("trials", "breach"));
                    FakePlayer smasher = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes("fullstop-mace-test".getBytes()), "FsMaceTest"));
                    List<String> lines = new ArrayList<>();
                    List<String> problems = new ArrayList<>();
                    double maceDamage = 0;
                    for (int i = 0; i < n; i++) {
                        Smash c = cases.get(i);
                        Mob v = victims[i];
                        ItemStack mace = new ItemStack(maceItem);
                        if (c.density() > 0) mace.enchant(density, c.density());
                        if (c.breach() > 0) mace.enchant(breach, c.breach());
                        smasher.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, mace);
                        // the fake player never ticks, so its held item's attack damage is put in its base value
                        double weapon = 0;
                        for (AttributeModifier m : mace.getAttributeModifiers(EquipmentSlot.MAINHAND).get(Attributes.ATTACK_DAMAGE)) {
                            if (m.getOperation() == AttributeModifier.Operation.ADDITION) weapon += m.getAmount();
                        }
                        smasher.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1.0 + weapon);
                        maceDamage = 1.0 + weapon;
                        smasher.moveTo(v.getX(), v.getY() + 2.2, v.getZ(), 0.0f, 90.0f);
                        smasher.setOnGround(false);
                        smasher.setSprinting(false);
                        smasher.fallDistance = FALL;
                        setAttackStrengthTicker(smasher, 200);
                        TrialsMace.lastSmashBonus = 0;
                        TrialsMace.lastSmashShare = 0;
                        float before = v.getHealth();
                        smasher.attack(v);
                        double lost = before - v.getHealth();
                        double bonus = 0.1 * (FALL - 1.0) * (c.density() + 1);
                        double hit = maceDamage * (1.5 + bonus * (1.0 - c.share()));
                        double expected = hit;
                        {   // a husk has 2 armour points of its own: every case goes through armour and Protection
                            float armourPoints = v.getArmorValue() * (1.0f - c.breach() * 0.25f);
                            float toughness = (float) v.getAttributeValue(Attributes.ARMOR_TOUGHNESS) * (1.0f - c.breach() * 0.25f);
                            float afterArmour = CombatRules.getDamageAfterAbsorb((float) hit, armourPoints, toughness);
                            int epf = EnchantmentHelper.getDamageProtection(v.getArmorSlots(), level.damageSources().playerAttack(smasher));
                            expected = CombatRules.getDamageAfterMagicAbsorb(afterArmour, epf);
                        }
                        String line = String.format(Locale.ROOT, "%s: smash bonus %.2f x the mace's %.1f, share %.2f (Full Stop's %.2f), hit %.2f, lost %.2f (expected %.2f), armour %d",
                                c.name(), bonus, maceDamage, c.share(), TrialsMace.lastSmashShare, hit, lost, expected, v.getArmorValue());
                        if (Math.abs(TrialsMace.lastSmashBonus - bonus) > 1e-4) line += " PROBLEM: Full Stop saw a smash bonus of " + TrialsMace.lastSmashBonus;
                        if (Math.abs(lost - expected) > 0.05) line += " PROBLEM: lost isn't what the softened smash should deal";
                        lines.add(line);
                        if (line.contains("PROBLEM")) problems.add(line);
                    }
                    // the relations beside the exact numbers
                    java.util.function.ToDoubleFunction<String> lostBy = name -> {
                        for (int i = 0; i < n; i++) if (cases.get(i).name().equals(name)) return HEALTH - victims[i].getHealth();
                        throw new IllegalArgumentException(name);
                    };
                    double helmet0 = lostBy.applyAsDouble("helmet 0"), helmet4 = lostBy.applyAsDouble("helmet 4");
                    double density0 = lostBy.applyAsDouble("Density III, no armour"), density4 = lostBy.applyAsDouble("Density III, helmet IV");
                    double iron = lostBy.applyAsDouble("iron"), ff = lostBy.applyAsDouble("iron, Feather Falling IV boots");
                    double prot = lostBy.applyAsDouble("iron, Protection IV x3"), kp = lostBy.applyAsDouble("iron, Protection IV x3, helmet KP IV");
                    double kpBreach = lostBy.applyAsDouble("iron, Protection IV x3, helmet KP IV, Breach IV");
                    if (!(helmet4 < helmet0)) problems.add("a helmet IV didn't soften the smash");
                    if (!(density4 > helmet4 && density0 > helmet0)) problems.add("Density no longer adds to the smash");
                    if (!(prot < iron)) problems.add("Protection no longer softens the smash");
                    if (!(kp < prot)) problems.add("Kinetic Protection doesn't add to Protection");
                    if (!(kpBreach > kp)) problems.add("Breach no longer strips the armour");
                    if (Math.abs(ff - iron) > 1e-3) problems.add("Feather Falling changed a smash: " + ff + " against " + iron);
                    for (Mob v : victims) v.discard();
                    LOGGER.info("[FullStop gametest] mace smashes from {} blocks:\n  {}", FALL, String.join("\n  ", lines));
                    helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                })
                .thenSucceed();
    }

    /** Iron armour (its points); Kinetic Protection on the helmet, Protection IV on the chest, legs and boots, Feather Falling on the boots. */
    private static void iron(LivingEntity body, int helmetKinetic, boolean protection, int featherFalling) {
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        if (helmetKinetic > 0) helmet.enchant(ModEnchantments.KINETIC_PROTECTION.get(), helmetKinetic);
        body.setItemSlot(EquipmentSlot.HEAD, helmet);
        ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
        ItemStack legs = new ItemStack(Items.IRON_LEGGINGS);
        ItemStack boots = new ItemStack(Items.IRON_BOOTS);
        if (protection) {
            chest.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
            legs.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
            boots.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
        }
        if (featherFalling > 0) boots.enchant(Enchantments.FALL_PROTECTION, featherFalling);
        body.setItemSlot(EquipmentSlot.CHEST, chest);
        body.setItemSlot(EquipmentSlot.LEGS, legs);
        body.setItemSlot(EquipmentSlot.FEET, boots);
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
