package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipesData;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server GameTest for #2261: a wrecked pod is towed home, so the tow cable's recipe, and every ingredient's, is known
 * from the start and waits for no quest and no item: the cable, the lead, string from cloth and the iron from scrap.
 */
public class RescueGearRecipesTest {
    private static final List<Identifier> RESCUE = List.of(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_cable"),
            Identifier.withDefaultNamespace("lead"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "string_from_cloth"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_iron"));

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
