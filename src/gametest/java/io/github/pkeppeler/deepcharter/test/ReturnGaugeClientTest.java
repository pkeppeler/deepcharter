package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.ReturnChime;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for the return gauge's mark (#1275), read from the pixels of the Ribbon at GUI scale 2: with no gauge
 * the fuel bar has no mark; with a tier 1 gauge fitted, a line in the return colour crosses the fuel bar where the
 * synced mark puts it, a pixel past the bar's edge; with a tier 2 gauge and a tank just inside the chime's headroom,
 * the chime is heard and the mark flashes in the warning colour; with a load the rotor cannot climb with, the line
 * moves to the bar's far end in the warning colour. The mark adds no text to the HUD: the one-time line is a chat line,
 * and the handbook, the terminal and the spec sheet say what the mark means.
 */
public class ReturnGaugeClientTest implements FabricClientGameTest {
    private static final int GUI_SCALE = 2;
    /** Far from the colony at the origin, so its pad's chunks are not in the way. */
    private static final int X = 2000;

    private static final int Z = 2000;
    /** How far under the colony's ground the pod stands: a climb of 81 blocks home, a mark of a few percent. */
    private static final int BELOW_PAD = 80;
    /** Shots taken while the mark flashes, three ticks apart: more than a whole flash's lit and unlit halves. */
    private static final int FLASH_SHOTS = 6;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every cockpit test waits
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            int feet = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.placed(server)
                                    .orElseThrow(() -> new AssertionError("the colony was not built"))
                                    .groundY()
                            - BELOW_PAD);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel overworld = server.overworld();
                RoomCarver.carve(overworld, X - 4, X + 4, feet - 2, feet - 1, Z - 4, Z + 4, Blocks.STONE);
                RoomCarver.carve(overworld, X - 4, X + 4, feet, feet + 6, Z - 4, Z + 4, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), TestLayers.SURFACE, X, Z, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(server.overworld(), X + 0.5, feet, Z + 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
                pod.setPos(X + 0.5, feet, Z + 0.5);
                server.overworld().addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);

            BufferedImage bare = shot(context, "return-gauge-none");
            expectNoMark(context, bare);

            singleplayer.getServer().runOnServer(ReturnGaugeClientTest::fitTheGauge);
            ClientWait.until(
                    context,
                    "the client's return mark",
                    client -> seatedMark(client)
                            .filter(mark -> mark.climbs() && mark.percent() > 0f)
                            .isPresent(),
                    client -> "mark " + seatedMark(client));
            ReturnGauge.Mark mark =
                    context.computeOnClient(client -> seatedMark(client).orElseThrow());
            expectMark(context, shot(context, "return-gauge-tier-1"), mark, false);

            theChimeSoundsAndTheMarkFlashes(context, singleplayer);

            // Five einsteinium weigh the whole engine: no fuel is enough, so the mark sits at the bar's end in red.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod =
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
                for (int i = 0; i < 5; i++) {
                    pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.EINSTEINIUM));
                }
            });
            ClientWait.until(
                    context,
                    "the client's mark for a pod that cannot climb",
                    client -> seatedMark(client).filter(m -> !m.climbs()).isPresent(),
                    client -> "mark " + seatedMark(client));
            ReturnGauge.Mark stuck =
                    context.computeOnClient(client -> seatedMark(client).orElseThrow());
            expectMark(context, shot(context, "return-gauge-cannot-climb"), stuck, true);
        }
    }

    /**
     * Tier 2: with the tank set just inside the chime's headroom over the mark, the chime is heard and the mark
     * flashes in the warning colour.
     */
    private static void theChimeSoundsAndTheMarkFlashes(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            CharterId charter = PodComponents.registration(pod).orElseThrow().owner();
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.RETURN_GAUGE, 2, charter));
        });
        ClientWait.until(
                context,
                "the client's tier 2 mark",
                client -> seatedMark(client).filter(ReturnGauge.Mark::chimes).isPresent(),
                client -> "mark " + seatedMark(client));
        try (HeardSounds heard = HeardSounds.listen(
                context,
                sound -> sound.getIdentifier()
                        .equals(DeepSound.FUEL_RETURN_CHIME.event().location()))) {
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod =
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
                float mark = ReturnGauge.mark(pod).orElseThrow().percent();
                pod.setFuel(mark * (1f + FuelTuning.DEFAULT.returnGauge().chimeHeadroom() * 0.8f));
            });
            ClientWait.until(
                    context,
                    "the return chime heard and the mark lit for it",
                    () -> !heard.started().isEmpty() && context.computeOnClient(client -> ReturnChime.flashLit()),
                    () -> "heard " + heard.started() + ", flash lit "
                            + context.computeOnClient(client -> ReturnChime.flashLit()));
        }
        ReturnGauge.Mark mark =
                context.computeOnClient(client -> seatedMark(client).orElseThrow());
        CockpitLook look = context.computeOnClient(client -> CockpitLook.current());
        int low = look.lowColor() & 0xFFFFFF;
        // The flash alternates every few ticks: one of a few shots in a row lands on a lit half.
        for (int shot = 0; ; shot++) {
            BufferedImage image = shot(context, "return-gauge-chime-" + shot);
            int guiWidth = image.getWidth() / GUI_SCALE;
            int guiHeight = image.getHeight() / GUI_SCALE;
            CockpitLook.Gauge fuel = look.ribbon().fuel();
            int x = CockpitHud.returnMarkAt(fuel, mark, guiWidth, guiHeight).orElseThrow();
            if (rgb(image, x, fuel.area().top(guiHeight) - 1) == low) {
                return;
            }
            if (shot >= FLASH_SHOTS) {
                throw new AssertionError("the mark never showed the warning colour while it flashed");
            }
        }
    }

    private static void fitTheGauge(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
        Charters.found(server, player.getUUID(), "Return Gauge Test").ifPresent(refusal -> {
            throw new AssertionError("founding the charter was refused: " + refusal);
        });
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        PodComponents.register(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.RETURN_GAUGE, 1, charter));
    }

    private static Optional<ReturnGauge.Mark> seatedMark(net.minecraft.client.Minecraft client) {
        return ClientSession.player(client).getVehicle() instanceof PodEntity pod
                ? ReturnGauge.mark(pod)
                : Optional.empty();
    }

    /** No pixel of the row over the fuel bar is in the return colour: the mark is drawn a pixel past the bar. */
    private static void expectNoMark(ClientGameTestContext context, BufferedImage shot) {
        CockpitLook look = context.computeOnClient(client -> CockpitLook.current());
        CockpitLook.Gauge fuel = look.ribbon().fuel();
        int guiWidth = shot.getWidth() / GUI_SCALE;
        int guiHeight = shot.getHeight() / GUI_SCALE;
        int left = fuel.area().left(guiWidth);
        int above = fuel.area().top(guiHeight) - 1;
        for (int x = left - 1; x <= left + fuel.area().width(); x++) {
            if (rgb(shot, x, above) == (look.returnColor() & 0xFFFFFF)) {
                throw new AssertionError("With no return gauge the fuel bar has a mark at x " + x);
            }
        }
    }

    /**
     * The mark's line is where {@link CockpitHud#returnMarkAt} puts it for {@code mark}, in the return colour, or the
     * warning colour when no tank pays the climb, over the bar's row and the row a pixel above it.
     */
    private static void expectMark(
            ClientGameTestContext context, BufferedImage shot, ReturnGauge.Mark mark, boolean beyond) {
        CockpitLook look = context.computeOnClient(client -> CockpitLook.current());
        CockpitLook.Gauge fuel = look.ribbon().fuel();
        int guiWidth = shot.getWidth() / GUI_SCALE;
        int guiHeight = shot.getHeight() / GUI_SCALE;
        if (fuel.kind() != CockpitLook.Kind.ACROSS) {
            throw new AssertionError("the default Ribbon's fuel bar fills across, it fills " + fuel.kind());
        }
        if (CockpitHud.beyondTheTank(mark) != beyond) {
            throw new AssertionError("the mark " + mark + " should be beyond the tank: " + beyond);
        }
        OptionalInt at = CockpitHud.returnMarkAt(fuel, mark, guiWidth, guiHeight);
        if (at.isEmpty()) {
            throw new AssertionError("the mark " + mark + " has no place on the fuel bar");
        }
        int left = fuel.area().left(guiWidth);
        int expectedX = beyond
                ? left + fuel.area().width() - 1
                : left + (int) Math.round(mark.percent() / 100.0 * fuel.area().width()) - 1;
        if (at.getAsInt() != expectedX) {
            throw new AssertionError(
                    "the mark " + mark + " sits at x " + at.getAsInt() + ", expected " + expectedX + " on the bar");
        }
        int want = (beyond ? look.lowColor() : look.returnColor()) & 0xFFFFFF;
        int top = fuel.area().top(guiHeight);
        for (int y : new int[] {top - 1, top + fuel.area().height() / 2}) {
            int got = rgb(shot, at.getAsInt(), y);
            if (got != want) {
                throw new AssertionError("the mark " + mark + " at " + at.getAsInt() + ", " + y + " is "
                        + Integer.toHexString(got) + ", expected " + Integer.toHexString(want));
            }
        }
    }

    private static BufferedImage shot(ClientGameTestContext context, String name) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(3); // tick-wait: the frame after the synced mark draws it
        Path file = context.takeScreenshot(name);
        try {
            return ImageIO.read(file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int rgb(BufferedImage shot, int guiX, int guiY) {
        return shot.getRGB(guiX * GUI_SCALE, guiY * GUI_SCALE) & 0xFFFFFF;
    }
}
