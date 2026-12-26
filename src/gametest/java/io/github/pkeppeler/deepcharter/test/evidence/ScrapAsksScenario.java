package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScrapScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "scrap-asks" for #2499: the console's button and its hover, the question it asks before it scraps a
 * wrecked Mole and a wrecked Prospector, the screen after a scrap, at the default window and at 320 wide, and what it
 * says when the wreck was restored in between.
 */
public class ScrapAsksScenario extends EvidenceScenario {
    private static final double OFF_SCREEN = -10_000;
    private static final int SMALL_WIDTH = 320;
    private static final int SMALL_HEIGHT = 240;

    @Override
    protected String name() {
        return "scrap-asks";
    }

    @Override
    protected Pacing pacing() {
        return TERMINAL_PACING;
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            BlockPos console = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = player(server);
                if (Charters.found(server, player.getUUID(), "Spare Parts").isPresent()) {
                    throw new AssertionError("founding should succeed");
                }
                markBonusesFired(server, charter(server));
                sampleDone(server);
                Terminals.powerOn(player);
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                return HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
            });
            Vec3 before = Vec3.atBottomCenterOf(console.west(2));
            teleportLooking(singleplayer, before, before.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.until(
                    context,
                    "the player's Mole",
                    () -> singleplayer
                            .getServer()
                            .computeOnServer(server -> Hangar.moleOf(
                                            server, player(server).getUUID())
                                    .isPresent()),
                    () -> "none");
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = Hangar.moleOf(server, player(server).getUUID()).orElseThrow();
                for (ComponentTrack track :
                        new ComponentTrack[] {ComponentTrack.DRILL, ComponentTrack.ENGINE, ComponentTrack.SCANNER}) {
                    PodComponents.install(mole, ComponentItems.mint(server, track, 2, charter(server)));
                }
                mole.damageHull(mole.maxHull());
            });

            clear(context);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen hangar = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            typeOut(context, () -> hangar.typewriter().done());
            context.runOnClient(client -> StepToast.dismissShown());
            bothSizes(context, hangar, "the-console-with-a-wrecked-mole");
            hover(context, "SCRAP WRECK");
            still(context, "the-hover");
            context.runOnClient(client -> hangar.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2); // tick-wait: the resized screen is drawn
            hover(context, "SCRAP WRECK");
            context.waitTicks(2); // tick-wait: the tip is drawn
            still(context, "the-hover-at-320-wide");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.runOnClient(client -> hangar.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            question(context, "mole");
            String mole = singleplayer
                    .getServer()
                    .computeOnServer(server -> serialOf(
                            Hangar.moleOf(server, player(server).getUUID()).orElseThrow()));
            HangarScrapScreen moles =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarScrapScreen.class));
            context.clickScreenButton("SCRAP " + mole);
            awaitButton(context, moles, "CONFIRM: SCRAP " + mole);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "mole-press-confirm");
            context.clickScreenButton("CONFIRM: SCRAP " + mole);
            context.waitTicks(10); // tick-wait: the answer reaches the client
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            bothSizes(context, moles, "after-the-scrap");

            // The wreck goes, and a Prospector with no parts lies where it lay.
            UUID prospector = singleplayer.getServer().computeOnServer(server -> {
                PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
                pod.setPos(Vec3.atBottomCenterOf(console.east(6)));
                PodComponents.register(pod, charter(server));
                server.overworld().addFreshEntity(pod);
                PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.HULL, 3, charter(server)));
                pod.damageHull(pod.maxHull());
                return pod.getUUID();
            });
            context.clickScreenButton("BACK");
            ClientWait.screen(context, HangarScreen.class);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            context.waitTicks(10); // tick-wait: the console's new view reaches the client
            question(context, "prospector");

            // Restored between the question and the answer: nothing is scrapped, and the screen says why.
            String serial = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> serialOf(Hangar.podOf(server, prospector).orElseThrow()));
            HangarScrapScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarScrapScreen.class));
            context.clickScreenButton("SCRAP " + serial);
            awaitButton(context, screen, "CONFIRM: SCRAP " + serial);
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = Hangar.podOf(server, prospector).orElseThrow();
                Wrecks.restore(pod, pod.maxHull());
            });
            context.clickScreenButton("CONFIRM: SCRAP " + serial);
            context.waitTicks(10); // tick-wait: the refusal reaches the client
            clear(context);
            still(context, "restored-in-between-nothing-scrapped");
            context.setScreen(() -> null);
        }
    }

    /** Stills of {@code screen} at the default window and at 320 wide, left at the default window. */
    private void bothSizes(ClientGameTestContext context, Screen screen, String name) {
        still(context, name);
        context.runOnClient(client -> screen.resize(SMALL_WIDTH, SMALL_HEIGHT));
        context.waitTicks(2); // tick-wait: the resized screen is drawn
        still(context, name + "-at-320-wide");
        context.runOnClient(client -> screen.resize(
                client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
    }

    private static void hover(ClientGameTestContext context, String label) {
        Box box = context.computeOnClient(
                client -> Box.of(ClientChecks.button(Objects.requireNonNull(client.gui.screen()), label)));
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
    }

    /** Opens the question from the console's screen and shows it at both sizes. */
    private void question(ClientGameTestContext context, String pod) {
        context.clickScreenButton("SCRAP WRECK");
        ClientWait.screen(context, HangarScrapScreen.class);
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        HangarScrapScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, HangarScrapScreen.class));
        clear(context);
        bothSizes(context, screen, pod + "-the-question");
    }

    private static void awaitButton(ClientGameTestContext context, HangarScrapScreen screen, String label) {
        ClientWait.until(
                context,
                "the button " + label,
                client -> ClientChecks.buttons(screen).stream()
                        .anyMatch(button ->
                                button.active && button.getMessage().getString().equals(label)));
    }

    private static String serialOf(PodEntity pod) {
        return PodComponents.registration(pod).orElseThrow().serial();
    }

    /** Marks the test pack's sample chapter done, so its step, which has no lang line, is not the objective. */
    private static void sampleDone(MinecraftServer server) {
        HandbookProgressData progress = HandbookProgressData.get(server);
        CharterId charter = charter(server);
        HandbookChapters.all(server).stream()
                .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                .flatMap(chapter -> chapter.value().directives().stream())
                .forEach(entry -> progress.complete(charter, entry.id()));
    }

    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static CharterId charter(MinecraftServer server) {
        return Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .id();
    }
}
