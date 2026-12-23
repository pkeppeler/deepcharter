package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Who the Haul Road's lamps do not light for (#2200): a spectator, and a player too far to the side of the road or past
 * a lamp. A batch of its own: any player of another test would light the same lamps.
 */
public class HaulRoadLampReachTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    /** Ticks a player is left standing: enough for several lamps to come on. */
    private static final int WAIT_TICKS = 40;

    @GameTest(environment = "deepcharter-test:haul_road_lamps", maxTicks = MAX_TICKS)
    public void theLampsIgnoreASpectatorAndAPlayerOutOfReach(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        HaulRoad road = HaulRoad.of(server).orElseThrow();
        List<BlockPos> lamps = road.lamps();
        BlockPos head = road.roadHead().pos();
        BlockPos beside = head.south(HaulRoadTuning.DEFAULT.lampsAside() + 4);
        BlockPos past =
                new BlockPos(lamps.get(1).getX() + HaulRoadTuning.DEFAULT.lampsBehind() + 2, head.getY(), head.getZ());
        MockPlayer walker = MockPlayers.join(helper, "lamp-walker");
        // The lamps go back as they were found, and the walker stops lighting first: the tick that ends the test still
        // lights for a player who is not a spectator.
        Map<BlockPos, Boolean> found = new HashMap<>();
        TestCleanups.onFinish(helper, () -> {
            walker.player().setGameMode(GameType.SPECTATOR);
            found.forEach((lamp, on) -> show(level, lamp, on));
        });
        int[] step = {-1};
        long[] since = {0};
        FarChunks.awaitAllEntityTicking(helper, level, lamps, () -> {
            lamps.forEach(lamp -> found.put(lamp, lit(level, lamp)));
            lamps.forEach(lamp -> show(level, lamp, false));
            expect(
                    helper,
                    Charters.found(
                                    server,
                                    walker.player().getUUID(),
                                    "Lamp " + UUID.randomUUID().toString().substring(0, 8))
                            .isEmpty(),
                    "could not sign the walker on");
            walker.player().setGameMode(GameType.SPECTATOR);
            walker.teleportTo(level, Vec3.atBottomCenterOf(head), -90, 0);
            since[0] = helper.getTick();
            step[0] = 0;
        });
        TestTicks.each(helper, () -> {
            if (step[0] < 0 || step[0] > 2 || helper.getTick() - since[0] < WAIT_TICKS) {
                return;
            }
            // Counted before the checks: a failed one must not run again on lamps the cleanup has darkened.
            int now = step[0]++;
            since[0] = helper.getTick();
            switch (now) {
                case 0 -> {
                    expect(helper, lamps.stream().noneMatch(lamp -> lit(level, lamp)), "a spectator lit a lamp");
                    walker.player().setGameMode(GameType.CREATIVE);
                    walker.teleportTo(level, Vec3.atBottomCenterOf(beside), -90, 0);
                }
                case 1 -> {
                    expect(
                            helper,
                            lamps.stream().noneMatch(lamp -> lit(level, lamp)),
                            "a player far beside the road lit a lamp");
                    walker.teleportTo(level, Vec3.atBottomCenterOf(past), -90, 0);
                }
                default -> {
                    expect(helper, lamps.stream().anyMatch(lamp -> lit(level, lamp)), "no lamp lit ahead");
                    expect(
                            helper,
                            !lit(level, lamps.get(0)) && !lit(level, lamps.get(1)),
                            "a lamp far behind the player lit");
                    helper.succeed();
                }
            }
        });
    }

    private static boolean lit(ServerLevel level, BlockPos lamp) {
        BlockState state = level.getBlockState(lamp);
        return state.is(ColonyBlocks.COMPANY_LAMP) && state.getValue(TextureProperties.ACTIVE);
    }

    private static void show(ServerLevel level, BlockPos lamp, boolean on) {
        BlockState state = level.getBlockState(lamp);
        if (state.is(ColonyBlocks.COMPANY_LAMP)) {
            level.setBlockAndUpdate(lamp, state.setValue(TextureProperties.ACTIVE, on));
        }
    }
}
