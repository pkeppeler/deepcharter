package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "scrapped-parts" for #2482: a Mole with a tier 2 drill is wrecked and scrapped at the hangar, the
 * drill part is picked up, its tooltip says how to fit it, it fits the next Mole by hand, and a worse one is refused.
 */
public class ScrappedPartsScenario extends EvidenceScenario {
    private static final int WAIT_TICKS = 600;
    private static final int HOTBAR_MENU_START = 36;
    private static final int HALF_SLOT = 8;
    private static final double OFF_SCREEN = -10_000;
    private static final int PART_HOTBAR = 1;
    private static final float TYPED_SECONDS = 100f;
    private static final int SMALL_WIDTH = 320;
    private static final int SMALL_HEIGHT = 240;

    @Override
    protected String name() {
        return "scrapped-parts";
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
                Terminals.powerOn(player);
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                return HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
            });
            Vec3 before = Vec3.atBottomCenterOf(console.west(2));
            teleportLooking(singleplayer, before, before.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.arrived(context, singleplayer.getServer());
            awaitMole(context, singleplayer);
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = mole(server);
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.DRILL, 2, charter(server)));
                mole.damageHull(mole.maxHull());
            });

            // The console scraps the wreck.
            clear(context);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            typeOut(context, () -> screen.typewriter().done());
            context.runOnClient(client -> StepToast.dismissShown());
            still(context, "the-console-with-a-wrecked-mole");
            hoverButton(context, "SCRAP: HOLD TO PACK");
            still(context, "what-scrap-does");
            context.clickScreenButton("SCRAP: HOLD TO PACK");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.waitTicks(10); // tick-wait: the answer reaches the client
            typeOut(context, () -> screen.typewriter().done());
            still(context, "the-console-says-what-to-do-with-the-parts");
            context.runOnClient(client -> screen.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2); // tick-wait: the resized screen is drawn
            still(context, "the-console-says-it-at-320-wide");
            context.runOnClient(client -> screen.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            context.setScreen(() -> null);

            // Walk onto the dropped part. It goes to hotbar slot 1: slot 0 holds the handbook.
            ClientWait.until(context, "the drill part lying still", client -> {
                ItemEntity item = dropped(client);
                return item != null && item.onGround();
            });
            Vec3 drop = context.computeOnClient(
                    client -> Objects.requireNonNull(dropped(client), "the part is waited for above")
                            .position());
            teleportLooking(singleplayer, drop, drop.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.until(
                    context,
                    "the drill part in the pack",
                    client -> ClientSession.player(client)
                            .getInventory()
                            .contains(stack -> ComponentItems.trackOf(stack).isPresent()));
            singleplayer.getServer().runOnServer(server -> {
                Inventory inventory = player(server).getInventory();
                for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                    if (ComponentItems.trackOf(inventory.getItem(slot)).isPresent()) {
                        ItemStack part = inventory.removeItem(slot, 1);
                        inventory.setItem(PART_HOTBAR, part);
                        break;
                    }
                }
            });
            ClientWait.until(
                    context,
                    "the part in the hotbar",
                    client -> ComponentItems.trackOf(
                                    ClientSession.player(client).getInventory().getItem(PART_HOTBAR))
                            .isPresent());
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            context.setScreen(() -> new InventoryScreen(ClientSession.player(Minecraft.getInstance())));
            ClientWait.screen(context, InventoryScreen.class);
            hover(context, PART_HOTBAR);
            still(context, "the-part-says-how-to-fit-it");
            context.setScreen(() -> null);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);

            // The next Mole, and the part goes on it by hand.
            teleportLooking(singleplayer, before, before.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                if (Hangar.moleOf(server, player.getUUID()).isPresent()) {
                    throw new AssertionError("the scrap should have freed the place");
                }
                player.getInventory().setSelectedSlot(PART_HOTBAR);
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen again = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            typeOut(context, () -> again.typewriter().done());
            context.runOnClient(client -> StepToast.dismissShown());
            context.clickScreenButton(newMoleLabel(context));
            awaitMole(context, singleplayer);
            context.setScreen(() -> null);
            clear(context);
            int id = singleplayer
                    .getServer()
                    .computeOnServer(server -> mole(server).getId());
            PodEntity pod = clientEntity(context, id, PodEntity.class);
            Vec3 by = singleplayer
                    .getServer()
                    .computeOnServer(server -> mole(server).position().add(-2, 0, 0));
            teleportLooking(singleplayer, by, by.add(0, 1.62, 0), pod.position().add(0, 1, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(
                    client -> ClientSession.player(client).getInventory().setSelectedSlot(PART_HOTBAR));
            rightClick(context, pod);
            context.waitTicks(10); // tick-wait: the fit and its line reach the client
            still(context, "the-drill-part-fitted-to-the-new-mole");

            // A worse one is refused and kept.
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .getInventory()
                            .setItem(
                                    PART_HOTBAR,
                                    ComponentItems.mint(server, ComponentTrack.DRILL, 1, charter(server))));
            ClientWait.until(
                    context,
                    "the worse part in hand",
                    client -> !ClientSession.player(client).getMainHandItem().isEmpty());
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            rightClick(context, pod);
            context.waitTicks(10); // tick-wait: the refusal reaches the client
            still(context, "a-worse-part-is-refused");

            // A better part takes a worse one's place, and the worse one goes to the pack.
            singleplayer.getServer().runOnServer(server -> {
                PodComponents.installAndDropReplaced(
                        mole(server), ComponentItems.mint(server, ComponentTrack.ENGINE, 1, charter(server)));
                give(server, ComponentItems.mint(server, ComponentTrack.ENGINE, 2, charter(server)));
            });
            awaitHeld(context, ComponentTrack.ENGINE);
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            rightClick(context, pod);
            context.waitTicks(10); // tick-wait: the swap and its line reach the client
            still(context, "the-old-part-goes-to-the-pack");

            // Another charter's part says so and is refused.
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            give(server, ComponentItems.mint(server, ComponentTrack.DRILL, 2, CharterId.random())));
            awaitHeld(context, ComponentTrack.DRILL);
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            rightClick(context, pod);
            context.waitTicks(10); // tick-wait: the refusal reaches the client
            still(context, "another-charters-part-is-refused");

            // The pod screen takes a loose part too.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.getInventory().clearContent();
                PodComponents.installAndDropReplaced(
                        mole(server), ComponentItems.mint(server, ComponentTrack.HULL, 1, charter(server)));
                give(server, ComponentItems.mint(server, ComponentTrack.HULL, 2, charter(server)));
                PodMenu.open(player, mole(server)).ifPresent(refusal -> {
                    throw new AssertionError("the pod screen should open: " + refusal.getString());
                });
            });
            ClientWait.screen(context, PodScreen.class);
            PodScreen podScreen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
            context.runOnClient(client -> podScreen.typewriter().advance(TYPED_SECONDS));
            awaitHeld(context, ComponentTrack.HULL);
            hoverSlot(context, menuSlot(context, podScreen, ComponentTrack.HULL, true));
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            hoverSlot(context, menuSlot(context, podScreen, ComponentTrack.HULL, false));
            still(context, "the-pod-screen-before-a-loose-part-goes-in");
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.waitTicks(10); // tick-wait: the swap and its line reach the client
            still(context, "the-pod-screen-with-the-part-in");
            context.setScreen(() -> null);

            context.setScreen(() -> new SpecSheetScreen(ComponentItems.item(ComponentTrack.DRILL)));
            ClientWait.screen(context, SpecSheetScreen.class);
            context.waitTicks(40); // tick-wait: the sheet types out
            still(context, "the-spec-sheet-says-how-to-fit");
            context.setScreen(() -> null);
        }
    }

    /** Puts {@code part} in the hotbar slot the scenario holds its parts in. */
    private static void give(MinecraftServer server, ItemStack part) {
        player(server).getInventory().setItem(PART_HOTBAR, part);
    }

    private static void awaitHeld(ClientGameTestContext context, ComponentTrack track) {
        ClientWait.until(
                context,
                "the " + track.id() + " part in hand",
                client -> ComponentItems.trackOf(
                                ClientSession.player(client).getInventory().getItem(PART_HOTBAR))
                        .equals(Optional.of(track)));
    }

    /** The slot of the open pod screen that holds the part in the pack, or the part slot of {@code track}. */
    private static Slot menuSlot(
            ClientGameTestContext context, PodScreen screen, ComponentTrack track, boolean inPack) {
        return context.computeOnClient(client -> inPack
                ? screen.getMenu().slots.stream()
                        .filter(slot ->
                                slot.container == ClientSession.player(client).getInventory()
                                        && slot.getContainerSlot() == PART_HOTBAR)
                        .findFirst()
                        .orElseThrow()
                : screen.getMenu().partSlot(track));
    }

    private static void hoverSlot(ClientGameTestContext context, Slot slot) {
        double[] cursor = context.computeOnClient(client -> {
            AbstractContainerScreen<?> screen = ClientSession.screen(client, AbstractContainerScreen.class);
            double scale = client.getWindow().getGuiScale();
            return new double[] {
                (ContainerScreenFields.intField(screen, "leftPos") + slot.x + HALF_SLOT) * scale,
                (ContainerScreenFields.intField(screen, "topPos") + slot.y + HALF_SLOT) * scale
            };
        });
        context.getInput().setCursorPos(cursor[0], cursor[1]);
        context.waitTicks(4); // tick-wait: the hovered slot and its tooltip show on the next frames
    }

    private static void hoverButton(ClientGameTestContext context, String label) {
        double[] cursor = context.computeOnClient(client -> {
            Button button = ClientChecks.button(Objects.requireNonNull(client.gui.screen()), label);
            double scale = client.getWindow().getGuiScale();
            return new double[] {
                (button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale
            };
        });
        context.getInput().setCursorPos(cursor[0], cursor[1]);
        context.waitTicks(4); // tick-wait: the tooltip shows on the next frames
    }

    private static String newMoleLabel(ClientGameTestContext context) {
        return context.computeOnClient(
                client -> ClientChecks.buttons(ClientSession.screen(client, HangarScreen.class)).stream()
                        .map(button -> button.getMessage().getString())
                        .filter(label -> label.startsWith("NEW MOLE") || label.startsWith("FREE MOLE"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("the console offers no Mole")));
    }

    private static void awaitMole(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            Hangar.moleOf(server, player(server).getUUID()).isPresent())) {
                return;
            }
            context.waitTicks(1);
        }
        throw new AssertionError("no Mole was issued");
    }

    private static @Nullable ItemEntity dropped(Minecraft client) {
        return Objects.requireNonNull(client.level)
                .getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(ClientSession.player(client).blockPosition()).inflate(32),
                        item -> ComponentItems.trackOf(item.getItem()).isPresent())
                .stream()
                .findFirst()
                .orElse(null);
    }

    private static void hover(ClientGameTestContext context, int hotbar) {
        hoverSlot(
                context,
                context.computeOnClient(client -> ClientSession.screen(client, AbstractContainerScreen.class)
                        .getMenu()
                        .getSlot(HOTBAR_MENU_START + hotbar)));
    }

    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    private static PodEntity mole(MinecraftServer server) {
        return Hangar.moleOf(server, player(server).getUUID()).orElseThrow();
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
