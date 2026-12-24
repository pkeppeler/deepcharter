package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "objective-line" for #2202: from sign-on to the first drill with the line on screen, on foot and
 * seated, in the dark town and the lit one, and the handbook that holds only what has been done.
 */
public class ObjectiveLineScenario extends EvidenceScenario {
    private static final float WEST = 90f;
    private static final float NORTH = 180f;
    private static final int SETTLE_TICKS = 40;
    private static final int FRAME_EVERY = 4;
    private static final int DRILL_TICKS = 120;
    /** A short lift: long enough to be flying, low enough to land unhurt. */
    private static final int HOP_TICKS = 10;

    @Override
    protected String name() {
        return "objective-line";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ObjectiveLineStage stage = new ObjectiveLineStage(
                    context, singleplayer, () -> frame(context), name -> screenshot(context, name));
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));
            watch(context, SETTLE_TICKS);
            screenshot(context, "00-walk-keys");
            BlockPos office = anchor(singleplayer, ColonyAnchor.CONTINUITY_OFFICE);
            still(context, singleplayer, Vec3.atBottomCenterOf(office.west(5)), WEST, "01-dark-sign-on");

            stage.found();
            watch(context, SETTLE_TICKS * 2);
            still(context, singleplayer, Vec3.atBottomCenterOf(office.west(5)), NORTH, "02-dark-take-a-fuse");
            BlockPos terminal = anchor(singleplayer, ColonyAnchor.CONTRACT_TERMINAL);
            seat(context, singleplayer, Vec3.atBottomCenterOf(terminal.south(4)), "03-dark-seated");
            stand(singleplayer);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(new ItemStack(TownFuse.ITEM)));
            BlockPos breaker = singleplayer
                    .getServer()
                    .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
            still(context, singleplayer, Vec3.atBottomCenterOf(breaker.east(7)), WEST, "04-dark-fuse-in-hand");
            // A building's fuse too: in the dark its breaker does nothing, so the line stays with the town's power.
            BlockPos shut = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            TownLights.breaker(server, Building.BRICKWORKS).orElseThrow());
            brickworksFuse(singleplayer, true);
            still(context, singleplayer, Vec3.atBottomCenterOf(shut.south(4)), NORTH, "04b-dark-brickworks-fuse");
            singleplayer.getServer().runOnServer(server -> {
                if (!Terminals.powerOn(server.getPlayerList().getPlayers().getFirst())) {
                    throw new AssertionError("the power should go on");
                }
            });
            context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks)
                    + SETTLE_TICKS); // tick-wait: the light runs out from the breaker over a fixed time
            still(context, singleplayer, Vec3.atBottomCenterOf(shut.south(4)), NORTH, "04c-lit-brickworks-fuse");
            brickworksFuse(singleplayer, false);
            still(context, singleplayer, Vec3.atBottomCenterOf(terminal.south(2)), WEST, "05-lit-climb-in");

            BlockPos yard = singleplayer.getServer().computeOnServer(server -> {
                return ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .above();
            });
            BlockPos hangar = anchor(singleplayer, ColonyAnchor.HANGAR);
            still(context, singleplayer, Vec3.atBottomCenterOf(hangar.east(12)), WEST, "06-lit-at-the-hangar");
            seat(context, singleplayer, Vec3.atBottomCenterOf(yard), "07-lit-seated");
            context.getInput().holdKey(options -> options.keyJump);
            watch(context, HOP_TICKS);
            context.getInput().releaseKey(options -> options.keyJump);
            watch(context, SETTLE_TICKS);
            screenshot(context, "08-drill-line");
            context.getInput().holdKey(options -> options.keySprint);
            watch(context, DRILL_TICKS);
            context.getInput().releaseKey(options -> options.keySprint);
            screenshot(context, "09-first-drill");

            open(context, page -> page instanceof HandbookPage.ChapterText);
            screenshot(context, "10-first-page");
        }
    }

    private static BlockPos anchor(TestSingleplayerContext singleplayer, ColonyAnchor anchor) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> Colony.anchor(server, anchor).orElseThrow());
    }

    private void watch(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            context.waitTicks(1); // tick-wait: a frame each few ticks of what happens
            if (tick % FRAME_EVERY == 0) {
                frame(context);
            }
        }
    }

    /** Puts the Brickworks fuse in the pack, or takes it out again. */
    private static void brickworksFuse(TestSingleplayerContext singleplayer, boolean carried) {
        singleplayer.getServer().runOnServer(server -> {
            var pack = server.getPlayerList().getPlayers().getFirst().getInventory();
            if (carried) {
                pack.add(new ItemStack(Building.BRICKWORKS.fuse()));
            } else {
                for (int slot = 0; slot < pack.getContainerSize(); slot++) {
                    if (pack.getItem(slot).is(Building.BRICKWORKS.fuse())) {
                        pack.setItem(slot, ItemStack.EMPTY);
                    }
                }
            }
        });
    }

    private void still(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, float yaw, String name) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), feet.x, feet.y, feet.z, Set.of(), yaw, 0f, true));
        watch(context, SETTLE_TICKS);
        // A message queued behind another would cover the view the still is of.
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        watch(context, SETTLE_TICKS);
        screenshot(context, name);
    }

    /** A Mole at {@code feet}, with the player in it. */
    private void seat(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, String name) {
        still(context, singleplayer, feet, NORTH, name + "-on-foot");
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = PodRegistry.POD.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (pod == null) {
                throw new AssertionError("no pod");
            }
            pod.setPos(feet);
            server.overworld().addFreshEntity(pod);
            player.startRiding(pod);
        });
        watch(context, SETTLE_TICKS * 2);
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        // Behind her, so the still shows she is under way and what is round her.
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        watch(context, SETTLE_TICKS);
        screenshot(context, name);
    }

    private static void stand(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            var pod = player.getVehicle();
            player.stopRiding();
            if (pod != null) {
                pod.discard();
            }
        });
    }

    private static void open(ClientGameTestContext context, Predicate<HandbookPage> wanted) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.setScreen(() -> new HandbookScreen(
                ShippedHandbook.pages(Minecraft.getInstance()),
                ClientReadMarks::isRead,
                id -> {},
                List.of(),
                new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        context.runOnClient(client -> {
            HandbookScreen screen = ClientSession.screen(client, HandbookScreen.class);
            List<HandbookPage> pages = ShippedHandbook.pages(client);
            screen.goTo(pages.indexOf(pages.stream().filter(wanted).findFirst().orElseThrow()));
        });
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + SETTLE_TICKS); // tick-wait: the page flip
    }
}
