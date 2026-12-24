package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "catalogue-search-unknown" for #2261, on a new charter that holds nothing: a search for "tow cable"
 * with its recipe shown ({@code tow-cable}), for "pump motor", whose recipe is not known, greyed and looked up, saying
 * what to carry ({@code pump-motor}), for "furnace" ({@code furnace}), for "scrap iron" with where it is found
 * ({@code scrap-iron}), and for "iron", known and greyed cells side by side ({@code iron}).
 */
public class CatalogueSearchUnknownScenario extends EvidenceScenario {
    private static final int REST_FRAMES = 8;

    @Override
    protected String name() {
        return "catalogue-search-unknown";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the player", client -> client.player != null && client.level != null);
            singleplayer.getServer().runCommand("clear @p");
            context.runOnClient(client -> CatalogueScreens.resetState());
            CatalogueScene.openInventory(context);
            CataloguePanel panel = CatalogueScene.panel(context);
            ClientWait.until(
                    context,
                    "the tow cable's recipe, known from the start",
                    client ->
                            !panel.catalogue().recipesFor(PodRegistry.TOW_CABLE).isEmpty());
            CatalogueScene.parkCursor(context, CatalogueScene.layout(context, panel));
            show(context, panel, "tow cable", PodRegistry.TOW_CABLE, "tow-cable");
            show(context, panel, "pump motor", TerminalParts.PUMP_MOTOR, "pump-motor");
            show(context, panel, "furnace", Items.FURNACE, "furnace");
            show(
                    context,
                    panel,
                    "scrap iron",
                    BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", "scrap_iron")),
                    "scrap-iron");
            show(context, panel, "iron", Items.IRON_INGOT, "iron");
            context.setScreen(() -> null);
        }
    }

    /** Searches for {@code query}, looks {@code item} up and takes the still {@code still}. */
    private void show(ClientGameTestContext context, CataloguePanel panel, String query, Item item, String still) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            panel.state().setQuery(query);
            panel.state().look(panel.catalogue(), item, CatalogueState.Mode.RECIPES);
        });
        for (int frame = 0; frame < REST_FRAMES; frame++) {
            frame(context);
        }
        screenshot(context, still);
    }
}
