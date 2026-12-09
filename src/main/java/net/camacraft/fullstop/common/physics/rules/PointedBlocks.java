package net.camacraft.fullstop.common.physics.rules;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.camacraft.camafy.compat.gravity.GravityFrame;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.physics.VanillaFall;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.capability.FullStopCapability;
import net.camacraft.fullstop.common.data.Collision;
import net.camacraft.fullstop.server.physics.damage.DamageMitigation;
import net.camacraft.fullstop.server.physics.damage.FullStopDamageSources;
import net.camacraft.fullstop.server.physics.damage.KineticDamageCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static net.camacraft.fullstop.FullStopConfig.SERVER;

/**
 * Pointed blocks, from data: running, falling or being driven into a block's point hurts more the faster it is met
 * ({@code pointedBlocks} in the server config). The owner, 2026-10-24: "FullStop should have another data driven thing
 * ... for pointed things like drip-stone etc, but also the bamboo spikes from supplementaries. Moving faster into the
 * spikes should deal more damage, same as a ship with spikes moving faster when hitting an entity."
 *
 * <p><b>Data:</b> {@code data/<namespace>/fullstop/pointed_blocks/<name>.json}, one rule per file:
 * <pre>{@code
 * {
 *   "blocks": ["minecraft:pointed_dripstone", "#mymod:spikes"],  // ids and tags; unknown ids are skipped
 *   "point": "vertical_direction",  // a block-state property holding the point's direction (dripstone's
 *                                   // vertical_direction, the spikes' facing), a fixed
 *                                   // direction ("up", "north", ...), or "all" (pointed on every side)
 *   "passable": false,              // true: the point is inside the block's space (a thin base plate):
 *                                   // met from entityInside, as Supplementaries' bamboo spikes
 *   "multiplier": 2.0,              // optional: damage per m/s over the threshold; default the server
 *                                   // config's dripstoneDamageMultiplier
 *   "threshold": 5.0,               // optional, m/s: where the speed starts to add; default Full Stop's
 *                                   // own damage threshold along the point (vertical or horizontal)
 *   "min_speed": 4.0,               // below this into the point nothing happens (default 4.0)
 *   "side_damage": 2.0,             // optional: a flat hit for ramming its side (default none)
 *   "damage_type": "minecraft:stalagmite"  // optional: the damage type of a hit into the point
 * }
 * }</pre>
 * A later file naming the same block replaces an earlier one. Into the point means moving against the point's
 * direction: the speed into it is the velocity (relative to the block; a ship block's own motion and rotation counted)
 * along the opposite of the point, and it must be most of the motion (within 60 degrees). Such a hit deals
 * {@code (1 + max(speed - threshold, 0) * multiplier) * kineticDamageMultiplier}; in VANILLA_PARITY mode vanilla's
 * stalagmite rule ({@code (fall distance - 1) * multiplier}) for the fall distance of that speed. Pointed dripstone keeps
 * the numbers of its old hardcoded rule for a ram into a point.
 *
 * <p><b>Landings:</b> a point that stands up along the body's own up (its gravity frame) hurts a body that comes down on
 * it from the rule's least speed, whatever the body's speed across (a sprint-jump onto a tip lands on it as squarely as
 * a drop does), found from what holds its feet when the rays missed it ({@link #withLanding}): the rays take floors only
 * from 10 m/s down and can pass beside a narrow tip, so before 2.0.13 a hop onto a dripstone tip never met its point.
 * With the vanilla fall curve (the default) a landing costs vanilla's stalagmite for the fall that lands at that speed,
 * {@code (blocks + 2 - safeFallDistance) * multiplier}, and at least a point ({@link #LANDING_LEAST}). Only the point's
 * own face counts: a body that strikes the side of a vertical point, or lands on the floor beside it, meets a plain
 * block. A body rising into a hanging point is hurt by it only from the speed a ceiling starts to hurt at
 * ({@link #leastSpeed}): a jump into a stalactite costs nothing, as in vanilla; a launch into one more than a ceiling.
 *
 * <p><b>Where:</b> a block impact ({@link KineticDamageCalculator}, {@link #collisionHit}), a passable point met from
 * inside its block ({@link #entityInside}, mixin {@code PointedEntityInsideMixin}), and a ship's hull: a body running
 * into a ship's point, or a ship's point struck into a body ({@link #hullDamage}), the point turned with the ship.
 */
@Mod.EventBusSubscriber(modid = FullStop.MODID)
public final class PointedBlocks {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().create();
    /** Into the point means most of the motion: within 60 degrees of straight at it. */
    private static final double INTO_COS = 0.5;
    /** A ship's point aims at a body when it is within 45 degrees of the contact normal. */
    private static final double AIM_COS = 0.7;
    /** A side ram's least stopping force (m/s): about walking pace, as dripstone's sideways rule had it. */
    private static final double SIDE_MIN_STOPPING = 2.0;
    /** A point stands along the body's up (or down) when within about 45 degrees of it. */
    private static final double VERTICAL_COS = 0.7;
    /** The least a landing on an upward point costs (points, before kineticDamageMultiplier): half a heart. */
    public static final double LANDING_LEAST = 1.0;
    /** Below this much speed lost along the body's down (m/s) no landing is looked for under its feet. */
    private static final double LANDING_LOOK_MPS = 2.0;
    /** How far under the feet (blocks) a landing looks for the point that holds them. */
    private static final double FEET_PROBE = 0.05;

    /** One rule from data. {@code point} null with {@code all}: every side is a point. */
    public record Rule(ResourceLocation id, List<Block> blocks, List<TagKey<Block>> tags, @Nullable String property,
                       @Nullable Direction fixed, boolean all, boolean passable, double multiplier, double threshold,
                       double minSpeed, double sideDamage, @Nullable ResourceKey<DamageType> damageType) {

        /** The point's direction in the block's own frame, or null when the state doesn't say (or every side is one). */
        @Nullable
        public Direction tip(BlockState state) {
            if (fixed != null) return fixed;
            if (property == null) return null;
            for (Property<?> p : state.getProperties()) {
                if (p.getName().equals(property) && state.getValue(p) instanceof Direction d) return d;
            }
            return null;
        }

        public double multiplierOrDefault() {
            return Double.isNaN(multiplier) ? SERVER.dripstoneDamageMultiplier.get() : multiplier;
        }
    }

    /**
     * A hit into a point: the rule, the struck state, the speed into the point (m/s), the point's direction in the
     * world, and whether it is a landing (a body that gravity pulls came down on a point standing up along its up).
     */
    public record Hit(Rule rule, BlockState state, double speed, Vec3 tip, boolean landing) {
    }

    private static volatile Map<Block, Rule> byBlock = Map.of();
    private static volatile List<Rule> byTag = List.of();
    private static volatile int epoch;

    private PointedBlocks() {
    }

    /** Bumped whenever the rules or the tags change: the per-state caches read the rules again. */
    public static int epoch() {
        return epoch;
    }

    public static boolean enabled() {
        return SERVER.pointedBlocks.get();
    }

    /** The rule for a state, or null when it isn't pointed. */
    @Nullable
    public static Rule ruleFor(BlockState state) {
        Map<Block, Rule> blocks = byBlock;
        Rule rule = blocks.get(state.getBlock());
        if (rule != null) return rule;
        for (Rule r : byTag) {
            for (TagKey<Block> tag : r.tags()) {
                if (state.is(tag)) return r;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        epoch++;
    }

    private static final class Loader extends SimpleJsonResourceReloadListener {
        Loader() {
            super(GSON, "fullstop/pointed_blocks");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
            Map<Block, Rule> blocks = new IdentityHashMap<>();
            List<Rule> tagged = new ArrayList<>();
            files.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
                try {
                    Rule rule = parse(e.getKey(), e.getValue().getAsJsonObject());
                    if (rule == null) return;
                    for (Block b : rule.blocks()) blocks.put(b, rule);
                    if (!rule.tags().isEmpty()) tagged.add(0, rule); // a later file's tags are asked first
                } catch (RuntimeException ex) {
                    LOGGER.warn("[FullStop] pointed block rule {} can't be read: {}", e.getKey(), ex.toString());
                }
            });
            byBlock = blocks;
            byTag = List.copyOf(tagged);
            epoch++;
            LOGGER.info("[FullStop] {} pointed blocks from data ({} rules by tag)", blocks.size(), tagged.size());
        }
    }

    @Nullable
    static Rule parse(ResourceLocation id, JsonObject o) {
        List<Block> blocks = new ArrayList<>();
        List<TagKey<Block>> tags = new ArrayList<>();
        JsonArray list = o.getAsJsonArray("blocks");
        if (list != null) {
            for (JsonElement el : list) {
                String s = el.getAsString();
                if (s.startsWith("#")) {
                    tags.add(TagKey.create(Registries.BLOCK, new ResourceLocation(s.substring(1))));
                } else {
                    ResourceLocation key = new ResourceLocation(s);
                    // a rule for another mod's block loads fine without that mod: its id is skipped
                    if (ForgeRegistries.BLOCKS.containsKey(key)) blocks.add(ForgeRegistries.BLOCKS.getValue(key));
                }
            }
        }
        if (blocks.isEmpty() && tags.isEmpty()) {
            LOGGER.debug("[FullStop] pointed block rule {} names no block that is here; skipped", id);
            return null;
        }
        String point = o.has("point") ? o.get("point").getAsString().toLowerCase(Locale.ROOT) : "all";
        Direction fixed = Direction.byName(point);
        boolean all = point.equals("all");
        String property = fixed == null && !all ? point : null;
        ResourceKey<DamageType> type = o.has("damage_type")
                ? ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(o.get("damage_type").getAsString())) : null;
        return new Rule(id, List.copyOf(blocks), List.copyOf(tags), property, fixed, all,
                o.has("passable") && o.get("passable").getAsBoolean(),
                o.has("multiplier") ? o.get("multiplier").getAsDouble() : Double.NaN,
                o.has("threshold") ? o.get("threshold").getAsDouble() : Double.NaN,
                o.has("min_speed") ? o.get("min_speed").getAsDouble() : 4.0,
                o.has("side_damage") ? o.get("side_damage").getAsDouble() : 0.0,
                type);
    }

    // ------------------------------------------------------------------
    // The damage of a hit into a point
    // ------------------------------------------------------------------

    /**
     * The damage of meeting a point at {@code speed} m/s, kineticDamageMultiplier included.
     *
     * @param vertical   the point stands along the body's up (the vertical threshold, unless weightless)
     * @param jumpBonus  vanilla's Jump Boost allowance (a fall onto an upward point), else 0
     */
    public static double damage(Rule rule, double speed, boolean vertical, boolean weightless, double jumpBonus) {
        return damage(rule, speed, vertical, weightless, jumpBonus, false);
    }

    /**
     * As above; {@code landing}: a body came down on a point standing up along its up. A landing costs at least
     * {@link #LANDING_LEAST}; with the vanilla fall curve (the default) it costs vanilla's stalagmite for the fall that
     * lands at {@code speed}: two blocks more than that fall, past {@code safeFallDistance}, times the multiplier (with
     * the defaults 1 for a hop onto a tip or a jump on it, 3.6 for a 3-block fall, 8.4 for 5 and 18.6 for 10). A rule
     * with a threshold of its own keeps the straight line from that threshold.
     */
    public static double damage(Rule rule, double speed, boolean vertical, boolean weightless, double jumpBonus, boolean landing) {
        double multiplier = rule.multiplierOrDefault();
        double kinetic = SERVER.kineticDamageMultiplier.get();
        double least = landing ? LANDING_LEAST : 0.0;
        if (SERVER.fallDamageMode.get() == FullStopConfig.FallDamageMode.VANILLA_PARITY) {
            // vanilla's stalagmite: causeFallDamage(distance + 2, 2.0) -> (d + 2 - 3 - jump) points, times the multiplier
            double dist = VanillaFall.equivalentFallDistance(speed);
            return Math.max(Math.max(dist - 1.0 - jumpBonus, 0.5) * multiplier, least) * kinetic;
        }
        if (landing && Double.isNaN(rule.threshold()) && KineticDamageCalculator.vanillaFallCurve()) {
            double blocks = VanillaFall.equivalentFallDistance(speed) + 2.0 - SERVER.safeFallDistance.get() - jumpBonus;
            return Math.max(blocks * multiplier, least) * kinetic;
        }
        double threshold = !Double.isNaN(rule.threshold()) ? rule.threshold()
                : vertical && !weightless ? KineticDamageCalculator.verticalThresholdMps()
                : SERVER.velocityDamageThresholdHorizontal.get();
        return Math.max(1.0 + Math.max(speed - threshold, 0.0) * multiplier, least) * kinetic;
    }

    /**
     * The least speed into {@code hit}'s point that counts: the rule's own, except for a body rising into a point that
     * hangs down along its down (a stalactite above a jumper; not in zero gravity), which must come at least as fast as
     * a ceiling starts to hurt at (the vertical threshold; in VANILLA_PARITY the speed of a fall of vanilla's safe
     * distance). A jump into a hanging tip costs nothing, as in vanilla, and no concussion.
     */
    public static double leastSpeed(Hit hit, GravityFrame frame, boolean weightless) {
        double least = hit.rule().minSpeed();
        if (weightless || hit.landing() || frame.vertical(hit.tip()) > -VERTICAL_COS) return least;
        double ceiling = SERVER.fallDamageMode.get() == FullStopConfig.FallDamageMode.VANILLA_PARITY
                ? VanillaFall.impactSpeedForFallDistance(VanillaFall.SAFE_FALL_DISTANCE)
                : KineticDamageCalculator.verticalThresholdMps();
        return Math.max(least, ceiling);
    }

    /** A ram of a pointed block's side: its flat side damage (0 when it has none), kineticDamageMultiplier included. */
    public static double sideDamage(Rule rule) {
        return rule.sideDamage() * SERVER.kineticDamageMultiplier.get();
    }

    // ------------------------------------------------------------------
    // Block impacts (KineticDamageCalculator)
    // ------------------------------------------------------------------

    /**
     * The first struck block of {@code collision} whose point the body ran into, or null: the body's velocity before
     * the impact and the speed it lost this tick (world frame, m/s) from its capability. A landing (a body gravity pulls
     * coming down on a point that stands up along its up) counts whatever the body's speed across; any other hit must
     * be most of the motion (within 60 degrees of straight at the point). A world block must have been struck on the
     * point's own face (a point on every side: any face): the side of a stalagmite, or the floor beside it, is no
     * point. A ship's block is judged by the cone alone (its hit faces are the ship's; the hull's own contact rules
     * decide its side in {@link #hullDamage}).
     */
    @Nullable
    public static Hit collisionHit(Entity entity, FullStopCapability cap, Collision collision) {
        if (!enabled() || collision.blockStates.isEmpty()) return null;
        Vec3 before = cap.getPreImpactWorldVelocity();
        Vec3 lost = before.subtract(cap.getCurrentWorldVelocity());
        GravityFrame frame = cap.getFrame();
        boolean weightless = cap.isWeightless();
        Level level = entity.level();
        for (int i = 0; i < collision.blockStates.size(); i++) {
            BlockState state = collision.blockStates.get(i);
            Rule rule = ruleFor(state);
            if (rule == null) continue;
            BlockPos pos = i < collision.impactedPositions.size() ? collision.impactedPositions.get(i) : null;
            Vec3 tip = worldTip(level, pos, rule, state, before);
            if (tip == null) continue;
            double into = -before.dot(tip);
            if (!(into > 0.0)) continue;
            if (!rule.all() && pos != null && !Ships.inShipyard(level, pos)) {
                BlockHitResult hit = i < collision.impactedHits.size() ? collision.impactedHits.get(i) : null;
                if (hit == null || hit.getDirection() != rule.tip(state)) continue;
            }
            boolean landing = !weightless && frame.vertical(tip) > VERTICAL_COS;
            if (!landing && into < INTO_COS * before.length()) continue;
            double stopped = -lost.dot(tip);
            return new Hit(rule, state, stopped, tip, landing);
        }
        return null;
    }

    /**
     * {@code rays} with the pointed block a landing came down on put first, when the rays didn't meet its point: the
     * body has just landed (on the ground or with a vertical hit, having lost at least {@link #LANDING_LOOK_MPS} along its
     * own down this tick, gravity pulling it) and a world block holding its feet is a point standing up along its up
     * (its collision shape reaches into the thin slab under the feet). The rays look for floors only from 10 m/s down and
     * can pass beside a narrow tip. Returns {@code rays} itself (nothing allocated) whenever there is no such landing.
     * Cost: three field reads for a body that isn't landing; a landing reads the few cells under its feet and their
     * pointed rules (a map lookup each), and the collision shape only of a pointed block.
     * Ship decks are found by Full Stop's ship contacts ({@code ShipEntityHits}, {@link #hullDamage}).
     */
    public static Collision withLanding(Entity entity, FullStopCapability cap, Collision rays) {
        // field reads first: this runs for every moving body every tick, and only a landing goes further
        if (!(cap.getVerticalStoppingForce() >= LANDING_LOOK_MPS) || cap.isWeightless() || !enabled()) return rays;
        if (!entity.onGround() && !cap.hadRecentVerticalHit()) return rays;
        GravityFrame frame = cap.getFrame();
        // it came down: the vertical stop was a landing, not a rise into a ceiling
        if (!(frame.vertical(cap.getPreImpactWorldVelocity()) < 0.0)) return rays;
        Hit already = collisionHit(entity, cap, rays);
        if (already != null && already.landing()) return rays;
        if (!(entity.level() instanceof net.minecraft.server.level.ServerLevel level)) return rays;

        // the slab just under the feet, along the frame's (nearest axis) down
        AABB box = entity.getBoundingBox();
        double probe = FEET_PROBE;
        AABB feet = switch (frame.nearestUp()) {
            case UP -> new AABB(box.minX, box.minY - probe, box.minZ, box.maxX, box.minY + 1.0e-4, box.maxZ);
            case DOWN -> new AABB(box.minX, box.maxY - 1.0e-4, box.minZ, box.maxX, box.maxY + probe, box.maxZ);
            case EAST -> new AABB(box.minX - probe, box.minY, box.minZ, box.minX + 1.0e-4, box.maxY, box.maxZ);
            case WEST -> new AABB(box.maxX - 1.0e-4, box.minY, box.minZ, box.maxX + probe, box.maxY, box.maxZ);
            case SOUTH -> new AABB(box.minX, box.minY, box.minZ - probe, box.maxX, box.maxY, box.minZ + 1.0e-4);
            case NORTH -> new AABB(box.minX, box.minY, box.maxZ - 1.0e-4, box.maxX, box.maxY, box.maxZ + probe);
        };
        int x0 = net.minecraft.util.Mth.floor(feet.minX), x1 = net.minecraft.util.Mth.floor(feet.maxX);
        int y0 = net.minecraft.util.Mth.floor(feet.minY), y1 = net.minecraft.util.Mth.floor(feet.maxY);
        int z0 = net.minecraft.util.Mth.floor(feet.minZ), z1 = net.minecraft.util.Mth.floor(feet.maxZ);
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 64) return rays;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                // never a chunk that may still be generating: the one the feet stand in is loaded, or nothing is read
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                for (int y = y0; y <= y1; y++) {
                    BlockState state = chunk.getBlockState(at.set(x, y, z));
                    Rule rule = ruleFor(state);
                    if (rule == null || rule.passable()) continue;
                    Direction d = rule.tip(state);
                    if (d == null) continue;
                    Vec3 tip = new Vec3(d.getStepX(), d.getStepY(), d.getStepZ());
                    if (frame.vertical(tip) <= VERTICAL_COS) continue;
                    VoxelShape shape = state.getCollisionShape(level, at, CollisionContext.of(entity));
                    if (shape.isEmpty()) continue;
                    if (!Shapes.joinIsNotEmpty(shape.move(x, y, z), Shapes.create(feet), BooleanOp.AND)) continue;
                    BlockPos pos = at.immutable();
                    Vec3 point = feet.getCenter();
                    List<BlockState> states = new ArrayList<>(rays.blockStates.size() + 1);
                    List<BlockPos> positions = new ArrayList<>(rays.impactedPositions.size() + 1);
                    List<BlockHitResult> hits = new ArrayList<>(rays.impactedHits.size() + 1);
                    states.add(state);
                    positions.add(pos);
                    hits.add(new BlockHitResult(point, d, pos, false));
                    states.addAll(rays.blockStates);
                    positions.addAll(rays.impactedPositions);
                    hits.addAll(rays.impactedHits);
                    Collision.CollisionType type = rays.collisionType == Collision.CollisionType.NONE
                            || rays.collisionType == Collision.CollisionType.WATER ? Collision.CollisionType.SOLID : rays.collisionType;
                    return new Collision(type, states, positions, hits);
                }
            }
        }
        return rays;
    }

    /** The first struck pointed block of {@code collision} (whatever side was met), or null. */
    @Nullable
    public static Rule anyStruck(Collision collision) {
        if (!enabled()) return null;
        for (BlockState state : collision.blockStates) {
            Rule rule = ruleFor(state);
            if (rule != null) return rule;
        }
        return null;
    }

    /**
     * The point's direction in the world for a state at {@code pos} (a ship block's turned with its ship); for a block
     * pointed on every side the direction straight back at the mover ({@code motion}). Null when it has none.
     */
    @Nullable
    public static Vec3 worldTip(Level level, @Nullable BlockPos pos, Rule rule, BlockState state, Vec3 motion) {
        if (rule.all()) {
            double len = motion.length();
            return len < 1.0e-9 ? null : motion.scale(-1.0 / len);
        }
        Direction d = rule.tip(state);
        if (d == null) return null;
        Vec3 tip = new Vec3(d.getStepX(), d.getStepY(), d.getStepZ());
        if (pos != null && Ships.inShipyard(level, pos)) {
            ShipRef ship = Ships.managing(level, pos);
            Quaterniond rotation = ship == null ? null : ship.rotation();
            if (rotation != null) {
                Vector3d v = rotation.transform(new Vector3d(tip.x, tip.y, tip.z));
                tip = new Vec3(v.x, v.y, v.z);
            }
        }
        return tip;
    }

    // ------------------------------------------------------------------
    // Ship hulls
    // ------------------------------------------------------------------

    /**
     * A ship's pointed hull block and a body meeting it: the point's damage when it aims at the body (within 45 degrees
     * of {@code normal}, the contact normal from the hull toward the body) and {@code speed} (m/s, the closing speed lost)
     * reaches the rule's least speed; else 0.
     */
    public static double hullDamage(Entity body, ShipRef ship, BlockState hull, Vec3 normal, double speed, GravityFrame frame,
                                    boolean weightless) {
        if (!enabled() || ship == null) return 0.0;
        Rule rule = ruleFor(hull);
        if (rule == null || speed < rule.minSpeed()) return 0.0;
        Vec3 tip;
        if (rule.all()) {
            tip = normal;
        } else {
            Direction d = rule.tip(hull);
            Quaterniond rotation = ship.rotation();
            if (d == null || rotation == null) return 0.0;
            Vector3d v = rotation.transform(new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ()));
            tip = new Vec3(v.x, v.y, v.z);
        }
        if (tip.dot(normal) < AIM_COS) return 0.0;
        // a body that came down on a ship's point standing up along its up: a landing, as on a world block
        boolean landing = !weightless && frame.vertical(tip) > VERTICAL_COS;
        double jump = landing && body instanceof LivingEntity living ? VanillaFall.jumpBoostBonus(living) : 0.0;
        return damage(rule, speed, Math.abs(frame.vertical(tip)) > VERTICAL_COS, weightless, jump, landing);
    }

    // ------------------------------------------------------------------
    // Passable points (entityInside)
    // ------------------------------------------------------------------

    /**
     * A body inside a passable pointed block's space ({@code BlockStateBase.entityInside}, before the block's own
     * handling): the point's damage when it moves into it at the rule's least speed or more. The block's own damage
     * (Supplementaries' spikes: 3 above the base) stays; vanilla's hurt cooldown keeps the larger of the two.
     */
    public static void entityInside(Rule rule, BlockState state, Level level, BlockPos pos, Entity entity) {
        if (level.isClientSide || !rule.passable() || !enabled()) return;
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) return;
        if (entity instanceof Player p && (p.isCreative() || p.isSpectator())) return;
        if (DamageImmunityRules.isDamageImmune(living)) return;
        FullStopCapability cap = FullStopCapability.grabCapability(entity);
        if (cap == null) return;
        Vec3 v = cap.getPreImpactWorldVelocity();
        if (Ships.inShipyard(level, pos)) {
            ShipRef ship = Ships.managing(level, pos);
            Vec3 world = ship == null ? null : ship.toWorld(Vec3.atCenterOf(pos));
            Vec3 hullV = ship == null || world == null ? null : ship.velocityAt(world);
            if (hullV != null) v = v.subtract(hullV);
        }
        Vec3 tip = worldTip(level, pos, rule, state, v);
        if (tip == null) return;
        double speed = -v.dot(tip);
        if (speed < rule.minSpeed() || speed < INTO_COS * v.length()) return;
        GravityFrame frame = cap.getFrame();
        boolean vertical = Math.abs(frame.vertical(tip)) > 0.7;
        boolean fall = vertical && frame.vertical(tip) > 0.0 && !cap.isWeightless();
        double amount = damage(rule, speed, vertical, cap.isWeightless(), 0.0);
        boolean upward = vertical && frame.vertical(tip) < 0.0;
        // the block's own damage right after (Supplementaries' spikes' 3) carries this speed in a death message too
        net.camacraft.fullstop.server.physics.damage.ImpactDeaths.noteHit(entity, speed);
        float dealt = DamageMitigation.applyArmorReduction(living, (float) amount, fall, upward, fall);
        if (dealt < 1.0f) return;
        living.hurt(source(entity, rule, speed, fall), dealt);
    }

    /**
     * The damage source of a hit into a point: the rule's damage type (Full Stop's kinetic one when it has none or its
     * mod is missing), with the speed in its death message, as a point met by a landing or a ram has
     * ({@code KineticDamageCalculator}). Before, a body that fell into Supplementaries' spikes and died of this hit read
     * "was impaled on a spike" with no speed: the source was the plain damage type.
     */
    public static DamageSource source(Entity entity, Rule rule, double speed, boolean fall) {
        return FullStopDamageSources.kineticSelf(entity, FullStopDamageSources.velocityDisplay(speed), fall, false, fall,
                rule.damageType(), false);
    }
}
