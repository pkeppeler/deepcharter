package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestTicker;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Fails a server GameTest that leaves a block changed outside its own structure (#1970). The runner clears only each
 * test's structure, so a block a test sets straight on the level, at an absolute position, stays in the shared world,
 * and a later test that scans there fails only when the two share a run (#1957's planks, #1732's stalks). #1889's
 * {@link HelperBounds} covers the helper's writes; this covers every {@code Level.setBlock}, the game's own included,
 * that runs while a test ticks.
 *
 * <p>{@code GameTestInfoMixin} marks which test is ticking, and {@code LevelSetBlockMixin} hands each of its writes
 * here. The first write to a block outside the test's own structure records what the world had there, unless the block
 * is in a column claimed in {@link TestSites} by a test class on the stack, in any layer, which is that test's own, or
 * in a level the tests do not share ({@link TestSites#isShared}). A write into another test's structure is recorded:
 * it is the damage this guard is for. When the test has succeeded and its code has unwound ({@link #afterTick}), after
 * its {@link TestCleanups}, each recorded block must hold what it held before, or the test fails ({@link #judge}),
 * naming the blocks. A terminal's {@code active} look alone does not count ({@link #sameLook}). What the game changes
 * later in its own tick (a fluid flowing on, a random tick) is not the test's write and is not seen.
 *
 * <p>A write into the structure of another test that is still running fails the writer at the end of that tick, even
 * if it puts the block back later (#1733): the runner lays a batch's tests side by side, and a block there lands in
 * that test's scene while it runs, where a survival mock player waiting at its spawn suffocates in it.
 *
 * <p>Server thread only. {@code AbsoluteWritesTest} covers each exclusion and the hook.
 */
public final class AbsoluteWrites {
    /** Blocks the failure names; the count covers the rest. */
    private static final int NAMED = 5;

    private static final Map<GameTestInfo, Watch> WATCHES = new HashMap<>();

    private static @Nullable Watch ticking;

    /**
     * The structure of each running test, read once: the block entity lookup is not free and every write may ask. An
     * entry goes when its test finishes, and any done test's with it, so a test that ends without {@code finish} leaves
     * its entry only until the next one does.
     */
    private static final Map<GameTestInfo, AABB> STRUCTURES = new HashMap<>();

    /** The stand-in structures of {@link #standIn}, by the test that set each: checked as a running test's is. */
    private static final Map<GameTestInfo, AABB> STAND_INS = new HashMap<>();

    private AbsoluteWrites() {}

    /** What {@code GameTestTickerMixin} adds to the runner's ticker: the tests it is running, its own collection. */
    public interface Running {
        Collection<GameTestInfo> deepcharter$running();
    }

    /** The tests the runner is ticking now: placed, started and not yet done, the caller's own included. */
    public static Collection<GameTestInfo> running() {
        return ((Running) (Object) GameTestTicker.SINGLETON).deepcharter$running();
    }

    /**
     * Makes {@code box} of {@code helper}'s level count as another running test's structure until {@code helper}'s test
     * ends: for this guard's own test, which then needs no real neighbour and writes into no stranger's scene.
     */
    public static void standIn(GameTestHelper helper, AABB box) {
        STAND_INS.put(MockPlayers.testInfo(helper), box);
    }

    private static boolean holds(AABB bounds, BlockPos pos) {
        return pos.getX() >= bounds.minX
                && pos.getX() < bounds.maxX
                && pos.getY() >= bounds.minY
                && pos.getY() < bounds.maxY
                && pos.getZ() >= bounds.minZ
                && pos.getZ() < bounds.maxZ;
    }

    /** The name of another running test of {@code level} whose structure holds {@code pos}, if any. */
    private static Optional<String> runningStructureAt(GameTestInfo self, ServerLevel level, BlockPos pos) {
        for (Map.Entry<GameTestInfo, AABB> standIn : STAND_INS.entrySet()) {
            if (standIn.getKey().getLevel() == level && holds(standIn.getValue(), pos)) {
                return Optional.of("a stand-in set by " + standIn.getKey().id());
            }
        }
        for (GameTestInfo other : running()) {
            if (other == self || other.isDone() || other.getLevel() != level) {
                continue;
            }
            AABB bounds = STRUCTURES.get(other);
            if (bounds == null) {
                try {
                    bounds = other.getStructureBounds();
                } catch (IllegalStateException noTestBlock) {
                    // Its block entity is gone: the runner fails such a test, and nothing of it stands there.
                    continue;
                }
                STRUCTURES.put(other, bounds);
            }
            if (holds(bounds, pos)) {
                return Optional.of(other.id().toString());
            }
        }
        return Optional.empty();
    }

    /** What {@code GameTestInfoMixin} adds to every test's info: how often {@link #afterTick} has run for it. */
    public interface Hooked {
        int deepcharter$afterTicks();

        void deepcharter$countAfterTick();
    }

    private record Spot(ServerLevel level, BlockPos pos) {
        /**
         * The block now, or empty when its chunk is no longer loaded: read without loading it, since a load on the
         * server thread stalls every test. A test's forced chunks are released in its {@code finish}, which runs before
         * the guard judges a test that succeeded; the release takes effect when the chunk map next runs its updates, so
         * those chunks are still here. A chunk the test loaded only for a moment may have gone already; then the last
         * state written there is what the chunk was saved with.
         */
        Optional<BlockState> state() {
            boolean loaded = level.getChunkSource()
                            .getChunkNow(
                                    SectionPos.blockToSectionCoord(pos.getX()),
                                    SectionPos.blockToSectionCoord(pos.getZ()))
                    != null;
            return loaded ? Optional.of(level.getBlockState(pos)) : Optional.empty();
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
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int maxX;
        private final int maxY;
        private final int maxZ;
        private final Map<Spot, BlockState> before = new LinkedHashMap<>();
        /** The last state the test wrote at each recorded block: what holds there once its chunk has unloaded. */
        private final Map<Spot, BlockState> written = new HashMap<>();

        private TestSites.@Nullable Claims claims;
        private int unresolvedTick = -1;
        private boolean restore;
        /** The first write into another running test's structure, as the failure says it. */
        private @Nullable String intrusion;

        Watch(GameTestInfo info, AABB bounds) {
            this.info = info;
            this.bounds = bounds;
            // The structure's blocks: the AABB's min corners are block corners and its max ones exclusive.
            minX = (int) Math.floor(bounds.minX);
            minY = (int) Math.floor(bounds.minY);
            minZ = (int) Math.floor(bounds.minZ);
            maxX = (int) Math.ceil(bounds.maxX);
            maxY = (int) Math.ceil(bounds.maxY);
            maxZ = (int) Math.ceil(bounds.maxZ);
        }

        /**
         * Called for every write while the test ticks, so it allocates nothing for a write it never records. A block
         * already recorded keeps its first state and takes the latest one written, also from a cleanup that runs once
         * the test is done; a new one is recorded only while the test runs.
         */
        void record(ServerLevel level, BlockPos pos, BlockState state) {
            // Cheapest first, and nothing allocated, for the writes that are never recorded: the structure's, an
            // unshared level's and a claimed column's (a light tower sets its glows there every tick).
            if (inOwnStructure(level, pos) || !TestSites.isShared(level)) {
                return;
            }
            if (intrusion == null && !info.isDone()) {
                intrusion = intrusionAt(level, pos, state);
            }
            if (claims().contain(pos)) {
                return;
            }
            Spot spot = new Spot(level, pos.immutable());
            if (before.containsKey(spot)) {
                written.put(spot, state);
                return;
            }
            if (info.isDone()) {
                return;
            }
            BlockState now = level.getBlockState(pos);
            // A repair re-syncs the look of every loaded terminal of its type, those in other tests' structures too
            // (MoleSlotTest's repair, beside hangar tests that clear their own console when they end). Such a write
            // changes nothing to judge, and recording it would blame the repairing test for the owner's own cleanup.
            // A write of what is already there is still recorded: the game may change the block in its own tick, and
            // the test's next write must not take that for what the world had.
            if (now != state && sameLook(now, state)) {
                return;
            }
            before.put(spot, now);
            written.put(spot, state);
        }

        /**
         * The failure for a write of {@code state} at {@code pos} if it lands in another running test's structure and
         * changes how it looks there, or null. A repair that only relights a terminal there changes nothing.
         */
        private @Nullable String intrusionAt(ServerLevel level, BlockPos pos, BlockState state) {
            Optional<String> other = runningStructureAt(info, level, pos);
            if (other.isEmpty() || sameLook(level.getBlockState(pos), state)) {
                return null;
            }
            return ("%s set %s at %s, inside the structure of %s, which was running (#1733). The runner lays a batch's"
                            + " tests side by side, so the block lands in that test's scene, and a survival mock player"
                            + " waiting at its spawn suffocates in it, even if this test puts it back later. Build inside"
                            + " this test's own structure (a larger one: @GameTest(structure = ...)), above every"
                            + " neighbour's, or in a site it claims in TestSiteTable.")
                    .formatted(info.id(), state, new Spot(level, pos.immutable()), other.get());
        }

        private boolean inOwnStructure(ServerLevel level, BlockPos pos) {
            int x = pos.getX();
            int y = pos.getY();
            int z = pos.getZ();
            return level == info.getLevel() && x >= minX && x < maxX && y >= minY && y < maxY && z >= minZ && z < maxZ;
        }

        /**
         * The claims of the test classes on the stack of the test's first write outside its structure. They are fixed
         * from that one stack, so a later write made through another class that holds claims of its own is judged by
         * the first set: walking the stack on every write would cost a stack walk per block of a carve. Every test that
         * stages through a claim-holding helper ({@code ChassisChecks}) calls it from its first write on.
         */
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
            List<String> changed = new ArrayList<>();
            for (Map.Entry<Spot, BlockState> entry : before.entrySet()) {
                Spot spot = entry.getKey();
                Optional<BlockState> now = spot.state();
                BlockState last = now.orElseGet(() -> written.getOrDefault(spot, entry.getValue()));
                if (!sameLook(entry.getValue(), last)) {
                    changed.add(
                            now.isPresent()
                                    ? "%s was %s, now %s".formatted(spot, entry.getValue(), last)
                                    : "%s was %s, last set to %s, and its chunk has unloaded with it, so it cannot be put back here"
                                            .formatted(spot, entry.getValue(), last));
                }
            }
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

        /**
         * Puts every recorded block whose chunk is loaded back, the last written first, without neighbour updates or
         * drops. A block in a chunk that has gone is left for {@link #leaks} to report.
         */
        void putBack() {
            List<Map.Entry<Spot, BlockState>> entries = new ArrayList<>(before.entrySet());
            Collections.reverse(entries);
            for (Map.Entry<Spot, BlockState> entry : entries) {
                Spot spot = entry.getKey();
                Optional<BlockState> now = spot.state();
                if (now.isPresent() && now.get() != entry.getValue()) {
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
    public static boolean sameLook(BlockState before, BlockState now) {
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
        }
        ticking = watch;
    }

    /** Stops attributing writes; called as the test's tick returns. */
    public static void exit() {
        ticking = null;
    }

    /**
     * Records a write of {@code state} the ticking test makes to {@code pos}, before it lands; called by
     * {@code LevelSetBlockMixin}.
     */
    public static void beforeWrite(Level level, BlockPos pos, BlockState state) {
        Watch watch = ticking;
        if (watch != null && level instanceof ServerLevel server) {
            watch.record(server, pos, state);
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
     * Called by {@code GameTestInfoMixin} after each tick's test code, before the runner reports: judges a test that
     * has succeeded in this tick, once its {@code finally} blocks and its cleanups have run.
     */
    public static void afterTick(GameTestInfo info) {
        ((Hooked) info).deepcharter$countAfterTick();
        if (info.isDone()) {
            judge(info);
            return;
        }
        Watch watch = WATCHES.get(info);
        if (watch != null && watch.intrusion != null) {
            // Failed now, not at the end: the neighbour it wrote into is the one that would otherwise fail first.
            info.fail(new GameTestAssertException(Component.literal(watch.intrusion), info.getTick()));
        }
    }

    /**
     * Ends {@code info}'s watch: puts back what it asked to ({@link #restoreOnFinish}), then fails it, if it has not
     * failed already, for any block still changed. Does nothing for a test whose watch has ended.
     */
    public static void judge(GameTestInfo info) {
        settle(info).ifPresent(info::fail);
    }

    /** {@link #judge}'s verdict, the failure to pass to {@code fail}. Ends the watch, so a second call finds none. */
    public static Optional<GameTestException> settle(GameTestInfo info) {
        Watch watch = WATCHES.remove(info);
        if (watch == null) {
            return Optional.empty();
        }
        if (watch.restore) {
            watch.putBack();
        }
        if (info.getError() != null) {
            return Optional.empty();
        }
        if (watch.intrusion != null) {
            return Optional.of(new GameTestAssertException(Component.literal(watch.intrusion), info.getTick()));
        }
        return watch.leaks().map(message -> new GameTestAssertException(Component.literal(message), info.getTick()));
    }

    /**
     * Called when {@code info} finishes, before its forced chunks are released. A test that failed has its put-back
     * done here and is not judged: it fails anyway. One that succeeded inside its own tick is left to
     * {@link #afterTick}, since its {@code finally} blocks have not run yet; one that succeeded anywhere else, where no
     * {@code afterTick} follows, is judged here.
     */
    public static void finish(GameTestInfo info) {
        STRUCTURES.remove(info);
        STRUCTURES.keySet().removeIf(GameTestInfo::isDone);
        STAND_INS.remove(info);
        Watch current = ticking;
        if (info.getError() != null) {
            settle(info);
        } else if (current == null || current.info != info) {
            judge(info);
        }
    }
}
