package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The hauler's toolbox follows the saved power with nobody at it (#2200). A batch of its own: it powers the town for the
 * mod's tick listeners, which light the world's colony.
 */
public class HaulRoadToolboxTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    /** Ticks a box is given to follow the power: several of the road's ticks. */
    private static final int FOLLOW_TICKS = 100;

    @GameTest(environment = "deepcharter-test:haul_road_toolbox", maxTicks = MAX_TICKS)
    public void theToolboxShowsItsFuseOnlyWhileTheTownIsDark(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        BlockPos box = HaulRoad.of(server).orElseThrow().hauler().pos();
        TestCleanups.onFinish(helper, () -> {
            TownPowers.forListeners(server, 0);
            // A chunk that loaded on a powered tick was drawn lit.
            TownLights.draw(server, TownPower.get(server));
        });
        long[] since = {-1};
        boolean[] lit = {false};
        FarChunks.awaitAllEntityTicking(helper, level, List.of(box), () -> {
            expect(helper, showsFuse(helper, level, box), "a dark town's toolbox should show the fuse");
            TownPowers.forListeners(server, MAX_TICKS);
            since[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            if (since[0] < 0) {
                return;
            }
            boolean shows = showsFuse(helper, level, box);
            boolean late = helper.getTick() - since[0] > FOLLOW_TICKS;
            if (!lit[0]) {
                if (!shows) {
                    lit[0] = true;
                    TownPowers.forListeners(server, 0);
                    since[0] = helper.getTick();
                }
                expect(helper, !late, "a powered town's toolbox still shows the fuse");
            } else if (shows) {
                helper.succeed();
            } else {
                expect(helper, !late, "a dark town's toolbox never showed the fuse again");
            }
        });
    }

    private static boolean showsFuse(GameTestHelper helper, ServerLevel level, BlockPos box) {
        BlockState state = level.getBlockState(box);
        expect(helper, state.is(ColonyKit.HAULER_LOCKER), "no toolbox at %s, but %s", box, state);
        return state.getValue(TextureProperties.ACTIVE);
    }
}
