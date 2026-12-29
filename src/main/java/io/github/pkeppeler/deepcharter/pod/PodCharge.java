package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.CaveIns;
import io.github.pkeppeler.deepcharter.layer.LastFloor;
import io.github.pkeppeler.deepcharter.ore.CompanyRockBlock;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The blasting charge (#509, ADR 0050) and the shaped charge (#526, ADR 0052), set from the seat of a resting pod: a
 * fuse, then a blast that clears {@code deepcharter:undiggable} (Company rock), the one thing that does.
 *
 * <p>Where it blasts is a {@link ChargeSite}, a volume and a facing, chosen by {@link ChargeSite#forPod} (ADR 0121):
 * the face of the pod's next sideways slab when that face holds Company rock and the pod is square to the compass,
 * else the slab under the pod. A pod off the compass facing Company rock is refused, and told to square up or turn off
 * the wall. The blast, the fuse's joints and sparks, and the refusals read only the site, so another way of placing a
 * charge (dropped in flight, #1644; by hand, #1656) builds a site and adds no blast.
 *
 * <ul>
 *   <li>A blasting charge clears the bore's face, Company rock and the natural rock round it, {@code chargeDepth} rows
 *       down or {@code chargeSideDepth} slabs ahead. Its hole may open onto lava, which then flows as into a bore.
 *   <li>A shaped charge is directed: from each cell of the face it clears Company rock along the facing to the first
 *       other block, at most {@code shapedDepth} rows down or {@code shapedSideDepth} slabs ahead, and nothing else
 *       (stone is the drill's). It is refused when a run ends on lava, which the jet would open. A gas pocket past a
 *       run is not cleared (the sounder is the answer), and a cavern under one is a drop.
 * </ul>
 *
 * <p>Rules: only blocks of {@link HazardBlocks#UNDIGGABLE} and {@link HazardBlocks#NATURAL_ROCK} go (so bricks,
 * lining, liner rings, structures, bedrock, crust and every fluid stay), and only in loaded chunks. A gas pocket in
 * the volume goes with the blast and vents no more, as in a gas blast. Every pod within {@code chargeReach} of the
 * volume takes {@code chargeDamage} less its distance share, the setter's too unless it gets clear: it climbs from a
 * charge below and backs away from one ahead (a wreck takes nothing; another charter's pod in reach is hurt, the risk
 * of a shared shaft). Every creature of the deep in reach takes {@code creatureDamage} the same way (#923).
 *
 * <p>A charge is never a suicide button: a pod cannot set one with no more hull than {@code chargeDamage} plus the
 * hard landing of a free fall to the bottom of the hole it opens under itself ({@link #dropRows}; none for a charge
 * ahead), since a pod left sitting on its charge takes the blast and then drops into the hole (a cavern already below
 * the hole is a drop of its own, as under the drill's last slab). A pilot who holds the rotor hovers through both. The
 * fuse belongs to the pod and is neither saved nor synced: a pod that is discarded or unloaded before the blast loses
 * it.
 */
public final class PodCharge {
    private static final int TICKS_PER_SECOND = 20;
    private static final int SPARK_EVERY_TICKS = 4;
    /** Carries a blast 64 blocks: past the 48 a launcher reaches, so its operator hears every shot (#923). */
    private static final float BLAST_VOLUME = 4f;
    /** Ticks after the blast is due that a widened joint waits before it closes again: a fuse that was lost leaves no crack behind. */
    private static final int CLOSE_GRACE_TICKS = 40;

    /**
     * Which charge: the blasting charge clears a small volume of rock, the shaped charge a Company rock column, and a
     * cube (dynamite or plastic explosives dropped or set by hand, #1644, #1656) the natural rock of its volume and
     * never Company rock.
     */
    public enum Kind {
        BLASTING,
        SHAPED,
        CUBE
    }

    /**
     * A burning fuse: the site it will clear, the kind of charge, the numbers of the tuning it was set with, and the
     * charter that set it.
     */
    public record Fuse(
            Kind kind,
            ChargeSite site,
            int ticksLeft,
            int startTicks,
            float damage,
            double reach,
            Optional<CharterId> blaster) {
        Fuse burned() {
            return new Fuse(kind, site, ticksLeft - 1, startTicks, damage, reach, blaster);
        }

        AABB volume() {
            return site.volume();
        }
    }

    /**
     * A charge of any kind has gone off, a pod's, a thrown, a dropped or a set one, or a gas pocket. Fires on the
     * server thread after the blast has cleared rock and hurt pods, with the volume it blew in.
     */
    public static final Event<Blasted> BLASTED =
            EventFactory.createArrayBacked(Blasted.class, listeners -> (level, volume, gas) -> {
                for (Blasted listener : listeners) {
                    listener.onBlasted(level, volume, gas);
                }
            });

    @FunctionalInterface
    public interface Blasted {
        /** {@code gas} says that it was a pocket of gas, which nobody set off on purpose. */
        void onBlasted(ServerLevel level, AABB volume, boolean gas);
    }

    /** Whether a blast leaves the block at a place as it is, asked of each that it would clear. */
    public static final Event<Spares> SPARES =
            EventFactory.createArrayBacked(Spares.class, listeners -> (level, at) -> {
                for (Spares listener : listeners) {
                    if (listener.spares(level, at)) {
                        return true;
                    }
                }
                return false;
            });

    @FunctionalInterface
    public interface Spares {
        boolean spares(ServerLevel level, BlockPos at);
    }

    /** What a blast costs a pod's hull, of the {@code damage} its distance leaves: none for one it spares. */
    @FunctionalInterface
    public interface Toll {
        float of(PodEntity pod, float damage);
    }

    private PodCharge() {}

    /**
     * A fuse of {@code ticks} for {@code kind} at {@code site}, with {@code tuning}'s blast, set by {@code blaster}.
     */
    public static Fuse fuse(Kind kind, ChargeSite site, int ticks, RepairTuning tuning, Optional<CharterId> blaster) {
        return new Fuse(kind, site, ticks, ticks, tuning.chargeDamage(), tuning.chargeReach(), blaster);
    }

    /** A distance in blocks as the action bar says it: whole when it is whole. */
    public static String blocksText(double blocks) {
        return blocks == Math.rint(blocks) ? String.valueOf((long) blocks) : String.format(Locale.ROOT, "%.1f", blocks);
    }

    /** The whole seconds of {@code ticks}, rounded up, as a countdown says them. */
    public static int seconds(int ticks) {
        return Mth.ceil(ticks / (double) TICKS_PER_SECOND);
    }

    /** The charter whose blast a blast from {@code pod} is: the pod's owner, or the pilot's charter when the pod has none. */
    public static Optional<CharterId> blasterOf(PodEntity pod) {
        return PodComponents.ownerCharter(pod)
                .or(() -> PodSeats.onWatch(pod) instanceof ServerPlayer pilot
                        ? Charters.readableCharterOf(pilot.level().getServer(), pilot.getUUID())
                        : Optional.empty())
                .map(Charter::id);
    }

    /**
     * Server only: sets a charge for {@code pod}, under it or, when it is square to the compass in front of Company
     * rock, on the face ahead. Empty when it is set (the caller uses the item up), or the reason it was not.
     */
    public static Optional<Component> set(PodEntity pod, RepairTuning tuning, Kind kind) {
        if (pod.fuse() != null) {
            return refusal("charge_burning");
        }
        ServerLevel level = (ServerLevel) pod.level();
        LoadedBlocks blocks = new LoadedBlocks(level);
        boolean shaped = kind == Kind.SHAPED;
        Optional<ChargeSite> chosen = ChargeSite.forPod(
                pod,
                blocks,
                shaped ? tuning.shapedDepth() : tuning.chargeDepth(),
                shaped ? tuning.shapedSideDepth() : tuning.chargeSideDepth());
        if (chosen.isEmpty()) {
            return refusal("charge_not_square");
        }
        ChargeSite site = chosen.get();
        Optional<String> refused = whyNot(level, kind, site);
        if (refused.isPresent()) {
            return refusal(refused.get());
        }
        int dropRows = dropRows(level, blocks, kind, site);
        float wrecking = wreckingHull(pod, tuning, dropRows);
        if (pod.hull() <= wrecking) {
            return Optional.of(Component.translatable(
                    hullLowKey(pod, site, dropRows),
                    String.format(Locale.ROOT, "%.1f", wrecking),
                    String.format(Locale.ROOT, "%.1f", pod.hull())));
        }
        Fuse fuse = fuse(kind, site, tuning.chargeFuseTicks(), tuning, blasterOf(pod));
        pod.setFuse(fuse);
        level.playSound(
                null, pod.getX(), pod.getY(), pod.getZ(), DeepSound.DRILL_DYNAMITE.event(), SoundSource.PLAYERS);
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot) {
            // action-bar: message.deepcharter.repair.charge_set message.deepcharter.repair.charge_set_sideways
            pilot.sendOverlayMessage(Component.translatable(
                    site.facing() == Direction.DOWN
                            ? "message.deepcharter.repair.charge_set"
                            : "message.deepcharter.repair.charge_set_sideways",
                    blocksText(tuning.chargeReach()),
                    seconds(fuse.ticksLeft())));
        }
        return Optional.empty();
    }

    /**
     * The refusal for a hull too low to live through the charge: the sideways line, which counts the blast alone, or,
     * under the pod, the line that names the loose ore when its rattle is part of the drop's cost, since that share
     * is on no gauge (#1686).
     */
    private static String hullLowKey(PodEntity pod, ChargeSite site, int dropRows) {
        if (site.facing() != Direction.DOWN) {
            return "message.deepcharter.repair.charge_hull_low_sideways";
        }
        return HardLanding.rattlesFreeFall(pod, dropRows)
                ? "message.deepcharter.repair.charge_hull_low_loose"
                : "message.deepcharter.repair.charge_hull_low";
    }

    /**
     * Why {@code kind} may not be set at {@code site}, as the reason's lang key after {@code
     * message.deepcharter.repair.} ({@code charge_no_company_rock}, {@code charge_opens_lava} or {@code
     * charge_no_rock}), or empty when it may: the refusals every way of placing a charge shares, each way wording them
     * for itself. A blasting charge needs Company rock somewhere in its volume; a shaped charge needs some column to
     * start in Company rock and none to end on lava; a cube needs natural rock it may clear.
     */
    public static Optional<String> whyNot(Level level, Kind kind, ChargeSite site) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        return switch (kind) {
            case SHAPED -> checkShaped(level, blocks, site);
            case BLASTING ->
                hasCompanyRock(level, site.low(), site.high())
                        ? Optional.empty()
                        : Optional.of("charge_no_company_rock");
            case CUBE ->
                BlockPos.betweenClosedStream(site.low(), site.high())
                                .anyMatch(cell -> clears(level, blocks, Kind.CUBE, cell))
                        ? Optional.empty()
                        : Optional.of("charge_no_rock");
        };
    }

    private static boolean holdsCompanyRock(LoadedBlocks blocks, BlockPos cell) {
        return blocks.getBlockState(cell).is(HazardBlocks.UNDIGGABLE);
    }

    /**
     * The hull a pod sitting on its own charge loses: the whole blast, then the fall of {@code dropRows} into the
     * hole, landing as {@link HardLanding} counts it with the pod's own stats and its riders' loose ore. A pod with
     * this much hull or less would be wrecked.
     */
    public static float wreckingHull(PodEntity pod, RepairTuning tuning, int dropRows) {
        return tuning.chargeDamage() + HardLanding.freeFallDamage(pod, dropRows);
    }

    /**
     * The rows a pod sitting on the charge drops once it blows: the deepest run of cells that the blast opens or that
     * are open already, and none when the charge bores sideways, as nothing opens under the pod. It counts the deepest
     * the hole may be: a shallower column may hold the pod sooner, but the refusal must never let a charge wreck the
     * pod. Of hard rock one slab opens ({@link HardRock}), and that is all it counts.
     */
    private static int dropRows(ServerLevel level, LoadedBlocks blocks, Kind kind, ChargeSite site) {
        if (site.facing() != Direction.DOWN) {
            return 0;
        }
        int deepest = 0;
        if (kind != Kind.SHAPED) {
            Set<BlockPos> opens = new HashSet<>(cleared(level, blocks, kind, site));
            for (BlockPos start : site.faceCells()) {
                int run = 0;
                while (run < site.depth() && isWayDown(level, blocks, opens, start.below(run))) {
                    run++;
                }
                deepest = Math.max(deepest, run);
            }
            return deepest;
        }
        for (BlockPos start : site.faceCells()) {
            deepest = Math.max(deepest, runLength(level, blocks, start, site));
        }
        return deepest;
    }

    /** Whether a pod falls through {@code cell} once the blast has opened {@code opens}. */
    private static boolean isWayDown(ServerLevel level, LoadedBlocks blocks, Set<BlockPos> opens, BlockPos cell) {
        return opens.contains(cell)
                || blocks.getBlockState(cell).getCollisionShape(level, cell).isEmpty();
    }

    /** Refuses a shaped charge that has no Company rock to start in, or that would open onto lava: some column's run
     * must start at the face and none may end on lava. */
    private static Optional<String> checkShaped(Level level, LoadedBlocks blocks, ChargeSite site) {
        boolean anyRock = false;
        for (BlockPos start : site.faceCells()) {
            int run = runLength(level, blocks, start, site);
            anyRock |= run > 0;
            if (run > 0 && run < site.depth()) {
                BlockPos end = start.relative(site.facing(), run);
                if (blocks.getBlockState(end).getFluidState().is(FluidTags.LAVA)) {
                    return Optional.of("charge_opens_lava");
                }
            }
        }
        return anyRock ? Optional.empty() : Optional.of("charge_no_company_rock");
    }

    /** Cells of Company rock in a row along the site's facing from {@code start}, as far as the site goes and no
     * further. */
    private static int runLength(Level level, LoadedBlocks blocks, BlockPos start, ChargeSite site) {
        int run = 0;
        for (int row = 0; row < site.depth(); row++) {
            BlockPos cell = start.relative(site.facing(), row);
            if (!changeable(level, blocks, cell) || !holdsCompanyRock(blocks, cell)) {
                break;
            }
            run++;
        }
        return run;
    }

    /** Called every pod tick, on the server only. */
    static void tick(PodEntity pod) {
        Fuse fuse = pod.fuse();
        if (fuse == null) {
            return;
        }
        ServerLevel level = (ServerLevel) pod.level();
        if (fuse.ticksLeft() <= 0) {
            pod.setFuse(null);
            burn(level, fuse, (any, damage) -> damage);
            return;
        }
        if (fuse.ticksLeft() % TICKS_PER_SECOND == 0 && fuse.ticksLeft() < fuse.startTicks()) {
            count(pod, fuse);
        }
        if (fuse.ticksLeft() % SPARK_EVERY_TICKS == 0) {
            Vec3 spark = fuse.site().sparkPoint();
            Vec3 back =
                    Vec3.atLowerCornerOf(fuse.site().facing().getUnitVec3i()).scale(-0.2);
            level.sendParticles(ParticleTypes.FLAME, spark.x, spark.y, spark.z, 3, 0.4, 0.4, 0.4, 0.01);
            level.sendParticles(
                    ParticleTypes.SMOKE, spark.x + back.x, spark.y + back.y, spark.z + back.z, 2, 0.3, 0.3, 0.3, 0.01);
        }
        pod.setFuse(burn(level, fuse, (any, damage) -> damage).orElse(null));
    }

    /**
     * One tick of {@code fuse}, whatever holds it (a pod, or a charge dropped or set by hand): the joints of the
     * Company rock it will clear widen on their ticks, and once it is out it blasts, costing each pod in reach
     * what {@code toll} makes of it. Returns the fuse a tick on, or empty once it has blown.
     */
    public static Optional<Fuse> burn(ServerLevel level, Fuse fuse, Toll toll) {
        if (fuse.ticksLeft() <= 0) {
            blast(level, fuse, true, toll);
            return Optional.empty();
        }
        widenJoints(level, fuse);
        return Optional.of(fuse.burned());
    }

    /**
     * The joints of the Company rock the blast will clear widen in {@link CompanyRockBlock#MAX_CRACK} steps, evenly through the fuse, so the pilot
     * sees the rock give before it goes. Each step is one block change in the cells that hold Company rock, on one tick of the fuse: the rock never
     * ticks while it waits, and an idle rock costs nothing.
     */
    private static void widenJoints(ServerLevel level, Fuse fuse) {
        int steps = CompanyRockBlock.MAX_CRACK + 1;
        for (int stage = 1; stage <= CompanyRockBlock.MAX_CRACK; stage++) {
            if (fuse.ticksLeft() != fuse.startTicks() * (steps - stage) / steps) {
                continue;
            }
            for (BlockPos cell : cleared(level, new LoadedBlocks(level), fuse.kind(), fuse.site())) {
                CompanyRockBlock.widen(level, cell, stage, fuse.ticksLeft() + CLOSE_GRACE_TICKS);
            }
        }
    }

    /** The seconds left, on the pilot's action bar. */
    private static void count(PodEntity pod, Fuse fuse) {
        if (PodSeats.onWatch(pod) instanceof ServerPlayer pilot) {
            pilot.sendOverlayMessage(
                    Component.translatable("message.deepcharter.repair.charge_count", seconds(fuse.ticksLeft())));
        }
    }

    /**
     * A thrown charge's blast (#985), at once: a blasting charge's at {@code site}, costing each pod within {@code
     * reach} of it what {@code toll} makes of {@code damage} less its distance share, and clearing rock by the pod's
     * own rule: only where the volume holds Company rock ({@link #hasCompanyRock}), as a pod's charge is not set
     * anywhere else. {@code blaster} is the charter that threw it, whose crew the cave-in reaches when PvP is off
     * ({@link CaveIns#blasted}).
     */
    public static void detonate(
            ServerLevel level, ChargeSite site, float damage, double reach, Toll toll, Optional<CharterId> blaster) {
        blast(
                level,
                new Fuse(Kind.BLASTING, site, 0, 0, damage, reach, blaster),
                hasCompanyRock(level, site.low(), site.high()),
                toll);
    }

    /** Whether the volume {@code low} to {@code high} holds Company rock in a loaded chunk: the rule that lets a blasting charge be set, or clear anything. */
    private static boolean hasCompanyRock(Level level, BlockPos low, BlockPos high) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        return BlockPos.betweenClosedStream(low, high)
                .anyMatch(cell -> blocks.getBlockState(cell).is(HazardBlocks.UNDIGGABLE));
    }

    /** The share of a blast's damage that reaches a box: 1 touching the blast's volume, falling in a straight line to 0 at {@code reach} blocks from it. */
    public static double reachShare(AABB volume, AABB box, double reach) {
        return 1 - Math.sqrt(distanceSqr(volume, box)) / reach;
    }

    /** Whether {@code entity} is a creature of the deep, which a charge harms: never an animal or a person. */
    public static boolean isCreature(Entity entity) {
        return entity instanceof Mob && entity.getType().getCategory() == MobCategory.MONSTER;
    }

    /**
     * A blast of {@code volume} harms every creature of the deep within {@code reach} of it, by the share a hull takes:
     * the one rule of every charge, whichever way it was set or fired (#923).
     */
    public static void hurtCreatures(ServerLevel level, AABB volume, double reach) {
        // entity-query: round a charge that a ticking pod or projectile, or a person, set off: its chunks tick
        for (Entity creature : level.getEntities(
                (Entity) null, volume.inflate(reach), entity -> entity.isAlive() && isCreature(entity))) {
            double share = reachShare(volume, creature.getBoundingBox(), reach);
            if (share > 0) {
                // Each family decides what an explosion does to it: a drifter pops, the Retained do not feel it.
                creature.hurtServer(level, level.damageSources().explosion(null, null), (float)
                        (RepairTuning.DEFAULT.creatureDamage() * share));
            }
        }
    }

    private static void blast(ServerLevel level, Fuse fuse, boolean clearRock, Toll toll) {
        AABB volume = fuse.volume();
        Vec3 middle = volume.getCenter();
        // entity-query: the blast reaches chargeReach round a charge that a ticking pod set, so its chunks
        // are entity-ticking
        for (PodEntity pod : level.getEntitiesOfClass(PodEntity.class, volume.inflate(fuse.reach()))) {
            if (Wrecks.isWreck(pod)) {
                continue;
            }
            double share = reachShare(volume, pod.getBoundingBox(), fuse.reach());
            if (share > 0) {
                float taken = toll.of(pod, (float) (fuse.damage() * share));
                if (taken > 0) {
                    HullLosses.take(pod, HullCause.CHARGE, taken);
                }
            }
        }
        hurtCreatures(level, volume, fuse.reach());
        List<BlockPos> cells =
                clearRock ? cleared(level, new LoadedBlocks(level), fuse.kind(), fuse.site()) : List.of();
        cells = cells.stream()
                .filter(cell -> !SPARES.invoker().spares(level, cell))
                .toList();
        for (BlockPos cell : cells) {
            level.destroyBlock(cell, false);
        }
        // Seen and heard as far as a launcher fires (#923). A volume over 1 carries farther and is no louder up close.
        level.sendParticles(ParticleTypes.EXPLOSION, true, true, middle.x, middle.y, middle.z, 6, 1.0, 0.5, 1.0, 0.0);
        level.playSound(
                null,
                middle.x,
                middle.y,
                middle.z,
                DeepSound.DRILL_PLASTIC.event(),
                SoundSource.PLAYERS,
                BLAST_VOLUME,
                1f);
        // The blast shakes the roof over anyone on foot near the rock it broke (#987, #1458); a blast that broke none
        // shakes from its volume.
        CaveIns.blasted(
                level, BoundingBox.encapsulatingPositions(cells).map(AABB::of).orElse(volume), fuse.blaster());
        BLASTED.invoker().onBlasted(level, volume, false);
    }

    /**
     * The cells a blast of {@code kind} at {@code site} clears: a shaped charge's runs of Company rock, or the rock of
     * a blasting charge's or a cube's volume that may go, of hard rock one slab ({@link HardRock}).
     */
    private static List<BlockPos> cleared(ServerLevel level, LoadedBlocks blocks, Kind kind, ChargeSite site) {
        List<BlockPos> cells = new ArrayList<>();
        if (kind == Kind.SHAPED) {
            for (BlockPos start : site.faceCells()) {
                int run = runLength(level, blocks, start, site);
                for (int row = 0; row < run; row++) {
                    cells.add(start.relative(site.facing(), row));
                }
            }
        } else {
            Predicate<BlockPos> hard = at -> HardRock.is(blocks.getBlockState(at));
            BlockPos middle = BoundingBox.fromCorners(site.low(), site.high()).getCenter();
            for (BlockPos cell : BlockPos.betweenClosed(site.low(), site.high())) {
                boolean opens = !hard.test(cell)
                        || (kind == Kind.CUBE
                                ? HardRock.opensFrom(new BoundingBox(middle), cell, hard)
                                : HardRock.opensAlong(site, cell, hard));
                if (opens && clears(level, blocks, kind, cell)) {
                    cells.add(cell.immutable());
                }
            }
        }
        return cells;
    }

    /** Whether a blast of {@code kind} clears {@code cell}: natural rock, and Company rock unless it is a cube. */
    private static boolean clears(Level level, LoadedBlocks blocks, Kind kind, BlockPos cell) {
        if (!changeable(level, blocks, cell)) {
            return false;
        }
        var state = blocks.getBlockState(cell);
        return state.is(HazardBlocks.NATURAL_ROCK) || (kind != Kind.CUBE && state.is(HazardBlocks.UNDIGGABLE));
    }

    /**
     * Inside the world, under the ceiling row, over the last floor and in a loaded chunk: where a blast may change a
     * block at all.
     */
    private static boolean changeable(Level level, LoadedBlocks blocks, BlockPos cell) {
        return !level.isOutsideBuildHeight(cell)
                && cell.getY() < level.getMaxY()
                && !LastFloor.holds(level, cell)
                && blocks.canChange(cell);
    }

    /** Squared distance between two boxes, 0 when they touch or overlap. */
    private static double distanceSqr(AABB a, AABB b) {
        double dx = Math.max(0, Math.max(a.minX - b.maxX, b.minX - a.maxX));
        double dy = Math.max(0, Math.max(a.minY - b.maxY, b.minY - a.maxY));
        double dz = Math.max(0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return dx * dx + dy * dy + dz * dz;
    }

    private static Optional<Component> refusal(String reason) {
        return Optional.of(Component.translatable("message.deepcharter.repair." + reason));
    }
}
