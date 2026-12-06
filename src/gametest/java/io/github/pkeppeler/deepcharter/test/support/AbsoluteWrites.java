package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Fails a server GameTest that leaves a block changed outside its own structure (#1970). The runner clears only each
 * test's structure, so a block a test sets straight on the level, at an absolute position, stays in the shared world,
 * and a later test that scans there fails only when the two share a run (#1957's planks, #1732's stalks). #1889's
 * {@link HelperBounds} covers the helper's writes; this covers every {@code Level.setBlock}, the game's own included,
 * that runs while a test ticks.
 *
 * <p>{@code GameTestInfoMixin} marks which test is ticking, and {@code LevelSetBlockMixin} hands each of its writes
 * here. The first write to a block outside the test's structure records what the world had there, unless the block is
 * in a column the test claims in {@link TestSites}, in any layer, which is its own, or in the structure of any test
 * (the runner clears those), or in a level the tests do not share ({@link TestSites#isShared}). When the test succeeds, after its
 * {@link TestCleanups}, each recorded block must hold what it held before, or the test fails, naming the blocks. What
 * the game changes later in its own tick (a fluid flowing on, a random tick) is not the test's write and is not seen.
 */
public final class AbsoluteWrites {
    /** Blocks the failure names; the count covers the rest. */
    private static final int NAMED = 5;

    private static final Map<GameTestInfo, Watch> WATCHES = new HashMap<>();

    /**
     * The structure of every test that has ticked in this run, by each chunk it covers: the runner clears that space
     * itself when it places a test there, so a write into another test's structure is no leak (a repair lights every
     * loaded terminal of its type, those other tests' terminals too). Server thread only.
     */
    private static final Map<Long, List<AABB>> STRUCTURES = new HashMap<>();

    private static @Nullable Watch ticking;

    private AbsoluteWrites() {}

    private record Spot(ServerLevel level, BlockPos pos) {
        @Override
        public String toString() {
            return "%s (%s, %s, %s)".formatted(level.dimension().identifier(), pos.getX(), pos.getY(), pos.getZ());
        }
    }

    /** One test's recorded blocks: what each held before the test's first write to it. */
    private static final class Watch {
        private final GameTestInfo info;
        private final AABB bounds;
        private final Map<Spot, BlockState> before = new LinkedHashMap<>();
        private TestSites.@Nullable Claims claims;
        private int unresolvedTick = -1;
        private boolean restore;

        Watch(GameTestInfo info, AABB bounds) {
            this.info = info;
            this.bounds = bounds;
        }

        void record(ServerLevel level, BlockPos pos) {
            if (info.isDone() || !TestSites.isShared(level) || inAnyStructure(level, pos)) {
                return;
            }
            Spot spot = new Spot(level, pos.immutable());
            if (before.containsKey(spot) || claims().contain(pos)) {
                return;
            }
            before.put(spot, level.getBlockState(pos));
        }

        private boolean inAnyStructure(ServerLevel level, BlockPos pos) {
            if (level != info.getLevel()) {
                return false;
            }
            List<AABB> near = STRUCTURES.get(ChunkPos.pack(pos));
            if (near == null) {
                return false;
            }
            Vec3 centre = Vec3.atCenterOf(pos);
            for (AABB structure : near) {
                if (structure.contains(centre)) {
                    return true;
                }
            }
            return false;
        }

        /** The test's claims, found from the calling stack on its first write outside the structure. */
        private TestSites.Claims claims() {
            if (claims == null) {
                Set<String> owners = unresolvedTick == info.getTick() ? Set.of() : TestSites.callingOwners();
                if (owners.isEmpty()) {
                    // No test frame names the owner (a game callback): check the block, and walk again next tick.
                    unresolvedTick = info.getTick();
                    return pos -> false;
                }
                claims = TestSites.claimsOf(owners);
            }
            return claims;
        }

        /** Puts every recorded block back, the last written first, without neighbour updates or drops. */
        void putBack() {
            List<Map.Entry<Spot, BlockState>> entries = new ArrayList<>(before.entrySet());
            Collections.reverse(entries);
            for (Map.Entry<Spot, BlockState> entry : entries) {
                ServerLevel level = entry.getKey().level();
                BlockPos pos = entry.getKey().pos();
                if (level.getBlockState(pos) != entry.getValue()) {
                    level.setBlock(pos, entry.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
    }

    /**
     * Puts back, when the test of {@code helper} ends however it ends, every block it changed outside its structure and
     * claims: for a test that must build out there, such as a stalk taller than any structure. Call it from the test
     * method, or from a callback of the test, before the writes it covers. The guard still checks every block.
     *
     * @throws IllegalStateException if {@code helper}'s test has not ticked yet
     */
    public static void restoreOnFinish(GameTestHelper helper) {
        Watch watch = WATCHES.get(MockPlayers.testInfo(helper));
        if (watch == null) {
            throw new IllegalStateException("AbsoluteWrites.restoreOnFinish must be called from its own test's tick");
        }
        watch.restore = true;
    }

    /** Starts attributing writes to {@code info}; {@code GameTestInfoMixin} calls it as the test's tick begins. */
    public static void enter(GameTestInfo info) {
        ticking = null;
        if (info.isDone() || !info.getLevel().getServer().isDedicatedServer()) {
            return;
        }
        Watch watch = WATCHES.get(info);
        if (watch == null) {
            AABB bounds;
            try {
                bounds = info.getStructureBounds();
            } catch (IllegalStateException noTestBlock) {
                // Not placed yet, or its block entity is gone: the runner fails such a test, and its body never ran.
                return;
            }
            watch = new Watch(info, bounds);
            WATCHES.put(info, watch);
            index(bounds);
        }
        ticking = watch;
    }

    private static void index(AABB bounds) {
        for (int chunkX = SectionPos.blockToSectionCoord(bounds.minX);
                chunkX <= SectionPos.blockToSectionCoord(bounds.maxX);
                chunkX++) {
            for (int chunkZ = SectionPos.blockToSectionCoord(bounds.minZ);
                    chunkZ <= SectionPos.blockToSectionCoord(bounds.maxZ);
                    chunkZ++) {
                STRUCTURES
                        .computeIfAbsent(ChunkPos.pack(chunkX, chunkZ), chunk -> new ArrayList<>())
                        .add(bounds);
            }
        }
    }

    /** Stops attributing writes; called as the test's tick returns. */
    public static void exit() {
        ticking = null;
    }

    /** Records a write the ticking test makes to {@code pos}, before it lands; called by {@code LevelSetBlockMixin}. */
    public static void beforeWrite(Level level, BlockPos pos) {
        Watch watch = ticking;
        if (watch != null && level instanceof ServerLevel server) {
            watch.record(server, pos);
        }
    }

    /**
     * The failure for the blocks {@code info} left changed outside its structure, or empty when it left none. Called
     * when the test succeeds, after its cleanups have run.
     */
    public static Optional<String> leaks(GameTestInfo info) {
        Watch watch = WATCHES.get(info);
        if (watch == null) {
            return Optional.empty();
        }
        if (watch.restore) {
            watch.putBack();
        }
        List<String> changed = watch.before.entrySet().stream()
                .filter(entry ->
                        entry.getKey().level().getBlockState(entry.getKey().pos()) != entry.getValue())
                .map(entry -> "%s was %s, now %s"
                        .formatted(
                                entry.getKey(),
                                entry.getValue(),
                                entry.getKey()
                                        .level()
                                        .getBlockState(entry.getKey().pos())))
                .toList();
        if (changed.isEmpty()) {
            return Optional.empty();
        }
        String named = String.join("; ", changed.subList(0, Math.min(NAMED, changed.size())));
        String more = changed.size() > NAMED ? " and %s more".formatted(changed.size() - NAMED) : "";
        return Optional.of(("%s left %s block(s) changed outside its structure %s: %s%s. The runner clears only the"
                        + " structure, so they stay in the shared world and fail a later test that scans there (#1970)."
                        + " Put each back before the test ends: call AbsoluteWrites.restoreOnFinish(helper) before the"
                        + " writes, or record what the world had and restore it with TestCleanups.onFinish(helper, ...),"
                        + " both of which run however the test ends; or build inside the structure (helper.setBlock, a"
                        + " larger structure) or in a site the test claims in TestSiteTable.")
                .formatted(info.id(), changed.size(), watch.bounds, named, more));
    }

    /**
     * Puts back what {@code info} asked to ({@link #restoreOnFinish}) and forgets its record; called when it finishes,
     * however it finishes.
     */
    public static void finish(GameTestInfo info) {
        Watch watch = WATCHES.remove(info);
        if (watch != null && watch.restore) {
            watch.putBack();
        }
    }
}
