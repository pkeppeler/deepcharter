package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.creature.undertow.UndertowScope;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.theme.UndertowLook;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Signs;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.test.support.UndertowScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * What a player sees of the Undertow (#922): the pilot's one line on the gauges and the silt of its water, which shows
 * with the particles on Minimal too, and on the navigator's scope the body that a ping finds.
 */
public class UndertowClientTest implements FabricClientGameTest {
    private static final int LIGHT_RADIUS = 16;
    /** Ticks for a picture of the silt: a streak lives 15 to 30. */
    private static final int SILT_TICKS = 40;

    private static final int MOST_STREAKS_IN_STILL_WATER = 20;
    private static final int LEAST_STREAKS_IN_A_DRAW = 100;
    /** Pixels of its outline that a ping of a body bigger than the scope draws at least. */
    private static final int LEAST_OUTLINE = 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 place = two.server()
                    .computeOnServer(server -> UndertowScene.place(TestLayers.level(server, Undertow.LAYER)));
            two.server().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, Undertow.LAYER);
                ServerPlayer real = real(server, two);
                real.setPermanentlyInvulnerable(true);
                two.mock().player().setPermanentlyInvulnerable(true);
                real.teleportTo(level, place.x, place.y, place.z + 4, Set.of(), 180f, 0f, true);
                two.mock().teleportTo(level, place.add(0, 0, 4), 180f, 0f);
            });
            ClientWait.arrived(context, two.server());
            ClientWait.lightSettled(context, two.server(), Undertow.LAYER, (int) place.x, (int) place.z, LIGHT_RADIUS);
            thePilotReadsOneLineAndTheSilt(context, two, place);
            theNavigatorSeesItsBody(context, two, place);
        }
    }

    private static void thePilotReadsOneLineAndTheSilt(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        two.server().runOnServer(server -> board(server, place, real(server, two)));
        ClientWait.until(
                context,
                "the client at the controls",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
        context.runOnClient(client -> client.options.particles().set(ParticleStatus.MINIMAL));
        int still = streaks(context);
        ClientChecks.require(
                still <= MOST_STREAKS_IN_STILL_WATER,
                "still water should hold no silt, " + still + " particles are up");
        show(two, new Signs(Does.DRIFTS, new Vec3(0.09, 0, 0), 0, 2));
        ClientWait.until(
                context,
                "the draw's line on the gauges",
                client -> lines(client).equals(List.of("drifts")));
        int drifting = streaks(context);
        ClientChecks.require(
                drifting >= LEAST_STREAKS_IN_A_DRAW,
                "the silt should show with the particles on Minimal, " + drifting + " particles are up");
        show(two, new Signs(Does.COILS, Vec3.ZERO, 2, 0));
        ClientWait.until(
                context,
                "the coils' line, and only that",
                client -> lines(client).equals(List.of("crushes")));
        // Behind rock the silt still says where it lies.
        show(two, new Signs(Does.SHELTERED, new Vec3(0.09, 0, 0), 0, 0));
        int sheltered = streaks(context);
        ClientChecks.require(
                sheltered >= LEAST_STREAKS_IN_A_DRAW,
                "the silt should go by a pod behind rock, " + sheltered + " particles are up");
        limpetsHoldStill(context, two);
        show(two, Signs.NONE);
        ClientWait.until(
                context, "no line once it is over", client -> lines(client).isEmpty());
    }

    /** While it is awake the gauges give neither a limpet's count nor a cure: nothing counts. */
    private static void limpetsHoldStill(ClientGameTestContext context, TwoPlayerServer two) {
        two.server().runOnServer(server -> {
            PodEntity pod = TestEntities.vehicle(real(server, two), PodEntity.class);
            PodLimpets.settle(pod, HullSpot.BACK);
            pod.setAttached(UndertowSigns.NEAR, Versioned.of(true));
        });
        ClientWait.until(context, "the limpets' one line", client -> {
            PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
            return UndertowSigns.isNear(pod)
                    && PodStatusHud.limpetLines(pod)
                            .equals(List.of(Component.translatable("hud.deepcharter.pod.limpets_still", 1)));
        });
    }

    private static void theNavigatorSeesItsBody(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        two.server().runOnServer(server -> {
            PodEntity pod = TestEntities.vehicle(real(server, two), PodEntity.class);
            pod.ejectPassengers();
            pod.discard();
            UndertowScene.signOn(server, real(server, two), two.mock().player());
            board(server, place, two.mock().player(), real(server, two));
            Undertow.wake(TestLayers.level(server, Undertow.LAYER), BlockPos.containing(place));
        });
        ClientWait.until(
                context,
                "the sonar scope on the navigator's screen",
                client -> SonarHud.frame(client).isPresent());
        int before = outline(context, "undertow-scope-before");
        ClientChecks.require(before == 0, "no ping has found it, and " + before + " pixels of it are drawn");
        context.getInput().pressKey(SonarKeys.PING);
        ClientWait.until(
                context,
                "the ping's picture of it",
                client -> !UndertowSigns.picture(TestEntities.vehicle(ClientSession.player(client), PodEntity.class))
                        .body()
                        .isEmpty());
        ClientChecks.require(
                context.computeOnClient(client -> {
                    PodEntity pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
                    Vec3 on = UndertowSigns.picture(pod).body().getFirst().at();
                    return UndertowScope.isOnBody(pod, on) && !UndertowScope.isOnBody(pod, on.add(0, 40, 0));
                }),
                "a mark on its body is named for it, and one elsewhere is not");
        int after = outline(context, "undertow-scope-pinged");
        ClientChecks.require(after >= LEAST_OUTLINE, "the ping should draw its outline, " + after + " pixels are");
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    private static void board(MinecraftServer server, Vec3 place, ServerPlayer... riders) {
        for (ServerPlayer rider : riders) {
            rider.setGameMode(GameType.SURVIVAL);
        }
        UndertowScene.pod(
                TestLayers.level(server, Undertow.LAYER),
                PodRegistry.PROSPECTOR,
                place,
                Map.of(ComponentTrack.HULL, 3, ComponentTrack.CONSOLE, 3),
                riders);
    }

    private static void show(TwoPlayerServer two, Signs signs) {
        two.server()
                .runOnServer(server -> TestEntities.vehicle(real(server, two), PodEntity.class)
                        .setAttached(UndertowSigns.SIGNS, Versioned.of(signs)));
    }

    /** The names of the Undertow's lines on the pilot's gauges. */
    private static List<String> lines(Minecraft client) {
        LocalPlayer player = ClientSession.player(client);
        String prefix = "hud.deepcharter.pod.undertow_";
        return PodStatusHud.readout(player, TestEntities.vehicle(player, PodEntity.class)).stream()
                .map(line -> line.text().getContents())
                .filter(TranslatableContents.class::isInstance)
                .map(contents -> ((TranslatableContents) contents).getKey())
                .filter(key -> key.startsWith(prefix))
                .map(key -> key.substring(prefix.length()))
                .toList();
    }

    /** The particles up after {@link #SILT_TICKS} from none. */
    private static int streaks(ClientGameTestContext context) {
        context.runOnClient(client -> client.particleEngine.clearParticles());
        context.waitTicks(SILT_TICKS); // tick-wait: the streaks' own lives
        String groups = context.computeOnClient(client -> client.particleEngine.countParticles());
        return Pattern.compile("\\d+")
                .matcher(groups)
                .results()
                .mapToInt(number -> Integer.parseInt(number.group()))
                .sum();
    }

    /** Pixels inside the scope that are its outline's colour. */
    private static int outline(ClientGameTestContext context, String name) {
        BufferedImage image;
        try {
            image = ImageIO.read(context.takeScreenshot(name).toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        int[] scope = context.computeOnClient(client -> {
            int scale = client.getWindow().getGuiScale();
            int side = SonarLook.current().scopePixels();
            return new int[] {
                SonarLook.current().margin(), (client.getWindow().getGuiScaledHeight() - side) / 2, side, scale
            };
        });
        int wanted = UndertowLook.current().edgeColor();
        int found = 0;
        for (int y = 0; y < scope[2]; y++) {
            for (int x = 0; x < scope[2]; x++) {
                int rgb = image.getRGB(
                        (scope[0] + x) * scope[3] + scope[3] / 2, (scope[1] + y) * scope[3] + scope[3] / 2);
                found += isNear(rgb, wanted) ? 1 : 0;
            }
        }
        return found;
    }

    private static boolean isNear(int rgb, int wanted) {
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs((rgb >> shift & 0xFF) - (wanted >> shift & 0xFF)) > 40) {
                return false;
            }
        }
        return true;
    }
}
