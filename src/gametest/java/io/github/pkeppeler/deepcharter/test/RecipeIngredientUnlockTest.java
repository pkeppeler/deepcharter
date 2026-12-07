package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.KnownRecipes;
import io.github.pkeppeler.deepcharter.handbook.ObtainableItems;
import io.github.pkeppeler.deepcharter.handbook.RecipeUnlocksPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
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
 * Server GameTest for #1962: the parts catalogue never stops at an unexplained dead end. For every ingredient of every
 * recipe a charter can know (ours and the campaign allowlist: every loaded recipe a book can hold, ADR 0093) that a
 * recipe of its own makes, a charter that knows the outer recipe either knows the ingredient's recipe too, by the
 * rules in {@link KnownRecipes}, or the catalogue shows an unlock line for it (#1955): "carry X", where X is an
 * obtainable item other than itself, or {@link #LISTED} names it with why. A line that only says to carry the item
 * itself is a dead end: a crew without its recipe has no way to get one.
 *
 * <p>The chain needs no walk of its own: each X is an ingredient of the ingredient's recipe, which is knowable, so X is
 * checked here too when a recipe makes it, and {@code ObtainableItemsTest} proves the world yields every obtainable
 * item. An ingredient slot that takes several items (a tag) passes when any of them does.
 */
public class RecipeIngredientUnlockTest {
    /**
     * Ingredients whose recipe can be unknown and that the catalogue cannot lead to, each with why that is fine. Empty
     * today: add one only with a reason and, where it needs a design call, the issue that settles it.
     */
    private static final Map<Item, String> LISTED = Map.of();

    @GameTest
    public void everyIngredientOfAKnowableRecipeIsKnownOrHasAnUnlockLine(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Model model = Model.of(server);
        Map<Item, List<Item>> unlockers = RecipeUnlocksPayload.of(server).unlockers();
        List<String> deadEnds = model.deadEnds(unlockers, LISTED.keySet());
        expect(
                helper,
                deadEnds.isEmpty(),
                "%s ingredient(s) of a knowable recipe can have an unknown recipe with no unlock line to follow:%n%s",
                deadEnds.size(),
                String.join("\n", deadEnds));
        List<String> unlisted = model.deadEnds(unlockers, Set.of());
        List<String> stale = new ArrayList<>();
        for (Item listed : LISTED.keySet()) {
            if (unlisted.stream().noneMatch(line -> line.contains(" asks for " + id(listed) + ","))) {
                stale.add(id(listed).toString());
            }
        }
        expect(helper, stale.isEmpty(), "LISTED names %s, which no longer dead-end: drop them", stale);
        helper.succeed();
    }

    /**
     * The gate bites: with the lead's unlock line taken out of what the client is told, the tow cable's lead is a dead
     * end, named with what unlocks it today.
     */
    @GameTest
    public void withoutTheLeadsUnlockLineTheTowCableIsADeadEnd(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Map<Item, List<Item>> unlockers =
                new HashMap<>(RecipeUnlocksPayload.of(server).unlockers());
        unlockers.remove(Items.LEAD);
        List<String> deadEnds = Model.of(server).deadEnds(unlockers, LISTED.keySet());
        expect(
                helper,
                deadEnds.stream()
                        .anyMatch(line -> line.startsWith("deepcharter:tow_cable asks for minecraft:lead,")
                                && line.contains("minecraft:string")),
                "without the lead's unlock line, the gate should name the tow cable, the lead and string, got:%n%s",
                String.join("\n", deadEnds));
        helper.succeed();
    }

    private static Identifier id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    /**
     * The loaded recipes as {@link KnownRecipes} sees them: each recipe's results and ingredient slots (obtainable
     * items only), which recipes each item touches and makes, and each handbook step's targets in handbook order.
     */
    private record Model(
            Map<Identifier, Set<Item>> results,
            Map<Identifier, List<Set<Item>>> slots,
            Map<Item, Set<Identifier>> touching,
            Map<Item, Set<Identifier>> producing,
            List<Set<Item>> steps) {
        static Model of(MinecraftServer server) {
            var context = SlotDisplayContext.fromLevel(server.overworld());
            Map<Identifier, Set<Item>> results = new HashMap<>();
            Map<Identifier, List<Set<Item>>> slots = new HashMap<>();
            Map<Item, Set<Identifier>> touching = new HashMap<>();
            Map<Item, Set<Identifier>> producing = new HashMap<>();
            for (RecipeHolder<?> holder : server.getRecipeManager().getLearnableRecipes()) {
                Identifier recipe = holder.id().identifier();
                List<Set<Item>> recipeSlots = new ArrayList<>();
                for (Ingredient ingredient : holder.value().placementInfo().ingredients()) {
                    Set<Item> slot = new HashSet<>();
                    for (ItemStack stack : ingredient.display().resolveForStacks(context)) {
                        touching.computeIfAbsent(stack.getItem(), ignored -> new HashSet<>())
                                .add(recipe);
                        if (ObtainableItems.isObtainable(stack)) {
                            slot.add(stack.getItem());
                        }
                    }
                    recipeSlots.add(slot);
                }
                slots.put(recipe, recipeSlots);
                Set<Item> made = new HashSet<>();
                server.getRecipeManager().listDisplaysForRecipe(holder.id(), entry -> {
                    for (ItemStack result : entry.resultItems(context)) {
                        if (!result.isEmpty()) {
                            made.add(result.getItem());
                        }
                    }
                });
                results.put(recipe, made);
                for (Item item : made) {
                    touching.computeIfAbsent(item, ignored -> new HashSet<>()).add(recipe);
                    producing.computeIfAbsent(item, ignored -> new HashSet<>()).add(recipe);
                }
            }
            List<Set<Item>> steps = HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .map(step -> {
                        Set<Item> targets = new HashSet<>();
                        for (HandbookChapter.TargetSlot slot : step.targets()) {
                            targets.addAll(slot.items());
                        }
                        return targets;
                    })
                    .toList();
            return new Model(results, slots, touching, producing, steps);
        }

        /**
         * One line for each recipe and ingredient that dead-ends, sorted: the outer recipe, the ingredient, the unlock
         * line the client is sent, and what unlocks the ingredient's recipe today.
         */
        List<String> deadEnds(Map<Item, List<Item>> unlockers, Set<Item> listed) {
            Set<String> lines = new TreeSet<>();
            for (Map.Entry<Identifier, List<Set<Item>>> recipe : slots.entrySet()) {
                for (Set<Item> slot : recipe.getValue()) {
                    if (slot.isEmpty()
                            || slot.stream()
                                    .anyMatch(item ->
                                            listed.contains(item) || passes(recipe.getKey(), item, unlockers))) {
                        continue;
                    }
                    for (Item item : slot) {
                        lines.add(recipe.getKey() + " asks for " + id(item) + ", whose recipe "
                                + new TreeSet<>(producing.getOrDefault(item, Set.of()).stream()
                                        .map(Identifier::toString)
                                        .toList())
                                + " can be unknown; " + line(unlockers.get(item))
                                + "; it is learnt today by carrying " + named(teachers(item))
                                + (stepsAsking(item) ? " or by a handbook step that asks for it" : ""));
                    }
                }
            }
            return List.copyOf(lines);
        }

        private boolean passes(Identifier recipe, Item item, Map<Item, List<Item>> unlockers) {
            return !producing.containsKey(item)
                    || alwaysKnownWith(recipe, item)
                    || !unlockers.getOrDefault(item, List.of()).isEmpty();
        }

        /**
         * Whether every way a charter can come to know {@code recipe} also teaches a recipe of {@code item}: carrying
         * any item the recipe touches, and each handbook step that asks for what it makes, unless that step or one
         * before it asks for {@code item}. Known recipes are never forgotten, so an earlier step counts.
         */
        private boolean alwaysKnownWith(Identifier recipe, Item item) {
            Set<Identifier> makesItem = producing.getOrDefault(item, Set.of());
            Set<Item> touched = new HashSet<>(results.getOrDefault(recipe, Set.of()));
            slots.getOrDefault(recipe, List.of()).forEach(touched::addAll);
            for (Item held : touched) {
                if (touching.getOrDefault(held, Set.of()).stream().noneMatch(makesItem::contains)) {
                    return false;
                }
            }
            boolean askedFor = false;
            for (Set<Item> step : steps) {
                askedFor |= step.contains(item);
                if (!askedFor && step.stream().anyMatch(results.getOrDefault(recipe, Set.of())::contains)) {
                    return false;
                }
            }
            return true;
        }

        /** The obtainable ingredients of the recipes that make {@code item}: carrying any one teaches one of them. */
        private Set<Item> teachers(Item item) {
            Set<Item> teachers = new HashSet<>();
            for (Identifier recipe : producing.getOrDefault(item, Set.of())) {
                slots.getOrDefault(recipe, List.of()).forEach(teachers::addAll);
            }
            teachers.remove(item);
            return teachers;
        }

        private boolean stepsAsking(Item item) {
            return steps.stream().anyMatch(step -> step.contains(item));
        }

        /** What the catalogue says of an unknown recipe, given the unlockers the client is sent for its item. */
        private static String line(@Nullable List<Item> unlockers) {
            if (unlockers == null) {
                return "the catalogue shows no unlock line";
            }
            return unlockers.isEmpty()
                    ? "the catalogue says only to carry one"
                    : "the catalogue says to carry " + named(unlockers);
        }

        private static String named(Iterable<Item> items) {
            Set<String> names = new TreeSet<>();
            items.forEach(item -> names.add(id(item).toString()));
            return names.isEmpty() ? "nothing" : String.join(", ", names);
        }
    }
}
