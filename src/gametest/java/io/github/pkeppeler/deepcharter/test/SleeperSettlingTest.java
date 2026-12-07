package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Ledger;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Survey;
import io.github.pkeppeler.deepcharter.outpost.SettlingTuning;
import io.github.pkeppeler.deepcharter.outpost.VisitCause;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms.Room;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Server GameTests for #1005, the Sleeper's away settling (ADR 0079, 0179): an outpost heard outside draws the
 * Sleeper's at its layer's rate for each unit of noise, and each visit breaks exposed blocks the depth does not rate. A
 * hall is a room of {@link SettlingRooms} in layer 3, in the hollows, settled with a synthetic game time and a tuning
 * that makes a heard outpost's visit certain ({@link SettlingRooms#SURE_SLEEPERS}).
 */
public class SleeperSettlingTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    private static final int WINDOWS_A_DAY = SettlingTuning.TICKS_PER_DAY / SettlingTuning.DEFAULT.windowTicks();

    static Block stalkPlanks() {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "stalk_planks"));
    }

    private static BlockState felt() {
        return OutpostRegistry.FUNGAL_FELT.defaultBlockState();
    }

    /** Every block of {@code box} in {@code room}'s level, by position. */
    private static Map<BlockPos, BlockState> snapshot(Room room, BoundingBox box) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        BlockPos.betweenClosedStream(box)
                .forEach(pos -> blocks.put(pos.immutable(), room.level().getBlockState(pos)));
        return blocks;
    }

    private static Ledger settleDays(Room room, int days) {
        return OutpostSettling.settle(
                room.level(),
                room.outpost(),
                room.ledger(),
                SettlingRooms.after(days * WINDOWS_A_DAY),
                SettlingRooms.SURE_SLEEPERS);
    }

    /**
     * A slag hall, its opening plugged with slag and curtained with felt under the plug, a furnace working inside:
     * nothing is exposed and nothing is heard, so 30 days of certain Sleeper's visits find nothing and the zone comes
     * back block for block as it was left.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void aClosedRatedDampedHallComesBackUnchanged(GameTestHelper helper) {
        Room room = SettlingRooms.stageSealed(helper, 70, SettlingRooms.nobody(), 3);
        SettlingRooms.lineShell(room, SlagBrick.BLOCK.defaultBlockState());
        SettlingRooms.openToOutside(room);
        OutpostNoiseTest.whenLoaded(helper, room)
                .thenExecute(() -> {
                    BlockPos foot = SettlingRooms.shaftFoot(room);
                    room.level().setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
                    room.level().setBlock(foot, SlagBrick.BLOCK.defaultBlockState(), 3);
                    room.level().setBlock(foot.below(), felt(), 3);
                    room.level().setBlock(room.floor().offset(-3, 1, -3), Blocks.FURNACE.defaultBlockState(), 3);
                    Map<BlockPos, BlockState> before = snapshot(room, room.zone());
                    Ledger after = settleDays(room, 30);
                    expect(
                            helper,
                            after.survey().equals(Optional.of(new Survey(true, 0, 0, 0, 0))),
                            "a closed, rated, damped hall has nothing heard and nothing breakable: %s",
                            after.survey());
                    expect(helper, after.unread().isEmpty(), "nothing came, nothing to report: %s", after.unread());
                    expect(helper, after.pending().isEmpty(), "nothing waits: %s", after.pending());
                    Map<BlockPos, BlockState> now = snapshot(room, room.zone());
                    expect(helper, now.equals(before), "the zone comes back unchanged after 30 days");
                })
                .thenSucceed();
    }

    /** A hall of stalk planks open to the outside, its barrel gone: blocks a creature reaches and may break. */
    private static Room openPlankHall(GameTestHelper helper, int slot) {
        Room room = SettlingRooms.stageSealed(helper, slot, SettlingRooms.nobody(), 3);
        SettlingRooms.lineShell(room, stalkPlanks().defaultBlockState());
        SettlingRooms.openToOutside(room);
        return room;
    }

    /**
     * A stalk-plank hall open to the outside, with a furnace on its floor: heard at a machine's loudness, so a day of
     * certain visits breaks planks and says the hall was heard. Only blocks a creature reaches go: a plank buried in
     * the rock behind the wall, and the rock itself, stay.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void anOpenHeardHallLosesItsExposedPlanksAndSaysItWasHeard(GameTestHelper helper) {
        Room room = openPlankHall(helper, 71);
        OutpostNoiseTest.whenLoaded(helper, room)
                .thenExecute(() -> {
                    BoundingBox lining = SettlingRooms.shellBox(room);
                    BlockPos buried = new BlockPos(
                            lining.minX() - 2,
                            room.floor().getY() + 2,
                            room.floor().getZ());
                    room.level().setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
                    room.level().setBlock(buried, stalkPlanks().defaultBlockState(), 3);
                    room.level().setBlock(room.floor().offset(-3, 1, -3), Blocks.FURNACE.defaultBlockState(), 3);
                    Map<BlockPos, BlockState> rockBefore = snapshot(room, rock(room));

                    Ledger after = settleDays(room, 1);
                    expect(helper, after.unread().visits() == WINDOWS_A_DAY, "a visit every window: %s", after);
                    expect(
                            helper,
                            after.unread().causes().equals(Set.of(VisitCause.NOISE)),
                            "the report says the hall was heard: %s",
                            after.unread());
                    int lost = after.unread().broken().values().stream()
                            .mapToInt(Integer::intValue)
                            .sum();
                    // The furnace holds items, so if it is picked it spills into a heap rather than being lost.
                    expect(
                            helper,
                            lost + after.unread().heaps() == WINDOWS_A_DAY * SettlingTuning.DEFAULT.maxBlocksPerVisit(),
                            "every visit breaks its most: %s and %s heaps",
                            after.unread().broken(),
                            after.unread().heaps());
                    expect(
                            helper,
                            after.unread()
                                    .broken()
                                    .keySet()
                                    .equals(Set.of(BuiltInRegistries.BLOCK.getKey(stalkPlanks()))),
                            "only planks are lost: %s",
                            after.unread().broken());
                    expect(
                            helper,
                            room.level().getBlockState(buried).is(stalkPlanks()),
                            "a plank behind rock is not reached");
                    expect(
                            helper,
                            snapshot(room, rock(room)).equals(rockBefore),
                            "the rock round the hall is the world's and stays");
                })
                .thenSucceed();
    }

    /**
     * The same open hall with its furnace in a felt booth: it has planks to lose, but nothing is heard, so a day of
     * the Sleeper's certain rate brings nobody.
     */
    @GameTest(environment = CampaignEnvironments.D, maxTicks = MAX_TICKS)
    public void anOpenHallWithNothingHeardDrawsNobody(GameTestHelper helper) {
        Room room = openPlankHall(helper, 72);
        OutpostNoiseTest.whenLoaded(helper, room)
                .thenExecute(() -> {
                    room.level().setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
                    BlockPos furnace = room.floor().offset(-3, 1, -3);
                    room.level().setBlock(furnace, Blocks.FURNACE.defaultBlockState(), 3);
                    for (Direction face : Direction.values()) {
                        if (room.level().getBlockState(furnace.relative(face)).isAir()) {
                            room.level().setBlock(furnace.relative(face), felt(), 3);
                        }
                    }
                    Ledger after = settleDays(room, 1);
                    expect(
                            helper,
                            after.survey().map(Survey::noise).equals(Optional.of(0))
                                    && after.survey().map(Survey::breakable).orElse(0) > 0,
                            "the hall has blocks to lose and nothing heard: %s",
                            after.survey());
                    expect(helper, after.unread().isEmpty(), "a quiet hall draws nobody: %s", after.unread());
                })
                .thenSucceed();
    }

    /** A slab of the rock wall beyond the lining on the hall's west side, the buried plank's column excluded. */
    private static BoundingBox rock(Room room) {
        BoundingBox lining = SettlingRooms.shellBox(room);
        return new BoundingBox(
                lining.minX() - 1,
                lining.minY(),
                lining.minZ() + 1,
                lining.minX() - 1,
                lining.maxY() - 1,
                room.floor().getZ() - 1);
    }
}
