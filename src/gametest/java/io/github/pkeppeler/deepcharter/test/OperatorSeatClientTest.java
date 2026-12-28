package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear.Rect;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest on a real dedicated server (#2164): two mock players take a Badger's pilot's and navigator's seats
 * and the real client boards third, so it is the operator. The operator's panel shows, and the sonar scope does not;
 * every line it draws lies inside its box, and the
 * box stays on the screen and clear of every other part of the HUD, at the default GUI and the game's smallest, and
 * chat stays clear of it as it does of the sonar scope ({@link ChatClearsHudClientTest}).
 */
public class OperatorSeatClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(OperatorSeatClientTest.class);
    private static final String NAVIGATOR = "MockNavigator";
    /**
     * The windows the panel is checked at, each at GUI scale 2: the default (a 427 x 240 GUI) and the game's
     * smallest GUI (320 x 240).
     */
    private static final int[][] WINDOWS = {{854, 480}, {640, 480}};

    private static final int GUI_SCALE = 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            two.server().runOnServer(server -> SonarHudClientTest.buildSite(server.overworld(), two));
            ClientWait.chunksAround(
                    context, SonarHudClientTest.X, SonarHudClientTest.Z, SonarHudClientTest.SITE_RADIUS);
            ClientWait.lightSettled(
                    context,
                    two.server(),
                    TestLayers.SURFACE,
                    SonarHudClientTest.X,
                    SonarHudClientTest.Z,
                    SonarHudClientTest.SITE_RADIUS);
            MockPlayer[] navigator = {null};
            try {
                int podId = two.server().computeOnServer(server -> {
                    navigator[0] = MockPlayers.join(
                            server,
                            NAVIGATOR,
                            server.overworld(),
                            two.mock().player().position());
                    return board(server.overworld(), two, navigator[0]);
                });
                ClientWait.until(
                        context,
                        "the client riding the Badger as its operator, third aboard",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity pod
                                && pod.getId() == podId
                                && pod.getPassengers().size() == 3
                                && PodSeat.isOperator(pod, client.player));
                ClientWait.until(context, "the operator's panel", OperatorHud::shown);
                context.runOnClient(client -> require(
                        SonarHud.frame(client).isEmpty(), "the operator sees no sonar scope: that is the navigator's"));
                context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
                try {
                    for (int[] window : WINDOWS) {
                        context.getInput().resizeWindow(window[0], window[1]);
                        context.waitTicks(2); // tick-wait: the GUI takes the new window size on the next frame
                        context.runOnClient(client -> expectThePanelFits(client, GUI_SCALE));
                    }
                    context.takeScreenshot("operator-seat-panel");
                    List<String> problems = new ArrayList<>();
                    for (int[] window : WINDOWS) {
                        context.getInput().resizeWindow(window[0], window[1]);
                        for (boolean full : new boolean[] {false, true}) {
                            problems.addAll(ChatClearsHudClientTest.check(
                                    context, "operator panel", CameraType.FIRST_PERSON, window, full));
                        }
                    }
                    require(problems.isEmpty(), "chat covers parts of the HUD:\n  " + String.join("\n  ", problems));
                } finally {
                    context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
                }
            } finally {
                two.server().runOnServer(server -> {
                    if (navigator[0] != null) {
                        navigator[0].leave();
                    }
                });
            }
        }
    }

    // seats-pod: adds the Badger and seats the two mocks and the real player, in that order
    private static int board(ServerLevel level, TwoPlayerServer two, MockPlayer navigator) {
        ServerPlayer real = level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player() && player != navigator.player())
                .findFirst()
                .orElseThrow();
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
        pod.setPos(new Vec3(SonarHudClientTest.X, real.getY(), SonarHudClientTest.Z));
        pod.setYRot(0f);
        pod.setFuel(100f);
        level.addFreshEntity(pod);
        require(
                two.mock().player().startRiding(pod) && navigator.player().startRiding(pod) && real.startRiding(pod),
                "all three players should board the Badger");
        return pod.getId();
    }

    private static void expectThePanelFits(Minecraft client, int scale) {
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        OperatorHud.Layout layout = OperatorHud.Layout.of(client.font, SonarLook.current(), height);
        String where = "at GUI scale " + scale + " (" + width + " x " + height + ")";
        Rect rect = layout.box(client.font);
        Box box = new Box(rect.x(), rect.y(), rect.width(), rect.height());
        LOGGER.info(
                "[operator-panel] {}: {} x {}, {}% of the GUI's width and {}% of its area",
                where,
                box.width(),
                box.height(),
                Math.round(100.0 * box.width() / width),
                Math.round(100.0 * box.width() * box.height() / (width * height)));
        require(
                box.x() >= 0 && box.y() >= 0 && box.right() <= width && box.bottom() <= height,
                "the operator's panel " + box + " lies on the screen " + where);
        List<Drawn> drawn = DrawnText.of(graphics -> OperatorHud.extract(graphics, client.getDeltaTracker()));
        require(drawn.size() == 3, "with every seat held the panel draws its title and two lines " + where);
        for (Drawn line : drawn) {
            require(
                    line.box().x() >= box.x()
                            && line.box().y() >= box.y()
                            && line.box().right() <= box.right()
                            && line.box().bottom() <= box.bottom(),
                    "the line '" + line.shortText() + "' " + line.box() + " lies inside the panel " + box + " "
                            + where);
        }
        for (Rect other : HudKeepClear.rects(client, width, height)) {
            if (other.what().equals(rect.what())) {
                continue;
            }
            require(
                    !ClientChecks.overlaps(box, new Box(other.x(), other.y(), other.width(), other.height())),
                    "the operator's panel " + box + " covers the " + other + " " + where);
        }
    }
}
