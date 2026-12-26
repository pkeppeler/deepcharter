package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A pilot in a pod with every map part, a tunnel of their own and one of a mate's, for the client tests of the 3D view
 * (#2292).
 *
 * @param ground where the pod stands
 * @param own the middle of the player's tunnel
 * @param crews the middle of the mate's, where the mate stands
 */
public record XrayMapScene(BlockPos ground, BlockPos own, BlockPos crews, MockPlayer mate) {

    /** Sets the scene but for the x-ray part. */
    // seats-pod: on the platform, with nothing carved before
    public static XrayMapScene set(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, boolean crewMap) {
        BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
        WreckMarkerScene.seat(context, singleplayer);
        BlockPos own = ground.offset(-20, -20, 0);
        BlockPos crews = ground.offset(20, -20, 0);
        MockPlayer mate = CrewMapScene.mate(context, singleplayer, "Riggs", crews);
        CrewMapScene.dug(singleplayer, mate, List.<BlockPos[]>of(tunnel(crews)));
        dig(singleplayer, tunnel(own));
        CrewMapScene.fit(singleplayer, crewMap);
        CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, crewMap, false));
        return new XrayMapScene(ground, own, crews, mate);
    }

    /** Puts the box between two corners in the player's map as space they have been in. */
    public static void dig(TestSingleplayerContext singleplayer, BlockPos... box) {
        singleplayer
                .getServer()
                .runOnServer(server ->
                        ExploredProbe.dug(WreckMarkerScene.player(server), BlockPos.betweenClosed(box[0], box[1])));
    }

    /** Puts the box between two corners in the player's map as {@code reading}. */
    public static void see(TestSingleplayerContext singleplayer, BlockPos from, BlockPos to, Reading reading) {
        singleplayer
                .getServer()
                .runOnServer(server -> ExploredProbe.shown(
                        WreckMarkerScene.player(server), BlockPos.betweenClosed(from, to), reading));
    }

    public static void fitXray(ClientGameTestContext context, TestSingleplayerContext singleplayer, boolean crewMap) {
        WaypointScene.fit(singleplayer, ComponentTrack.MAP_XRAY);
        CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, crewMap, true));
    }

    /** Asks for 3D with its key, and waits until all of the mine is drawn. */
    public static void show(ClientGameTestContext context, ExploredViewScreen map) {
        RealInput.key(context, InputConstants.KEY_X, 0);
        drawn(context, map);
    }

    public static void drawn(ClientGameTestContext context, ExploredViewScreen map) {
        ClientWait.until(
                context,
                "the mine in 3D",
                client -> ExploredXrayProbe.triangles(map) > 0 && !ExploredXrayProbe.isBuilding(map));
        context.waitTicks(3);
    }

    /** Turns the wheel {@code steps} notches over the middle of the map, nearer if over 0. Client thread. */
    public static void wheel(ExploredViewScreen map, int steps) {
        int[] middle = map.middle();
        for (int i = 0; i < Math.abs(steps); i++) {
            map.mouseScrolled(middle[0], middle[1], 0, Integer.signum(steps));
        }
    }

    /** The depths that a new frame writes in the large view, with where. Client thread. */
    public static Map<ScreenRectangle, String> depths(ExploredViewScreen map) {
        DrawnText.frame(map, -1, -1);
        return map.placed().entrySet().stream()
                .filter(label -> label.getValue().text().matches("-?[0-9,]+ M"))
                .collect(Collectors.toMap(
                        Map.Entry::getKey, label -> label.getValue().text()));
    }

    public static BlockPos[] tunnel(BlockPos middle) {
        return new BlockPos[] {middle.offset(-12, -1, -1), middle.offset(12, 1, 1)};
    }

    public static ExploredViewScreen current(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
    }

    public static ExploredViewScreen openMap(ClientGameTestContext context, BlockPos middle) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen map = current(context);
        ClientWait.until(context, "the map whole", client -> !map.loading());
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(middle);
        });
        context.waitTicks(3);
        return map;
    }

    public static void closeMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** All that the map says with the cursor where it is, the labels of its buttons too. */
    public static String text(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> Stream.concat(
                        DrawnText.atCursor(map).stream().map(DrawnText.Drawn::text),
                        ClientChecks.visibleWidgets(map).stream()
                                .map(widget -> widget.getMessage().getString()))
                .collect(Collectors.joining(" | ")));
    }

    public static String hover(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        return context.computeOnClient(
                client -> hoverNow(map, pos).map(Component::getString).orElse("nothing"));
    }

    /** What the map says of {@code pos} with the pointer on it. Client thread. */
    public static Optional<Component> hoverNow(ExploredViewScreen map, BlockPos pos) {
        ScreenRectangle at = map.onScreen(pos);
        return map.hover(at.left() + 0.5, at.top() + 0.5);
    }
}
