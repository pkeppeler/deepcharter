package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarWriteOffScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "hangar-own-bay" for #2439. The console's pod switch names a Mole standing far back in the bay and
 * one before its door, and the paint screen shows with a pod and with none. Then the write-off screen for a wreck above
 * ground away from home, one in layer 1, one in layer 2 and a deep one under the longest answer, and the cargo bay
 * part's spec sheet. Each screen at the default window and at 320 by 240.
 */
public class HangarOwnBayScenario extends EvidenceScenario {
    private static final int SMALL_WIDTH = 320;
    private static final int SMALL_HEIGHT = 240;
    /** Blocks east of the hangar's anchor, on the street before the bay's door. */
    private static final int BEFORE_DOOR = 16;
    /** More pods than the charter of this scene has. */
    private static final int MOST_PODS = 6;

    @Override
    protected String name() {
        return "hangar-own-bay";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            paint(context, singleplayer);
            writeOff(context, "above-ground-away", new HangarView.Lies(300, 300, 0, false), List.of());
            // Layer 1's floor is where layer 2 starts.
            int shallow = context.computeOnClient(
                    client -> LayerChain.topDepth(Objects.requireNonNull(client.level), 2) - 40);
            writeOff(context, "in-layer-1", new HangarView.Lies(300, 300, shallow, false), List.of());
            writeOff(context, "in-layer-2", new HangarView.Lies(300, 300, shallow + 80, false), List.of());
            writeOff(
                    context,
                    "deep-long-answer",
                    new HangarView.Lies(-1234, -1234, HangarViews.DEEP, false),
                    List.of(Component.translatable(
                            "screen.deepcharter.hangar.write_off.done_before_bay",
                            "PROSPECTOR-0009",
                            "PROSPECTOR-0010")));
            context.setScreen(() -> new SpecSheetScreen(ComponentItems.item(ComponentTrack.CARGO_BAY)));
            stills(context, "cargo-bay-sheet", SpecSheetScreen.class);
        }
    }

    private void paint(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos console = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setPermanentlyInvulnerable(true);
            Charters.found(server, player.getUUID(), "Pell and Orrin");
            // SHORTCUT: the console is dead until the gate fuse is in.
            TownPowers.switchOn(server);
            BlockPos at = HangarConsole.find(server).orElseThrow(() -> new AssertionError("no hangar console"));
            Vec3 stand = Vec3.atBottomCenterOf(at.west(2));
            player.teleportTo(server.overworld(), stand.x, stand.y, stand.z, Set.of(), 90f, 10f, true);
            return at;
        });
        ClientWait.arrived(context, singleplayer.getServer());
        UUID mole = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            Vec3 place = Hangar.freeSlot(
                            server.overworld(),
                            anchor,
                            Chassis.MOLE,
                            slot -> slot.distanceTo(Vec3.atCenterOf(console)) > 9)
                    .orElseThrow(() -> new AssertionError("no far place in the bay"));
            PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
            pod.setPos(place);
            server.overworld().addFreshEntity(pod);
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id());
            return pod.getUUID();
        });
        ClientWait.until(
                context,
                "the Mole in the client's world",
                client -> client.level != null && client.level.getEntity(mole) != null);
        openConsole(context, console);
        showOnSwitch(context, singleplayer, mole);
        stills(context, "console-mole-in-the-bay", HangarScreen.class);
        openConsole(context, console);
        context.clickScreenButton("PAINT POD");
        ClientWait.screen(context, HangarPaintScreen.class);
        stills(context, "paint-mole-in-the-bay", HangarPaintScreen.class);
        // A second Mole before the bay's door, 11 blocks from the console: the switch steps to it.
        UUID atDoor = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
            pod.setPos(Vec3.atBottomCenterOf(anchor.east(BEFORE_DOOR)));
            server.overworld().addFreshEntity(pod);
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id());
            return pod.getUUID();
        });
        ClientWait.until(
                context,
                "the Mole before the door in the client's world",
                client -> client.level != null && client.level.getEntity(atDoor) != null);
        openConsole(context, console);
        showOnSwitch(context, singleplayer, atDoor);
        stills(context, "console-mole-before-the-door", HangarScreen.class);
        // With none of the charter's pods left the paint screen says where to park one.
        singleplayer
                .getServer()
                .runOnServer(server -> server.overworld()
                        .getEntities(PodRegistry.POD, pod -> true)
                        .forEach(PodEntity::discard));
        openConsole(context, console);
        context.clickScreenButton("PAINT POD");
        ClientWait.screen(context, HangarPaintScreen.class);
        stills(context, "paint-no-pod", HangarPaintScreen.class);
    }

    /** Presses the console's pod switch until it names {@code pod}: the charter has Moles of its own besides. */
    private static void showOnSwitch(ClientGameTestContext context, TestSingleplayerContext singleplayer, UUID pod) {
        String serial = singleplayer
                .getServer()
                .computeOnServer(server -> PodComponents.registration(
                                TestEntities.require(server.overworld(), pod, PodEntity.class))
                        .orElseThrow()
                        .serial()
                        .toUpperCase(Locale.ROOT));
        for (int presses = 0; presses < MOST_PODS; presses++) {
            String label = switchLabel(context);
            if (label.startsWith(serial)) {
                return;
            }
            context.clickScreenButton(label);
            ClientWait.until(
                    context,
                    "the switch past " + label,
                    client -> !switchLabelOf(client).equals(label));
        }
        throw new AssertionError("the pod switch never names " + serial);
    }

    private static String switchLabel(ClientGameTestContext context) {
        return context.computeOnClient(HangarOwnBayScenario::switchLabelOf);
    }

    /** The label of the open console's pod switch, the one button with a count on it. */
    private static String switchLabelOf(Minecraft client) {
        return ClientChecks.visibleWidgets(ClientSession.screen(client, HangarScreen.class)).stream()
                .map(widget -> widget.getMessage().getString())
                .filter(label -> label.startsWith("MOLE-"))
                .findFirst()
                .orElse("");
    }

    private void openConsole(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        typeOut(context);
    }

    private void writeOff(ClientGameTestContext context, String still, HangarView.Lies lies, List<Component> answer) {
        HangarView.Lost mole = new HangarView.Lost(
                UUID.randomUUID(),
                Chassis.MOLE,
                Optional.of("MOLE-0002"),
                lies.depth(),
                true,
                false,
                Optional.of(lies));
        HangarView losses = HangarViews.losing(List.of(mole), Optional.empty());
        HangarView shown = answer.isEmpty() ? losses : HangarViews.asked(losses, mole, HangarView.ARM_WINDOW_TICKS);
        context.setScreen(() -> new HangarWriteOffScreen(new TerminalView(
                BlockPos.ZERO, HangarTerminal.TYPE.id(), Optional.<TerminalFeature>of(shown), answer, PodChoice.NONE)));
        stills(context, "write-off-" + still, HangarWriteOffScreen.class);
    }

    /** The open screen at the default window, then laid out at 320 by 240 in its corner; closes it. */
    private void stills(ClientGameTestContext context, String name, Class<? extends Screen> type) {
        still(context, name);
        Screen screen = context.computeOnClient(client -> ClientSession.screen(client, type));
        context.runOnClient(client -> screen.resize(SMALL_WIDTH, SMALL_HEIGHT));
        still(context, name + "-320");
        context.setScreen(() -> null);
    }
}
