package net.camacraft.fullstop.common.physics.rules;

import net.camacraft.fullstop.FullStopConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Bosses keep their arenas (2.0.21, {@code bossesKeepTheirArenas}). A boss fights with leaps, lunges and slams that its
 * own mod wrote for a room that stays whole: read as impacts they broke the floor under it (Iron's Spells 'n Spellbooks'
 * Tyros jumps, comes down through the citadel's one layer of blackstone into the netherrack below, suffocates there and
 * digs on with its own "break what I am stuck in" move). So a boss's own impacts break, crack and crater no block, and
 * hurt it not: it is not asked whether it may grief ({@code BlockAlterRules.mayGrief}), it counts as
 * {@code DamageImmunityRules.isDamageImmune}, and it never passes into loose blocks at speed ({@code BlockPhasing}: a boss
 * of a desert arena leaping onto its sand would bury itself). A mob the boss has just knocked away breaks no block
 * either ({@link #sparesBlocks}); a player it throws is judged as before.
 *
 * <p>A boss is an entity of {@code #fullstop:arena_bosses} (which takes in {@code #forge:bosses} and {@code #c:bosses},
 * where the mods of a pack list theirs), or one whose class says so: a class or interface of its own mod named
 * "...Boss...", or in a package {@code boss} (Twilight Forest's {@code entity.boss}, Cataclysm's {@code ..._Boss_Monster}),
 * worked out once per class. A boss a player rides is the player's: their impact, as any steed's.
 */
public final class Bosses {
    private Bosses() {}

    public static final TagKey<EntityType<?>> ARENA_BOSSES = TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,
            new net.minecraft.resources.ResourceLocation("fullstop", "arena_bosses"));

    private static final ClassValue<Boolean> BOSS_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return namedBoss(type);
        }
    };

    /** Whether {@code entity} is a boss whose own impacts are switched off ({@code bossesKeepTheirArenas}). */
    public static boolean keepsArena(@Nullable Entity entity) {
        return entity != null && FullStopConfig.SERVER.bossesKeepTheirArenas.get() && isBoss(entity);
    }

    /**
     * Whether what {@code cause} does to blocks is a boss's doing: the boss itself, or what it shot, threw or called up
     * (a projectile, a thrown item or any other body that names its owner the game's way, and a mob owned as a pet is,
     * whose owner is a boss), or a mob that a boss was the last to hurt or that is within {@link #ARENA_REACH} blocks of a
     * living boss. A boss's fire bolt broke a pane of its own keep's glass while the boss itself broke
     * nothing (measured in Iron's citadel).
     */
    public static boolean sparesBlocks(@Nullable Entity cause) {
        if (cause == null || !FullStopConfig.SERVER.bossesKeepTheirArenas.get()) return false;
        if (isBoss(cause)) return true;
        Entity owner = null;
        if (cause instanceof net.minecraft.world.entity.TraceableEntity traceable) owner = traceable.getOwner();
        else if (cause instanceof net.minecraft.world.entity.OwnableEntity ownable) owner = ownable.getOwner();
        if (owner != null && owner != cause && isBoss(owner)) return true;
        // a mob the boss has just knocked away (the game remembers who last hurt a mob for five seconds): Tyros flings
        // its own citadel keepers across the keep, and at 10 m/s they went through its book stacks. A player the boss
        // throws is still the player's own impact.
        if (cause instanceof net.minecraft.world.entity.LivingEntity living
                && !(cause instanceof net.minecraft.world.entity.player.Player)) {
            net.minecraft.world.entity.LivingEntity by = living.getLastHurtByMob();
            if (by != null && by != cause && isBoss(by)) return true;
            // and any mob in a boss's room: a keeper thrown without a hurt (a spell's push, the boss's leap landing
            // beside it) crossed the keep at 26 m/s. Asked only when an impact is about to break blocks; the answer
            // is kept for half a second per body.
            return bossNear(living);
        }
        return false;
    }

    /** How far from a living boss a mob's impacts break no block. */
    public static final double ARENA_REACH = 32;
    private static final java.util.Map<Entity, long[]> NEAR = new java.util.WeakHashMap<>();

    private static boolean bossNear(net.minecraft.world.entity.LivingEntity mob) {
        if (mob.level().isClientSide) return false;
        long now = mob.level().getGameTime();
        long[] known = NEAR.get(mob);
        if (known != null && now - known[0] >= 0 && now - known[0] < 10) return known[1] != 0;
        boolean near = !mob.level().getEntities(mob, mob.getBoundingBox().inflate(ARENA_REACH),
                e -> e.isAlive() && isBoss(e)).isEmpty();
        NEAR.put(mob, new long[] {now, near ? 1 : 0});
        return near;
    }

    /** Whether {@code entity} is a boss: by the tag, or by what its class is called. */
    public static boolean isBoss(Entity entity) {
        return entity.getType().is(ARENA_BOSSES) || BOSS_CLASS.get(entity.getClass());
    }

    /**
     * Every class up to the game's own Entity, and every interface its mods' classes name. The interfaces of the game's
     * own classes are left out: other mods' mixins hang theirs on Mob and LivingEntity, and one named "...Boss..." there
     * would make a boss of every mob (the rule {@code RideBlacklist} reads classes by).
     */
    private static boolean namedBoss(Class<?> type) {
        Set<Class<?>> seen = new HashSet<>();
        ArrayDeque<Class<?>> todo = new ArrayDeque<>();
        todo.add(type);
        while (!todo.isEmpty()) {
            Class<?> c = todo.poll();
            if (c == Entity.class || c == Object.class || !seen.add(c)) continue;
            String name = c.getName();
            if (!name.startsWith("net.minecraft.")) {
                String lower = name.toLowerCase(Locale.ROOT);
                String simple = lower.substring(lower.lastIndexOf('.') + 1);
                if (simple.contains("boss") || lower.contains(".boss.") || lower.contains("_boss.") || lower.contains(".bosses.")) return true;
                for (Class<?> i : c.getInterfaces()) todo.add(i);
            }
            if (c.getSuperclass() != null) todo.add(c.getSuperclass());
        }
        return false;
    }

    /** For the command: how {@code entity} is judged. */
    public static String describe(Entity entity) {
        boolean tag = entity.getType().is(ARENA_BOSSES);
        boolean named = BOSS_CLASS.get(entity.getClass());
        if (!tag && !named) return "no boss";
        return "a boss (" + (tag ? "#fullstop:arena_bosses" : "by its class " + entity.getClass().getSimpleName()) + ")"
                + (FullStopConfig.SERVER.bossesKeepTheirArenas.get() ? ": its own impacts break no block and hurt it not" : "; bossesKeepTheirArenas is off");
    }
}
