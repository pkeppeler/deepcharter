package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #2365, on a real window resized under the open pod screen: the same clicks with the real cursor
 * leave the server's pod the same in the wide layout and in the narrow one (shift-clicks into the hold, the hopper and
 * back, and a stack put on the hold's second page), and a resize either way moves no item, the one on the cursor
 * included.
 */
public class PodScreenNarrowClientTest implements FabricClientGameTest {
    /** The default window, and the smallest, both at GUI scale 2. */
    private static final int[] WIDE_WINDOW = {854, 480};

    private static final int[] NARROW_WINDOW = {640, 480};

    private static final Item GOLDIUM = OreRegistry.item(OreType.GOLDIUM);
    private static final int GOLD = 1; // ore does not stack
    private static final int SPOIL = 7;
    private static final int TORCHES = 9;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            String wide = clicked(context, singleplayer, false);
            String narrow = clicked(context, singleplayer, true);
            require(wide.equals(narrow), "the same clicks should leave the same pod: wide " + wide + ", " + narrow);
        }
    }

    /** Stages a pod, makes the clicks in one layout and returns what the server holds after them. */
    private static String clicked(ClientGameTestContext context, TestSingleplayerContext singleplayer, boolean narrow) {
        singleplayer
                .getServer()
                .runOnServer(server -> player(server.getPlayerList().getPlayers())
                        .getInventory()
                        .clearContent());
        int id = FittedPods.stage(context, singleplayer, PodRegistry.BADGER);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server.getPlayerList().getPlayers());
            player.getInventory().add(new ItemStack(GOLDIUM, GOLD));
            player.getInventory().add(new ItemStack(Items.STONE, SPOIL));
            player.getInventory().add(new ItemStack(Items.TORCH, TORCHES));
        });
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        ClientWait.until(context, "the pack on the client", client -> held(screen, Items.TORCH) == TORCHES);
        resize(context, screen, narrow);

        // From the parts' view: the ore goes to the hold and the stone to the hopper, both out of sight when narrow.
        shiftFromPack(context, screen, GOLDIUM);
        shiftFromPack(context, screen, Items.STONE);
        if (narrow) {
            context.clickScreenButton("CARGO");
            require(
                    context.computeOnClient(client -> screen.view() == PodScreen.View.CARGO),
                    "the button should turn to the cargo view");
        }
        context.clickScreenButton(">");
        ClientWait.until(context, "the second page", client -> screen.getMenu().page() == 1);
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.TORCH));
        ClientWait.until(
                context,
                "the torches on the cursor",
                client -> screen.getMenu().getCarried().is(Items.TORCH));

        // A resize either way, with a stack on the cursor and the second page open.
        resize(context, screen, !narrow);
        resize(context, screen, narrow);
        require(
                context.computeOnClient(client -> screen.getMenu().page() == 1
                        && screen.getMenu().getCarried().getCount() == TORCHES),
                "a resize should keep the page and the cursor's stack");
        if (narrow) {
            require(
                    context.computeOnClient(client -> screen.view() == PodScreen.View.CARGO),
                    "a resize should keep the view");
        }
        SlotClicks.click(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().holdSlot(2)));
        ClientWait.until(
                context,
                "the torches in the hold",
                client -> screen.getMenu().getCarried().isEmpty());
        context.clickScreenButton("<");
        ClientWait.until(context, "the first page", client -> screen.getMenu().page() == 0);
        // The ore back to the pack, from the hold's first slot.
        Slot first = context.computeOnClient(client -> screen.getMenu().holdSlot(0));
        SlotClicks.shiftClick(context, screen, first);
        ClientWait.until(context, "the ore back in the pack", client -> held(screen, GOLDIUM) == GOLD);
        shiftFromPack(context, screen, GOLDIUM);

        resize(context, screen, false);
        context.runOnClient(client -> ClientSession.player(client).closeContainer());
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
        return singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server.getPlayerList().getPlayers());
            if (!(player.level().getEntity(id) instanceof PodEntity pod)) {
                throw new AssertionError("no pod " + id + " on the server");
            }
            String found =
                    "hold " + pod.cargo().occupied() + ", first " + pod.cargo().stackAt(0) + ", slot 38 "
                            + pod.cargo().stackAt(PodMenu.HOLD_WINDOW + 2) + ", spoil "
                            + PodLining.readable(pod).orElseThrow().spoil() + ", pack torches "
                            + player.getInventory().countItem(Items.TORCH) + " stone "
                            + player.getInventory().countItem(Items.STONE) + " ore "
                            + player.getInventory().countItem(GOLDIUM);
            pod.discard();
            return found;
        });
    }

    private static ServerPlayer player(List<ServerPlayer> players) {
        return players.getFirst();
    }

    /** How many of {@code item} the pack slots of the client's menu hold. */
    private static int held(PodScreen screen, Item item) {
        return screen.getMenu().slots.stream()
                .filter(slot -> slot.container
                                == ClientSession.player(Minecraft.getInstance()).getInventory()
                        && slot.getItem().is(item))
                .mapToInt(slot -> slot.getItem().getCount())
                .sum();
    }

    private static void shiftFromPack(ClientGameTestContext context, PodScreen screen, Item item) {
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, item));
        ClientWait.until(
                context,
                item + " out of the pack",
                client -> held(screen, item) == 0,
                client -> "narrow " + screen.narrow() + ", view " + screen.view() + ", held " + held(screen, item)
                        + ", carried " + screen.getMenu().getCarried() + ", refusal "
                        + screen.getMenu().refusal()
                        + ", bay " + screen.getMenu().capacity() + ", hovered "
                        + screen.getMenu().slots.stream()
                                .filter(slot -> slot.getItem().is(item))
                                .map(slot -> slot.index + " at " + slot.x + "," + slot.y)
                                .toList());
    }

    /** Resizes the window under the open screen and waits for the layout that goes with it. */
    private static void resize(ClientGameTestContext context, PodScreen screen, boolean narrow) {
        int[] window = narrow ? NARROW_WINDOW : WIDE_WINDOW;
        context.getInput().resizeWindow(window[0], window[1]);
        ClientWait.until(
                context,
                "the " + (narrow ? "narrow" : "wide") + " layout",
                client -> client.gui.screen() == screen && screen.narrow() == narrow);
    }
}
