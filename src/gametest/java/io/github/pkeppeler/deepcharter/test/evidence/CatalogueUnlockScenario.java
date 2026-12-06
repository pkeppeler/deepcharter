package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.PartsCatalogue;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeUnlocks;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.Comparator;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "catalogue-unlock" for #1955: the parts catalogue with only a tow cable ever held, so its recipe is
 * known and the lead's is not. Stills of the tow cable's recipe ({@code tow-cable}), of the lead looked up from it
 * ({@code lead}: carry string to learn it, with the string to click), of the string ({@code string}: carry salvage
 * cloth), of the cloth ({@code cloth}: not crafted, and where it is found, #1984), and of the widest unlock line this
 * world draws ({@code longest}).
 */
public class CatalogueUnlockScenario extends EvidenceScenario {
    private static final int REST_FRAMES = 8;
    /** The last slot of the main inventory, clear of what a new player is given. */
    private static final int SLOT = 35;

    @Override
    protected String name() {
        return "catalogue-unlock";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the player", client -> client.player != null && client.level != null);
            singleplayer.getServer().runCommand("clear @p");
            singleplayer
                    .getServer()
                    .runCommand("item replace entity @p container." + SLOT + " with "
                            + BuiltInRegistries.ITEM.getKey(PodRegistry.TOW_CABLE));
            context.runOnClient(client -> CatalogueScreens.resetState());
            CatalogueScene.openInventory(context);
            CataloguePanel panel = CatalogueScene.panel(context);
            ClientWait.until(
                    context,
                    "the tow cable's recipe, taught by holding one",
                    client ->
                            !panel.catalogue().recipesFor(PodRegistry.TOW_CABLE).isEmpty());
            ClientChecks.withHudHidden(context, () -> record(context, panel));
            context.setScreen(() -> null);
        }
    }

    private void record(ClientGameTestContext context, CataloguePanel panel) {
        CatalogueScene.parkCursor(context, CatalogueScene.layout(context, panel));
        show(context, panel, PodRegistry.TOW_CABLE, "tow-cable");
        show(context, panel, Items.LEAD, "lead");
        show(context, panel, Items.STRING, "string");
        show(
                context,
                panel,
                BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", "salvage_cloth")),
                "cloth");
        Item longest = context.computeOnClient(client -> longest(client, panel));
        show(context, panel, longest, "longest");
    }

    /** The item whose unlock line this world draws widest: the line most likely to crowd out its cell. */
    private static Item longest(Minecraft client, CataloguePanel panel) {
        PartsCatalogue catalogue = panel.catalogue();
        return RecipeUnlocks.sent().unlockers().keySet().stream()
                .filter(item -> ObtainableItems.isObtainable(new ItemStack(item))
                        && catalogue.recipesFor(item).isEmpty()
                        && RecipeUnlocks.of(item, catalogue) instanceof RecipeUnlocks.Unlock.Carry)
                .max(Comparator.comparingInt(item -> client.font.width(CatalogueScene.carryLine(
                        ((RecipeUnlocks.Unlock.Carry) RecipeUnlocks.of(item, catalogue)).item()))))
                .orElseThrow();
    }

    /** Looks up the recipes of {@code item}, rests on them and takes the still {@code still}. */
    private void show(ClientGameTestContext context, CataloguePanel panel, Item item, String still) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            panel.state().look(panel.catalogue(), item, CatalogueState.Mode.RECIPES);
        });
        for (int frame = 0; frame < REST_FRAMES; frame++) {
            frame(context);
        }
        screenshot(context, still);
    }
}
