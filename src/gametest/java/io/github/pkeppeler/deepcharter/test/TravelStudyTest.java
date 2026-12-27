package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Study of #233, throwaway: players driven in a straight line through new ground of the campaign world, on the wall
 * clock, and how far ahead of each the ground is there. {@code DEEPCHARTER_TRAVEL=<players>x<blocks a second>,...}.
 */
public class TravelStudyTest {
    private static final String LEGS = System.getenv("DEEPCHARTER_TRAVEL");
    private static final int VIEW =
            Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_TRAVEL_VIEW", "10"));
    /** The middle of layer 1. A column is made whole, so the row changes nothing it costs. */
    private static final int ROW = CampaignBands.LAYER_1.minY() + CampaignBands.LAYER_1.height() / 2;

    private static final double SECONDS =
            Double.parseDouble(System.getenv().getOrDefault("DEEPCHARTER_TRAVEL_SECONDS", "40"));
    /** The time at a leg's start left out of its lowest margin and rate. */
    private static final double RUN_IN = 10;

    private record Leg(int players, double speed) {}

    @GameTest(maxTicks = 4 * 3600 * 1000 / FarChunks.POLL_MILLIS)
    public void travel(GameTestHelper helper) {
        if (LEGS == null) {
            helper.succeed();
            return;
        }
        List<Leg> legs = new ArrayList<>();
        for (String leg : LEGS.split(",", -1)) {
            String[] parts = leg.split("x", -1);
            legs.add(new Leg(Integer.parseInt(parts[0]), Double.parseDouble(parts[1])));
        }
        ServerLevel level = TestLevels.deepcharter(helper.getLevel().getServer(), "campaign_full");
        ServerChunkCache chunks = level.getChunkSource();
        chunks.setViewDistance(VIEW);
        List<MockPlayer> mocks = new ArrayList<>();
        int most = legs.stream().mapToInt(Leg::players).max().orElseThrow();
        for (int i = 0; i < most; i++) {
            MockPlayer mock = MockPlayers.join(helper, "traveller-" + i);
            mock.player().setNoGravity(true);
            mock.player().setPermanentlyInvulnerable(true);
            mocks.add(mock);
        }
        long[] lastTick = {System.nanoTime()};
        int[] leg = {-1};
        boolean[] moving = {false};
        long[] began = {0};
        long[] cpu = {0};
        double[] lowest = {0};
        double[] sums = {0, 0};
        TestTicks.each(helper, () -> {
            waitOutTheTick(chunks, lastTick);
            if (leg[0] < 0 || (moving[0] && seconds(began[0]) > SECONDS)) {
                if (leg[0] >= 0) {
                    StageClock.report(
                            "travel-" + legs.get(leg[0]).players + "x" + legs.get(leg[0]).speed,
                            leg[0],
                            seconds(began[0]) - RUN_IN,
                            (cpuNanos() - cpu[0]) / 1e6,
                            0);
                    double cores = (cpuNanos() - cpu[0]) / 1e9 / (seconds(began[0]) - RUN_IN);
                    StageClock.LOGGER.info(
                            "[travel]\t{}\t{}\tlowest\t{}\tmean\t{}\tend\t{}\tcores\t{}",
                            legs.get(leg[0]).players,
                            legs.get(leg[0]).speed,
                            String.format("%.0f", lowest[0]),
                            String.format("%.0f", sums[0] / sums[1]),
                            String.format("%.0f", margin(chunks, mocks, legs.get(leg[0]).players)),
                            String.format("%.2f", cores));
                }
                leg[0]++;
                moving[0] = false;
                if (leg[0] == legs.size()) {
                    helper.succeed();
                    return;
                }
                for (int i = 0; i < most; i++) {
                    // Far from the leg before, and the players far from each other. Those not used stand together.
                    boolean used = i < legs.get(leg[0]).players;
                    place(chunks, mocks.get(i), level, 40_000, used ? 40_000 + leg[0] * 3_000 + i * 700 : 90_000);
                }
                return;
            }
            int players = legs.get(leg[0]).players;
            if (!moving[0]) {
                // The first view is whole before the leg starts.
                if (margin(chunks, mocks, players) >= VIEW * 16 && chunks.getPendingTasksCount() == 0) {
                    moving[0] = true;
                    began[0] = System.nanoTime();
                    cpu[0] = 0;
                    lowest[0] = Double.MAX_VALUE;
                    sums[0] = 0;
                    sums[1] = 0;
                }
                return;
            }
            double x = 40_000 + seconds(began[0]) * legs.get(leg[0]).speed;
            for (int i = 0; i < players; i++) {
                place(chunks, mocks.get(i), level, x, mocks.get(i).player().getZ());
            }
            if (seconds(began[0]) >= RUN_IN) {
                if (cpu[0] == 0) {
                    cpu[0] = cpuNanos();
                    StageClock.reset();
                }
                double margin = margin(chunks, mocks, players);
                lowest[0] = Math.min(lowest[0], margin);
                sums[0] += margin;
                sums[1]++;
            }
        });
    }

    /** Holds the server to 20 ticks a second, running its chunk tasks meanwhile as a real server does between ticks. */
    private static void waitOutTheTick(ServerChunkCache chunks, long[] lastTick) {
        long due = lastTick[0] + 50_000_000;
        while (System.nanoTime() < due) {
            if (!chunks.pollTask()) {
                try {
                    Thread.sleep(0, 500_000);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        lastTick[0] = System.nanoTime();
    }

    private static void place(ServerChunkCache chunks, MockPlayer mock, ServerLevel level, double x, double z) {
        if (mock.player().level() != level) {
            mock.teleportTo(level, new Vec3(x, ROW, z), 0, 0);
        } else {
            mock.player().setPos(x, ROW, z);
        }
        chunks.move(mock.player());
    }

    /**
     * Blocks from the player worst off to the first chunk ahead that is not there, in the three rows it heads into.
     */
    private static double margin(ServerChunkCache chunks, List<MockPlayer> mocks, int players) {
        double worst = Double.MAX_VALUE;
        for (int i = 0; i < players; i++) {
            double x = mocks.get(i).player().getX();
            int chunkX = mocks.get(i).player().chunkPosition().x();
            int chunkZ = mocks.get(i).player().chunkPosition().z();
            int ahead = 0;
            while (ahead <= VIEW
                    && chunks.getChunkNow(chunkX + ahead, chunkZ - 1) != null
                    && chunks.getChunkNow(chunkX + ahead, chunkZ) != null
                    && chunks.getChunkNow(chunkX + ahead, chunkZ + 1) != null) {
                ahead++;
            }
            worst = Math.min(worst, (chunkX + ahead) * 16 - x);
        }
        return worst;
    }

    private static double seconds(long since) {
        return (System.nanoTime() - since) / 1e9;
    }

    private static long cpuNanos() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean())
                .getProcessCpuTime();
    }
}
