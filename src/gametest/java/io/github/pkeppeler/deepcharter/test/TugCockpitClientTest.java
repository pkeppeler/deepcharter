package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitReading;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.ui.PixelDigits;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScreenInk;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #1627: a rescue tug's cockpit is a Mole's. The FUEL tab reads the litres over the tug's own,
 * smaller tank, the DEPTH tab the depth over the deepest floor, and every tab holds its title and value at the 320 x
 * 240 GUI, the smallest, and at 427 x 240.
 */
public class TugCockpitClientTest implements FabricClientGameTest {
    /** High in layer 1, far above the signal decay near its floor. */
    private static final int FEET_Y = TestLayers.worldY(1, 150);

    private static final int ROOM_RADIUS = 4;
    /** The tug's fuel in the test: a little over half its tank. */
    private static final float FUEL = 55f;

    private static final int[][] GUIS = {{320, 240}, {427, 240}};

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                RoomCarver.carve(
                        one, -ROOM_RADIUS, ROOM_RADIUS, FEET_Y, FEET_Y + 8, -ROOM_RADIUS, ROOM_RADIUS, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, ROOM_RADIUS);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(one, 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity tug = TestEntities.create(PodRegistry.TUG, one);
                tug.setPos(0.5, FEET_Y, 0.5);
                tug.setFuel(FUEL);
                one.addFreshEntity(tug);
                if (!player.startRiding(tug)) {
                    throw new AssertionError("the player could not board the tug");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated tug pilot", CockpitHud::showsReadout);
            ScreenInk.shot(context, "tug-cockpit");
            List<String> problems = context.computeOnClient(TugCockpitClientTest::problems);
            if (!problems.isEmpty()) {
                throw new AssertionError("The tug's cockpit: " + problems);
            }
        }
    }

    private static List<String> problems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        PodEntity tug = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
        CockpitReading reading = CockpitReading.of(tug, 0);
        String depthTitle = CockpitHud.title(CockpitHud.Meter.DEPTH, tug).getString();
        if (!depthTitle.equals(CockpitHud.Meter.DEPTH.title().getString())) {
            problems.add("the tug's DEPTH tab is titled " + depthTitle + ", not the Mole's DEPTH");
        }
        String depth = CockpitHud.value(CockpitHud.Meter.DEPTH, tug, reading);
        String deepest = "/" + LayerChain.deepestDepth(tug.level()) + "m";
        if (!depth.endsWith(deepest)) {
            problems.add("the tug's DEPTH tab reads " + depth + ", not its depth over the deepest floor " + deepest);
        }
        String fuel = CockpitHud.value(CockpitHud.Meter.FUEL, tug, reading);
        String tank = "/" + Math.round(PodStats.of(tug).tankLitres()) + "L";
        if (!fuel.endsWith(tank)) {
            problems.add("the FUEL tab reads " + fuel + ", not the litres over the tug's tank " + tank);
        }
        CockpitLook look = CockpitLook.current();
        Font font = client.font;
        for (int[] gui : GUIS) {
            for (CockpitHud.Meter gauge : CockpitHud.Meter.values()) {
                CockpitHud.Box box = CockpitHud.titleBox(font, look.ribbon(), look, gauge, gui[0], gui[1]);
                String shown = CockpitHud.title(gauge, tug).getString();
                String number = CockpitHud.value(gauge, tug, reading);
                int text = look.iconWidth() + look.iconGap() + font.width(shown);
                int digits = PixelDigits.width(number, look.digits());
                if (box.left() < 0 || box.left() + box.width() > gui[0] || text > box.width() || digits > box.width()) {
                    problems.add(String.format(
                            Locale.ROOT,
                            "at %d x %d the %s tab %s does not hold its title %s (%d) and value %s (%d)",
                            gui[0],
                            gui[1],
                            gauge,
                            box,
                            shown,
                            text,
                            number,
                            digits));
                }
            }
        }
        return problems;
    }
}
