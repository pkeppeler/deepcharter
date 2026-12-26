package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.LinkedHashSet;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

/** Client GameTest for #573: the tooltip of a part stack shows its name, then its tier and serial and
 * whether it is the reader's to fit (#2482), or says it is no real part. */
public class PartTooltipClientTest implements FabricClientGameTest {
    private static final int LABELLED_SLOT = 0;
    private static final int UNLABELLED_SLOT = 1;
    private static final int OWN_SLOT = 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the player and level", client -> client.player != null && client.level != null);
            // Awaited by item, not "non-empty": the starting kit (rations) fills these slots before the part arrives.
            Item hull = ComponentItems.item(ComponentTrack.HULL);
            singleplayer.getServer().runOnServer(server -> {
                Inventory inventory =
                        server.getPlayerList().getPlayers().getFirst().getInventory();
                inventory.setItem(
                        LABELLED_SLOT,
                        ComponentItems.stackOf(ComponentTrack.HULL, new PartLabel(2, CharterId.random(), "HULL-0007")));
                inventory.setItem(UNLABELLED_SLOT, new ItemStack(ComponentItems.item(ComponentTrack.HULL)));
            });
            ClientWait.until(
                    context,
                    "both parts in the client's inventory",
                    client -> stackAt(client, LABELLED_SLOT).is(hull)
                            && stackAt(client, UNLABELLED_SLOT).is(hull));
            ItemStack labelled = context.computeOnClient(client -> stackAt(client, LABELLED_SLOT));
            ItemStack unlabelled = context.computeOnClient(client -> stackAt(client, UNLABELLED_SLOT));
            String name = unlabelled.getHoverName().getString();

            require(
                    lines(context, labelled)
                            .equals(List.of(
                                    name, "Tier 2", "Serial HULL-0007", "Another charter's: only they can fit it")),
                    "Another charter's part should list its name, tier and serial and whose it is, listed "
                            + lines(context, labelled));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                require(
                        Charters.found(server, player.getUUID(), "Tooltip Owners")
                                .isEmpty(),
                        "founding a charter should succeed");
                CharterId own = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                player.getInventory()
                        .setItem(
                                OWN_SLOT,
                                ComponentItems.stackOf(ComponentTrack.HULL, new PartLabel(2, own, "HULL-0008")));
            });
            ClientWait.until(
                    context,
                    "the client's charter and its part",
                    client -> ClientCharter.view().isPresent()
                            && stackAt(client, OWN_SLOT).is(hull));
            ItemStack own = context.computeOnClient(client -> stackAt(client, OWN_SLOT));
            require(
                    lines(context, own)
                            .equals(List.of(name, "Tier 2", "Serial HULL-0008", "Use it on your pod to fit it")),
                    "An own part should say how to fit it, listed " + lines(context, own));
            require(
                    lines(context, unlabelled).equals(List.of(name, "No tier, charter or serial: not a real part")),
                    "A part without a label should say it is not a real part, listed " + lines(context, unlabelled));

            ItemStack hidden = new ItemStack(ComponentItems.item(ComponentTrack.HULL));
            hidden.set(DataComponents.TOOLTIP_DISPLAY, new TooltipDisplay(true, new LinkedHashSet<>()));
            require(
                    lines(context, hidden).isEmpty(),
                    "A part whose tooltip is hidden should show no tooltip lines, listed " + lines(context, hidden));
            ItemStack stick = new ItemStack(Items.STICK);
            require(
                    lines(context, stick).equals(List.of(stick.getHoverName().getString())),
                    "An item that is not a part should get no part lines, listed " + lines(context, stick));
        }
    }

    private static ItemStack stackAt(Minecraft client, int slot) {
        return ClientSession.player(client).getInventory().getItem(slot);
    }

    private static List<String> lines(ClientGameTestContext context, ItemStack stack) {
        return context.computeOnClient(client ->
                stack.getTooltipLines(Item.TooltipContext.of(client.level), client.player, TooltipFlag.NORMAL).stream()
                        .map(Component::getString)
                        .toList());
    }
}
