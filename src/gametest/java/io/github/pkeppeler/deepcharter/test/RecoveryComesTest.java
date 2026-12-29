package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryTuning;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.transmission.ActThree;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTest for act 3 as it happens in play (#930), with nothing asked or rolled by the test: crews sit with ore
 * in the Cinder Crust, the zone sends them the Chairman's first notice, that begins act 3, and a Recovery unit comes by
 * the game's own chance, not sooner than the notice leaves them time to read.
 */
public class RecoveryComesTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryComesTest.class);
    private static final int LAYER = 6;
    private static final int X = 61008;
    private static final int Z = 61136;
    private static final int STEP = 64;
    /** Crews that wait: with so many, all of them wait for as long as {@link #LONGEST} once in 100,000 runs. */
    private static final int CREWS = 8;
    /** Rows of a crew's shaft: more than a unit needs of way. */
    private static final int ROWS = 52;

    private static final int GAP = RecoveryTuning.DEFAULT.draw().gapTicks();
    private static final int LONGEST = 8_400;
    /** Ticks within which the notice comes to somebody who stands in its zone. */
    private static final int NOTICE_TICKS = 100;

    /** One crew, and the tick of its notice; -1 before. */
    private static final class Crew {
        private final PodEntity pod;
        private final CharterId charter;
        private final long from;
        private long noticeAt = -1;

        private Crew(PodEntity pod, CharterId charter, long from) {
            this.pod = pod;
            this.charter = charter;
            this.from = from;
        }
    }

    /** In an environment of its own, as the test server has the rule off that Recovery units keep to: spawn_mobs. */
    @GameTest(environment = "deepcharter-test:recovery_comes", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LONGEST + 200)
    public void theNoticeComesAndThenAUnit(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper.getLevel().getServer(), LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        int top = Zones.span(band, 0).high() - 4;
        List<Crew> crews = new ArrayList<>();
        boolean[] over = {false};
        TestTicks.each(helper, () -> {
            if (crews.isEmpty() || over[0]) {
                return;
            }
            for (Crew crew : crews) {
                crew.pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                long now = helper.getTick();
                if (crew.noticeAt < 0 && ActThree.entered(level.getServer(), crew.charter)) {
                    crew.noticeAt = now;
                }
                expect(helper, crew.noticeAt >= 0 || now - crew.from < NOTICE_TICKS, "no notice comes");
                // entity-query: round a pod with a pilot, in its own ticking chunks
                boolean comes = !level.getEntities(
                                CreatureRegistry.RECOVERY_UNIT,
                                crew.pod.getBoundingBox().inflate(4, ROWS, 4),
                                RecoveryUnit::isAlive)
                        .isEmpty();
                if (comes) {
                    expect(helper, crew.noticeAt >= 0, "one comes before act 3");
                    expect(helper, now - crew.noticeAt >= GAP - 2, "one comes %s ticks on", now - crew.noticeAt);
                    over[0] = true;
                    LOGGER.info("[recovery-comes] {} ticks after the notice", now - crew.noticeAt);
                }
                expect(helper, now - crew.from < LONGEST, "none has come");
            }
            if (over[0]) {
                crews.forEach(crew -> {
                    crew.pod.ejectPassengers();
                    crew.pod.discard();
                });
                helper.succeed();
            }
        });
        List<BlockPos> places = new ArrayList<>();
        for (int i = 0; i < CREWS; i++) {
            places.add(new BlockPos(X + i * STEP + 8, top - ROWS, Z + 8));
        }
        FarChunks.awaitEntityTicking(helper, level, places, i -> crews.add(crew(helper, level, places.get(i), i)));
    }

    /** A crew in a Mole with ore, at the bottom of a shaft in rock without a cave or lava. */
    private static Crew crew(GameTestHelper helper, ServerLevel level, BlockPos low, int number) {
        int x = low.getX();
        int y = low.getY();
        int z = low.getZ();
        RoomCarver.carve(level, x - 4, x + 3, y - 2, y + ROWS, z - 4, z + 3, LayerBlocks.SCORIA);
        RoomCarver.carve(level, x - 2, x + 1, y, y + ROWS - 1, z - 2, z + 1, Blocks.AIR);
        MockPlayer pilot = MockPlayers.join(helper, "Noticed" + number);
        pilot.player().setGameMode(GameType.SURVIVAL);
        CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(x, y, z);
        level.addFreshEntity(pod);
        PodComponents.register(pod, charter);
        expect(helper, HoldLoads.add(pod, OreRegistry.stack(OreType.IRONIUM)), "the hold takes an ore");
        pilot.teleportTo(level, pod.position(), 0f, 0f);
        expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        return new Crew(pod, charter, helper.getTick());
    }
}
