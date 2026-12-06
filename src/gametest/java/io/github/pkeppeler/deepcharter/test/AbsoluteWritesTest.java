package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.mixin.GameTestInfoErrorAccess;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #1970's guard ({@link AbsoluteWrites}). The hook runs on every test, and the guard fails a test
 * through its info; a block set straight on the level outside the structure and left is named, and put back it is not;
 * {@link AbsoluteWrites#restoreOnFinish} puts it back itself. Each exclusion (the test's own structure, a column it
 * claims, a level the tests do not share, a terminal's look, a chunk finishing its generation) has a case it keeps
 * quiet and one just past it that is still named. Every case puts the world back as it found it, so the test itself
 * passes.
 */
public class AbsoluteWritesTest {
    /** The columns this class claims in {@code TestSiteTable}: one claimed, and the one east of it, unclaimed. */
    static final int CLAIMED_X = 70_000;

    static final int CLAIMED_Z = 70_000;

    private static final int FAR_WAIT_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 200;

    /**
     * The guard's hook after each tick's test code is applied and runs for this test: each case below calls the guard
     * directly, so this one stands for the hook. Caught: the after-tick hook's body removed.
     */
    @GameTest
    public void theGuardRunsAfterEveryTick(GameTestHelper helper) {
        GameTestInfo info = MockPlayers.testInfo(helper);
        helper.runAtTickTime(2, () -> {
            int runs = ((AbsoluteWrites.Hooked) info).deepcharter$afterTicks();
            expect(helper, runs >= 2, "the guard's after-tick hook ran %s times by tick 2, wanted 2 or more", runs);
            helper.succeed();
        });
    }

    /**
     * A block one past the structure, set through the level and left, fails the test through its own info, with what
     * the world had there and how to put it back; once put back, nothing is named. The failure is taken back before
     * the test goes on. Caught: {@code judge} not passing the failure to {@code info.fail}.
     */
    @GameTest
    public void aBlockLeftOutsideTheStructureFailsTheTest(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        GameTestInfo info = MockPlayers.testInfo(helper);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> named = AbsoluteWrites.leaks(info);
        AbsoluteWrites.judge(info);
        @Nullable GameTestException failed = info.getError();
        ((GameTestInfoErrorAccess) info).deepcharter$setError(null);
        level.setBlock(past, before, Block.UPDATE_CLIENTS);
        String place = place(past);
        expect(
                helper,
                failed != null
                        && failed.getDescription().getString().contains(place)
                        && failed.getDescription().getString().contains("now Block{minecraft:stone}")
                        && failed.getDescription().getString().contains("restoreOnFinish"),
                "a stone left at %s should fail the test, naming it and how to put it back; it failed with %s",
                place,
                failed == null ? "nothing" : failed.getDescription().getString());
        expect(helper, named.isPresent(), "a stone left at %s was not named before the judgement", place);
        helper.succeed();
    }

    /**
     * A block put back before the guard looks is not named: the guard compares with the first state it saw there.
     */
    @GameTest
    public void aBlockPutBackIsNotNamed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(past, before, Block.UPDATE_CLIENTS);
        Optional<String> leaks = AbsoluteWrites.leaks(MockPlayers.testInfo(helper));
        expect(helper, leaks.isEmpty(), "the stone was put back, yet the guard named: %s", leaks);
        helper.succeed();
    }

    /**
     * A block put back in a {@code finally} after {@code succeed()} is back before the runner judges: this test passes
     * only if the guard judges once the tick's test code has unwound, as ScannerTiersTest's scenes are put back.
     */
    @GameTest
    public void aBlockPutBackAfterSucceedPasses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        try {
            helper.succeed();
        } finally {
            level.setBlock(past, before, Block.UPDATE_CLIENTS);
        }
    }

    /**
     * A block written through the level on the structure's last cell is the runner's to clear and not named; the cell
     * one past it is. Caught: the structure's x bound off by one.
     */
    @GameTest
    public void aBlockInsideTheStructureIsNotNamed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int size = (int) helper.getRelativeBounds().getXsize();
        BlockPos lastInside = helper.absolutePos(new BlockPos(size - 1, 1, 0));
        level.setBlock(lastInside, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> inside = AbsoluteWrites.leaks(MockPlayers.testInfo(helper));
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> outside = AbsoluteWrites.leaks(MockPlayers.testInfo(helper));
        level.setBlock(past, before, Block.UPDATE_CLIENTS);
        expect(helper, inside.isEmpty(), "a block on the structure's last cell was named: %s", inside);
        expect(
                helper,
                outside.isPresent() && outside.get().contains(place(past)),
                "a block one past the structure, at %s, should be named, got: %s",
                place(past),
                outside);
        helper.succeed();
    }

    /**
     * A column this class claims is its own: a block left there is not named, and one in the column east of it, which
     * nothing claims, is. Caught: the claims ignored.
     */
    @GameTest(maxTicks = FAR_WAIT_TICKS)
    public void aClaimedColumnIsTheTestsOwn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int y = TestLayers.worldY(TestLayers.SURFACE, 150);
        BlockPos claimed = new BlockPos(CLAIMED_X, y, CLAIMED_Z);
        BlockPos unclaimed = claimed.east();
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(level, CLAIMED_X, CLAIMED_Z, CLAIMED_X + 1, CLAIMED_Z),
                () -> expectQuietThenNamed(helper, level, claimed, level, unclaimed, "a claimed column"));
    }

    /**
     * What a chunk writes as it finishes its generation is not the test's, though the test's tick ran it: a lava source
     * marked for post-processing in a column nothing claims flows down when the chunk post-processes (#1966), and that
     * flow is not named. A block the test then sets in the same cell is. Caught: the generation span ignored.
     */
    @GameTest(maxTicks = FAR_WAIT_TICKS)
    public void aChunkFinishingItsGenerationIsNotTheTestsWrite(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos source = new BlockPos(CLAIMED_X + 1, TestLayers.worldY(TestLayers.SURFACE, 150), CLAIMED_Z);
        BlockPos below = source.below();
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.overBlocks(level, source.getX(), source.getZ(), source.getX(), source.getZ()), () -> {
                    GameTestInfo info = MockPlayers.testInfo(helper);
                    LevelChunk chunk = level.getChunkSource()
                            .getChunkNow(
                                    SectionPos.blockToSectionCoord(source.getX()),
                                    SectionPos.blockToSectionCoord(source.getZ()));
                    if (chunk == null) {
                        throw failure(helper, "the chunk of %s is not loaded", place(source));
                    }
                    expect(
                            helper,
                            level.getBlockState(source).isAir()
                                    && level.getBlockState(below).isAir(),
                            "the cells at %s and below should be air, got %s and %s",
                            place(source),
                            level.getBlockState(source),
                            level.getBlockState(below));
                    // Straight into the chunk, as worldgen writes: no Level.setBlock, so the guard does not see it.
                    chunk.setBlockState(source, Blocks.LAVA.defaultBlockState(), 0);
                    // A full chunk's markPosForPostProcessing only logs a warning; the packed list is what a
                    // chunk saved mid-generation brings back.
                    chunk.addPackedPostProcess(
                            ShortList.of(ProtoChunk.packOffsetCoordinates(source)),
                            chunk.getSectionIndex(source.getY()));
                    chunk.postProcessGeneration(level);
                    boolean flowed = level.getFluidState(below).is(FluidTags.LAVA);
                    Optional<String> generated = AbsoluteWrites.leaks(info);
                    chunk.setBlockState(below, Blocks.AIR.defaultBlockState(), 0);
                    chunk.setBlockState(source, Blocks.AIR.defaultBlockState(), 0);
                    level.setBlock(below, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    Optional<String> written = AbsoluteWrites.leaks(info);
                    level.setBlock(below, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    expect(
                            helper,
                            flowed,
                            "the marked lava at %s did not flow down as the chunk post-processed",
                            place(source));
                    expect(helper, generated.isEmpty(), "the chunk's own flow was named: %s", generated);
                    expect(
                            helper,
                            written.isPresent() && written.get().contains(place(below)),
                            "stone the test set at %s should be named, got: %s",
                            place(below),
                            written);
                    helper.succeed();
                });
    }

    /**
     * A level the tests do not share (the Nether) is left to the test that stages there: a block left in it is not
     * named, and the same block one past the structure in the test's own level is. Caught: the unshared levels
     * watched.
     */
    @GameTest(maxTicks = FAR_WAIT_TICKS)
    public void anUnsharedLevelIsNotWatched(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        if (nether == null) {
            throw failure(helper, "the test server has no Nether");
        }
        int y = nether.getMinY() + 100; // level-height: the Nether is no layer, so a height in it is the level's own
        BlockPos inNether = new BlockPos(CLAIMED_X / 8, y, CLAIMED_Z / 8);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(nether, inNether.getX(), inNether.getZ(), inNether.getX(), inNether.getZ()),
                () -> expectQuietThenNamed(helper, nether, inNether, helper.getLevel(), past(helper), "the Nether"));
    }

    /**
     * A terminal that differs only in its {@code active} look counts as unchanged; one turned to face another way does
     * not, and neither does stone where there was air.
     */
    @GameTest
    public void aTerminalsLookAloneIsNotAChange(GameTestHelper helper) {
        BlockState dark = TerminalTypes.FUEL_PUMP.block().defaultBlockState().setValue(TextureProperties.ACTIVE, false);
        BlockState lit = dark.setValue(TextureProperties.ACTIVE, true);
        BlockState turned = dark.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        expect(helper, AbsoluteWrites.sameLook(dark, lit), "a pump lit by a repair counts as changed");
        expect(
                helper,
                dark.getValue(BlockStateProperties.HORIZONTAL_FACING) != Direction.EAST
                        && !AbsoluteWrites.sameLook(dark, turned),
                "a pump turned east counts as unchanged");
        expect(
                helper,
                !AbsoluteWrites.sameLook(Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState()),
                "stone where there was air counts as unchanged");
        helper.succeed();
    }

    /**
     * A repair re-syncs the look of every loaded terminal of its type, other tests' too: such a write is not recorded,
     * so when the terminal's owner later clears it the writer is not blamed; a write that turns the terminal is
     * recorded, and the same clearing is then named. The terminal is set and cleared straight on the chunk, as another
     * test's own blocks are to this one: not through the level, so not as this test's writes. Caught: the look-only
     * skip removed (MoleSlotTest's repair was then blamed for hangar tests clearing their consoles).
     */
    @GameTest
    public void aWriteThatOnlyRelightsATerminalIsNotRecorded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameTestInfo info = MockPlayers.testInfo(helper);
        BlockPos past = past(helper);
        // sync-load: the chunk beside the test's own structure, which the runner has loaded
        LevelChunk chunk = level.getChunkAt(past);
        BlockState before = level.getBlockState(past);
        BlockState dark = TerminalTypes.FUEL_PUMP.block().defaultBlockState().setValue(TextureProperties.ACTIVE, false);
        chunk.setBlockState(past, dark, 0);
        level.setBlock(past, dark.setValue(TextureProperties.ACTIVE, true), Block.UPDATE_CLIENTS);
        chunk.setBlockState(past, before, 0);
        Optional<String> relit = AbsoluteWrites.leaks(info);
        chunk.setBlockState(past, dark, 0);
        level.setBlock(
                past, dark.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), Block.UPDATE_CLIENTS);
        chunk.setBlockState(past, before, 0);
        Optional<String> turned = AbsoluteWrites.leaks(info);
        expect(helper, relit.isEmpty(), "relighting a terminal its owner then cleared was named: %s", relit);
        expect(
                helper,
                turned.isPresent() && turned.get().contains(place(past)),
                "turning a terminal its owner then cleared should be named at %s, got: %s",
                place(past),
                turned);
        // The turned terminal stands recorded, and the world holds what it had: end the watch so it is not judged.
        AbsoluteWrites.settle(info);
        helper.succeed();
    }

    /**
     * A write of what is already there is recorded: when the game then changes the block in its own tick (here set on
     * the chunk, as a salvage patch is set down) and the test clears it, the block is back as the world had it, and
     * nothing is named. Caught: a write of what is already there skipped (it took the game's crates for what the world
     * had and blamed SalvageLotsTest for clearing them).
     */
    @GameTest
    public void aWriteOfWhatIsThereIsRecorded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        // sync-load: the chunk beside the test's own structure, which the runner has loaded
        LevelChunk chunk = level.getChunkAt(past);
        BlockState before = level.getBlockState(past);
        level.setBlock(past, before, Block.UPDATE_CLIENTS);
        chunk.setBlockState(past, Blocks.STONE.defaultBlockState(), 0);
        level.setBlock(past, before, Block.UPDATE_CLIENTS);
        Optional<String> leaks = AbsoluteWrites.leaks(MockPlayers.testInfo(helper));
        expect(helper, leaks.isEmpty(), "a block back as the world had it was named: %s", leaks);
        helper.succeed();
    }

    /**
     * After {@code restoreOnFinish}, ending the watch as the runner does once the test succeeds ({@code settle}) puts
     * the block back as it was, though it was written over twice, and finds nothing left.
     */
    @GameTest
    public void restoreOnFinishPutsTheBlockBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos past = past(helper);
        BlockState before = level.getBlockState(past);
        AbsoluteWrites.restoreOnFinish(helper);
        level.setBlock(past, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(past, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<GameTestException> failure = AbsoluteWrites.settle(MockPlayers.testInfo(helper));
        expect(
                helper,
                failure.isEmpty(),
                "restoreOnFinish left: %s",
                failure.map(f -> f.getDescription().getString()));
        expect(
                helper,
                level.getBlockState(past) == before,
                "restoreOnFinish put %s at %s, the world had %s",
                level.getBlockState(past),
                past,
                before);
        helper.succeed();
    }

    /**
     * Sets stone at {@code quiet} and checks it is not named, then at {@code named} and checks it is, then puts both
     * back.
     */
    private static void expectQuietThenNamed(
            GameTestHelper helper,
            ServerLevel quietLevel,
            BlockPos quiet,
            ServerLevel namedLevel,
            BlockPos named,
            String exclusion) {
        GameTestInfo info = MockPlayers.testInfo(helper);
        BlockState quietBefore = quietLevel.getBlockState(quiet);
        BlockState namedBefore = namedLevel.getBlockState(named);
        quietLevel.setBlock(quiet, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> quietLeaks = AbsoluteWrites.leaks(info);
        namedLevel.setBlock(named, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        Optional<String> namedLeaks = AbsoluteWrites.leaks(info);
        quietLevel.setBlock(quiet, quietBefore, Block.UPDATE_CLIENTS);
        namedLevel.setBlock(named, namedBefore, Block.UPDATE_CLIENTS);
        expect(
                helper,
                quietLeaks.isEmpty(),
                "a block left in %s at %s was named: %s",
                exclusion,
                place(quiet),
                quietLeaks);
        expect(
                helper,
                namedLeaks.isPresent() && namedLeaks.get().contains(place(named)),
                "a block just past %s, at %s, should be named, got: %s",
                exclusion,
                place(named),
                namedLeaks);
        helper.succeed();
    }

    /** The block one past the structure along X, at its first row: in the gap the runner leaves between tests. */
    private static BlockPos past(GameTestHelper helper) {
        int size = (int) helper.getRelativeBounds().getXsize();
        return helper.absolutePos(new BlockPos(size, 1, 0));
    }

    private static String place(BlockPos pos) {
        return "(%s, %s, %s)".formatted(pos.getX(), pos.getY(), pos.getZ());
    }
}
