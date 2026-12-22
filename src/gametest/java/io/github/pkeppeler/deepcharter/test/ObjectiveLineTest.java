package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for the objective line (#2202, ADR 0208): a new player's path from sign-on to the first upgrade, each
 * line true for the state the world is in and pointing where it should, and the gate on what a player must read before
 * the first dig.
 */
public class ObjectiveLineTest {
    /** The most words a player must read before the first dig. */
    private static final int MOST_WORDS_BEFORE_THE_DIG = 150;

    /**
     * What a player must read before the first dig: the transmissions that hold the screen, the chat that comes with the
     * Mole, the lines of the steps up to the dig and the hints on the blocks they use. Screens the player opens to do a
     * step (the contract terminal's) are not counted.
     */
    private static final List<String> BEFORE_THE_DIG = List.of(
            "deepcharter.transmission.t01.body",
            "deepcharter.transmission.t02.body",
            "deepcharter.transmission.t06.body",
            "deepcharter.hangar.issued",
            "deepcharter.hangar.spare_fuel",
            "deepcharter.objective.welcome.join_charter",
            "deepcharter.objective.fuse.take",
            "deepcharter.objective.back_online.power_town",
            "deepcharter.objective.mole.board",
            "deepcharter.objective.fuel_is_life.fly_mole",
            "deepcharter.objective.fuel_is_life.drill_down",
            "hint.deepcharter.right_click_use",
            "hint.deepcharter.take_fuse",
            "hint.deepcharter.put_fuse");

    private static Identifier step(String path) {
        return HandbookFirstStepsTest.step(path);
    }

    /** The line of {@code player}: its key under {@code deepcharter.objective.}, and where it points. */
    private static void expect(
            GameTestHelper helper,
            MinecraftServer server,
            MockPlayer player,
            String key,
            @Nullable BlockPos target,
            String when) {
        ObjectiveLine line = ObjectiveLine.of(server, player.player())
                .orElseThrow(() -> helper.assertionException("%s: there should be a line", when));
        String got = line.text().getContents() instanceof TranslatableContents contents
                ? contents.getKey()
                : line.text().getString();
        if (!got.equals("deepcharter.objective." + key)) {
            throw helper.assertionException("%s: the line should be %s, is %s", when, key, got);
        }
        Optional<BlockPos> wanted = Optional.ofNullable(target);
        if (target != null && !line.target().equals(wanted)) {
            throw helper.assertionException("%s: should point at %s, points at %s", when, wanted, line.target());
        }
    }

    /** Marks the test pack's sample chapter done: it stands before chapter 1 and is no step of the game's. */
    private static void sampleDone(
            MinecraftServer server, Charter charter, HandbookProgressData progress) {
        HandbookChapters.all(server).stream()
                .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                .flatMap(chapter -> chapter.value().directives().stream())
                .forEach(entry -> progress.complete(charter.id(), entry.id()));
    }

    private static BlockPos anchor(GameTestHelper helper, MinecraftServer server, ColonyAnchor anchor) {
        return Colony.anchor(server, anchor)
                .orElseThrow(() -> helper.assertionException("the colony was not built"));
    }

    @GameTest
    public void aNewPlayersLineFollowsTheStateOfTheWorldFromSignOnToTheFirstUpgrade(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer founder = MockPlayers.join(helper, "Founder");
        MockPlayer mate = MockPlayers.join(helper, "Mate");
        PodEntity pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
        // Everything runs inside this one tick, so no other test sees the swapped state.
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(TransmissionData.TYPE, new TransmissionData())
                .run(() -> {
                    try {
                        expect(
                                helper,
                                server,
                                founder,
                                "welcome.join_charter",
                                anchor(helper, server, ColonyAnchor.CONTRACT_TERMINAL),
                                "on no charter");
                        HandbookChaptersOneToFiveTest.foundCharter(helper, server, founder);
                        Charter charter = Charters.charterOfOrThrow(
                                        server, founder.player().getUUID())
                                .orElseThrow();
                        HandbookProgressData progress = HandbookProgressData.get(server);

                        sampleDone(server, charter, progress);
                        expect(helper, server, founder, "fuse.take", null, "a dark town, no fuse in hand");
                        founder.player().getInventory().add(new ItemStack(TownFuse.ITEM));
                        expect(helper, server, founder, "back_online.power_town", null, "a fuse in hand");
                        founder.player().getInventory().clearContent();
                        progress.complete(charter.id(), step("back_online/power_town"));

                        // No Mole yet: the hangar, not a pod that does not exist.
                        expect(
                                helper,
                                server,
                                founder,
                                "mole.get",
                                anchor(helper, server, ColonyAnchor.HANGAR),
                                "on foot with no Mole");

                        founder.player().startRiding(pod);
                        progress.complete(charter.id(), step("meet_the_mole/board_mole"));
                        expect(helper, server, founder, "fuel_is_life.fly_mole", null, "seated");
                        progress.complete(charter.id(), step("fuel_is_life/fly_mole"));
                        expect(helper, server, founder, "fuel_is_life.drill_down", null, "seated, not yet dug");
                        progress.complete(charter.id(), step("fuel_is_life/drill_down"));
                        expect(helper, server, founder, "fuel_is_life.return_to_colony", null, "ore aboard");
                        progress.complete(charter.id(), step("fuel_is_life/return_to_colony"));
                        // Back with nothing to sell: the dig again, not a sale of nothing.
                        expect(helper, server, founder, "fuel_is_life.drill_down", null, "an empty bay");
                        founder.player()
                                .getInventory()
                                .add(io.github.pkeppeler.deepcharter.ore.OreRegistry.stack(
                                        io.github.pkeppeler.deepcharter.ore.OreType.IRONIUM));
                        expect(
                                helper,
                                server,
                                founder,
                                "every_sale_counts.sell_ore",
                                anchor(helper, server, ColonyAnchor.ORE_PROCESSOR),
                                "ore in the pack");
                        progress.complete(charter.id(), step("every_sale_counts/sell_ore"));
                        expect(helper, server, founder, "sell_more", null, "ore in the pack and an empty account");
                        founder.player().getInventory().clearContent();
                        expect(helper, server, founder, "fuel_is_life.drill_down", null, "no money and no ore");

                        // A crewmate has the charter's progress, and no Mole yet: told where one is.
                        Charters.signOn(server, mate.player().getUUID(), charter.id());
                        expect(helper, server, mate, "mole.get", null, "a crewmate on foot");
                    } finally {
                        founder.player().stopRiding();
                        founder.leave();
                        mate.leave();
                    }
                });
        helper.succeed();
    }

    /** In a town already lit, a founder is never asked for a fuse. */
    @GameTest
    public void aFounderInALitTownIsSentToTheirMole(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer founder = MockPlayers.join(helper, "Founder");
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(TransmissionData.TYPE, new TransmissionData())
                .run(() -> {
                    try {
                        HandbookChaptersOneToFiveTest.foundCharter(helper, server, founder);
                        Charter charter = Charters.charterOfOrThrow(
                                        server, founder.player().getUUID())
                                .orElseThrow();
                        HandbookProgressData progress = HandbookProgressData.get(server);
                        sampleDone(server, charter, progress);
                        progress.complete(charter.id(), step("back_online/power_town"));
                        expect(helper, server, founder, "mole.get", null, "a lit town");
                    } finally {
                        founder.leave();
                    }
                });
        helper.succeed();
    }

    /** Every step a chapter lists has a line, and the lines and hints up to the first dig stay under the word budget. */
    @GameTest
    public void everyStepHasALineAndTheTextBeforeTheDigIsShort(GameTestHelper helper) {
        JsonObject lang = HandbookChaptersOneToFiveTest.lang();
        for (HandbookChapter chapter :
                HandbookChaptersOneToFiveTest.shipped(helper.getLevel().getServer())
                        .values()) {
            for (HandbookChapter.Entry entry : chapter.directives()) {
                String key = "deepcharter.objective."
                        + entry.id().getPath().replaceFirst("^handbook/", "").replace('/', '.');
                if (!lang.has(key)) {
                    throw helper.assertionException("%s has no objective line %s", entry.id(), key);
                }
            }
        }
        int words = BEFORE_THE_DIG.stream()
                .mapToInt(key -> lang.get(key).getAsString().trim().split("\\s+").length)
                .sum();
        if (words > MOST_WORDS_BEFORE_THE_DIG) {
            throw helper.assertionException(
                    "a player must read %s words before the first dig, the most is %s",
                    words, MOST_WORDS_BEFORE_THE_DIG);
        }
        helper.succeed();
    }
}
