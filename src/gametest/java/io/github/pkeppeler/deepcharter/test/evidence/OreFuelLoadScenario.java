package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnSprites;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "ore-fuel-load" for #1952: the Ore/Fuel status at a light and a heavy load. One coal on the HUD
 * ({@code ore-fuel-one-coal-hud}); five coal, the lightest load that still shows, with the cursor on the status in
 * vanilla's effect list ({@code ore-fuel-light-tooltip}); two Einsteinium, at the cap, the same way ({@code
 * ore-fuel-heavy-tooltip}) and in the catalogue's row of effects ({@code ore-fuel-heavy-catalogue}). It uses only what
 * main had before #1952, so the same file records the before stills there.
 */
public class OreFuelLoadScenario extends EvidenceScenario {
    private static final int LIGHT_COAL = 5;
    private static final int HEAVY_ORE = 2;
    /** Ticks for the status to reach the client, or to be gone from it, and its icon to fade. */
    private static final int SETTLE_TICKS = 20;

    @Override
    protected String name() {
        return "ore-fuel-load";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            pack(singleplayer, new ItemStack(Items.COAL));
            context.waitTicks(SETTLE_TICKS); // tick-wait: before #1952 the status shows; after, it never comes
            context.runOnClient(client -> client.gui.toastManager().clear());
            screenshot(context, "ore-fuel-one-coal-hud");
            frame(context);

            pack(singleplayer, new ItemStack(Items.COAL, LIGHT_COAL));
            awaitStatus(context);
            CatalogueScene.openInventory(context);
            context.runOnClient(
                    client -> CatalogueScene.panelNow(client).state().toggleHidden());
            context.waitTicks(2); // tick-wait: the panels are gone and vanilla's list is the one drawn
            hoverStatus(context);
            screenshot(context, "ore-fuel-light-tooltip");
            frame(context);

            pack(singleplayer, OreRegistry.stack(OreType.EINSTEINIUM));
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server.getPlayerList().getPlayers())
                            .getInventory()
                            .setItem(1, OreRegistry.stack(OreType.EINSTEINIUM)));
            ClientWait.until(context, "the status at the cap", client -> {
                var effect = ClientSession.player(client).getEffect(OreRegistry.OVERBURDENED);
                return effect != null && effect.getAmplifier() + 1 >= HEAVY_ORE * 4;
            });
            context.waitTicks(2); // tick-wait: the list redraws at the new level
            hoverStatus(context);
            screenshot(context, "ore-fuel-heavy-tooltip");
            frame(context);

            context.runOnClient(
                    client -> CatalogueScene.panelNow(client).state().toggleHidden());
            context.waitTicks(2); // tick-wait: the panels and their row of effects are laid out again
            hoverStatus(context);
            screenshot(context, "ore-fuel-heavy-catalogue");
            frame(context);
            context.setScreen(() -> null);
        }
    }

    /** Empties the pack and puts {@code stack} in its first slot. */
    private static void pack(TestSingleplayerContext singleplayer, ItemStack stack) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server.getPlayerList().getPlayers());
            player.getInventory().clearContent();
            player.getInventory().setItem(0, stack);
        });
    }

    private static ServerPlayer player(List<ServerPlayer> players) {
        return players.getFirst();
    }

    private static void awaitStatus(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the Ore/Fuel status on the client",
                client -> ClientSession.player(client).hasEffect(OreRegistry.OVERBURDENED));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the status icon fades in over a few frames
    }

    /** Puts the cursor on the centre of the Ore/Fuel icon the open screen draws. */
    private static void hoverStatus(ClientGameTestContext context) {
        double[] cursor = context.computeOnClient(client -> {
            InventoryScreen screen = ClientSession.screen(client, InventoryScreen.class);
            Identifier sprite = Hud.getMobEffectSprite(OreRegistry.OVERBURDENED);
            var icon = DrawnSprites.of(screen).stream()
                    .filter(drawn -> drawn.sprite().equals(sprite))
                    .map(DrawnSprites.Drawn::box)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the inventory draws the Ore/Fuel icon"));
            double scale = Minecraft.getInstance().getWindow().getGuiScale();
            return new double[] {(icon.x() + icon.width() / 2.0) * scale, (icon.y() + icon.height() / 2.0) * scale};
        });
        context.getInput().setCursorPos(cursor[0], cursor[1]);
        context.waitTicks(4); // tick-wait: the hovered icon's tooltip shows on the next frames
    }
}
