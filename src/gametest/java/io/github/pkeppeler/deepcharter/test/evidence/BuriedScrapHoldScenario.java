package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "buried-scrap-hold" for #1959: what a pilot sees of buried scrap at inventory size. The first
 * still is the HUD with the first-scrap line in chat, as the drill sends it, and buried scrap, scrap iron and scrap
 * copper in the hotbar; the second is the pod screen with drilled scrap stacked by kind in the hold beside two ores.
 */
public class BuriedScrapHoldScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "buried-scrap-hold";
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            frame(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().setItem(0, new ItemStack(BuriedScrap.BLOCK));
                player.getInventory().setItem(1, new ItemStack(item("scrap_iron"), 9));
                player.getInventory().setItem(2, new ItemStack(item("scrap_copper"), 5));
                // The line PodDrill sends a pilot on their first drilled scrap.
                player.sendSystemMessage(Component.translatable("deepcharter.ore.first_buried_scrap"));
            });
            context.waitTicks(10);
            frame(context);
            screenshot(context, "first-scrap-line-and-hotbar");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setPos(player.position().add(2, 0, 0));
                player.level().addFreshEntity(pod);
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.BRONZIUM));
                pod.cargo().tryAddScrap(pod, HoldReason.MINED, new ItemStack(item("scrap_iron"), 5));
                pod.cargo().tryAddScrap(pod, HoldReason.MINED, new ItemStack(item("scrap_copper"), 3));
                player.setShiftKeyDown(true);
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod);
                player.setShiftKeyDown(false);
            });
            ClientWait.screen(context, PodScreen.class);
            context.waitTicks(10);
            frame(context);
            screenshot(context, "hold-stacks-scrap");
        }
    }
}
