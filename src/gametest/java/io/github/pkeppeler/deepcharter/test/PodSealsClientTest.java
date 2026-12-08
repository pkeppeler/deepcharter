package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the leaking cab's HUD lines (#2163): a seated pilot in a water room, with the hull under the leak
 * share, reads the leak line (cause and fix), the air left and the water-drag line in the readout, and every leak line,
 * with its widest figures, fits the smallest GUI the plain readout is drawn on (GUI scale 4 on this 854 x 480 window,
 * 213 x 120) beside its margin. Once the hull is repaired the leak and air lines go and the drag line stays.
 */
public class PodSealsClientTest implements FabricClientGameTest {
    private static final int FEET_Y = TestLayers.worldY(1, 120);
    /** The smallest GUI scale this window takes, which leaves the plain readout: 213 x 120. */
    private static final int SMALLEST_GUI_SCALE = 4;

    private static final String LEAK_HULL = "hud.deepcharter.pod.leak_hull";
    private static final String WATER_DRAG = "hud.deepcharter.pod.water_drag";
    private static final String AIR_LEFT = "hud.deepcharter.pod.air_left";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(one, -4, 4, FEET_Y - 2, FEET_Y - 1, -4, 4, Blocks.STONE);
                RoomCarver.carve(one, -4, 4, FEET_Y, FEET_Y + 6, -4, 4, Blocks.WATER);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(0.5, FEET_Y, 0.5);
                one.addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
                pod.setHull(pod.maxHull() * PodWaterTuning.DEFAULT.leakHullShare() - 1f);
            });
            ClientWait.until(
                    context,
                    "the readout's leak and water-drag lines",
                    client -> readout(client).containsAll(List.of(LEAK_HULL, AIR_LEFT, WATER_DRAG)),
                    client -> "readout " + readout(client));
            context.runOnClient(client -> client.getWindow().setGuiScale(SMALLEST_GUI_SCALE));
            try {
                ClientWait.until(
                        context,
                        "the plain readout on the smallest GUI",
                        client -> CockpitHud.seated(client).isEmpty());
                context.waitTicks(3); // tick-wait: the frame after the GUI scale change draws the plain readout
                context.takeScreenshot("pod-seals-smallest-gui");
                List<String> over = context.computeOnClient(PodSealsClientTest::overflowing);
                require(over.isEmpty(), "Every leak line fits the 213-wide GUI beside the readout's margin: " + over);
            } finally {
                context.runOnClient(client -> client.getWindow().setGuiScale(2));
            }
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestEntities.vehicle(
                                    server.getPlayerList().getPlayers().getFirst(), PodEntity.class)
                            .setHull(100f));
            ClientWait.until(
                    context,
                    "the leak and air lines gone after a repair, the drag line kept",
                    client -> !readout(client).contains(LEAK_HULL)
                            && !readout(client).contains(AIR_LEFT)
                            && readout(client).contains(WATER_DRAG),
                    client -> "readout " + readout(client));
        }
    }

    /** The lang keys of the seated pilot's readout, empty when not seated. */
    private static List<String> readout(Minecraft client) {
        if (client.player == null || !(client.player.getVehicle() instanceof PodEntity pod)) {
            return List.of();
        }
        return PodStatusHud.readout(ClientSession.player(client), pod).stream()
                .map(line ->
                        line.text().getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .toList();
    }

    /** Each leak line, with its widest figures, that runs past the right edge of this GUI from the readout's margin. */
    private static List<String> overflowing(Minecraft client) {
        int width = client.getWindow().getGuiScaledWidth();
        int margin = HudLook.current().podStatusMargin();
        List<Component> lines = List.of(
                Component.translatable("hud.deepcharter.pod.leak_depth", ComponentTrack.HULL.maxTier()),
                Component.translatable(LEAK_HULL, Math.round(PodWaterTuning.DEFAULT.leakHullShare() * 100)),
                Component.translatable(AIR_LEFT, 30),
                Component.translatable("hud.deepcharter.pod.drowning"),
                Component.translatable(WATER_DRAG, Math.round(PodWaterTuning.DEFAULT.driveShare() * 100)));
        return lines.stream()
                .filter(line -> margin + client.font.width(line) > width)
                .map(line -> line.getString() + " (" + (margin + client.font.width(line) - width) + " px over " + width
                        + ")")
                .toList();
    }
}
