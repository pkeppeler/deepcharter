package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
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
 * in the structure of any test that has ticked (the runner clears those), in a column claimed in {@link TestSites} by a
 * test class on the stack, in any layer, which is that test's own, or in a level the tests do not share
 * ({@link TestSites#isShared}). When the test has succeeded and its code has unwound,
 * after its {@link TestCleanups}, each recorded block must hold what it held before, or the test fails, naming the
 * blocks. A terminal's {@code active} look alone does not count ({@link #sameLook}). What the game changes later in its
 * own tick (a fluid flowing on, a random tick) is not the test's write and is not seen.
 */
public final class AbsoluteWrites {
    /** Blocks the failure names; the count covers the rest. */
    private static final int NAMED = 5;

    private static final Map<GameTestInfo, Watch> WATCHES = new HashMap<>();

    /**
     * The structure of every test that has ticked in this run, under each chunk it covers. The runner clears a
     * structure's space before it places a test there, so a write into another test's structure does not outlast the
     * run there: a repair re-syncs every loaded terminal of its type, those in other tests' structures too. Server
     * thread only.
     */
    private static final Map<Long, List<AABB>> STRUCTURES = new HashMap<>();

    private static @Nullable Watch ticking;

    private AbsoluteWrites() {}

    private record Spot(ServerLevel level, BlockPos pos) {
        BlockState state() {
            return level.getBlockState(pos);
        }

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

        /** Whether {@code pos} lies in this test's structure or another's: the runner clears those. */
        private boolean inAnyStructure(ServerLevel level, BlockPos pos) {
            if (level != info.getLevel()) {
                return false;
            }
            Vec3 centre = Vec3.atCenterOf(pos);
            for (AABB structure : STRUCTURES.getOrDefault(ChunkPos.pack(pos), List.of())) {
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

        Optional<String> leaks() {
            List<String> changed = before.entrySet().stream()
                    .filter(entry -> !sameLook(entry.getValue(), entry.getKey().state()))
                    .map(entry -> "%s was %s, now %s"
                            .formatted(
                                    entry.getKey(),
                                    entry.getValue(),
                                    entry.getKey().state()))
                    .toList();
            if (changed.isEmpty()) {
                return Optional.empty();
            }
            String named = String.join("; ", changed.subList(0, Math.min(NAMED, changed.size())));
            String more = changed.size() > NAMED ? " and %s more".formatted(changed.size() - NAMED) : "";
            return Optional.of(("%s left %s block(s) changed outside its structure %s: %s%s. The runner clears only"
                            + " the structure, so they stay in the shared world and fail a later test that scans there"
                            + " (#1970). Put each back before the test ends: call AbsoluteWrites.restoreOnFinish(helper)"
                            + " before the writes, or record what the world had and restore it with"
                            + " TestCleanups.onFinish(helper, ...), both of which run however the test ends; or build"
                            + " inside the structure (helper.setBlock, a larger structure) or in a site the test claims"
                            + " in TestSiteTable.")
                    .formatted(info.id(), changed.size(), bounds, named, more));
        }

        /** Puts every recorded block back, the last written first, without neighbour updates or drops. */
        void putBack() {
            List<Map.Entry<Spot, BlockState>> entries = new ArrayList<>(before.entrySet());
            Collections.reverse(entries);
            for (Map.Entry<Spot, BlockState> entry : entries) {
                Spot spot = entry.getKey();
                if (spot.state() != entry.getValue()) {
                    spot.level()
                            .setBlock(spot.pos(), entry.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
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

    /**
     * Whether {@code now} holds what {@code before} held. A terminal that differs only in {@code active} counts as the
     * same: {@code TerminalActivity} derives that look from the repair record and sets it at every loaded terminal of a
     * type, other tests' and the colony's too, on a repair; nothing reads it, and a test cannot put it back.
     */
    private static boolean sameLook(BlockState before, BlockState now) {
        return before == now
                || (before.getBlock() instanceof TerminalBlock
                        && now.getBlock() == before.getBlock()
                        && before.setValue(TextureProperties.ACTIVE, now.getValue(TextureProperties.ACTIVE)) == now);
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
        int minX = SectionPos.blockToSectionCoord(bounds.minX);
        int maxX = SectionPos.blockToSectionCoord(bounds.maxX);
        int minZ = SectionPos.blockToSectionCoord(bounds.minZ);
        int maxZ = SectionPos.blockToSectionCoord(bounds.maxZ);
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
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
     * The failure for the blocks {@code info} has left changed outside its structure so far, or empty when there are
     * none. Changes nothing.
     */
    public static Optional<String> leaks(GameTestInfo info) {
        Watch watch = WATCHES.get(info);
        return watch == null ? Optional.empty() : watch.leaks();
    }

    /**
     * Ends {@code info}'s watch once it has succeeded and its code has unwound: puts back what it asked to
     * ({@link #restoreOnFinish}), then returns the failure for any block still changed. {@code GameTestInfoMixin} calls
     * it after the test's tick body, so a block the test puts back in a {@code finally} after {@code succeed()}, or a
     * {@link TestCleanups} cleanup puts back, counts as put back.
     */
    public static Optional<String> settle(GameTestInfo info) {
        Watch watch = WATCHES.remove(info);
        if (watch == null) {
            return Optional.empty();
        }
        if (watch.restore) {
            watch.putBack();
        }
        return watch.leaks();
    }

    /**
     * Ends the watch of a test that failed: puts back what it asked to and forgets the rest, since it fails anyway.
     * Called when a test finishes; a test that succeeded is left to {@link #settle}.
     */
    public static void finish(GameTestInfo info) {
        if (info.getError() == null) {
            return;
        }
        Watch watch = WATCHES.remove(info);
        if (watch != null && watch.restore) {
            watch.putBack();
        }
    }
}
