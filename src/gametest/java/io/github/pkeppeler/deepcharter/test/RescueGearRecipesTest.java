package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipesData;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Server GameTest for #2261: a wrecked pod is towed home, so the tow cable's recipe, and every ingredient's, is known
 * from the start and waits for no quest and no item: the cable, the lead, string from cloth, the iron from scrap, and
 * the crafting table and furnace. What the catalogue names to carry and where from start at the surface.
 */
public class RescueGearRecipesTest {
    private static final List<Identifier> RESCUE = List.of(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_cable"),
            Identifier.withDefaultNamespace("lead"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "string_from_cloth"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_iron"),
            Identifier.withDefaultNamespace("crafting_table"),
            Identifier.withDefaultNamespace("furnace"));

    @GameTest
    public void aNewPlayerAndANewCharterKnowTheRescueGear(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = MockPlayers.join(helper, "Newcomer").player();
        expectKnown(helper, server, player, "on no charter");
        found(helper, server, player);
        expectKnown(helper, server, player, "on a new charter");
        helper.succeed();
    }

    /** A charter saved before the rescue gear was known from the start holds other recipes, and gets these too. */
    @GameTest
    public void aCharterFromAnOlderSaveKnowsTheRescueGear(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = MockPlayers.join(helper, "OldHand").player();
        CharterId charter = found(helper, server, player);
        Identifier learnedBefore = Identifier.withDefaultNamespace("chest");
        KnownRecipesData.get(server).addToCharter(charter, Set.of(learnedBefore));

        expectKnown(helper, server, player, "on an old charter");
        expect(
                helper,
                KnownRecipes.knownFor(server, player.getUUID()).contains(learnedBefore),
                "what the charter had learned is kept");
        helper.succeed();
    }

    /** A tag of stones from every depth is taught by the surface's rock first, so that is what the catalogue names. */
    @GameTest
    public void theShallowestIngredientIsNamedFirst(GameTestHelper helper) {
        Map<Item, List<Item>> unlockers =
                RecipeUnlocksPayload.of(helper.getLevel().getServer()).unlockers();
        Item rock =
                BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "regolith_rock"));
        for (Item made : List.of(Items.FURNACE, Items.STONE_AXE)) {
            expect(
                    helper,
                    unlockers.getOrDefault(made, List.of()).indexOf(rock) == 0,
                    "%s should name regolith rock first, names %s",
                    made,
                    unlockers.get(made));
        }
        helper.succeed();
    }

    /** A crew that lost its pod looks on the surface, so the salvage crate is the first place named (#2261). */
    @GameTest
    public void theSalvageCrateIsTheFirstPlaceNamed(GameTestHelper helper) {
        Map<Item, List<Component>> sources =
                RecipeUnlocksPayload.of(helper.getLevel().getServer()).sources();
        for (String path : List.of("scrap_iron", "salvage_cloth")) {
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
            List<Component> places = sources.getOrDefault(item, List.of());
            expect(
                    helper,
                    !places.isEmpty() && places.getFirst().equals(SurfaceBlocks.SALVAGE_CRATE.getName()),
                    "%s should name the salvage crate first, names %s",
                    path,
                    places);
        }
        helper.succeed();
    }

    private static CharterId found(GameTestHelper helper, MinecraftServer server, ServerPlayer player) {
        expect(
                helper,
                Charters.found(
                                server,
                                player.getUUID(),
                                "Rescue " + UUID.randomUUID().toString().substring(0, 8))
                        .isEmpty(),
                "founding a charter should succeed");
        return Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow().id();
    }

    private static void expectKnown(GameTestHelper helper, MinecraftServer server, ServerPlayer player, String when) {
        for (Identifier recipe : RESCUE) {
            expect(
                    helper,
                    KnownRecipes.knownFor(server, player.getUUID()).contains(recipe),
                    "%s should be known %s, knows %s",
                    recipe,
                    when,
                    KnownRecipes.knownFor(server, player.getUUID()));
            expect(
                    helper,
                    server.getRecipeManager()
                            .byKey(ResourceKey.create(Registries.RECIPE, recipe))
                            .isPresent(),
                    "%s is loaded",
                    recipe);
        }
    }
}
