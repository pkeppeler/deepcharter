package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest.HudShot;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #74: the scanner HUD is hidden with no scanner and shown with one, and a tier 2 panel
 * reaches ore and rock that a tier 1 panel does not. For #300 a tier 2 panel also marks lava in its own colour, where tier 1 draws lava
 * and water as open space.
 */
public class ScannerTiersClientTest implements FabricClientGameTest {
    private static final ScannerTuning TUNING = ScannerTuning.DEFAULT;
    private static final int RGB = 0xFFFFFF;
    /** Beyond tier 1's 6 blocks each side, inside tier 2's 24 (#1507). */
    public static final int FAR_AHEAD = 14;

    public static final int FAR_BEHIND = -14;

    /**
     * Stone beyond tier 1's reach on the right, the one the far gold is compared with: the depth ruler's labels lie
     * over the left of the map (#1272), and on the row of a label they cover {@link #FAR_BEHIND}.
     */
    private static final int FAR_STONE_AHEAD = FAR_AHEAD + 2;

    private static final ScanArea TIER_TWO = TUNING.area(2);
    /** Lava ahead and water behind, on a row of their own, so that water spreading in the wait cannot reach the lava. */
    private static final int FLUID_UP = -2;

    private static final int LAVA_AHEAD = 2;
    /** Inside tier 1's 6 each way (#1507), clear of the ruler on the map's left edge, walled off from the lava. */
    private static final int WATER_AHEAD = -4;
    /** Lava one block beside the plane, with air in the plane at that cell: the thermal tier draws it as near lava. */
    private static final int NEAR_AHEAD = 4;

    /**
     * Puts gold {@link #FAR_AHEAD} ahead of the ridden pod, and stone {@link #FAR_BEHIND} behind it and
     * {@link #FAR_STONE_AHEAD} ahead, on the gold row.
     */
    public static void placeFarCells(ClientGameTestContext context, TestServerContext server) {
        ScannerHudTest.placeBesidePod(server, FAR_AHEAD, ScannerHudTest.GOLD_UP, Blocks.GOLD_ORE);
        ScannerHudTest.placeBesidePod(server, FAR_BEHIND, ScannerHudTest.GOLD_UP, Blocks.STONE);
        ScannerHudTest.placeBesidePod(server, FAR_STONE_AHEAD, ScannerHudTest.GOLD_UP, Blocks.STONE);
        context.waitTicks(2 * TUNING.rescanTicks() + 2);
    }

    /** Puts a lava source {@link #LAVA_AHEAD} ahead of the ridden pod and a water source {@link #WATER_AHEAD} ahead of it, on the fluid row. */
    public static void placeFluids(ClientGameTestContext context, TestServerContext server) {
        ScannerHudTest.placeBesidePod(server, LAVA_AHEAD, FLUID_UP, Blocks.LAVA);
        ScannerHudTest.placeBesidePod(server, WATER_AHEAD, FLUID_UP, Blocks.WATER);
        ScannerHudTest.placeBesidePod(server, WATER_AHEAD + 1, FLUID_UP, Blocks.STONE);
        ScannerHudTest.placeBesidePod(server, NEAR_AHEAD, FLUID_UP, Blocks.AIR);
        server.runOnServer(minecraftServer -> {
            PodEntity pod = TestEntities.vehicle(
                    minecraftServer.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            BlockPos beside = pod.blockPosition()
                    .relative(pod.getDirection(), NEAR_AHEAD)
                    .above(FLUID_UP)
                    .relative(pod.getDirection().getClockWise());
            pod.level().setBlock(beside, Blocks.LAVA.defaultBlockState(), 3);
        });
        BlockPos lava = server.computeOnServer(minecraftServer -> {
            PodEntity pod = TestEntities.vehicle(
                    minecraftServer.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            return pod.blockPosition().relative(pod.getDirection(), LAVA_AHEAD).above(FLUID_UP);
        });
        ClientWait.until(
                context,
                "the lava source",
                client -> ClientLight.clientLevel(client).getBlockState(lava).is(Blocks.LAVA),
                client -> String.valueOf(ClientLight.clientLevel(client).getBlockState(lava)));
        context.waitTicks(2 * TUNING.rescanTicks() + 2);
    }

    private static void expectOpen(String label, HudShot shot, int ahead, int up) {
        require(shot.isOpenSpace(ahead, up), label + ": the cell should read as open space");
    }

    private static void expectDrawn(String label, HudShot shot, int ahead, int up) {
        require(!shot.isOpenSpace(ahead, up), label + ": the cell should draw a texture, not open space");
    }

    /** The cells are textures, so the pod marker is the one flat colour: its middle pixel. */
    private static void expectPod(String label, HudShot shot) {
        int actual = shot.pixel(0, 0);
        require(
                actual == (ScannerLook.current().podColor() & RGB),
                "%s: the pixel should be %06X, was %06X"
                        .formatted(label, ScannerLook.current().podColor() & RGB, actual));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set midnight");
            context.waitTicks(20);

            // No scanner: no HUD, whatever is around the pod.
            ScannerHudTest.rideWithGoldAhead(context, server, 0);
            HudShot none = HudShot.take(context, "scanner-tiers-none", ScannerHudTest.TIER_ONE);
            require(
                    none.pixel(0, 0) != (ScannerLook.current().podColor() & RGB),
                    "no scanner: the pod marker must not be drawn");
            require(
                    !none.isOpenSpace(ScannerHudTest.GOLD_AHEAD - 1, ScannerHudTest.GOLD_UP),
                    "no scanner: the panel must not be drawn");
            ScannerHudTest.leavePod(context, server);

            // Tier 1 draws M1's panel: the near gold is there, the far cells are outside it.
            ScannerHudTest.rideWithGoldAhead(context, server, 1);
            placeFarCells(context, server);
            HudShot one = HudShot.take(context, "scanner-tiers-1", ScannerHudTest.TIER_ONE);
            expectPod("tier 1: the pod marker", one);
            expectDrawn("tier 1: the near gold", one, ScannerHudTest.GOLD_AHEAD, ScannerHudTest.GOLD_UP);
            // The far gold is beyond the panel's columns, so the near gold is the brightest cell on the row, by itself.
            double nearGold = one.brightness(ScannerHudTest.GOLD_AHEAD, ScannerHudTest.GOLD_UP);
            int brightCells = 0;
            for (int ahead = -ScannerHudTest.TIER_ONE.halfWidth();
                    ahead <= ScannerHudTest.TIER_ONE.halfWidth();
                    ahead++) {
                if (one.brightness(ahead, ScannerHudTest.GOLD_UP) >= nearGold - 1) {
                    brightCells++;
                }
            }
            require(
                    brightCells == 1,
                    "tier 1: the gold row should show the near gold as its one brightest cell, %d cells are that bright"
                            .formatted(brightCells));
            // Tier 1 draws lava and water as open space, the colour of air.
            placeFluids(context, server);
            HudShot oneFluids = HudShot.take(context, "scanner-tiers-1-fluids", ScannerHudTest.TIER_ONE);
            expectOpen("tier 1: the lava", oneFluids, LAVA_AHEAD, FLUID_UP);
            expectOpen("tier 1: the water", oneFluids, WATER_AHEAD, FLUID_UP);
            expectOpen("tier 1: the lava beside the plane", oneFluids, NEAR_AHEAD, FLUID_UP);
            ScannerHudTest.leavePod(context, server);

            // Tier 2 draws a wider panel with the far cells in it.
            ScannerHudTest.rideWithGoldAhead(context, server, 2);
            placeFarCells(context, server);
            HudShot two = HudShot.take(context, "scanner-tiers-2", TIER_TWO);
            expectPod("tier 2: the pod marker", two);
            expectDrawn("tier 2: the near gold", two, ScannerHudTest.GOLD_AHEAD, ScannerHudTest.GOLD_UP);
            expectDrawn("tier 2: the far gold", two, FAR_AHEAD, ScannerHudTest.GOLD_UP);
            expectDrawn("tier 2: the far stone", two, FAR_BEHIND, ScannerHudTest.GOLD_UP);
            require(
                    two.brightness(FAR_AHEAD, ScannerHudTest.GOLD_UP)
                            > two.brightness(FAR_STONE_AHEAD, ScannerHudTest.GOLD_UP),
                    "tier 2: the far gold should be brighter than the far stone");

            // Tier 2 is the thermal tier: lava has its own colour, water is still open space.
            placeFluids(context, server);
            HudShot twoFluids = HudShot.take(context, "scanner-tiers-2-fluids", TIER_TWO);
            expectDrawn("tier 2: the lava in the plane", twoFluids, LAVA_AHEAD, FLUID_UP);
            expectDrawn("tier 2: the lava beside the plane", twoFluids, NEAR_AHEAD, FLUID_UP);
            require(
                    twoFluids.channel(LAVA_AHEAD, FLUID_UP, 16) > twoFluids.channel(LAVA_AHEAD, FLUID_UP, 0),
                    "tier 2: lava in the plane should read orange, red over blue");
            require(
                    twoFluids.brightness(NEAR_AHEAD, FLUID_UP) < twoFluids.brightness(LAVA_AHEAD, FLUID_UP),
                    "tier 2: lava beside the plane should be dimmer than lava in it");
            expectOpen("tier 2: the water", twoFluids, WATER_AHEAD, FLUID_UP);
        }
    }
}
