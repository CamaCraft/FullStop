package net.camacraft.fullstop.server.physics.interaction;

import net.camacraft.camafy.config.IdMatcher;
import net.camacraft.camafy.npc.NpcLooks;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.mixin.EntityPassengerInvoker;
import net.camacraft.fullstop.common.physics.rules.FullStopTags;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PlayerRideable;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.Saddleable;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.npc.Npc;
import net.minecraft.world.item.trading.Merchant;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static net.camacraft.fullstop.FullStopConfig.SERVER;

/**
 * What a landing never rides (2.0.18): Entity Riding mounts a body on the mob, boat or cart it comes down on, and some
 * things make no sense as a mount (a summoned sword, a trader, a boss, somebody's NPC). An entity this class refuses is
 * simply not mounted; the landing is what it would be with Entity Riding off. In this order:
 * <ol>
 *   <li>the config list {@code entityRidingBlacklist}: never ridden;</li>
 *   <li>the config list {@code entityRidingAllowed}: ridden, whatever follows says;</li>
 *   <li>the entity type tag {@code #fullstop:riding_blacklist}: never ridden;</li>
 *   <li>the entity type tag {@code #fullstop:riding_allowed}: ridden, whatever the general rules say;</li>
 *   <li>the general rules, each of which a server can switch off by name ({@code entityRidingRulesOff}):
 *   {@link #RULE_NPCS}, {@link #RULE_SUMMONS}, {@link #RULE_OWN_PETS}, {@link #RULE_TRADERS}, {@link #RULE_BOSSES},
 *   {@link #RULE_TELEPORTERS}, {@link #RULE_SOLID}, {@link #RULE_INVISIBLE}, {@link #RULE_SMALLER},
 *   {@link #RULE_NO_PASSENGERS}.</li>
 * </ol>
 * The lists' answer is kept per entity type and read again when tags reload or either config list changes; what a class
 * is (a summon, a boss, a trader, a steed) is worked out once per class; what is left reads a few fields of the one
 * entity, and all of it runs only when a rider has come down on something at a mount's speed, never per tick.
 */
public final class RideBlacklist {

    /** Camafy NPCs' characters, Camafy's combat-log bodies and whatever else is shown to clients as a player. */
    public static final String RULE_NPCS = "npcs";
    /** Magic summons: a class or interface in the entity's ancestry named "...Summon..." (Iron's Spells' {@code IMagicSummon}). */
    public static final String RULE_SUMMONS = "summons";
    /** What the rider owns or has tamed ({@code OwnableEntity}). */
    public static final String RULE_OWN_PETS = "own_pets";
    /** Villagers, wandering traders and other mods' merchants ({@code Npc}, {@code Merchant}). */
    public static final String RULE_TRADERS = "traders";
    /** Bosses by name: a class in the entity's ancestry named "...Boss..." or in a package of that name. */
    public static final String RULE_BOSSES = "bosses";
    /** Living things that are solid to stand on ({@code canBeCollidedWith}: a shulker): a landing on one is a landing. */
    public static final String RULE_SOLID = "solid";
    /** What can't be seen. */
    public static final String RULE_INVISIBLE = "invisible";
    /** Endermen of every mod ({@code EnderMan} and its subclasses): they teleport, and would take their rider into a wall. */
    public static final String RULE_TELEPORTERS = "teleporters";
    /**
     * A living mount smaller than its rider, by hitbox volume (a dog, a raccoon, a snail, a calf): Camafy weighs a mob
     * without a weight of its own by its hitbox, and at that density anything over half a cubic metre outweighs a player.
     */
    public static final String RULE_SMALLER = "smaller";
    /**
     * What refuses the rider as a passenger itself ({@code Entity.canAddPassenger}: SecurityCraft's sea boat for anyone
     * but its owner): Entity Riding mounts with force, which skips the question.
     */
    public static final String RULE_NO_PASSENGERS = "no_passengers";

    /** Camafy NPCs' entity tag on every character it makes, whatever its entity type. */
    private static final String NPC_TAG = "camafy_npc";
    /** Camafy's entity tag on a combat-log body. */
    private static final String COMBAT_BODY_TAG = "camafy_combat_body";

    private static final int CLASS_SUMMON = 1, CLASS_BOSS = 2, CLASS_TRADER = 4, CLASS_STEED = 8, CLASS_TELEPORTER = 16;

    private static final byte NONE = 0, NEVER_CONFIG = 1, ALLOWED_CONFIG = 2, NEVER_TAG = 3, ALLOWED_TAG = 4;

    private static final IdMatcher.Cached<EntityType<?>> NEVER = IdMatcher.cached(BuiltInRegistries.ENTITY_TYPE,
            "Full Stop entityRidingBlacklist", () -> list(true));
    private static final IdMatcher.Cached<EntityType<?>> ALLOWED = IdMatcher.cached(BuiltInRegistries.ENTITY_TYPE,
            "Full Stop entityRidingAllowed", () -> list(false));

    /** What the per-type answers were read under: the tags' epoch and the two compiled config lists. */
    private record Stamp(int tagEpoch, IdMatcher<EntityType<?>> never, IdMatcher<EntityType<?>> allowed) {
    }

    private static volatile Stamp stamp;
    private static final Map<EntityType<?>, Byte> LISTED = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Integer> CLASSES = new ConcurrentHashMap<>();

    private static volatile List<? extends String> rulesOffFrom;
    private static volatile Set<String> rulesOff = Set.of();

    private RideBlacklist() {
    }

    private static List<? extends String> list(boolean never) {
        if (!FullStopConfig.SERVER_SPEC.isLoaded()) return List.of();
        return never ? SERVER.entityRidingBlacklist.get() : SERVER.entityRidingAllowed.get();
    }

    /**
     * Why a landing does not ride {@code vehicle}, or null when nothing here holds it back: {@code "config"},
     * {@code "tag"} or {@code "rule:<name>"}.
     *
     * @param rider who would ride it, or null to ask about the entity alone (the rider's own pets are then not known)
     */
    @Nullable
    public static String refusal(Entity vehicle, @Nullable Entity rider) {
        byte listed = listed(vehicle.getType());
        if (listed == NEVER_CONFIG) return "config";
        if (listed == ALLOWED_CONFIG) return null;
        if (listed == NEVER_TAG) return "tag";
        if (listed == ALLOWED_TAG) return null;

        Set<String> off = rulesOff();
        if (!off.contains(RULE_NPCS) && shownAsAPerson(vehicle)) return "rule:" + RULE_NPCS;
        int kind = kindOf(vehicle.getClass());
        if ((kind & CLASS_STEED) == 0) {
            if ((kind & CLASS_SUMMON) != 0 && !off.contains(RULE_SUMMONS)) return "rule:" + RULE_SUMMONS;
            if (rider != null && !off.contains(RULE_OWN_PETS) && vehicle instanceof OwnableEntity owned
                    && rider.getUUID().equals(owned.getOwnerUUID())) {
                return "rule:" + RULE_OWN_PETS;
            }
        }
        if ((kind & CLASS_TRADER) != 0 && !off.contains(RULE_TRADERS)) return "rule:" + RULE_TRADERS;
        if ((kind & CLASS_BOSS) != 0 && !off.contains(RULE_BOSSES)) return "rule:" + RULE_BOSSES;
        if ((kind & CLASS_TELEPORTER) != 0 && !off.contains(RULE_TELEPORTERS)) return "rule:" + RULE_TELEPORTERS;
        if (vehicle instanceof LivingEntity && !off.contains(RULE_SOLID) && vehicle.canBeCollidedWith()) return "rule:" + RULE_SOLID;
        if (!off.contains(RULE_INVISIBLE) && vehicle.isInvisible()) return "rule:" + RULE_INVISIBLE;
        if (rider != null && (kind & CLASS_STEED) == 0 && vehicle instanceof LivingEntity && !off.contains(RULE_SMALLER)
                && smallerThan(vehicle, rider)) {
            return "rule:" + RULE_SMALLER;
        }
        if (rider != null && !off.contains(RULE_NO_PASSENGERS) && !vehicle.isVehicle()
                && !((EntityPassengerInvoker) vehicle).fullstop$canAddPassenger(rider)) {
            return "rule:" + RULE_NO_PASSENGERS;
        }
        return null;
    }

    /** Whether a landing may ride {@code vehicle} as far as this class goes. */
    public static boolean allows(Entity vehicle, @Nullable Entity rider) {
        return refusal(vehicle, rider) == null;
    }

    /** What the lists say about an entity type alone, for the command and the tests: "config", "allowed (config)", "tag", "allowed (tag)" or "none". */
    public static String listed(EntityType<?> type, boolean describe) {
        return switch (listed(type)) {
            case NEVER_CONFIG -> "config";
            case ALLOWED_CONFIG -> "allowed (config)";
            case NEVER_TAG -> "tag";
            case ALLOWED_TAG -> "allowed (tag)";
            default -> "none";
        };
    }

    // ---- the lists, per entity type -----------------------------------------------------------------------------

    private static byte listed(EntityType<?> type) {
        IdMatcher<EntityType<?>> never = NEVER.get();
        IdMatcher<EntityType<?>> allowed = ALLOWED.get();
        int epoch = FullStopTags.epoch();
        Stamp now = stamp;
        if (now == null || now.tagEpoch != epoch || now.never != never || now.allowed != allowed) {
            // tags reloaded (a data pack, /reload) or a config list changed: every answer is read again
            LISTED.clear();
            stamp = new Stamp(epoch, never, allowed);
        }
        Byte known = LISTED.get(type);
        if (known != null) return known;
        byte answer;
        if (never.matches(type)) answer = NEVER_CONFIG;
        else if (allowed.matches(type)) answer = ALLOWED_CONFIG;
        else if (type.is(FullStopTags.RIDING_BLACKLIST)) answer = NEVER_TAG;
        else if (type.is(FullStopTags.RIDING_ALLOWED)) answer = ALLOWED_TAG;
        else answer = NONE;
        LISTED.put(type, answer);
        return answer;
    }

    private static Set<String> rulesOff() {
        if (!FullStopConfig.SERVER_SPEC.isLoaded()) return Set.of();
        List<? extends String> list = SERVER.entityRidingRulesOff.get();
        if (list != rulesOffFrom) {
            Set<String> names = new HashSet<>();
            for (String name : list) {
                if (name != null) names.add(name.trim().toLowerCase(Locale.ROOT));
            }
            rulesOff = names;
            rulesOffFrom = list;
        }
        return rulesOff;
    }

    // ---- what a class is ----------------------------------------------------------------------------------------

    private static int kindOf(Class<?> type) {
        Integer known = CLASSES.get(type);
        if (known != null) return known;
        int kind = 0;
        if (PlayerRideable.class.isAssignableFrom(type) || Saddleable.class.isAssignableFrom(type)) kind |= CLASS_STEED;
        if (Npc.class.isAssignableFrom(type) || Merchant.class.isAssignableFrom(type)) kind |= CLASS_TRADER;
        if (EnderMan.class.isAssignableFrom(type)) kind |= CLASS_TELEPORTER;
        // Every class it is up to the game's own Entity, and every interface its mods' classes name. The interfaces of
        // the game's own classes are left out: other mods' mixins hang theirs on Mob and LivingEntity, and one named
        // "...Boss..." there would make a boss of every mob.
        Set<Class<?>> seen = new HashSet<>();
        ArrayDeque<Class<?>> todo = new ArrayDeque<>();
        todo.add(type);
        while (!todo.isEmpty()) {
            Class<?> c = todo.poll();
            if (c == Entity.class || c == Object.class || !seen.add(c)) continue;
            String name = c.getName();
            String simple = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            if (simple.contains("summon")) kind |= CLASS_SUMMON;
            if (simple.contains("boss") || name.contains(".boss.") || name.contains("_boss.")) kind |= CLASS_BOSS;
            // (an interface has no superclass, and the queue takes no null)
            if (c.getSuperclass() != null) todo.add(c.getSuperclass());
            if (!name.startsWith("net.minecraft.")) {
                for (Class<?> i : c.getInterfaces()) todo.add(i);
            }
        }
        CLASSES.put(type, kind);
        return kind;
    }

    /** Whether {@code vehicle}'s hitbox holds less than {@code rider}'s does standing (a crouched or gliding rider's is no measure). */
    private static boolean smallerThan(Entity vehicle, Entity rider) {
        double mount = (double) vehicle.getBbWidth() * vehicle.getBbWidth() * vehicle.getBbHeight();
        EntityDimensions standing = rider.getDimensions(Pose.STANDING);
        double body = (double) standing.width * standing.width * standing.height;
        return mount < body - 1.0e-4;
    }

    /** A character of Camafy NPCs, a combat-log body, or anything else Camafy shows to clients as a player. */
    private static boolean shownAsAPerson(Entity vehicle) {
        Set<String> tags = vehicle.getTags();
        if (!tags.isEmpty() && (tags.contains(NPC_TAG) || tags.contains(COMBAT_BODY_TAG))) return true;
        return NpcLooks.shown(vehicle);
    }

    /** For the command: everything this class knows about {@code vehicle} for {@code rider}. */
    public static String describe(Entity vehicle, @Nullable Entity rider) {
        int kind = kindOf(vehicle.getClass());
        StringBuilder what = new StringBuilder();
        if ((kind & CLASS_STEED) != 0) what.append(" steed");
        if ((kind & CLASS_SUMMON) != 0) what.append(" summon");
        if ((kind & CLASS_BOSS) != 0) what.append(" boss");
        if ((kind & CLASS_TRADER) != 0) what.append(" trader");
        if ((kind & CLASS_TELEPORTER) != 0) what.append(" teleporter");
        String refusal = refusal(vehicle, rider);
        return (refusal == null ? "may be ridden" : "never ridden (" + refusal + ")") + "; lists: " + listed(vehicle.getType(), true)
                + "; class:" + (what.isEmpty() ? " plain" : what);
    }
}
