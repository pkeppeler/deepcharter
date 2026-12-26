package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTest for #1962: the parts catalogue never stops at an unexplained dead end. What a charter knows is
 * measured, not modelled: {@link KnownRecipes#knownFor} is read for a fresh player carrying each obtainable item in
 * turn, and for a charter on each handbook step with nothing held, with every earlier step's recipes added, as known
 * recipes are never forgotten. In each such state, every ingredient of every known recipe that a recipe of its own
 * makes is either known in that state too, or the catalogue is sent a line naming an item to carry that teaches its
 * recipe (#1955). A line that says only to carry the item itself is a dead end, and so is a line none of whose
 * named items teaches a recipe that makes the ingredient when carried, as its carrying probe measures less what an
 * empty-handed player on no charter knows (#2073).
 */
public class RecipeIngredientUnlockTest {
    /** Probes joined at once: few enough that the joins stay cheap, enough that the walk takes a few polls. */
    private static final int BATCH = 64;

    /** Ticks from a probe's join to its read: one discovery poll, and a tick either side. */
    private static final int SETTLE_TICKS = HandbookTuning.DEFAULT.progressPollTicks() + 2;

    private static final String CARRYING = "carrying only ";

    /** The baseline probe: what a carrier knows without carrying, from the step it sits on. */
    private static final String EMPTY_HANDED = "on no charter holding nothing";

    // About 100 ticks today: one poll per batch of probes.
    @GameTest(maxTicks = 400)
    public void everyIngredientOfAKnowableRecipeIsKnownOrHasAnUnlockLine(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<Probe> probes = new ArrayList<>();
        BuiltInRegistries.ITEM.stream()
                .filter(item -> item != Items.AIR && ObtainableItems.isObtainable(new ItemStack(item)))
                .sorted(Comparator.comparing(item -> id(item).toString()))
                .forEach(item -> probes.add(carrying(item)));
        probes.add(emptyHanded());
        List<Identifier> steps = HandbookChapters.all(server).stream()
                .flatMap(chapter -> chapter.value().directives().stream())
                .map(HandbookChapter.Entry::id)
                .toList();
        for (int k = 0; k < steps.size(); k++) {
            probes.add(onStep(steps, k));
        }
        measure(helper, probes, 0, new LinkedHashMap<>(), measured -> {
            List<State> states = states(measured, steps);
            Recipes recipes = Recipes.of(server);
            Carried carried = Carried.of(measured);
            Map<Item, List<Item>> unlockers = RecipeUnlocksPayload.of(server).unlockers();
            List<String> deadEnds = recipes.deadEnds(states, carried, unlockers);
            expect(
                    helper,
                    deadEnds.isEmpty(),
                    "%s ingredient(s) of a knowable recipe can have an unknown recipe and no unlock line that teaches"
                            + " it; give each a line naming an item whose carry teaches it, or make its recipe"
                            + " known whenever the outer one is (a case that needs a design call gets a tested"
                            + " exemption here, with its issue):%n%s",
                    deadEnds.size(),
                    String.join("\n", deadEnds));

            // The gate bites: without the pump motor's unlock line, the motor in the outpost kit is a
            // dead end (#1955). The lead no longer serves: everyone knows it (#2261).
            Map<Item, List<Item>> withoutMotor = new HashMap<>(unlockers);
            withoutMotor.remove(TerminalParts.PUMP_MOTOR);
            List<String> mutated = recipes.deadEnds(states, carried, withoutMotor);
            expect(
                    helper,
                    mutated.stream()
                            .anyMatch(line ->
                                    line.startsWith("deepcharter:outpost_kit asks for deepcharter:pump_motor,")),
                    "without the pump motor's unlock line the gate should name the outpost kit and the motor. If the motor's"
                            + " recipe is now known whenever the outpost kit's is, point this check at another"
                            + " ingredient; otherwise the gate no longer bites. Got:%n%s",
                    String.join("\n", mutated));

            // The gate checks the line it trusts: a motor line naming an item whose carry teaches no motor recipe is
            // a dead end, named with that item (#2073).
            Item noTeacher = BuiltInRegistries.ITEM.stream()
                    .filter(item ->
                            item != TerminalParts.PUMP_MOTOR && ObtainableItems.isObtainable(new ItemStack(item)))
                    .filter(item -> !recipes.teaches(carried, item, TerminalParts.PUMP_MOTOR))
                    .min(Comparator.comparing(item -> id(item).toString()))
                    .orElseThrow(() -> new IllegalStateException(
                            "no obtainable item but the pump motor has a carrying probe that teaches no motor recipe"));
            Map<Item, List<Item>> falseMotor = new HashMap<>(unlockers);
            falseMotor.put(TerminalParts.PUMP_MOTOR, List.of(noTeacher));
            expectNamesFalseLine(helper, recipes.deadEnds(states, carried, falseMotor), noTeacher, "");

            // A carry is not credited with what the carrier's step teaches: with the motor's recipe planted in the
            // baseline and in that item's carry, as if the first step asked for a motor, the line is still false.
            Set<Identifier> motorRecipes = recipes.producing().getOrDefault(TerminalParts.PUMP_MOTOR, Set.of());
            Carried planted = carried.plant(noTeacher, motorRecipes);
            expectNamesFalseLine(
                    helper,
                    recipes.deadEnds(states, planted, falseMotor),
                    noTeacher,
                    " even with the pump motor's recipe in the empty-handed baseline");
            helper.succeed();
        });
    }

    private static void expectNamesFalseLine(GameTestHelper helper, List<String> deadEnds, Item named, String when) {
        expect(
                helper,
                deadEnds.stream()
                        .anyMatch(line -> line.startsWith("deepcharter:outpost_kit asks for deepcharter:pump_motor,")
                                && line.contains("the catalogue names [" + id(named) + "]")),
                "with the pump motor's unlock line naming only %s, whose carry teaches no motor recipe, the gate should name"
                        + " the outpost kit, the motor and %s%s. Got:%n%s",
                id(named),
                id(named),
                when,
                String.join("\n", deadEnds));
    }

    private static Identifier id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    private static String stepLabel(Identifier step) {
        return "on step " + step + " holding nothing";
    }

    /** A way into a known-recipes state: its name, and its setup, which returns the player to read. */
    private record Probe(String label, Function<GameTestHelper, Joined> join) {}

    /**
     * A joined probe player, and for a step probe its charter and the step that must still be current when read, or
     * null when the charter is past it already: founding completes the first step, so no charter sits on it, and the
     * carrying probes, on no charter, measure what comes before it.
     */
    private record Joined(
            MockPlayer mock,
            @Nullable CharterId charter,
            @Nullable Identifier step) {}

    /** A measured state: what a charter or player knows, and how they came to. */
    private record State(String label, Set<Identifier> known) {}

    /** What each carrying probe knows, by its label, and what the empty-handed baseline probe knows. */
    private record Carried(Map<String, Set<Identifier>> byLabel, Set<Identifier> baseline) {
        static Carried of(Map<String, Set<Identifier>> measured) {
            return new Carried(measured, measured.getOrDefault(EMPTY_HANDED, Set.of()));
        }

        /**
         * What carrying only {@code item} adds to the baseline. An item with no probe is not obtainable and adds
         * nothing.
         */
        Set<Identifier> taught(Item item) {
            Set<Identifier> taught = new HashSet<>(byLabel.getOrDefault(CARRYING + id(item), Set.of()));
            taught.removeAll(baseline);
            return taught;
        }

        /** This measurement with {@code recipes} added to the baseline and to the carry of {@code item}. */
        Carried plant(Item item, Set<Identifier> recipes) {
            String label = CARRYING + id(item);
            Map<String, Set<Identifier>> planted = new HashMap<>(byLabel);
            planted.merge(label, recipes, (known, added) -> {
                Set<Identifier> both = new HashSet<>(known);
                both.addAll(added);
                return both;
            });
            Set<Identifier> baseline = new HashSet<>(this.baseline);
            baseline.addAll(recipes);
            return new Carried(planted, baseline);
        }
    }

    private static Probe carrying(Item item) {
        return new Probe(CARRYING + id(item), helper -> {
            MockPlayer mock = MockPlayers.join(helper, "Carrier");
            mock.player().getInventory().add(new ItemStack(item));
            return new Joined(mock, null, null);
        });
    }

    /** A player on no charter holding nothing: the baseline each carrying probe's set is read against. */
    private static Probe emptyHanded() {
        return new Probe(EMPTY_HANDED, helper -> new Joined(MockPlayers.join(helper, "Carrier"), null, null));
    }

    /** A charter whose earlier steps are done, so {@code steps.get(k)} is current, with nothing held. */
    private static Probe onStep(List<Identifier> steps, int k) {
        Identifier step = steps.get(k);
        return new Probe(stepLabel(step), helper -> {
            MinecraftServer server = helper.getLevel().getServer();
            MockPlayer mock = MockPlayers.join(helper, "Stepper");
            CharterId charter = TestCharters.found(helper, server, mock.player());
            steps.subList(0, k).forEach(done -> HandbookProgressData.get(server).complete(charter, done));
            boolean past = HandbookProgressData.get(server).completed(charter).contains(step);
            return new Joined(mock, charter, past ? null : step);
        });
    }

    /**
     * Joins the probes from {@code from} on, {@link #BATCH} at a time, reads what each knows after a discovery poll,
     * and hands every probe's set to {@code done} once the last is read.
     */
    private static void measure(
            GameTestHelper helper,
            List<Probe> probes,
            int from,
            Map<String, Set<Identifier>> measured,
            Consumer<Map<String, Set<Identifier>>> done) {
        if (from >= probes.size()) {
            done.accept(measured);
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        List<Probe> batch = probes.subList(from, Math.min(from + BATCH, probes.size()));
        Map<Probe, Joined> joined = new LinkedHashMap<>();
        batch.forEach(probe -> joined.put(probe, probe.join().apply(helper)));
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            joined.forEach((probe, probed) -> {
                CharterId charter = probed.charter();
                if (charter != null && probed.step() == null) {
                    probed.mock().leave();
                    return;
                }
                if (charter != null) {
                    Optional<Identifier> current = HandbookChapters.current(
                                    server, HandbookProgressData.get(server).completed(charter))
                            .map(HandbookChapter.Entry::id);
                    expect(
                            helper,
                            current.equals(Optional.ofNullable(probed.step())),
                            "%s: the step should still be current when read, is %s",
                            probe.label(),
                            current);
                }
                measured.put(
                        probe.label(),
                        Set.copyOf(KnownRecipes.knownFor(
                                server, probed.mock().player().getUUID())));
                probed.mock().leave();
            });
            measure(helper, probes, from + batch.size(), measured, done);
        });
    }

    /**
     * The states to judge: each carrying probe as measured, and each step with every earlier step's recipes added,
     * since a charter keeps what each step it passed taught.
     */
    private static List<State> states(Map<String, Set<Identifier>> measured, List<Identifier> steps) {
        List<State> states = new ArrayList<>();
        measured.forEach((label, known) -> {
            if (label.startsWith(CARRYING)) {
                states.add(new State(label, known));
            }
        });
        Set<Identifier> passed = new HashSet<>();
        for (Identifier step : steps) {
            passed.addAll(measured.getOrDefault(stepLabel(step), Set.of()));
            states.add(new State(stepLabel(step), Set.copyOf(passed)));
        }
        return states;
    }

    /** The loaded recipes: each one's ingredient slots, and the recipes that make each item. */
    private record Recipes(Map<Identifier, List<Set<Item>>> slots, Map<Item, Set<Identifier>> producing) {
        static Recipes of(MinecraftServer server) {
            var context = SlotDisplayContext.fromLevel(server.overworld());
            Map<Identifier, List<Set<Item>>> slots = new HashMap<>();
            Map<Item, Set<Identifier>> producing = new HashMap<>();
            for (RecipeHolder<?> holder : server.getRecipeManager().getLearnableRecipes()) {
                Identifier recipe = holder.id().identifier();
                List<Set<Item>> recipeSlots = new ArrayList<>();
                for (Ingredient ingredient : holder.value().placementInfo().ingredients()) {
                    Set<Item> slot = new HashSet<>();
                    ingredient.display().resolveForStacks(context).forEach(stack -> slot.add(stack.getItem()));
                    recipeSlots.add(slot);
                }
                slots.put(recipe, recipeSlots);
                server.getRecipeManager().listDisplaysForRecipe(holder.id(), entry -> {
                    for (ItemStack result : entry.resultItems(context)) {
                        if (!result.isEmpty()) {
                            producing
                                    .computeIfAbsent(result.getItem(), ignored -> new HashSet<>())
                                    .add(recipe);
                        }
                    }
                });
            }
            return new Recipes(slots, producing);
        }

        /**
         * One line for each known recipe and ingredient that dead-ends in some state, sorted: the recipe, the
         * ingredient, a state where it dead-ends, what the catalogue says, and the states that teach its recipe. Every
         * item a slot takes is checked, since the catalogue can name any of them, but for an older world's (#2443),
         * which it leaves out of a slot that takes anything else.
         */
        List<String> deadEnds(List<State> states, Carried carried, Map<Item, List<Item>> unlockers) {
            Map<String, String> lines = new TreeMap<>();
            for (State state : states) {
                for (Identifier recipe : state.known()) {
                    for (Set<Item> slot : slots.getOrDefault(recipe, List.of())) {
                        boolean yielded = slot.stream().anyMatch(Recipes::isObtainable);
                        for (Item item : slot) {
                            if (yielded && new ItemStack(item).is(ObtainableItems.OLDER_WORLDS)) {
                                continue;
                            }
                            Set<Identifier> makers = producing.getOrDefault(item, Set.of());
                            List<Item> named = unlockers.getOrDefault(item, List.of());
                            if (makers.isEmpty()
                                    || makers.stream().anyMatch(state.known()::contains)
                                    || named.stream().anyMatch(each -> teaches(carried, each, item))) {
                                continue;
                            }
                            lines.computeIfAbsent(
                                    recipe + " asks for " + id(item) + ",",
                                    key -> key + " whose recipe " + new TreeSet<>(makers) + " is unknown "
                                            + state.label() + "; " + line(unlockers.get(item))
                                            + "; its recipe is learnt today " + teachers(states, makers));
                        }
                    }
                }
            }
            return List.copyOf(lines.values());
        }

        /**
         * Whether carrying only {@code item} teaches a recipe that makes {@code made}, as its probe measured less the
         * baseline: a fresh carrier also knows what the step it sits on teaches ({@code KnownRecipes.found}), and that
         * is not the carry's doing.
         */
        boolean teaches(Carried carried, Item item, Item made) {
            Set<Identifier> taught = carried.taught(item);
            return producing.getOrDefault(made, Set.of()).stream().anyMatch(taught::contains);
        }

        private static boolean isObtainable(Item item) {
            return ObtainableItems.isObtainable(new ItemStack(item));
        }

        /** What the catalogue says of an unknown recipe, given the unlockers the client is sent for its item. */
        private static String line(@Nullable List<Item> unlockers) {
            if (unlockers == null) {
                return "the catalogue shows no unlock line";
            }
            if (unlockers.isEmpty()) {
                return "the catalogue says only to carry one";
            }
            return "the catalogue names "
                    + unlockers.stream().map(each -> id(each).toString()).toList()
                    + ", and carrying none of them teaches it";
        }

        /** The states that know one of {@code makers}, the first few by name. */
        private static String teachers(List<State> states, Set<Identifier> makers) {
            List<String> teaching = states.stream()
                    .filter(state -> makers.stream().anyMatch(state.known()::contains))
                    .map(State::label)
                    .toList();
            if (teaching.isEmpty()) {
                return "in no state measured";
            }
            String shown = String.join(", ", teaching.subList(0, Math.min(4, teaching.size())));
            return teaching.size() > 4 ? shown + " and " + (teaching.size() - 4) + " more" : shown;
        }
    }
}
