package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/**
 * What draws creatures, or keeps them off, that a person puts in the world for a while (#985): the one place the thrown
 * kit, and the tether winch's noise (#1027), speak to creature code, so a creature that arrives later reads this and a
 * new thrown item needs no change in the creature.
 *
 * <ul>
 *   <li>A <b>flare</b> lights the dark within its reach. The Retained are drawn to the dark ({@link LamplessFigure#draws}), so a pod within a burning
 *       flare's reach draws none. The flare is also a block of real light, which the light rules that read block light see on their own; the reach is
 *       the part of the rule that a block cannot carry, because a pod's lights are not block light. The block is the truth: a flare whose block is
 *       gone (broken, burnt out, replaced) keeps nothing off, however long its entry here would have run.
 *   <li>A <b>light tower</b> (#1614) lights the dark within its radius for as long as it burns, and Moloch's things
 *       keep out of that light: nothing in it draws them, none appears in it, and one inside it walks out
 *       ({@link TowerLight}). The tower is a block of real light too, through its glows; the radius is the rule. A
 *       tower whose block is gone keeps nothing off.
 *   <li>A <b>decoy</b> is a noise. A creature drawn to the drill (the Sleeper's: Drifters, Listeners, the Hush) asks {@link #noiseTarget} where to
 *       head and goes to the decoy when one sounds within its pull, to the drill otherwise.
 * </ul>
 *
 * <p>Nothing here is saved: a source is a few minutes of a fight, and a server that stops ends it, as it ends the pod's fuse. The state is per level and
 * server thread only; it is read by game time, so an expired source is simply not found.
 */
public final class DrawSources {
    private record Flare(BlockPos pos, Block block, double radius, long until) {}

    private record Decoy(Vec3 pos, double pull, long until) {}

    /**
     * A burning light tower: its block at {@code pos}, and the sphere of light it holds.
     */
    private record Tower(BlockPos pos, Block block, Light light) {}

    private static final Map<ResourceKey<Level>, List<Flare>> FLARES = new HashMap<>();
    private static final Map<ResourceKey<Level>, List<Decoy>> DECOYS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Map<BlockPos, Tower>> TOWERS = new HashMap<>();

    /**
     * A person or a pod has made a noise that is over at once and carries: a bolt driven or fired, a charge
     * launched, a pod that crashes.
     * Fires on the server thread. The Hush hears it; what goes to the drill does not.
     */
    public static final Event<Bang> BANG = EventFactory.createArrayBacked(Bang.class, listeners -> (level, at) -> {
        for (Bang listener : listeners) {
            listener.onBang(level, at);
        }
    });

    @FunctionalInterface
    public interface Bang {
        void onBang(ServerLevel level, Vec3 at);
    }

    private DrawSources() {}

    public static void init() {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clear());
    }

    /** Forgets every source, as a server that stops does. */
    public static void clear() {
        FLARES.clear();
        DECOYS.clear();
        TOWERS.clear();
    }

    /**
     * A light tower, the block {@code block} at {@code pos}, burns and lights the sphere of {@code radius} blocks round
     * {@code centre} until {@link #darkTower} is called for it, or its block is gone.
     */
    public static void lightTower(ServerLevel level, BlockPos pos, Block block, Vec3 centre, double radius) {
        TOWERS.computeIfAbsent(level.dimension(), key -> new HashMap<>())
                .put(pos.immutable(), new Tower(pos.immutable(), block, new Light(centre, radius)));
    }

    /** The tower at {@code pos} has gone dark, or is gone. */
    public static void darkTower(ServerLevel level, BlockPos pos) {
        Map<BlockPos, Tower> towers = TOWERS.get(level.dimension());
        if (towers != null) {
            towers.remove(pos);
        }
    }

    /** Whether {@code at} is in the light of a burning tower whose block still stands, in a loaded chunk. */
    public static boolean inTowerLight(ServerLevel level, Vec3 at) {
        return towerLighting(level, at).isPresent();
    }

    /**
     * The lamp of a burning tower whose light holds {@code at}, the nearest when several do, and its radius; empty in
     * the dark.
     */
    public static Optional<Light> towerLighting(ServerLevel level, Vec3 at) {
        Map<BlockPos, Tower> towers = TOWERS.get(level.dimension());
        if (towers == null || towers.isEmpty()) {
            return Optional.empty();
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        Tower nearest = null;
        for (Tower tower : towers.values()) {
            if (tower.light().covers(at)
                    && blocks.getBlockState(tower.pos()).is(tower.block())
                    && (nearest == null
                            || tower.light().centre().distanceToSqr(at)
                                    < nearest.light().centre().distanceToSqr(at))) {
                nearest = tower;
            }
        }
        return nearest == null ? Optional.empty() : Optional.of(nearest.light());
    }

    /**
     * Whether {@code at} is in the light of a burning tower other than the one at {@code self}: a tower going dark
     * leaves the glows another tower's light still covers.
     */
    public static boolean inOtherTowerLight(ServerLevel level, Vec3 at, BlockPos self) {
        Map<BlockPos, Tower> towers = TOWERS.get(level.dimension());
        if (towers == null) {
            return false;
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        return towers.values().stream()
                .anyMatch(tower -> !tower.pos().equals(self)
                        && tower.light().covers(at)
                        && blocks.getBlockState(tower.pos()).is(tower.block()));
    }

    /** A tower's light: the sphere of {@code radius} blocks round its lamp at {@code centre}. */
    public record Light(Vec3 centre, double radius) {
        boolean covers(Vec3 at) {
            return centre.distanceToSqr(at) <= radius * radius;
        }
    }

    /**
     * A flare, the block {@code block}, that burns at {@code pos} until game time {@code untilTick}, keeping the dark off within {@code radius} blocks for as
     * long as {@code block} stands at {@code pos}.
     */
    public static void addFlare(ServerLevel level, BlockPos pos, Block block, double radius, long untilTick) {
        List<Flare> flares = FLARES.computeIfAbsent(level.dimension(), key -> new ArrayList<>());
        flares.removeIf(
                flare -> flare.until() <= level.getGameTime() || flare.pos().equals(pos));
        flares.add(new Flare(pos.immutable(), block, radius, untilTick));
    }

    /**
     * Whether {@code at} is within the reach of a flare that still burns: its entry has not run out and its block still stands, in a loaded chunk. A flare
     * in a chunk that is not loaded keeps nothing off.
     */
    public static boolean litByFlare(ServerLevel level, Vec3 at) {
        return anyFlare(level, flare -> flareReaches(flare.pos(), flare.radius(), at));
    }

    /** Whether a flare burns within {@code reach} blocks of {@code at}, whatever its own reach: for a rule of heat. */
    public static boolean flareBurns(ServerLevel level, Vec3 at, double reach) {
        return anyFlare(level, flare -> flareReaches(flare.pos(), reach, at));
    }

    private static boolean anyFlare(ServerLevel level, Predicate<Flare> near) {
        List<Flare> flares = FLARES.get(level.dimension());
        if (flares == null) {
            return false;
        }
        long now = level.getGameTime();
        LoadedBlocks blocks = new LoadedBlocks(level);
        return flares.stream()
                .anyMatch(flare -> flare.until() > now
                        && near.test(flare)
                        && blocks.getBlockState(flare.pos()).is(flare.block()));
    }

    /**
     * Whether a flare that stands at {@code flare}, keeping the dark off within {@code radius} blocks, reaches {@code
     * at}.
     */
    public static boolean flareReaches(BlockPos flare, double radius, Vec3 at) {
        return Vec3.atCenterOf(flare).distanceToSqr(at) <= radius * radius;
    }

    /** A decoy that sounds at {@code pos} until game time {@code untilTick}, pulling creatures within {@code pullBlocks} of it. */
    public static void addDecoy(ServerLevel level, Vec3 pos, double pullBlocks, long untilTick) {
        List<Decoy> decoys = DECOYS.computeIfAbsent(level.dimension(), key -> new ArrayList<>());
        decoys.removeIf(decoy -> decoy.until() <= level.getGameTime());
        decoys.add(new Decoy(pos, pullBlocks, untilTick));
    }

    /** Silences the decoy that sounds at exactly {@code pos}, as when the thing that made the noise is gone before its time. */
    public static void removeDecoy(ServerLevel level, Vec3 pos) {
        List<Decoy> decoys = DECOYS.get(level.dimension());
        if (decoys != null) {
            decoys.removeIf(decoy -> decoy.pos().equals(pos));
        }
    }

    /** Whether the decoy at exactly {@code pos} still sounds: false once something has silenced it. */
    public static boolean isSounding(ServerLevel level, Vec3 pos) {
        return sounding(level).contains(pos);
    }

    /** The places of the decoys that sound in {@code level} now. */
    public static List<Vec3> sounding(ServerLevel level) {
        long now = level.getGameTime();
        return DECOYS.getOrDefault(level.dimension(), List.of()).stream()
                .filter(decoy -> decoy.until() > now)
                .map(Decoy::pos)
                .toList();
    }

    /**
     * Where a creature drawn to the drill, now at {@code from}, heads: the nearest decoy that still sounds and whose pull reaches it, or
     * {@code drillAt}, the noise of the drill it was drawn to, when there is none.
     */
    public static Vec3 noiseTarget(ServerLevel level, Vec3 from, Vec3 drillAt) {
        List<Decoy> decoys = DECOYS.get(level.dimension());
        if (decoys == null) {
            return drillAt;
        }
        long now = level.getGameTime();
        Vec3 target = drillAt;
        double nearest = Double.MAX_VALUE;
        for (Decoy decoy : decoys) {
            double distance = decoy.pos().distanceToSqr(from);
            if (decoy.until() > now && distance <= decoy.pull() * decoy.pull() && distance < nearest) {
                nearest = distance;
                target = decoy.pos();
            }
        }
        return target;
    }
}
