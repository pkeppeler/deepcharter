package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.KeyWords;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectivePayload;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.GameType;

/**
 * Client GameTest for #2202: the objective line reaches a new player in plain words with an arrow that turns and
 * counts, stays clear of the HUD at the narrowest GUI and of the cockpit in a seat, and the dismiss key drops one
 * thing a press: the transmission, the popup, then the line.
 */
public class ObjectiveLineClientTest implements FabricClientGameTest {
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 240;
    private static final int STAND_OFF = 10;
    /** The most pages the book has when first opened. */
    private static final int MOST_PAGES_AT_FIRST = 8;

    /** The default window's GUI is this wide, and as high as the narrow one. */
    private static final int WIDTH = 427;

    private static final float NORTH = 180f;
    private static final float SOUTH = 0f;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the objective line of a new player",
                    client -> ObjectiveHud.shown(client).isPresent());
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.runOnClient(client -> requirePlaced(client, "on foot"));
            walkingKeys(context);
            context.runOnClient(client -> require(
                    ShippedHandbook.pages(client).stream()
                            .noneMatch(page -> page instanceof HandbookPage.Chapter chapter
                                    && !chapter.parts().isEmpty()),
                    "a new player's book holds no text of a chapter"));
            context.runOnClient(client -> {
                var pages = ShippedHandbook.pages(client);
                require(pages.size() <= MOST_PAGES_AT_FIRST, "a new book has few pages, got " + pages.size());
                require(
                        pages.get(4) instanceof HandbookPage.Chapter first && first.number() == 1,
                        "chapter 1 follows the contents, got " + pages.get(4));
            });
            context.runOnClient(client -> {
                String said = KeyWords.worded(
                                client.options,
                                Component.translatable(
                                        "message.deepcharter.terminal.in_reach.how", Component.keybind("key.use")))
                        .getString();
                require(said.contains("right-click opens"), "the seat's tip words the key as the line does: " + said);
            });
            context.runOnClient(client -> {
                Style linked = Style.EMPTY
                        .withClickEvent(new ClickEvent.RunCommand("/help"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("tip")));
                Component line = Component.translatable(
                                "message.deepcharter.terminal.in_reach.how",
                                Component.keybind("key.use").setStyle(linked))
                        .setStyle(linked)
                        .append(Component.literal(" more").setStyle(linked));
                Component reworded = KeyWords.worded(client.options, line);
                TranslatableContents words = (TranslatableContents) reworded.getContents();
                require(reworded.getStyle().equals(linked), "the line keeps its hover and click");
                require(reworded.getSiblings().getFirst().getStyle().equals(linked), "so does what follows it");
                require(
                        ((Component) words.getArgs()[0]).getStyle().equals(linked),
                        "so does the key named in it: " + words.getArgs()[0]);
            });

            BlockPos terminal = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL)
                            .orElseThrow());
            stand(singleplayer, terminal.south(STAND_OFF), NORTH);
            requireWords(context, "↑ " + STAND_OFF + " m", "Sign on: right-click the contract terminal");
            stand(singleplayer, terminal.south(STAND_OFF), SOUTH);
            requireWords(context, "↓ " + STAND_OFF + " m", "Sign on");
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.CREATIVE));
            stand(singleplayer, terminal.above(20), NORTH);
            requireWords(context, "down 20 m", "Sign on");
            stand(singleplayer, terminal.south(STAND_OFF), NORTH);
            theWayToAnotherProspector(context, singleplayer, terminal.south(STAND_OFF));

            try (var _ = QuietTransmissions.shown()) {
                oneThingAPress(context);
            }

            ClientWait.arrived(context, singleplayer.getServer());

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var pod = PodRegistry.POD.create(player.level(), EntitySpawnReason.COMMAND);
                if (pod == null) {
                    throw new AssertionError("no pod");
                }
                pod.setPos(player.getX(), player.getY(), player.getZ());
                player.level().addFreshEntity(pod);
                player.startRiding(pod);
            });
            ClientWait.until(
                    context,
                    "the player to be seated",
                    client -> CockpitHud.seated(client).isPresent());
            context.runOnClient(client -> requirePlaced(client, "seated"));
            besideTheScanner(context, singleplayer);
        }
    }

    /** With no room for one row beside the scanner's panel, a pilot gets the way to the Crawler on two (#713). */
    private static void besideTheScanner(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Component line = Component.translatable(
                "deepcharter.objective.crawler.below", 1_000, Component.translatable("deepcharter.compass.SW"));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            PodFuel.fillTank(pod);
            ScannerPods.fit(server, player, pod, 2);
        });
        context.waitTicks(40); // tick-wait: the server says its own line for the crew just founded
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerPlayNetworking.send(
                    player,
                    new ObjectivePayload(Optional.of(new ObjectiveLine(line, Optional.empty(), Optional.of(1)))));
        });
        requireWords(context, "", "Roz's Crawler: about 1000 m south-west, below");
        ClientWait.until(
                context,
                "the way on two rows beside the scanner",
                client -> ObjectiveHud.place(client, WIDTH, NARROW_HEIGHT)
                        .filter(placed -> placed.rows().size() == 2)
                        .filter(placed -> CockpitHud.covers(client, WIDTH, NARROW_HEIGHT).stream()
                                .noneMatch(placed.box()::overlaps))
                        .isPresent());
    }

    /** The first line names the walking keys as they are bound, and fits with every one of them rebound. */
    private static void walkingKeys(ClientGameTestContext context) {
        requireWords(context, "Walk: WASD.", "Look: mouse");
        context.runOnClient(client -> {
            rebind(client, "key.keyboard.up", "key.keyboard.left", "key.keyboard.down", "key.keyboard.right");
            String words = ObjectiveHud.shown(client).orElseThrow().getString();
            require(words.startsWith("Walk: [Up Arrow][Left Arrow]"), "rebound keys read as bound: " + words);
            requirePlaced(client, "walking keys rebound");
            KeyMapping[] keys = walking(client);
            for (KeyMapping key : keys) {
                key.setKey(key.getDefaultKey());
            }
            KeyMapping.resetMapping();
        });
    }

    /** An eighth of the compass has the arrow and no distance of its own; its longest line is two rows at 320 wide. */
    private static void theWayToAnotherProspector(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at) {
        Component line = Component.translatable(
                "deepcharter.objective.empty_bay",
                1_000,
                Component.translatable("deepcharter.compass.NE"),
                Component.translatable("biome.deepcharter.prospectors_run"));
        String words = "Her bay is empty. Another Prospector lies about 1000 m north-east, in Prospector's Run";
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerPlayNetworking.send(
                    player,
                    new ObjectivePayload(Optional.of(new ObjectiveLine(line, Optional.empty(), Optional.of(1)))));
        });
        // The server says nothing until its own line changes.
        requireWords(context, "↗ Her", words);
        context.runOnClient(client -> {
            requirePlaced(client, "the way to another Prospector");
            int rows = ObjectiveHud.place(client, NARROW_WIDTH, NARROW_HEIGHT)
                    .orElseThrow()
                    .rows()
                    .size();
            require(rows == 2, "it is two rows on a narrow GUI, not " + rows);
        });
        stand(singleplayer, at, SOUTH);
        requireWords(context, "↙ Her", words);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerPlayNetworking.send(player, new ObjectivePayload(ObjectiveLine.of(server, player)));
        });
        stand(singleplayer, at, NORTH);
        requireWords(context, "↑ " + STAND_OFF + " m", "Sign on");
    }

    private static KeyMapping[] walking(Minecraft client) {
        return new KeyMapping[] {
            client.options.keyUp, client.options.keyLeft, client.options.keyDown, client.options.keyRight
        };
    }

    private static void rebind(Minecraft client, String... names) {
        KeyMapping[] keys = walking(client);
        for (int i = 0; i < keys.length; i++) {
            keys[i].setKey(InputConstants.getKey(names[i]));
        }
        KeyMapping.resetMapping();
    }

    private static void stand(TestSingleplayerContext singleplayer, BlockPos at, float yaw) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getAbilities().flying = player.getAbilities().mayfly;
            player.onUpdateAbilities();
            player.teleportTo(server.overworld(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), yaw, 0f, true);
        });
    }

    private static void requireWords(ClientGameTestContext context, String heading, String words) {
        ClientWait.until(
                context,
                "the line to read '" + heading + " " + words + "'",
                client -> ObjectiveHud.shown(client)
                        .map(Component::getString)
                        .filter(text -> text.startsWith(heading) && text.contains(words))
                        .isPresent());
    }

    private static void oneThingAPress(ClientGameTestContext context) {
        StepToast[] popup = new StepToast[1];
        context.runOnClient(client -> {
            popup[0] = StepToast.of(Component.literal("Sign on."));
            client.gui.toastManager().addToast(popup[0]);
            TransmissionOverlay.enqueue(Payloads.transmission(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01"), "Line", "Director", 0));
        });
        ClientWait.until(context, "the transmission", client -> TransmissionOverlay.active());
        press(context);
        ClientWait.until(context, "the first press to drop the transmission", client -> !TransmissionOverlay.active());
        ClientWait.until(
                context, "the popup that waited", client -> popup[0].placement().isPresent());
        context.runOnClient(client -> require(ObjectiveHud.shown(client).isPresent(), "the line is still there"));
        press(context);
        ClientWait.until(
                context,
                "the second press to drop the popup",
                client -> popup[0].placement().isEmpty());
        context.runOnClient(client -> require(ObjectiveHud.shown(client).isPresent(), "the line is still there"));
        press(context);
        ClientWait.until(
                context,
                "the third press to hide the line",
                client -> ObjectiveHud.shown(client).isEmpty());
        press(context);
        ClientWait.until(
                context,
                "the next press to show it again",
                client -> ObjectiveHud.shown(client).isPresent());
    }

    private static void press(ClientGameTestContext context) {
        context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
        context.waitTicks(2); // tick-wait: the key is consumed on the next client tick
    }

    /** The line has a box on the narrowest GUI, inside it and clear of the cockpit. */
    private static void requirePlaced(Minecraft client, String when) {
        ClientSession.player(client);
        ObjectiveHud.Placed placed = ObjectiveHud.place(client, NARROW_WIDTH, NARROW_HEIGHT)
                .orElseThrow(() -> new AssertionError(when + ": the line has no room on a narrow GUI"));
        HudKeepClear.Rect box = placed.box();
        require(box.x() >= 0 && box.right() <= NARROW_WIDTH, when + ": the line is inside the GUI: " + box);
        CockpitHud.covers(client, NARROW_WIDTH, NARROW_HEIGHT)
                .forEach(rect -> require(!rect.overlaps(box), when + ": the line " + box + " covers " + rect));
    }
}
