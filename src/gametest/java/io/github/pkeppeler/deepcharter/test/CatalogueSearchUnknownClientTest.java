package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeUnlocks;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #2261, on a new charter that holds nothing: a typed search for "tow cable" finds it with its
 * recipe, as it does the lead, the string and the iron ingot; a search for an item whose recipe is not known shows it
 * greyed, and a click on it says what to carry; and a search names nothing from below layer 1.
 */
public class CatalogueSearchUnknownClientTest implements FabricClientGameTest {
    private static final Item MOTOR = TerminalParts.PUMP_MOTOR;
    private static final Item SCRAP_IRON =
            BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", "scrap_iron"));
    private static final Item FUNGAL_FELT =
            BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", "fungal_felt"));

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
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

            for (Item rescue : List.of(PodRegistry.TOW_CABLE, Items.LEAD, Items.STRING, Items.IRON_INGOT)) {
                require(
                        context.computeOnClient(
                                client -> !panel.catalogue().recipesFor(rescue).isEmpty()),
                        rescue + " has a known recipe on a new charter");
            }
            require(
                    context.computeOnClient(client -> panel.catalogue()
                            .recipesFor(Items.LEAD)
                            .getFirst()
                            .ingredientItems()
                            .equals(Set.of(Items.STRING))),
                    "the lead, which the cable takes, is made of string alone (#1602)");
            search(context, panel, "tow cable");
            require(shown(context, panel).contains(PodRegistry.TOW_CABLE), "the search finds the tow cable");
            require(
                    !context.computeOnClient(client -> panel.greyed(PodRegistry.TOW_CABLE)),
                    "the tow cable is not greyed");
            lookUp(context, panel, PodRegistry.TOW_CABLE);
            require(
                    context.computeOnClient(client -> panel.state().shownRecipe(panel.catalogue()) != null),
                    "a click on the tow cable shows its recipe");

            search(context, panel, "pump motor");
            require(shown(context, panel).contains(MOTOR), "the search finds the pump motor, unknown though it is");
            require(context.computeOnClient(client -> panel.greyed(MOTOR)), "and greys it");
            lookUp(context, panel, MOTOR);
            String line = context.computeOnClient(client -> CatalogueScene.carryLine(Items.IRON_INGOT));
            requireDrawn(context, panel, line);
            require(
                    CatalogueScene.consoleShows(context, panel, Items.IRON_INGOT),
                    "the console shows the iron ingot to carry");

            search(context, panel, "rope");
            require(shown(context, panel).contains(PodRegistry.TOW_CABLE), "\"rope\" finds the tow cable");
            search(context, panel, "leash");
            require(shown(context, panel).contains(Items.LEAD), "\"leash\" finds the lead");

            search(context, panel, "pump motor");
            CatalogueScene.hover(context, CatalogueScene.gridCell(CatalogueScene.layout(context, panel), 0));
            context.waitTicks(2);
            requireHovered(context, "RECIPE NOT LEARNED YET");

            context.runOnClient(client -> panel.state().toggleCraftableOnly());
            context.waitTicks(2);
            require(
                    !shown(context, panel).contains(MOTOR),
                    "craftable-now lists nothing greyed: " + shown(context, panel));
            context.runOnClient(client -> panel.state().toggleCraftableOnly());

            aMadeUpRecipeTaughtOnlyFromBelowIsNotNamed(context, panel);

            search(context, panel, "scrap iron");
            lookUp(context, panel, SCRAP_IRON);
            String from = context.computeOnClient(client -> CatalogueScene.fromLine(
                    ((RecipeUnlocks.Unlock.NotCrafted) RecipeUnlocks.of(SCRAP_IRON, panel.catalogue())).places()));
            require(from.startsWith("FROM SALVAGE CRATE"), "scrap iron's line starts at the crate, is " + from);
            requireDrawn(context, panel, from);

            search(context, panel, "fungal felt");
            require(
                    !shown(context, panel).contains(FUNGAL_FELT),
                    "fungal felt, from below layer 1, is not named: " + shown(context, panel));
            search(context, panel, "cobblestone");
            require(
                    shown(context, panel).isEmpty(),
                    "nothing of the stone of layer 2 is named: " + shown(context, panel));
            search(context, panel, "");
            require(!shown(context, panel).contains(MOTOR), "with no search the list is what the charter knows");
        }
    }

    /** A recipe that only an item from below layer 1 teaches stays out of the search, whatever makes it. */
    private static void aMadeUpRecipeTaughtOnlyFromBelowIsNotNamed(
            ClientGameTestContext context, CataloguePanel panel) {
        RecipeUnlocksPayload shipped = context.computeOnClient(client -> RecipeUnlocks.sent());
        try {
            context.runOnClient(client -> RecipeUnlocks.set(new RecipeUnlocksPayload(
                    Map.of(Items.DIAMOND_SWORD, List.of(Items.COBBLESTONE), Items.GOLDEN_SWORD, List.of(Items.STICK)),
                    Map.of())));
            search(context, panel, "sword");
            require(
                    shown(context, panel).contains(Items.GOLDEN_SWORD)
                            && !shown(context, panel).contains(Items.DIAMOND_SWORD),
                    "only the sword something near teaches is named: " + shown(context, panel));
        } finally {
            context.runOnClient(client -> RecipeUnlocks.set(shipped));
        }
    }

    private static void requireHovered(ClientGameTestContext context, String words) {
        Screen screen = Objects.requireNonNull(context.computeOnClient(client -> client.gui.screen()));
        String drawn = context.computeOnClient(client -> String.join(
                        " ",
                        DrawnText.atCursor(screen).stream()
                                .map(DrawnText.Drawn::text)
                                .toList()))
                .toUpperCase(Locale.ROOT);
        require(drawn.contains(words), "the greyed cell's strip says '" + words + "', drew " + drawn);
    }

    private static List<Item> shown(ClientGameTestContext context, CataloguePanel panel) {
        return context.computeOnClient(client -> panel.shownItems());
    }

    /** Clears the recipe shown, clicks the search field, replaces what it holds with {@code query} and leaves it. */
    private static void search(ClientGameTestContext context, CataloguePanel panel, String query) {
        context.runOnClient(client -> {
            panel.state().clear();
            panel.state().setQuery("");
        });
        CatalogueLayout layout = CatalogueScene.layout(context, panel);
        CatalogueScene.hover(context, layout.shelf().search());
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
        RealInput.type(context, query);
        context.waitTicks(1);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitTicks(2);
    }

    /** A real left click on {@code item}'s cell in the grid. */
    private static void lookUp(ClientGameTestContext context, CataloguePanel panel, Item item) {
        CatalogueLayout layout = CatalogueScene.layout(context, panel);
        int index = CatalogueScene.indexOf(context, panel, item);
        CatalogueScene.showPage(
                context, panel, layout.shelf().perPage(), index / layout.shelf().perPage());
        CatalogueScene.hover(
                context, CatalogueScene.gridCell(layout, index % layout.shelf().perPage()));
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
    }

    private static void requireDrawn(ClientGameTestContext context, CataloguePanel panel, String line) {
        CatalogueScene.parkCursor(context, CatalogueScene.layout(context, panel));
        Screen screen = Objects.requireNonNull(context.computeOnClient(client -> client.gui.screen()));
        String drawn = context.computeOnClient(client -> String.join(
                        " ",
                        DrawnText.atCursor(screen).stream()
                                .map(DrawnText.Drawn::text)
                                .toList()))
                .toUpperCase(Locale.ROOT);
        require(drawn.contains(line), "expected '" + line + "', drew " + drawn);
    }
}
