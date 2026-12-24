package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields.intField;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.Slot;

/**
 * Client GameTest for #2361: on the pod screen no slot, label, gauge or button lies on another, on a Mole, a
 * Prospector, a Badger and a tug with every part they take, at the default window and at the 320 x 240 GUI. The line
 * between the parts and the labels is checked with each thing it says: the intro, a refusal and what loose ore costs.
 *
 * <p>The part slots and rack slots the screen has room for but does not use yet are checked as if they were there, so
 * the room is real; and more part tracks or rack slots than that fail with what to do.
 */
public class PodScreenLayoutClientTest implements FabricClientGameTest {
    /** The default window's GUI and the narrowest. */
    private static final int[] WIDTHS = {427, 320};

    private static final int HEIGHT = 240;
    private static final int SLOT = PodMenu.SLOT_SIZE;
    /** A step that types out the intro in one go. */
    private static final double TYPING_SECONDS = 3600;

    /** Something the screen draws, and where. */
    private record Drawn(String what, Box box) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        thePartsAndTheRackFitTheirRoom();
        List<String> problems = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            for (EntityType<PodEntity> type : FittedPods.TYPES) {
                problems.addAll(problemsOn(context, singleplayer, type));
            }
        }
        require(problems.isEmpty(), problems.size() + " overlap(s) on the pod screen:\n" + String.join("\n", problems));
    }

    private static void thePartsAndTheRackFitTheirRoom() {
        int parts = ComponentTrack.values().length;
        int room = PodMenu.PART_ROWS * PodMenu.PART_COLUMNS;
        require(
                parts <= room,
                "the pod screen has room for " + room + " parts and there are " + parts + ": another row would cover"
                        + " the PACK label. Give PodMenu an eighth column and move the fuel slot, the hopper and the"
                        + " rack right of it, or put the scanner's parts on a page of their own");
        require(
                PodLining.rackSlots() <= PodMenu.RACK_ROOM,
                "the pod screen has room for " + PodMenu.RACK_ROOM + " rack slots and the rack has "
                        + PodLining.rackSlots() + ": give it a second row in PodMenu, left of the strongbox's");
    }

    private static List<String> problemsOn(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, EntityType<PodEntity> type) {
        String pod = FittedPods.nameOf(type);
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().clearContent();
            return FittedPods.beside(server, player, type).getId();
        });
        ClientWait.until(
                context,
                "the " + pod + " on the client",
                client -> ClientSession.player(client).level().getEntity(id) instanceof PodEntity);
        PodScreen onFoot = open(context, singleplayer, id);
        List<String> problems = new ArrayList<>(overlaps(context, onFoot, pod + ", intro", "TERMINAL."));
        context.runOnClient(client -> onFoot.getMenu().refusedByServer(PodMenu.fittedForGood()));
        problems.addAll(overlaps(
                context,
                onFoot,
                pod + ", refusal",
                context.computeOnClient(client -> PodMenu.fittedForGood().getString())));
        close(context);

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().add(OreRegistry.stack(OreType.GOLDIUM));
            require(player.startRiding(pod(player, id), true, false), "the pilot should board the " + pod);
        });
        ClientWait.until(
                context,
                "the pilot in the " + pod + " with ore in the pack",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                        && ClientSession.player(client).getInventory().countItem(OreRegistry.item(OreType.GOLDIUM))
                                == 1);
        problems.addAll(overlaps(
                context,
                open(context, singleplayer, id),
                pod + ", loose ore",
                context.computeOnClient(client -> Component.translatable("screen.deepcharter.pod.loose", "")
                        .getString()
                        .substring(0, "Loose ore".length()))));
        close(context);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity ridden = pod(player, id);
            player.stopRiding();
            ridden.discard();
        });
        ClientWait.until(
                context,
                "the pilot out of the " + pod,
                client -> ClientSession.player(client).getVehicle() == null);
        return problems;
    }

    private static PodEntity pod(ServerPlayer player, int id) {
        if (player.level().getEntity(id) instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("no pod " + id + " on the server");
    }

    private static PodScreen open(ClientGameTestContext context, TestSingleplayerContext singleplayer, int id) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            FittedPods.open(player, pod(player, id));
        });
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(
                context,
                "the pod's numbers on its screen",
                client -> screen.getMenu().tankTenths() > 0
                        && screen.getMenu().partSlot(ComponentTrack.FUEL_TANK).hasItem());
        context.runOnClient(client -> screen.typewriter().advance(TYPING_SECONDS));
        return screen;
    }

    private static void close(ClientGameTestContext context) {
        context.runOnClient(client -> ClientSession.player(client).closeContainer());
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
    }

    /** Each pair of things on {@code screen} that overlap, at each width. {@code says} is on the message line. */
    private static List<String> overlaps(ClientGameTestContext context, PodScreen screen, String state, String says) {
        return context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            for (int width : WIDTHS) {
                screen.resize(width, HEIGHT);
                List<Drawn> all = drawn(screen);
                if (all.stream()
                        .noneMatch(
                                one -> one.what().toUpperCase(Locale.ROOT).contains(says.toUpperCase(Locale.ROOT)))) {
                    found.add(state + " at " + width + ": the screen does not say '" + says + "'");
                }
                for (int i = 0; i < all.size(); i++) {
                    for (Drawn other : all.subList(i + 1, all.size())) {
                        if (ClientChecks.overlaps(all.get(i).box(), other.box())) {
                            found.add(state + " at " + width + ": " + all.get(i) + " overlaps " + other);
                        }
                    }
                }
            }
            screen.resize(WIDTHS[0], HEIGHT);
            return found;
        });
    }

    /** All that has a place of its own on the screen: slots with their frames, text, the gauge and the buttons. */
    private static List<Drawn> drawn(PodScreen screen) {
        PodMenu menu = screen.getMenu();
        int left = intField(screen, "leftPos");
        int top = intField(screen, "topPos");
        List<Drawn> all = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.isActive()) {
                all.add(slotAt("slot " + slot.index, left + slot.x, top + slot.y));
            }
        }
        Slot first = menu.partSlot(ComponentTrack.values()[0]);
        for (int i = ComponentTrack.values().length; i < PodMenu.PART_ROWS * PodMenu.PART_COLUMNS; i++) {
            all.add(slotAt(
                    "the room for part " + (i + 1),
                    left + first.x + i % PodMenu.PART_COLUMNS * SLOT,
                    top + first.y + i / PodMenu.PART_COLUMNS * SLOT));
        }
        Slot rack = menu.rackSlot(0);
        for (int i = PodLining.rackSlots(); i < PodMenu.RACK_ROOM; i++) {
            all.add(slotAt("the room for rack slot " + (i + 1), left + rack.x + i * SLOT, top + rack.y));
        }
        for (DrawnText.Drawn text : DrawnText.of(screen)) {
            // A bare number is a stack's count or a part's tier, drawn on its slot.
            if (!text.text().matches("\\d+")) {
                all.add(new Drawn("the text '" + text.text() + "'", text.box()));
            }
        }
        ScreenRectangle gauge = screen.gaugeBox();
        all.add(new Drawn("the fuel gauge", new Box(gauge.left(), gauge.top(), gauge.width(), gauge.height())));
        for (AbstractWidget widget : ClientChecks.visibleWidgets(screen)) {
            all.add(new Drawn(ClientChecks.describe(widget), Box.of(widget)));
        }
        return all;
    }

    /** A slot with the frame round it. */
    private static Drawn slotAt(String what, int x, int y) {
        return new Drawn(what, new Box(x - 1, y - 1, SLOT, SLOT));
    }
}
