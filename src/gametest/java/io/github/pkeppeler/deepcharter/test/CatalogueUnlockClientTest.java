package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.PartsCatalogue;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #1955: the parts catalogue never stops at an unexplained dead end. With the tow cable's recipe
 * known and no string ever held, a real click on the lead in that recipe opens the lead, whose recipe the charter does
 * not know yet: the console says to hold string to learn it and shows the string, and a click on the string follows the
 * chain to salvage cloth, which no recipe makes, and says so. Every line sits inside the console's glass. Once string
 * is held, the lead's recipe is there, as the line promised.
 */
public class CatalogueUnlockClientTest implements FabricClientGameTest {
    private static final Item TOW_CABLE = PodRegistry.TOW_CABLE;
    private static final Item SALVAGE_CLOTH =
            BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", "salvage_cloth"));
    /** The last slot of the main inventory, clear of what a new player is given. */
    private static final int SLOT = 35;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player's inventory", client -> client.player != null && client.level != null);
            singleplayer.getServer().runCommand("clear @p");
            singleplayer
                    .getServer()
                    .runCommand("item replace entity @p container." + SLOT + " with "
                            + BuiltInRegistries.ITEM.getKey(TOW_CABLE));
            ClientWait.until(
                    context,
                    "the tow cable's recipe, taught by holding one",
                    client -> !known(client).recipesFor(TOW_CABLE).isEmpty());
            require(
                    context.computeOnClient(client -> known(client).recipesFor(Items.LEAD))
                            .isEmpty(),
                    "no string held yet, so the charter knows no lead recipe: this test needs it unknown");
            context.runOnClient(client -> CatalogueScreens.resetState());

            context.setScreen(() -> new RecipeConsoleScreen(null, TOW_CABLE, CatalogueState.Mode.RECIPES));
            ClientWait.screen(context, RecipeConsoleScreen.class);
            RecipeConsoleScreen console = context.computeOnClient(
                    client -> (RecipeConsoleScreen) Objects.requireNonNull(client.gui.screen()));
            context.waitTicks(2);

            clickOn(context, console, Items.LEAD, "the lead in the tow cable's recipe");
            requireLookup(context, console, Items.LEAD);
            String holdString = holdLine(context, Items.STRING);
            requireSays(context, console, holdString, "the lead's unknown recipe says what unlocks it");

            clickOn(context, console, Items.STRING, "the string under the lead's unlock line");
            requireLookup(context, console, Items.STRING);
            requireSays(
                    context,
                    console,
                    holdLine(context, SALVAGE_CLOTH),
                    "string's recipe, unknown until cloth is held, says what unlocks it in turn");

            clickOn(context, console, SALVAGE_CLOTH, "the salvage cloth under string's unlock line");
            requireLookup(context, console, SALVAGE_CLOTH);
            requireSays(
                    context,
                    console,
                    Component.translatable("deepcharter.catalogue.none.crafted").getString(),
                    "cloth, which no recipe makes, says so: the chain ends explained");

            context.setScreen(() -> null);
            singleplayer.getServer().runCommand("give @p minecraft:string 5");
            ClientWait.until(
                    context,
                    "the lead's recipe, once string is held, as the line promised",
                    client -> !known(client).recipesFor(Items.LEAD).isEmpty());
        }
    }

    private static PartsCatalogue known(Minecraft client) {
        return PartsCatalogue.of(
                ClientSession.player(client).getRecipeBook(),
                SlotDisplayContext.fromLevel(Objects.requireNonNull(client.level)));
    }

    private static String holdLine(ClientGameTestContext context, Item item) {
        return context.computeOnClient(client -> Component.translatable(
                        "deepcharter.catalogue.unlock.hold",
                        new ItemStack(item).getHoverName().getString())
                .getString()
                .toUpperCase(Locale.ROOT));
    }

    /** Finds where the console draws {@code item} and clicks it with the real left button. */
    private static void clickOn(ClientGameTestContext context, RecipeConsoleScreen console, Item item, String what) {
        CatalogueLayout.Console layout = CatalogueScene.centredConsole(context, console);
        int[] at = Objects.requireNonNull(
                context.computeOnClient(client -> find(console, layout.glass(), item)),
                () -> what + " is drawn on the console as a cell to click");
        ClientCursor.moveTo(context, at[0], at[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
    }

    private static int @Nullable [] find(RecipeConsoleScreen console, Rect glass, Item item) {
        for (int y = glass.y(); y < glass.bottom(); y += 2) {
            for (int x = glass.x(); x < glass.right(); x += 2) {
                if (console.itemAt(x, y) == item) {
                    return new int[] {x + 2, y + 2};
                }
            }
        }
        return null;
    }

    /** Moves the cursor just off the console, so no cell is hovered and no name strip is drawn. */
    private static void park(ClientGameTestContext context, RecipeConsoleScreen console) {
        Rect casing = CatalogueScene.centredConsole(context, console).casing();
        ClientCursor.moveTo(context, casing.x() - 2, casing.y() - 2);
    }

    /** The console is titled with {@code item}: the click looked it up. */
    private static void requireLookup(ClientGameTestContext context, RecipeConsoleScreen console, Item item) {
        park(context, console);
        String name = context.computeOnClient(
                client -> new ItemStack(item).getHoverName().getString().toUpperCase(Locale.ROOT));
        List<String> drawn = context.computeOnClient(client ->
                DrawnText.atCursor(console).stream().map(DrawnText.Drawn::text).toList());
        require(drawn.contains(name), "the click looks up " + name + ", drew " + drawn);
    }

    /**
     * The console's lines, read with the cursor parked off it, join to say {@code line}, and each of its pieces lies
     * inside the console's glass: a line that wraps keeps every word.
     */
    private static void requireSays(
            ClientGameTestContext context, RecipeConsoleScreen console, String line, String why) {
        CatalogueLayout.Console layout = CatalogueScene.centredConsole(context, console);
        park(context, console);
        List<DrawnText.Drawn> drawn = context.computeOnClient(client -> DrawnText.atCursor(console));
        String joined =
                String.join(" ", drawn.stream().map(DrawnText.Drawn::text).toList());
        require(joined.contains(line), why + ": expected '" + line + "', drew " + joined);
        Rect glass = layout.glass();
        for (DrawnText.Drawn each : drawn) {
            if (!line.contains(each.text())) {
                // The title and the deck's legends are not the line.
                continue;
            }
            require(
                    each.box().x() >= glass.x()
                            && each.box().right() <= glass.right()
                            && each.box().y() >= glass.y()
                            && each.box().bottom() <= glass.bottom(),
                    "'" + each.shortText() + "' lies inside the console's glass " + glass + ", at " + each.box());
        }
    }
}
