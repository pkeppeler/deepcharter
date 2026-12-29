package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.PartsCatalogue;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeUnlocks;
import io.github.pkeppeler.deepcharter.client.theme.CatalogueLook;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #1955: the parts catalogue never stops at an unexplained dead end. With the pale stalk sign's
 * recipe known and no fungal stalk ever carried, a real click on the planks in that recipe opens the planks, whose
 * recipe the charter does not know yet: the console says to carry fungal stalk and shows it, and a click on the stalk
 * follows the chain to its end, an item no recipe makes, and says so. Salvage cloth, which no recipe makes either, has
 * a second line naming the salvage crate it is found in (#1984). Every line sits inside the console's glass; the widest
 * lines keep their cell at the narrowest window; a recipe only its result teaches says to carry one. Once a stalk is
 * carried, the planks' recipe is there, as the line promised.
 */
public class CatalogueUnlockClientTest implements FabricClientGameTest {
    private static final Item STALK_SIGN = item("stalk_sign");
    private static final Item STALK_PLANKS = item("stalk_planks");
    private static final Item FUNGAL_STALK = item("fungal_stalk");
    private static final Item SALVAGE_CLOTH = item("salvage_cloth");
    /** The last slot of the main inventory, clear of what a new player is given. */
    private static final int SLOT = 35;
    /** The narrowest window the panels draw in (PartsCatalogueClientTest checks it is the edge). */
    private static final int NARROWEST = 425;
    /** How many of the widest unlock lines are looked up. */
    private static final int LONGEST_CHECKED = 3;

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
                            + BuiltInRegistries.ITEM.getKey(STALK_SIGN));
            ClientWait.until(
                    context,
                    "the pale stalk sign's recipe, taught by holding one",
                    client -> !known(client).recipesFor(STALK_SIGN).isEmpty());
            require(
                    context.computeOnClient(client -> known(client).recipesFor(Items.STICK))
                            .isEmpty(),
                    "no planks carried yet, so the charter knows no stick recipe: this test needs it unknown");
            context.runOnClient(client -> CatalogueScreens.resetState());

            context.setScreen(() -> new RecipeConsoleScreen(null, STALK_SIGN, CatalogueState.Mode.RECIPES));
            ClientWait.screen(context, RecipeConsoleScreen.class);
            RecipeConsoleScreen console = context.computeOnClient(
                    client -> (RecipeConsoleScreen) Objects.requireNonNull(client.gui.screen()));
            context.waitTicks(2);

            clickOn(context, console, STALK_PLANKS, "the planks in the sign's recipe");
            requireLookup(context, console, STALK_PLANKS);
            requireSays(
                    context,
                    console,
                    carryLine(context, FUNGAL_STALK),
                    "the planks' unknown recipe says what unlocks it");

            clickOn(context, console, FUNGAL_STALK, "the stalk under the planks' unlock line");
            requireLookup(context, console, FUNGAL_STALK);
            requireSays(
                    context,
                    console,
                    Component.translatable("deepcharter.catalogue.none.crafted").getString(),
                    "a stalk, which no recipe makes, says so: the chain ends explained");

            context.setScreen(() -> new RecipeConsoleScreen(null, SALVAGE_CLOTH, CatalogueState.Mode.RECIPES));
            ClientWait.screen(context, RecipeConsoleScreen.class);
            RecipeConsoleScreen cloth = context.computeOnClient(
                    client -> (RecipeConsoleScreen) Objects.requireNonNull(client.gui.screen()));
            context.waitTicks(2);
            List<Component> clothPlaces = context.computeOnClient(client -> places(client));
            String crate = context.computeOnClient(
                    client -> SurfaceBlocks.SALVAGE_CRATE.getName().getString().toUpperCase(Locale.ROOT));
            String fromLine = context.computeOnClient(client -> CatalogueScene.fromLine(clothPlaces));
            require(
                    fromLine.contains(crate),
                    "salvage cloth's places name the " + crate + ", the line is '" + fromLine + "'");
            requireSays(context, cloth, fromLine, "under NOT CRAFTED, a second line says where cloth is found (#1984)");

            context.setScreen(() -> null);
            salvageTimberIsPlacedWhetherItsRecipeIsKnownOrNot(context, singleplayer);
            theLongestLinesKeepTheirCell(context);
            theLongestSourceLinesFit(context);
            aRecipeOnlyItsResultTeachesSaysToCarryOne(context);
            anUnlockerWithoutAPlaceIsStillNamed(context);
            singleplayer.getServer().runCommand("give @p deepcharter:fungal_stalk 1");
            ClientWait.until(
                    context,
                    "the planks' recipe, once a stalk is carried, as the line promised",
                    client -> !known(client).recipesFor(STALK_PLANKS).isEmpty());
        }
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("deepcharter", path));
    }

    private static PartsCatalogue known(Minecraft client) {
        return PartsCatalogue.of(
                ClientSession.player(client).getRecipeBook(),
                SlotDisplayContext.fromLevel(Objects.requireNonNull(client.level)));
    }

    private static String carryLine(ClientGameTestContext context, Item item) {
        return context.computeOnClient(client -> CatalogueScene.carryLine(item));
    }

    /**
     * #2443: salvage timber is cut from a beam, which stands in the mine alone, and lies in the first crate. A crew
     * that holds neither reads the crate and no beam, and one that knows the recipe reads both. Oak planks, which only
     * a crew of an older world meets, have a recipe the server does not name, so they do not read "not crafted".
     */
    private static void salvageTimberIsPlacedWhetherItsRecipeIsKnownOrNot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Item timber = SurfaceBlocks.SALVAGE_TIMBER.asItem();
        Item beam = SurfaceBlocks.TIMBER_BEAM.asItem();
        String from = context.computeOnClient(
                client -> CatalogueScene.fromLine(RecipeUnlocks.sent().sources().getOrDefault(timber, List.of())));
        String crate = context.computeOnClient(
                client -> SurfaceBlocks.SALVAGE_CRATE.getName().getString().toUpperCase(Locale.ROOT));
        // The boat it makes is vanilla's dark oak boat under a name of ours, afloat too: the chest's screen takes that.
        for (Component name : List.of(
                new ItemStack(Items.DARK_OAK_BOAT).getHoverName(), EntityTypes.DARK_OAK_BOAT.getDescription())) {
            require(name.getString().equals("Salvage Boat"), "the boat is named " + name.getString());
        }
        for (Component name : List.of(
                new ItemStack(Items.DARK_OAK_CHEST_BOAT).getHoverName(),
                EntityTypes.DARK_OAK_CHEST_BOAT.getDescription())) {
            require(name.getString().equals("Salvage Boat with Chest"), "the chest boat is named " + name.getString());
        }
        require(from.contains(crate), "salvage timber's line names the " + crate + ", is '" + from + "'");

        RecipeConsoleScreen unknown = consoleOn(context, timber);
        requireSays(context, unknown, from, "a crew that holds nothing reads where the timber lies");
        require(!shows(context, unknown, beam), "and no beam to carry");

        RecipeConsoleScreen oak = consoleOn(context, Items.OAK_PLANKS);
        requireSays(
                context,
                oak,
                context.computeOnClient(client -> Component.translatable("deepcharter.catalogue.none.recipes")
                        .getString()),
                "oak planks have a recipe that is not known");

        singleplayer.getServer().runCommand("give @p deepcharter:timber_beam 1");
        ClientWait.until(
                context,
                "the timber's recipe, once a beam is carried",
                client -> !known(client).recipesFor(timber).isEmpty());
        RecipeConsoleScreen taught = consoleOn(context, timber);
        requireSays(context, taught, from, "a crew that knows the recipe still reads where the timber lies");
        require(shows(context, taught, beam), "beside the beam it is cut from");
        requireSays(context, taught, "1/1", "and how many of the one beam it takes the crew holds");
        context.setScreen(() -> null);
    }

    private static RecipeConsoleScreen consoleOn(ClientGameTestContext context, Item item) {
        context.setScreen(() -> new RecipeConsoleScreen(null, item, CatalogueState.Mode.RECIPES));
        ClientWait.screen(context, RecipeConsoleScreen.class);
        context.waitTicks(2);
        return context.computeOnClient(client -> (RecipeConsoleScreen) Objects.requireNonNull(client.gui.screen()));
    }

    private static boolean shows(ClientGameTestContext context, RecipeConsoleScreen console, Item item) {
        Rect glass = CatalogueScene.centredConsole(context, console).glass();
        return context.computeOnClient(client -> find(console, glass, item) != null);
    }

    /**
     * On the inventory panel at its narrowest and shortest window, the longest unlock lines this world can show still
     * leave room for the unlocker's cell, so the click chain never breaks on a long name.
     */
    private static void theLongestLinesKeepTheirCell(ClientGameTestContext context) {
        CatalogueScene.openInventory(context);
        CataloguePanel panel = CatalogueScene.panel(context);
        Screen screen = Objects.requireNonNull(context.computeOnClient(client -> client.gui.screen()));
        int shortest = CatalogueLayout.shortest(CatalogueLook.current(), CatalogueLayout.EffectRow.ICONS);
        context.runOnClient(client -> screen.resize(NARROWEST, shortest));
        context.waitTicks(2);
        require(
                context.computeOnClient(client -> panel.layout()) != null,
                "the panels draw at " + NARROWEST + " by " + shortest);
        List<Map.Entry<Item, Item>> longest = context.computeOnClient(client -> longestCarryLines(client, panel));
        require(!longest.isEmpty(), "this world has recipes the charter does not know yet, each with an unlocker");
        for (Map.Entry<Item, Item> each : longest) {
            context.runOnClient(
                    client -> panel.state().look(panel.catalogue(), each.getKey(), CatalogueState.Mode.RECIPES));
            context.waitTicks(1);
            require(
                    CatalogueScene.consoleShows(context, panel, each.getValue()),
                    "'" + carryLine(context, each.getValue()) + "', for " + each.getKey()
                            + ", keeps its cell at the narrowest window");
        }
        context.setScreen(() -> null);
    }

    private static List<Component> places(Minecraft client) {
        return RecipeUnlocks.of(SALVAGE_CLOTH, known(client)) instanceof RecipeUnlocks.Unlock.NotCrafted(var places)
                ? places
                : List.of();
    }

    /**
     * #1984: on the inventory panel at its narrowest and shortest window, the widest lines naming where an item is
     * found keep every word inside the recipe glass, above the card's bottom.
     */
    private static void theLongestSourceLinesFit(ClientGameTestContext context) {
        CatalogueScene.openInventory(context);
        CataloguePanel panel = CatalogueScene.panel(context);
        Screen screen = Objects.requireNonNull(context.computeOnClient(client -> client.gui.screen()));
        int shortest = CatalogueLayout.shortest(CatalogueLook.current(), CatalogueLayout.EffectRow.ICONS);
        context.runOnClient(client -> screen.resize(NARROWEST, shortest));
        context.waitTicks(2);
        List<Map.Entry<Item, String>> longest =
                context.computeOnClient(client -> RecipeUnlocks.sent().sources().entrySet().stream()
                        .map(each -> Map.entry(each.getKey(), CatalogueScene.fromLine(each.getValue())))
                        .sorted(Comparator.comparingInt(
                                        (Map.Entry<Item, String> each) -> client.font.width(each.getValue()))
                                .reversed())
                        .limit(LONGEST_CHECKED)
                        .toList());
        require(!longest.isEmpty(), "the server names where some item no recipe makes is found");
        for (Map.Entry<Item, String> each : longest) {
            context.runOnClient(
                    client -> panel.state().look(panel.catalogue(), each.getKey(), CatalogueState.Mode.RECIPES));
            context.waitTicks(1);
            CatalogueLayout layout = Objects.requireNonNull(context.computeOnClient(client -> panel.layout()));
            CatalogueScene.parkCursor(context, layout);
            List<DrawnText.Drawn> drawn = context.computeOnClient(client -> DrawnText.atCursor(screen));
            String joined =
                    String.join(" ", drawn.stream().map(DrawnText.Drawn::text).toList());
            require(joined.contains(each.getValue()), "'" + each.getValue() + "' is drawn, drew " + joined);
            Rect glass = layout.recipeGlass();
            for (DrawnText.Drawn piece : drawn) {
                if (piece.box().x() < glass.x()
                        || piece.box().y() < glass.y()
                        || !each.getValue().contains(piece.text())) {
                    // Text outside the recipe panel, or not the line: the catalogue grid, the title, the legends.
                    continue;
                }
                require(
                        piece.box().right() <= glass.right()
                                && piece.box().bottom() <= layout.card().needBottom(),
                        "'" + piece.shortText() + "', for " + each.getKey()
                                + ", fits the card at the narrowest window: " + piece.box() + " in " + glass + " above "
                                + layout.card().needBottom());
            }
        }
        context.setScreen(() -> null);
    }

    /** The items whose unlock line is widest, each with the item it names, widest first. */
    private static List<Map.Entry<Item, Item>> longestCarryLines(Minecraft client, CataloguePanel panel) {
        PartsCatalogue catalogue = panel.catalogue();
        return RecipeUnlocks.sent().unlockers().keySet().stream()
                .filter(item -> ObtainableItems.isObtainable(new ItemStack(item))
                        && catalogue.recipesFor(item).isEmpty())
                .<Map.Entry<Item, Item>>mapMulti((item, out) -> {
                    if (RecipeUnlocks.of(item, catalogue) instanceof RecipeUnlocks.Unlock.Carry carry) {
                        out.accept(Map.entry(item, carry.item()));
                    }
                })
                .sorted(Comparator.comparingInt((Map.Entry<Item, Item> each) ->
                                client.font.width(CatalogueScene.carryLine(each.getValue())))
                        .reversed())
                .limit(LONGEST_CHECKED)
                .toList();
    }

    /**
     * A recipe only its own result teaches (no shipped recipe is one, so a made-up map stands in) says to carry one,
     * not that none is known.
     */
    private static void aRecipeOnlyItsResultTeachesSaysToCarryOne(ClientGameTestContext context) {
        RecipeUnlocksPayload shipped = context.computeOnClient(client -> RecipeUnlocks.sent());
        try {
            context.runOnClient(client ->
                    RecipeUnlocks.set(new RecipeUnlocksPayload(Map.of(Items.DIAMOND_SWORD, List.of()), Map.of())));
            context.setScreen(() -> new RecipeConsoleScreen(null, Items.DIAMOND_SWORD, CatalogueState.Mode.RECIPES));
            ClientWait.screen(context, RecipeConsoleScreen.class);
            RecipeConsoleScreen console = context.computeOnClient(
                    client -> (RecipeConsoleScreen) Objects.requireNonNull(client.gui.screen()));
            context.waitTicks(2);
            requireSays(
                    context,
                    console,
                    context.computeOnClient(
                            client -> Component.translatable("deepcharter.catalogue.unlock.carry_itself")
                                    .getString()),
                    "a recipe only its result teaches says to carry one");
        } finally {
            context.runOnClient(client -> RecipeUnlocks.set(shipped));
            context.setScreen(() -> null);
        }
    }

    /**
     * #2770: a block that only drops itself has no place the server names, and is still carried: the server names only
     * unlockers a player can get. So a crew that knows no recipe reads no dead end for anything with an unlocker, and
     * the furnace names a rock.
     */
    private static void anUnlockerWithoutAPlaceIsStillNamed(ClientGameTestContext context) {
        List<Item> deadEnds = context.computeOnClient(client -> {
            PartsCatalogue nothing = emptyCatalogue(client);
            return RecipeUnlocks.sent().unlockers().entrySet().stream()
                    .filter(each -> !each.getValue().isEmpty())
                    .map(Map.Entry::getKey)
                    .filter(item -> !RecipeUnlocks.sent().sources().containsKey(item))
                    .filter(item -> RecipeUnlocks.of(item, nothing) instanceof RecipeUnlocks.Unlock.Found)
                    .toList();
        });
        require(deadEnds.isEmpty(), deadEnds.size() + " items with an unlocker read NO KNOWN RECIPE: " + deadEnds);
        RecipeUnlocks.Unlock furnace =
                context.computeOnClient(client -> RecipeUnlocks.of(Items.FURNACE, emptyCatalogue(client)));
        require(
                furnace instanceof RecipeUnlocks.Unlock.Carry(Item rock)
                        && new ItemStack(rock).is(ItemTags.STONE_CRAFTING_MATERIALS),
                "the furnace names a rock to carry, not " + furnace);
    }

    private static PartsCatalogue emptyCatalogue(Minecraft client) {
        return PartsCatalogue.of(
                new ClientRecipeBook(), SlotDisplayContext.fromLevel(Objects.requireNonNull(client.level)));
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
