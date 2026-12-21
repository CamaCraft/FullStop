package net.camacraft.fullstop.gametest;

import com.mojang.authlib.GameProfile;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.server.physics.interaction.BodyCollisions;
import net.camacraft.fullstop.server.physics.interaction.RideBlacklist;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

/**
 * Landing on a mob, a boat or a minecart rides it (Entity Riding, {@code EntityRiding}; the owner, 2026-10-17: "The
 * old one had the ability to jump onto an entity to ride it ... I'd like the entity riding to be re-implemented for
 * the new one"). A fake player is dropped straight down at a steady speed, moved each tick the way its client would
 * move it (a fake player never moves by itself): onto a cow it rides it and the cow panics; crouching it doesn't;
 * faster than {@code entityRidingMaxSpeed} it crushes the cow instead; onto a chicken (lighter than the player) it
 * crushes it; onto a boat it rides it. A cow dropped onto a standing player never rides it (only players ride by
 * default), nor does a pig dropped onto a cow; with {@code entityRidingMobRiders} on the pig does, and after getting
 * off it mounts nothing for the dismount cooldown.
 *
 * <p>What a landing never rides (2.0.18, {@code RideBlacklist}): a mob of the tag {@code #fullstop:riding_blacklist} (an
 * warden), one in the config list by id, by wildcard or by tag, an enderman, a summon, the rider's own pet, an NPC, a boss,
 * a solid, an invisible, a smaller or a passenger-refusing mob (cows of classes made here for the rule); a summoned or owned horse, somebody
 * else's pet, a tagged mob in {@code entityRidingAllowed} and a summon with its rule switched off are ridden. The lists'
 * answer follows a config change and a data-pack reload. A landing is the lander's own: a cow thrown up under a player
 * hanging still, and a flat hoverer inside the body of a player landing a hop, are not ridden.
 *
 * <p>Opt-in with the rest of FullStop's game tests: {@code gradlew runGameTestServer -PshipTests -PtestOnly=EntityRidingTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class EntityRidingTests {

    private static final String FLAT = ShipMaterialTests.FLAT;
    private static final String BATCH = "fullstop_riding";
    private static final String BATCH_MOB_RIDERS = "fullstop_riding_mobs";
    private static final int TIMEOUT = 400;

    private EntityRidingTests() {
    }

    // ------------------------------------------------------------------
    // Players
    // ------------------------------------------------------------------

    /** A player coming down on a cow at 8 m/s (a jump's landing) rides it, unhurt, and the cow panics. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aPlayerLandingOnACowRidesIt(GameTestHelper helper) {
        Rig rig = new Rig(helper, 0);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        FakePlayer player = rig.player("rides", 0.0, 6.0);
        rig.whenReady()
                .thenExecute(() -> rig.drop(player, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(player.getVehicle() == cow, "the player isn't riding the cow: " + rig.describe(player, cow)))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(player, cow);
                    report("a player dropped onto a cow at 8 m/s", out);
                    BodyCollisions.Record record = BodyCollisions.last(player);
                    helper.assertTrue(record != null && record.mounted() && record.other() == cow, "no mount record: " + out);
                    helper.assertTrue(cow.getHealth() >= cow.getMaxHealth() - 0.01f, "the cow was hurt by the mount: " + out);
                    helper.assertTrue(cow.getLastHurtByMob() == player, "the cow doesn't panic at its rider: " + out);
                    helper.assertTrue(player.getVehicle() == cow, "the player got off again: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /** The same landing while crouching: no mount, and at 8 m/s (under the collision speed) nothing at all. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aCrouchingPlayerLandingOnACowDoesNotRideIt(GameTestHelper helper) {
        Rig rig = new Rig(helper, 1);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        FakePlayer player = rig.player("crouches", 0.0, 6.0);
        player.setShiftKeyDown(true);
        player.setPose(Pose.CROUCHING);
        rig.whenReady()
                .thenExecute(() -> rig.drop(player, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(rig.landed(player), "still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(player, cow);
                    report("a crouching player dropped onto a cow at 8 m/s", out);
                    helper.assertTrue(player.getVehicle() == null, "the crouching player rides the cow: " + out);
                    helper.assertTrue(BodyCollisions.last(player) == null && BodyCollisions.last(cow) == null,
                            "a landing under the collision speed did something: " + out);
                    helper.assertTrue(cow.getHealth() >= cow.getMaxHealth() - 0.01f, "the cow was hurt: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /**
     * Faster than entityRidingMaxSpeed (40 m/s): the crush it always was, no mount. (A 75 kg player crushing a 650 kg cow
     * at 40 m/s takes 4.6 m/s off it, under the damage threshold: the cow is crushed but not hurt; a chicken is, below.)
     */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aPlayerLandingTooFastOnACowCrushesItInstead(GameTestHelper helper) {
        Rig rig = new Rig(helper, 2);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        FakePlayer player = rig.player("crushes", 0.0, 8.0);
        double max = FullStopConfig.SERVER.entityRidingMaxSpeed.get();
        rig.whenReady()
                .thenExecute(() -> rig.drop(player, max + 10.0))
                .thenWaitUntil(() -> helper.assertTrue(rig.landed(player), "still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(player, cow);
                    report("a player dropped onto a cow at " + (max + 10.0) + " m/s", out);
                    BodyCollisions.Record record = BodyCollisions.last(cow);
                    helper.assertTrue(player.getVehicle() == null, "the player rides the cow it fell on too fast: " + out);
                    helper.assertTrue(record != null && record.crushed() && !record.mounted() && record.other() == player,
                            "the cow wasn't crushed: " + out);
                    helper.assertTrue(record.speedLost() > 0.0, "the crush took no speed off the cow: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /** A player (75 kg) coming down on a chicken (3 kg) at 12 m/s: too heavy to ride it, so it crushes it. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aPlayerLandingOnAChickenIsTooHeavyToRideItAndCrushesIt(GameTestHelper helper) {
        Rig rig = new Rig(helper, 3);
        Mob chicken = rig.standing(EntityType.CHICKEN, 0.0);
        FakePlayer player = rig.player("squashes", 0.0, 6.0);
        rig.whenReady()
                .thenExecute(() -> rig.drop(player, 12.0))
                .thenWaitUntil(() -> helper.assertTrue(rig.landed(player), "still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(player, chicken);
                    report("a player dropped onto a chicken at 12 m/s", out);
                    BodyCollisions.Record record = BodyCollisions.last(player);
                    helper.assertTrue(player.getVehicle() == null, "the player rides the chicken: " + out);
                    helper.assertTrue(record != null && !record.mounted() && record.other() == chicken, "no collision with the chicken: " + out);
                    helper.assertTrue(!chicken.isAlive() || chicken.getHealth() < chicken.getMaxHealth(), "the chicken wasn't hurt: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /** A player coming down on an empty boat on the ground at 8 m/s rides it (a boat takes anyone, whatever it weighs). */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aPlayerLandingOnABoatRidesIt(GameTestHelper helper) {
        Rig rig = new Rig(helper, 4);
        Boat boat = rig.boat(0.0);
        FakePlayer player = rig.player("boats", 0.0, 6.0);
        rig.whenReady()
                .thenExecute(() -> rig.drop(player, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(player.getVehicle() == boat, "the player isn't in the boat: " + rig.describe(player, boat)))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(player, boat);
                    report("a player dropped onto a boat at 8 m/s", out);
                    BodyCollisions.Record record = BodyCollisions.last(player);
                    helper.assertTrue(record != null && record.mounted() && record.other() == boat, "no mount record: " + out);
                    helper.assertTrue(player.getVehicle() == boat, "the player got out again: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    // ------------------------------------------------------------------
    // Mobs
    // ------------------------------------------------------------------

    /** A cow dropped onto a standing player at 12 m/s never rides it: it is a crush (only players ride by default). */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aCowLandingOnAPlayerDoesNotRideIt(GameTestHelper helper) {
        Rig rig = new Rig(helper, 5);
        FakePlayer player = rig.player("stands", 0.0, 0.0);
        player.setOnGround(true);
        Mob cow = rig.falling(EntityType.COW, 0.0, 4.0, 12.0);
        rig.whenReady()
                .thenWaitUntil(() -> helper.assertTrue(cow.onGround() || cow.getY() <= rig.floor + 1.05, "the cow is still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(cow, player);
                    report("a cow dropped onto a standing player at 12 m/s", out);
                    helper.assertTrue(cow.getVehicle() == null && player.getVehicle() == null, "someone is riding: " + out);
                    BodyCollisions.Record record = BodyCollisions.last(player);
                    helper.assertTrue(record != null && record.crushed() && record.other() == cow, "the player wasn't crushed: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /**
     * A pig dropped onto a cow (it comes down under its own gravity, 13.5 m/s at the cow's back) doesn't ride it by
     * default (entityRidingMobRiders off): it is the crush it always was, which at that speed takes 3 m/s off the cow.
     */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aPigLandingOnACowDoesNotRideItByDefault(GameTestHelper helper) {
        Rig rig = new Rig(helper, 6);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        Mob pig = rig.falling(EntityType.PIG, 0.0, 4.0, 8.0);
        rig.whenReady()
                .thenWaitUntil(() -> helper.assertTrue(pig.onGround(), "the pig is still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(pig, cow);
                    report("a pig dropped onto a cow, mob riders off", out);
                    helper.assertTrue(pig.getVehicle() == null, "the pig rides the cow: " + out);
                    BodyCollisions.Record record = BodyCollisions.last(pig);
                    helper.assertTrue(record == null || !record.mounted(), "a mob mounted with mob riders off: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /**
     * With entityRidingMobRiders on, the pig rides the cow; put off it, it mounts nothing for the dismount cooldown
     * (entityRidingDismountCooldownTicks) and rides again after. Its own batch: the switch is flipped for it.
     */
    @GameTest(template = FLAT, batch = BATCH_MOB_RIDERS, timeoutTicks = 600)
    public static void aPigRidesACowWithMobRidersOnAndNotWithinTheDismountCooldown(GameTestHelper helper) {
        Rig rig = new Rig(helper, 7);
        boolean was = FullStopConfig.SERVER.entityRidingMobRiders.get();
        FullStopConfig.SERVER.entityRidingMobRiders.set(true);
        int cooldown = FullStopConfig.SERVER.entityRidingDismountCooldownTicks.get();
        Mob cow = rig.standing(EntityType.COW, 0.0);
        Mob pig = rig.falling(EntityType.PIG, 0.0, 4.0, 8.0);
        rig.whenReady()
                .thenWaitUntil(() -> helper.assertTrue(pig.getVehicle() == cow, "the pig isn't riding the cow: " + rig.describe(pig, cow)))
                .thenExecuteAfter(5, () -> {
                    report("a pig dropped onto a cow at 8 m/s, mob riders on", rig.describe(pig, cow));
                    pig.stopRiding();
                })
                // straight back up and down within the cooldown: no mount
                .thenExecuteAfter(3, () -> rig.place(pig, 0.0, 4.0, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(pig.onGround() || pig.isPassenger(), "the pig is still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(pig, cow);
                    report("the pig dropped again within the dismount cooldown", out);
                    helper.assertTrue(pig.getVehicle() == null, "the pig mounted again within the dismount cooldown: " + out);
                })
                // after the cooldown: it rides again
                .thenExecuteAfter(cooldown + 10, () -> rig.place(pig, 0.0, 4.0, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(pig.getVehicle() == cow, "the pig isn't riding the cow after the cooldown: " + rig.describe(pig, cow)))
                .thenExecuteAfter(5, () -> {
                    report("the pig dropped again after the dismount cooldown", rig.describe(pig, cow));
                    FullStopConfig.SERVER.entityRidingMobRiders.set(was);
                    rig.discard();
                })
                .thenSucceed();
    }

    // ------------------------------------------------------------------
    // What a landing never rides (RideBlacklist)
    // ------------------------------------------------------------------

    /** A cow of a class named as a summon is (Iron's Spells' IMagicSummon and SummonedSwordEntity are named so). */
    static final class SummonedCow extends Cow {
        SummonedCow(Level level) {
            super(EntityType.COW, level);
        }
    }

    /** A horse of a class named as a summon is: a steed all the same. */
    static final class SummonedSteed extends Horse {
        SummonedSteed(Level level) {
            super(EntityType.HORSE, level);
        }
    }

    /** A cow of a class named as a boss is. */
    static final class CowBoss extends Cow {
        CowBoss(Level level) {
            super(EntityType.COW, level);
        }
    }

    /** A cow somebody owns. */
    static final class OwnedCow extends Cow implements OwnableEntity {
        @Nullable
        UUID owner;

        OwnedCow(Level level) {
            super(EntityType.COW, level);
        }

        @Nullable
        @Override
        public UUID getOwnerUUID() {
            return owner;
        }
    }

    /** A cow that is solid to stand on, as a shulker is. */
    static final class SolidCow extends Cow {
        SolidCow(Level level) {
            super(EntityType.COW, level);
        }

        @Override
        public boolean canBeCollidedWith() {
            return true;
        }
    }

    /** A cow that takes no passenger, as the wither takes none. */
    static final class LonerCow extends Cow {
        LonerCow(Level level) {
            super(EntityType.COW, level);
        }

        @Override
        protected boolean canAddPassenger(Entity passenger) {
            return false;
        }
    }

    /** A cow 1.4 wide and half a block high that hovers (no smaller than a player by its hitbox). */
    static final class FlatCow extends Cow {
        FlatCow(Level level) {
            super(EntityType.COW, level);
            setNoGravity(true);
            refreshDimensions();
        }

        @Override
        public EntityDimensions getDimensions(Pose pose) {
            return EntityDimensions.fixed(1.4f, 0.5f);
        }
    }

    /** A cow the size of a dog. */
    static final class SmallCow extends Cow {
        SmallCow(Level level) {
            super(EntityType.COW, level);
            refreshDimensions();
        }

        @Override
        public EntityDimensions getDimensions(Pose pose) {
            return EntityDimensions.fixed(0.8f, 0.8f);
        }
    }

    /**
     * A player dropped onto {@code mount} at 8 m/s: with {@code refusal} null it rides it; otherwise it doesn't, nothing
     * else happens between them (8 m/s is under the collision speed) and {@code RideBlacklist} gives that reason.
     */
    private static void landing(GameTestHelper helper, int lane, String who, BiFunction<Rig, FakePlayer, Mob> mount,
                                @Nullable String refusal, @Nullable Runnable after) {
        Rig rig = new Rig(helper, lane);
        FakePlayer player = rig.player(who, 0.0, 6.0);
        Mob mob = mount.apply(rig, player);
        GameTestSequence sequence = rig.whenReady().thenExecute(() -> rig.drop(player, 8.0));
        if (refusal == null) {
            sequence = sequence.thenWaitUntil(() -> helper.assertTrue(player.getVehicle() == mob, who + " isn't riding: " + rig.describe(player, mob)));
        } else {
            sequence = sequence.thenWaitUntil(() -> helper.assertTrue(rig.landed(player), "still falling"));
        }
        sequence.thenExecuteAfter(5, () -> {
            String out = rig.describe(player, mob) + ", the blacklist says " + RideBlacklist.refusal(mob, player);
            report(who + " dropped onto " + mob.getClass().getSimpleName() + " at 8 m/s", out);
            if (refusal == null) {
                helper.assertTrue(player.getVehicle() == mob, "the player got off again: " + out);
                helper.assertTrue(RideBlacklist.refusal(mob, null) == null || mob instanceof OwnableEntity, "the blacklist refuses what was ridden: " + out);
            } else {
                helper.assertTrue(player.getVehicle() == null, "the player rides it: " + out);
                helper.assertTrue(refusal.equals(RideBlacklist.refusal(mob, player)), "expected the refusal " + refusal + ": " + out);
                helper.assertTrue(BodyCollisions.last(player) == null && BodyCollisions.last(mob) == null,
                        "a landing under the collision speed did something: " + out);
                helper.assertTrue(mob.getHealth() >= mob.getMaxHealth() - 0.01f, "the mob was hurt: " + out);
            }
            if (after != null) after.run();
            rig.discard();
        }).thenSucceed();
    }

    /** A mob of {@code type} standing on the floor with nothing on its mind (goals and brain cleared). */
    private static Mob make(Rig rig, EntityType<? extends Mob> type) {
        Mob mob = rig.standing(type, 0.0);
        mob.targetSelector.removeAllGoals(g -> true);
        mob.getBrain().removeAllBehaviors();
        return mob;
    }

    /** A warden is in #fullstop:riding_blacklist: a landing on it rides nothing. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aTaggedMobIsNotRidden(GameTestHelper helper) {
        landing(helper, 8, "tagged", (rig, player) -> make(rig, EntityType.WARDEN), "tag", null);
    }

    /** An enderman teleports: no landing rides one (the rule is for every mod's EnderMan). */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void anEndermanIsNotRidden(GameTestHelper helper) {
        landing(helper, 27, "teleporter", (rig, player) -> make(rig, EntityType.ENDERMAN), "rule:teleporters", null);
    }

    /** A cow with a hitbox smaller than the player's is no mount (as a dog or a raccoon that Camafy weighs by its hitbox). */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aMountSmallerThanItsRiderIsNotRidden(GameTestHelper helper) {
        landing(helper, 28, "smaller", (rig, player) -> rig.standing(new SmallCow(rig.level), 0.0), "rule:smaller", null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aSummonIsNotRidden(GameTestHelper helper) {
        landing(helper, 9, "summon", (rig, player) -> rig.standing(new SummonedCow(rig.level), 0.0), "rule:summons", null);
    }

    /** A summon that is a steed (a horse: PlayerRideable) is ridden: the rule is for what nobody rides. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aSummonedSteedIsRidden(GameTestHelper helper) {
        landing(helper, 10, "steed", (rig, player) -> rig.standing(new SummonedSteed(rig.level), 0.0), null, null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void theRidersOwnPetIsNotRidden(GameTestHelper helper) {
        landing(helper, 11, "owner", (rig, player) -> {
            OwnedCow cow = new OwnedCow(rig.level);
            cow.owner = player.getUUID();
            return rig.standing(cow, 0.0);
        }, "rule:own_pets", null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void somebodyElsesPetIsRidden(GameTestHelper helper) {
        landing(helper, 12, "stranger", (rig, player) -> {
            OwnedCow cow = new OwnedCow(rig.level);
            cow.owner = UUID.randomUUID();
            return rig.standing(cow, 0.0);
        }, null, null);
    }

    /** The rider's own tamed horse is ridden: a steed is never held back by its owner. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void theRidersOwnHorseIsRidden(GameTestHelper helper) {
        landing(helper, 13, "rider", (rig, player) -> {
            Horse horse = EntityType.HORSE.create(rig.level);
            if (horse == null) throw new IllegalStateException("no horse");
            horse.setTamed(true);
            horse.setOwnerUUID(player.getUUID());
            return rig.standing(horse, 0.0);
        }, null, null);
    }

    /** A cow that carries Camafy NPCs' entity tag is somebody's character. */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void anNpcIsNotRidden(GameTestHelper helper) {
        landing(helper, 14, "npc", (rig, player) -> {
            Mob cow = make(rig, EntityType.COW);
            cow.addTag("camafy_npc");
            return cow;
        }, "rule:npcs", null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aBossByNameIsNotRidden(GameTestHelper helper) {
        landing(helper, 15, "boss", (rig, player) -> rig.standing(new CowBoss(rig.level), 0.0), "rule:bosses", null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aSolidMobIsNotRidden(GameTestHelper helper) {
        landing(helper, 16, "solid", (rig, player) -> rig.standing(new SolidCow(rig.level), 0.0), "rule:solid", null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void anInvisibleMobIsNotRidden(GameTestHelper helper) {
        landing(helper, 17, "unseen", (rig, player) -> {
            // (a living entity's invisible flag is its Invisibility effect's: the game sets it from the effects)
            Mob cow = make(rig, EntityType.COW);
            cow.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, 1200, 0, false, false));
            return cow;
        }, "rule:invisible", null);
    }

    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aMobThatRefusesPassengersIsNotRidden(GameTestHelper helper) {
        landing(helper, 18, "loner", (rig, player) -> rig.standing(new LonerCow(rig.level), 0.0), "rule:no_passengers", null);
    }

    // ---- a mount takes a landing ----------------------------------------------------------------

    /**
     * A cow thrown up from the floor under a player hanging still 2 blocks up meets its feet at 7 m/s: the player came
     * down on nothing, and rides nothing (2.0.17 mounted it: only the closing speed was asked).
     */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aCowThrownUpUnderAPlayerHangingStillIsNotRidden(GameTestHelper helper) {
        Rig rig = new Rig(helper, 19);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        FakePlayer player = rig.player("hangs", 0.0, 2.0);
        double[] highest = {0.0};
        rig.whenReady()
                .thenExecute(() -> rig.place(cow, 0.0, 0.0, -9.0))
                .thenExecute(() -> helper.onEachTick(() -> highest[0] = Math.max(highest[0], cow.getY() - rig.floor)))
                .thenIdle(25)
                .thenExecute(() -> {
                    String out = rig.describe(player, cow) + String.format(Locale.ROOT, ", the cow rose %.2f", highest[0]);
                    report("a cow thrown up at 9 m/s under a player hanging still", out);
                    helper.assertTrue(highest[0] > 0.7, "the cow never reached the player's feet: " + out);
                    helper.assertTrue(player.getVehicle() == null, "the player rides the cow that came up under it: " + out);
                    BodyCollisions.Record record = BodyCollisions.last(player);
                    helper.assertTrue(record == null || !record.mounted(), "a mount was recorded: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /**
     * A flat cow hovers half a block up, inside the body of a player who lands a short hop on the floor at 8 m/s: the
     * player's feet were under it all along, and it rides nothing (2.0.17 took the higher centre for the one on top).
     */
    @GameTest(template = FLAT, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void aHovererInsideALandingPlayersBodyIsNotRidden(GameTestHelper helper) {
        Rig rig = new Rig(helper, 20);
        FlatCow cow = new FlatCow(rig.level);
        Vec3 at = rig.at(0.0, 0.5);
        cow.moveTo(at.x, at.y, at.z, -90.0f, 0.0f);
        cow.goalSelector.removeAllGoals(g -> true);
        cow.setPersistenceRequired();
        rig.level.addFreshEntity(cow);
        rig.entities.add(cow);
        FakePlayer player = rig.player("hops", 0.0, 0.45);
        rig.whenReady()
                .thenExecute(() -> {
                    helper.assertTrue(Math.abs(cow.getY() - (rig.floor + 0.5)) < 0.05 && cow.getBbHeight() < 0.6,
                            "the flat cow isn't hovering half a block up: y " + (cow.getY() - rig.floor) + ", height " + cow.getBbHeight());
                    helper.assertTrue(RideBlacklist.refusal(cow, player) == null, "the blacklist refuses the hoverer: " + RideBlacklist.refusal(cow, player));
                    rig.drop(player, 8.0);
                })
                .thenWaitUntil(() -> helper.assertTrue(rig.landed(player), "still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(player, cow);
                    report("a player landing a hop with a flat hoverer inside its body", out);
                    helper.assertTrue(player.getVehicle() == null, "the player rides the hoverer it stood in: " + out);
                    rig.discard();
                })
                .thenSucceed();
    }

    /**
     * The controls of the two tests above (a batch of their own, with the test switch that puts 2.0.17's rule back): the
     * same cow thrown up under the same player, and the same hop with the same hoverer, mount.
     */
    @GameTest(template = FLAT, batch = "fullstop_riding_control", timeoutTicks = TIMEOUT)
    public static void controlWithTheOldRuleBothAreRidden(GameTestHelper helper) {
        System.setProperty("fullstop.riding.anyContactMounts", "true");
        Rig rig = new Rig(helper, 29);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        FakePlayer hangs = rig.player("control-hangs", 0.0, 2.0);
        Rig second = new Rig(helper, 30);
        FlatCow flat = new FlatCow(second.level);
        Vec3 at = second.at(0.0, 0.5);
        flat.moveTo(at.x, at.y, at.z, -90.0f, 0.0f);
        flat.goalSelector.removeAllGoals(g -> true);
        flat.setPersistenceRequired();
        second.level.addFreshEntity(flat);
        second.entities.add(flat);
        FakePlayer hops = second.player("control-hops", 0.0, 0.45);
        rig.whenReady()
                .thenWaitUntil(() -> helper.assertTrue(second.level.isPositionEntityTicking(second.o.above(4)) && flat.tickCount > 10,
                        "the second lane doesn't tick entities yet"))
                .thenExecute(() -> {
                    rig.place(cow, 0.0, 0.0, -9.0);
                    second.drop(hops, 8.0);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    String out = rig.describe(hangs, cow) + " | " + second.describe(hops, flat);
                    report("the controls: 2.0.17's rule with the same cow thrown up and the same hoverer", out);
                    System.clearProperty("fullstop.riding.anyContactMounts");
                    helper.assertTrue(hangs.getVehicle() == cow, "the control didn't mount the cow that came up under the player: " + out);
                    helper.assertTrue(hops.getVehicle() == flat, "the control didn't mount the hoverer inside the player: " + out);
                    rig.discard();
                    second.discard();
                })
                .thenSucceed();
    }

    @AfterBatch(batch = "fullstop_riding_control")
    public static void afterControl(ServerLevel level) {
        System.clearProperty("fullstop.riding.anyContactMounts");
    }

    // ---- the config lists (a batch each: the lists are the server's) ---------------------------

    private static void lists(List<String> never, List<String> allowed, List<String> rulesOff) {
        FullStopConfig.SERVER.entityRidingBlacklist.set(never);
        FullStopConfig.SERVER.entityRidingAllowed.set(allowed);
        FullStopConfig.SERVER.entityRidingRulesOff.set(rulesOff);
    }

    private static void defaultLists() {
        lists(List.of(), List.of(), List.of());
    }

    @AfterBatch(batch = "fullstop_riding_list_id")
    public static void afterListId(ServerLevel level) {
        defaultLists();
    }

    @AfterBatch(batch = "fullstop_riding_list_wild")
    public static void afterListWild(ServerLevel level) {
        defaultLists();
    }

    @AfterBatch(batch = "fullstop_riding_list_tag")
    public static void afterListTag(ServerLevel level) {
        defaultLists();
    }

    @AfterBatch(batch = "fullstop_riding_list_allowed")
    public static void afterListAllowed(ServerLevel level) {
        defaultLists();
    }

    @AfterBatch(batch = "fullstop_riding_list_rules")
    public static void afterListRules(ServerLevel level) {
        defaultLists();
    }

    /**
     * A cow listed by id in entityRidingBlacklist is not ridden; the list emptied again, the answer follows at once (no
     * restart, no reload) and the next landing on a cow rides it.
     */
    @GameTest(template = FLAT, batch = "fullstop_riding_list_id", timeoutTicks = 800)
    public static void aConfigListedMobIsNotRiddenAndTheAnswerFollowsTheList(GameTestHelper helper) {
        lists(List.of("minecraft:cow"), List.of(), List.of());
        Rig rig = new Rig(helper, 21);
        Mob cow = rig.standing(EntityType.COW, 0.0);
        FakePlayer first = rig.player("listed", 0.0, 6.0);
        Rig second = new Rig(helper, 22);
        Mob cow2 = second.standing(EntityType.COW, 0.0);
        FakePlayer after = second.player("unlisted", 0.0, 6.0);
        rig.whenReady()
                .thenExecute(() -> rig.drop(first, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(rig.landed(first), "still falling"))
                .thenExecuteAfter(5, () -> {
                    String out = rig.describe(first, cow) + ", the blacklist says " + RideBlacklist.refusal(cow, first);
                    report("a player dropped onto a cow listed in entityRidingBlacklist", out);
                    helper.assertTrue(first.getVehicle() == null, "the player rides the listed cow: " + out);
                    helper.assertTrue("config".equals(RideBlacklist.refusal(cow, first)), "expected the refusal config: " + out);
                    defaultLists();
                    helper.assertTrue(RideBlacklist.refusal(cow, first) == null, "the answer didn't follow the emptied list: "
                            + RideBlacklist.refusal(cow, first));
                })
                .thenWaitUntil(() -> helper.assertTrue(second.level.isPositionEntityTicking(second.o.above(4)) && cow2.tickCount > 10,
                        "the second lane doesn't tick entities yet"))
                .thenExecute(() -> second.drop(after, 8.0))
                .thenWaitUntil(() -> helper.assertTrue(after.getVehicle() == cow2, "the player isn't riding the cow once the list is empty: "
                        + second.describe(after, cow2)))
                .thenExecuteAfter(5, () -> {
                    report("a player dropped onto a cow after the list was emptied", second.describe(after, cow2));
                    rig.discard();
                    second.discard();
                })
                .thenSucceed();
    }

    @GameTest(template = FLAT, batch = "fullstop_riding_list_wild", timeoutTicks = TIMEOUT)
    public static void aWildcardInTheListIsNotRidden(GameTestHelper helper) {
        lists(List.of("minecraft:co*"), List.of(), List.of());
        landing(helper, 23, "wildcard", (rig, player) -> make(rig, EntityType.COW), "config", EntityRidingTests::defaultLists);
    }

    /** A polar bear is in vanilla's #minecraft:freeze_immune_entity_types: the tag in the config list keeps it from being ridden. */
    @GameTest(template = FLAT, batch = "fullstop_riding_list_tag", timeoutTicks = TIMEOUT)
    public static void aTagInTheListIsNotRidden(GameTestHelper helper) {
        lists(List.of("#minecraft:freeze_immune_entity_types"), List.of(), List.of());
        landing(helper, 24, "tag-listed", (rig, player) -> make(rig, EntityType.POLAR_BEAR), "config", EntityRidingTests::defaultLists);
    }

    /** entityRidingAllowed wins over the tag: the warden of #fullstop:riding_blacklist is ridden. */
    @GameTest(template = FLAT, batch = "fullstop_riding_list_allowed", timeoutTicks = TIMEOUT)
    public static void anAllowedMobIsRiddenThoughTagged(GameTestHelper helper) {
        lists(List.of(), List.of("minecraft:warden"), List.of());
        landing(helper, 25, "allowed", (rig, player) -> make(rig, EntityType.WARDEN), null, EntityRidingTests::defaultLists);
    }

    /** With the rule summons in entityRidingRulesOff the summoned cow is ridden. */
    @GameTest(template = FLAT, batch = "fullstop_riding_list_rules", timeoutTicks = TIMEOUT)
    public static void aSummonIsRiddenWithItsRuleOff(GameTestHelper helper) {
        lists(List.of(), List.of(), List.of("summons"));
        landing(helper, 26, "rule-off", (rig, player) -> rig.standing(new SummonedCow(rig.level), 0.0), null, EntityRidingTests::defaultLists);
    }

    // ---- a data pack ---------------------------------------------------------------------------

    /**
     * The tag's answer is kept per entity type and read again when tags reload: a data pack that adds the cow to
     * #fullstop:riding_blacklist is put in the world and the server's resources reloaded, and the cow is refused; the
     * pack taken out and reloaded again, it is not.
     */
    @GameTest(template = FLAT, batch = "fullstop_riding_reload", timeoutTicks = 2400)
    public static void theTagsAnswerFollowsADataPackReload(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Cow cow = EntityType.COW.create(level);
        if (cow == null) throw new IllegalStateException("no cow");
        helper.assertTrue(RideBlacklist.refusal(cow, null) == null, "a cow is refused before the pack: " + RideBlacklist.refusal(cow, null));
        Path pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("fullstop_ride_test");
        try {
            Path tags = pack.resolve("data/fullstop/tags/entity_types");
            Files.createDirectories(tags);
            Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":15,\"description\":\"Full Stop ride blacklist test\"}}", StandardCharsets.UTF_8);
            Files.writeString(tags.resolve("riding_blacklist.json"), "{\"replace\":false,\"values\":[\"minecraft:cow\"]}", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("can't write the test pack: " + e);
        }
        PackRepository packs = server.getPackRepository();
        List<String> before = new ArrayList<>(packs.getSelectedIds());
        packs.reload();
        helper.assertTrue(packs.getAvailableIds().contains("file/fullstop_ride_test"), "the test pack isn't found: " + packs.getAvailableIds());
        List<String> with = new ArrayList<>(before);
        with.add("file/fullstop_ride_test");
        @SuppressWarnings("unchecked")
        CompletableFuture<Void>[] reload = new CompletableFuture[]{server.reloadResources(with)};
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(reload[0].isDone(), "still reloading"))
                .thenExecuteAfter(2, () -> {
                    String answer = RideBlacklist.refusal(cow, null);
                    report("a cow after a data pack added it to #fullstop:riding_blacklist", String.valueOf(answer));
                    helper.assertTrue("tag".equals(answer), "the cow isn't refused by the tag after the reload: " + answer);
                    reload[0] = server.reloadResources(before);
                })
                .thenWaitUntil(() -> helper.assertTrue(reload[0].isDone(), "still reloading"))
                .thenExecuteAfter(2, () -> {
                    String answer = RideBlacklist.refusal(cow, null);
                    report("a cow after the data pack was taken out again", String.valueOf(answer));
                    helper.assertTrue(answer == null, "the cow is still refused after the pack was taken out: " + answer);
                    try {
                        Files.deleteIfExists(pack.resolve("data/fullstop/tags/entity_types/riding_blacklist.json"));
                        Files.deleteIfExists(pack.resolve("pack.mcmeta"));
                    } catch (IOException ignored) {
                    }
                })
                .thenSucceed();
    }

    // ------------------------------------------------------------------
    // Rig
    // ------------------------------------------------------------------

    /** A stone floor in a lane of its own, the bodies on it, and the fake players this test drops by hand. */
    private static final class Rig {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos o;
        /** The y of the top of the stone floor. */
        final double floor;
        final List<Entity> entities = new ArrayList<>();
        final List<Drop> drops = new ArrayList<>();

        Rig(GameTestHelper helper, int lane) {
            this.helper = helper;
            this.level = helper.getLevel();
            // lanes 0 to 19 at 120.., the rest at 330.. (other test classes hold 140 to 300)
            this.o = ShipCollisionTests.origin(helper, ShipCollisionTests.AWAY + 3072 + (lane < 20 ? 120 + lane : 310 + lane) * 256);
            ShipCollisionTests.fill(level, o.offset(-6, 0, -6), o.offset(6, 0, 6), Blocks.STONE.defaultBlockState());
            this.floor = o.getY() + 1.0;
            helper.onEachTick(() -> {
                for (Drop drop : drops) drop.tick();
            });
        }

        /** A sequence that starts once the lane ticks entities and the bodies have settled. */
        GameTestSequence whenReady() {
            return helper.startSequence()
                    .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(o.above(4)), "the lane doesn't tick entities yet"))
                    .thenExecuteAfter(10, () -> {
                    });
        }

        Vec3 at(double dx, double dy) {
            return new Vec3(o.getX() + 0.5 + dx, floor + dy, o.getZ() + 0.5);
        }

        /** A mob with no goals (it goes nowhere by itself), standing on the floor. */
        Mob standing(EntityType<? extends Mob> type, double dx) {
            Mob mob = type.create(level);
            if (mob == null) throw new IllegalStateException("no " + type);
            Vec3 at = at(dx, 0.0);
            mob.moveTo(at.x, at.y, at.z, -90.0f, 0.0f);
            mob.goalSelector.removeAllGoals(g -> true);
            mob.setPersistenceRequired();
            level.addFreshEntity(mob);
            entities.add(mob);
            return mob;
        }

        /** A mob made by the test (a class of its own), with no goals, standing on the floor. */
        <M extends Mob> M standing(M mob, double dx) {
            Vec3 at = at(dx, 0.0);
            mob.moveTo(at.x, at.y, at.z, -90.0f, 0.0f);
            mob.goalSelector.removeAllGoals(g -> true);
            mob.targetSelector.removeAllGoals(g -> true);
            mob.setPersistenceRequired();
            level.addFreshEntity(mob);
            entities.add(mob);
            return mob;
        }

        /** A mob with no goals, {@code dy} above the floor, falling at {@code speed} m/s under its own gravity. */
        Mob falling(EntityType<? extends Mob> type, double dx, double dy, double speed) {
            Mob mob = standing(type, dx);
            place(mob, dx, dy, speed);
            return mob;
        }

        /** Puts a mob {@code dy} above the floor, falling at {@code speed} m/s. */
        void place(Mob mob, double dx, double dy, double speed) {
            Vec3 at = at(dx, dy);
            mob.moveTo(at.x, at.y, at.z, -90.0f, 0.0f);
            mob.setDeltaMovement(0.0, -speed / 20.0, 0.0);
            mob.hasImpulse = true;
            mob.setOnGround(false);
        }

        Boat boat(double dx) {
            Boat boat = EntityType.BOAT.create(level);
            if (boat == null) throw new IllegalStateException("no boat");
            Vec3 at = at(dx, 0.0);
            boat.moveTo(at.x, at.y, at.z, 0.0f, 0.0f);
            level.addFreshEntity(boat);
            entities.add(boat);
            return boat;
        }

        /** A fake player {@code dy} above the floor; it never moves by itself. */
        FakePlayer player(String name, double dx, double dy) {
            FakePlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.nameUUIDFromBytes(("fullstop-riding-" + name + o).getBytes()),
                    "[FS " + name + "]"));
            Vec3 at = at(dx, dy);
            player.moveTo(at.x, at.y, at.z, 0.0f, 0.0f);
            player.setDeltaMovement(Vec3.ZERO);
            player.setOnGround(false);
            level.addFreshEntity(player);
            entities.add(player);
            return player;
        }

        /** Moves the player straight down at a steady {@code speed} m/s each tick, as its client would, until it lands or rides. */
        void drop(FakePlayer player, double speed) {
            drops.add(new Drop(player, speed));
        }

        boolean landed(FakePlayer player) {
            for (Drop drop : drops) {
                if (drop.player == player) return drop.done;
            }
            return false;
        }

        String describe(Entity upper, Entity lower) {
            return String.format(Locale.ROOT, "%s at y %.2f (riding %s), %s at y %.2f (riding %s, hp %s, lastHurtBy %s), records %s / %s",
                    upper.getName().getString(), upper.getY(), name(upper.getVehicle()), lower.getName().getString(), lower.getY(),
                    name(lower.getVehicle()), lower instanceof LivingEntity living ? String.format(Locale.ROOT, "%.1f/%.1f", living.getHealth(), living.getMaxHealth()) : "-",
                    lower instanceof Mob mob ? name(mob.getLastHurtByMob()) : "-", record(BodyCollisions.last(upper)), record(BodyCollisions.last(lower)));
        }

        void discard() {
            drops.clear();
            for (Entity entity : entities) entity.discard();
        }

        private final class Drop {
            final FakePlayer player;
            final double speed;
            boolean done;

            Drop(FakePlayer player, double speed) {
                this.player = player;
                this.speed = speed;
            }

            void tick() {
                if (done) return;
                if (player.isPassenger() || player.isRemoved()) {
                    done = true;
                    return;
                }
                Vec3 p = player.position();
                double y = p.y - speed / 20.0;
                if (y <= floor) {
                    y = floor;
                    done = true;
                    player.setOnGround(true);
                }
                player.setPos(p.x, y, p.z);
                player.setDeltaMovement(0.0, -speed / 20.0, 0.0);
            }
        }
    }

    private static String name(@Nullable Entity entity) {
        return entity == null ? "nothing" : entity.getName().getString();
    }

    private static String record(@Nullable BodyCollisions.Record r) {
        if (r == null) return "none";
        return String.format(Locale.ROOT, "{with %s, closing %.1f m/s, lost %.1f, damage %.1f%s%s}", name(r.other()), r.closing(), r.speedLost(),
                r.damage(), r.crushed() ? ", crushed" : "", r.mounted() ? ", mounted" : "");
    }

    private static void report(String what, String detail) {
        ShipCollisionTests.report(what, detail);
    }
}
