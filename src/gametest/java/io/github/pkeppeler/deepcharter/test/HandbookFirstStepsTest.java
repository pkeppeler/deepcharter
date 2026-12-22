package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import io.github.pkeppeler.deepcharter.handbook.NextStep;
import io.github.pkeppeler.deepcharter.handbook.ShiftStartLine;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2218 (ADR 0206): nothing up to the first purchase needs a crafted item, a crew part-way through
 * the old chapters keeps its steps and lands in no closed chapter, and a charter founded in a lit town is not told to
 * put the fuse in.
 */
public class HandbookFirstStepsTest {
    private static final int CHAT_TICKS = 5;

    /** The step that is the first purchase: what stands before it, and it, ask for no craft. */
    private static final String FIRST_PURCHASE = "deepcharter:handbook/every_sale_counts/buy_component";

    /** The chapters as they were before #2218, in handbook order, each with its directive paths under handbook/. */
    private static final List<List<String>> OLD_CHAPTERS = List.of(
            List.of(
                    "welcome/join_charter",
                    "welcome/gather_wood",
                    "welcome/craft_crafting_table",
                    "welcome/craft_stone_tools",
                    "welcome/gather_scrap",
                    "welcome/smelt_charcoal",
                    "welcome/smelt_iron",
                    "welcome/make_light"),
            List.of("back_online/power_town"),
            List.of("meet_the_mole/repair_mole", "meet_the_mole/board_mole"),
            List.of(
                    "fuel_is_life/refuel_mole",
                    "fuel_is_life/fly_mole",
                    "fuel_is_life/drill_down",
                    "fuel_is_life/return_to_colony"),
            List.of(
                    "every_sale_counts/haul_ore",
                    "every_sale_counts/sell_ore",
                    "every_sale_counts/buy_component",
                    "every_sale_counts/install_component"),
            List.of("seeing_below/install_scanner", "seeing_below/find_ore"),
            List.of(
                    "staying_safe/repair_hull",
                    "staying_safe/fit_hopper",
                    "staying_safe/fuse_brick",
                    "staying_safe/line_slab",
                    "staying_safe/reach_deep_claim"),
            List.of("first_breach/breach_workings"),
            List.of(
                    "company_property/find_prospector",
                    "company_property/tow_prospector",
                    "company_property/restore_prospector",
                    "company_property/reach_workings_floor"));

    private static Identifier step(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + path);
    }

    /** Every item some recipe of the server makes. */
    private static Set<Item> crafted(MinecraftServer server) {
        ContextMap context = SlotDisplayContext.fromLevel(server.overworld());
        return server.getRecipeManager().getRecipes().stream()
                .flatMap(recipe -> recipe.value().display().stream())
                .flatMap(display -> display.result().resolveForStacks(context).stream())
                .map(ItemStack::getItem)
                .collect(Collectors.toSet());
    }

    /** The items a slot of a step's targets takes. */
    private static List<Item> items(HandbookChapter.TargetSlot slot) {
        List<HandbookChapter.Choice> choices = switch (slot) {
            case HandbookChapter.Target target -> List.of(new HandbookChapter.Choice(target.item(), false));
            case HandbookChapter.AnyOf any -> any.choices();
        };
        return choices.stream().flatMap(choice -> choice.items().stream()).toList();
    }

    /** The items the advancement of {@code directive} asks a pack to hold, by id; a tag counts as none of them. */
    private static List<Item> advancementItems(Identifier directive) {
        String path = "/data/" + directive.getNamespace() + "/advancement/" + directive.getPath() + ".json";
        List<Item> items = new ArrayList<>();
        try (InputStream stream = HandbookFirstStepsTest.class.getResourceAsStream(path);
                Reader reader = new InputStreamReader(
                        Objects.requireNonNull(stream, () -> "no advancement " + path), StandardCharsets.UTF_8)) {
            JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("criteria").asMap().values().stream()
                    .map(criterion -> criterion.getAsJsonObject().getAsJsonObject("conditions"))
                    .filter(conditions -> conditions != null && conditions.has("items"))
                    .forEach(conditions -> conditions.getAsJsonArray("items").forEach(predicate -> {
                        var named = predicate.getAsJsonObject().get("items");
                        for (var id :
                                named.isJsonArray() ? named.getAsJsonArray().asList() : List.of(named)) {
                            if (!id.getAsString().startsWith("#")) {
                                items.add(BuiltInRegistries.ITEM.getValue(Identifier.parse(id.getAsString())));
                            }
                        }
                    }));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return items;
    }

    /** Whether a step that asks for these slots and this advancement's items cannot be done without a craft. */
    private static boolean needsACraft(
            List<HandbookChapter.TargetSlot> targets, List<Item> advancement, Set<Item> crafted) {
        return targets.stream().anyMatch(slot -> crafted.containsAll(items(slot)))
                || (!advancement.isEmpty() && crafted.containsAll(advancement));
    }

    @GameTest
    public void noStepUpToTheFirstPurchaseNeedsACraftedItem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Set<Item> crafted = crafted(server);
        // The check catches a torch asked for either way, so a pass below is not an empty one.
        HandbookChapter.TargetSlot torch = new HandbookChapter.Target(Identifier.withDefaultNamespace("torch"), 1);
        if (!needsACraft(List.of(torch), List.of(), crafted)
                || !needsACraft(List.of(), List.of(net.minecraft.world.item.Items.TORCH), crafted)) {
            throw helper.assertionException("a step that asks for a torch should need a craft");
        }
        boolean purchase = false;
        for (HandbookChapter chapter :
                HandbookChaptersOneToFiveTest.shipped(server).values()) {
            for (HandbookChapter.Entry entry : chapter.directives()) {
                if (needsACraft(entry.targets(), advancementItems(entry.id()), crafted)) {
                    throw helper.assertionException(
                            "%s stands before the first purchase and needs a crafted item", entry.id());
                }
                if (entry.id().toString().equals(FIRST_PURCHASE)) {
                    purchase = true;
                    break;
                }
            }
            if (purchase) {
                break;
            }
        }
        if (!purchase) {
            throw helper.assertionException("no shipped chapter lists %s", FIRST_PURCHASE);
        }
        helper.succeed();
    }

    /**
     * A crew that stopped anywhere along the old order, saved then and loaded now: it keeps every step it did, and
     * every step it could read in full (and every chapter that is left) is in no classified chapter.
     */
    @GameTest
    public void aCrewPartWayThroughTheOldChaptersKeepsItsStepsAndLandsInNoClosedChapter(GameTestHelper helper) {
        Map<String, HandbookChapter> shipped =
                HandbookChaptersOneToFiveTest.shipped(helper.getLevel().getServer());
        List<List<Identifier>> now = shipped.values().stream()
                .map(chapter -> chapter.directives().stream()
                        .map(HandbookChapter.Entry::id)
                        .toList())
                .toList();
        List<List<Identifier>> before = OLD_CHAPTERS.stream()
                .map(chapter ->
                        chapter.stream().map(HandbookFirstStepsTest::step).toList())
                .toList();
        List<Identifier> order = before.stream().flatMap(List::stream).toList();
        // The charter step is always done; chapter 6's craft step was retired before (#2195) and saves hold it.
        for (int done = 1; done <= order.size(); done++) {
            Set<Identifier> completed = new LinkedHashSet<>(order.subList(0, done));
            completed.add(step("welcome/craft_scanner"));
            CharterId charter = new CharterId(UUID.randomUUID());
            HandbookProgressData saved = new HandbookProgressData();
            completed.forEach(directive -> saved.complete(charter, directive));
            Tag tag = HandbookProgressData.CODEC
                    .encodeStart(NbtOps.INSTANCE, saved)
                    .getOrThrow();
            Set<Identifier> loaded = HandbookProgressData.CODEC
                    .parse(NbtOps.INSTANCE, tag)
                    .getOrThrow()
                    .completed(charter);
            if (!loaded.equals(completed)) {
                throw helper.assertionException("a crew should keep %s, loads %s", completed, loaded);
            }
            List<HandbookVisibility> was = HandbookVisibility.of(before, completed);
            List<HandbookVisibility> is = HandbookVisibility.of(now, loaded);
            for (int chapter = 0; chapter < before.size(); chapter++) {
                if (was.get(chapter) != HandbookVisibility.FULL) {
                    continue;
                }
                for (Identifier directive : before.get(chapter)) {
                    for (int index = 0; index < now.size(); index++) {
                        if (now.get(index).contains(directive) && is.get(index) == HandbookVisibility.CLASSIFIED) {
                            throw helper.assertionException(
                                    "with %s steps done, %s was readable and is now in closed chapter %s",
                                    done, directive, index + 1);
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * A new charter is sent the welcome that asks for the fuse in a dark town. In a lit one it is sent the lit welcome
     * and nothing else, the power-on included, though the poll that sends the power-on runs.
     */
    @GameTest
    public void aCharterFoundedInALitTownIsNotToldToPutTheFuseIn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        expectWelcome(helper, server, new TownPower(), "t01");
        expectWelcome(helper, server, TownPowers.on(), "t01_lit");
        String lit = HandbookChaptersOneToFiveTest.lang()
                .get("deepcharter.transmission.t01_lit.body")
                .getAsString();
        String page = HandbookChaptersOneToFiveTest.lang()
                .get("deepcharter.handbook.chapter.deepcharter.welcome.text.1")
                .getAsString();
        for (String text : List.of(lit, page)) {
            if (text.contains("Put") || text.contains("breaker")) {
                throw helper.assertionException("a lit town is not asked for the fuse: %s", text);
            }
        }
        helper.succeed();
    }

    /**
     * For a new crew, straight after founding, no step of chapter 1 is done before the step above it: a step the game
     * does by itself would be ticked before the player is told of it.
     */
    @GameTest
    public void noStepOfChapterOneIsDoneBeforeTheOneAboveItStraightAfterFounding(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        for (TownPower power : List.of(new TownPower(), TownPowers.on())) {
            MockPlayer founder = MockPlayers.join(helper, "Founder");
            // Everything runs inside this one tick, so no other test sees the swapped state.
            WorldData.swap(server)
                    .with(TownPower.TYPE, power)
                    .with(TransmissionData.TYPE, new TransmissionData())
                    .run(() -> {
                        try {
                            HandbookChaptersOneToFiveTest.foundCharter(helper, server, founder);
                            HandbookTriggers.creditPast(server, founder.player());
                            // The Company issues the Mole on sign-on, wherever the step for it might sit.
                            HangarEvents.ISSUED
                                    .invoker()
                                    .onIssued(server, founder.player(), helper.spawn(PodRegistry.POD, 2, 1, 2));
                            Set<Identifier> done = HandbookProgress.completedFor(
                                    server, founder.player().getUUID());
                            List<HandbookChapter.Entry> steps = Objects.requireNonNull(
                                            HandbookChaptersOneToFiveTest.shipped(server)
                                                    .get("deepcharter:welcome"))
                                    .directives();
                            for (int index = 1; index < steps.size(); index++) {
                                if (done.contains(steps.get(index).id())
                                        && !done.contains(steps.get(index - 1).id())) {
                                    throw helper.assertionException(
                                            "%s is done before %s above it",
                                            steps.get(index).id(),
                                            steps.get(index - 1).id());
                                }
                            }
                        } finally {
                            founder.leave();
                        }
                    });
        }
        helper.succeed();
    }

    private static void expectWelcome(GameTestHelper helper, MinecraftServer server, TownPower power, String welcome) {
        MockPlayer founder = MockPlayers.join(helper, "Founder");
        // Everything runs inside this one tick, so no other test sees the swapped state.
        WorldData.swap(server)
                .with(TownPower.TYPE, power)
                .with(TransmissionData.TYPE, new TransmissionData())
                .run(() -> {
                    try {
                        HandbookChaptersOneToFiveTest.foundCharter(helper, server, founder);
                        Charter charter = Charters.charterOfOrThrow(
                                        server, founder.player().getUUID())
                                .orElseThrow();
                        TransmissionTriggers.pollPower(server);
                        List<String> log = TransmissionData.get(server).progress(charter.id()).fired().stream()
                                .map(Identifier::getPath)
                                .toList();
                        if (!log.equals(List.of(welcome))) {
                            throw helper.assertionException("all a founder is sent should be %s, got %s", welcome, log);
                        }
                    } finally {
                        founder.leave();
                    }
                });
    }

    @GameTest
    public void theNextStepIsNamedInTheChapterThenAcrossChaptersThenNotAtAll(GameTestHelper helper) {
        List<List<Identifier>> chapters =
                List.of(List.of(step("a/1"), step("a/2"), step("a/3")), List.of(step("b/1"), step("b/2")));
        expectNext(helper, chapters, List.of("a/1"), "a/1", "a/2", "the next in the chapter");
        expectNext(helper, chapters, List.of("a/1", "a/2"), "a/1", "a/3", "past a step already done");
        expectNext(helper, chapters, List.of("a/1", "a/2", "a/3"), "a/3", "b/1", "into the next chapter");
        expectNext(helper, chapters, List.of("a/1", "a/3"), "a/3", "a/2", "back to one left open");
        expectNext(helper, chapters, List.of("b/1"), "b/1", "a/1", "not on into a chapter not open yet");
        expectNext(helper, chapters, List.of("a/1", "a/2", "a/3", "b/1", "b/2"), "b/2", null, "none left");
        // Two finished at once name the same step, so they share one popup.
        expectNext(helper, chapters, List.of("a/1", "a/2"), "a/1", "a/3", "the first of two");
        expectNext(helper, chapters, List.of("a/1", "a/2"), "a/2", "a/3", "the second of two");
        helper.succeed();
    }

    private static void expectNext(
            GameTestHelper helper,
            List<List<Identifier>> chapters,
            List<String> completed,
            String finished,
            @Nullable String expected,
            String what) {
        Optional<Identifier> next = NextStep.after(
                chapters,
                completed.stream().map(HandbookFirstStepsTest::step).collect(Collectors.toSet()),
                step(finished));
        Optional<Identifier> wanted = Optional.ofNullable(expected).map(HandbookFirstStepsTest::step);
        if (!next.equals(wanted)) {
            throw helper.assertionException("%s: after %s should name %s, named %s", what, finished, wanted, next);
        }
    }

    /** The line that says where to go is sent in the office to a player on no charter, and nowhere else. */
    @GameTest
    public void theShiftStartLineIsSentOnceInTheOfficeAndOnlyWithoutACharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos office = Colony.anchor(server, ColonyAnchor.CONTINUITY_OFFICE)
                .orElseThrow(() -> helper.assertionException("the colony was not built"));
        MockPlayer player = MockPlayers.join(helper, "Newcomer");
        // A mock reads its chat on its own tick, so each count is waited for or given time to arrive.
        helper.startSequence()
                .thenExecute(() -> ShiftStartLine.greet(server, player.player()))
                .thenIdle(CHAT_TICKS)
                .thenExecute(() -> {
                    expectLines(helper, player, 0, "away from the office");
                    player.teleportTo(server.overworld(), Vec3.atBottomCenterOf(office), 0f, 0f);
                    ShiftStartLine.greet(server, player.player());
                })
                .thenWaitUntil(() -> expectLines(helper, player, 1, "in the office"))
                .thenExecute(() -> {
                    HandbookChaptersOneToFiveTest.foundCharter(helper, server, player);
                    ShiftStartLine.greet(server, player.player());
                })
                .thenIdle(CHAT_TICKS)
                .thenExecute(() -> {
                    expectLines(helper, player, 1, "once on a charter");
                    player.leave();
                })
                .thenSucceed();
    }

    private static void expectLines(GameTestHelper helper, MockPlayer player, long expected, String where) {
        long said = player.chatMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("deepcharter.handbook.shift_start"))
                .count();
        if (said != expected) {
            throw helper.assertionException(
                    "%s the line should have been sent %s times, was %s", where, expected, said);
        }
    }
}
